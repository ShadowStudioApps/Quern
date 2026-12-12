package com.quern.app.data.servers

import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaServerType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class MediaServerUrlTest {
    private val base = "https://example.com"
    private val config = MediaServerConfig("1", "Test", MediaServerType.PLEX, base, "sample", userId = "2")
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val plex = request.url.encodedPath.startsWith("/library/")
        assertEquals("sample", request.header(if (plex) "X-Plex-Token" else "X-Emby-Token"))
        assertEquals(base, request.url.toString().substringBefore(request.url.encodedPath))
        val json = when {
            plex -> """{"MediaContainer":{"Metadata":[{"ratingKey":"3","title":"Test",
                "thumb":"/thumb?token=a&w=4","art":"/art?ApiKey=b",
                "Media":[{"Part":[{"key":"/part?X-Plex-Token=old&download=1"}]}]}]}}"""
            request.url.encodedPath.endsWith("/Episodes") ->
                """{"Items":[{"Id":"4","Name":"Test","IndexNumber":1,"ParentIndexNumber":1}]}"""
            else -> """{"Id":"3","Name":"Test","Type":"Series"}"""
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
            .message("OK").body(json.toResponseBody()).build()
    }.build()

    @Test fun plexStripsCredentialsEvenFromReturnedPaths() = runBlocking {
        val client = PlexClient(http, Json)
        val item = checkNotNull(client.getDetail(config, "3")).item
        assertEquals("$base/thumb?w=4", item.posterUrl)
        assertEquals("$base/art", item.backdropUrl)
        val part = client.getStreams(config, "3").single()
        assertEquals("$base/part?download=1", part.url)
        assertTrue(part.headers.isEmpty())
    }

    @Test fun jellyfinAndEmbyReturnOnlyCleanModelUrls() = runBlocking {
        val client = JellyfinEmbyClient(http, Json)
        for (type in listOf(MediaServerType.JELLYFIN, MediaServerType.EMBY)) {
            val server = config.copy(type = type)
            val detail = checkNotNull(client.getDetail(server, "3"))
            assertEquals("$base/Items/3/Images/Primary", detail.item.posterUrl)
            assertEquals("$base/Items/3/Images/Backdrop", detail.item.backdropUrl)
            assertEquals("$base/Items/4/Images/Primary", detail.episodes.single().thumbnailUrl)
            val streams = client.getStreams(server, "4")
            assertEquals(listOf("$base/Videos/4/stream?static=true",
                "$base/Videos/4/master.m3u8?MediaSourceId=4"), streams.map { it.url })
            assertTrue(streams.all { it.headers.isEmpty() })
        }
    }
}
