package com.quern.app.data.local

import com.quern.app.data.metadata.TmdbClient
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.TmdbConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class KidsRatingCacheStoreTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private fun tempCacheFile(): File {
        val dir = Files.createTempDirectory("quern_kids_cache_test").toFile()
        dir.deleteOnExit()
        return File(dir, "kids_rating_cache_v1.json")
    }

    @Test
    fun debouncedStoreWritesOnceForMultiplePutsAndReloadsLazily() = runBlocking {
        val file = tempCacheFile()
        val now = AtomicLong(1_700_000_000_000L)
        val store = KidsRatingCacheStore(
            cacheFile = file,
            debounceMs = 80L,
            ioDispatcher = Dispatchers.IO,
            clock = { now.get() }
        )
        // Constructor must not read or create the file on the calling thread
        assertFalse(file.exists())

        store.ensureLoaded()
        repeat(20) { i ->
            store.putRating(MediaType.MOVIE, 100 + i, "PG")
            store.putImdbToTmdb("tt00001${"%02d".format(i)}", CachedTmdbRef(MediaType.MOVIE, 100 + i))
        }
        // Wait past debounce window
        delay(220L)

        assertTrue(file.isFile)
        assertEquals(1, store.diskWriteCount.get())

        // Fresh store loads lazily on ensureLoaded() and reads all persisted entries
        val reloaded = KidsRatingCacheStore(
            cacheFile = file,
            debounceMs = 80L,
            ioDispatcher = Dispatchers.IO,
            clock = { now.get() }
        )
        reloaded.ensureLoaded()
        assertEquals(CacheLookup.Hit("PG"), reloaded.lookupRating(MediaType.MOVIE, 100))
        assertEquals(CacheLookup.Hit("PG"), reloaded.lookupRating(MediaType.MOVIE, 119))
        assertEquals(
            CacheLookup.Hit(CachedTmdbRef(MediaType.MOVIE, 105)),
            reloaded.lookupImdbToTmdb("tt0000105")
        )
    }

    @Test
    fun clearAllRemovesFileAndCancelsPendingDebouncedWrite() = runBlocking {
        val file = tempCacheFile()
        val store = KidsRatingCacheStore(
            cacheFile = file,
            debounceMs = 150L,
            ioDispatcher = Dispatchers.IO
        )
        store.ensureLoaded()
        store.putRating(MediaType.MOVIE, 501, "G")
        store.flush()
        assertTrue(file.isFile)
        val writesBeforeClear = store.diskWriteCount.get()

        // Queue a new debounced write, then immediately clearAll()
        store.putRating(MediaType.MOVIE, 502, "PG")
        store.clearAllAndAwait()

        // Wait past debounce window: pending write must stay cancelled and file must stay deleted
        delay(250L)
        assertFalse(file.exists())
        assertEquals(writesBeforeClear, store.diskWriteCount.get())
        assertEquals(CacheLookup.Miss, store.lookupRating(MediaType.MOVIE, 501))
        assertEquals(CacheLookup.Miss, store.lookupRating(MediaType.MOVIE, 502))
    }

    @Test
    fun expiredNegativeIsRefetchedWhileFreshNegativeAndPositiveEntriesAreNot() = runBlocking {
        val now = AtomicLong(1_700_000_000_000L)
        val cache = InMemoryKidsRatingCache(
            negativeTtlMs = InMemoryKidsRatingCache.NEGATIVE_TTL_MS,
            clock = { now.get() }
        )
        val paths = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                paths += path
                val body = when {
                    path.endsWith("/movie/801/release_dates") -> """{ "results": [] }"""
                    path.endsWith("/movie/802/release_dates") ->
                        """{ "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "PG" } ] } ] }"""
                    else -> """{ "results": [] }"""
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val tmdb = TmdbClient(
            httpClient = client,
            json = json,
            vault = null,
            configOverride = { TmdbConfig(apiKey = "synthetic-key", language = "en-US") },
            ratingCache = cache
        )

        val unratedItem = MediaItem(id = "tmdb:movie:801", title = "No Cert", type = MediaType.MOVIE, tmdbId = 801)
        val ratedItem = MediaItem(id = "tmdb:movie:802", title = "Rated", type = MediaType.MOVIE, tmdbId = 802)

        // Initial fetch caches both positive (802) and negative (801)
        tmdb.enrichMissingAgeRatingsForKids(listOf(unratedItem, ratedItem), maxLookups = 10, allowNetwork = true)
        assertEquals(2, paths.size)

        // 13 days later (fresh negative): neither 801 nor 802 is re-fetched
        paths.clear()
        now.addAndGet(13L * 24L * 60L * 60L * 1_000L)
        tmdb.enrichMissingAgeRatingsForKids(listOf(unratedItem, ratedItem), maxLookups = 10, allowNetwork = true)
        assertEquals(0, paths.size)

        // +2 days (15 days total -> expired negative): 801 IS re-fetched, positive 802 is NOT
        paths.clear()
        now.addAndGet(2L * 24L * 60L * 60L * 1_000L)
        tmdb.enrichMissingAgeRatingsForKids(listOf(unratedItem, ratedItem), maxLookups = 10, allowNetwork = true)
        assertEquals(1, paths.size)
        assertTrue(paths.first().endsWith("/movie/801/release_dates"))

        // Legacy v1 prefs predate v3 strictest-rating bump: cached ratings are discarded for re-check,
        // expired negative imdb->tmdb entries are Miss, while valid imdb->tmdb mappings are preserved.
        val file = tempCacheFile()
        val migratedStore = KidsRatingCacheStore(
            cacheFile = file,
            legacyPrefsProvider = {
                """{"imdbToTmdb":{"tt0000999":"","tt0000998":"movie:998"},"ratings":{"movie:999":"","movie:998":"G"}}""" to {}
            },
            ioDispatcher = Dispatchers.IO,
            clock = { now.get() }
        )
        migratedStore.ensureLoaded()
        assertEquals(CacheLookup.Miss, migratedStore.lookupImdbToTmdb("tt0000999"))
        assertEquals(CacheLookup.Hit(CachedTmdbRef(MediaType.MOVIE, 998)), migratedStore.lookupImdbToTmdb("tt0000998"))
        assertEquals(CacheLookup.Miss, migratedStore.lookupRating(MediaType.MOVIE, 999))
        assertEquals(CacheLookup.Miss, migratedStore.lookupRating(MediaType.MOVIE, 998))
    }

    @Test
    fun olderSnapshotVersionDiscardsRatingsForRecheckWhileKeepingImdbMap() = runBlocking {
        val file = tempCacheFile()
        file.writeText(
            """{"version":2,"imdbToTmdb":{"tt0001234":{"value":"movie:1234","checkedAtMs":1700000000000}},"ratings":{"movie:1234":{"value":"G","checkedAtMs":1700000000000}}}""",
            Charsets.UTF_8
        )
        val store = KidsRatingCacheStore(
            cacheFile = file,
            ioDispatcher = Dispatchers.IO
        )
        store.ensureLoaded()
        assertEquals(CacheLookup.Hit(CachedTmdbRef(MediaType.MOVIE, 1234)), store.lookupImdbToTmdb("tt0001234"))
        assertEquals(CacheLookup.Miss, store.lookupRating(MediaType.MOVIE, 1234))
    }

    @Test
    fun resumeAfterPauseContinuesWithRemainingBudgetAndSkipsCachedItems() = runBlocking {
        val file = tempCacheFile()
        val store = KidsRatingCacheStore(
            cacheFile = file,
            debounceMs = 2_000L,
            ioDispatcher = Dispatchers.IO
        )
        val paths = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                paths += path
                val body = """{ "results": [ { "iso_3166_1": "US", "release_dates": [ { "certification": "G" } ] } ] }"""
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val tmdb = TmdbClient(
            httpClient = client,
            json = json,
            vault = null,
            configOverride = { TmdbConfig(apiKey = "synthetic-key", language = "en-US") },
            ratingCache = store
        )

        val row1 = listOf(
            MediaItem(id = "tmdb:movie:901", title = "Row 1 A", type = MediaType.MOVIE, tmdbId = 901),
            MediaItem(id = "tmdb:movie:902", title = "Row 1 B", type = MediaType.MOVIE, tmdbId = 902)
        )
        val row2 = listOf(
            MediaItem(id = "tmdb:movie:903", title = "Row 2 A", type = MediaType.MOVIE, tmdbId = 903),
            MediaItem(id = "tmdb:movie:904", title = "Row 2 B", type = MediaType.MOVIE, tmdbId = 904)
        )

        // Session budget = 3 lookups total
        val remainingBudget = AtomicInteger(3)

        // Before pause: resolve Row 1 (consumes 2 of 3 lookups, flushes cache)
        val res1 = tmdb.enrichMissingAgeRatingsForKids(
            items = row1,
            maxLookups = remainingBudget.get(),
            allowNetwork = true,
            onNetworkLookupConsumed = { remainingBudget.decrementAndGet() }
        )
        assertEquals(listOf("G", "G"), res1.map { it.ageRating })
        assertEquals(1, remainingBudget.get())
        assertEquals(2, paths.size)

        // Simulate pause & return to Home: resume on Row 2 with remaining budget (1), plus re-checking Row 1 hits cache (0 calls)
        paths.clear()
        val recheckRow1 = tmdb.enrichMissingAgeRatingsForKids(
            items = row1,
            maxLookups = remainingBudget.get(),
            allowNetwork = true,
            onNetworkLookupConsumed = { remainingBudget.decrementAndGet() }
        )
        assertEquals(listOf("G", "G"), recheckRow1.map { it.ageRating })
        assertEquals(0, paths.size)
        assertEquals(1, remainingBudget.get())

        val res2 = tmdb.enrichMissingAgeRatingsForKids(
            items = row2,
            maxLookups = remainingBudget.get(),
            allowNetwork = true,
            onNetworkLookupConsumed = { remainingBudget.decrementAndGet() }
        )
        // Only 1 lookup remained in budget -> exactly 1 network call for Row 2
        assertEquals(1, paths.size)
        assertEquals(0, remainingBudget.get())
        assertEquals(1, res2.count { it.ageRating == "G" })
    }
}
