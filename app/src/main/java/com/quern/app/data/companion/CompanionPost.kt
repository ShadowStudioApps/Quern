package com.quern.app.data.companion

import com.quern.app.data.addons.normalizeAddonUrl
import com.quern.app.data.stability.DiagnosticSanitizer
import com.quern.app.data.sync.addonUrlsIn
import com.quern.app.data.sync.decodeSyncBundle
import com.quern.app.data.sync.isRemoteBackupUrl
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaServerConfig
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The changes a dashboard form can ask for that need a yes on the TV. */
internal interface CompanionActions {
    val json: Json
    suspend fun addons(): List<InstalledAddon>
    suspend fun servers(): List<MediaServerConfig>
    suspend fun installAddon(url: String): Result<String>
    suspend fun removeAddon(manifestUrl: String)
    suspend fun removeServer(id: String)
    suspend fun importJson(data: String): Result<String>
    suspend fun importSyncCode(code: String): Result<String>
    suspend fun exportSyncCode(): String
}

internal data class PostOutcome(val message: String, val changed: Boolean = false, val syncCode: String? = null)

internal const val DENIED_MESSAGE = "Not approved on the TV. Nothing changed."
internal const val BUSY_MESSAGE = "Another request is waiting on the TV. Nothing changed."

/** Host of the address an install would really contact, parsed by the same rules. */
internal fun hostOf(url: String): String? = normalizeAddonUrl(url).first.toHttpUrlOrNull()?.host

private fun hostsOf(urls: Iterable<String>): String {
    val hosts = urls.mapNotNull(::hostOf).distinct()
    val shown = hosts.take(8).joinToString(", ")
    return if (hosts.size > 8) "$shown +${hosts.size - 8}" else shown
}

/** What an import of [data] reaches, found the way the importer finds it. */
private fun importTarget(data: String, json: Json): String {
    val trimmed = data.trim()
    // The file behind a backup link is only known once fetched, so the link's host is what is shown.
    if (isRemoteBackupUrl(trimmed)) return hostOf(trimmed).orEmpty().ifBlank { "URL" }
    val parsed = runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
    return hostsOf(addonUrlsIn(trimmed, parsed)).ifBlank { "JSON" }
}
private fun failure(error: Throwable) = "Error: ${DiagnosticSanitizer.sanitizeMessage(error.message.orEmpty())}"

/** Returns null for a path that is not one of these actions. */
internal suspend fun runConfirmedPost(
    path: String,
    form: Map<String, String>,
    session: CompanionSession,
    actions: CompanionActions,
    approvals: CompanionApprovals,
    stillAllowed: () -> Boolean
): PostOutcome? {
    suspend fun confirm(action: CompanionAction, target: String, block: suspend () -> PostOutcome): PostOutcome =
        when (val result = approvals.run(action, target, session.ip, stillAllowed, block)) {
            is Approval.Done -> result.value
            Approval.Denied -> PostOutcome(DENIED_MESSAGE)
            Approval.Busy -> PostOutcome(BUSY_MESSAGE)
        }

    return when (path) {
        "/addon" -> {
            val url = form["url"].orEmpty().trim()
            val host = hostOf(url)
            if (url.isBlank() || host == null) PostOutcome("Please enter a manifest.json URL.")
            else confirm(CompanionAction.ADDON_INSTALL, host) {
                actions.installAddon(url).fold(
                    { PostOutcome("Installed addon: $it", changed = true) },
                    { PostOutcome(failure(it)) }
                )
            }
        }
        "/addon-remove" -> {
            val addon = actions.addons().firstOrNull { session.addonId(it.manifestUrl) == form["id"] }
            if (addon == null) PostOutcome("Addon not found. Reload the page.")
            else {
                val target = listOfNotNull(addon.manifest.name, hostOf(addon.manifestUrl)).joinToString(" · ")
                confirm(CompanionAction.ADDON_REMOVE, target) {
                    actions.removeAddon(addon.manifestUrl)
                    PostOutcome("Addon removed from TV.", changed = true)
                }
            }
        }
        "/server-remove" -> {
            val server = actions.servers().firstOrNull { it.id == form["id"] }
            if (server == null) PostOutcome("Server not found. Reload the page.")
            else {
                val target = listOfNotNull(server.name, hostOf(server.baseUrl)).joinToString(" · ")
                confirm(CompanionAction.SERVER_REMOVE, target) {
                    actions.removeServer(server.id)
                    PostOutcome("Media server removed.", changed = true)
                }
            }
        }
        "/json-import" -> {
            val data = form["data"].orEmpty()
            if (data.isBlank()) PostOutcome("Paste a JSON backup or manifest links first.")
            else confirm(CompanionAction.JSON_IMPORT, importTarget(data, actions.json)) {
                actions.importJson(data).fold({ PostOutcome(it, changed = true) }, { PostOutcome(failure(it)) })
            }
        }
        "/sync-import" -> {
            val code = form["code"].orEmpty()
            // A code that cannot be read is refused without asking: the TV could not say what it holds.
            val bundle = runCatching { decodeSyncBundle(code, actions.json) }.getOrNull()
            if (bundle == null) PostOutcome("That is not a valid sync code.")
            else confirm(CompanionAction.SYNC_IMPORT, hostsOf(bundle.addonUrls).ifBlank { "QUERN1" }) {
                actions.importSyncCode(code).fold({ PostOutcome(it, changed = true) }, { PostOutcome(failure(it)) })
            }
        }
        // The code carries the addon URLs, so showing it is confirmed like a download.
        "/sync-export" -> confirm(CompanionAction.SYNC_EXPORT, "QUERN1") {
            PostOutcome("Sync code shown below.", syncCode = actions.exportSyncCode())
        }
        else -> null
    }
}
