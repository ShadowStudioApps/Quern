package com.quern.app.data.plugins

import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.PluginManifest
import com.quern.app.domain.model.PluginManifestEntry
import com.quern.app.domain.model.PluginValidationErrorCode
import com.quern.app.domain.model.PluginValidationResult
import java.net.IDN
import java.net.URI
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Strict validator for Quern v1 plugin repository manifests and plugin script payloads.
 *
 * Pure JVM/Kotlin (no Android framework dependencies) so every rule is covered by fast unit tests.
 */
object PluginManifestValidator {
    const val SUPPORTED_FORMAT_VERSION: Int = 1
    const val MAX_MANIFEST_BYTES: Int = 256 * 1024
    const val MAX_SCRIPT_BYTES: Int = 512 * 1024
    const val MAX_PLUGINS_PER_REPO: Int = 50
    const val MAX_HOSTS_PER_PLUGIN: Int = 10
    const val MAX_NAME_LENGTH: Int = 80
    const val MAX_VERSION_LENGTH: Int = 32
    const val MAX_DESCRIPTION_LENGTH: Int = 280

    private val ID_REGEX = Regex("^[a-z0-9._-]{2,64}$")
    private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")
    private val HOSTNAME_LABEL_REGEX = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")
    private val TLD_REGEX = Regex("^(?:[a-z]{2,63}|xn--[a-z0-9-]{2,59})$")

    private val BLOCKED_HOST_SUFFIXES = listOf(
        ".localhost",
        ".local",
        ".localdomain",
        ".internal",
        ".lan",
        ".home",
        ".home.arpa",
        ".corp",
        ".intranet"
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        explicitNulls = false
    }

    @Serializable
    private data class RawManifestDto(
        val formatVersion: Int? = null,
        val id: String? = null,
        val name: String? = null,
        val version: String? = null,
        val description: String? = null,
        val plugins: List<RawPluginDto>? = null
    )

    @Serializable
    private data class RawPluginDto(
        val id: String? = null,
        val name: String? = null,
        val version: String? = null,
        val scriptUrl: String? = null,
        val sha256: String? = null,
        val types: List<String>? = null,
        val hosts: List<String>? = null
    )

    /**
     * Validates a UTF-8 manifest JSON string against v1 rules.
     */
    fun validateManifest(
        rawJson: String,
        repositoryUrl: String
    ): PluginValidationResult<PluginManifest> =
        validateManifest(rawJson.toByteArray(Charsets.UTF_8), repositoryUrl)

    /**
     * Validates raw manifest JSON bytes against v1 rules, enforcing the 256 KB cap before parsing.
     */
    fun validateManifest(
        rawBytes: ByteArray,
        repositoryUrl: String
    ): PluginValidationResult<PluginManifest> {
        if (validatePublicHttpsUrl(repositoryUrl) == null) {
            return invalid(
                PluginValidationErrorCode.INVALID_REPOSITORY_URL,
                "Repository URL must be a valid https:// URL with a public hostname."
            )
        }
        if (rawBytes.size > MAX_MANIFEST_BYTES) {
            return invalid(
                PluginValidationErrorCode.MANIFEST_TOO_LARGE,
                "Manifest exceeds the 256 KB size limit (${rawBytes.size} bytes)."
            )
        }

        val raw = runCatching {
            json.decodeFromString<RawManifestDto>(rawBytes.toString(Charsets.UTF_8))
        }.getOrElse {
            return invalid(
                PluginValidationErrorCode.INVALID_JSON,
                "Manifest is not valid JSON."
            )
        }

        val formatVersion = raw.formatVersion
        if (formatVersion != SUPPORTED_FORMAT_VERSION) {
            return invalid(
                PluginValidationErrorCode.UNSUPPORTED_FORMAT_VERSION,
                "Unsupported manifest formatVersion: ${formatVersion ?: "missing"} (expected $SUPPORTED_FORMAT_VERSION)."
            )
        }

        val repoId = raw.id?.trim().orEmpty()
        if (!ID_REGEX.matches(repoId)) {
            return invalid(
                PluginValidationErrorCode.INVALID_REPOSITORY_ID,
                "Repository id must match ^[a-z0-9._-]{2,64}$."
            )
        }

        val repoName = raw.name?.trim().orEmpty()
        if (repoName.isEmpty() || repoName.length > MAX_NAME_LENGTH) {
            return invalid(
                PluginValidationErrorCode.INVALID_REPOSITORY_NAME,
                "Repository name must be 1..$MAX_NAME_LENGTH characters."
            )
        }

        val repoVersion = raw.version?.trim().orEmpty()
        if (repoVersion.isEmpty() || repoVersion.length > MAX_VERSION_LENGTH) {
            return invalid(
                PluginValidationErrorCode.INVALID_REPOSITORY_VERSION,
                "Repository version must be 1..$MAX_VERSION_LENGTH characters."
            )
        }

        val rawPlugins = raw.plugins
        if (rawPlugins.isNullOrEmpty()) {
            return invalid(
                PluginValidationErrorCode.EMPTY_PLUGINS,
                "Repository manifest must declare at least one plugin."
            )
        }
        if (rawPlugins.size > MAX_PLUGINS_PER_REPO) {
            return invalid(
                PluginValidationErrorCode.TOO_MANY_PLUGINS,
                "Repository manifest exceeds the maximum of $MAX_PLUGINS_PER_REPO plugins."
            )
        }

        val seenPluginIds = HashSet<String>(rawPlugins.size)
        val validatedPlugins = ArrayList<PluginManifestEntry>(rawPlugins.size)

        for (entry in rawPlugins) {
            val pluginId = entry.id?.trim().orEmpty()
            if (!ID_REGEX.matches(pluginId)) {
                return invalid(
                    PluginValidationErrorCode.INVALID_PLUGIN_ID,
                    "Plugin id '$pluginId' must match ^[a-z0-9._-]{2,64}$."
                )
            }
            if (!seenPluginIds.add(pluginId)) {
                return invalid(
                    PluginValidationErrorCode.DUPLICATE_PLUGIN_ID,
                    "Duplicate plugin id '$pluginId' in repository manifest."
                )
            }

            val pluginName = entry.name?.trim().orEmpty()
            if (pluginName.isEmpty() || pluginName.length > MAX_NAME_LENGTH) {
                return invalid(
                    PluginValidationErrorCode.INVALID_PLUGIN_NAME,
                    "Plugin '$pluginId' name must be 1..$MAX_NAME_LENGTH characters."
                )
            }

            val pluginVersion = entry.version?.trim().orEmpty()
            if (pluginVersion.isEmpty() || pluginVersion.length > MAX_VERSION_LENGTH) {
                return invalid(
                    PluginValidationErrorCode.INVALID_PLUGIN_VERSION,
                    "Plugin '$pluginId' version must be 1..$MAX_VERSION_LENGTH characters."
                )
            }

            val scriptUrl = entry.scriptUrl?.let { validatePublicHttpsUrl(it) }
                ?: return invalid(
                    PluginValidationErrorCode.INVALID_SCRIPT_URL,
                    "Plugin '$pluginId' scriptUrl must be a valid https:// URL with a public hostname."
                )

            val normalizedSha256 = if (entry.sha256 != null) {
                val trimmed = entry.sha256.trim()
                if (!SHA256_REGEX.matches(trimmed)) {
                    return invalid(
                        PluginValidationErrorCode.INVALID_SHA256,
                        "Plugin '$pluginId' sha256 must be a 64-character hex string."
                    )
                }
                trimmed.lowercase()
            } else {
                null
            }

            val rawTypes = entry.types
            if (rawTypes.isNullOrEmpty()) {
                return invalid(
                    PluginValidationErrorCode.INVALID_TYPES,
                    "Plugin '$pluginId' must declare at least one supported type (movie or series)."
                )
            }
            val parsedTypes = ArrayList<MediaType>(rawTypes.size)
            for (rawType in rawTypes) {
                when (rawType.trim().lowercase()) {
                    "movie" -> if (MediaType.MOVIE !in parsedTypes) parsedTypes.add(MediaType.MOVIE)
                    "series" -> if (MediaType.SERIES !in parsedTypes) parsedTypes.add(MediaType.SERIES)
                    else -> return invalid(
                        PluginValidationErrorCode.INVALID_TYPES,
                        "Plugin '$pluginId' declares unsupported type '$rawType' (allowed: movie, series)."
                    )
                }
            }

            val rawHosts = entry.hosts
            if (rawHosts.isNullOrEmpty()) {
                return invalid(
                    PluginValidationErrorCode.INVALID_HOSTS,
                    "Plugin '$pluginId' must declare at least one public host."
                )
            }
            if (rawHosts.size > MAX_HOSTS_PER_PLUGIN) {
                return invalid(
                    PluginValidationErrorCode.TOO_MANY_HOSTS,
                    "Plugin '$pluginId' exceeds the maximum of $MAX_HOSTS_PER_PLUGIN declared hosts."
                )
            }
            val parsedHosts = ArrayList<String>(rawHosts.size)
            for (rawHost in rawHosts) {
                val normalizedHost = normalizePublicHostname(rawHost)
                    ?: return invalid(
                        PluginValidationErrorCode.INVALID_HOSTS,
                        "Plugin '$pluginId' declares invalid or non-public host '$rawHost'."
                    )
                if (normalizedHost !in parsedHosts) {
                    parsedHosts.add(normalizedHost)
                }
            }

            validatedPlugins.add(
                PluginManifestEntry(
                    id = pluginId,
                    name = pluginName,
                    version = pluginVersion,
                    scriptUrl = scriptUrl,
                    sha256 = normalizedSha256,
                    types = parsedTypes,
                    hosts = parsedHosts
                )
            )
        }

        val cleanDescription = raw.description
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(MAX_DESCRIPTION_LENGTH)

        return PluginValidationResult.Valid(
            PluginManifest(
                formatVersion = formatVersion,
                id = repoId,
                name = repoName,
                version = repoVersion,
                description = cleanDescription,
                plugins = validatedPlugins
            )
        )
    }

    /**
     * Validates a fetched plugin script's byte size (<= 512 KB) and optional SHA-256 digest.
     * Returns the UTF-8 script text on success.
     */
    fun validateScriptBytes(
        scriptBytes: ByteArray,
        expectedSha256: String?
    ): PluginValidationResult<String> {
        if (scriptBytes.size > MAX_SCRIPT_BYTES) {
            return invalid(
                PluginValidationErrorCode.SCRIPT_TOO_LARGE,
                "Plugin script exceeds the 512 KB size limit (${scriptBytes.size} bytes)."
            )
        }
        if (expectedSha256 != null) {
            val trimmed = expectedSha256.trim()
            if (!SHA256_REGEX.matches(trimmed)) {
                return invalid(
                    PluginValidationErrorCode.INVALID_SHA256,
                    "Expected sha256 must be a 64-character hex string."
                )
            }
            val actual = sha256Hex(scriptBytes)
            if (!actual.equals(trimmed, ignoreCase = true)) {
                return invalid(
                    PluginValidationErrorCode.SHA256_MISMATCH,
                    "Plugin script SHA-256 does not match the manifest digest."
                )
            }
        }
        return PluginValidationResult.Valid(scriptBytes.toString(Charsets.UTF_8))
    }

    /**
     * Returns the canonical trimmed URL if it is a valid `https://` URL targeting a public hostname
     * (no userinfo, no IP literals, no localhost/LAN hosts), or `null` otherwise.
     */
    fun validatePublicHttpsUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isISOControl() || it.isWhitespace() }) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.rawUserInfo != null || uri.port > 65535 || uri.port == 0) return null
        val host = uri.host ?: return null
        if (normalizePublicHostname(host) == null) return null
        return trimmed
    }

    /**
     * Validates and normalizes an exact public hostname (lowercased ASCII/IDN).
     * Rejects wildcards (`*`), schemes, ports, paths, IPv4/IPv6 literals, localhost, and LAN suffixes.
     */
    fun normalizePublicHostname(rawHost: String): String? {
        val trimmed = rawHost.trim()
        if (trimmed.isEmpty() || trimmed.length > 253) return null
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
        if ('*' in trimmed || '/' in trimmed || ':' in trimmed || '?' in trimmed || '#' in trimmed || '@' in trimmed) {
            return null
        }
        if (trimmed.startsWith('.') || trimmed.endsWith('.') || ".." in trimmed) return null

        val ascii = runCatching { IDN.toASCII(trimmed, IDN.ALLOW_UNASSIGNED) }
            .getOrNull()
            ?.lowercase()
            ?: return null

        if (ascii.isEmpty() || ascii.length > 253) return null
        if (ascii == "localhost" || BLOCKED_HOST_SUFFIXES.any { ascii.endsWith(it) }) return null

        val labels = ascii.split('.')
        if (labels.size < 2) return null

        // Reject any numeric TLD (which also rejects dotted-quad IPv4 literals and shorthand numeric IPs).
        if (!TLD_REGEX.matches(labels.last())) return null

        for (label in labels) {
            if (!HOSTNAME_LABEL_REGEX.matches(label)) return null
        }

        return ascii
    }

    /** Computes the lowercase hex SHA-256 digest of [bytes]. */
    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val out = StringBuilder(digest.size * 2)
        for (b in digest) {
            out.append(HEX_CHARS[(b.toInt() ushr 4) and 0x0F])
            out.append(HEX_CHARS[b.toInt() and 0x0F])
        }
        return out.toString()
    }

    private fun invalid(
        code: PluginValidationErrorCode,
        message: String
    ): PluginValidationResult.Invalid = PluginValidationResult.Invalid(code, message)

    private val HEX_CHARS = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7',
        '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
    )
}
