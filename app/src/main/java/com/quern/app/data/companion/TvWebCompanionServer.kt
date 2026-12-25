package com.quern.app.data.companion

import android.util.Log
import com.quern.app.data.QuernRepository
import com.quern.app.data.local.SettingsStore
import com.quern.app.data.plugins.PluginManifestValidator
import com.quern.app.data.plugins.PluginRepositoryManager
import com.quern.app.data.sync.CloudSyncManager
import com.quern.app.data.sync.DeviceLinkClient
import com.quern.app.data.sync.DeviceLinkCrypto
import com.quern.app.data.sync.AccountCrypto
import com.quern.app.data.sync.AccountError
import com.quern.app.data.sync.AccountException
import com.quern.app.data.sync.QuernAccount
import com.quern.app.data.sync.RelayPollResult
import kotlinx.coroutines.delay
import com.quern.app.domain.model.AppLanguage
import com.quern.app.domain.model.withCrystalTheme
import com.quern.app.domain.model.AppThemePreset
import com.quern.app.domain.model.AudioLanguage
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

    private val approvals = CompanionApprovals()
    val pendingApproval: StateFlow<CompanionApprovalRequest?> = approvals.pending
    private val backups = CompanionBackup(backupEngine?.asBackupSource(), approvals)
    private val sessions = CompanionSessions(onSessionEnd = {
        backups.clear()
        approvals.cancel()
    })
    val sessionState: StateFlow<CompanionSessionState> = sessions.state

    /** True while a paired browser is inside both the idle window and the absolute cap. */
    fun hasActivePhone(): Boolean = sessions.hasActive()

    /** The TV's "Refresh code": also unpairs the browser. */
    fun refreshSession() = sessions.revoke()

    fun answerApproval(id: Long, approved: Boolean) = approvals.answer(id, approved)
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
        if (serverJob?.isActive == true) return
        // A fresh code each time the server starts, so the card never shows a stale timer.
        sessions.revoke()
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
                        val ticker = launch {
                            while (isActive) {
                                sessions.tick()
                                delay(500L)
                            }
                        }
                        val clientSemaphore = kotlinx.coroutines.sync.Semaphore(MAX_CONCURRENT_CLIENTS)
                        val peers = PeerLimiter(MAX_CLIENTS_PER_PEER)
                        while (isActive && !socket.isClosed) {
                            val client = socket.accept()
                            // Refused before it can take a shared handler.
                            val peer = client.inetAddress?.hostAddress.orEmpty()
                            if (!peers.tryAcquire(peer)) {
                                runCatching { client.close() }
                                continue
                            }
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
                                        peers.release(peer)
                                        runCatching { client.close() }
                                        synchronized(this@TvWebCompanionServer) { clientSockets.remove(client) }
                                    }
                                }
                            }
                            if (!launched) {
                                clientSemaphore.release()
                                peers.release(peer)
                            }
                        }
                        ticker.cancel()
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

    @Synchronized
    fun stop() {
        serverJob?.cancel()
        serverJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        clientSockets.forEach { runCatching { it.close() } }
        clientSockets.clear()
        stopDeviceLinkSession()
        sessions.revoke()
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
            val input = DeadlineInputStream(s.getInputStream(), { s.soTimeout = it })
            val reader = input.source().buffer()
            val (method, path, queryString, contentLength, headerToken, cookieToken) =
                readCompanionRequest(reader) ?: return
            if (path.equals("/favicon.ico", ignoreCase = true)) {
                writeHttpResponse(s, "404 Not Found", "")
                return
            }

            val remoteIp = s.inetAddress?.hostAddress
            val rawBody = if (!backups.handles(path) && method.equals("POST", true) && contentLength in 1..2_000_000) {
                reader.readUtf8(contentLength.toLong())
            } else ""
            // A backup upload is read only after pairing and may take longer.
            if (!backups.handles(path)) input.finish()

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
            val isPost = method.equals("POST", ignoreCase = true)

            fun gate(status: String, message: String, keepCookie: Boolean = false) {
                val clear = if (!keepCookie && cookieToken.isNotBlank()) "$SESSION_COOKIE=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0" else null
                writeHttpResponse(s, status, buildPairingGateHtml(message, isError = message.isNotBlank()), setCookie = clear)
            }
            fun sessionCookie(session: CompanionSession) =
                "$SESSION_COOKIE=${session.token}; HttpOnly; SameSite=Strict; Path=/; Max-Age=${sessions.cookieMaxAgeSeconds(session)}"

            // The pairing code is accepted here and nowhere else.
            if (isPost && path == "/pair") {
                when (val result = sessions.pair(form["pair_code"], remoteIp)) {
                    // Redirected so a reload never posts the used code again.
                    is PairResult.Paired -> writeHttpResponse(
                        s, "303 See Other", "", setCookie = sessionCookie(result.session), location = "/"
                    )
                    PairResult.Missing -> gate("403 Forbidden", "Enter the pairing code shown on your TV.")
                    PairResult.Expired -> gate("403 Forbidden", "Pairing code expired. Use the new code on your TV.")
                    is PairResult.Invalid -> gate(
                        "403 Forbidden",
                        "Invalid pairing code (attempt ${result.attempt}/${result.max} from this device)."
                    )
                    is PairResult.LockedOut -> gate(
                        "429 Too Many Requests",
                        "Too many wrong attempts from your device. Locked out for ${result.retryAfterSec}s."
                    )
                }
                return
            }

            val isBackup = backups.handles(path)
            val session = when (
                val admission = sessions.admit(cookieToken, remoteIp, isPost, isBackup, headerToken, form["session_token"])
            ) {
                is Admission.Allowed -> admission.session
                Admission.NotPaired -> {
                    if (isPost) gate("403 Forbidden", "This browser is not paired. Nothing changed.")
                    else gate("200 OK", "")
                    return
                }
                Admission.BadToken -> {
                    if (isBackup) writeJsonResponse(s, "403 Forbidden", "{}")
                    // A stale tab must not unpair the browser.
                    else gate("403 Forbidden", "This page is out of date. Open the companion address again. Nothing changed.", keepCookie = true)
                    return
                }
            }
            if (isBackup) {
                input.finish()
                val reply = try {
                    backups.handle(path, session.token, session.ip, reader, contentLength) { sessions.isLive(session) }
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
                when (reply) {
                    is BackupReply.Download -> writeTextDownloadResponse(s, backupFilename(), reply.text)
                    is BackupReply.Body -> {
                        if (reply.changed) onDataChanged()
                        writeJsonResponse(s, reply.status, reply.json)
                    }
                }
                return
            }

            if (method.equals("GET", ignoreCase = true) && path == "/diagnostics.txt") {
                val report = diagnosticReportProvider?.invoke().orEmpty()
                writeTextDownloadResponse(
                    socket = s,
                    filename = "quern-diagnostic-report.txt",
                    textBody = report,
                    setCookie = sessionCookie(session)
                )
                return
            }

            var outcome = PostOutcome("")
            var activeTab = "overview"
            if (isPost) {
                val requestedTab = form["tab"].orEmpty().ifBlank { tabForPath(path) }.lowercase()
                activeTab = if (requestedTab in VALID_DASHBOARD_TABS) requestedTab else "overview"
                outcome = runConfirmedPost(path, form, session, actions, approvals) { sessions.isLive(session) }
                    ?: PostOutcome(handlePost(path, form), changed = true)
                if (outcome.changed) onDataChanged()
                // The session may have ended while the TV was asking.
                if (!sessions.isLive(session)) {
                    gate("403 Forbidden", "${outcome.message} This browser is no longer paired.".trim())
                    return
                }
            }

            val html = renderCompanionDashboard(
                dashboardData(), session, outcome.message, activeTab, outcome.syncCode
            )
            writeHttpResponse(s, "200 OK", html, setCookie = sessionCookie(session))
        }
    }
    private fun writeHttpResponse(
        socket: Socket,
        status: String,
        htmlBody: String,
        setCookie: String? = null,
        location: String? = null
    ) {
        val bodyBytes = htmlBody.toByteArray(Charsets.UTF_8)
        val response = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Cache-Control: no-store\r\n")
            if (!setCookie.isNullOrBlank()) {
                append("Set-Cookie: $setCookie\r\n")
            }
            if (location != null) {
                append("Location: $location\r\n")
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
        "/tmdb" -> {
            val lang = form["lang"].orEmpty().ifBlank { "en-US" }
            repository.tmdbClient.saveConfig(repository.tmdbClient.getUserConfig().copy(language = lang))
            "TMDB language saved ($lang)."
        }
        "/profile-switch" -> {
            val id = form["id"].orEmpty()
            var switched = false
            // Checked inside the update so a PIN added meanwhile still applies.
            settingsStore.update { curr ->
                switched = companionCanSwitchTo(curr.profiles, id)
                if (switched) curr.copy(activeProfileId = id) else curr
            }
            if (switched) "Switched active TV profile."
            else "Not switched. A PIN-locked profile can only be selected on the TV."
        }
        "/profile-create" -> {
            val name = form["name"].orEmpty().trim()
            val colorHex = form["color"].orEmpty().toLongOrNull(16)?.or(0xFF000000L) ?: 0xFF345372L
            if (name.isBlank()) "Profile name is required."
            else {
                val p = UserProfile("prof_${UUID.randomUUID().toString().take(8)}", name, colorHex, null)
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
        else -> "Not available on this page. Nothing was saved."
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

    private val actions = object : CompanionActions {
        override val json get() = cloudSyncManager.json
        override suspend fun addons() = repository.addonRepository.getEnabledAddons()
        override suspend fun servers() = repository.serverManager.servers.firstOrNull().orEmpty()
        override suspend fun installAddon(url: String) =
            repository.addonRepository.installAddon(url).map { it.manifest.name }
        override suspend fun removeAddon(manifestUrl: String) = repository.addonRepository.removeAddon(manifestUrl)
        override suspend fun removeServer(id: String) { repository.serverManager.deleteServer(id) }
        override suspend fun importJson(data: String) = cloudSyncManager.importJsonBackup(data)
        override suspend fun importSyncCode(code: String) = cloudSyncManager.importSyncCode(code)
        override suspend fun exportSyncCode() = cloudSyncManager.exportSyncCode()
    }

    private suspend fun dashboardData(): CompanionDashboardData {
        val account = quernAccount.state.value
        return CompanionDashboardData(
            settings = settingsStore.settings.value,
            installedAddons = runCatching { actions.addons() }.getOrDefault(emptyList()),
            debridStatuses = repository.debridManager.statuses.value,
            servers = runCatching { actions.servers() }.getOrDefault(emptyList()),
            favoritesCount = runCatching { repository.favorites.firstOrNull() }.getOrNull().orEmpty().size,
            progressCount = runCatching { repository.continueWatching.firstOrNull() }.getOrNull().orEmpty().size,
            tmdb = repository.tmdbClient.getConfig(),
            lastImport = cloudSyncManager.lastImportAt
                ?: SimpleDateFormat("MM/dd/yyyy, h:mm:ss a", Locale.US).format(Date()),
            isSignedIn = account.isSignedIn,
            email = account.email,
            diagnosticReport = diagnosticReportProvider?.invoke().orEmpty()
        )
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
        private const val MAX_CLIENTS_PER_PEER = 6
        private val VALID_DASHBOARD_TABS = setOf(
            "overview", "profiles", "backup", "import", "debrid", "addons",
            "servers", "settings", "account", "diagnostics"
        )
    }
}

internal data class CompanionRequest(
    val method: String, val path: String, val query: String,
    val length: Int, val tokenHeader: String, val cookie: String
)

private const val SESSION_COOKIE = "quern_session"
private const val MAX_HEADER_BYTES = 16_384L
private const val MAX_HEADER_LINES = 64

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
        var headerToken = ""
        var cookieToken = ""
        var headerBytes = 0L
        var headerLines = 0
        while (true) {
            // Over budget ends like any incomplete request: closed with no response.
            val line = reader.readUtf8LineStrict(minOf(8192L, MAX_HEADER_BYTES - headerBytes))
            if (line.isBlank()) break
            headerBytes += line.length + 2
            if (++headerLines > MAX_HEADER_LINES || headerBytes >= MAX_HEADER_BYTES) return null
            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
            } else if (line.startsWith("X-Quern-Token:", ignoreCase = true)) {
                headerToken = line.substringAfter(":").trim()
            } else if (line.startsWith("Cookie:", ignoreCase = true)) {
                val cookies = line.substringAfter(":").split(";")
                cookieToken = cookies.firstNotNullOfOrNull { c ->
                    val kv = c.trim().split("=", limit = 2)
                    if (kv.size == 2 && kv[0] == SESSION_COOKIE) kv[1].trim() else null
                }.orEmpty()
            }
        }
        CompanionRequest(method, path, queryString, contentLength, headerToken, cookieToken)
    } catch (_: java.io.EOFException) {
        null
    }
}

/** The web companion can't verify a PIN, so it only switches to existing unlocked profiles. */
internal fun companionCanSwitchTo(profiles: List<UserProfile>, id: String): Boolean =
    profiles.any { it.id == id && !it.isLocked }

internal fun tabForPath(path: String): String = when (path) {
    "/addon", "/addon-remove", "/plugin-repo" -> "addons"
    "/tmdb" -> "debrid"
    "/server-remove" -> "servers"
    "/profile-switch", "/profile-create" -> "profiles"
    "/tv-settings" -> "settings"
    "/stremio-sync", "/json-import" -> "import"
    "/sync-account", "/sync-import", "/sync-export" -> "account"
    else -> "overview"
}
