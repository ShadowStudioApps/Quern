package com.quern.app.data

import com.quern.app.data.DiscoveryAndLanguageHelper.AgeRatingClassification
import com.quern.app.data.local.InMemoryKidsRatingCache
import com.quern.app.data.metadata.TmdbClient
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.TmdbConfig
import com.quern.app.domain.model.WatchProgress
import com.quern.app.player.SeriesPlaybackPolicy
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KidsModeLeaksRegressionTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private fun makeTmdbClient(bodyForPath: (String) -> String): TmdbClient {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                val body = bodyForPath(path)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        return TmdbClient(
            httpClient = client,
            json = json,
            vault = null,
            configOverride = { TmdbConfig(apiKey = "synthetic-key", language = "en-US") },
            ratingCache = InMemoryKidsRatingCache()
        )
    }

    @Test
    fun noUsMoviePicksStrictestCountryRatingAndBlocksKids() = runBlocking {
        val tmdb = makeTmdbClient {
            """
            {
              "results": [
                { "iso_3166_1": "EG", "release_dates": [ { "certification": "G" } ] },
                { "iso_3166_1": "SA", "release_dates": [ { "certification": "PG-13" } ] }
              ]
            }
            """.trimIndent()
        }

        val cert = tmdb.fetchAgeRating(tmdbId = 101, type = MediaType.MOVIE)
        assertEquals("PG-13", cert)
        assertEquals(AgeRatingClassification.BLOCKED, DiscoveryAndLanguageHelper.classifyAgeRating(cert))
        assertFalse(
            DiscoveryAndLanguageHelper.isKidsSafe(
                MediaItem(id = "tmdb:movie:101", title = "Mixed Countries", type = MediaType.MOVIE, ageRating = cert)
            )
        )
    }

    @Test
    fun noUsMovieWithOnlyUnknownTokenReturnsNullUnrated() = runBlocking {
        val tmdb = makeTmdbClient {
            """
            {
              "results": [
                { "iso_3166_1": "XX", "release_dates": [ { "certification": "ZZ-UNKNOWN" } ] }
              ]
            }
            """.trimIndent()
        }

        val cert = tmdb.fetchAgeRating(tmdbId = 102, type = MediaType.MOVIE)
        assertNull(cert)
        assertEquals(AgeRatingClassification.UNRATED_OR_UNRECOGNIZED, DiscoveryAndLanguageHelper.classifyAgeRating(cert))
        assertFalse(
            DiscoveryAndLanguageHelper.isKidsSafe(
                MediaItem(id = "tmdb:movie:102", title = "Unknown Token", type = MediaType.MOVIE, ageRating = cert)
            )
        )
    }

    @Test
    fun usRatingTakesPrecedenceWhenPresentAndTvStrictestAppliesWithoutUs() {
        val tmdb = makeTmdbClient { """{"results":[]}""" }

        val movieWithUs = json.parseToJsonElement(
            """
            [
              { "iso_3166_1": "DE", "release_dates": [ { "certification": "16" } ] },
              { "iso_3166_1": "US", "release_dates": [ { "certification": "PG" } ] }
            ]
            """.trimIndent()
        ).jsonArray
        assertEquals("PG", tmdb.extractMovieCertificationFromResults(movieWithUs))

        val tvNoUs = json.parseToJsonElement(
            """
            [
              { "iso_3166_1": "EG", "rating": "G" },
              { "iso_3166_1": "SG", "rating": "NC16" }
            ]
            """.trimIndent()
        ).jsonArray
        assertEquals("NC16", tmdb.extractTvContentRatingFromResults(tvNoUs))
    }

    @Test
    fun nonUsTokensAreClassifiedCorrectly() {
        val expectedAllowed = listOf("PG12", "R12", "K-12", "C", "C8", "12A", "+12")
        for (token in expectedAllowed) {
            assertEquals("Expected ALLOWED for $token", AgeRatingClassification.ALLOWED, DiscoveryAndLanguageHelper.classifyAgeRating(token))
        }

        val expectedBlocked = listOf(
            "R15", "R18", "+13", "+15", "+18", "13+",
            "MA-17", "TV-MA", "K-16",
            "C13", "C16", "C18",
            "18SG", "18SX", "NC16", "M18",
            "14", "19"
        )
        for (token in expectedBlocked) {
            assertEquals("Expected BLOCKED for $token", AgeRatingClassification.BLOCKED, DiscoveryAndLanguageHelper.classifyAgeRating(token))
        }
    }

    @Test
    fun kidsContinueWatchingHidesRAndUnverifiedKeepsGWhileStandardSeesEverything() = runBlocking {
        val tmdb = makeTmdbClient { path ->
            when {
                path.endsWith("/movie/201/release_dates") ->
                    """{ "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "R" } ] } ] }"""
                path.endsWith("/movie/202/release_dates") ->
                    """{ "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "G" } ] } ] }"""
                else -> """{ "results": [] }"""
            }
        }

        val rProgress = WatchProgress(
            contentId = "tmdb:movie:201",
            type = MediaType.MOVIE,
            title = "Mature Movie",
            posterUrl = null,
            backdropUrl = null,
            positionMs = 600_000L,
            durationMs = 3_600_000L,
            updatedAt = 300L
        )
        val gProgress = WatchProgress(
            contentId = "tmdb:movie:202",
            type = MediaType.MOVIE,
            title = "Kids Movie",
            posterUrl = null,
            backdropUrl = null,
            positionMs = 600_000L,
            durationMs = 3_600_000L,
            updatedAt = 200L
        )
        val unverifiedProgress = WatchProgress(
            contentId = "tmdb:movie:203",
            type = MediaType.MOVIE,
            title = "Unrated Movie",
            posterUrl = null,
            backdropUrl = null,
            positionMs = 600_000L,
            durationMs = 3_600_000L,
            updatedAt = 100L
        )
        val history = listOf(rProgress, gProgress, unverifiedProgress)

        val candidates = history.map { SeriesPlaybackPolicy.continueWatchingDetailItem(it) }
        val enriched = tmdb.enrichMissingAgeRatingsForKids(candidates, maxLookups = 10, allowNetwork = true)
        val resolvedByCardKey = history.indices.associate { idx ->
            SeriesPlaybackPolicy.continueWatchingCardKey(history[idx]) to enriched[idx]
        }

        // Kids profile: hides R and unverified, keeps only G (without mutating/deleting history)
        val kidsFiltered = DiscoveryAndLanguageHelper.filterContinueWatchingForKids(
            history = history,
            isKidsProfile = true,
            resolvedItemsByCardKey = resolvedByCardKey
        )
        assertEquals(listOf("tmdb:movie:202"), kidsFiltered.map { it.contentId })
        assertEquals(3, history.size)

        // Hero Resume on Kids profile also hides R and keeps G
        val kidsByBaseId = kidsFiltered.associateBy { SeriesPlaybackPolicy.continueWatchingTitleId(it) }
        assertNull(SeriesPlaybackPolicy.resolveHeroResumeState(candidates[0], kidsByBaseId))
        assertNotNull(SeriesPlaybackPolicy.resolveHeroResumeState(candidates[1], kidsByBaseId))
        assertNull(SeriesPlaybackPolicy.resolveHeroResumeState(candidates[2], kidsByBaseId))

        // Standard profile: sees everything
        val standardFiltered = DiscoveryAndLanguageHelper.filterContinueWatchingForKids(
            history = history,
            isKidsProfile = false,
            resolvedItemsByCardKey = emptyMap()
        )
        assertEquals(listOf("tmdb:movie:201", "tmdb:movie:202", "tmdb:movie:203"), standardFiltered.map { it.contentId })
    }

    @Test
    fun stricterGenreFallbackBlocksFamilyCombinationsAndUnrecognizedNonBlankRatings() {
        // Family + Adventure unrated -> hidden
        val familyAdventure = MediaItem(
            id = "tmdb:movie:301",
            title = "Synthetic Item 1",
            type = MediaType.MOVIE,
            ageRating = null,
            genres = listOf("Family", "Adventure")
        )
        assertFalse(DiscoveryAndLanguageHelper.isKidsSafe(familyAdventure))

        // Family + Comedy unrated -> hidden
        val familyComedy = MediaItem(
            id = "tmdb:movie:302",
            title = "Synthetic Item 2",
            type = MediaType.MOVIE,
            ageRating = null,
            genres = listOf("Family", "Comedy")
        )
        assertFalse(DiscoveryAndLanguageHelper.isKidsSafe(familyComedy))

        // Animation + Family unrated -> shown (with genre fallback)
        val animationFamily = MediaItem(
            id = "tmdb:movie:303",
            title = "Synthetic Item 3",
            type = MediaType.MOVIE,
            ageRating = null,
            genres = listOf("Animation", "Family")
        )
        val afDecision = DiscoveryAndLanguageHelper.evaluateKidsSafety(animationFamily)
        assertTrue(afDecision.allowed)
        assertTrue(afDecision.usedGenreFallback)

        // Kids unrated -> shown (with genre fallback)
        val kidsOnly = MediaItem(
            id = "tmdb:series:304",
            title = "Synthetic Item 4",
            type = MediaType.SERIES,
            ageRating = null,
            genres = listOf("Kids")
        )
        val kidsDecision = DiscoveryAndLanguageHelper.evaluateKidsSafety(kidsOnly)
        assertTrue(kidsDecision.allowed)
        assertTrue(kidsDecision.usedGenreFallback)

        // Non-blank unrecognized rating NEVER uses genre fallback (even with Animation + Family + Kids)
        val unrecognizedRated = MediaItem(
            id = "tmdb:movie:305",
            title = "Synthetic Item 5",
            type = MediaType.MOVIE,
            ageRating = "CUSTOM-REGIONAL-X",
            genres = listOf("Animation", "Family", "Kids")
        )
        val unrecDecision = DiscoveryAndLanguageHelper.evaluateKidsSafety(unrecognizedRated)
        assertFalse(unrecDecision.allowed)
        assertFalse(unrecDecision.usedGenreFallback)

        // Any BLOCKED rating still wins over Animation + Family + Kids
        val blockedRated = MediaItem(
            id = "tmdb:movie:306",
            title = "Synthetic Item 6",
            type = MediaType.MOVIE,
            ageRating = "PG-13",
            genres = listOf("Animation", "Family", "Kids")
        )
        assertFalse(DiscoveryAndLanguageHelper.isKidsSafe(blockedRated))
    }
}
