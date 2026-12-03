package com.quern.app.data.local

import android.content.Context
import android.content.SharedPreferences
import com.quern.app.domain.model.StreamSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CodecStat(
    val successes: Int = 0,
    val failures: Int = 0,
    val lastUpdatedAt: Long = 0L
)

/**
 * Pure per-device codec/format learning rules:
 * - Extracts normalized codec/format tags from a stream.
 * - Distinguishes real decoder/container/audio-track failures from network/link errors.
 * - Computes a ranking adjustment applied globally across all movies and series on this device,
 *   so any codec that fails on this hardware drops down in the ranking automatically.
 */
object CodecLearning {
    private val dvPattern = Regex("""\b(?:dolby[\s._-]*vision|dovi|dvhe|dvh1|dv)\b""", RegexOption.IGNORE_CASE)
    private val hdr10PlusPattern = Regex("""\bhdr10(?:\s*plus\b|\+)""", RegexOption.IGNORE_CASE)
    private val hdrPattern = Regex("""\bhdr(?:10)?\b""", RegexOption.IGNORE_CASE)
    private val av1Pattern = Regex("""\b(?:av1|av01)\b""", RegexOption.IGNORE_CASE)
    private val hevcPattern = Regex("""\b(?:hevc|x265|h\.?265)\b""", RegexOption.IGNORE_CASE)
    private val h264Pattern = Regex("""\b(?:avc|x264|h\.?264)\b""", RegexOption.IGNORE_CASE)
    private val remuxPattern = Regex("""\bremux\b""", RegexOption.IGNORE_CASE)
    private val atmosPattern = Regex("""\b(?:atmos|truehd)\b""", RegexOption.IGNORE_CASE)
    private val dtsPattern = Regex("""\bdts(?:[\s._-]*(?:hd|x|ma))?\b""", RegexOption.IGNORE_CASE)
    private val uhdPattern = Regex("""\b(?:4k|2160p|uhd)\b""", RegexOption.IGNORE_CASE)

    /**
     * Extracts normalized codec/format tags present on [source].
     */
    fun extractCodecTags(source: StreamSource): Set<String> {
        val text = buildString {
            append(source.qualityBadges.joinToString(" "))
            append(' ')
            append(source.title)
            if (!source.subtitle.isNullOrBlank()) {
                append(' ')
                append(source.subtitle)
            }
        }
        if (text.isBlank()) return emptySet()

        val tags = LinkedHashSet<String>()
        if (dvPattern.containsMatchIn(text)) tags += "DV"
        if (hdr10PlusPattern.containsMatchIn(text)) {
            tags += "HDR10+"
        } else if (hdrPattern.containsMatchIn(text)) {
            tags += "HDR"
        }
        if (av1Pattern.containsMatchIn(text)) tags += "AV1"
        if (hevcPattern.containsMatchIn(text)) tags += "HEVC"
        if (h264Pattern.containsMatchIn(text)) tags += "H264"
        if (remuxPattern.containsMatchIn(text)) tags += "REMUX"
        if (atmosPattern.containsMatchIn(text)) tags += "ATMOS"
        if (dtsPattern.containsMatchIn(text)) tags += "DTS"
        if (uhdPattern.containsMatchIn(text)) tags += "4K"
        return tags
    }

    /**
     * Returns true when a Media3 PlaybackException errorCodeName indicates a device decoder,
     * container/parsing, audio-track, or video-rendering incompatibility (as opposed to a
     * transient network/HTTP/link error or a short placeholder clip).
     */
    fun isCodecOrFormatError(errorCodeName: String?): Boolean {
        val code = errorCodeName?.uppercase()?.trim().orEmpty()
        if (code.isEmpty()) return false
        if (code.contains("_IO_") || code.startsWith("IO_") ||
            code.contains("TIMEOUT") || code.contains("SHORT_DURATION")
        ) {
            return false
        }
        return code.contains("DECODER") ||
            code.contains("DECODING") ||
            code.contains("AUDIO_TRACK") ||
            code.contains("PARSING_CONTAINER") ||
            code.contains("VIDEO_FRAME") ||
            code.contains("DRM")
    }

    /**
     * Computes a global per-device ranking adjustment for [source] based on learned [stats].
     * - If any tag on [source] has net failures on this device, the worst failing tag's penalty
     *   wins (so a failing tag like DV or AV1 demotes the stream even if 4K/HEVC work fine).
     * - Otherwise, working tags provide a gentle positive boost (capped at +0.20).
     */
    fun codecScoreAdjustment(source: StreamSource, stats: Map<String, CodecStat>): Double {
        if (stats.isEmpty()) return 0.0
        val tags = extractCodecTags(source)
        if (tags.isEmpty()) return 0.0

        var worstPenalty = 0.0
        var bestBoost = 0.0
        for (tag in tags) {
            val st = stats[tag] ?: continue
            val total = st.successes + st.failures
            if (total == 0) continue
            if (st.failures > st.successes) {
                val penalty = -((st.failures * 1.5 - st.successes) / (total + 2.0)).coerceIn(0.0, 0.85)
                if (penalty < worstPenalty) worstPenalty = penalty
            } else if (st.successes > st.failures) {
                val boost = ((st.successes - st.failures).toDouble() / (total + 3.0)).coerceIn(0.0, 0.20)
                if (boost > bestBoost) bestBoost = boost
            }
        }
        return if (worstPenalty < 0.0) worstPenalty else bestBoost
    }
}

/**
 * Local per-device codec/format memory stored in SharedPreferences (never synced across devices,
 * because each TV/phone learns its own hardware decoder capabilities).
 */
class CodecMemoryStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private var cache: MutableMap<String, CodecStat> = load()

    fun snapshot(): Map<String, CodecStat> = synchronized(lock) { HashMap(cache) }

    fun recordResult(source: StreamSource, succeeded: Boolean) {
        val tags = CodecLearning.extractCodecTags(source)
        if (tags.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            for (tag in tags) {
                val cur = cache[tag] ?: CodecStat()
                cache[tag] = if (succeeded) {
                    cur.copy(successes = (cur.successes + 1).coerceAtMost(MAX_COUNT), lastUpdatedAt = now)
                } else {
                    cur.copy(failures = (cur.failures + 1).coerceAtMost(MAX_COUNT), lastUpdatedAt = now)
                }
            }
            persistLocked()
        }
    }

    fun clear() {
        synchronized(lock) {
            cache.clear()
            prefs.edit().remove(KEY_STATS_JSON).apply()
        }
    }

    private fun load(): MutableMap<String, CodecStat> {
        val raw = prefs.getString(KEY_STATS_JSON, null) ?: return HashMap()
        val parsed = runCatching { json.decodeFromString<Map<String, CodecStat>>(raw) }
            .getOrDefault(emptyMap())
        return HashMap(parsed)
    }

    private fun persistLocked() {
        val encoded = runCatching { json.encodeToString<Map<String, CodecStat>>(cache) }
            .getOrNull() ?: return
        prefs.edit().putString(KEY_STATS_JSON, encoded).apply()
    }

    companion object {
        private const val PREFS_NAME = "quern_device_codec_memory_v1"
        private const val KEY_STATS_JSON = "codec_stats_map"
        private const val MAX_COUNT = 500
    }
}
