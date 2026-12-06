package com.quern.app.data.metadata

import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.TmdbConfig
import com.quern.app.domain.model.TmdbHomeRowSpec
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Isolated regression tests through the real [TmdbClient] search and actor-search data paths
 * using realistic TMDB JSON payloads that omit certifications on `/search/multi` and
 * `/person/{id}/combined_credits` and resolve them via `/movie/{id}/release_dates` and
 * `/tv/{id}/content_ratings`.
 */
class TmdbKidsSearchRegressionTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private fun buildClient(
        handler: (path: String) -> Pair<Int, String>
    ): Pair<TmdbClient, CopyOnWriteArrayList<String>> {
        val requestedPaths = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                requestedPaths += path
                val (code, body) = handler(path)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "Error")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val tmdb = TmdbClient(
            httpClient = client,
            json = json,
            vault = null,
            configOverride = { TmdbConfig(apiKey = "synthetic-test-key", language = "en-US") }
        )
        return tmdb to requestedPaths
    }

    @Test
    fun regularSearch_kidsResolvesRatingsCachesAndFailsClosed_standardSkipsRatingRequests(): Unit = runBlocking {
        val (tmdb, paths) = buildClient { path ->
            when {
                path.endsWith("/search/multi") -> 200 to """
                    {
                      "results": [
                        { "id": 101, "media_type": "movie", "title": "Family Mature Film", "genre_ids": [10751, 35], "release_date": "2024-05-01" },
                        { "id": 102, "media_type": "movie", "title": "Eligible Kids Adventure", "genre_ids": [12, 16], "release_date": "2024-06-01" },
                        { "id": 103, "media_type": "tv", "name": "Eligible Kids Show", "genre_ids": [16, 35], "first_air_date": "2024-07-01" },
                        { "id": 104, "media_type": "movie", "title": "Animation Lookup Failed", "genre_ids": [16], "release_date": "2024-08-01" }
                      ]
                    }
                """.trimIndent()
                path.endsWith("/movie/101/release_dates") -> 200 to """
                    { "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "PG-13" } ] } ] }
                """.trimIndent()
                path.endsWith("/movie/102/release_dates") -> 200 to """
                    { "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "PG" } ] } ] }
                """.trimIndent()
                path.endsWith("/tv/103/content_ratings") -> 200 to """
                    { "results": [ { "iso_3166_1": "US", "rating": "TV-Y7" } ] }
                """.trimIndent()
                path.endsWith("/movie/104/release_dates") -> 500 to """{"status_message":"Server error"}"""
                else -> 404 to "{}"
            }
        }

        // 1. Standard profile retains all 4 results with ZERO rating endpoint calls
        val standardResults = tmdb.searchForProfile("adventure", isKidsProfile = false)
        assertEquals(
            listOf("tmdb:movie:101", "tmdb:movie:102", "tmdb:series:103", "tmdb:movie:104"),
            standardResults.map { it.id }
        )
        assertTrue(
            "Standard profile must not issue extra rating lookups",
            paths.none { it.contains("/release_dates") || it.contains("/content_ratings") }
        )

        // 2. Kids profile resolves ratings: excludes Family-tagged PG-13 (101) & lookup failure (104), keeps PG (102) & TV-Y7 (103)
        paths.clear()
        val kidsResults = tmdb.searchForProfile("adventure", isKidsProfile = true)
        assertEquals(
            listOf("tmdb:movie:102", "tmdb:series:103"),
            kidsResults.map { it.id }
        )
        assertEquals(
            listOf("PG", "TV-Y7"),
            kidsResults.map { it.ageRating }
        )
        assertEquals(3, paths.count { it.contains("/release_dates") })
        assertEquals(1, paths.count { it.contains("/content_ratings") })

        // 3. Repeated Kids search uses cached ratings for 101/102/103 (only uncached failed 104 is retried)
        paths.clear()
        val secondKidsResults = tmdb.searchForProfile("adventure", isKidsProfile = true)
        assertEquals(listOf("tmdb:movie:102", "tmdb:series:103"), secondKidsResults.map { it.id })
        assertTrue(paths.none { it.endsWith("/movie/101/release_dates") })
        assertTrue(paths.none { it.endsWith("/movie/102/release_dates") })
        assertTrue(paths.none { it.endsWith("/tv/103/content_ratings") })
        assertEquals(1, paths.count { it.endsWith("/movie/104/release_dates") })
    }

    @Test
    fun actorSearch_kidsResolvesRatingsAndFailsClosed_standardSkipsRatingRequests(): Unit = runBlocking {
        val (tmdb, paths) = buildClient { path ->
            when {
                path.endsWith("/search/person") -> 200 to """
                    { "results": [ { "id": 77, "name": "Alex Rivera", "known_for": [] } ] }
                """.trimIndent()
                path.endsWith("/person/77/combined_credits") -> 200 to """
                    {
                      "cast": [
                        { "id": 201, "media_type": "movie", "title": "Family R-Rated Film", "genre_ids": [10751, 35], "release_date": "2024-09-01" },
                        { "id": 202, "media_type": "movie", "title": "Eligible G Film", "genre_ids": [16], "release_date": "2024-08-01" },
                        { "id": 203, "media_type": "tv", "name": "Animation TV Lookup Failed", "genre_ids": [16], "first_air_date": "2024-07-01" }
                      ],
                      "crew": []
                    }
                """.trimIndent()
                path.endsWith("/movie/201/release_dates") -> 200 to """
                    { "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "R" } ] } ] }
                """.trimIndent()
                path.endsWith("/movie/202/release_dates") -> 200 to """
                    { "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "G" } ] } ] }
                """.trimIndent()
                path.endsWith("/tv/203/content_ratings") -> 503 to """{"status_message":"Unavailable"}"""
                else -> 404 to "{}"
            }
        }

        // Standard profile retains all 3 credits with zero rating lookups
        val standardPerson = tmdb.personTitlesForProfile("Alex Rivera", 77, isKidsProfile = false)
        assertNotNull(standardPerson)
        assertEquals(
            listOf("tmdb:movie:201", "tmdb:movie:202", "tmdb:series:203"),
            standardPerson!!.second.map { it.id }
        )
        assertTrue(paths.none { it.contains("/release_dates") || it.contains("/content_ratings") })

        // Kids profile excludes R-rated Family movie (201) and failed TV lookup (203), keeps G movie (202)
        paths.clear()
        val kidsPerson = tmdb.personTitlesForProfile("Alex Rivera", 77, isKidsProfile = true)
        assertNotNull(kidsPerson)
        assertEquals(listOf("tmdb:movie:202"), kidsPerson!!.second.map { it.id })
        assertEquals(listOf("G"), kidsPerson.second.map { it.ageRating })
    }

    @Test
    fun kidsRatingLookupsAreStrictlyBounded(): Unit = runBlocking {
        val manyItemsJson = (1..50).joinToString(",") { id ->
            """{ "id": $id, "media_type": "movie", "title": "Movie $id", "genre_ids": [16], "release_date": "2024-01-01" }"""
        }
        val (tmdb, paths) = buildClient { path ->
            when {
                path.endsWith("/search/multi") -> 200 to """{ "results": [$manyItemsJson] }"""
                path.contains("/release_dates") -> 200 to """
                    { "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "PG" } ] } ] }
                """.trimIndent()
                else -> 404 to "{}"
            }
        }

        val results = tmdb.searchForProfile("movie", isKidsProfile = true)
        val ratingRequests = paths.count { it.contains("/release_dates") }
        assertEquals(TmdbClient.MAX_KIDS_SEARCH_LOOKUPS, ratingRequests)
        assertEquals(TmdbClient.MAX_KIDS_SEARCH_LOOKUPS, results.size)
    }

    @Test
    fun homeCatalogRow_kidsResolvesRatingsCachesAndExcludesUnresolved_standardSkipsRatingRequests(): Unit = runBlocking {
        val spec = TmdbHomeRowSpec(
            key = "tmdb_trending_movies",
            title = "Trending Movies",
            path = "/trending/movie/week",
            mediaType = MediaType.MOVIE
        )
        val (tmdb, paths) = buildClient { path ->
            when {
                path.endsWith("/trending/movie/week") -> 200 to """
                    {
                      "results": [
                        { "id": 401, "title": "Kids Friendly Hit", "genre_ids": [16, 12], "release_date": "2024-03-01" },
                        { "id": 402, "title": "Family Mature Drama", "genre_ids": [10751, 18], "release_date": "2024-04-01" },
                        { "id": 403, "title": "Unrated Animation Special", "genre_ids": [16], "release_date": "2024-05-01" }
                      ]
                    }
                """.trimIndent()
                path.endsWith("/movie/401/release_dates") -> 200 to """
                    { "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "PG" } ] } ] }
                """.trimIndent()
                path.endsWith("/movie/402/release_dates") -> 200 to """
                    { "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "PG-13" } ] } ] }
                """.trimIndent()
                path.endsWith("/movie/403/release_dates") -> 200 to """{ "results": [] }"""
                else -> 404 to "{}"
            }
        }

        // Standard profile: all 3 movies returned with ZERO rating lookups
        val standardRow = tmdb.fetchHomeCatalogRow(spec, isKidsProfile = false)
        assertNotNull(standardRow)
        assertEquals(
            listOf("tmdb:movie:401", "tmdb:movie:402", "tmdb:movie:403"),
            standardRow!!.items.map { it.id }
        )
        assertTrue(paths.none { it.contains("/release_dates") })

        // Kids profile: fetchHomeCatalogRow returns immediately (cache-only, 0 rating calls),
        // then progressive enrichMissingAgeRatingsForKids resolves ratings, keeps PG (401), excludes PG-13 (402) and unrated Animation (403)
        paths.clear()
        val initialKidsRow = tmdb.fetchHomeCatalogRow(spec, isKidsProfile = true)
        assertNotNull(initialKidsRow)
        assertEquals(0, paths.count { it.contains("/release_dates") })
        val enriched = tmdb.enrichMissingAgeRatingsForKids(initialKidsRow!!.items, maxLookups = 400, allowNetwork = true)
        val safeItems = com.quern.app.data.DiscoveryAndLanguageHelper.filterForKids(enriched, isKidsProfile = true)
        assertEquals(listOf("tmdb:movie:401"), safeItems.map { it.id })
        assertEquals(3, paths.count { it.contains("/release_dates") })

        // Second Kids Home load reuses cached ratings immediately (0 extra rating calls, even for cached "no rating" 403)
        paths.clear()
        val cachedKidsRow = tmdb.fetchHomeCatalogRow(spec, isKidsProfile = true)
        assertNotNull(cachedKidsRow)
        val cachedSafe = com.quern.app.data.DiscoveryAndLanguageHelper.filterForKids(cachedKidsRow!!.items, isKidsProfile = true)
        assertEquals(listOf("tmdb:movie:401"), cachedSafe.map { it.id })
        val secondPass = tmdb.enrichMissingAgeRatingsForKids(cachedKidsRow.items, maxLookups = 400, allowNetwork = true)
        assertEquals(listOf("tmdb:movie:401"), com.quern.app.data.DiscoveryAndLanguageHelper.filterForKids(secondPass, isKidsProfile = true).map { it.id })
        assertEquals(0, paths.count { it.contains("/release_dates") })
    }

    @Test
    fun delayedRatingResponse_settlesWithinOkHttpDeadlineAndHidesUnresolvedTitles(): Unit = runBlocking {
        val observedTimeoutNanos = AtomicLong(0L)
        val slowCallCancelled = AtomicBoolean(false)
        val deadlineMs = 350L

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                if (path.contains("/release_dates")) {
                    observedTimeoutNanos.set(chain.call().timeout().timeoutNanos())
                }
                when {
                    path.endsWith("/search/multi") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            """
                            {
                              "results": [
                                { "id": 301, "media_type": "movie", "title": "Fast Eligible Movie", "genre_ids": [16], "release_date": "2024-01-01" },
                                { "id": 302, "media_type": "movie", "title": "Slow Animation Movie", "genre_ids": [16], "release_date": "2024-01-02" }
                              ]
                            }
                            """.trimIndent().toResponseBody("application/json".toMediaType())
                        )
                        .build()
                    path.endsWith("/movie/301/release_dates") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            """{ "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "PG" } ] } ] }"""
                                .toResponseBody("application/json".toMediaType())
                        )
                        .build()
                    path.endsWith("/movie/302/release_dates") -> {
                        val waitEnd = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(3_000L)
                        while (System.nanoTime() < waitEnd) {
                            if (chain.call().isCanceled()) {
                                slowCallCancelled.set(true)
                                throw IOException("Canceled")
                            }
                            Thread.sleep(20L)
                        }
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(
                                """{ "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "G" } ] } ] }"""
                                    .toResponseBody("application/json".toMediaType())
                            )
                            .build()
                    }
                    else -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("{}".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
            .build()

        val tmdb = TmdbClient(
            httpClient = client,
            json = json,
            vault = null,
            configOverride = { TmdbConfig(apiKey = "synthetic-test-key", language = "en-US") },
            ratingLookupTimeoutMs = deadlineMs
        )

        val startedMs = System.currentTimeMillis()
        val results = tmdb.searchForProfile("test", isKidsProfile = true)
        val elapsedMs = System.currentTimeMillis() - startedMs

        // Enforced directly on the OkHttp call itself
        assertEquals(TimeUnit.MILLISECONDS.toNanos(deadlineMs), observedTimeoutNanos.get())
        // Settled well before the 3000ms delayed response
        assertTrue("Expected search to settle within deadline (elapsed=${elapsedMs}ms)", elapsedMs < 1_500L)
        // Fast eligible title is visible; delayed unresolved Family title stays hidden
        assertEquals(listOf("tmdb:movie:301"), results.map { it.id })
        // Give the background thread a moment to observe call cancellation
        Thread.sleep(60L)
        assertTrue("Delayed OkHttp call should be cancelled once deadline expires", slowCallCancelled.get())
    }

    @Test
    fun cancellingSearch_cancelsInFlightOkHttpRatingCalls(): Unit = runBlocking {
        val ratingCallStarted = CountDownLatch(1)
        val ratingCallCancelled = CountDownLatch(1)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                when {
                    path.endsWith("/search/multi") -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            """
                            {
                              "results": [
                                { "id": 501, "media_type": "movie", "title": "In-Flight Movie", "genre_ids": [10751], "release_date": "2024-01-01" }
                              ]
                            }
                            """.trimIndent().toResponseBody("application/json".toMediaType())
                        )
                        .build()
                    path.endsWith("/movie/501/release_dates") -> {
                        ratingCallStarted.countDown()
                        val waitEnd = System.nanoTime() + TimeUnit.SECONDS.toNanos(5L)
                        while (System.nanoTime() < waitEnd) {
                            if (chain.call().isCanceled()) {
                                ratingCallCancelled.countDown()
                                throw IOException("Canceled")
                            }
                            Thread.sleep(15L)
                        }
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("""{ "results": [] }""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    else -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("{}".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
            .build()

        val tmdb = TmdbClient(
            httpClient = client,
            json = json,
            vault = null,
            configOverride = { TmdbConfig(apiKey = "synthetic-test-key", language = "en-US") }
        )

        val job = launch(Dispatchers.Default) {
            tmdb.searchForProfile("inflight", isKidsProfile = true)
        }
        assertTrue("Rating call should start", ratingCallStarted.await(2, TimeUnit.SECONDS))
        job.cancel()
        assertTrue("Cancelling search must cancel obsolete OkHttp rating call", ratingCallCancelled.await(2, TimeUnit.SECONDS))
    }

    @Test
    fun imdbOnlyAddonItem_resolvesViaFindAndCachesNegativeNoRating(): Unit = runBlocking {
        val (tmdb, paths) = buildClient { path ->
            when {
                path.endsWith("/find/tt1000001") -> 200 to """
                    { "movie_results": [ { "id": 701, "title": "Addon Kids Movie" } ], "tv_results": [] }
                """.trimIndent()
                path.endsWith("/movie/701/release_dates") -> 200 to """
                    { "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "G" } ] } ] }
                """.trimIndent()
                path.endsWith("/find/tt1000002") -> 200 to """
                    { "movie_results": [ { "id": 702, "title": "Addon Unrated Movie" } ], "tv_results": [] }
                """.trimIndent()
                path.endsWith("/movie/702/release_dates") -> 200 to """{ "results": [] }"""
                else -> 404 to "{}"
            }
        }

        val addonItems = listOf(
            com.quern.app.domain.model.MediaItem(
                id = "tt1000001",
                title = "Addon Kids Movie",
                type = MediaType.MOVIE,
                imdbId = "tt1000001",
                genres = listOf("Animation")
            ),
            com.quern.app.domain.model.MediaItem(
                id = "tt1000002",
                title = "Addon Unrated Movie",
                type = MediaType.MOVIE,
                imdbId = "tt1000002",
                genres = listOf("Drama")
            )
        )

        // First pass: resolves both via /find + /release_dates
        val first = tmdb.enrichMissingAgeRatingsForKids(addonItems, maxLookups = 40, allowNetwork = true)
        val firstSafe = com.quern.app.data.DiscoveryAndLanguageHelper.filterForKids(first, isKidsProfile = true)
        assertEquals(listOf("tt1000001"), firstSafe.map { it.id })
        assertEquals("G", firstSafe.first().ageRating)
        assertEquals(2, paths.count { it.contains("/find/") })
        assertEquals(2, paths.count { it.contains("/release_dates") })

        // Second pass: both positive (G) and negative ("no rating") are served from cache with ZERO network calls
        paths.clear()
        val second = tmdb.enrichMissingAgeRatingsForKids(addonItems, maxLookups = 40, allowNetwork = true)
        val secondSafe = com.quern.app.data.DiscoveryAndLanguageHelper.filterForKids(second, isKidsProfile = true)
        assertEquals(listOf("tt1000001"), secondSafe.map { it.id })
        assertEquals(0, paths.size)
    }
}
