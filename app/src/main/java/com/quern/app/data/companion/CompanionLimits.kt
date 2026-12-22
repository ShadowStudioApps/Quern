package com.quern.app.data.companion

import java.io.FilterInputStream
import java.io.InputStream
import java.net.SocketTimeoutException

/**
 * Bounds the whole time spent reading a request before it is authenticated. A socket timeout alone
 * restarts on every byte, so a slow sender could hold a handler forever.
 */
internal class DeadlineInputStream(
    stream: InputStream,
    private val setReadTimeout: (Int) -> Unit,
    private val budgetMs: Long = 15_000L,
    private val idleMs: Int = 10_000,
    private val nowNanos: () -> Long = System::nanoTime
) : FilterInputStream(stream) {
    private val startNanos = nowNanos()
    private var active = true

    /** Lifts the deadline, for the long body of an authenticated backup upload. */
    fun finish() {
        active = false
        setReadTimeout(idleMs)
    }

    private fun arm() {
        if (!active) return
        val left = budgetMs - (nowNanos() - startNanos) / 1_000_000L
        if (left <= 0) throw SocketTimeoutException("Request deadline exceeded")
        setReadTimeout(minOf(left, idleMs.toLong()).toInt())
    }

    override fun read(): Int {
        arm()
        return super.read()
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        arm()
        return super.read(b, off, len)
    }
}

/** Keeps one device from taking every shared handler. */
internal class PeerLimiter(private val maxPerPeer: Int) {
    private val active = HashMap<String, Int>()

    @Synchronized
    fun tryAcquire(peer: String): Boolean {
        val count = active[peer] ?: 0
        if (count >= maxPerPeer) return false
        active[peer] = count + 1
        return true
    }

    @Synchronized
    fun release(peer: String) {
        val count = active[peer] ?: return
        if (count <= 1) active.remove(peer) else active[peer] = count - 1
    }
}
