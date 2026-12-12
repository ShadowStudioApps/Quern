package com.quern.app.data.servers

import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaServerType
import java.net.ServerSocket
import java.net.SocketException
import kotlin.concurrent.thread
import java.net.InetAddress
import java.net.Proxy
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class MediaServerAuthInterceptorTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val server = ServerSocket(0, 8, loopback)
    private val base = "http://example.com:${server.localPort}"
    private val config = MediaServerConfig("1", "Test", MediaServerType.PLEX, base, "sample")
    private var current = config
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
        .dns(object : Dns {
            override fun lookup(hostname: String) = listOf(loopback)
        })
        .addNetworkInterceptor(MediaServerAuthInterceptor { listOfNotNull(current.credential()) })
        .build()

    // A real loopback HTTP exchange exercises OkHttp's redirect follow-up and network chain.
    private val worker = thread(isDaemon = true) {
        while (!server.isClosed) {
            val socket = try { server.accept() } catch (_: SocketException) { break }
            socket.use {
                it.soTimeout = 3000
                val input = it.getInputStream().bufferedReader()
                val first = input.readLine() ?: return@use
                val headers = generateSequence { input.readLine() }.takeWhile { line -> line.isNotEmpty() }
                    .associate { line -> line.substringBefore(':').lowercase() to line.substringAfter(':').trim() }
                val result = listOf("x-plex-token", "x-emby-token").joinToString("|") { key -> headers[key].orEmpty() }
                val reply = if (first.startsWith("GET /redirect ") && result == "sample|") {
                    val target = base.replace("example.com", "other.example.com")
                    "302 Found\r\nLocation: $target/target\r\nContent-Length: 0\r\n\r\n"
                } else {
                    "200 OK\r\nContent-Length: ${result.length}\r\n\r\n$result"
                }
                it.getOutputStream().write("HTTP/1.0 $reply".toByteArray())
            }
        }
    }

    @After fun close() {
        server.close()
        worker.join(4000)
    }

    private fun get(path: String, stale: Boolean = false): String {
        val req = Request.Builder().url(base + path)
        if (stale) req.header("X-Plex-Token", "old").header("X-Emby-Token", "old")
        return client.newCall(req.build()).execute().use { it.body!!.string() }
    }

    @Test fun exactOriginAndHlsSegments() {
        assertEquals("sample|", get("/part", true))
        for (type in listOf(MediaServerType.EMBY, MediaServerType.JELLYFIN)) {
            current = config.copy(type = type, baseUrl = "$base/subpath")
            assertEquals("|sample", get("/playlist.m3u8"))
            assertEquals("|sample", get("/segment.ts"))
        }
    }

    @Test fun wrongOriginDisabledOrRemovedNeverReceiveCredentials() {
        for (url in listOf(base.replace("http:", "https:"), base.replace("example", "other.example"),
            "http://example.com:${if (server.localPort == 8080) 8081 else 8080}")) {
            current = config.copy(baseUrl = url)
            assertEquals("|", get("/poster", true))
        }
        current = config.copy(enabled = false)
        assertEquals("|", get("/poster"))
        current = config.copy(apiKeyOrToken = "")
        assertEquals("|", get("/poster"))
    }

    @Test fun redirectedHostDoesNotReceiveHeaders() {
        assertEquals("|", get("/redirect", true))
    }
}
