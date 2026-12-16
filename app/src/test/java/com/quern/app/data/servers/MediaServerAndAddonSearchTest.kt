package com.quern.app.data.servers

import com.quern.app.data.addons.CatalogFetchResult
import com.quern.app.data.addons.StremioAddonClient
import com.quern.app.domain.model.AddonManifest
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaServerType
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.WatchProgress
import com.quern.app.domain.model.homeCardLabel
import com.quern.app.domain.model.homeEpisodeTag
import com.quern.app.ui.theme.formatEpisodeTagForDisplay
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaServerAndAddonSearchTest {

    private val testJson = Json { ignoreUnknownKeys = true; isLenient = true }

    private class TinyHttpServer(
        private val handler: (path: String) -> Pair<Int, String>?
    ) : AutoCloseable {
        private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val baseUrl: String = "http://127.0.0.1:${server.localPort}"
        @Volatile private var running = true

        init {
            thread(isDaemon = true) {
                while (running) {
                    val sock = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) {
                        runCatching {
                            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                            val reqLine = reader.readLine().orEmpty()
                            val path = reqLine.split(" ").getOrNull(1).orEmpty()
                            while (true) {
                                val h = reader.readLine() ?: break
                                if (h.isEmpty()) break
                            }
                            val res = handler(path)
                            if (res != null) {
                                val (code, body) = res
                                val bytes = body.toByteArray(Charsets.UTF_8)
                                val statusText = if (code in 200..299) "OK" else "Error"
                                val header = "HTTP/1.1 $code $statusText\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                sock.getOutputStream().write(header.toByteArray(Charsets.UTF_8))
                                sock.getOutputStream().write(bytes)
                                sock.getOutputStream().flush()
                            }
                        }
                        runCatching { sock.close() }
                    }
                }
            }
        }

        override fun close() {
            running = false
            runCatching { server.close() }
        }
    }

    private fun unusedLocalUrl(): String {
        val ss = ServerSocket(0)
        val port = ss.localPort
        ss.close()
        return "http://127.0.0.1:$port"
    }

    @Test
    fun jellyfinSearchResult_handlesHttp500NetworkErrorMalformedValidEmptyMissingCredsAndHang(): Unit = runBlocking {
        val http = OkHttpClient.Builder().build()
        val client = JellyfinEmbyClient(http, testJson)

        // Missing token -> failure (null)
        assertNull(
            client.searchResult(
                MediaServerConfig("1", "JF", MediaServerType.JELLYFIN, "http://127.0.0.1:1", apiKeyOrToken = "", userId = "u1"),
                "dune"
            )
        )

        // Network error -> failure (null)
        assertNull(
            client.searchResult(
                MediaServerConfig("1", "JF", MediaServerType.JELLYFIN, unusedLocalUrl(), apiKeyOrToken = "tok", userId = "u1"),
                "dune"
            )
        )

        TinyHttpServer { path ->
            when {
                path.contains("SearchTerm=err500") -> 500 to "Internal Error"
                path.contains("SearchTerm=badjson") -> 200 to "not json"
                path.contains("SearchTerm=noitems") -> 200 to "{}"
                else -> 200 to """{"Items":[]}"""
            }
        }.use { srv ->
            val cfg = MediaServerConfig("1", "JF", MediaServerType.JELLYFIN, srv.baseUrl, apiKeyOrToken = "tok", userId = "u1")
            assertNull("HTTP 500 must fail", client.searchResult(cfg, "err500"))
            assertNull("Unreadable JSON must fail", client.searchResult(cfg, "badjson"))
            assertNull("Missing Items array must fail", client.searchResult(cfg, "noitems"))
            val emptyOk = client.searchResult(cfg, "emptyok")
            assertNotNull("Valid empty answer must succeed", emptyOk)
            assertTrue(emptyOk!!.isEmpty())
        }

        // Hung server stops at timeout and cancels the request!
        val received = CountDownLatch(1)
        val release = CountDownLatch(1)
        TinyHttpServer {
            received.countDown()
            release.await(5, TimeUnit.SECONDS)
            null
        }.use { hang ->
            val cfg = MediaServerConfig("1", "JF", MediaServerType.JELLYFIN, hang.baseUrl, apiKeyOrToken = "tok", userId = "u1")
            val t0 = System.currentTimeMillis()
            val timedOut = withTimeoutOrNull(350L) { client.searchResult(cfg, "hang") }
            val elapsed = System.currentTimeMillis() - t0
            assertNull("Hung server must time out", timedOut)
            assertTrue("Timeout must abort promptly (elapsed=${elapsed}ms)", elapsed < 1_500L)
            assertTrue("Request should have reached server", received.await(1, TimeUnit.SECONDS))
            release.countDown()
        }
    }

    @Test
    fun plexSearchResult_handlesHttp500NetworkErrorMalformedValidEmptyMissingTokenAndCancel(): Unit = runBlocking {
        val http = OkHttpClient.Builder().build()
        val client = PlexClient(http, testJson)

        assertNull(
            client.searchResult(
                MediaServerConfig("p1", "Plex", MediaServerType.PLEX, "http://127.0.0.1:1", apiKeyOrToken = ""),
                "dune"
            )
        )
        assertNull(
            client.searchResult(
                MediaServerConfig("p1", "Plex", MediaServerType.PLEX, unusedLocalUrl(), apiKeyOrToken = "tok"),
                "dune"
            )
        )

        TinyHttpServer { path ->
            when {
                path.contains("query=err500") -> 500 to "error"
                path.contains("query=badjson") -> 200 to "<<<bad"
                path.contains("query=nocontainer") -> 200 to "{}"
                else -> 200 to """{"MediaContainer":{"size":0}}"""
            }
        }.use { srv ->
            val cfg = MediaServerConfig("p1", "Plex", MediaServerType.PLEX, srv.baseUrl, apiKeyOrToken = "tok")
            assertNull("HTTP 500 must fail", client.searchResult(cfg, "err500"))
            assertNull("Unreadable JSON must fail", client.searchResult(cfg, "badjson"))
            assertNull("Missing MediaContainer must fail", client.searchResult(cfg, "nocontainer"))
            val emptyOk = client.searchResult(cfg, "emptyok")
            assertNotNull("Valid empty Plex answer must succeed", emptyOk)
            assertTrue(emptyOk!!.isEmpty())
        }

        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        TinyHttpServer {
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            null
        }.use { hang ->
            val cfg = MediaServerConfig("p1", "Plex", MediaServerType.PLEX, hang.baseUrl, apiKeyOrToken = "tok")
            val job = launch(Dispatchers.IO) { client.searchResult(cfg, "cancelme") }
            assertTrue(started.await(2, TimeUnit.SECONDS))
            val t0 = System.currentTimeMillis()
            job.cancel()
            job.join()
            assertTrue("Cancelled Plex search must finish immediately", System.currentTimeMillis() - t0 < 1_000L)
            release.countDown()
        }
    }

    @Test
    fun addonSearch_handlesHttp500NetworkErrorMalformedValidEmptyAndCancellation(): Unit = runBlocking {
        val http = OkHttpClient.Builder().build()
        val client = StremioAddonClient(http, testJson)

        TinyHttpServer { path ->
            when {
                path.contains("search=err500") -> 500 to "error"
                path.contains("search=badjson") -> 200 to "not-json"
                else -> 200 to """{"metas":[]}"""
            }
        }.use { srv ->
            val addon = InstalledAddon(
                manifestUrl = "${srv.baseUrl}/manifest.json",
                baseUrl = srv.baseUrl,
                manifest = AddonManifest(id = "test", version = "1.0", name = "Test")
            )
            assertTrue(client.fetchCatalogResult(addon, "movie", "cat", search = "err500") is CatalogFetchResult.Failure)
            assertTrue(client.fetchCatalogResult(addon, "movie", "cat", search = "badjson") is CatalogFetchResult.Failure)
            val ok = client.fetchCatalogResult(addon, "movie", "cat", search = "empty")
            assertTrue(ok is CatalogFetchResult.Success && ok.items.isEmpty())

            val deadAddon = addon.copy(baseUrl = unusedLocalUrl())
            assertTrue(client.fetchCatalogResult(deadAddon, "movie", "cat", search = "neterr") is CatalogFetchResult.Failure)
        }

        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        TinyHttpServer {
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            null
        }.use { hang ->
            val addon = InstalledAddon(
                manifestUrl = "${hang.baseUrl}/manifest.json",
                baseUrl = hang.baseUrl,
                manifest = AddonManifest(id = "hang", version = "1.0", name = "Hang")
            )
            val t0 = System.currentTimeMillis()
            val res = withTimeoutOrNull(350L) {
                client.fetchCatalogResult(addon, "movie", "cat", search = "hang")
            }
            assertNull(res)
            assertTrue(System.currentTimeMillis() - t0 < 1_500L)
            assertTrue(started.await(1, TimeUnit.SECONDS))
            release.countDown()
        }
    }

    @Test
    fun storedEpisodeLabelsStayCanonicalInArabic_whileDisplayLocalizes() {
        val prevLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale("ar"))
            val wp = WatchProgress(
                contentId = "tt12345:1:3",
                type = MediaType.SERIES,
                title = "Example Show",
                posterUrl = null,
                backdropUrl = null,
                episodeId = "tt12345:1:3",
                episodeLabel = "S1 E3 • Pilot",
                positionMs = 60_000L,
                durationMs = 2_400_000L,
                updatedAt = 1L
            )
            assertEquals("S1 E3", wp.homeEpisodeTag())
            assertEquals("S1 E3", wp.homeCardLabel())

            assertEquals("م1 ح3", formatEpisodeTagForDisplay("S1 E3", isArabic = true))
            assertEquals("م1 ح3", formatEpisodeTagForDisplay("S1E3", isArabic = true))
            assertEquals("ح3", formatEpisodeTagForDisplay("E3", isArabic = true))
            assertEquals("م2", formatEpisodeTagForDisplay("S2", isArabic = true))
            assertEquals("S1 E3", formatEpisodeTagForDisplay("S1 E3", isArabic = false))
        } finally {
            Locale.setDefault(prevLocale)
        }
    }
}
