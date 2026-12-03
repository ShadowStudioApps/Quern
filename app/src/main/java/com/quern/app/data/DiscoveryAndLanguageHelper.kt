package com.quern.app.data

import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure helpers for Step 11 features:
 * - Arabic search normalization & script detection
 * - Kids profile genre filtering
 * - "I have 1 hour" (<= 60 min) quick discovery filter
 * - "Previously on..." previous episode lookup
 * - Rich pause screen remaining & ends-at clock formatter
 */
object DiscoveryAndLanguageHelper {
    private val arabicRange = Regex("""[\u0600-\u06FF]""")
    private val arabicDiacritics = Regex("""[\u064B-\u065F\u0670\u0640]""")

    private val kidsAllowedGenres = setOf(
        "animation", "family", "kids", "children", "comedy", "adventure", "fantasy", "documentary", "music",
        "رسوم متحركة", "عائلي", "أطفال", "كوميديا", "مغامرة", "فانتازيا", "وثائقي"
    )
    private val kidsBlockedGenres = setOf(
        "horror", "thriller", "crime", "war", "western", "mystery",
        "رعب", "إثارة", "جريمة", "حرب"
    )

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

    fun isKidsSafe(item: MediaItem): Boolean {
        if (item.genres.isEmpty()) return false
        val lowerGenres = item.genres.map { it.trim().lowercase(Locale.US) }
        if (lowerGenres.any { g -> kidsBlockedGenres.any { blocked -> g.contains(blocked) } }) {
            return false
        }
        return lowerGenres.any { g -> kidsAllowedGenres.any { allowed -> g.contains(allowed) } }
    }

    fun filterForKids(items: List<MediaItem>, isKidsProfile: Boolean): List<MediaItem> =
        if (!isKidsProfile) items else items.filter(::isKidsSafe)

    fun filterRowsForKids(rows: List<CatalogRow>, isKidsProfile: Boolean): List<CatalogRow> {
        if (!isKidsProfile) return rows
        return rows.mapNotNull { row ->
            val safe = row.items.filter(::isKidsSafe)
            if (safe.isEmpty()) null else row.copy(items = safe)
        }
    }

    /**
     * Returns true if [item] fits within [maxMinutes] (used for the "I have 1 hour" filter).
     * Series episodes generally fit in <= 60 min when runtime is missing or <= maxMinutes;
     * movies require an explicit runtime <= maxMinutes.
     */
    fun fitsWithinMinutes(item: MediaItem, maxMinutes: Int = 60): Boolean {
        val parsed = SourceStreamGuard.parseRuntimeMinutes(item.runtime)
        if (parsed != null && parsed > 0) return parsed <= maxMinutes
        return item.type == MediaType.SERIES
    }

    fun filterRowsUnderMinutes(rows: List<CatalogRow>, maxMinutes: Int = 60): List<CatalogRow> =
        rows.filterNot { it.id.startsWith("collection_") }.mapNotNull { row ->
            val shortItems = row.items.filter { fitsWithinMinutes(it, maxMinutes) }
            if (shortItems.isEmpty()) null else row.copy(items = shortItems)
        }

    /**
     * Returns the episode immediately preceding [selectedEpisode] in season/episode order,
     * used to render the "Previously on..." recap card on DetailScreen.
     */
    fun findPreviousEpisode(episodes: List<Episode>, selectedEpisode: Episode?): Episode? {
        if (selectedEpisode == null || episodes.size < 2) return null
        val ordered = episodes.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
        val idx = ordered.indexOfFirst { it.id == selectedEpisode.id }
        return if (idx > 0) ordered[idx - 1] else null
    }

    /**
     * Formats `(remainingLabel, endsAtLabel)` for the cinematic pause screen.
     */
    fun formatPauseClock(
        positionMs: Long,
        durationMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        isArabic: Boolean = false
    ): Pair<String, String>? {
        if (durationMs <= 0L) return null
        val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
        val remainingMin = ((remainingMs + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
        val remLabel = if (isArabic) {
            if (remainingMin >= 60) {
                val h = remainingMin / 60
                val m = remainingMin % 60
                if (m > 0) "باقي $h س $m د" else "باقي $h ساعة"
            } else {
                "باقي $remainingMin دقيقة"
            }
        } else {
            if (remainingMin >= 60) {
                val h = remainingMin / 60
                val m = remainingMin % 60
                if (m > 0) "${h}h ${m}m left" else "${h}h left"
            } else {
                "${remainingMin}m left"
            }
        }
        val endTime = SimpleDateFormat("HH:mm", Locale.US).format(Date(nowMs + remainingMs))
        val endLabel = if (isArabic) "ينتهي الساعة $endTime" else "Ends at $endTime"
        return remLabel to endLabel
    }
}
