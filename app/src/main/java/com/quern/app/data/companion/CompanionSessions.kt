package com.quern.app.data.companion

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val COMPANION_IDLE_MS = 10 * 60 * 1000L
/** Counted from pairing. Nothing extends it. */
internal const val COMPANION_MAX_MS = 30 * 60 * 1000L
private const val CODE_TTL_MS = 10 * 60 * 1000L
private const val MAX_WRONG_CODES = 5
private const val LOCKOUT_MS = 5 * 60 * 1000L
private const val MAX_TRACKED_IPS = 64
private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

/** What the TV shows: the code that pairs the next browser, and whether one is paired now. */
data class CompanionSessionState(
    val shortCode: String,
    val expiresAtMs: Long,
    val isConnected: Boolean = false
) {
    fun remainingSeconds(nowMs: Long = System.currentTimeMillis()): Long =
        ((expiresAtMs - nowMs) / 1000L).coerceAtLeast(0L)

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs >= expiresAtMs
}

/** The one paired browser. [token] lives only in its cookie, [formToken] in its pages. */
internal class CompanionSession(
    val token: String,
    val formToken: String,
    val ip: String,
    val pairedAtMs: Long,
    val pairedAtNanos: Long,
    private val idKey: ByteArray
) {
    var lastActivityMs: Long = pairedAtMs

    /** Names an addon in the page without showing its manifest URL. */
    fun addonId(manifestUrl: String): String = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(idKey, "HmacSHA256"))
        doFinal(manifestUrl.toByteArray(Charsets.UTF_8)).toHex()
    }
}

internal sealed interface PairResult {
    data class Paired(val session: CompanionSession) : PairResult
    data object Missing : PairResult
    data object Expired : PairResult
    data class Invalid(val attempt: Int, val max: Int) : PairResult
    data class LockedOut(val retryAfterSec: Long) : PairResult
}

internal sealed interface Admission {
    data class Allowed(val session: CompanionSession) : Admission
    data object NotPaired : Admission
    data object BadToken : Admission
}

private data class Throttle(val failed: Int = 0, val lockedUntilMs: Long = 0L, val lastAttemptMs: Long = 0L)

/**
 * Pairing codes and the single browser session. A code pairs once and is replaced at once.
 * This limits reuse of what was seen on the network; it cannot stop an active interceptor.
 */
internal class CompanionSessions(
    private val now: () -> Long = System::currentTimeMillis,
    private val nanos: () -> Long = System::nanoTime,
    private val random: SecureRandom = SecureRandom(),
    private val onSessionEnd: () -> Unit = {}
) {
    private val throttles = mutableMapOf<String, Throttle>()
    private var session: CompanionSession? = null
    private val _state = MutableStateFlow(CompanionSessionState(newCode(), now() + CODE_TTL_MS))
    val state: StateFlow<CompanionSessionState> = _state.asStateFlow()

    private fun newCode(): String {
        fun part() = (1..3).map { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] }.joinToString("")
        return "${part()}-${part()}"
    }

    private fun secret() = ByteArray(32).also(random::nextBytes)

    private fun rotateCode() {
        _state.value = CompanionSessionState(newCode(), now() + CODE_TTL_MS, session != null)
    }

    private fun end() {
        if (session == null) return
        session = null
        _state.value = _state.value.copy(isConnected = false)
        onSessionEnd()
    }

    private fun expired(s: CompanionSession): Boolean {
        val time = now()
        // The monotonic check keeps the cap if the TV clock moves backwards.
        return time - s.lastActivityMs >= COMPANION_IDLE_MS ||
            time - s.pairedAtMs >= COMPANION_MAX_MS ||
            (nanos() - s.pairedAtNanos) / 1_000_000L >= COMPANION_MAX_MS
    }

    private fun current(): CompanionSession? {
        session?.let { if (expired(it)) end() }
        return session
    }

    @Synchronized
    fun pair(submitted: String?, remoteIp: String?): PairResult {
        val time = now()
        prune(time)
        val ip = remoteIp.orEmpty().ifBlank { "unknown" }
        val throttle = throttles[ip] ?: Throttle()
        if (throttle.lockedUntilMs > time) {
            return PairResult.LockedOut(((throttle.lockedUntilMs - time + 999L) / 1000L).coerceAtLeast(1L))
        }
        val cleaned = submitted.orEmpty().trim().uppercase(Locale.US).replace("-", "").replace(" ", "")
        if (cleaned.isEmpty()) return PairResult.Missing
        if (time >= _state.value.expiresAtMs) return PairResult.Expired

        if (same(cleaned, _state.value.shortCode.replace("-", ""))) {
            throttles.remove(ip)
            end()
            val paired = CompanionSession(secret().toHex(), secret().toHex(), ip, time, nanos(), secret())
            session = paired
            rotateCode()
            return PairResult.Paired(paired)
        }

        val failed = throttle.failed + 1
        // Per-IP lockout only: the code on the TV stays usable for other devices.
        return if (failed >= MAX_WRONG_CODES) {
            throttles[ip] = Throttle(0, time + LOCKOUT_MS, time)
            PairResult.LockedOut(LOCKOUT_MS / 1000L)
        } else {
            throttles[ip] = Throttle(failed, 0L, time)
            PairResult.Invalid(failed, MAX_WRONG_CODES)
        }
    }

    /** The session this cookie belongs to, only from the address that paired. */
    @Synchronized
    fun authorize(cookie: String, remoteIp: String?): CompanionSession? =
        current()?.takeIf { cookie.isNotEmpty() && same(cookie, it.token) && remoteIp.orEmpty().ifBlank { "unknown" } == it.ip }

    /**
     * The gate for everything but pairing. A change needs the cookie and also the value from the page;
     * a backup request must be a POST carrying it in the header, before its upload is read.
     */
    @Synchronized
    fun admit(
        cookie: String,
        remoteIp: String?,
        isPost: Boolean,
        isBackup: Boolean,
        headerToken: String,
        fieldToken: String?
    ): Admission {
        val s = authorize(cookie, remoteIp) ?: return Admission.NotPaired
        if (isPost || isBackup) {
            val submitted = if (isBackup) headerToken else fieldToken ?: headerToken
            if (!isPost || submitted.isEmpty() || !same(submitted, s.formToken)) return Admission.BadToken
        }
        touch(s)
        return Admission.Allowed(s)
    }

    /** Restarts the idle timer, never the cap. */
    @Synchronized
    fun touch(s: CompanionSession) {
        if (current() === s) s.lastActivityMs = now()
    }

    @Synchronized
    fun isLive(s: CompanionSession): Boolean = current() === s

    @Synchronized
    fun hasActive(): Boolean = current() != null

    /** Up to the cap; the server enforces the idle limit, which not every reply can renew. */
    @Synchronized
    fun cookieMaxAgeSeconds(s: CompanionSession): Long =
        ((s.pairedAtMs + COMPANION_MAX_MS - now()) / 1000L).coerceAtLeast(0L)

    /** Unpairs the browser and shows a new code. */
    @Synchronized
    fun revoke() {
        end()
        rotateCode()
    }

    /** Drops an expired session and replaces an expired code without unpairing anyone. */
    @Synchronized
    fun tick() {
        current()
        if (now() >= _state.value.expiresAtMs) rotateCode()
    }

    private fun prune(time: Long) {
        throttles.entries.removeAll { (_, t) ->
            if (t.lockedUntilMs > 0L) time >= t.lockedUntilMs else time - t.lastAttemptMs > LOCKOUT_MS
        }
        while (throttles.size >= MAX_TRACKED_IPS) {
            val oldest = throttles.minByOrNull { it.value.lastAttemptMs }?.key ?: break
            throttles.remove(oldest)
        }
    }

    private fun same(a: String, b: String) =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
