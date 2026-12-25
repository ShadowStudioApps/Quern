package com.quern.app.data.servers

import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaServerType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import com.quern.app.player.streamHeadersFor
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.SocketException
import java.util.Collections
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class WebDavOriginTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val server = ServerSocket(0, 8, loopback)
    private val base = "http://example.com:${server.localPort}"
    private val config = MediaServerConfig("1", "Test", MediaServerType.WEBDAV, "$base/dav/", "sample")
    private val client = WebDavClient(
        OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
            .dns(object : Dns {
                override fun lookup(hostname: String) = listOf(loopback)
            })
            .build()
    )

    /** "host path authorization" for every request that reached the loopback server. */
    private val seen = Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var listing = ""
    @Volatile private var redirectTo = ""

    private val worker = thread(isDaemon = true) {
        while (!server.isClosed) {
            val socket = try { server.accept() } catch (_: SocketException) { break }
            socket.use {
                it.soTimeout = 3000
                val input = it.getInputStream().bufferedReader()
                val path = input.readLine()?.split(' ')?.getOrNull(1) ?: return@use
                val headers = generateSequence { input.readLine() }.takeWhile { line -> line.isNotEmpty() }
                    .associate { line -> line.substringBefore(':').lowercase() to line.substringAfter(':').trim() }
                repeat(headers["content-length"]?.toInt() ?: 0) { input.read() }
                seen += "${headers["host"]?.substringBefore(':')} $path ${headers["authorization"].orEmpty()}"
                val reply = if (redirectTo.isNotEmpty() && path == "/dav/") {
                    "302 Found\r\nLocation: $redirectTo\r\nContent-Length: 0\r\n\r\n"
                } else {
                    "207 Multi-Status\r\nContent-Length: ${listing.length}\r\n\r\n$listing"
                }
                it.getOutputStream().write("HTTP/1.0 $reply".toByteArray())
            }
        }
    }

    @After fun close() {
        server.close()
        worker.join(4000)
    }

    private val offOrigin = listOf(
        "http://other.example.com:${server.localPort}/a.mkv",
        "http://example.com:1/a.mkv",
        "https://example.com:${server.localPort}/a.mkv",
        "//evil.example/a.mkv",
        "https://example.com@evil.example/a.mkv",
        "http://example.com.evil.example:${server.localPort}/a.mkv",
        "file:///a.mkv"
    )

    @Test fun credentialsOnlyForTheConfiguredOrigin() {
        for (url in offOrigin) assertTrue(url, client.buildAuthHeaders(config, url).isEmpty())
        val accepted = mapOf("Authorization" to "Bearer sample")
        assertEquals(accepted, client.buildAuthHeaders(config, "$base/other/a.mkv"))
        assertEquals(
            accepted,
            client.buildAuthHeaders(config.copy(baseUrl = "https://Example.com/dav/"), "https://example.com:443/a.mkv")
        )
    }

    @Test fun listingDropsOffOriginEntries() = runBlocking {
        listing = (offOrigin + listOf("/dav/one.mkv", "two.mkv"))
            .joinToString("") { "<D:response><D:href>$it</D:href></D:response>" }
        val entries = client.listDirectory(config, config.baseUrl)
        assertEquals(listOf("$base/dav/one.mkv", "$base/dav/two.mkv"), entries.map { it.fullUrl })
    }

    @Test fun offOriginFolderSendsNothing() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { client.listDirectory(config, "http://other.example.com:${server.localPort}/dav/") }
        }
        assertTrue(seen.isEmpty())
    }

    @Test fun crossOriginRedirectDropsAuthorization() = runBlocking<Unit> {
        redirectTo = "http://other.example.com:${server.localPort}/target/"
        client.listDirectory(config, config.baseUrl)
        assertEquals(listOf("example.com /dav/ Bearer sample", "other.example.com /target/ "), seen.toList())
    }

    @Test fun playerSendsWebDavHeadersOnlyToTheStreamOrigin() {
        val headers = mapOf("Authorization" to "Bearer sample")
        val dav = StreamSource(
            id = "1", title = "a", url = "$base/dav/a.mkv", headers = headers,
            providerName = "Test", origin = SourceOrigin.WEBDAV
        )
        assertEquals(headers, streamHeadersFor(dav, "$base/dav/a.srt"))
        for (url in offOrigin) assertTrue(url, streamHeadersFor(dav, url).isEmpty())
        assertEquals(headers, streamHeadersFor(dav.copy(origin = SourceOrigin.ADDON), "https://cdn.example/s.ts"))
    }
}
