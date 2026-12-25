package com.quern.app.data.sync

import android.util.Base64
import com.quern.app.data.QuernRepository
import com.quern.app.data.arrOrNull
import com.quern.app.data.asJsonObjectOrNull
import com.quern.app.data.asJsonPrimitiveOrNull
import com.quern.app.data.boolOrNull
import com.quern.app.data.local.SecureVault
import com.quern.app.data.local.SettingsStore
import com.quern.app.data.longOrNull
import com.quern.app.data.objOrNull
import com.quern.app.data.runSuspendCatching
import com.quern.app.data.strOrEmpty
import com.quern.app.data.strOrNull
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.WatchProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.decodeBase64

@Serializable
data class QuernSyncBundle(
    val version: Int = 1,
    val addonUrls: List<String> = emptyList(),
    val language: String = "SYSTEM",
    val theme: String = "GLOSSY_BLACK",
    val amoledPureBlack: Boolean = false,
    val subtitleLanguage: String = "ARABIC",
    val audioLanguage: String = "ORIGINAL",
    val navigationStyle: String = "SIDEBAR_LEFT"
)

/**
 * Portable Sync Code (`QUERN1:`), Stremio account importer, and JSON/backup importer.
 * Multi-device account sync lives in [QuernAccount] / [QuernSyncEngine].
 */
class CloudSyncManager(
    private val httpClient: OkHttpClient,
    internal val json: Json,
    private val vault: SecureVault,
    private val repository: QuernRepository,
    private val settingsStore: SettingsStore
) {
    @Volatile
    var lastImportAt: String? = null
        private set

    suspend fun exportSyncCode(): String {
        val addons = repository.addonRepository.getEnabledAddons().map { it.manifestUrl }
        val s = settingsStore.settings.value
        val bundle = QuernSyncBundle(
            addonUrls = addons,
            language = s.language.name,
            theme = s.theme.name,
            amoledPureBlack = false,
            subtitleLanguage = s.subtitleLanguage.name,
            audioLanguage = s.audioLanguage.name,
            navigationStyle = s.navigationStyle.name
        )
        val raw = json.encodeToString(bundle)
        return "QUERN1:" + Base64.encodeToString(raw.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP)
    }

    suspend fun importSyncCode(code: String): Result<String> = runSuspendCatching {
        val bundle = decodeSyncBundle(code, json)
        applyBundle(bundle)
        lastImportAt = "Sync code imported just now"
        "Synced ${bundle.addonUrls.size} addons & settings!"
    }

    private suspend fun applyBundle(bundle: QuernSyncBundle) {
        bundle.addonUrls.forEach { url ->
            runSuspendCatching { repository.addonRepository.installAddon(url) }
        }
        settingsStore.update { cur ->
            cur.copy(
                language = runCatching { com.quern.app.domain.model.AppLanguage.valueOf(bundle.language) }.getOrDefault(cur.language),
                theme = com.quern.app.domain.model.AppThemePreset.fromStored(bundle.theme) ?: cur.theme,
                subtitleLanguage = runCatching { com.quern.app.domain.model.SubtitleLanguage.valueOf(bundle.subtitleLanguage) }.getOrDefault(cur.subtitleLanguage),
                audioLanguage = runCatching { com.quern.app.domain.model.AudioLanguage.valueOf(bundle.audioLanguage) }.getOrDefault(cur.audioLanguage),
                navigationStyle = runCatching { com.quern.app.domain.model.NavigationStyle.valueOf(bundle.navigationStyle) }.getOrDefault(cur.navigationStyle)
            )
        }
    }

    fun getSavedStremioEmail(): String = vault.getString(KEY_STREMIO_EMAIL)

    /**
     * Full official Stremio Cloud Sync:
     * 1. Logs into https://api.strem.io/api/login (or uses saved/provided authKey)
     * 2. Pulls ALL installed addons via addonCollectionGet
     * 3. Pulls Library & Watch Progress via datastoreGet (libraryItem)
     */
    suspend fun syncFromStremio(
        email: String = "",
        password: String = "",
        providedAuthKey: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            var authKey = providedAuthKey.trim().ifBlank { vault.getString(KEY_STREMIO_AUTH) }
            val cleanEmail = email.trim()

            if (cleanEmail.isNotBlank() && password.isNotBlank()) {
                val loginPayload = buildJsonObject {
                    put("type", "Login")
                    put("email", cleanEmail)
                    put("password", password)
                }.toString().toRequestBody(JSON_MEDIA)

                val loginReq = Request.Builder()
                    .url("https://api.strem.io/api/login")
                    .header("Content-Type", "application/json")
                    .post(loginPayload)
                    .build()

                httpClient.newCall(loginReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    val root = runCatching { json.parseToJsonElement(body).asJsonObjectOrNull() }.getOrNull()
                    val err = root?.objOrNull("error")?.strOrNull("message")
                    if (!resp.isSuccessful || err != null) {
                        error(err ?: "Stremio login failed (HTTP ${resp.code})")
                    }
                    authKey = root?.objOrNull("result")?.strOrNull("authKey").orEmpty()
                    if (authKey.isBlank()) error("Stremio did not return an authKey.")
                    vault.putString(KEY_STREMIO_AUTH, authKey)
                    vault.putString(KEY_STREMIO_EMAIL, cleanEmail)
                }
            } else if (providedAuthKey.isNotBlank()) {
                vault.putString(KEY_STREMIO_AUTH, authKey)
            }

            if (authKey.isBlank()) {
                error("Enter your Stremio Email & Password (or Stremio AuthKey).")
            }

            // 1. Fetch Addon Collection
            var addonsImported = 0
            val addonsPayload = buildJsonObject {
                put("type", "AddonCollectionGet")
                put("authKey", authKey)
                put("update", true)
            }.toString().toRequestBody(JSON_MEDIA)

            val addonsReq = Request.Builder()
                .url("https://api.strem.io/api/addonCollectionGet")
                .header("Content-Type", "application/json")
                .post(addonsPayload)
                .build()

            httpClient.newCall(addonsReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val root = runCatching { json.parseToJsonElement(body).asJsonObjectOrNull() }.getOrNull()
                    val addonsArr = root?.objOrNull("result")?.arrOrNull("addons")
                    addonsArr?.forEach { elem ->
                        val url = elem.asJsonObjectOrNull()?.strOrNull("transportUrl")?.trim()
                        if (!url.isNullOrBlank() && (url.startsWith("http") || url.startsWith("stremio://"))) {
                            val res = runSuspendCatching { repository.addonRepository.installAddon(url) }.getOrNull()
                            if (res?.isSuccess == true) addonsImported++
                        }
                    }
                }
            }

            // 2. Fetch Stremio Library & Watch Progress
            var libraryImported = 0
            var progressImported = 0
            val libPayload = buildJsonObject {
                put("type", "DatastoreGet")
                put("authKey", authKey)
                put("collection", "libraryItem")
                put("all", true)
            }.toString().toRequestBody(JSON_MEDIA)

            val libReq = Request.Builder()
                .url("https://api.strem.io/api/datastoreGet")
                .header("Content-Type", "application/json")
                .post(libPayload)
                .build()

            httpClient.newCall(libReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val root = runCatching { json.parseToJsonElement(body).asJsonObjectOrNull() }.getOrNull()
                    val items = root?.let(::stremioLibraryItems)
                    // The repository checks server origins on write. Preserve signed addon URLs here.
                    items?.take(200)?.forEach { elem ->
                        val obj = elem as? JsonObject ?: return@forEach
                        val removed = obj.boolOrNull("removed") == true
                        val id = obj.strOrEmpty("_id").trim()
                        val name = obj.strOrEmpty("name").trim()
                        val typeStr = obj.strOrEmpty("type")
                        if (id.isBlank() || name.isBlank()) return@forEach
                        val mediaType = MediaType.fromStremio(typeStr)
                        val poster = obj.strOrNull("poster")
                        val year = obj.strOrNull("year")

                        if (!removed && (mediaType == MediaType.MOVIE || mediaType == MediaType.SERIES)) {
                            repository.toggleFavorite(
                                MediaItem(
                                    id = id,
                                    title = name,
                                    type = mediaType,
                                    posterUrl = poster,
                                    year = year,
                                    origin = SourceOrigin.ADDON
                                ),
                                currentlyFavorite = false
                            )
                            libraryImported++
                        }

                        val stateObj = obj.objOrNull("state")
                        val offset = stateObj?.longOrNull("timeOffset") ?: 0L
                        val dur = stateObj?.longOrNull("duration") ?: 0L
                        val videoId = stateObj?.strOrNull("video_id")
                        if (offset > 10_000L && dur > 30_000L && offset < (dur * 0.96).toLong()) {
                            repository.saveWatchProgress(
                                WatchProgress(
                                    contentId = videoId?.takeIf { it.isNotBlank() } ?: id,
                                    title = name,
                                    type = mediaType,
                                    posterUrl = poster,
                                    backdropUrl = null,
                                    positionMs = offset,
                                    durationMs = dur,
                                    episodeId = videoId,
                                    episodeLabel = videoId?.takeIf { it.contains(":") }?.let {
                                        val parts = it.split(":")
                                        if (parts.size >= 3) "S${parts[1]} E${parts[2]}" else null
                                    }
                                )
                            )
                            progressImported++
                        }
                    }
                }
            }

            lastImportAt = "Stremio synced just now"
            "Stremio Synced! $addonsImported addons • $libraryImported library items • $progressImported progress items."
        }
    }

    /**
     * Universal JSON Backup Importer:
     * Accepts a JSON backup/export, a URL pointing to a JSON backup,
     * OR a list of Stremio-compatible manifest.json addon URLs.
     */
    suspend fun importJsonBackup(rawInput: String): Result<String> = withContext(Dispatchers.IO) {
        runSuspendCatching {
            val trimmed = rawInput.trim()
            if (trimmed.isBlank()) error("Paste your backup JSON, backup URL, or addon manifest links.")

            // If user pasted a direct URL to a JSON backup (not a manifest.json), fetch it
            val payloadText = if (isRemoteBackupUrl(trimmed)) {
                val req = Request.Builder().url(trimmed).build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Failed to fetch backup URL (HTTP ${resp.code})")
                    resp.body?.string().orEmpty()
                }
            } else {
                trimmed
            }

            val parsed = runCatching { json.parseToJsonElement(payloadText) }.getOrNull()
            require((parsed as? JsonObject)?.strOrNull("format") != "quern-backup") {
                "Open Full backup to review this file before importing."
            }

            // 1. Extract every addon URL; the companion's TV confirmation uses the same list.
            val discoveredUrls = addonUrlsIn(payloadText, parsed)

            var libraryImported = 0
            var progressImported = 0

            // 2. Parse structured backup JSON if valid JSON
            if (parsed is JsonObject) {
                // Import Library / Watchlist / Favorites
                legacyLibraryArrays(parsed).forEach { arr ->
                    arr.take(200).forEach { el ->
                        val obj = el as? JsonObject ?: return@forEach
                        val id = obj.strOrNull("id")
                            ?: obj.strOrNull("imdbId")
                            ?: obj.strOrNull("_id")
                            ?: return@forEach
                        val title = obj.strOrNull("title")
                            ?: obj.strOrNull("name")
                            ?: return@forEach
                        val typeStr = obj.strOrNull("type") ?: "movie"
                        val poster = obj.strOrNull("poster") ?: obj.strOrNull("posterUrl")
                        val year = obj.strOrNull("year")
                        repository.toggleFavorite(
                            MediaItem(
                                id = id,
                                title = title,
                                type = MediaType.fromStremio(typeStr),
                                posterUrl = poster,
                                year = year,
                                origin = SourceOrigin.ADDON
                            ),
                            currentlyFavorite = false
                        )
                        libraryImported++
                    }
                }

                // As for favorites, let the repository scope URL cleanup to server rows and origins.
                // Import Watch Progress
                listOf("watchProgress", "continueWatching", "history").forEach { key ->
                    val arr = parsed[key] as? JsonArray ?: return@forEach
                    arr.take(100).forEach { el ->
                        val obj = el as? JsonObject ?: return@forEach
                        val id = obj.strOrNull("contentId")
                            ?: obj.strOrNull("id")
                            ?: return@forEach
                        val title = obj.strOrNull("title")
                            ?: obj.strOrNull("name")
                            ?: return@forEach
                        val pos = obj.longOrNull("positionMs")
                            ?: obj.longOrNull("position")?.let { if (it < 50_000L) it * 1000L else it }
                            ?: 0L
                        val dur = obj.longOrNull("durationMs")
                            ?: obj.longOrNull("duration")?.let { if (it < 50_000L) it * 1000L else it }
                            ?: 0L
                        if (pos > 5_000L && dur > 30_000L) {
                            repository.saveWatchProgress(
                                WatchProgress(
                                    contentId = id,
                                    title = title,
                                    type = MediaType.fromStremio(obj.strOrNull("type") ?: "movie"),
                                    posterUrl = obj.strOrNull("posterUrl") ?: obj.strOrNull("poster"),
                                    backdropUrl = obj.strOrNull("backdropUrl"),
                                    positionMs = pos,
                                    durationMs = dur,
                                    episodeLabel = obj.strOrNull("episodeLabel")
                                )
                            )
                            progressImported++
                        }
                    }
                }
            }

            var addonsImported = 0
            discoveredUrls.forEach { url ->
                val res = runSuspendCatching { repository.addonRepository.installAddon(url) }.getOrNull()
                if (res?.isSuccess == true) addonsImported++
            }

            if (addonsImported == 0 && libraryImported == 0 && progressImported == 0) {
                error("No addons or library items found in the pasted backup data.")
            }

            lastImportAt = "Backup imported just now"
            "Backup Imported! $addonsImported addons • $libraryImported library items • $progressImported progress items."
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json".toMediaType()
        private const val KEY_STREMIO_AUTH = "stremio_auth_key"
        private const val KEY_STREMIO_EMAIL = "stremio_email"
    }
}

internal fun decodeSyncBundle(code: String, json: Json): QuernSyncBundle {
    val bytes = requireNotNull(code.trim().removePrefix("QUERN1:").decodeBase64()) { "Not a valid sync code." }
    return json.decodeFromString<QuernSyncBundle>(bytes.utf8())
}

/** A pasted link to a backup file, fetched before importing. */
internal fun isRemoteBackupUrl(trimmed: String): Boolean =
    (trimmed.startsWith("http://") || trimmed.startsWith("https://")) &&
        !trimmed.contains("manifest.json", ignoreCase = true) &&
        !trimmed.contains("\n")

/** Every addon URL an import of [payloadText] would install. */
internal fun addonUrlsIn(payloadText: String, parsed: JsonElement?): Set<String> {
    val manifestRegex = Regex("""(https?://[^\s"'<>]+manifest\.json[^\s"'<>]*|stremio://[^\s"'<>]+)""", RegexOption.IGNORE_CASE)
    val urls = linkedSetOf<String>()
    manifestRegex.findAll(payloadText).forEach { urls += it.value.trimEnd(',', ';', ')', ']') }
    if (parsed !is JsonObject) return urls
    listOf("addons", "installedAddons", "plugins", "addonUrls").forEach { key ->
        val arr = parsed[key] as? JsonArray ?: return@forEach
        arr.forEach { el ->
            val url = when (el) {
                is JsonObject -> {
                    el.strOrNull("manifestUrl")
                        ?: el.strOrNull("transportUrl")
                        ?: el.strOrNull("url")
                }
                else -> el.asJsonPrimitiveOrNull()?.contentOrNull
            }
            if (!url.isNullOrBlank() && (url.startsWith("http") || url.startsWith("stremio://"))) {
                urls += url.trim()
            }
        }
    }
    return urls
}

internal fun stremioLibraryItems(root: JsonObject) = root["result"] as? JsonArray

internal fun legacyLibraryArrays(root: JsonObject) =
    listOf("library", "watchlist", "favorites", "libraryItems").mapNotNull { root[it] as? JsonArray }
