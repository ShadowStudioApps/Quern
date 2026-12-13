package com.quern.app.data.sync

import com.quern.app.data.local.NonSecretSettingsSnapshot
import com.quern.app.data.plugins.PluginSync
import com.quern.app.data.servers.ServerUrlSanitizer
import com.quern.app.data.servers.ServerOrigin
import com.quern.app.domain.model.MediaServerType
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

internal fun backupFilename(): String =
    "quern-backup-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".json"

internal const val BACKUP_LIMIT = 20 * 1024 * 1024

internal fun InputStream.readBackup(): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        require(out.size() + n <= BACKUP_LIMIT)
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

internal class BackupPlan(
    val sections: JsonObject,
    val bad: Set<String>,
    val envelope: JsonObject? = null,
    val unlocked: Boolean = false
) {
    val needsPassword get() = envelope != null
    val legacySecrets get() = hasSecrets && !unlocked
    val hasSecrets get() = "secrets" in sections
    fun count(key: String): Int {
        val field = if (key in listOf("favorites", "progress")) "items" else key
        val rows = sections[key]?.jsonObject?.get(field) as? JsonArray ?: return 0
        return rows.count { it.jsonObject["deleted"] != JsonPrimitive(true) }
    }
    fun summary() = buildJsonObject {
        put("needsPassword", needsPassword)
        if (needsPassword) return@buildJsonObject
        put("legacySecrets", legacySecrets)
        for (key in listOf("profiles", "addons", "favorites", "progress", "servers", "collections"))
            put(key, count(key))
        put("secrets", hasSecrets)
        put("skipped", bad.joinToString())
    }
}

internal object FullBackup {
    private const val KDF = "PBKDF2-HMAC-SHA256"
    private const val ROUNDS = 210_000
    private val random = SecureRandom()
    private val settingsJson = Json { ignoreUnknownKeys = true }
    private val arrays = mapOf("profiles" to "profiles", "addons" to "addons", "plugins" to "repositories",
        "collections" to "collections", "favorites" to "items", "progress" to "items", "servers" to "servers")
    private val names = arrays.keys + setOf("settings", "settings_tv", "settings_phone", "secrets")

    fun encode(values: Map<String, JsonObject>, secrets: JsonObject?, password: String?,
               device: String, appVersion: String): ByteArray {
        require("secrets" !in values && (secrets == null) == (password == null))
        val public = values.filterKeys { it in names }.toMutableMap()
        public["servers"]?.let { section ->
            val rows = section.getValue("servers").jsonArray.map {
                val row = it.jsonObject
                val fields = row.filterKeys { key -> key in setOf("id", "name", "type", "enabled") }
                JsonObject(fields + ("baseUrl" to JsonPrimitive(cleanBase(row.getValue("baseUrl").jsonPrimitive.content))))
            }
            public["servers"] = JsonObject(section + ("servers" to JsonArray(rows)))
        }
        public["plugins"]?.let { public["plugins"] = PluginSync.encode(PluginSync.decode(it)) }
        val root = buildJsonObject {
            put("format", "quern-backup")
            put("version", 1)
            put("createdAt", System.currentTimeMillis())
            put("appVersion", appVersion)
            put("deviceClass", device)
            val sections = cleanMedia(public)
            if (secrets == null) put("sections", sections)
            else {
                put("encrypted", true)
                val all = JsonObject(sections + ("secrets" to secrets))
                put("sections", seal(all, checkNotNull(password)))
            }
        }
        return root.toString().encodeToByteArray().also { require(it.size <= BACKUP_LIMIT) }
    }

    fun parse(bytes: ByteArray, device: String): BackupPlan {
        require(bytes.size in 1..BACKUP_LIMIT)
        val root = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
        require(root["format"] == JsonPrimitive("quern-backup") && root["version"] == JsonPrimitive(1))
        val input = root.getValue("sections").jsonObject
        val encrypted = root["encrypted"] ?: JsonPrimitive(false)
        if (encrypted == JsonPrimitive(true)) {
            validateEnvelope(input)
            return BackupPlan(JsonObject(emptyMap()), emptySet(), envelope = input)
        }
        require(encrypted == JsonPrimitive(false))
        return decodeSections(input, device, false)
    }

    fun unlock(plan: BackupPlan, password: String, device: String, attempts: BackupAttempts): BackupPlan? {
        val input = attempts.unlock(requireNotNull(plan.envelope), password, wholeFile = true) ?: return null
        return decodeSections(input, device, true)
    }

    private fun validateEnvelope(obj: JsonObject) {
        require(obj.bytes("kdf").decodeToString() == KDF && obj.bytes("iterations").decodeToString() == ROUNDS.toString())
        require(obj.bytes("salt").size == 16 && obj.bytes("iv").size == 12 && obj.bytes("ciphertext").size >= 16)
    }

    private fun decodeSections(input: JsonObject, device: String, unlocked: Boolean): BackupPlan {
        val valid = linkedMapOf<String, JsonElement>()
        val bad = linkedSetOf<String>()
        for (key in names) {
            if (key.startsWith("settings_") && key != "settings_$device") continue
            val value = input[key] ?: continue
            try {
                val obj = value.jsonObject
                if (key != "secrets" && "formatVersion" in obj) require(obj["formatVersion"] == JsonPrimitive(1))
                if (key == "collections") require(obj["version"] == JsonPrimitive(1))
                if (key == "secrets") {
                    if (unlocked) {
                        valid[key] = cleanSecrets(obj)
                        continue
                    }
                    validateEnvelope(obj)
                } else if (key.startsWith("settings")) {
                    val values = obj.getValue("values").jsonObject
                    settingsJson.decodeFromJsonElement(NonSecretSettingsSnapshot.serializer(), values)
                    for (field in listOf("sidebarAutoHide", "pluginsEnabled", "matchFrameRate")) {
                        values[field]?.let { require(it == JsonPrimitive(true) || it == JsonPrimitive(false)) }
                    }
                    values["screenScalePercent"]?.let { require(it.jsonPrimitive.int in 75..100) }
                } else {
                    val rows = obj.getValue(arrays.getValue(key)).jsonArray
                    if (key == "profiles") require(rows.isNotEmpty())
                    if (key == "addons") {
                        for (field in listOf("hiddenCatalogKeys", "homeRowOrder")) {
                            obj[field]?.jsonArray?.forEach { require(it.jsonPrimitive.isString) }
                        }
                    }
                    val ids = hashSetOf<String>()
                    rows.forEach { row ->
                        val item = row.jsonObject
                        fun required(field: String) = item.getValue(field).jsonPrimitive.also {
                            require(it.isString && it.content.isNotBlank())
                        }.content
                        if (key == "servers" || key == "addons") {
                            item["enabled"]?.let { require(it == JsonPrimitive(true) || it == JsonPrimitive(false)) }
                        }
                        when (key) {
                            "profiles", "collections" -> { require(ids.add(required("id"))); required("name") }
                            "addons" -> {
                                required("manifestUrl").toHttpUrl()
                                item["order"]?.let { require(it.jsonPrimitive.int >= 0) }
                            }
                            "servers" -> {
                                require(ids.add(required("id")))
                                required("name")
                                MediaServerType.valueOf(required("type"))
                                cleanBase(required("baseUrl"))
                            }
                            "progress", "favorites" -> {
                                required("profileId")
                                required("contentId")
                                require(item.getValue("updatedAt").jsonPrimitive.long >= 0)
                                val deleted = item["deleted"] ?: JsonPrimitive(false)
                                require(deleted == JsonPrimitive(true) || deleted == JsonPrimitive(false))
                                if (deleted == JsonPrimitive(false)) {
                                    required("title")
                                    if (key == "progress") {
                                        item["positionMs"]?.jsonPrimitive?.long
                                        item["durationMs"]?.jsonPrimitive?.long
                                    }
                                }
                            }
                        }
                    }
                    if (key == "plugins") require(PluginSync.decode(obj).size == rows.size)
                }
                valid[key] = obj
            } catch (_: Exception) { bad += key }
        }
        if (unlocked && "secrets" !in valid) bad += "secrets"
        require(valid.keys.any { it != "secrets" })
        return BackupPlan(cleanMedia(valid), bad, unlocked = unlocked)
    }

    private fun cleanMedia(sections: Map<String, JsonElement>): JsonObject {
        val origins = sections["servers"]?.jsonObject?.get("servers")?.jsonArray.orEmpty()
            .filter { it.jsonObject["type"] != JsonPrimitive("WEBDAV") }
            .mapNotNull { ServerOrigin.parse(it.jsonObject.getValue("baseUrl").jsonPrimitive.content) }.toSet()
        return JsonObject(sections.mapValues { (key, value) ->
            if (key != "favorites" && key != "progress") value else {
                val rows = value.jsonObject.getValue("items").jsonArray
                JsonObject(value.jsonObject + ("items" to JsonArray(rows.map { it.jsonObject.cleanSyncedMediaUrls(origins) })))
            }
        })
    }

    fun cleanBase(raw: String): String {
        val url = ServerUrlSanitizer.strip(raw).toHttpUrl()
        val base = url.newBuilder().username("").password("").fragment(null)
        for (key in url.queryParameterNames) {
            if (key.lowercase() in setOf("password", "passwd", "access_token", "auth_token")) {
                base.removeAllQueryParameters(key)
            }
        }
        return base.build().let { if (it.encodedPath == "/" && it.query == null) it.toString().removeSuffix("/") else it.toString() }
    }

    private fun JsonObject.bytes(key: String) =
        requireNotNull(getValue(key).jsonPrimitive.content.decodeBase64()).toByteArray()

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray, wholeFile: Boolean): Cipher {
        require(password.isNotBlank())
        val input = password.encodeToByteArray()
        val key = try { AccountCrypto.pbkdf2HmacSha256(input, salt, ROUNDS) } finally { input.fill(0) }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                val aad = if (wholeFile) "quern-backup:1:sections" else "quern-backup:1:secrets"
                updateAAD(aad.encodeToByteArray())
            }
        } finally { key.fill(0) }
    }

    private fun seal(obj: JsonObject, password: String): JsonObject {
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val plain = obj.toString().encodeToByteArray()
        val encrypted = try { cipher(Cipher.ENCRYPT_MODE, password, salt, iv, wholeFile = true).doFinal(plain) }
            finally { plain.fill(0) }
        return buildJsonObject {
            put("kdf", KDF.encodeToByteArray().toByteString().base64())
            put("iterations", ROUNDS.toString().encodeToByteArray().toByteString().base64())
            put("salt", salt.toByteString().base64())
            put("iv", iv.toByteString().base64())
            put("ciphertext", encrypted.toByteString().base64())
        }
    }

    private fun cleanSecrets(obj: JsonObject): JsonObject {
        if ("formatVersion" in obj) require(obj["formatVersion"] == JsonPrimitive(1))
        for (field in listOf("debrid", "profilePins", "tmdb", "trakt")) {
            if (field in obj) require(obj[field] is JsonObject)
        }
        val servers = obj["servers"]?.jsonArray ?: return obj
        val clean = servers.map { element ->
            val row = element.jsonObject
            val base = cleanBase(row.getValue("baseUrl").jsonPrimitive.content)
            JsonObject(row + ("baseUrl" to JsonPrimitive(base)))
        }
        return JsonObject(obj + ("servers" to JsonArray(clean)))
    }

    internal fun open(obj: JsonObject, password: String, wholeFile: Boolean): JsonObject {
        val plain = cipher(Cipher.DECRYPT_MODE, password, obj.bytes("salt"), obj.bytes("iv"), wholeFile)
            .doFinal(obj.bytes("ciphertext"))
        return try {
            val decoded = Json.parseToJsonElement(plain.decodeToString()).jsonObject
            if (wholeFile) decoded else cleanSecrets(decoded)
        } finally { plain.fill(0) }
    }
}

internal class BackupAttempts(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private var failures = 0
    private var until = 0L
    fun remaining() = ((until - now() + 999) / 1000).coerceAtLeast(0)
    @Synchronized fun unlock(obj: JsonObject, password: String, wholeFile: Boolean = false): JsonObject? {
        if (remaining() > 0) return null
        return try {
            FullBackup.open(obj, password, wholeFile).also { failures = 0 }
        } catch (_: Exception) {
            if (++failures >= 5) {
                until = now() + 30_000
                failures = 0
            }
            null
        }
    }
}
