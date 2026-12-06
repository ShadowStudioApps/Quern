package com.quern.app.data

import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure helpers for:
 * - Arabic search normalization & script detection
 * - "Previously on..." previous episode lookup
 * - Rich pause screen remaining & ends-at clock formatter
 */
object DiscoveryAndLanguageHelper {
    private val arabicRange = Regex("""[\u0600-\u06FF]""")
    private val arabicDiacritics = Regex("""[\u064B-\u065F\u0670\u0640]""")

    fun containsArabic(text: String?): Boolean =
        !text.isNullOrBlank() && arabicRange.containsMatchIn(text)

    /**
     * Normalizes Arabic text for resilient search matching:
     * strips Tashkeel/Tatweel, unifies Alef variants (أ/إ/آ -> ا),
     * Taa Marbuta (ة -> ه), and Alef Maksura (ى -> ي).
     */
    fun normalizeArabic(text: String): String {
        val stripped = arabicDiacritics.replace(text, "")
        val sb = StringBuilder(stripped.length)
        for (ch in stripped) {
            sb.append(
                when (ch) {
                    'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                    'ة' -> 'ه'
                    'ى' -> 'ي'
                    'ؤ' -> 'و'
                    'ئ' -> 'ي'
                    else -> ch.lowercaseChar()
                }
            )
        }
        return sb.toString().trim()
    }

    fun matchesNormalizedQuery(candidateTitle: String, query: String): Boolean {
        val normQuery = normalizeArabic(query)
        if (normQuery.isEmpty()) return true
        val normCandidate = normalizeArabic(candidateTitle)
        return normCandidate.contains(normQuery)
    }

    /**
     * Returns a normalized Arabic fallback query when [query] contains Arabic text and
     * normalization produces a distinct non-blank query; returns null for English,
     * non-Arabic, or already-normalized Arabic queries so no extra requests are made.
     */
    fun normalizedArabicFallbackQuery(query: String): String? {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || !containsArabic(trimmed)) return null
        val normalized = normalizeArabic(trimmed)
        if (normalized.isEmpty() || normalized == trimmed) return null
        return normalized
    }

    fun resolveRegularSearchResults(
        remoteResults: List<MediaItem>,
        localMatches: List<MediaItem>
    ): List<MediaItem> = (remoteResults + localMatches).distinctBy { "${it.type}_${it.id}" }

    fun resolveActorSearchResults(
        personTitles: List<MediaItem>?,
        addonFallbackTitles: List<MediaItem>
    ): List<MediaItem> = personTitles ?: addonFallbackTitles

    fun findPreviousEpisode(episodes: List<Episode>, selectedEpisode: Episode?): Episode? {
        if (selectedEpisode == null || episodes.size < 2) return null
        val ordered = episodes.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
        val idx = ordered.indexOfFirst { it.id == selectedEpisode.id }
        return if (idx > 0) ordered[idx - 1] else null
    }

    /**
     * Formats remaining time and estimated end clock for the rich pause overlay.
     * Example: ("42m left", "Ends at 10:15 PM") or ("باقي 42 دقيقة", "ينتهي الساعة 10:15 م").
     */
    fun formatPauseClock(
        positionMs: Long,
        durationMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        isArabic: Boolean
    ): Pair<String, String>? {
        if (durationMs <= 0L) return null
        val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
        val totalMin = (remainingMs / 60_000L).coerceAtLeast(1L)
        val hrs = totalMin / 60L
        val mins = totalMin % 60L
        val remainingLabel = if (isArabic) {
            when {
                hrs > 0 && mins > 0 -> "باقي ${hrs}س ${mins}د"
                hrs > 0 -> "باقي ${hrs} ساعة"
                else -> "باقي $mins دقيقة"
            }
        } else {
            when {
                hrs > 0 && mins > 0 -> "${hrs}h ${mins}m left"
                hrs > 0 -> "${hrs}h left"
                else -> "${mins}m left"
            }
        }
        val locale = if (isArabic) Locale("ar") else Locale.US
        val clock = SimpleDateFormat("h:mm a", locale).format(Date(nowMs + remainingMs))
        val endsLabel = if (isArabic) "ينتهي الساعة $clock" else "Ends at $clock"
        return remainingLabel to endsLabel
    }
}
