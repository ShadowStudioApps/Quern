package com.quern.app.data.metadata

import com.quern.app.data.runSuspendCatching
import com.quern.app.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

data class DetectedSkipSegments(
    val recapStartMs: Long? = null,
    val recapEndMs: Long? = null,
    val introStartMs: Long? = null,
    val introEndMs: Long? = null,
    val outroStartMs: Long? = null,
    val outroEndMs: Long? = null,
    val isFallbackOutro: Boolean = false
) {
    val isEmpty: Boolean
        get() = recapStartMs == null && introStartMs == null && outroStartMs == null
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
    val outro: IntroDbSegmentDto? = null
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

    // Cache key -> DetectedSkipSegments (EMPTY_SENTINEL cached for 404/no-data so we don't re-query)
    private val cache = ConcurrentHashMap<String, DetectedSkipSegments>()

    suspend fun fetchSegments(
        imdbId: String?,
        mediaType: MediaType,
        season: Int?,
        episode: Int?
    ): DetectedSkipSegments? {
        val cleanImdb = imdbId?.trim()?.takeIf { it.startsWith("tt") && it.length >= 6 } ?: return null
        val isMovie = mediaType == MediaType.MOVIE
        if (!isMovie && (season == null || episode == null || season <= 0 || episode <= 0)) {
            return null
        }

        val cacheKey = if (isMovie) "$cleanImdb:movie" else "$cleanImdb:$season:$episode"
        cache[cacheKey]?.let { cached ->
            return cached.takeUnless { it.isEmpty }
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
            parsed?.takeUnless { it.isEmpty }
        }
    }

    companion object {
        private const val BASE_URL = "https://api.introdb.app"
        private const val MAX_CACHE_ENTRIES = 120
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

            val recap = validPair(dto.recap)
            val intro = validPair(dto.intro)
            val outroStart = dto.outro?.resolvedStartMs()?.takeIf { it >= 0L }
            val outroEnd = dto.outro?.resolvedEndMs()?.takeIf { outroStart != null && it > outroStart }

            val result = DetectedSkipSegments(
                recapStartMs = recap?.first,
                recapEndMs = recap?.second,
                introStartMs = intro?.first,
                introEndMs = intro?.second,
                outroStartMs = outroStart,
                outroEndMs = outroEnd
            )
            return result.takeUnless { it.isEmpty }
        }

        /**
         * Classifies an embedded MKV/MP4 chapter title into Recap, Intro, or Outro.
         */
        fun classifyChapterTitle(rawTitle: String?): ChapterSegmentKind? {
            val lower = rawTitle?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            return when {
                lower.contains("recap") ||
                    lower.contains("previously") ||
                    lower.contains("summary") -> ChapterSegmentKind.RECAP
                lower.contains("intro") ||
                    lower.contains("opening") ||
                    lower.contains("title sequence") ||
                    lower.contains("theme song") ||
                    lower == "op" ||
                    lower.startsWith("op ") ||
                    lower.endsWith(" op") -> ChapterSegmentKind.INTRO
                lower.contains("outro") ||
                    lower.contains("credits") ||
                    lower.contains("ending") ||
                    lower.contains("preview") ||
                    lower == "ed" ||
                    lower.startsWith("ed ") ||
                    lower.endsWith(" ed") -> ChapterSegmentKind.OUTRO
                else -> null
            }
        }
    }
}
