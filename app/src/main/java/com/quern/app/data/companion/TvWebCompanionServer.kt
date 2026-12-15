package com.quern.app.data.companion

import com.quern.app.data.servers.ServerUrlSanitizer
import com.quern.app.data.stability.DiagnosticSanitizer
import android.util.Log
import com.quern.app.data.QuernRepository
import com.quern.app.data.local.PinHasher
import com.quern.app.data.local.SettingsStore
import com.quern.app.data.plugins.PluginManifestValidator
import com.quern.app.data.plugins.PluginRepositoryManager
import com.quern.app.data.sync.AccountCrypto
import com.quern.app.data.sync.AccountError
import com.quern.app.data.sync.AccountException
import com.quern.app.data.sync.CloudSyncManager
import com.quern.app.data.sync.DeviceLinkClient
import com.quern.app.data.sync.DeviceLinkCrypto
import com.quern.app.data.sync.QuernAccount
import com.quern.app.data.sync.RelayPollResult
import kotlinx.coroutines.delay
import com.quern.app.domain.model.AppLanguage
import com.quern.app.domain.model.withCrystalTheme
import com.quern.app.domain.model.AppThemePreset
import com.quern.app.domain.model.AudioLanguage
import com.quern.app.domain.model.DebridServiceType
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaServerType
import com.quern.app.domain.model.NavigationStyle
import com.quern.app.domain.model.PlayerEngine
import com.quern.app.domain.model.SubtitleLanguage
import com.quern.app.domain.model.TmdbConfig
import com.quern.app.domain.model.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okio.buffer
import okio.source
import com.quern.app.data.sync.QuernSyncEngine
import com.quern.app.data.sync.BackupFailure
import com.quern.app.data.sync.backupFilename
import java.net.Inet4Address
import java.io.IOException
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.KeyPair
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class DeviceLinkSessionState(
    val sessionId: String = "",
    val publicKeyB64: String = "",
    val deviceName: String = "",
    val expiresAtMs: Long = 0L,
    val isActive: Boolean = false,
    val isRelayReady: Boolean = false,
    val isCompleted: Boolean = false,
    val isSigningIn: Boolean = false,
    val isSignedIn: Boolean = false,
    val lastError: String? = null
) {
    fun remainingSeconds(nowMs: Long = System.currentTimeMillis()): Long =
        ((expiresAtMs - nowMs) / 1000L).coerceAtLeast(0L)

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs == 0L || nowMs >= expiresAtMs
}

data class CompanionSessionState(
    val shortCode: String,
    val expiresAtMs: Long,
    val isConnected: Boolean = false,
    val isServerRunning: Boolean = false,
    val failedAttempts: Int = 0,
    val maxFailedAttempts: Int = 5,
    val lastClientIp: String? = null,
    val lastActivityAtMs: Long = 0L
) {
    fun remainingSeconds(nowMs: Long = System.currentTimeMillis()): Long =
        ((expiresAtMs - nowMs) / 1000L).coerceAtLeast(0L)

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs >= expiresAtMs
}

private sealed interface PairCheckResult {
    data object Valid : PairCheckResult
    data object Missing : PairCheckResult
    data object Expired : PairCheckResult
    data class Invalid(val attempt: Int, val max: Int) : PairCheckResult
    data class IpLockedOut(val retryAfterSec: Long) : PairCheckResult
}

private data class IpThrottleState(
    val failedAttempts: Int = 0,
    val lockedUntilMs: Long = 0L,
    val lastAttemptAtMs: Long = 0L
)

class TvWebCompanionServer(
    private val repository: QuernRepository,
    private val settingsStore: SettingsStore,
    private val cloudSyncManager: CloudSyncManager,
    private val quernAccount: QuernAccount,
    private val pluginRepositoryManager: PluginRepositoryManager? = null,
    appContext: android.content.Context? = null,
    backupEngine: QuernSyncEngine? = null,
    private val diagnosticReportProvider: (() -> String)? = null,
    private val onDataChanged: () -> Unit
) {
    private val nsdAdvertiser: TvLinkNsdAdvertiser? = appContext?.let { TvLinkNsdAdvertiser(it) }
    private var serverSocket: ServerSocket? = null
    private val clientSockets = mutableSetOf<Socket>()
    private var serverJob: Job? = null
    val port: Int = 8787

    private val rng = SecureRandom()
    private val codeAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val sessionTtlMs = 10 * 60 * 1000L
    private val maxWrongCodeAttempts = 5
    private val ipLockoutMs = 5 * 60 * 1000L
    private val maxTrackedIps = 64
    private val authLock = Any()
    private val ipThrottleMap = mutableMapOf<String, IpThrottleState>()

    // Ephemeral QR device-linking session (active ONLY while the TV account QR is on screen).
    // Strictly rate-limited to 1 active session at a time.
    private val linkSessionTtlMs = 5 * 60 * 1000L
    private val linkPollIntervalMs = 2_000L
    private val linkMinRefreshIntervalMs = 1_500L
    private val linkLock = Any()
    private var linkUserId = ""
    private var linkKeyPair: KeyPair? = null
    private var linkRelayJob: Job? = null
    private var linkScope: CoroutineScope? = null
    private val cancelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastLinkCreatedAtMs: Long = 0L
    private val _deviceLinkState = MutableStateFlow(DeviceLinkSessionState())
    val deviceLinkState: StateFlow<DeviceLinkSessionState> = _deviceLinkState.asStateFlow()

    private val _sessionState = MutableStateFlow(createFreshSession(isRunning = false))
    val sessionState: StateFlow<CompanionSessionState> = _sessionState.asStateFlow()

    private fun createFreshSession(isRunning: Boolean): CompanionSessionState {
        val part1 = (1..3).map { codeAlphabet[rng.nextInt(codeAlphabet.length)] }.joinToString("")
        val part2 = (1..3).map { codeAlphabet[rng.nextInt(codeAlphabet.length)] }.joinToString("")
        return CompanionSessionState(
            shortCode = "$part1-$part2",
            expiresAtMs = System.currentTimeMillis() + sessionTtlMs,
            isConnected = false,
            isServerRunning = isRunning,
            failedAttempts = 0,
            maxFailedAttempts = maxWrongCodeAttempts
        )
    }

    /** True while a paired phone has used the page within the session window. */
    fun hasActivePhone(nowMs: Long = System.currentTimeMillis()): Boolean {
        val s = _sessionState.value
        return s.isConnected && !s.isExpired(nowMs) && nowMs - s.lastActivityAtMs < sessionTtlMs
    }

    fun refreshSession() {
        synchronized(authLock) {
            val running = serverJob?.isActive == true
            _sessionState.value = createFreshSession(isRunning = running)
        }
    }

    fun getLocalUrl(anchor: String = ""): String {
        val ip = findLocalIpv4() ?: "127.0.0.1"
        return if (anchor.isBlank()) "http://$ip:$port" else "http://$ip:$port/#$anchor"
    }

    /** Starts or reuses the single active 5-minute v2 device-linking session while the TV QR is visible. */
    fun startDeviceLinkSession(deviceName: String, scope: CoroutineScope) {
        val reuse = synchronized(linkLock) {
            linkScope = scope
            val curr = _deviceLinkState.value
            curr.isActive && !curr.isExpired() && !curr.isCompleted && linkKeyPair != null
        }
        if (reuse) {
            ensureRelayPollingLocked(scope)
            return
        }
        refreshDeviceLinkSession(deviceName, scope, force = true)
    }

    /** Generates a fresh ephemeral EC P-256 key pair + 128-bit session id, registers the relay row, and polls every 2s. */
    fun refreshDeviceLinkSession(deviceName: String, scope: CoroutineScope, force: Boolean = true) {
        val now = System.currentTimeMillis()
        val oldSessionToCancel: String?
        val newSessionId: String
        val newPubB64: String
        val cleanName = DeviceLinkCrypto.normalizeDeviceName(deviceName)

        synchronized(linkLock) {
            linkScope = scope
            val curr = _deviceLinkState.value
            if (!force && curr.isActive && !curr.isExpired() && !curr.isCompleted && linkKeyPair != null) {
                return
            }
            if (curr.isActive && !curr.isExpired() && !curr.isCompleted &&
                (now - lastLinkCreatedAtMs) < linkMinRefreshIntervalMs
            ) {
                return
            }
            oldSessionToCancel = curr.sessionId.takeIf { it.isNotBlank() && !curr.isCompleted }
            linkRelayJob?.cancel()
            linkRelayJob = null

            val kp = DeviceLinkCrypto.generateEphemeralKeyPair()
            newPubB64 = DeviceLinkCrypto.encodePublicKey(kp.public)
            newSessionId = DeviceLinkCrypto.generateSessionId()
            linkUserId = quernAccount.state.value.userId
            linkKeyPair = kp
            lastLinkCreatedAtMs = now
            _deviceLinkState.value = DeviceLinkSessionState(
                sessionId = newSessionId,
                publicKeyB64 = newPubB64,
                deviceName = cleanName,
                expiresAtMs = now + linkSessionTtlMs,
                isActive = true,
                isRelayReady = false,
                isCompleted = false,
                isSigningIn = false,
                isSignedIn = false,
                lastError = null
            )
        }
        syncNsdAdvertisement()
        launchRelaySessionJob(scope, oldSessionToCancel, newSessionId, newPubB64, cleanName)
    }

    private fun ensureRelayPollingLocked(scope: CoroutineScope) {
        val snap = synchronized(linkLock) {
            if (linkRelayJob?.isActive == true) return
            val curr = _deviceLinkState.value
            if (!curr.isActive || curr.isExpired() || curr.isCompleted || linkKeyPair == null) return
            curr
        }
        launchRelaySessionJob(scope, null, snap.sessionId, snap.publicKeyB64, snap.deviceName, alreadyCreated = snap.isRelayReady)
    }

    private fun launchRelaySessionJob(
        scope: CoroutineScope,
        oldSessionToCancel: String?,
        sessionId: String,
        publicKeyB64: String,
        deviceName: String,
        alreadyCreated: Boolean = false
    ) {
        val job = scope.launch(Dispatchers.IO) {
            if (!oldSessionToCancel.isNullOrBlank()) {
                DeviceLinkClient.cancelRelaySession(quernAccount.httpClient, oldSessionToCancel)
            }
            var relayReady = alreadyCreated
            while (isActive) {
                val curr = synchronized(linkLock) { _deviceLinkState.value }
                if (!curr.isActive || curr.isCompleted || curr.sessionId != sessionId) return@launch
                if (curr.isExpired()) {
                    synchronized(linkLock) {
                        val latest = _deviceLinkState.value
                        if (latest.sessionId == sessionId && !latest.isCompleted) {
                            linkKeyPair = null
                            _deviceLinkState.value = latest.copy(isActive = false)
                        }
                    }
                    nsdAdvertiser?.stop()
                    Log.i(TAG, "Device link expired")
                    return@launch
                }

                if (!relayReady) {
                    val created = DeviceLinkClient.createRelaySession(
                        httpClient = quernAccount.httpClient,
                        sessionId = sessionId,
                        tvPublicKeyB64 = publicKeyB64,
                        tvName = deviceName
                    )
                    if (created.isSuccess) {
                        relayReady = true
                        synchronized(linkLock) {
                            val latest = _deviceLinkState.value
                            if (latest.sessionId == sessionId) {
                                _deviceLinkState.value = latest.copy(isRelayReady = true)
                            }
                        }
                    } else {
                        delay(4_000L)
                        continue
                    }
                }

                when (val poll = DeviceLinkClient.pollRelaySession(quernAccount.httpClient, sessionId)) {
                    RelayPollResult.Pending, RelayPollResult.NetworkError -> {
                        delay(linkPollIntervalMs)
                    }
                    RelayPollResult.Consumed -> {
                        return@launch
                    }
                    RelayPollResult.Expired -> {
                        synchronized(linkLock) {
                            val latest = _deviceLinkState.value
                            if (latest.sessionId == sessionId && !latest.isCompleted) {
                                linkKeyPair = null
                                _deviceLinkState.value = latest.copy(isActive = false, expiresAtMs = 0L)
                            }
                        }
                        nsdAdvertiser?.stop()
                        return@launch
                    }
                    is RelayPollResult.Approved -> {
                        completeFromRelayEnvelope(sessionId, poll.envelopeJson)
                        return@launch
                    }
                }
            }
        }
        synchronized(linkLock) {
            if (_deviceLinkState.value.sessionId == sessionId) {
                linkRelayJob = job
            } else {
                job.cancel()
            }
        }
    }

    private fun linkStillActive(id: String?): Boolean = synchronized(linkLock) {
        val link = _deviceLinkState.value
        link.sessionId == id && link.isSigningIn && linkUserId == quernAccount.state.value.userId
    }

    private suspend fun completeFromRelayEnvelope(sessionId: String, envelopeJson: String) {
        val envelope = DeviceLinkCrypto.decodeEnvelopeV2(envelopeJson)
        val bundle: DeviceLinkCrypto.LinkCredentialBundle? = synchronized(linkLock) {
            val curr = _deviceLinkState.value
            val kp = linkKeyPair
            if (!curr.isActive || curr.isCompleted || kp == null || curr.sessionId != sessionId) {
                return@synchronized null
            }
            val decrypted = envelope?.let {
                DeviceLinkCrypto.openOnTvV2(
                    tvKeyPair = kp,
                    tvPublicKeyB64 = curr.publicKeyB64,
                    sessionId = curr.sessionId,
                    tvName = curr.deviceName,
                    envelope = it
                )
            }
            // Single-use: wipe ephemeral private key regardless of decryption result.
            linkKeyPair = null
            nsdAdvertiser?.stop()
            if (decrypted == null) {
                _deviceLinkState.value = curr.copy(
                    isActive = false,
                    isCompleted = false,
                    lastError = "Invalid sign-in envelope. Refresh the QR code and try again."
                )
                null
            } else {
                _deviceLinkState.value = curr.copy(
                    isCompleted = true,
                    isActive = false,
                    isSigningIn = true,
                    isSignedIn = false,
                    lastError = null
                )
                decrypted
            }
        }

        if (bundle == null) return

        val signInRes = quernAccount.signInWithDerivedKeys(
            email = bundle.email,
            authSecret = bundle.authSecret,
            encKeyB64 = bundle.encKeyB64,
            stillActive = { linkStillActive(sessionId) }
        )
        signInRes.fold(
            onSuccess = {
                synchronized(linkLock) {
                    if (_deviceLinkState.value.sessionId != sessionId) return@synchronized
                    _deviceLinkState.value = _deviceLinkState.value.copy(
                        isSigningIn = false,
                        isSignedIn = true,
                        lastError = null
                    )
                }
                Log.i(TAG, "Device link consumed")
                onDataChanged()
            },
            onFailure = { err ->
                val msg = accountErrorText(err)
                synchronized(linkLock) {
                    if (_deviceLinkState.value.sessionId != sessionId) return@synchronized
                    _deviceLinkState.value = _deviceLinkState.value.copy(
                        isSigningIn = false,
                        isSignedIn = false,
                        lastError = msg
                    )
                }
                Log.w(TAG, "Device link sign-in failed")
            }
        )
    }

    /** Immediately stops polling, closes the device-linking endpoint, and wipes the ephemeral key pair. */
    fun stopDeviceLinkSession() {
        val oldSessionToCancel: String?
        synchronized(linkLock) {
            val curr = _deviceLinkState.value
            oldSessionToCancel = curr.sessionId.takeIf { it.isNotBlank() && !curr.isCompleted }
            linkRelayJob?.cancel()
            linkRelayJob = null
            linkKeyPair = null
            _deviceLinkState.value = DeviceLinkSessionState(isActive = false)
        }
        nsdAdvertiser?.stop()
        if (!oldSessionToCancel.isNullOrBlank()) {
            cancelScope.launch(Dispatchers.IO) {
                DeviceLinkClient.cancelRelaySession(quernAccount.httpClient, oldSessionToCancel)
            }
        }
    }

    private fun syncNsdAdvertisement() {
        val adv = nsdAdvertiser ?: return
        val boundPort = synchronized(this) { serverSocket?.localPort?.takeIf { it > 0 } ?: port }
        val isServerUp = synchronized(this) { serverSocket?.isClosed == false }
        val snap = synchronized(linkLock) {
            val s = _deviceLinkState.value
            if (s.isActive && !s.isExpired() && !s.isCompleted && linkKeyPair != null) s else null
        }
        if (isServerUp && snap != null) {
            adv.advertise(
                port = boundPort,
                deviceName = snap.deviceName,
                sessionId = snap.sessionId,
                publicKeyB64 = snap.publicKeyB64
            )
        } else {
            adv.stop()
        }
    }

    /**
     * Returns the v2 QR deep link `quern://link?v=2&s=<session>&pk=<pub>&n=<name>`.
     * Contains ONLY the ephemeral public key, session id, and TV name — never anything secret.
     */
    fun getDeviceLinkUrl(): String {
        val st = _deviceLinkState.value
        if (!st.isActive || st.publicKeyB64.isBlank() || st.sessionId.isBlank()) return ""
        return DeviceLinkClient.buildRelayQrUri(st.sessionId, st.publicKeyB64, st.deviceName)
    }

    @Synchronized
    fun start(scope: CoroutineScope) {
        synchronized(authLock) {
            if (serverJob?.isActive == true) return
            // Always start a fresh 10-minute session when the server transitions from stopped
            // to running, so opening the QR card minutes after launch/close doesn't show a stale timer.
            _sessionState.value = createFreshSession(isRunning = true)
        }
        val errorHandler = CoroutineExceptionHandler { _, error ->
            Log.w("QuernCompanion", "Server task failed: ${error.javaClass.simpleName}")
        }
        serverJob = scope.launch(Dispatchers.IO + errorHandler) {
            try {
                ServerSocket().use { socket ->
                    synchronized(this@TvWebCompanionServer) {
                        if (!isActive) return@launch
                        socket.reuseAddress = true
                        socket.bind(InetSocketAddress(port))
                        serverSocket = socket
                    }
                    syncNsdAdvertisement()
                    supervisorScope {
                        val clientSemaphore = kotlinx.coroutines.sync.Semaphore(MAX_CONCURRENT_CLIENTS)
                        while (isActive && !socket.isClosed) {
                            val client = socket.accept()
                            clientSemaphore.acquire()
                            var launched = false
                            synchronized(this@TvWebCompanionServer) {
                                if (!isActive) {
                                    runCatching { client.close() }
                                } else {
                                    clientSockets.add(client)
                                    launched = true
                                    launch {
                                        try {
                                            handleClient(client)
                                        } finally {
                                            clientSemaphore.release()
                                        }
                                    }.invokeOnCompletion {
                                        runCatching { client.close() }
                                        synchronized(this@TvWebCompanionServer) { clientSockets.remove(client) }
                                    }
                                }
                            }
                            if (!launched) clientSemaphore.release()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isActive) {
                    Log.w("QuernCompanion", "Listener failed: ${e.javaClass.simpleName}")
                }
            }
        }
    }

    private val backups = CompanionBackup(backupEngine)

    @Synchronized
    fun stop() {
        backups.clear()
        serverJob?.cancel()
        serverJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        clientSockets.forEach { runCatching { it.close() } }
        clientSockets.clear()
        stopDeviceLinkSession()
        synchronized(authLock) {
            // Rotate session code on close so any previously issued session cookie is immediately invalidated
            _sessionState.value = createFreshSession(isRunning = false)
            pruneExpiredIpEntries(System.currentTimeMillis())
        }
    }

    private fun pruneExpiredIpEntries(nowMs: Long) {
        val it = ipThrottleMap.entries.iterator()
        while (it.hasNext()) {
            val st = it.next().value
            val lockoutExpired = st.lockedUntilMs > 0L && nowMs >= st.lockedUntilMs
            val idleStale = st.lockedUntilMs == 0L && (nowMs - st.lastAttemptAtMs) > ipLockoutMs
            if (lockoutExpired || idleStale) {
                it.remove()
            }
        }
        while (ipThrottleMap.size >= maxTrackedIps) {
            val oldestKey = ipThrottleMap.minByOrNull { it.value.lastAttemptAtMs }?.key ?: break
            ipThrottleMap.remove(oldestKey)
        }
    }

    private fun verifyPairingCode(submittedRaw: String?, remoteIp: String?): PairCheckResult = synchronized(authLock) {
        val nowMs = System.currentTimeMillis()
        pruneExpiredIpEntries(nowMs)
        val ipKey = remoteIp?.takeIf { it.isNotBlank() } ?: "unknown"
        val ipState = ipThrottleMap[ipKey] ?: IpThrottleState()

        if (ipState.lockedUntilMs > nowMs) {
            val remainingSec = ((ipState.lockedUntilMs - nowMs + 999L) / 1000L).coerceAtLeast(1L)
            return PairCheckResult.IpLockedOut(remainingSec)
        }

        val current = _sessionState.value
        val cleaned = submittedRaw.orEmpty().trim().uppercase(Locale.US).replace("-", "").replace(" ", "")
        if (cleaned.isEmpty()) return PairCheckResult.Missing
        if (nowMs >= current.expiresAtMs) return PairCheckResult.Expired

        val expected = current.shortCode.uppercase(Locale.US).replace("-", "")
        val matches = MessageDigest.isEqual(
            cleaned.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )
        if (matches) {
            ipThrottleMap.remove(ipKey)
            _sessionState.value = current.copy(
                isConnected = true,
                failedAttempts = 0,
                lastClientIp = remoteIp,
                lastActivityAtMs = nowMs,
                // Sliding window: the session stays valid while the phone keeps using it and
                // only expires after sessionTtlMs of inactivity.
                expiresAtMs = maxOf(current.expiresAtMs, nowMs + sessionTtlMs)
            )
            return PairCheckResult.Valid
        }

        val nextFails = ipState.failedAttempts + 1
        if (nextFails >= maxWrongCodeAttempts) {
            // Per-IP lockout ONLY: do not regenerate the shared TV code for legitimate clients
            ipThrottleMap[ipKey] = IpThrottleState(
                failedAttempts = 0,
                lockedUntilMs = nowMs + ipLockoutMs,
                lastAttemptAtMs = nowMs
            )
            return PairCheckResult.IpLockedOut(ipLockoutMs / 1000L)
        } else {
            ipThrottleMap[ipKey] = IpThrottleState(
                failedAttempts = nextFails,
                lockedUntilMs = 0L,
                lastAttemptAtMs = nowMs
            )
            return PairCheckResult.Invalid(nextFails, maxWrongCodeAttempts)
        }
    }

    private suspend fun handleClient(socket: Socket) {
        try {
            serveClient(socket)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            // Browsers can drop speculative connections or time out mid-request.
        } catch (e: Exception) {
            Log.w("QuernCompanion", "Client request failed: ${e.javaClass.simpleName}")
        } finally {
            runCatching { socket.close() }
        }
    }

    private suspend fun serveClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 10_000
            val reader = s.getInputStream().source().buffer()
            val (method, path, queryString, contentLength, headerCode, cookieCode) =
                readCompanionRequest(reader) ?: return
            if (path.equals("/favicon.ico", ignoreCase = true)) {
                writeHttpResponse(s, "404 Not Found", "")
                return
            }

            val remoteIp = s.inetAddress?.hostAddress
            val rawBody = if (!backups.handles(path) && method.equals("POST", true) && contentLength in 1..2_000_000) {
                reader.readUtf8(contentLength.toLong())
            } else ""

            // Dedicated QR device-linking endpoints (active ONLY while TV QR is on screen; zero secrets exposed).
            when {
                path == "/link" && method.equals("GET", ignoreCase = true) -> {
                    val st = _deviceLinkState.value
                    val active = st.isActive && !st.isExpired() && !st.isCompleted
                    val html = buildDeviceLinkLandingHtml(
                        deviceName = st.deviceName.ifBlank { "Quern TV" },
                        isActive = active
                    )
                    writeHttpResponse(s, "200 OK", html)
                    return
                }
                path == "/api/link/discover" && method.equals("GET", ignoreCase = true) -> {
                    handleDeviceLinkDiscover(s)
                    return
                }
                path == "/api/link/info" && method.equals("GET", ignoreCase = true) -> {
                    handleDeviceLinkInfo(s, parseForm(queryString)["s"].orEmpty())
                    return
                }
                path == "/api/link/complete" && method.equals("POST", ignoreCase = true) -> {
                    handleDeviceLinkComplete(s, rawBody)
                    return
                }
            }

            val form = if (rawBody.isNotEmpty()) parseForm(rawBody) else emptyMap()

            // Strictly prefer X-Quern-Code header or POST form field (or HttpOnly session cookie on GET); never read ?code= from URLs
            val isPost = method.equals("POST", ignoreCase = true)
            val formCode = form["pair_code"]?.takeIf { it.isNotBlank() }
            val submittedCode = if (isPost && path == "/plugin-repo") {
                formCode
            } else {
                headerCode.takeIf { it.isNotBlank() } ?: formCode ?: cookieCode.takeIf { !isPost && it.isNotBlank() }
            }

            // Enforce pairing code on EVERY endpoint (both GET dashboard and ALL mutating POST endpoints)
            val authResult = verifyPairingCode(submittedCode, remoteIp)
            if (authResult != PairCheckResult.Valid) {
                val (httpStatus, gateMsg) = when (authResult) {
                    PairCheckResult.Missing -> {
                        val st = if (method.equals("POST", ignoreCase = true)) "403 Forbidden" else "200 OK"
                        val msg = if (method.equals("POST", ignoreCase = true)) {
                            if (path == "/plugin-repo") "Rejected: The pair_code field is required."
                            else "Rejected: Pairing code (X-Quern-Code header or pair_code field) is required."
                        } else ""
                        st to msg
                    }
                    PairCheckResult.Expired -> "403 Forbidden" to
                        "Pairing code expired. Press 'Refresh Code' on your TV and try again."
                    is PairCheckResult.Invalid -> "403 Forbidden" to
                        "Invalid pairing code (attempt ${authResult.attempt}/${authResult.max} from this device)."
                    is PairCheckResult.IpLockedOut -> "429 Too Many Requests" to
                        "Too many wrong attempts from your device. Locked out for ${authResult.retryAfterSec}s."
                    PairCheckResult.Valid -> "200 OK" to ""
                }
                val gateHtml = buildPairingGateHtml(gateMsg, isError = gateMsg.isNotBlank())
                val clearCookie = if (cookieCode.isNotBlank()) "quern_pair=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0" else null
                writeHttpResponse(s, httpStatus, gateHtml, setCookie = clearCookie)
                return
            }

            val currentSession = _sessionState.value
            val activeCode = currentSession.shortCode
            val remainingCookieSec = currentSession.remainingSeconds().coerceIn(1L, sessionTtlMs / 1000L)
            val sessionCookie = "quern_pair=$activeCode; HttpOnly; SameSite=Strict; Path=/; Max-Age=$remainingCookieSec"

            if (backups.handles(path)) {
                if (!isPost || headerCode.isBlank()) {
                    writeJsonResponse(s, "403 Forbidden", "{}")
                    return
                }
                val result = try {
                    backups.handle(path, activeCode, reader, contentLength)
                } catch (e: BackupFailure) {
                    val failure = buildJsonObject {
                        put("failure", e.part)
                        put("locked", e.seconds)
                        put("writing", e.duringWrite)
                    }
                    writeJsonResponse(s, "200 OK", failure.toString())
                    return
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    writeJsonResponse(s, "400 Bad Request", "{}")
                    return
                }
                if (path == "/backup/restore") onDataChanged()
                if (path == "/backup/download") writeTextDownloadResponse(s, backupFilename(), result)
                else writeJsonResponse(s, "200 OK", result)
                return
            }

            if (method.equals("GET", ignoreCase = true) && path == "/diagnostics.txt") {
                val report = diagnosticReportProvider?.invoke().orEmpty()
                writeTextDownloadResponse(
                    socket = s,
                    filename = "quern-diagnostic-report.txt",
                    textBody = report,
                    setCookie = sessionCookie
                )
                return
            }

            var message = ""
            var activeTab = "overview"
            if (method.equals("POST", ignoreCase = true) && path != "/pair") {
                val requestedTab = form["tab"].orEmpty().ifBlank { tabForPath(path) }.lowercase()
                activeTab = if (requestedTab in VALID_DASHBOARD_TABS) requestedTab else "overview"
                message = handlePost(path, form)
                onDataChanged()
            }

            val html = buildDashboardHtml(message, activeTab, activeCode)
            writeHttpResponse(s, "200 OK", html, setCookie = sessionCookie)
        }
    }

    private fun writeHttpResponse(
        socket: Socket,
        status: String,
        htmlBody: String,
        setCookie: String? = null
    ) {
        val bodyBytes = htmlBody.toByteArray(Charsets.UTF_8)
        val response = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Cache-Control: no-store\r\n")
            if (!setCookie.isNullOrBlank()) {
                append("Set-Cookie: $setCookie\r\n")
            }
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        socket.getOutputStream().apply {
            write(response.toByteArray(Charsets.UTF_8))
            write(bodyBytes)
            flush()
        }
    }

    private fun writeTextDownloadResponse(
        socket: Socket,
        filename: String,
        textBody: String,
        setCookie: String? = null
    ) {
        val bodyBytes = textBody.toByteArray(Charsets.UTF_8)
        val response = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Disposition: attachment; filename=\"$filename\"\r\n")
            append("Cache-Control: no-store\r\n")
            if (!setCookie.isNullOrBlank()) {
                append("Set-Cookie: $setCookie\r\n")
            }
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        socket.getOutputStream().apply {
            write(response.toByteArray(Charsets.UTF_8))
            write(bodyBytes)
            flush()
        }
    }

    private fun writeJsonResponse(socket: Socket, status: String, jsonBody: String) {
        val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
        val response = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Cache-Control: no-store\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        socket.getOutputStream().apply {
            write(response.toByteArray(Charsets.UTF_8))
            write(bodyBytes)
            flush()
        }
    }

    private fun handleDeviceLinkDiscover(socket: Socket) {
        val now = System.currentTimeMillis()
        val st = synchronized(linkLock) {
            val curr = _deviceLinkState.value
            if (curr.isActive && !curr.isExpired(now) && !curr.isCompleted && linkKeyPair != null) {
                curr
            } else {
                null
            }
        }
        if (st == null) {
            writeJsonResponse(socket, "404 Not Found", """{"active":false}""")
            return
        }
        val body = buildJsonObject {
            put("active", true)
            put("v", 2)
            put("deviceName", st.deviceName)
            put("s", st.sessionId)
            put("pk", st.publicKeyB64)
            put("expiresInSec", st.remainingSeconds(now))
        }.toString()
        writeJsonResponse(socket, "200 OK", body)
    }

    private fun handleDeviceLinkInfo(socket: Socket, submittedSession: String) {
        val (st, matches) = synchronized(linkLock) {
            val curr = _deviceLinkState.value
            val eq = curr.sessionId.isNotBlank() && submittedSession.isNotBlank() && MessageDigest.isEqual(
                curr.sessionId.toByteArray(Charsets.UTF_8),
                submittedSession.toByteArray(Charsets.UTF_8)
            )
            curr to eq
        }
        val now = System.currentTimeMillis()
        if (!matches || !st.isActive) {
            val body = buildJsonObject {
                put("active", false)
                put("locked", false)
                put("completed", st.isCompleted)
                put("error", if (st.isCompleted) "already_used" else "inactive")
            }.toString()
            writeJsonResponse(socket, "404 Not Found", body)
            return
        }
        val expired = st.isExpired(now)
        val body = buildJsonObject {
            put("active", !expired && !st.isCompleted)
            put("deviceName", st.deviceName)
            put("expiresInSec", st.remainingSeconds(now))
            put("locked", false)
            put("completed", st.isCompleted)
        }.toString()
        writeJsonResponse(socket, if (expired) "410 Gone" else "200 OK", body)
    }

    private suspend fun handleDeviceLinkComplete(socket: Socket, rawBody: String) {
        if (rawBody.length > 16_384) {
            writeJsonResponse(socket, "413 Payload Too Large", """{"ok":false,"error":"too_large"}""")
            return
        }
        val envelope = DeviceLinkCrypto.decodeEnvelopeV2(rawBody)
        if (envelope == null) {
            writeJsonResponse(socket, "400 Bad Request", """{"ok":false,"error":"bad_json"}""")
            return
        }

        var errorStatus = ""
        var errorJson = ""
        var decrypted: DeviceLinkCrypto.LinkCredentialBundle? = null
        var completedSessionId: String? = null

        synchronized(linkLock) {
            val now = System.currentTimeMillis()
            val curr = _deviceLinkState.value
            when {
                curr.isCompleted -> {
                    errorStatus = "409 Conflict"
                    errorJson = """{"ok":false,"error":"already_used"}"""
                }
                !curr.isActive || linkKeyPair == null -> {
                    errorStatus = "403 Forbidden"
                    errorJson = """{"ok":false,"error":"inactive"}"""
                }
                curr.isExpired(now) -> {
                    linkKeyPair = null
                    linkRelayJob?.cancel()
                    linkRelayJob = null
                    _deviceLinkState.value = curr.copy(isActive = false)
                    nsdAdvertiser?.stop()
                    errorStatus = "410 Gone"
                    errorJson = """{"ok":false,"error":"expired"}"""
                }
                !MessageDigest.isEqual(
                    curr.sessionId.toByteArray(Charsets.UTF_8),
                    envelope.sessionId.toByteArray(Charsets.UTF_8)
                ) -> {
                    errorStatus = "404 Not Found"
                    errorJson = """{"ok":false,"error":"invalid_session"}"""
                }
                else -> {
                    val kp = linkKeyPair!!
                    val bundle = DeviceLinkCrypto.openOnTvV2(
                        tvKeyPair = kp,
                        tvPublicKeyB64 = curr.publicKeyB64,
                        sessionId = curr.sessionId,
                        tvName = curr.deviceName,
                        envelope = envelope
                    )
                    if (bundle == null) {
                        errorStatus = "403 Forbidden"
                        errorJson = """{"ok":false,"error":"invalid_envelope"}"""
                    } else {
                        // Single-use guarantee: consume session and wipe ephemeral private key BEFORE network I/O.
                        linkKeyPair = null
                        linkRelayJob?.cancel()
                        linkRelayJob = null
                        completedSessionId = curr.sessionId
                        _deviceLinkState.value = curr.copy(
                            isCompleted = true,
                            isActive = false,
                            isSigningIn = true,
                            isSignedIn = false,
                            lastError = null
                        )
                        nsdAdvertiser?.stop()
                        decrypted = bundle
                    }
                }
            }
        }

        val bundle = decrypted
        if (bundle == null) {
            writeJsonResponse(socket, errorStatus, errorJson)
            return
        }

        completedSessionId?.let { DeviceLinkClient.cancelRelaySession(quernAccount.httpClient, it) }

        val signInRes = quernAccount.signInWithDerivedKeys(
            email = bundle.email,
            authSecret = bundle.authSecret,
            encKeyB64 = bundle.encKeyB64,
            stillActive = { linkStillActive(completedSessionId) }
        )
        signInRes.fold(
            onSuccess = {
                synchronized(linkLock) {
                    if (_deviceLinkState.value.sessionId != completedSessionId) return@synchronized
                    _deviceLinkState.value = _deviceLinkState.value.copy(
                        isSigningIn = false,
                        isSignedIn = true,
                        lastError = null
                    )
                }
                Log.i(TAG, "Device link consumed")
                onDataChanged()
                val okBody = buildJsonObject {
                    put("ok", true)
                    put("email", quernAccount.state.value.email)
                }.toString()
                writeJsonResponse(socket, "200 OK", okBody)
            },
            onFailure = { err ->
                val msg = accountErrorText(err)
                synchronized(linkLock) {
                    if (_deviceLinkState.value.sessionId != completedSessionId) return@synchronized
                    _deviceLinkState.value = _deviceLinkState.value.copy(
                        isSigningIn = false,
                        isSignedIn = false,
                        lastError = msg
                    )
                }
                Log.w(TAG, "Device link auth grant failed")
                writeJsonResponse(socket, "502 Bad Gateway", """{"ok":false,"error":"auth_failed"}""")
            }
        )
    }

    private fun buildDeviceLinkLandingHtml(
        deviceName: String,
        isActive: Boolean
    ): String = """
        <!DOCTYPE html>
        <html lang="en">
        <head>
        <meta charset="UTF-8"/>
        <meta name="viewport" content="width=device-width,initial-scale=1"/>
        <title>Sign in to ${escapeHtml(deviceName)} — Quern</title>
        <style>
          body { margin:0; min-height:100vh; display:flex; align-items:center; justify-content:center;
            background:#000; color:#F8FAFC; font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif; padding:20px; }
          .box { width:100%; max-width:430px; background:#0A121B; border:1px solid #28425C; border-radius:18px; padding:26px; }
          h1 { margin:0 0 6px; font-size:21px; }
          .sub { color:#94A3B8; font-size:13.5px; margin-bottom:18px; line-height:1.5; }
          .btn { display:block; width:100%; box-sizing:border-box; text-align:center; text-decoration:none;
            padding:13px 16px; border-radius:12px; border:none; background:#345372; color:#FFF;
            font-size:15px; font-weight:700; cursor:pointer; }
          .btn-sec { background:#132131; border:1px solid #28425C; margin-top:10px; font-size:13.5px; font-weight:600; }
          .divider { text-align:center; color:#64748B; font-size:12px; margin:18px 0 0; line-height:1.5; }
          .hidden { display:none; }
        </style>
        </head>
        <body>
          <div class="box">
            <h1 id="tvTitle">Sign in to ${escapeHtml(deviceName)}</h1>
            ${if (isActive) """
            <div class="sub" id="introText">Open Quern on this phone to approve this TV with end-to-end encryption — no password typing needed.</div>
            <a id="openAppBtn" class="btn" href="#">Open in Quern</a>
            <div class="divider">App not opening? Open this page in Chrome from your camera's browser menu, then tap Open in Quern, or use Settings &rarr; Account &rarr; Link a TV in the Quern app.</div>
            """ else """
            <div class="sub">The sign-in QR code is no longer active on this TV. Open Settings &rarr; Accounts &amp; Sync on your TV to show a new QR code.</div>
            <a class="btn btn-sec" href="/#account">Open TV Companion</a>
            """}
          </div>
          <script>
            (function () {
              var hash = (location.hash || '').replace(/^#/, '');
              var params = new URLSearchParams(hash);
              var pk = params.get('pk') || '';
              var s = params.get('s') || '';
              var n = params.get('n') || '';
              if (n) {
                var titleEl = document.getElementById('tvTitle');
                if (titleEl) titleEl.textContent = 'Sign in to ' + n;
              }
              var btn = document.getElementById('openAppBtn');
              if (btn && pk && s) {
                var qs = 'v=2&host=' + encodeURIComponent(location.origin)
                  + '&pk=' + encodeURIComponent(pk)
                  + '&s=' + encodeURIComponent(s)
                  + '&n=' + encodeURIComponent(n);
                var isAndroid = /Android/i.test(navigator.userAgent || '');
                if (isAndroid) {
                  btn.href = 'intent://link?' + qs
                    + '#Intent;scheme=quern;action=android.intent.action.VIEW;category=android.intent.category.BROWSABLE;package=com.quern.app;end';
                } else {
                  btn.href = 'quern://link?' + qs;
                }
              } else if (btn) {
                btn.classList.add('hidden');
              }
            })();
          </script>
        </body>
        </html>
    """.trimIndent()

    private fun buildPairingGateHtml(errorMsg: String, isError: Boolean): String = """
        <!DOCTYPE html>
        <html lang="en">
        <head>
        <meta charset="UTF-8"/>
        <meta name="viewport" content="width=device-width,initial-scale=1"/>
        <title>Quern Companion — Pairing Required</title>
        <style>
          body { margin:0; min-height:100vh; display:flex; align-items:center; justify-content:center;
            background:#000; color:#F8FAFC; font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif; padding:20px; }
          .box { width:100%; max-width:420px; background:#0A121B; border:1px solid #28425C; border-radius:18px; padding:28px; }
          h1 { margin:0 0 6px; font-size:22px; }
          .sub { color:#94A3B8; font-size:13px; margin-bottom:18px; line-height:1.5; }
          .err { background:rgba(239,68,68,.15); border:1px solid rgba(239,68,68,.45); color:#FCA5A5;
            padding:10px 12px; border-radius:10px; font-size:12.5px; margin-bottom:14px; }
          .warn { background:rgba(251,191,36,.12); border:1px solid rgba(251,191,36,.35); color:#FDE68A;
            padding:9px 12px; border-radius:10px; font-size:11.5px; margin-top:16px; line-height:1.45; }
          input { width:100%; box-sizing:border-box; padding:12px 14px; border-radius:10px; border:1px solid #28425C;
            background:#132131; color:#FFF; font-size:18px; font-family:monospace; letter-spacing:3px; text-align:center; text-transform:uppercase; }
          button { width:100%; margin-top:12px; padding:12px; border-radius:10px; border:none; background:#345372;
            color:#FFF; font-size:14px; font-weight:700; cursor:pointer; }
        </style>
        </head>
        <body>
          <div class="box">
            <h1>Quern TV Companion</h1>
            <div class="sub">Enter the 6-character pairing code shown on your TV to unlock this session.</div>
            ${if (isError && errorMsg.isNotBlank()) """<div class="err">${escapeHtml(errorMsg)}</div>""" else ""}
            <form method="POST" action="/pair">
              <input name="pair_code" placeholder="XXX-XXX" maxlength="8" autocomplete="off" required/>
              <button type="submit">Pair &amp; Continue</button>
            </form>
            <div class="warn">Local LAN plain HTTP connection (not HTTPS). Use only on your trusted home Wi-Fi network.</div>
          </div>
        </body>
        </html>
    """.trimIndent()

    private suspend fun handlePost(path: String, form: Map<String, String>): String = when (path) {
        "/addon" -> {
            val url = form["url"].orEmpty().trim()
            if (url.isBlank()) "Please enter a manifest.json URL."
            else repository.addonRepository.installAddon(url).fold(
                onSuccess = { "Installed addon: ${it.manifest.name}" },
                onFailure = { "Error: ${it.message}" }
            )
        }
        "/addon-remove" -> {
            val url = form["url"].orEmpty().trim()
            if (url.isNotBlank()) repository.addonRepository.removeAddon(url)
            "Addon removed from TV."
        }
        "/plugin-repo" -> {
            val url = form["url"].orEmpty().trim()
            if (url.isBlank()) {
                "Please enter a plugin repository manifest URL (e.g. https://example.com/plugins.json)."
            } else if (PluginManifestValidator.validatePublicHttpsUrl(url) == null) {
                "Plugin repository URL must be a valid https:// URL with a public hostname."
            } else if (pluginRepositoryManager == null) {
                "Plugin manager is unavailable."
            } else {
                if (pluginRepositoryManager.queueCompanionRepositoryUrl(url)) {
                    "Sent plugin repository URL to TV. Review the security disclosure on your TV screen to enable."
                } else {
                    "Plugins are disabled on this TV."
                }
            }
        }
        "/debrid" -> {
            val service = runCatching { DebridServiceType.valueOf(form["service"].orEmpty()) }.getOrNull()
                ?: return "Invalid service"
            val key = form["apikey"].orEmpty().trim()
            val status = repository.debridManager.saveAndValidate(service, key)
            if (status.isConnected) "${service.displayName} connected (${status.username ?: status.plan ?: "Active"})"
            else status.error ?: "${service.displayName} key updated"
        }
        "/server" -> {
            val type = runCatching { MediaServerType.valueOf(form["type"].orEmpty()) }.getOrDefault(MediaServerType.JELLYFIN)
            val res = repository.serverManager.testAndSaveServer(
                MediaServerConfig(
                    id = "",
                    name = form["name"].orEmpty().ifBlank { type.displayName },
                    type = type,
                    baseUrl = form["url"].orEmpty().trim(),
                    apiKeyOrToken = form["token"].orEmpty().trim(),
                    username = form["username"].orEmpty().trim(),
                    password = form["password"].orEmpty()
                )
            )
            res.message
        }
        "/server-remove" -> {
            val id = form["id"].orEmpty().trim()
            if (id.isNotBlank()) repository.serverManager.deleteServer(id)
            "Media server removed."
        }
        "/tmdb" -> {
            val key = form["apikey"].orEmpty().trim()
            val lang = form["lang"].orEmpty().ifBlank { "en-US" }
            repository.tmdbClient.saveConfig(TmdbConfig(key, lang))
            "TMDB metadata saved ($lang)."
        }
        "/profile-switch" -> {
            val id = form["id"].orEmpty()
            if (id.isNotBlank()) {
                settingsStore.update { it.copy(activeProfileId = id) }
            }
            "Switched active TV profile."
        }
        "/profile-create" -> {
            val name = form["name"].orEmpty().trim()
            val rawPin = form["pin"].orEmpty().filter { it.isDigit() }.take(4).takeIf { it.length == 4 }
            val hashedPin = rawPin?.let { PinHasher.hashPinAsync(it) }
            val colorHex = form["color"].orEmpty().toLongOrNull(16)?.or(0xFF000000L) ?: 0xFF345372L
            if (name.isBlank()) "Profile name is required."
            else {
                val p = UserProfile("prof_${UUID.randomUUID().toString().take(8)}", name, colorHex, hashedPin)
                settingsStore.update { it.copy(profiles = it.profiles + p, activeProfileId = p.id) }
                "Profile '$name' created and activated on TV."
            }
        }
        "/tv-settings" -> {
            settingsStore.update { curr ->
                val picked = AppThemePreset.fromStored(form["theme"])
                val themed = if (picked != null && picked != curr.theme) curr.withCrystalTheme(picked) else curr
                themed.copy(
                    language = form["language"]?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() } ?: curr.language,
                    navigationStyle = form["nav_style"]?.let { runCatching { NavigationStyle.valueOf(it) }.getOrNull() } ?: curr.navigationStyle,
                    playerEngine = form["player_engine"]?.let { runCatching { PlayerEngine.valueOf(it) }.getOrNull() } ?: curr.playerEngine,
                    subtitleLanguage = form["sub_lang"]?.let { runCatching { SubtitleLanguage.valueOf(it) }.getOrNull() } ?: curr.subtitleLanguage,
                    audioLanguage = form["audio_lang"]?.let { runCatching { AudioLanguage.valueOf(it) }.getOrNull() } ?: curr.audioLanguage
                )
            }
            "TV settings updated live."
        }
        "/sync-account" -> {
            // Quern account on Shadow Studio's server. The password is typed on the phone and used
            // by the TV only to derive keys; it is never stored or forwarded as-is.
            val action = form["action"].orEmpty()
            val email = form["email"].orEmpty()
            val password = form["password"].orEmpty()
            when (action) {
                "signin" -> quernAccount.signIn(email, password).fold(
                    { "Signed in as ${quernAccount.state.value.email}. This TV is now linked to your Quern account." },
                    { accountErrorText(it) }
                )
                "signup" -> quernAccount.signUp(email, password).fold(
                    {
                        if (quernAccount.state.value.isSignedIn) "Account created and signed in."
                        else "Account created. Open the confirmation link we emailed you, then sign in here."
                    },
                    { accountErrorText(it) }
                )
                "resend" -> quernAccount.resendConfirmation(email).fold(
                    { "Confirmation email sent again. Check your inbox and spam folder." },
                    { accountErrorText(it) }
                )
                "signout" -> "To sign out, use Settings → Accounts & Sync on your TV."
                else -> "Account updated."
            }
        }
        "/sync-import" -> {
            val code = form["code"].orEmpty()
            cloudSyncManager.importSyncCode(code).fold({ it }, { "Error: ${it.message}" })
        }
        "/stremio-sync" -> {
            val email = form["email"].orEmpty()
            val password = form["password"].orEmpty()
            val authKey = form["auth_key"].orEmpty()
            cloudSyncManager.syncFromStremio(email, password, authKey).fold({ it }, { "Error: ${it.message}" })
        }
        "/json-import" -> {
            val data = form["data"].orEmpty()
            cloudSyncManager.importJsonBackup(data).fold({ it }, {
                "Error: ${DiagnosticSanitizer.sanitizeMessage(it.message.orEmpty())}"
            })
        }
        else -> "Saved."
    }

    private fun accountErrorText(error: Throwable): String = when ((error as? AccountException)?.reason) {
        AccountError.INVALID_EMAIL -> "Error: that email address doesn't look right."
        AccountError.WEAK_PASSWORD -> "Error: the password needs at least ${AccountCrypto.MIN_PASSWORD_LENGTH} characters."
        AccountError.WRONG_CREDENTIALS -> "Error: wrong email or password."
        AccountError.EMAIL_NOT_CONFIRMED -> "Error: confirm your email first (open the link we sent you), then sign in."
        AccountError.RATE_LIMITED -> "Error: too many attempts. Wait a few minutes and try again."
        AccountError.NETWORK -> "Error: the TV can't reach the Quern server. Check its internet connection."
        else -> "Error: ${error.message ?: "something went wrong"}"
    }

    private fun parseForm(raw: String): Map<String, String> =
        raw.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null else {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
        }.toMap()

    private suspend fun buildDashboardHtml(statusMsg: String, initialTab: String, activeCode: String): String {
        val pairField = """<input type="hidden" name="pair_code" value="${escapeHtml(activeCode)}"/>"""
        val settings = settingsStore.settings.value
        val installedAddons = runCatching { repository.addonRepository.getEnabledAddons() }.getOrDefault(emptyList())
        val debridStatuses = repository.debridManager.statuses.value
        val connectedDebrid = debridStatuses.values.count { it.isConnected }
        val servers = runCatching { repository.serverManager.servers.firstOrNull() }.getOrNull().orEmpty()
        val favorites = runCatching { repository.favorites.firstOrNull() }.getOrNull().orEmpty()
        val progress = runCatching { repository.continueWatching.firstOrNull() }.getOrNull().orEmpty()
        val tmdb = repository.tmdbClient.getConfig()
        val syncCode = runCatching { cloudSyncManager.exportSyncCode() }.getOrDefault("")
        val account = quernAccount.state.value
        val nowFormatted = SimpleDateFormat("MM/dd/yyyy, h:mm:ss a", Locale.US).format(Date())

        val activeProfile = settings.activeProfile
        val activeAvatarColor = String.format(Locale.US, "#%06X", activeProfile.avatarColorHex and 0xFFFFFF)

        val profilesOverviewHtml = settings.profiles.mapIndexed { idx, p ->
            val hex = String.format(Locale.US, "#%06X", p.avatarColorHex and 0xFFFFFF)
            val isAct = p.id == settings.activeProfileId
            val lockIcon = if (p.isLocked) " 🔒" else ""
            """<div class="profile-card">
                <div class="avatar" style="background:$hex">${escapeHtml(p.name.take(2).uppercase())}</div>
                <div>
                  <div class="p-name">${escapeHtml(p.name)}$lockIcon</div>
                  <div class="p-sub">${if (isAct) "Primary — Active" else "Profile ${idx + 1}"}</div>
                </div>
              </div>"""
        }.joinToString("")

        val profilesManageHtml = settings.profiles.joinToString("") { p ->
            val hex = String.format(Locale.US, "#%06X", p.avatarColorHex and 0xFFFFFF)
            val isAct = p.id == settings.activeProfileId
            """<div class="list-row">
                <div style="display:flex;align-items:center;gap:12px">
                  <div class="avatar" style="background:$hex">${escapeHtml(p.name.take(2).uppercase())}</div>
                  <div>
                    <div class="p-name">${escapeHtml(p.name)} ${if (p.isLocked) "<span class='badge'>PIN Locked</span>" else ""}</div>
                    <div class="p-sub">${if (isAct) "Currently active on TV" else "Click switch to activate"}</div>
                  </div>
                </div>
                <form method="POST" action="/profile-switch" style="margin:0">
                  $pairField
                  <input type="hidden" name="tab" value="profiles"/>
                  <input type="hidden" name="id" value="${escapeHtml(p.id)}"/>
                  <button class="btn-sm ${if (isAct) "btn-muted" else ""}" ${if (isAct) "disabled" else ""}>${if (isAct) "Active" else "Switch"}</button>
                </form>
              </div>"""
        }

        val addonListHtml = if (installedAddons.isEmpty()) {
            "<p class='muted'>No addons installed yet. Paste any Stremio-compatible manifest.json URL above.</p>"
        } else {
            installedAddons.joinToString("") { a ->
                """<div class="list-row">
                    <div style="min-width:0">
                      <div class="p-name">${escapeHtml(a.manifest.name)} <span class="badge">v${escapeHtml(a.manifest.version)}</span></div>
                      <div class="p-sub mono">${escapeHtml(a.manifestUrl)}</div>
                    </div>
                    <form method="POST" action="/addon-remove" style="margin:0">
                      $pairField
                      <input type="hidden" name="tab" value="addons"/>
                      <input type="hidden" name="url" value="${escapeHtml(a.manifestUrl)}"/>
                      <button class="btn-sm btn-danger">Remove</button>
                    </form>
                  </div>"""
            }
        }

        val debridServices = listOf(
            Triple(DebridServiceType.TORBOX, "https://torbox.app/settings", "Get your TorBox API key"),
            Triple(DebridServiceType.REAL_DEBRID, "https://real-debrid.com/apitoken", "Get your Real-Debrid API key"),
            Triple(DebridServiceType.ALL_DEBRID, "https://alldebrid.com/apikeys/", "Get your AllDebrid API key"),
            Triple(DebridServiceType.PREMIUMIZE, "https://www.premiumize.me/account", "Get your Premiumize API key")
        )
        val debridCardsHtml = debridServices.joinToString("") { (svc, apiUrl, helperText) ->
            val st = debridStatuses[svc]
            val badgeHtml = if (st?.isConnected == true) {
                "<span class='badge badge-green'>Connected • ${escapeHtml(st.username ?: st.plan ?: "Active")}</span>"
            } else {
                "<span class='badge'>Not Connected</span>"
            }
            """<div class="card">
                <div class="card-head">
                  <h3>${escapeHtml(svc.displayName)}</h3>
                  $badgeHtml
                </div>
                <form method="POST" action="/debrid" class="inline-form">
                  $pairField
                  <input type="hidden" name="tab" value="debrid"/>
                  <input type="hidden" name="service" value="${svc.name}"/>
                  <input name="apikey" type="password" placeholder="Paste ${escapeHtml(svc.displayName)} API Key..." required/>
                  <button type="submit" class="btn-primary">Save &amp; Verify</button>
                </form>
                <div class="helper-link">
                  $helperText <a href="$apiUrl" target="_blank" rel="noopener noreferrer">Here ↗</a>
                </div>
              </div>"""
        }

        val serversListHtml = if (servers.isEmpty()) {
            "<p class='muted'>No personal media servers connected yet.</p>"
        } else {
            servers.joinToString("") { srv ->
                """<div class="list-row">
                    <div>
                      <div class="p-name">${escapeHtml(srv.name)} <span class="badge">${escapeHtml(srv.type.displayName)}</span></div>
                      <div class="p-sub mono">${escapeHtml(ServerUrlSanitizer.strip(srv.baseUrl))}</div>
                    </div>
                    <form method="POST" action="/server-remove" style="margin:0">
                      $pairField
                      <input type="hidden" name="tab" value="servers"/>
                      <input type="hidden" name="id" value="${escapeHtml(srv.id)}"/>
                      <button class="btn-sm btn-danger">Remove</button>
                    </form>
                  </div>"""
            }
        }

        fun <T : Enum<T>> optionsFor(entries: List<T>, selected: T, label: (T) -> String): String =
            entries.joinToString("") { item ->
                val sel = if (item == selected) "selected" else ""
                "<option value='${item.name}' $sel>${escapeHtml(label(item))}</option>"
            }

        return """
        <!doctype html>
        <html lang="en">
        <head>
        <meta charset="utf-8"/>
        <meta name="viewport" content="width=device-width,initial-scale=1"/>
        <title>Quern — Dashboard</title>
        <style>
          :root {
            --bg: #0B0B0D;
            --sidebar: #0E0E11;
            --card: #141418;
            --card-hover: #1A1A20;
            --border: #23232A;
            --text: #F3F4F6;
            --muted: #8B8E98;
            --accent: #345372;
            --accent-hi: #70A4D6;
            --green: #10B981;
            --danger: #EF4444;
          }
          * { box-sizing: border-box; }
          body {
            margin: 0;
            background: var(--bg);
            color: var(--text);
            font-family: -apple-system, BlinkMacSystemFont, "Inter", "Segoe UI", Roboto, sans-serif;
            display: flex;
            min-height: 100vh;
          }
          .sidebar {
            width: 248px;
            flex-shrink: 0;
            background: var(--sidebar);
            border-right: 1px solid var(--border);
            padding: 20px 14px;
            display: flex;
            flex-direction: column;
            gap: 20px;
          }
          .brand {
            padding: 4px 10px 12px;
            border-bottom: 1px solid var(--border);
          }
          .brand-title { font-size: 18px; font-weight: 900; letter-spacing: 3px; color: #FFF; }
          .brand-sub { font-size: 11px; color: var(--muted); margin-top: 2px; }
          .nav-section { display: flex; flex-direction: column; gap: 3px; }
          .nav-label {
            font-size: 11px;
            font-weight: 700;
            letter-spacing: 1px;
            color: #6B6E78;
            padding: 6px 12px;
            text-transform: uppercase;
          }
          .nav-item {
            display: flex;
            justify-content: space-between;
            align-items: center;
            padding: 10px 12px;
            border-radius: 10px;
            color: #B4B7C2;
            font-size: 14px;
            font-weight: 500;
            cursor: pointer;
            border: none;
            background: transparent;
            text-align: left;
            width: 100%;
            transition: background .15s, color .15s;
          }
          .nav-item:hover { background: #18181D; color: #FFF; }
          .nav-item.active { background: #1F1F26; color: #FFF; font-weight: 700; }
          .nav-count { font-size: 12px; color: #6E717C; font-weight: 600; }
          .main {
            flex: 1;
            padding: 32px 38px 64px;
            max-width: 1080px;
            width: 100%;
          }
          h1 { margin: 0 0 6px; font-size: 26px; font-weight: 800; letter-spacing: -.4px; }
          .page-sub { color: var(--muted); font-size: 14px; margin-bottom: 24px; }
          .section-head {
            display: flex;
            justify-content: space-between;
            align-items: center;
            font-size: 11px;
            font-weight: 700;
            letter-spacing: 1px;
            color: #6E717C;
            text-transform: uppercase;
            margin: 24px 0 12px;
          }
          .grid-3 { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; }
          .grid-6 { display: grid; grid-template-columns: repeat(6, 1fr); gap: 12px; }
          .grid-2 { display: grid; grid-template-columns: repeat(2, 1fr); gap: 14px; }
          .stat-card {
            background: var(--card);
            border: 1px solid var(--border);
            border-radius: 14px;
            padding: 16px 18px;
          }
          .stat-label { font-size: 10px; font-weight: 700; letter-spacing: 1px; color: #6E717C; text-transform: uppercase; margin-bottom: 8px; }
          .stat-value { font-size: 15px; font-weight: 700; color: #FFF; display: flex; align-items: center; gap: 8px; }
          .tile {
            background: var(--card);
            border: 1px solid var(--border);
            border-radius: 14px;
            padding: 16px;
            cursor: pointer;
            transition: border-color .15s, background .15s;
          }
          .tile:hover { border-color: var(--accent-hi); background: var(--card-hover); }
          .tile-num { font-size: 24px; font-weight: 800; color: #FFF; }
          .tile-lbl { font-size: 12px; color: var(--muted); margin-top: 6px; }
          .profiles-row { display: grid; grid-template-columns: repeat(auto-fill, minmax(210px, 1fr)); gap: 12px; }
          .profile-card {
            background: var(--card);
            border: 1px solid var(--border);
            border-radius: 14px;
            padding: 14px 16px;
            display: flex;
            align-items: center;
            gap: 12px;
          }
          .avatar {
            width: 36px; height: 36px; border-radius: 50%;
            display: flex; align-items: center; justify-content: center;
            font-weight: 800; font-size: 13px; color: #FFF; flex-shrink: 0;
          }
          .avatar-sm { width: 22px; height: 22px; font-size: 10px; }
          .p-name { font-size: 14px; font-weight: 700; color: #FFF; }
          .p-sub { font-size: 12px; color: var(--muted); margin-top: 2px; }
          .mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 11px; word-break: break-all; }
          .card {
            background: var(--card);
            border: 1px solid var(--border);
            border-radius: 16px;
            padding: 20px;
            margin-bottom: 14px;
          }
          .card-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; gap: 10px; }
          h3 { margin: 0; font-size: 16px; font-weight: 700; color: #FFF; }
          input, select, textarea {
            width: 100%;
            padding: 11px 13px;
            border-radius: 10px;
            border: 1px solid var(--border);
            background: #0B0B0D;
            color: #FFF;
            font-size: 13.5px;
            outline: none;
            margin-bottom: 10px;
          }
          input:focus, select:focus, textarea:focus { border-color: var(--accent-hi); }
          .inline-form { display: flex; gap: 10px; align-items: center; }
          .inline-form input { margin-bottom: 0; flex: 1; }
          .btn-primary {
            padding: 11px 18px;
            border-radius: 10px;
            border: none;
            background: #FFF;
            color: #0B0B0D;
            font-weight: 700;
            font-size: 13px;
            cursor: pointer;
            white-space: nowrap;
          }
          .btn-primary:hover { background: #E5E7EB; }
          .btn-accent { background: var(--accent); color: #FFF; }
          .btn-accent:hover { background: #3E6388; }
          .btn-sm {
            padding: 7px 13px;
            border-radius: 8px;
            border: 1px solid var(--border);
            background: #1C1C22;
            color: #FFF;
            font-size: 12px;
            font-weight: 600;
            cursor: pointer;
          }
          .btn-danger { border-color: rgba(239,68,68,.4); color: #FCA5A5; background: rgba(127,29,29,.25); }
          .btn-muted { opacity: .55; cursor: default; }
          .helper-link {
            margin-top: 10px;
            font-size: 12.5px;
            color: var(--muted);
          }
          .helper-link a {
            color: var(--accent-hi);
            font-weight: 700;
            text-decoration: none;
            border-bottom: 1px dashed var(--accent-hi);
            padding-bottom: 1px;
          }
          .helper-link a:hover { color: #FFF; border-color: #FFF; }
          .badge {
            display: inline-block;
            font-size: 11px;
            font-weight: 600;
            padding: 3px 9px;
            border-radius: 999px;
            background: #1E1E26;
            color: var(--muted);
            border: 1px solid var(--border);
          }
          .badge-green { background: rgba(16,185,129,.14); color: #6EE7B7; border-color: rgba(16,185,129,.35); }
          .list-row {
            display: flex;
            justify-content: space-between;
            align-items: center;
            gap: 12px;
            padding: 12px 0;
            border-top: 1px solid var(--border);
          }
          .list-row:first-of-type { border-top: none; padding-top: 4px; }
          .toast {
            background: rgba(16,185,129,.14);
            border: 1px solid rgba(16,185,129,.45);
            color: #A7F3D0;
            padding: 12px 16px;
            border-radius: 12px;
            margin-bottom: 20px;
            font-size: 13.5px;
            font-weight: 600;
          }
          .muted { color: var(--muted); font-size: 13px; }
          .link-btn { color: var(--muted); font-size: 12px; cursor: pointer; text-transform: none; letter-spacing: 0; font-weight: 600; }
          .link-btn:hover { color: #FFF; }
          .panel { display: none; }
          .panel.active { display: block; }
          .field-label { display: block; font-size: 12px; color: var(--muted); margin-bottom: 5px; font-weight: 600; }
          .check-row { display: flex; align-items: center; gap: 10px; margin: 10px 0 14px; font-size: 13.5px; }
          .check-row input { width: auto; margin: 0; }
          @media (max-width: 860px) {
            body { flex-direction: column; }
            .sidebar { width: 100%; border-right: none; border-bottom: 1px solid var(--border); padding: 14px; gap: 10px; }
            .nav-section { flex-direction: row; flex-wrap: wrap; gap: 6px; }
            .nav-label { display: none; }
            .nav-item { width: auto; padding: 8px 12px; font-size: 13px; gap: 8px; }
            .main { padding: 20px 16px 56px; }
            .grid-3, .grid-2 { grid-template-columns: 1fr; }
            .grid-6 { grid-template-columns: repeat(2, 1fr); }
            .inline-form { flex-direction: column; align-items: stretch; }
          }
        </style>
        </head>
        <body>
          <aside class="sidebar">
            <div class="brand">
              <div class="brand-title">QUERN</div>
              <div class="brand-sub">TV Companion • By SHADOW STUDIO</div>
              <div style="margin-top:8px"><span class="badge badge-green">Code: ${escapeHtml(activeCode)}</span></div>
              <div class="brand-sub" style="margin-top:6px;color:#FBBF24">Plain HTTP (LAN only)</div>
            </div>

            <div class="nav-section">
              <div class="nav-label">General</div>
              <button class="nav-item" data-tab="overview" onclick="openTab('overview')"><span>Overview</span></button>
              <button class="nav-item" data-tab="profiles" onclick="openTab('profiles')"><span>Profiles</span><span class="nav-count">${settings.profiles.size}</span></button>
            </div>

            <div class="nav-section">
              <div class="nav-label">Sync Data</div>
              <button class="nav-item" data-tab="backup" onclick="openTab('backup')"><span>Backup / النسخ الاحتياطي</span></button>
              <button class="nav-item" data-tab="import" onclick="openTab('import')"><span>Stremio / Backup Sync</span></button>
              <button class="nav-item" data-tab="debrid" onclick="openTab('debrid')"><span>Debrid &amp; API Keys</span><span class="nav-count">$connectedDebrid</span></button>
              <button class="nav-item" data-tab="addons" onclick="openTab('addons')"><span>Addons &amp; Plugins</span><span class="nav-count">${installedAddons.size}</span></button>
              <button class="nav-item" data-tab="servers" onclick="openTab('servers')"><span>Media Servers</span><span class="nav-count">${servers.size}</span></button>
            </div>

            <div class="nav-section">
              <div class="nav-label">System</div>
              <button class="nav-item" data-tab="settings" onclick="openTab('settings')"><span>TV Settings</span></button>
              <button class="nav-item" data-tab="account" onclick="openTab('account')"><span>Account &amp; Sync</span></button>
              <button class="nav-item" data-tab="diagnostics" onclick="openTab('diagnostics')"><span>Diagnostics</span></button>
            </div>
          </aside>

          <main class="main">
            ${if (statusMsg.isNotBlank()) """<div class="toast">${escapeHtml(statusMsg)}</div>""" else ""}

            <!-- OVERVIEW -->
            <section id="panel-overview" class="panel">
              <h1>Overview</h1>
              <div class="page-sub">Manage synced data across web, mobile, and TV.</div>

              <div class="grid-3">
                <div class="stat-card">
                  <div class="stat-label">Account</div>
                  <div class="stat-value">${if (account.isSignedIn) escapeHtml(account.email) else "Local TV Device"}</div>
                </div>
                <div class="stat-card">
                  <div class="stat-label">Active Profile</div>
                  <div class="stat-value">
                    <span class="avatar avatar-sm" style="background:$activeAvatarColor">${escapeHtml(activeProfile.name.take(2).uppercase())}</span>
                    ${escapeHtml(activeProfile.name)}
                  </div>
                </div>
                <div class="stat-card">
                  <div class="stat-label">Last Sync</div>
                  <div class="stat-value">${escapeHtml(cloudSyncManager.lastImportAt ?: nowFormatted)}</div>
                </div>
              </div>

              <div class="section-head"><span>Sync Data</span></div>
              <div class="grid-6">
                <div class="tile" onclick="openTab('addons')"><div class="tile-num">${installedAddons.size}</div><div class="tile-lbl">Addons</div></div>
                <div class="tile" onclick="openTab('debrid')"><div class="tile-num">$connectedDebrid</div><div class="tile-lbl">Debrid Services</div></div>
                <div class="tile" onclick="openTab('servers')"><div class="tile-num">${servers.size}</div><div class="tile-lbl">Media Servers</div></div>
                <div class="tile"><div class="tile-num">${progress.size}</div><div class="tile-lbl">Watch Progress</div></div>
                <div class="tile"><div class="tile-num">${favorites.size}</div><div class="tile-lbl">Library Items</div></div>
                <div class="tile" onclick="openTab('profiles')"><div class="tile-num">${settings.profiles.size}</div><div class="tile-lbl">Profiles</div></div>
              </div>

              <div class="section-head">
                <span>Profiles</span>
                <span class="link-btn" onclick="openTab('profiles')">Manage</span>
              </div>
              <div class="profiles-row">$profilesOverviewHtml</div>
            </section>

            ${backupPanel(escapeHtml(activeCode))}
            <!-- STREMIO / BACKUP SYNC -->
            <section id="panel-import" class="panel">
              <h1>Stremio &amp; Backup Sync</h1>
              <div class="page-sub">Import your installed Addons, Library, and Watch Progress from Stremio or a JSON backup.</div>

              <div class="card">
                <div class="card-head">
                  <h3>Sync from Stremio Account</h3>
                  ${if (cloudSyncManager.getSavedStremioEmail().isNotBlank()) "<span class='badge badge-green'>${escapeHtml(cloudSyncManager.getSavedStremioEmail())}</span>" else "<span class='badge'>Official Stremio API</span>"}
                </div>
                <form method="POST" action="/stremio-sync">
                  $pairField
                  <input type="hidden" name="tab" value="import"/>
                  <div class="grid-2">
                    <div>
                      <label class="field-label">Stremio Email</label>
                      <input name="email" value="${escapeHtml(cloudSyncManager.getSavedStremioEmail())}" type="email" placeholder="you@example.com"/>
                    </div>
                    <div>
                      <label class="field-label">Stremio Password</label>
                      <input name="password" type="password" placeholder="Your Stremio password"/>
                    </div>
                  </div>
                  <label class="field-label">Or paste Stremio AuthKey directly (optional)</label>
                  <input name="auth_key" type="password" placeholder="Optional AuthKey instead of Email/Password"/>
                  <button type="submit" class="btn-primary">Sync Addons, Library &amp; Progress from Stremio</button>
                </form>
                <div class="helper-link">
                  Manage your Stremio account &amp; addons <a href="https://web.stremio.com/" target="_blank" rel="noopener noreferrer">Here ↗</a>
                </div>
              </div>

              <div class="card">
                <div class="card-head">
                  <h3>Bulk Import Addons &amp; JSON Backup</h3>
                  <span class="badge">JSON Backup / Manifest List</span>
                </div>
                <form method="POST" action="/json-import">
                  $pairField
                  <input type="hidden" name="tab" value="import"/>
                  <label class="field-label">Paste an Exported JSON Backup, Backup URL, or Multiple manifest.json Links</label>
                  <textarea name="data" rows="6" placeholder="Paste a JSON backup or one or more https://.../manifest.json URLs (one per line)..." required></textarea>
                  <button type="submit" class="btn-primary btn-accent">Import Addons &amp; Backup</button>
                </form>
              </div>
            </section>

            <!-- DEBRID & API KEYS -->
            <section id="panel-debrid" class="panel">
              <h1>Debrid &amp; API Keys</h1>
              <div class="page-sub">Connect TorBox, Real-Debrid, AllDebrid, Premiumize, and TMDB directly to your TV.</div>

              $debridCardsHtml

              <div class="card">
                <div class="card-head">
                  <h3>TMDB Metadata</h3>
                  ${when {
                    tmdb.hasUserKey -> "<span class='badge badge-green'>Using your own key (${escapeHtml(tmdb.language)})</span>"
                    tmdb.isUsingBuiltInKey -> "<span class='badge badge-green'>Built in (${escapeHtml(tmdb.language)})</span>"
                    else -> "<span class='badge'>Optional</span>"
                  }}
                </div>
                <form method="POST" action="/tmdb">
                  $pairField
                  <input type="hidden" name="tab" value="debrid"/>
                  <div class="grid-2">
                    <input name="apikey" type="password" placeholder="Optional personal TMDB API Key (leave blank for built-in)..."/>
                    <select name="lang">
                      <option value="en-US" ${if (tmdb.language == "en-US") "selected" else ""}>English (en-US)</option>
                      <option value="ar-SA" ${if (tmdb.language == "ar-SA") "selected" else ""}>Arabic (ar-SA)</option>
                    </select>
                  </div>
                  <button type="submit" class="btn-primary">Save TMDB Key</button>
                </form>
                <div class="helper-link">
                  Get your free TMDB API key <a href="https://www.themoviedb.org/settings/api" target="_blank" rel="noopener noreferrer">Here ↗</a>
                </div>
              </div>
            </section>

            <!-- ADDONS & PLUGINS -->
            <section id="panel-addons" class="panel">
              <h1>Addons &amp; Plugins</h1>
              <div class="page-sub">Paste any Stremio v3 manifest.json URL to install instantly on your TV.</div>

              <div class="card">
                <div class="card-head"><h3>Install Addon URL</h3></div>
                <form method="POST" action="/addon" class="inline-form">
                  $pairField
                  <input type="hidden" name="tab" value="addons"/>
                  <input name="url" placeholder="https://.../manifest.json or stremio://..." required/>
                  <button type="submit" class="btn-primary">Install to TV</button>
                </form>
              </div>

              <div class="card">
                <div class="card-head"><h3>Add Plugin Repository URL</h3></div>
                <form method="POST" action="/plugin-repo" class="inline-form">
                  $pairField
                  <input type="hidden" name="tab" value="addons"/>
                  <input name="url" placeholder="https://example.com/plugins.json" required/>
                  <button type="submit" class="btn-primary">Send to TV</button>
                </form>
              </div>

              <div class="card">
                <div class="card-head"><h3>Installed Addons (${installedAddons.size})</h3></div>
                $addonListHtml
              </div>
            </section>

            <!-- MEDIA SERVERS -->
            <section id="panel-servers" class="panel">
              <h1>Media Servers</h1>
              <div class="page-sub">Connect your personal Jellyfin, Emby, Plex, or WebDAV servers for Direct Play.</div>

              <div class="card">
                <div class="card-head"><h3>Add Personal Server</h3></div>
                <form method="POST" action="/server">
                  $pairField
                  <input type="hidden" name="tab" value="servers"/>
                  <div class="grid-2">
                    <div>
                      <label class="field-label">Server Type</label>
                      <select name="type">
                        <option value="JELLYFIN">Jellyfin</option>
                        <option value="EMBY">Emby</option>
                        <option value="PLEX">Plex</option>
                        <option value="WEBDAV">WebDAV / HTTP</option>
                      </select>
                    </div>
                    <div>
                      <label class="field-label">Display Name</label>
                      <input name="name" placeholder="e.g. Home Server"/>
                    </div>
                  </div>
                  <label class="field-label">Server Address</label>
                  <input name="url" placeholder="http://192.168.1.10:8096" required/>
                  <label class="field-label">API Key / X-Plex-Token (optional)</label>
                  <input name="token" placeholder="API Key or X-Plex-Token"/>
                  <div class="grid-2">
                    <input name="username" placeholder="Username (optional)"/>
                    <input name="password" type="password" placeholder="Password (optional)"/>
                  </div>
                  <button type="submit" class="btn-primary">Test &amp; Connect Server</button>
                </form>
                <div class="helper-link">
                  Need help finding your Plex token? Guide <a href="https://support.plex.tv/articles/204059436-finding-an-authentication-token-x-plex-token/" target="_blank" rel="noopener noreferrer">Here ↗</a>
                </div>
              </div>

              <div class="card">
                <div class="card-head"><h3>Connected Servers (${servers.size})</h3></div>
                $serversListHtml
              </div>
            </section>

            <!-- PROFILES -->
            <section id="panel-profiles" class="panel">
              <h1>Profiles</h1>
              <div class="page-sub">Switch profiles or create a new profile with an optional 4-digit PIN lock.</div>

              <div class="card">
                <div class="card-head"><h3>Existing Profiles</h3></div>
                $profilesManageHtml
              </div>

              <div class="card">
                <div class="card-head"><h3>Create New Profile</h3></div>
                <form method="POST" action="/profile-create">
                  $pairField
                  <input type="hidden" name="tab" value="profiles"/>
                  <div class="grid-3">
                    <input name="name" placeholder="Profile Name" required/>
                    <select name="color">
                      <option value="D97736">Warm Orange</option>
                      <option value="8C3B5E">Berry Purple</option>
                      <option value="0E7C7B">Deep Teal</option>
                      <option value="345372">Slate Blue</option>
                      <option value="10B981">Emerald</option>
                    </select>
                    <input name="pin" maxlength="4" placeholder="4-Digit PIN (optional)"/>
                  </div>
                  <button type="submit" class="btn-primary">Create Profile</button>
                </form>
              </div>
            </section>

            <!-- TV SETTINGS -->
            <section id="panel-settings" class="panel">
              <h1>TV Settings</h1>
              <div class="page-sub">Configure Quern playback engine, appearance, and navigation remotely from your phone.</div>

              <div class="card">
                <form method="POST" action="/tv-settings">
                  $pairField
                  <input type="hidden" name="tab" value="settings"/>
                  <div class="grid-2">
                    <div>
                      <label class="field-label">Player Engine</label>
                      <select name="player_engine">${optionsFor(PlayerEngine.entries, settings.playerEngine) { it.labelEn }}</select>
                    </div>
                    <div>
                      <label class="field-label">App Language</label>
                      <select name="language">${optionsFor(AppLanguage.entries, settings.language) { it.displayName }}</select>
                    </div>
                    <div>
                      <label class="field-label">Theme</label>
                      <select name="theme">${optionsFor(AppThemePreset.entries, settings.theme) { it.displayNameEn }}</select>
                    </div>
                    <div>
                      <label class="field-label">Navigation Style</label>
                      <select name="nav_style">${optionsFor(NavigationStyle.entries, settings.navigationStyle) { it.labelEn }}</select>
                    </div>
                    <div>
                      <label class="field-label">Preferred Subtitle Language</label>
                      <select name="sub_lang">${optionsFor(SubtitleLanguage.entries, settings.subtitleLanguage) { it.displayNameEn }}</select>
                    </div>
                    <div>
                      <label class="field-label">Preferred Audio Language</label>
                      <select name="audio_lang">${optionsFor(AudioLanguage.entries, settings.audioLanguage) { it.displayNameEn }}</select>
                    </div>
                  </div>
                  <button type="submit" class="btn-primary">Apply Settings to TV</button>
                </form>
              </div>
            </section>

            <!-- ACCOUNT & SYNC -->
            <section id="panel-account" class="panel">
              <h1>Account &amp; Sync</h1>
              <div class="page-sub">Sync addons, watch history, and settings across multiple TVs and phones.</div>

              <div class="card">
                <div class="card-head">
                  <h3>Quern Account</h3>
                  ${if (account.isSignedIn) "<span class='badge badge-green'>${escapeHtml(account.email)}</span>" else "<span class='badge'>Not Signed In</span>"}
                </div>
                ${if (account.isSignedIn) """
                <div class="page-sub">This TV is linked to <b>${escapeHtml(account.email)}</b>. Your addons, settings and watch history follow you to every TV signed in to this account.</div>
                <div class="page-sub">To sign out, use Settings &rarr; Accounts &amp; Sync on your TV.</div>
                """ else """
                <div class="page-sub">One free account for all your TVs. Sign in on each TV and everything stays in sync. Your password never leaves your devices, and private data is encrypted before it's uploaded.</div>
                ${account.awaitingEmailConfirmation?.let { pending -> "<div class=\"warn\">We sent a confirmation link to <b>${escapeHtml(pending)}</b>. Open it, then sign in below.</div>" }.orEmpty()}
                <form method="POST" action="/sync-account">
                  $pairField
                  <input type="hidden" name="tab" value="account"/>
                  <div class="grid-2">
                    <input name="email" value="${escapeHtml(account.awaitingEmailConfirmation ?: account.email)}" type="email" autocomplete="email" placeholder="Email address" required/>
                    <input name="password" type="password" autocomplete="current-password" minlength="${AccountCrypto.MIN_PASSWORD_LENGTH}" placeholder="Password (${AccountCrypto.MIN_PASSWORD_LENGTH}+ characters)"/>
                  </div>
                  <div style="display:flex;gap:10px;flex-wrap:wrap">
                    <button type="submit" name="action" value="signin" class="btn-primary">Sign In</button>
                    <button type="submit" name="action" value="signup" class="btn-primary btn-accent">Create Account</button>
                    ${if (account.awaitingEmailConfirmation != null) """<button type="submit" name="action" value="resend" class="btn-sm" formnovalidate>Resend Email</button>""" else ""}
                  </div>
                </form>
                """}
              </div>

              <div class="card">
                <div class="card-head"><h3>Instant Multi-TV Sync Code</h3></div>
                <label class="field-label">Export Code (copy from this TV)</label>
                <textarea rows="3" readonly>${escapeHtml(syncCode)}</textarea>
                <form method="POST" action="/sync-import" class="inline-form">
                  $pairField
                  <input type="hidden" name="tab" value="account"/>
                  <input name="code" placeholder="Paste QUERN1:... sync code from another TV" required/>
                  <button type="submit" class="btn-primary">Import Code</button>
                </form>
              </div>
            </section>

            <!-- DIAGNOSTICS -->
            <section id="panel-diagnostics" class="panel">
              <h1>Diagnostic Report</h1>
              <div class="page-sub">Sanitized plain-text report from this TV. No URLs, IPs, emails, tokens, or Debrid keys are included.</div>
              <div class="card">
                <div class="card-head">
                  <h3>Report Preview</h3>
                  <a href="/diagnostics.txt" download="quern-diagnostic-report.txt" class="btn-primary btn-accent" style="text-decoration:none">Download .txt</a>
                </div>
                <pre style="white-space:pre-wrap;word-break:break-word;background:#0a0c10;border:1px solid #262b36;border-radius:10px;padding:12px;max-height:460px;overflow:auto;font-size:12px;line-height:1.45">${escapeHtml(diagnosticReportProvider?.invoke().orEmpty())}</pre>
              </div>
            </section>
          </main>

          <script>
            function openTab(name) {
              document.querySelectorAll('.panel').forEach(p => p.classList.remove('active'));
              document.querySelectorAll('.nav-item').forEach(b => b.classList.remove('active'));
              const panel = document.getElementById('panel-' + name) || document.getElementById('panel-overview');
              panel.classList.add('active');
              const btn = document.querySelector('.nav-item[data-tab="' + name + '"]');
              if (btn) btn.classList.add('active');
              try { history.replaceState(null, '', '#' + name); } catch (e) {}
            }
            (function init() {
              const hash = (location.hash || '').replace('#', '').toLowerCase();
              const valid = ['overview','profiles','backup','import','debrid','addons','servers','settings','account','diagnostics'];
              const serverTab = '${escapeHtml(initialTab)}';
              if (valid.includes(hash)) {
                openTab(hash);
              } else if (valid.includes(serverTab)) {
                openTab(serverTab);
              } else {
                openTab('overview');
              }
            })();
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun findLocalIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
    }.getOrNull()

    companion object {
        private const val TAG = "TvCompanion"
        private const val MAX_CONCURRENT_CLIENTS = 16
        private val VALID_DASHBOARD_TABS = setOf(
            "overview", "profiles", "backup", "import", "debrid", "addons",
            "servers", "settings", "account", "diagnostics"
        )
    }
}

internal data class CompanionRequest(
    val method: String, val path: String, val query: String,
    val length: Int, val pairingHeader: String, val cookie: String
)

// An incomplete request has no route and must not reach pairing or diagnostics.
internal fun readCompanionRequest(reader: okio.BufferedSource): CompanionRequest? {
    return try {
        val requestLine = reader.readUtf8LineStrict(8192)
        val parts = requestLine.split(" ")
        if (parts.size < 2) return null
        val method = parts[0]
        val rawPath = parts[1]
        val path = rawPath.substringBefore("?")
        val queryString = rawPath.substringAfter("?", "")

        var contentLength = 0
        var headerCode = ""
        var cookieCode = ""
        while (true) {
            val line = reader.readUtf8LineStrict(8192)
            if (line.isBlank()) break
            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
            } else if (line.startsWith("X-Quern-Code:", ignoreCase = true)) {
                headerCode = line.substringAfter(":").trim()
            } else if (line.startsWith("Cookie:", ignoreCase = true)) {
                val cookies = line.substringAfter(":").split(";")
                cookieCode = cookies.firstNotNullOfOrNull { c ->
                    val kv = c.trim().split("=", limit = 2)
                    if (kv.size == 2 && kv[0] == "quern_pair") kv[1].trim() else null
                }.orEmpty()
            }
        }
        CompanionRequest(method, path, queryString, contentLength, headerCode, cookieCode)
    } catch (_: java.io.EOFException) {
        null
    }
}

internal fun tabForPath(path: String): String = when (path) {
    "/addon", "/addon-remove", "/plugin-repo" -> "addons"
    "/debrid", "/tmdb" -> "debrid"
    "/server", "/server-remove" -> "servers"
    "/profile-switch", "/profile-create" -> "profiles"
    "/tv-settings" -> "settings"
    "/stremio-sync", "/json-import" -> "import"
    "/sync-account", "/sync-import" -> "account"
    else -> "overview"
}
