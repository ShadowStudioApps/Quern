package com.quern.app.data.metadata

import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.TmdbConfig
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class CastPhotosTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private fun buildClient(
        recordedPaths: MutableList<String>,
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
            configOverride = { TmdbConfig(apiKey = "test_key_123", language = "en-US") }
        )
    }

    @Test
    fun getDetailParsesProfilePathsAndSkipsNullPathsForInitialsFallback() = runBlocking {
        val paths = CopyOnWriteArrayList<String>()
        val client = buildClient(paths) {
            """
            {
              "id": 603,
              "title": "Sample Sci-Fi",
              "release_date": "1999-03-31",
              "runtime": 136,
              "external_ids": { "imdb_id": "tt0133093" },
              "credits": {
                "cast": [
                  { "id": 6384, "name": "Actor One", "profile_path": "/photo1.jpg" },
                  { "id": 2975, "name": "Actor Two", "profile_path": null },
                  { "id": 530, "name": "Actor Three", "profile_path": "" },
                  { "id": 1331, "name": "Actor Four", "profile_path": "photo4.png" }
                ]
              }
            }
            """.trimIndent()
        }

        val detail = client.getDetail(603, MediaType.MOVIE)
        assertNotNull(detail)
        detail!!

        assertEquals(listOf("Actor One", "Actor Two", "Actor Three", "Actor Four"), detail.cast)
        assertEquals(
            mapOf(
                "Actor One" to "https://image.tmdb.org/t/p/w185/photo1.jpg",
                "Actor Four" to "https://image.tmdb.org/t/p/w185/photo4.png"
            ),
            detail.castPhotoUrls
        )
        // Null and blank profile paths are omitted so UI falls back to initials
        assertNull(detail.castPhotoUrls["Actor Two"])
        assertNull(detail.castPhotoUrls["Actor Three"])
        assertFalse("Actor Two" in detail.castPhotoUrls)
        assertFalse("Actor Three" in detail.castPhotoUrls)

        // Person IDs still mapped for all four
        assertEquals(6384, detail.castPersonIds["Actor One"])
        assertEquals(2975, detail.castPersonIds["Actor Two"])
        assertEquals(530, detail.castPersonIds["Actor Three"])
        assertEquals(1331, detail.castPersonIds["Actor Four"])

        // Only 1 network call (existing getDetail call)
        assertEquals(1, paths.size)
    }

    @Test
    fun mergeCastCreditsMatchesNamesNormalizedTrimmedCaseInsensitive() {
        val addonDetail = MediaDetail(
            item = MediaItem(
                id = "tt0133093",
                imdbId = "tt0133093",
                title = "Sample Sci-Fi",
                type = MediaType.MOVIE,
                origin = SourceOrigin.ADDON
            ),
            cast = listOf("  actor one ", "ACTOR TWO", "Unmatched Extra")
        )
        val credits = TmdbClient.TmdbCastCredits(
            names = listOf("Actor One", "Actor Two"),
            personIds = mapOf("Actor One" to 101, "Actor Two" to 202),
            photoUrls = mapOf("Actor One" to "https://image.tmdb.org/t/p/w185/a1.jpg")
        )

        val merged = TmdbClient.mergeCastCredits(addonDetail, credits)
        // Addon cast list order and exact display strings preserved
        assertEquals(addonDetail.cast, merged.cast)
        assertEquals("https://image.tmdb.org/t/p/w185/a1.jpg", merged.castPhotoUrls["  actor one "])
        assertEquals(101, merged.castPersonIds["  actor one "])
        // Actor Two had no photo -> omitted (initials fallback), but person ID is still matched
        assertNull(merged.castPhotoUrls["ACTOR TWO"])
        assertEquals(202, merged.castPersonIds["ACTOR TWO"])
        // Unmatched cast member stays absent from both maps
        assertNull(merged.castPhotoUrls["Unmatched Extra"])
        assertNull(merged.castPersonIds["Unmatched Extra"])
    }

    @Test
    fun fetchCastCreditsEnrichesImdbAddonItemViaFindAndCachesSubsequentCalls() = runBlocking {
        val paths = CopyOnWriteArrayList<String>()
        val client = buildClient(paths) { path ->
            when {
                path.startsWith("/3/find/tt9999001") -> """
                    { "movie_results": [ { "id": 777 } ] }
                """.trimIndent()
                path.startsWith("/3/movie/777/credits") -> """
                    {
                      "id": 777,
                      "cast": [
                        { "id": 11, "name": "Jane Doe", "profile_path": "/jane.jpg" },
                        { "id": 12, "name": "John Smith", "profile_path": null }
                      ]
                    }
                """.trimIndent()
                else -> "{}"
            }
        }

        val addonItem = MediaItem(
            id = "tt9999001",
            imdbId = "tt9999001",
            title = "Addon Movie",
            type = MediaType.MOVIE,
            origin = SourceOrigin.ADDON
        )

        val first = client.fetchCastCredits(addonItem)
        assertNotNull(first)
        assertEquals("https://image.tmdb.org/t/p/w185/jane.jpg", first!!.photoUrls["Jane Doe"])
        assertNull(first.photoUrls["John Smith"])
        assertEquals(2, paths.size) // /find + /credits

        // Second call hits memory cache -> 0 extra network requests
        val second = client.fetchCastCredits(addonItem)
        assertEquals(first, second)
        assertEquals(2, paths.size)
    }

    @Test
    fun fetchCastCreditsUsesDirectTmdbPrefixIdWithoutFindCall() = runBlocking {
        val paths = CopyOnWriteArrayList<String>()
        val client = buildClient(paths) { path ->
            when {
                path.startsWith("/3/tv/4242/credits") -> """
                    {
                      "id": 4242,
                      "cast": [
                        { "id": 55, "name": "Lead Star", "profile_path": "/lead.jpg" }
                      ]
                    }
                """.trimIndent()
                else -> "{}"
            }
        }

        val item = MediaItem(
            id = "tmdb:tv:4242",
            title = "Direct TMDB Prefix Show",
            type = MediaType.SERIES,
            origin = SourceOrigin.ADDON
        )

        val credits = client.fetchCastCredits(item)
        assertNotNull(credits)
        assertEquals("https://image.tmdb.org/t/p/w185/lead.jpg", credits!!.photoUrls["Lead Star"])
        assertEquals(1, paths.size) // Only /tv/4242/credits, no /find
        assertTrue(paths[0].startsWith("/3/tv/4242/credits"))
    }

    @Test
    fun oldMediaDetailJsonWithoutCastPhotoUrlsDeserializesCleanly() {
        val legacyJson = """
            {
              "item": {
                "id": "tt0133093",
                "title": "Legacy Cached Movie",
                "type": "MOVIE",
                "origin": "ADDON"
              },
              "runtime": "136 min",
              "cast": ["Actor One", "Actor Two"],
              "castPersonIds": { "Actor One": 6384 }
            }
        """.trimIndent()

        val decoded = json.decodeFromString(MediaDetail.serializer(), legacyJson)
        assertEquals("Legacy Cached Movie", decoded.item.title)
        assertEquals(listOf("Actor One", "Actor Two"), decoded.cast)
        assertEquals(mapOf("Actor One" to 6384), decoded.castPersonIds)
        assertTrue(decoded.castPhotoUrls.isEmpty())
    }
}
