package com.quern.app.data.addons

import com.quern.app.domain.model.AddonManifest
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.ResourceDescriptor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.measureTimeMillis

/** A per-source timeout must really cut off a server that accepts and never answers. */
class AddonStreamTimeoutTest {

    private class Server(private val reply: String?) : AutoCloseable {
        private val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        private val accepted = java.util.concurrent.CopyOnWriteArrayList<Socket>()
        val url = "http://127.0.0.1:${socket.localPort}"

        init {
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val client = socket.accept().also(accepted::add)
                        if (reply == null) continue
                        client.getInputStream().bufferedReader().let { r -> while (!r.readLine().isNullOrEmpty()) Unit }
                        val body = reply.toByteArray()
                        client.getOutputStream().apply {
                            write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            write(body)
                            flush()
                        }
                        client.close()
                    }
                }
            }
        }

        override fun close() {
            accepted.forEach { runCatching { it.close() } }
            socket.close()
        }
    }

    // Far longer than the timeouts under test, like the app's own 25 s read timeout.
    private val client = StremioAddonClient(
        OkHttpClient.Builder().readTimeout(20, TimeUnit.SECONDS).build(),
        Json { ignoreUnknownKeys = true }
    )

    private fun addon(baseUrl: String) = InstalledAddon(
        manifestUrl = "$baseUrl/manifest.json",
        baseUrl = baseUrl,
        manifest = AddonManifest(id = "test", name = "Test", types = listOf("movie"), resources = listOf(ResourceDescriptor("stream"), ResourceDescriptor("subtitles")))
    )

    @Test
    fun aSilentAddonIsCutOffAndDoesNotHoldBackTheOthers() = runBlocking {
        Server(null).use { silent ->
            Server("""{"streams":[{"url":"https://media.example/a.mp4","name":"A"}]}""").use { fast ->
                var results: List<Int> = emptyList()
                val took = measureTimeMillis {
                    results = listOf(silent, fast).map { server ->
                        async {
                            withTimeoutOrNull(1_000L) {
                                client.fetchStreams(addon(server.url), MediaType.MOVIE, "tt1")
                            }.orEmpty().size
                        }
                    }.awaitAll()
                }
                assertEquals(listOf(0, 1), results)
                assertTrue("took $took ms", took < 8_000L)
            }
        }
    }

    @Test
    fun silentSubtitleSourceIsCutOffToo() = runBlocking {
        Server(null).use { silent ->
            val took = measureTimeMillis {
                assertNull(withTimeoutOrNull(500L) {
                    client.fetchSubtitles(addon(silent.url), MediaType.MOVIE, "tt1")
                })
            }
            assertTrue("took $took ms", took < 8_000L)
        }
    }
}
