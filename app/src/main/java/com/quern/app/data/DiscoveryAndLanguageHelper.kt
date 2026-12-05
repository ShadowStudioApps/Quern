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

    /**
     * Age-rating classification used for Kids profile filtering (max allowed age: 12 / PG / TV-PG).
     *
     * Policy for missing or unrecognized ratings:
     * - [ALLOWED]: Recognized kids-safe certification (G, PG, TV-Y, TV-Y7, TV-G, TV-PG, U, 0+..12+).
     *   Allowed unless the title also carries a hard-blocked mature genre (Horror, Adult, Erotic).
     * - [BLOCKED]: Recognized certification above the allowed age (PG-13, R, NC-17, TV-14, TV-MA,
     *   13+..18+, M, MA15+, etc.). Always blocked, even if genres include Family, Animation, or Comedy.
     * - [UNRATED_OR_UNRECOGNIZED]: Missing (`null`/blank), explicit unrated tokens (`NR`, `Unrated`,
     *   `Not Rated`), failed/pending rating lookups, or unknown strings. **Strictly fail-closed**:
     *   always excluded on Kids profiles, even when genres include `Family`, `Animation`, or `Comedy`.
     */
    enum class AgeRatingClassification {
        ALLOWED,
        BLOCKED,
        UNRATED_OR_UNRECOGNIZED
    }

    private val kidsExplicitFamilyGenres = setOf(
        "family", "kids", "children",
        "عائلي", "أطفال"
    )
    private val kidsBlockedGenres = setOf(
        "horror", "thriller", "crime", "war", "western", "mystery", "adult", "erotic",
        "رعب", "إثارة", "جريمة", "حرب"
    )
    private val kidsHardBlockedGenres = setOf(
        "horror", "adult", "erotic", "رعب"
    )

    private val allowedKidsRatings = setOf(
        "G", "PG", "TV-Y", "TVY", "TV-Y7", "TVY7", "TV-Y7-FV", "TVY7FV", "TV-G", "TVG", "TV-PG", "TVPG",
        "U", "UC", "AL", "ALL", "E", "L", "KIDS", "FAMILY",
        "0", "0+", "6", "6+", "7", "7+", "8", "8+", "9", "9+", "10", "10+", "11", "11+", "12", "12+", "12A",
        "FSK 0", "FSK 6", "FSK 12", "FSK0", "FSK6", "FSK12"
    )
    private val blockedMatureRatings = setOf(
        "PG-13", "PG13", "R", "NC-17", "NC17", "X", "XXX", "AO", "ADULT",
        "TV-14", "TV14", "TV-MA", "TVMA",
        "M", "MA", "MA15+", "MA 15+", "R15+", "R16", "R18", "R18+", "18A",
        "13", "13+", "14", "14+", "15", "15+", "16", "16+", "17", "17+", "18", "18+",
        "FSK 16", "FSK 18", "FSK16", "FSK18"
    )
    private val countryPrefixPattern = Regex("""^[A-Z]{2,3}\s*[:\-]\s*""")
    private val numericAgePattern = Regex("""^(?:FSK\s*|TV\s*-?\s*|PG\s*-?\s*)?(\d{1,2})\+?$""")

    fun classifyAgeRating(rawRating: String?): AgeRatingClassification {
        val cleaned = rawRating?.trim()?.takeIf { it.isNotEmpty() } ?: return AgeRatingClassification.UNRATED_OR_UNRECOGNIZED
        val upper = cleaned.uppercase(Locale.US).replace(Regex("""\s+"""), " ")
        val stripped = countryPrefixPattern.replace(upper, "").trim()
        val candidates = listOf(upper, stripped).distinct()

        for (token in candidates) {
            if (token in blockedMatureRatings) return AgeRatingClassification.BLOCKED
            if (token in allowedKidsRatings) return AgeRatingClassification.ALLOWED
        }
        val numMatch = numericAgePattern.matchEntire(stripped)
        if (numMatch != null) {
            val age = numMatch.groupValues[1].toIntOrNull()
            if (age != null) {
                return if (age <= 12) AgeRatingClassification.ALLOWED else AgeRatingClassification.BLOCKED
            }
        }
        return AgeRatingClassification.UNRATED_OR_UNRECOGNIZED
    }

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

    fun isKidsSafe(item: MediaItem): Boolean {
        val lowerGenres = item.genres.map { it.trim().lowercase(Locale.US) }
        return when (classifyAgeRating(item.ageRating)) {
            AgeRatingClassification.BLOCKED -> false
            AgeRatingClassification.ALLOWED ->
                lowerGenres.none { g -> kidsHardBlockedGenres.any { blocked -> g.contains(blocked) } }
            AgeRatingClassification.UNRATED_OR_UNRECOGNIZED -> false
        }
    }

    fun filterForKids(items: List<MediaItem>, isKidsProfile: Boolean): List<MediaItem> =
        if (!isKidsProfile) items else items.filter(::isKidsSafe)

    /**
     * Unified regular-search result resolution for both Standard and Kids profiles.
     */
    fun resolveRegularSearchResults(
        remoteResults: List<MediaItem>,
        localMatches: List<MediaItem>,
        isKidsProfile: Boolean
    ): List<MediaItem> {
        val merged = (remoteResults + localMatches).distinctBy { "${it.type}_${it.id}" }
        return filterForKids(merged, isKidsProfile)
    }

    /**
     * Unified actor-search result resolution applying the exact same Kids suitability policy
     * as regular search to both TMDB person credits and addon fallback results.
     */
    fun resolveActorSearchResults(
        personTitles: List<MediaItem>?,
        addonFallbackTitles: List<MediaItem>,
        isKidsProfile: Boolean
    ): List<MediaItem> {
        val raw = personTitles ?: addonFallbackTitles
        return filterForKids(raw, isKidsProfile)
    }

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
