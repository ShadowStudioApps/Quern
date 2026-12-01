package com.quern.app.data.plugins

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import java.net.UnknownHostException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * JSON envelope returned over the AIDL `ParcelFileDescriptor` pipe for each `quernFetch` call.
 */
@Serializable
data class PluginFetchResponse(
    val ok: Boolean,
    val status: Int = 0,
    val headers: Map<String, String> = emptyMap(),
    val body: String = "",
    val error: String? = null
)

/**
 * Per-invocation host-restricted `quernFetch` bridge executed exclusively inside the main process.
 *
 * Enforces every security limit from `docs/plugins-design.md`:
 * - Dedicated unauthenticated OkHttp client (`CookieJar.NO_COOKIES`, `followRedirects(false)`).
 * - Strict exact-host allowlist matching the plugin's manifest `declaredHosts`.
 * - SSRF / LAN DNS guard rejecting loopback, private, link-local, CGNAT, ULA, multicast, and
 *   unspecified IPv4/IPv6 addresses on every hop.
 * - Manual redirect handling up to 3 hops, re-validating `https://`, declared hosts, and DNS.
 * - 5 s per-request timeout, 2 MB streaming response body cap, 64 KB POST request body cap,
 *   and max 6 `quernFetch` calls per `getStreams` invocation.
 */
class PluginFetchBridge(
    declaredHosts: Collection<String>,
    private val callFactory: Call.Factory = defaultClient()
) {
    private val allowedHosts: Set<String> = declaredHosts
        .mapNotNull { PluginManifestValidator.normalizePublicHostname(it) }
        .toSet()

    private val callCount = AtomicInteger(0)
    private val cancelled = AtomicBoolean(false)
    private val inFlightCalls = CopyOnWriteArrayList<Call>()

    /** Cancels all in-flight OkHttp calls and rejects any subsequent fetch calls. */
    fun cancelAll() {
        cancelled.set(true)
        for (call in inFlightCalls) {
            runCatching { call.cancel() }
        }
        inFlightCalls.clear()
    }

    /** Executes one host-restricted `quernFetch` call and returns a [PluginFetchResponse]. */
    fun fetch(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null
    ): PluginFetchResponse {
        if (cancelled.get()) {
            return errorResponse("Invocation cancelled")
        }

        val currentCallNumber = callCount.incrementAndGet()
        if (currentCallNumber > MAX_FETCH_CALLS) {
            return errorResponse("Exceeded maximum of $MAX_FETCH_CALLS quernFetch calls per invocation")
        }

        val normalizedMethod = method.trim().uppercase().ifEmpty { "GET" }
        if (normalizedMethod != "GET" && normalizedMethod != "POST") {
            return errorResponse("Unsupported HTTP method (allowed: GET, POST)")
        }

        val requestBodyBytes = if (normalizedMethod == "POST" && body != null) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_REQUEST_BODY_BYTES) {
                return errorResponse("Request body exceeds 64 KB limit (${bytes.size} bytes)")
            }
            bytes
        } else {
            null
        }

        var currentUrl = validateAllowedUrl(url)
            ?: return errorResponse("URL is not an allowed https:// host declared by this plugin")
        var currentMethod = normalizedMethod
        var currentBodyBytes = requestBodyBytes
        val sanitizedRequestHeaders = sanitizeRequestHeaders(headers)

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(REQUEST_TIMEOUT_SECONDS)
        var redirects = 0
        while (true) {
            if (cancelled.get()) return errorResponse("Invocation cancelled")
            if (deadline - System.nanoTime() <= 0) return errorResponse("Request timed out")

            val reqBuilder = Request.Builder().url(currentUrl)
            for ((k, v) in sanitizedRequestHeaders) {
                reqBuilder.header(k, v)
            }
            if (currentMethod == "POST") {
                val contentType = sanitizedRequestHeaders["Content-Type"]
                    ?: "application/json; charset=utf-8"
                reqBuilder.post((currentBodyBytes ?: ByteArray(0)).toRequestBody(contentType.toMediaTypeOrNull()))
            } else {
                reqBuilder.get()
            }

            val call = callFactory.newCall(reqBuilder.build())
            call.timeout().deadlineNanoTime(deadline)
            inFlightCalls.add(call)
            try {
                if (cancelled.get()) {
                    call.cancel()
                    return errorResponse("Invocation cancelled")
                }

                call.execute().use { response ->
                    val status = response.code
                    if (status in REDIRECT_STATUS_CODES) {
                        if (redirects >= MAX_REDIRECTS) {
                            return errorResponse("Too many redirects (max $MAX_REDIRECTS)")
                        }
                        val location = response.header("Location")?.trim().orEmpty()
                        if (location.isEmpty()) {
                            return errorResponse("Redirect missing Location header")
                        }
                        val resolved = resolveRedirectUrl(currentUrl, location)
                            ?: return errorResponse("Redirect target is not an allowed https:// host")
                        currentUrl = resolved
                        if (status == 303 || ((status == 301 || status == 302) && currentMethod == "POST")) {
                            currentMethod = "GET"
                            currentBodyBytes = null
                        }
                        redirects++
                        // Continue to next hop
                    } else {
                        val responseBytes = readBoundedBody(response.body)
                            ?: return errorResponse("Response body exceeds 2 MB limit")
                        val responseHeaders = LinkedHashMap<String, String>()
                        for (name in response.headers.names()) {
                            val value = response.header(name) ?: continue
                            responseHeaders[name.lowercase()] = value
                        }
                        return PluginFetchResponse(
                            ok = true,
                            status = status,
                            headers = responseHeaders,
                            body = responseBytes.toString(Charsets.UTF_8)
                        )
                    }
                }
            } catch (_: IOException) {
                return errorResponse("Network request failed")
            } finally {
                inFlightCalls.remove(call)
            }
        }
    }

    /** Convenience overload parsing JSON-encoded headers and returning a JSON-encoded envelope. */
    fun fetchJson(
        url: String,
        method: String?,
        headersJson: String?,
        body: String?
    ): String {
        val parsedHeaders = if (!headersJson.isNullOrBlank()) {
            runCatching { json.decodeFromString<Map<String, String>>(headersJson) }
                .getOrDefault(emptyMap())
        } else {
            emptyMap()
        }
        val response = fetch(
            url = url,
            method = method ?: "GET",
            headers = parsedHeaders,
            body = body
        )
        return json.encodeToString(response)
    }

    private fun validateAllowedUrl(rawUrl: String): String? {
        val canonical = PluginManifestValidator.validatePublicHttpsUrl(rawUrl) ?: return null
        val host = runCatching { URI(canonical).host }.getOrNull() ?: return null
        val normalizedHost = PluginManifestValidator.normalizePublicHostname(host) ?: return null
        return if (normalizedHost in allowedHosts) canonical else null
    }

    private fun resolveRedirectUrl(baseUrl: String, location: String): String? {
        val resolved = runCatching { URI(baseUrl).resolve(location).toString() }.getOrNull()
            ?: return null
        return validateAllowedUrl(resolved)
    }

    private fun sanitizeRequestHeaders(headers: Map<String, String>): Map<String, String> {
        if (headers.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for ((rawKey, rawVal) in headers) {
            if (out.size >= MAX_REQUEST_HEADERS) break
            val canonical = ALLOWED_REQUEST_HEADERS[rawKey.trim().lowercase()] ?: continue
            val cleanVal = PluginOutputSanitizer.sanitizeHeaderValue(rawVal, 512) ?: continue
            out[canonical] = cleanVal
        }
        return out
    }

    private fun readBoundedBody(body: okhttp3.ResponseBody?): ByteArray? {
        if (body == null) return ByteArray(0)
        val contentLength = body.contentLength()
        if (contentLength > MAX_RESPONSE_BODY_BYTES) return null

        val source = body.byteStream()
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = source.read(buffer)
            if (read == -1) break
            total += read
            if (total > MAX_RESPONSE_BODY_BYTES) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun errorResponse(message: String): PluginFetchResponse =
        PluginFetchResponse(ok = false, status = 0, error = message)

    companion object {
        const val REQUEST_TIMEOUT_SECONDS: Long = 5L
        const val MAX_RESPONSE_BODY_BYTES: Int = 2 * 1024 * 1024 // 2 MB
        const val MAX_REQUEST_BODY_BYTES: Int = 64 * 1024 // 64 KB
        const val MAX_FETCH_CALLS: Int = 6
        const val MAX_REDIRECTS: Int = 3
        const val MAX_REQUEST_HEADERS: Int = 8

        private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)

        private val ALLOWED_REQUEST_HEADERS = mapOf(
            "user-agent" to "User-Agent",
            "referer" to "Referer",
            "origin" to "Origin",
            "accept" to "Accept",
            "accept-language" to "Accept-Language",
            "content-type" to "Content-Type",
            "range" to "Range"
        )

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        /** Dedicated unauthenticated OkHttpClient with no cookies, no auto-redirects, and public-only DNS. */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .dns(PublicOnlyDns)
            .proxy(Proxy.NO_PROXY)
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

        /**
         * Custom OkHttp [Dns] rejecting any hostname that resolves to a non-public IPv4/IPv6 address
         * (loopback, private RFC1918, link-local, CGNAT, ULA, multicast, or unspecified).
         */
        object PublicOnlyDns : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val addresses = Dns.SYSTEM.lookup(hostname)
                if (addresses.isEmpty()) {
                    throw UnknownHostException("No DNS records")
                }
                for (address in addresses) {
                    if (!isPublicIpAddress(address)) {
                        throw UnknownHostException("Blocked non-public IP address")
                    }
                }
                return addresses
            }
        }

        /** Returns `true` only if [address] is a globally routable public IPv4 or IPv6 address. */
        fun isPublicIpAddress(address: InetAddress): Boolean {
            if (address.isAnyLocalAddress ||
                address.isLoopbackAddress ||
                address.isLinkLocalAddress ||
                address.isSiteLocalAddress ||
                address.isMulticastAddress
            ) {
                return false
            }

            return when (address) {
                is Inet4Address -> isPublicIpv4Bytes(address.address)
                is Inet6Address -> isPublicIpv6Bytes(address.address)
                else -> false
            }
        }

        private fun isPublicIpv6Bytes(bytes: ByteArray): Boolean {
            val prefix = bytes.take(4).map { it.toInt() and 0xFF }
            val mapped = bytes.take(10).all { it == 0.toByte() } &&
                bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()
            // Allow the standard NAT64 prefix only when its embedded address is public.
            val nat64 = prefix == listOf(0, 0x64, 0xff, 0x9b) &&
                bytes.sliceArray(4..11).all { it == 0.toByte() }
            if (mapped || nat64) return isPublicIpv4Bytes(bytes.copyOfRange(12, 16))

            val (first, second, third, fourth) = prefix
            if (first !in 0x20..0x3f) return false // Outside global unicast (2000::/3).
            if (first == 0x20 && second == 0x02) return false // 6to4 translation.
            if (first == 0x20 && second == 0x01) {
                if (third < 2) return false // Protocol assignments, including Teredo.
                if (third == 0x0d && fourth == 0xb8) return false // Documentation.
            }
            return first != 0x3f || second != 0xff // Documentation.
        }

        private fun isPublicIpv4Bytes(b: ByteArray): Boolean {
            if (b.size != 4) return false
            val o0 = b[0].toInt() and 0xFF
            val o1 = b[1].toInt() and 0xFF
            val o2 = b[2].toInt() and 0xFF
            return when {
                o0 == 0 -> false // 0.0.0.0/8
                o0 == 10 -> false // 10.0.0.0/8
                o0 == 100 && o1 in 64..127 -> false // 100.64.0.0/10 (CGNAT)
                o0 == 127 -> false // 127.0.0.0/8 (loopback)
                o0 == 169 && o1 == 254 -> false // 169.254.0.0/16 (link-local)
                o0 == 172 && o1 in 16..31 -> false // 172.16.0.0/12 (private)
                o0 == 192 && o1 == 0 && o2 == 0 -> false // 192.0.0.0/24
                o0 == 192 && o1 == 0 && o2 == 2 -> false // TEST-NET-1
                o0 == 192 && o1 == 168 -> false // 192.168.0.0/16 (private)
                o0 == 198 && o1 in 18..19 -> false // 198.18.0.0/15 (benchmark)
                o0 == 198 && o1 == 51 && o2 == 100 -> false // TEST-NET-2
                o0 == 203 && o1 == 0 && o2 == 113 -> false // TEST-NET-3
                o0 == 192 && o1 == 88 && o2 == 99 -> false // Deprecated 6to4 relay
                o0 >= 224 -> false // multicast + reserved + broadcast
                else -> true
            }
        }
    }
}

/** Cancel an in-flight manifest or script request when its owning coroutine ends. */
internal suspend fun <T> Call.readPluginResponse(read: (Response) -> T): T =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(IOException("Plugin network request failed"))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (continuation.isActive) continuation.resumeWith(runCatching { read(it) })
                }
            }
        })
    }
