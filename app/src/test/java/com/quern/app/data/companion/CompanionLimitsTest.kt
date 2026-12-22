package com.quern.app.data.companion

import java.io.ByteArrayInputStream
import java.net.SocketTimeoutException
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class CompanionLimitsTest {
    private fun request(headers: String) =
        readCompanionRequest(Buffer().writeUtf8("GET / HTTP/1.1\r\n$headers\r\n"))

    @Test fun headerBytesAndCountAreBounded() {
        assertNotNull(request("A: b\r\n".repeat(40)))
        assertNull(request("A: b\r\n".repeat(65)))
        assertNull(request("A: ${"x".repeat(6000)}\r\n".repeat(3)))
    }

    @Test fun slowRequestHitsTheDeadlineUntilItIsLifted() {
        var now = 0L
        val timeouts = mutableListOf<Int>()
        val input = DeadlineInputStream(ByteArrayInputStream(ByteArray(8)), timeouts::add, nowNanos = { now })
        input.read()
        now = 12_000_000_000L
        input.read()
        assertEquals(listOf(10_000, 3_000), timeouts)
        now = 16_000_000_000L
        assertThrows(SocketTimeoutException::class.java) { input.read() }
        input.finish()
        assertEquals(0, input.read())
    }

    @Test fun onePeerCannotTakeEveryHandler() {
        val limiter = PeerLimiter(2)
        assertTrue(limiter.tryAcquire("a"))
        assertTrue(limiter.tryAcquire("a"))
        assertFalse(limiter.tryAcquire("a"))
        assertTrue(limiter.tryAcquire("b"))
        limiter.release("a")
        assertTrue(limiter.tryAcquire("a"))
    }
}
