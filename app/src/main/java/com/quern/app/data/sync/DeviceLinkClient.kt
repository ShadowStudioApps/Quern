package com.quern.app.data.sync

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder

data class PendingDeviceLink(
    /** Non-null for same-Wi-Fi LAN NSD / manual IP fallback; null for v2 Supabase relay QRs. */
    val tvOrigin: String? = null,
    val tvPublicKeyB64: String,
    val sessionId: String,
    val deviceName: String,
    val protocolVersion: Int = 2
) {
    val isRelay: Boolean get() = tvOrigin.isNullOrBlank()
}

data class TvLinkInfo(
    val active: Boolean,
    val deviceName: String,
    val expiresInSec: Long,
    val locked: Boolean,
    val completed: Boolean
)

sealed interface RelayPollResult {
    data object Pending : RelayPollResult
    data class Approved(val envelopeJson: String) : RelayPollResult
    data object Consumed : RelayPollResult
    data object Expired : RelayPollResult
    data object NetworkError : RelayPollResult
}

enum class RelayConsumedStatus {
    PENDING,
    CONSUMED,
    EXPIRED,
    NETWORK_ERROR
}

sealed interface DeviceLinkSubmitResult {
    data class Success(val email: String) : DeviceLinkSubmitResult
    data class ApprovedWaitingTv(val email: String) : DeviceLinkSubmitResult
    data object Expired : DeviceLinkSubmitResult
    data object AlreadyUsed : DeviceLinkSubmitResult
    data object Inactive : DeviceLinkSubmitResult
    data object NoInternet : DeviceLinkSubmitResult
    data class Failed(val detail: String) : DeviceLinkSubmitResult
}

/**
 * Device-linking client for both:
 * 1) Protocol v2 Supabase relay (`public.quern_device_links`), which works over any network
 *    including mobile data with one tap on the phone (no 6-digit code to type), and
 * 2) Same-Wi-Fi LAN fallback (NSD `_quern-link._tcp` / manual IP) using the same v2 one-tap
 *    ECDH + HKDF-SHA256 + AES-256-GCM protocol.
 *
 * Security hygiene: never logs tokens, keys, envelopes, or session ids (logs only high-level
 * lifecycle transitions: created / approved / consumed / expired).
 */
object DeviceLinkClient {
    private const val TAG = "QuernDeviceLink"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val json = Json { ignoreUnknownKeys = true }

    /** Builds the v2 QR URI shown on the signed-out TV (contains zero secrets). */
    fun buildRelayQrUri(sessionId: String, tvPublicKeyB64: String, deviceName: String): String {
        val cleanName = DeviceLinkCrypto.normalizeDeviceName(deviceName)
        val encodedName = URLEncoder.encode(cleanName, "UTF-8").replace("+", "%20")
        return "quern://link?v=2&s=$sessionId&pk=$tvPublicKeyB64&n=$encodedName"
    }

    /**
     * Parses:
     * - `quern://link?v=2&s=<sessionId>&pk=<tvPublicKey>&n=<tvName>` (v2 relay QR / deep link),
     * - `quern://link?host=<lan-origin>&pk=<tvPublicKey>&s=<sessionId>&n=<tvName>` (LAN deep link), or
     * - `http://<lan-ip>:<port>/link#pk=...&s=...&n=...` (LAN QR fallback).
     */
    fun parseDeepLink(uriString: String?): PendingDeviceLink? = parseQrOrLink(uriString)

    fun parseQrOrLink(rawString: String?): PendingDeviceLink? {
        if (rawString.isNullOrBlank()) return null
        val trimmed = rawString.trim()
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase().orEmpty()

        val host: String?
        val pk: String
        val sessionId: String
        val deviceName: String
        val version: Int

        when {
            scheme == "quern" && uri.host.equals("link", ignoreCase = true) -> {
                val rawHost = uri.getQueryParameter("host")?.trim().orEmpty().trimEnd('/')
                val rawV = uri.getQueryParameter("v")?.trim()?.toIntOrNull()
                pk = uri.getQueryParameter("pk")?.trim().orEmpty()
                sessionId = uri.getQueryParameter("s")?.trim().orEmpty()
                deviceName = DeviceLinkCrypto.normalizeDeviceName(uri.getQueryParameter("n"))

                if (rawHost.isNotBlank()) {
                    if (!DeviceLinkCrypto.isAllowedLanOrigin(rawHost)) return null
                    host = rawHost
                    version = rawV ?: 2
                } else {
                    if (rawV != 2) return null
                    host = null
                    version = 2
                }
            }
            (scheme == "http" || scheme == "https") &&
                uri.path.orEmpty().trimEnd('/').equals("/link", ignoreCase = true) &&
                !uri.fragment.isNullOrBlank() -> {
                val authority = uri.encodedAuthority?.takeIf { it.isNotBlank() } ?: return null
                val candidateHost = "$scheme://$authority"
                if (!DeviceLinkCrypto.isAllowedLanOrigin(candidateHost)) return null
                host = candidateHost
                val fragUri = runCatching { Uri.parse("quern://frag?${uri.encodedFragment}") }.getOrNull()
                    ?: return null
                pk = fragUri.getQueryParameter("pk")?.trim().orEmpty()
                sessionId = fragUri.getQueryParameter("s")?.trim().orEmpty()
                deviceName = DeviceLinkCrypto.normalizeDeviceName(fragUri.getQueryParameter("n"))
                version = fragUri.getQueryParameter("v")?.trim()?.toIntOrNull() ?: 2
            }
            else -> return null
        }

        if (sessionId.length !in 16..64) return null
        if (runCatching { DeviceLinkCrypto.decodePublicKey(pk) }.isFailure) return null

        return PendingDeviceLink(
            tvOrigin = host,
            tvPublicKeyB64 = pk,
            sessionId = sessionId,
            deviceName = deviceName,
            protocolVersion = version
        )
    }

    // ---- Supabase Relay (TV side, anon) ----

    /** TV (signed out): inserts a 5-minute relay row into `public.quern_device_links`. */
    suspend fun createRelaySession(
        httpClient: OkHttpClient,
        sessionId: String,
        tvPublicKeyB64: String,
        tvName: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanName = DeviceLinkCrypto.normalizeDeviceName(tvName)
        val body = buildJsonObject {
            put("session_id", sessionId)
            put("tv_public_key", tvPublicKeyB64)
            put("tv_name", cleanName)
        }.toString()

        val req = Request.Builder()
            .url("${QuernCloudConfig.SUPABASE_URL}/rest/v1/quern_device_links")
            .header("apikey", QuernCloudConfig.PUBLISHABLE_KEY)
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .post(body.toRequestBody(JSON_MEDIA))
            .build()

        try {
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    Log.i(TAG, "created")
                    Result.success(Unit)
                } else {
                    Log.w(TAG, "create failed (HTTP ${resp.code})")
                    Result.failure(IOException("HTTP ${resp.code}"))
                }
            }
        } catch (e: IOException) {
            Result.failure(e)
        }
    }

    /** TV (signed out): polls `rpc/quern_link_poll` for an approved sealed envelope (single-use). */
    suspend fun pollRelaySession(
        httpClient: OkHttpClient,
        sessionId: String
    ): RelayPollResult = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("p_session", sessionId) }.toString()
        val req = Request.Builder()
            .url("${QuernCloudConfig.SUPABASE_URL}/rest/v1/rpc/quern_link_poll")
            .header("apikey", QuernCloudConfig.PUBLISHABLE_KEY)
            .header("Content-Type", "application/json")
            .post(body.toRequestBody(JSON_MEDIA))
            .build()

        try {
            httpClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@use RelayPollResult.NetworkError
                val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
                    ?: return@use RelayPollResult.NetworkError
                when ((obj["status"] as? JsonPrimitive)?.contentOrNull) {
                    "pending" -> RelayPollResult.Pending
                    "approved" -> {
                        val env = (obj["envelope"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        if (env.isNotBlank()) {
                            Log.i(TAG, "consumed")
                            RelayPollResult.Approved(env)
                        } else {
                            RelayPollResult.Expired
                        }
                    }
                    "consumed" -> {
                        Log.i(TAG, "consumed")
                        RelayPollResult.Consumed
                    }
                    "expired" -> {
                        Log.i(TAG, "expired")
                        RelayPollResult.Expired
                    }
                    else -> RelayPollResult.NetworkError
                }
            }
        } catch (_: IOException) {
            RelayPollResult.NetworkError
        }
    }

    /** TV (signed out): best-effort cleanup of an abandoned unapproved relay row by exact session id. */
    suspend fun cancelRelaySession(httpClient: OkHttpClient, sessionId: String) {
        if (sessionId.length !in 16..64) return
        withContext(Dispatchers.IO) {
            com.quern.app.data.runSuspendCatching {
                val body = buildJsonObject { put("p_session", sessionId) }.toString()
                val req = Request.Builder()
                    .url("${QuernCloudConfig.SUPABASE_URL}/rest/v1/rpc/quern_link_cancel")
                    .header("apikey", QuernCloudConfig.PUBLISHABLE_KEY)
                    .header("Content-Type", "application/json")
                    .post(body.toRequestBody(JSON_MEDIA))
                    .build()
                httpClient.newCall(req).execute().close()
            }
        }
    }

    // ---- Supabase Relay (Phone side, authenticated) ----

    /**
     * Phone (signed in): seals [bundle] using v2 ECDH+HKDF+AES-GCM and calls `rpc/quern_link_approve`.
     * Works on mobile data and Wi-Fi alike.
     */
    suspend fun approveRelayLink(
        quernAccount: QuernAccount,
        request: PendingDeviceLink,
        bundle: DeviceLinkCrypto.LinkCredentialBundle
    ): DeviceLinkSubmitResult {
        val envelopeJson = withContext(Dispatchers.Default) {
            runCatching {
                val sealed = DeviceLinkCrypto.sealForTvV2(
                    tvPublicKeyB64 = request.tvPublicKeyB64,
                    sessionId = request.sessionId,
                    tvName = request.deviceName,
                    bundle = bundle
                )
                DeviceLinkCrypto.encodeEnvelopeV2(sealed)
            }.getOrNull()
        } ?: return DeviceLinkSubmitResult.Failed("Encryption failed")

        val bodyJson = buildJsonObject {
            put("p_session", request.sessionId)
            put("p_envelope", envelopeJson)
        }.toString()

        return try {
            quernAccount.authorizedCall { token ->
                Request.Builder()
                    .url("${QuernCloudConfig.SUPABASE_URL}/rest/v1/rpc/quern_link_approve")
                    .header("Authorization", "Bearer $token")
                    .post(bodyJson.toRequestBody(JSON_MEDIA))
                    .build()
            }.use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@use if (resp.code == 401) {
                        DeviceLinkSubmitResult.Failed("auth_required")
                    } else {
                        DeviceLinkSubmitResult.Failed("HTTP ${resp.code}")
                    }
                }
                val result = runCatching { json.parseToJsonElement(text).jsonPrimitive.contentOrNull }
                    .getOrNull()
                    ?: text.trim().trim('"')
                when (result) {
                    "approved" -> {
                        Log.i(TAG, "approved")
                        DeviceLinkSubmitResult.ApprovedWaitingTv(bundle.email)
                    }
                    "already_used" -> DeviceLinkSubmitResult.AlreadyUsed
                    "expired", "not_found" -> {
                        Log.i(TAG, "expired")
                        DeviceLinkSubmitResult.Expired
                    }
                    "unauthorized" -> DeviceLinkSubmitResult.Failed("auth_required")
                    else -> DeviceLinkSubmitResult.Failed(result.ifBlank { "approve_failed" })
                }
            }
        } catch (e: AccountException) {
            when (e.reason) {
                AccountError.NETWORK -> DeviceLinkSubmitResult.NoInternet
                AccountError.WRONG_CREDENTIALS -> DeviceLinkSubmitResult.Failed("auth_required")
                else -> DeviceLinkSubmitResult.Failed(e.reason.name.lowercase())
            }
        } catch (_: IOException) {
            DeviceLinkSubmitResult.NoInternet
        }
    }

    /** Phone (signed in): polls `rpc/quern_link_status` until the TV consumes the approved row. */
    suspend fun pollRelayConsumedStatus(
        quernAccount: QuernAccount,
        sessionId: String
    ): RelayConsumedStatus {
        val bodyJson = buildJsonObject { put("p_session", sessionId) }.toString()
        return try {
            quernAccount.authorizedCall { token ->
                Request.Builder()
                    .url("${QuernCloudConfig.SUPABASE_URL}/rest/v1/rpc/quern_link_status")
                    .header("Authorization", "Bearer $token")
                    .post(bodyJson.toRequestBody(JSON_MEDIA))
                    .build()
            }.use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@use RelayConsumedStatus.NETWORK_ERROR
                val status = runCatching { json.parseToJsonElement(text).jsonPrimitive.contentOrNull }
                    .getOrNull()
                    ?: text.trim().trim('"')
                when (status) {
                    "consumed" -> {
                        Log.i(TAG, "consumed")
                        RelayConsumedStatus.CONSUMED
                    }
                    "pending" -> RelayConsumedStatus.PENDING
                    "expired", "not_found" -> {
                        Log.i(TAG, "expired")
                        RelayConsumedStatus.EXPIRED
                    }
                    else -> RelayConsumedStatus.NETWORK_ERROR
                }
            }
        } catch (_: AccountException) {
            RelayConsumedStatus.NETWORK_ERROR
        } catch (_: IOException) {
            RelayConsumedStatus.NETWORK_ERROR
        }
    }

    // ---- Same-Wi-Fi LAN fallback (NSD / manual TV IP, v2 one-tap) ----

    fun normalizeManualTvOrigin(rawInput: String?): String? {
        val cleaned = rawInput?.trim().orEmpty()
        if (cleaned.isBlank()) return null
        val withScheme = if (cleaned.startsWith("http://", ignoreCase = true) ||
            cleaned.startsWith("https://", ignoreCase = true)
        ) {
            cleaned
        } else {
            "http://$cleaned"
        }
        val parsed = runCatching { java.net.URI(withScheme) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val rawHost = parsed.host?.takeIf { it.isNotBlank() } ?: return null
        val port = if (parsed.port == -1) 8787 else parsed.port
        if (port !in 1..65535) return null
        val formattedHost = if (':' in rawHost && !rawHost.startsWith("[")) "[$rawHost]" else rawHost
        val origin = "$scheme://$formattedHost:$port"
        return origin.takeIf { DeviceLinkCrypto.isAllowedLanOrigin(it) }
    }

    suspend fun resolveTvAddress(
        httpClient: OkHttpClient,
        rawInput: String
    ): Result<PendingDeviceLink> = withContext(Dispatchers.IO) {
        parseQrOrLink(rawInput)?.let { return@withContext Result.success(it) }

        val origin = normalizeManualTvOrigin(rawInput)
            ?: return@withContext Result.failure(IllegalArgumentException("invalid_address"))

        val req = Request.Builder()
            .url("$origin/api/link/discover")
            .get()
            .build()
        try {
            httpClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
                val active = resp.isSuccessful && (obj?.get("active") as? JsonPrimitive)?.booleanOrNull == true
                if (!active) {
                    return@use Result.failure(IllegalStateException("inactive"))
                }
                val pk = (obj["pk"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val sessionId = (obj["s"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val deviceName = DeviceLinkCrypto.normalizeDeviceName(
                    (obj["deviceName"] as? JsonPrimitive)?.contentOrNull
                )
                if (sessionId.length !in 16..64 ||
                    runCatching { DeviceLinkCrypto.decodePublicKey(pk) }.isFailure
                ) {
                    return@use Result.failure(IllegalStateException("invalid_manifest"))
                }
                Result.success(
                    PendingDeviceLink(
                        tvOrigin = origin,
                        tvPublicKeyB64 = pk,
                        sessionId = sessionId,
                        deviceName = deviceName,
                        protocolVersion = 2
                    )
                )
            }
        } catch (e: IOException) {
            Result.failure(IOException("network", e))
        }
    }

    suspend fun fetchTvInfo(
        httpClient: OkHttpClient,
        request: PendingDeviceLink
    ): TvLinkInfo? = withContext(Dispatchers.IO) {
        val origin = request.tvOrigin?.takeIf { DeviceLinkCrypto.isAllowedLanOrigin(it) }
            ?: return@withContext null
        val encodedSession = URLEncoder.encode(request.sessionId, "UTF-8")
        val req = Request.Builder()
            .url("$origin/api/link/info?s=$encodedSession")
            .get()
            .build()
        com.quern.app.data.runSuspendCatching {
            httpClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
                    ?: return@use TvLinkInfo(
                        active = false,
                        deviceName = request.deviceName,
                        expiresInSec = 0L,
                        locked = false,
                        completed = false
                    )
                TvLinkInfo(
                    active = obj["active"]?.jsonPrimitive?.booleanOrNull == true && resp.isSuccessful,
                    deviceName = obj["deviceName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: request.deviceName,
                    expiresInSec = obj["expiresInSec"]?.jsonPrimitive?.longOrNull ?: 0L,
                    locked = obj["locked"]?.jsonPrimitive?.booleanOrNull == true,
                    completed = obj["completed"]?.jsonPrimitive?.booleanOrNull == true
                )
            }
        }.getOrNull()
    }

    /** Phone (LAN fallback): seals v2 envelope (no code6) and POSTs directly to the TV on Wi-Fi. */
    suspend fun approveLanLink(
        httpClient: OkHttpClient,
        request: PendingDeviceLink,
        bundle: DeviceLinkCrypto.LinkCredentialBundle
    ): DeviceLinkSubmitResult {
        val origin = request.tvOrigin?.takeIf { DeviceLinkCrypto.isAllowedLanOrigin(it) }
            ?: return DeviceLinkSubmitResult.Failed("Untrusted host")

        val bodyJson = withContext(Dispatchers.Default) {
            com.quern.app.data.runSuspendCatching {
                val envelope = DeviceLinkCrypto.sealForTvV2(
                    tvPublicKeyB64 = request.tvPublicKeyB64,
                    sessionId = request.sessionId,
                    tvName = request.deviceName,
                    bundle = bundle
                )
                DeviceLinkCrypto.encodeEnvelopeV2(envelope)
            }.getOrNull()
        } ?: return DeviceLinkSubmitResult.Failed("Encryption failed")

        return withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("$origin/api/link/complete")
                .post(bodyJson.toRequestBody(JSON_MEDIA))
                .build()
            try {
                httpClient.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
                    val errorCode = (obj?.get("error") as? JsonPrimitive)?.contentOrNull.orEmpty()
                    when {
                        resp.isSuccessful && (obj?.get("ok") as? JsonPrimitive)?.booleanOrNull == true -> {
                            Log.i(TAG, "consumed")
                            DeviceLinkSubmitResult.Success(
                                (obj["email"] as? JsonPrimitive)?.contentOrNull ?: bundle.email
                            )
                        }
                        errorCode == "expired" || resp.code == 410 -> DeviceLinkSubmitResult.Expired
                        errorCode == "already_used" || resp.code == 409 -> DeviceLinkSubmitResult.AlreadyUsed
                        errorCode == "inactive" || errorCode == "invalid_session" -> DeviceLinkSubmitResult.Inactive
                        else -> DeviceLinkSubmitResult.Failed(errorCode.ifBlank { "HTTP ${resp.code}" })
                    }
                }
            } catch (_: IOException) {
                DeviceLinkSubmitResult.NoInternet
            }
        }
    }
}
