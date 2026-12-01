package com.quern.app.data.plugins

import java.net.URI
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Sanitized subtitle track returned by a plugin `getStreams` call.
 */
data class PluginStreamSubtitle(
    val url: String,
    val language: String?,
    val label: String?
)

/**
 * Sanitized playable stream candidate returned by a plugin `getStreams` call.
 */
data class PluginStreamResult(
    val title: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val quality: String? = null,
    val sizeBytes: Long? = null,
    val subtitles: List<PluginStreamSubtitle> = emptyList()
)

/**
 * Sanitizes untrusted JSON returned by a plugin's `getStreams(request)` function according to
 * the v1 plugin contract in `docs/plugins-design.md`.
 */
object PluginOutputSanitizer {
    const val MAX_STREAMS: Int = 30
    const val MAX_HEADERS_PER_STREAM: Int = 8
    const val MAX_HEADER_VALUE_LENGTH: Int = 512
    const val MAX_TITLE_LENGTH: Int = 180
    const val MAX_SUBTITLES_PER_STREAM: Int = 10
    const val MAX_SIZE_BYTES: Long = 500L * 1024L * 1024L * 1024L // 500 GB

    private val ALLOWED_HEADERS_BY_LOWER: Map<String, String> = mapOf(
        "user-agent" to "User-Agent",
        "referer" to "Referer",
        "origin" to "Origin",
        "accept" to "Accept",
        "accept-language" to "Accept-Language",
        "range" to "Range"
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        coerceInputValues = true
    }

    @Serializable
    private data class RawOutputDto(
        val streams: List<RawStreamDto>? = null
    )

    @Serializable
    private data class RawStreamDto(
        val title: String? = null,
        val url: String? = null,
        val headers: Map<String, String>? = null,
        val quality: String? = null,
        val sizeBytes: Long? = null,
        val subtitles: List<RawSubtitleDto>? = null
    )

    @Serializable
    private data class RawSubtitleDto(
        val url: String? = null,
        val language: String? = null,
        val label: String? = null
    )

    /**
     * Parses and sanitizes the JSON returned by a plugin. Never throws on malformed data;
     * invalid entries are dropped and malformed JSON yields an empty list.
     */
    fun sanitize(rawJson: String): List<PluginStreamResult> {
        val parsed = runCatching { json.decodeFromString<RawOutputDto>(rawJson) }.getOrNull()
            ?: return emptyList()
        val rawStreams = parsed.streams ?: return emptyList()
        val results = ArrayList<PluginStreamResult>(minOf(rawStreams.size, MAX_STREAMS))

        for (raw in rawStreams) {
            if (results.size >= MAX_STREAMS) break
            val url = validateStreamUrl(raw.url) ?: continue
            val title = raw.title
                ?.replace("\r", " ")
                ?.replace("\n", " ")
                ?.trim()
                ?.take(MAX_TITLE_LENGTH)
                ?.takeIf { it.isNotEmpty() }
                ?: "Stream"

            val headers = sanitizeHeaders(raw.headers)
            val quality = normalizeQuality(raw.quality)
            val sizeBytes = raw.sizeBytes?.takeIf { it in 1L..MAX_SIZE_BYTES }
            val subtitles = sanitizeSubtitles(raw.subtitles)

            results.add(
                PluginStreamResult(
                    title = title,
                    url = url,
                    headers = headers,
                    quality = quality,
                    sizeBytes = sizeBytes,
                    subtitles = subtitles
                )
            )
        }
        return results
    }

    /**
     * Allows `https://` or `http://` targeting a public non-LAN hostname only.
     * Strictly rejects `file://`, `content://`, `javascript:`, `data:`, userinfo, and LAN/loopback hosts.
     */
    fun validateStreamUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.any { it.isISOControl() || it.isWhitespace() }) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        if (!uri.rawUserInfo.isNullOrEmpty()) return null
        val host = uri.host ?: return null
        if (PluginManifestValidator.normalizePublicHostname(host) == null) return null
        return trimmed
    }

    fun sanitizeHeaders(rawHeaders: Map<String, String>?): Map<String, String> {
        if (rawHeaders.isNullOrEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>(minOf(rawHeaders.size, MAX_HEADERS_PER_STREAM))
        for ((rawKey, rawValue) in rawHeaders) {
            if (out.size >= MAX_HEADERS_PER_STREAM) break
            val canonicalKey = ALLOWED_HEADERS_BY_LOWER[rawKey.trim().lowercase()] ?: continue
            val cleanValue = rawValue
                .replace("\r", "")
                .replace("\n", "")
                .trim()
                .take(MAX_HEADER_VALUE_LENGTH)
            if (cleanValue.isNotEmpty()) {
                out[canonicalKey] = cleanValue
            }
        }
        return out
    }

    fun normalizeQuality(rawQuality: String?): String? {
        val q = rawQuality?.trim()?.lowercase().orEmpty()
        if (q.isEmpty()) return null
        return when {
            "2160" in q || "4k" in q || "uhd" in q -> "4K"
            "1080" in q || "fhd" in q -> "1080p"
            "720" in q || q == "hd" -> "720p"
            "480" in q || "sd" in q -> "480p"
            else -> null
        }
    }

    private fun sanitizeSubtitles(rawSubs: List<RawSubtitleDto>?): List<PluginStreamSubtitle> {
        if (rawSubs.isNullOrEmpty()) return emptyList()
        val out = ArrayList<PluginStreamSubtitle>(minOf(rawSubs.size, MAX_SUBTITLES_PER_STREAM))
        for (sub in rawSubs) {
            if (out.size >= MAX_SUBTITLES_PER_STREAM) break
            val url = validateStreamUrl(sub.url) ?: continue
            val lang = sub.language?.trim()?.take(16)?.takeIf { it.isNotEmpty() }
            val label = sub.label?.trim()?.take(64)?.takeIf { it.isNotEmpty() }
            out.add(PluginStreamSubtitle(url = url, language = lang, label = label))
        }
        return out
    }
}
