package com.quern.app.data.plugins

import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginFetchBridgeTest {

    private fun fakeCallFactory(handler: (Request) -> Response): Call.Factory =
        Call.Factory { request ->
            object : Call {
                @Volatile private var cancelled = false
                @Volatile private var executed = false
                override fun request(): Request = request
                override fun execute(): Response {
                    executed = true
                    return handler(request)
                }
                override fun enqueue(responseCallback: okhttp3.Callback) =
                    throw UnsupportedOperationException()
                override fun cancel() { cancelled = true }
                override fun isExecuted(): Boolean = executed
                override fun isCanceled(): Boolean = cancelled
                override fun timeout(): Timeout = Timeout.NONE
                override fun clone(): Call = this
            }
        }

    private fun okResponse(req: Request, body: String = "ok", code: Int = 200): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("OK")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun allowsDeclaredHttpsHostAndBlocksUndeclaredOrHttpHosts() {
        val factory = fakeCallFactory { req -> okResponse(req, """{"ok":1}""") }
        val bridge = PluginFetchBridge(listOf("api.example.com"), factory)

        val allowed = bridge.fetch("https://api.example.com/search?q=test")
        assertTrue(allowed.ok)
        assertEquals(200, allowed.status)
        assertEquals("""{"ok":1}""", allowed.body)

        val wrongHost = bridge.fetch("https://other.example.com/data")
        assertFalse(wrongHost.ok)

        val plainHttp = bridge.fetch("http://api.example.com/search")
        assertFalse(plainHttp.ok)

        val lanIp = bridge.fetch("https://192.168.1.10/admin")
        assertFalse(lanIp.ok)
    }

    @Test
    fun enforcesMethodAllowlistAnd64KbPostBodyCap() {
        val factory = fakeCallFactory { req -> okResponse(req, "posted") }
        val bridge = PluginFetchBridge(listOf("api.example.com"), factory)

        val deleteRes = bridge.fetch("https://api.example.com/x", method = "DELETE")
        assertFalse(deleteRes.ok)

        val tooBigPost = bridge.fetch(
            "https://api.example.com/x",
            method = "POST",
            body = "x".repeat(PluginFetchBridge.MAX_REQUEST_BODY_BYTES + 1)
        )
        assertFalse(tooBigPost.ok)

        val validPost = bridge.fetch(
            "https://api.example.com/x",
            method = "POST",
            body = """{"id":1}"""
        )
        assertTrue(validPost.ok)
        assertEquals("posted", validPost.body)
    }

    @Test
    fun enforcesMax6CallsPerInvocation() {
        val factory = fakeCallFactory { req -> okResponse(req, "ok") }
        val bridge = PluginFetchBridge(listOf("api.example.com"), factory)

        repeat(PluginFetchBridge.MAX_FETCH_CALLS) { idx ->
            val res = bridge.fetch("https://api.example.com/item/$idx")
            assertTrue("Call ${idx + 1} should succeed", res.ok)
        }
        val seventh = bridge.fetch("https://api.example.com/item/7")
        assertFalse(seventh.ok)
        assertTrue(seventh.error.orEmpty().contains("maximum"))
    }

    @Test
    fun enforces2MbResponseBodyCap() {
        val oversized = "a".repeat(PluginFetchBridge.MAX_RESPONSE_BODY_BYTES + 10)
        val factory = fakeCallFactory { req -> okResponse(req, oversized) }
        val bridge = PluginFetchBridge(listOf("api.example.com"), factory)

        val res = bridge.fetch("https://api.example.com/huge")
        assertFalse(res.ok)
        assertTrue(res.error.orEmpty().contains("2 MB"))
    }

    @Test
    fun revalidatesRedirectsAndBlocksUndeclaredOrExcessiveHops() {
        val hopCounter = AtomicInteger(0)
        val factory = fakeCallFactory { req ->
            when (req.url.encodedPath) {
                "/to-allowed" -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                    .header("Location", "https://cdn.example.com/final")
                    .body("".toResponseBody(null)).build()
                "/to-blocked" -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                    .header("Location", "https://127.0.0.1/secret")
                    .body("".toResponseBody(null)).build()
                "/loop" -> {
                    hopCounter.incrementAndGet()
                    Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                        .header("Location", "https://api.example.com/loop")
                        .body("".toResponseBody(null)).build()
                }
                else -> okResponse(req, "final-body")
            }
        }
        val bridge = PluginFetchBridge(listOf("api.example.com", "cdn.example.com"), factory)

        val allowedRedirect = bridge.fetch("https://api.example.com/to-allowed")
        assertTrue(allowedRedirect.ok)
        assertEquals("final-body", allowedRedirect.body)

        val blockedRedirect = bridge.fetch("https://api.example.com/to-blocked")
        assertFalse(blockedRedirect.ok)

        val tooManyRedirects = bridge.fetch("https://api.example.com/loop")
        assertFalse(tooManyRedirects.ok)
        assertEquals(PluginFetchBridge.MAX_REDIRECTS + 1, hopCounter.get())
    }

    @Test
    fun usesOnlyDirectRoutesAndDoesNotCarryCredentials() {
        val client = PluginFetchBridge.defaultClient()
        assertEquals(Proxy.NO_PROXY, client.proxy)
        assertEquals(CookieJar.NO_COOKIES, client.cookieJar)
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        assertEquals(5000, client.callTimeoutMillis)

        val bridge = PluginFetchBridge(listOf("example.com"), fakeCallFactory { request ->
            assertEquals("text/plain", request.header("Accept"))
            assertEquals(setOf("Accept"), request.headers.names())
            okResponse(request)
        })
        assertTrue(bridge.fetch("https://example.com", headers = mapOf(
            "Accept" to "text/plain",
            "Authorization" to "fixture",
            "Cookie" to "fixture",
            "X-Quern-Code" to "fixture",
            "User-Agent" to "bad\u0000value"
        )).ok)
    }

    @Test
    fun publicIpGuard_rejectsPrivateLoopbackLinkLocalCgnatAndUla() {
        val blockedIps = listOf(
            "127.0.0.1",
            "10.0.0.1",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.1.10",
            "169.254.169.254",
            "100.64.0.1",
            "0.0.0.0",
            "224.0.0.1",
            "2001:db8::1",
            "3fff::1",
            "::1",
            "fe80::1",
            "fc00::1",
            "fd12:3456::1",
            "::ffff:127.0.0.1",
            "::ffff:192.168.1.10"
        )
        for (ip in blockedIps) {
            assertFalse(
                "Expected $ip to be blocked",
                PluginFetchBridge.isPublicIpAddress(InetAddress.getByName(ip))
            )
        }

        val publicIps = listOf("93.184.216.34", "1.1.1.1", "8.8.8.8", "2606:2800:220:1:248:1893:25c8:1946")
        for (ip in publicIps) {
            assertTrue(
                "Expected $ip to be allowed",
                PluginFetchBridge.isPublicIpAddress(InetAddress.getByName(ip))
            )
        }
    }
}
