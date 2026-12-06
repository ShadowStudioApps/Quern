package com.quern.app.data.metadata

import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.TmdbConfig
import com.quern.app.ui.DetailsBackStack
import com.quern.app.ui.DetailsBackStackEntry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class MoreLikeThisTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private fun buildClient(
        recordedPaths: MutableList<String>,
        apiKey: String = "test_key_123",
        handler: (pathAndQuery: String) -> String
    ): TmdbClient {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val pathAndQuery = buildString {
                    append(req.url.encodedPath)
                    req.url.encodedQuery?.let { append('?').append(it) }
                }
                recordedPaths.add(pathAndQuery)
                val body = handler(pathAndQuery).toResponseBody("application/json".toMediaType())
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body)
                    .build()
            })
            .build()
        return TmdbClient(
            httpClient = okHttp,
            json = json,
            vault = null,
            configOverride = { TmdbConfig(apiKey = apiKey, language = "en-US") }
        )
    }

    private fun movieResultJson(id: Int, title: String = "Movie $id"): String =
        """{"id":$id,"title":"$title","release_date":"2024-01-01","poster_path":"/p$id.jpg"}"""

    @Test
    fun mergeAndDedupeRecommendationsAndSimilarExcludesSelf() {
        val selfByTmdb = MediaItem(id = "tmdb:movie:100", tmdbId = 100, title = "Self", type = MediaType.MOVIE)
        val selfByImdb = MediaItem(id = "other", imdbId = "tt0000100", title = "Self IMDb", type = MediaType.MOVIE)
        val rec1 = MediaItem(id = "tmdb:movie:101", tmdbId = 101, title = "Rec 1", type = MediaType.MOVIE)
        val rec2 = MediaItem(id = "tmdb:movie:102", tmdbId = 102, title = "Rec 2", type = MediaType.MOVIE)
        val simDup = MediaItem(id = "tmdb:movie:102", tmdbId = 102, title = "Rec 2 Dup", type = MediaType.MOVIE)
        val sim3 = MediaItem(id = "tmdb:movie:103", tmdbId = 103, title = "Sim 3", type = MediaType.MOVIE)

        val merged = TmdbClient.mergeRecommendationsAndSimilar(
            recommendations = listOf(selfByTmdb, rec1, rec2, rec1),
            similar = listOf(selfByImdb, simDup, sim3),
            excludeTmdbId = 100,
            excludeItemId = "tmdb:movie:100",
            excludeImdbId = "tt0000100"
        )

        assertEquals(listOf(101, 102, 103), merged.map { it.tmdbId })
    }

    @Test
    fun capsMergedListAt20Items() {
        val recs = (1..15).map { i ->
            MediaItem(id = "tmdb:movie:$i", tmdbId = i, title = "R$i", type = MediaType.MOVIE)
        }
        val similar = (10..30).map { i ->
            MediaItem(id = "tmdb:movie:$i", tmdbId = i, title = "S$i", type = MediaType.MOVIE)
        }

        val merged = TmdbClient.mergeRecommendationsAndSimilar(
            recommendations = recs,
            similar = similar,
            excludeTmdbId = 999
        )

        assertEquals(20, merged.size)
        assertEquals((1..20).toList(), merged.map { it.tmdbId })
    }

    @Test
    fun fetchesSimilarFallbackWhenRecommendationsHasFewerThan6AndCachesResult() = runBlocking {
        val paths = CopyOnWriteArrayList<String>()
        val client = buildClient(paths) { path ->
            when {
                path.startsWith("/3/find/tt0133093") -> """{"movie_results":[{"id":603}]}"""
                path.startsWith("/3/movie/603/recommendations") -> {
                    val items = listOf(603, 604, 605, 606).joinToString(",") { movieResultJson(it) }
                    """{"results":[$items]}"""
                }
                path.startsWith("/3/movie/603/similar") -> {
                    val items = listOf(605, 607, 608, 609, 610).joinToString(",") { movieResultJson(it) }
                    """{"results":[$items]}"""
                }
                else -> """{"results":[]}"""
            }
        }

        val addonItem = MediaItem(
            id = "tt0133093",
            imdbId = "tt0133093",
            title = "Addon Sci-Fi",
            type = MediaType.MOVIE,
            origin = SourceOrigin.ADDON
        )

        val first = client.fetchRecommendations(addonItem)
        // 603 (self) excluded, 605 deduplicated across recommendations & similar
        assertEquals(listOf(604, 605, 606, 607, 608, 609, 610), first.map { it.tmdbId })
        assertEquals(3, paths.size) // /find + /recommendations + /similar

        // Second call uses cache -> 0 extra network requests
        val second = client.fetchRecommendations(addonItem)
        assertEquals(first, second)
        assertEquals(3, paths.size)
    }

    @Test
    fun skipsSimilarWhenRecommendationsReturnsAtLeast6Items() = runBlocking {
        val paths = CopyOnWriteArrayList<String>()
        val client = buildClient(paths) { path ->
            when {
                path.startsWith("/3/tv/1399/recommendations") -> {
                    val items = (2001..2008).joinToString(",") {
                        """{"id":$it,"name":"Show $it","first_air_date":"2022-05-01","poster_path":"/s$it.jpg"}"""
                    }
                    """{"results":[$items]}"""
                }
                else -> """{"results":[]}"""
            }
        }

        val show = MediaItem(
            id = "tmdb:series:1399",
            tmdbId = 1399,
            title = "Fantasy Show",
            type = MediaType.SERIES,
            origin = SourceOrigin.TMDB
        )

        val recs = client.fetchRecommendations(show)
        assertEquals(8, recs.size)
        assertEquals(1, paths.size)
        assertTrue(paths[0].startsWith("/3/tv/1399/recommendations"))
    }

    @Test
    fun noKeyOrNoIdReturnsEmptyWithoutMakingAnyRequest() = runBlocking {
        val noKeyPaths = CopyOnWriteArrayList<String>()
        val noKeyClient = buildClient(noKeyPaths, apiKey = "") { """{"results":[]}""" }
        val tmdbItem = MediaItem(id = "tmdb:movie:603", tmdbId = 603, title = "Sample", type = MediaType.MOVIE)

        assertTrue(noKeyClient.fetchRecommendations(tmdbItem).isEmpty())
        assertEquals(0, noKeyPaths.size)

        val noIdPaths = CopyOnWriteArrayList<String>()
        val validKeyClient = buildClient(noIdPaths, apiKey = "valid_key") { """{"results":[]}""" }
        val localItem = MediaItem(id = "srv:local_99", title = "Local Home Video", type = MediaType.MOVIE)

        assertTrue(validKeyClient.fetchRecommendations(localItem).isEmpty())
        assertEquals(0, noIdPaths.size)
    }

    @Test
    fun detailsBackStackPushPopAndCapOf5() {
        val stack = DetailsBackStack()
        assertTrue(stack.isEmpty)
        assertNull(stack.pop())

        // Push 7 items -> oldest 2 (1, 2) evicted, keeping 3..7 (cap 5)
        for (i in 1..7) {
            stack.push(
                DetailsBackStackEntry(
                    item = MediaItem(id = "tmdb:movie:$i", tmdbId = i, title = "Title $i", type = MediaType.MOVIE),
                    scrollIndex = i,
                    scrollOffset = i * 10,
                    moreLikeThisScrollIndex = i,
                    focusedMoreLikeThisKey = "MOVIE_tmdb:movie:${i + 100}",
                    focusedMoreLikeThisIndex = i
                )
            )
        }

        assertEquals(5, stack.size)
        assertFalse(stack.isEmpty)

        val poppedIds = mutableListOf<Int>()
        while (!stack.isEmpty) {
            val entry = stack.pop()!!
            poppedIds.add(entry.item.tmdbId!!)
            assertEquals(entry.item.tmdbId, entry.scrollIndex)
            assertEquals(entry.item.tmdbId!! * 10, entry.scrollOffset)
        }
        assertEquals(listOf(7, 6, 5, 4, 3), poppedIds)
        assertNull(stack.pop())
    }

    @Test
    fun restoreEntryMatchesAcrossImdbAndTmdbIdsAndRejectsDifferentType() {
        val saved = DetailsBackStackEntry(
            item = MediaItem(
                id = "tmdb:movie:603",
                tmdbId = 603,
                imdbId = "tt0133093",
                title = "Sample",
                type = MediaType.MOVIE
            )
        )
        assertTrue(saved.matches(MediaItem(id = "tmdb:movie:603", title = "", type = MediaType.MOVIE)))
        assertTrue(saved.matches(MediaItem(id = "tt0133093", imdbId = "tt0133093", title = "", type = MediaType.MOVIE)))
        assertTrue(saved.matches(MediaItem(id = "other", tmdbId = 603, title = "", type = MediaType.MOVIE)))
        assertFalse(saved.matches(MediaItem(id = "tmdb:movie:603", tmdbId = 603, title = "", type = MediaType.SERIES)))
        assertFalse(saved.matches(MediaItem(id = "tmdb:movie:999", tmdbId = 999, title = "", type = MediaType.MOVIE)))
    }

    @Test
    fun resolveRestoreCardIndexMatchesByKeyAndFallsBackToClampedIndex() {
        val recs = listOf(
            MediaItem(id = "tmdb:movie:1", tmdbId = 1, title = "A", type = MediaType.MOVIE),
            MediaItem(id = "tmdb:movie:2", tmdbId = 2, title = "B", type = MediaType.MOVIE),
            MediaItem(id = "tmdb:movie:3", tmdbId = 3, title = "C", type = MediaType.MOVIE)
        )
        // Key found at index 2 even though saved index was 0
        val byKey = DetailsBackStackEntry(
            item = recs[0],
            focusedMoreLikeThisKey = "MOVIE_tmdb:movie:3",
            focusedMoreLikeThisIndex = 0
        )
        assertEquals(2, byKey.resolveRestoreCardIndex(recs))

        // Key missing -> falls back to saved index clamped to lastIndex
        val byClampedIdx = DetailsBackStackEntry(
            item = recs[0],
            focusedMoreLikeThisKey = "MOVIE_tmdb:movie:999",
            focusedMoreLikeThisIndex = 10
        )
        assertEquals(2, byClampedIdx.resolveRestoreCardIndex(recs))

        // Empty list -> -1
        assertEquals(-1, byKey.resolveRestoreCardIndex(emptyList()))
    }
}
