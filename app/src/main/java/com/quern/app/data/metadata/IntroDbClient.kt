package com.quern.app.data.metadata

import com.quern.app.data.runSuspendCatching
import com.quern.app.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToLong

data class DetectedSkipSegments(
    val recapStartMs: Long? = null,
    val recapEndMs: Long? = null,
    val introStartMs: Long? = null,
    val introEndMs: Long? = null,
    val outroStartMs: Long? = null,
    val outroEndMs: Long? = null,
    val isFallbackOutro: Boolean = false,
    val noRecap: Boolean = false,
    val noIntro: Boolean = false,
    val noOutro: Boolean = false
) {
    val isEmpty: Boolean
        get() = recapStartMs == null && introStartMs == null && outroStartMs == null

    val hasAnyInfo: Boolean
        get() = !isEmpty || noRecap || noIntro || noOutro
}

enum class ChapterSegmentKind { RECAP, INTRO, OUTRO }

@Serializable
private data class IntroDbSegmentDto(
    @SerialName("start_ms") val startMs: Double? = null,
    @SerialName("end_ms") val endMs: Double? = null,
    @SerialName("start_sec") val startSec: Double? = null,
    @SerialName("end_sec") val endSec: Double? = null
) {
    fun resolvedStartMs(): Long? = startMs?.roundToLong() ?: startSec?.let { (it * 1000.0).roundToLong() }
    fun resolvedEndMs(): Long? = endMs?.roundToLong() ?: endSec?.let { (it * 1000.0).roundToLong() }
}

@Serializable
private data class IntroDbResponseDto(
    val recap: IntroDbSegmentDto? = null,
    val intro: IntroDbSegmentDto? = null,
    val outro: IntroDbSegmentDto? = null,
    @SerialName("no_recap") val noRecap: Boolean = false,
    @SerialName("no_intro") val noIntro: Boolean = false,
    @SerialName("no_outro") val noOutro: Boolean = false
)

/**
 * Fetches community-maintained Recap / Intro / Outro timestamps from the open IntroDB metadata API
 * (no API key required, read-only, silent fallback on error/offline) and classifies embedded
 * MKV/MP4 chapter titles.
 */
class IntroDbClient(
    baseClient: OkHttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private val httpClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    // Cache key -> DetectedSkipSegments (EMPTY cached for 404/no-data so we don't re-query)
    private val cache = ConcurrentHashMap<String, DetectedSkipSegments>()
    // Series+season -> borrowed intro (NO_BORROW_SENTINEL when checked and no consensus found)
    private val seasonIntroCache = ConcurrentHashMap<String, Pair<Long, Long>>()

    suspend fun fetchSegments(
        imdbId: String?,
        mediaType: MediaType,
        season: Int?,
        episode: Int?,
        allowSiblingBorrow: Boolean = true
    ): DetectedSkipSegments? {
        val cleanImdb = imdbId?.trim()?.takeIf { it.startsWith("tt") && it.length >= 6 } ?: return null
        val isMovie = mediaType == MediaType.MOVIE
        if (!isMovie && (season == null || episode == null || season <= 0 || episode <= 0)) {
            return null
        }

        val primary = fetchSingleEpisode(cleanImdb, isMovie, season, episode)
        if (isMovie || !allowSiblingBorrow) {
            return primary?.takeIf { it.hasAnyInfo }
        }
        // Never borrow if this episode already has an intro or explicitly reports no_intro
        if (primary?.introStartMs != null || primary?.noIntro == true) {
            return primary.takeIf { it.hasAnyInfo }
        }

        val borrowedIntro = fetchBorrowedSeasonIntro(cleanImdb, season!!, episode!!)
        if (borrowedIntro == null) {
            return primary?.takeIf { it.hasAnyInfo }
        }
        val merged = (primary ?: DetectedSkipSegments()).copy(
            introStartMs = borrowedIntro.first,
            introEndMs = borrowedIntro.second
        )
        return merged.takeIf { it.hasAnyInfo }
    }

    private suspend fun fetchSingleEpisode(
        cleanImdb: String,
        isMovie: Boolean,
        season: Int?,
        episode: Int?
    ): DetectedSkipSegments? {
        val cacheKey = if (isMovie) "$cleanImdb:movie" else "$cleanImdb:$season:$episode"
        cache[cacheKey]?.let { cached ->
            return cached.takeIf { it.hasAnyInfo }
        }

        return withContext(Dispatchers.IO) {
            val encodedImdb = URLEncoder.encode(cleanImdb, "UTF-8")
            val url = if (isMovie) {
                "$BASE_URL/segments?imdb_id=$encodedImdb&is_movie=true"
            } else {
                "$BASE_URL/segments?imdb_id=$encodedImdb&season=$season&episode=$episode"
            }
            var shouldNegativeCache = false
            val parsed = runSuspendCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", "QuernTV")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 404) {
                        shouldNegativeCache = true
                        return@use null
                    }
                    if (!resp.isSuccessful) return@use null
                    shouldNegativeCache = true
                    val body = resp.body?.string().orEmpty()
                    parseIntroDbSegments(body, json)
                }
            }.getOrNull()

            if (parsed != null || shouldNegativeCache) {
                if (cache.size > MAX_CACHE_ENTRIES) cache.clear()
                cache[cacheKey] = parsed ?: DetectedSkipSegments()
            }
            parsed?.takeIf { it.hasAnyInfo }
        }
    }

    private suspend fun fetchBorrowedSeasonIntro(
        cleanImdb: String,
        season: Int,
        episode: Int
    ): Pair<Long, Long>? {
        val seasonKey = "$cleanImdb:$season"
        seasonIntroCache[seasonKey]?.let { cached ->
            return cached.takeUnless { it == NO_BORROW_SENTINEL }
        }

        val candidates = siblingEpisodeCandidates(episode)
        if (candidates.size < 2) return null

        val semaphore = Semaphore(SIBLING_CONCURRENCY)
        val siblingIntros = withTimeoutOrNull(SIBLING_TIMEOUT_MS) {
            coroutineScope {
                candidates.map { ep ->
                    async {
                        semaphore.withPermit {
                            val seg = fetchSingleEpisode(cleanImdb, isMovie = false, season = season, episode = ep)
                            if (seg != null && !seg.noIntro &&
                                seg.introStartMs != null && seg.introEndMs != null &&
                                seg.introEndMs > seg.introStartMs
                            ) {
                                seg.introStartMs to seg.introEndMs
                            } else {
                                null
                            }
                        }
                    }
                }.awaitAll().filterNotNull()
            }
        } ?: return null

        val consensus = computeBorrowedIntro(siblingIntros)
        if (seasonIntroCache.size > MAX_CACHE_ENTRIES) seasonIntroCache.clear()
        seasonIntroCache[seasonKey] = consensus ?: NO_BORROW_SENTINEL
        return consensus
    }

    companion object {
        private const val BASE_URL = "https://api.introdb.app"
        private const val MAX_CACHE_ENTRIES = 120
        private const val SIBLING_CONCURRENCY = 2
        private const val SIBLING_TIMEOUT_MS = 4_000L
        internal const val SIBLING_TOLERANCE_MS = 3_000L
        private val NO_BORROW_SENTINEL = -1L to -1L
        private val opWordPattern = Regex("""(?:^|[\s\-:_(\[])op(?:$|[\s\-:_)\]\d])""", RegexOption.IGNORE_CASE)
        private val edWordPattern = Regex("""(?:^|[\s\-:_(\[])ed(?:$|[\s\-:_)\]\d])""", RegexOption.IGNORE_CASE)

        /**
         * Returns up to 3 sibling episode numbers in the same season in priority order:
         * previous, next, then E1 (padding with episode+2/+3 only when episode == 1 so >= 2 exist).
         */
        internal fun siblingEpisodeCandidates(episode: Int): List<Int> {
            if (episode <= 0) return emptyList()
            val out = LinkedHashSet<Int>(3)
            if (episode > 1) out += episode - 1
            out += episode + 1
            if (episode != 1) out += 1
            var extra = episode + 2
            while (out.size < 2) {
                out += extra++
            }
            return out.take(3)
        }

        /**
         * Given intros from sibling episodes, returns the median `(startMs, endMs)` if at least 2
         * siblings agree within +/- 3 s on both start and end; returns null otherwise.
         * Never borrows recap or outro.
         */
        internal fun computeBorrowedIntro(intros: List<Pair<Long, Long>>): Pair<Long, Long>? {
            val valid = intros.filter { (s, e) -> s >= 0L && e > s }
            if (valid.size < 2) return null

            var bestCluster: List<Pair<Long, Long>> = emptyList()
            for (anchor in valid) {
                val cluster = valid.filter { cand ->
                    abs(cand.first - anchor.first) <= SIBLING_TOLERANCE_MS &&
                        abs(cand.second - anchor.second) <= SIBLING_TOLERANCE_MS
                }
                if (cluster.size >= 2) {
                    val minStart = cluster.minOf { it.first }
                    val maxStart = cluster.maxOf { it.first }
                    val minEnd = cluster.minOf { it.second }
                    val maxEnd = cluster.maxOf { it.second }
                    if (maxStart - minStart <= SIBLING_TOLERANCE_MS &&
                        maxEnd - minEnd <= SIBLING_TOLERANCE_MS &&
                        cluster.size > bestCluster.size
                    ) {
                        bestCluster = cluster
                    }
                }
            }
            if (bestCluster.size < 2) {
                // Fallback: pick any agreeing pair if 3-way spread exceeded tolerance
                for (i in valid.indices) {
                    for (j in i + 1 until valid.size) {
                        val a = valid[i]
                        val b = valid[j]
                        if (abs(a.first - b.first) <= SIBLING_TOLERANCE_MS &&
                            abs(a.second - b.second) <= SIBLING_TOLERANCE_MS
                        ) {
                            bestCluster = listOf(a, b)
                            break
                        }
                    }
                    if (bestCluster.size >= 2) break
                }
            }
            if (bestCluster.size < 2) return null

            val starts = bestCluster.map { it.first }.sorted()
            val ends = bestCluster.map { it.second }.sorted()
            val medianStart = medianLong(starts)
            val medianEnd = medianLong(ends)
            return if (medianStart >= 0L && medianEnd > medianStart) medianStart to medianEnd else null
        }

        private fun medianLong(sorted: List<Long>): Long {
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) {
                sorted[mid]
            } else {
                (sorted[mid - 1] + sorted[mid]) / 2L
            }
        }
        private val seasonEpisodePattern = Regex(""":(\d+):(\d+)$""")
        private val seasonEpisodeLabelPattern = Regex("""(?:^|[^a-zA-Z0-9])S0*(\d+)\s*[.\-_ ]?\s*E0*(\d+)(?:$|[^a-zA-Z0-9])""", RegexOption.IGNORE_CASE)
        private val imdbIdPattern = Regex("""\b(tt\d{5,})\b""", RegexOption.IGNORE_CASE)

        /**
         * Extracts the first valid IMDb ID (`tt...`) from any candidate ID field (e.g. `imdbId`,
         * `sourceMemoryTitle.id`, `episodeId`, `contentId`).
         */
        fun extractImdbId(vararg candidates: String?): String? {
            for (raw in candidates) {
                val match = raw?.trim()?.let { imdbIdPattern.find(it) } ?: continue
                return match.groupValues[1].lowercase()
            }
            return null
        }

        fun parseSeasonEpisode(
            episodeId: String?,
            contentId: String,
            subtitle: String? = null
        ): Pair<Int, Int>? {
            val idCandidates = listOfNotNull(
                episodeId?.takeIf { it.isNotBlank() },
                contentId.takeIf { it.isNotBlank() }
            )
            for (raw in idCandidates) {
                val match = seasonEpisodePattern.find(raw.trim()) ?: continue
                val s = match.groupValues[1].toIntOrNull()
                val e = match.groupValues[2].toIntOrNull()
                if (s != null && e != null && s > 0 && e > 0) return s to e
            }
            val labelCandidates = idCandidates + listOfNotNull(subtitle?.takeIf { it.isNotBlank() })
            for (raw in labelCandidates) {
                val match = seasonEpisodeLabelPattern.find(raw) ?: continue
                val s = match.groupValues[1].toIntOrNull()
                val e = match.groupValues[2].toIntOrNull()
                if (s != null && e != null && s > 0 && e > 0) return s to e
            }
            return null
        }

        fun parseIntroDbSegments(
            rawJson: String,
            json: Json = Json { ignoreUnknownKeys = true }
        ): DetectedSkipSegments? {
            if (rawJson.isBlank()) return null
            val dto = runCatching { json.decodeFromString<IntroDbResponseDto>(rawJson) }.getOrNull()
                ?: return null

            fun validPair(seg: IntroDbSegmentDto?): Pair<Long, Long>? {
                val start = seg?.resolvedStartMs()?.takeIf { it >= 0L } ?: return null
                val end = seg.resolvedEndMs()?.takeIf { it > start } ?: return null
                return start to end
            }

            val recap = if (dto.noRecap) null else validPair(dto.recap)
            val intro = if (dto.noIntro) null else validPair(dto.intro)
            val outroStart = if (dto.noOutro) null else dto.outro?.resolvedStartMs()?.takeIf { it >= 0L }
            val outroEnd = if (dto.noOutro) null else dto.outro?.resolvedEndMs()?.takeIf { outroStart != null && it > outroStart }

            val result = DetectedSkipSegments(
                recapStartMs = recap?.first,
                recapEndMs = recap?.second,
                introStartMs = intro?.first,
                introEndMs = intro?.second,
                outroStartMs = outroStart,
                outroEndMs = outroEnd,
                noRecap = dto.noRecap,
                noIntro = dto.noIntro,
                noOutro = dto.noOutro
            )
            return result.takeIf { it.hasAnyInfo }
        }

        /**
         * Classifies an embedded MKV/MP4 chapter title (English or Arabic) into Recap, Intro, or Outro.
         */
        fun classifyChapterTitle(rawTitle: String?): ChapterSegmentKind? {
            val lower = rawTitle?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            val arNorm = com.quern.app.data.DiscoveryAndLanguageHelper.normalizeArabic(lower)
            return when {
                lower.contains("recap") ||
                    lower.contains("previously") ||
                    lower.contains("summary") ||
                    arNorm.contains("ملخص") -> ChapterSegmentKind.RECAP
                arNorm.contains("شاره البدايه") ||
                    arNorm.contains("تتر البدايه") ||
                    arNorm.contains("مقدمه") -> ChapterSegmentKind.INTRO
                arNorm.contains("شاره النهايه") ||
                    arNorm.contains("تتر النهايه") -> ChapterSegmentKind.OUTRO
                // A bare "شارة" / "تتر" is the opening theme in Arabic releases.
                arNorm.contains("شاره") ||
                    arNorm.contains("تتر") -> ChapterSegmentKind.INTRO
                lower.contains("intro") ||
                    lower.contains("opening") ||
                    lower.contains("title sequence") ||
                    lower.contains("theme song") ||
                    opWordPattern.containsMatchIn(lower) -> ChapterSegmentKind.INTRO
                lower.contains("outro") ||
                    lower.contains("credits") ||
                    lower.contains("ending") ||
                    lower.contains("preview") ||
                    edWordPattern.containsMatchIn(lower) -> ChapterSegmentKind.OUTRO
                else -> null
            }
        }
    }
}
