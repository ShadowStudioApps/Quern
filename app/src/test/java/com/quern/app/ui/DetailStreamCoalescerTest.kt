package com.quern.app.ui

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailStreamCoalescerTest {

    @Test
    fun `first result publishes immediately, burst coalesces to one per window, final flushes`() = runBlocking {
        var now = 1_000L
        var latestValue = 0
        val published = mutableListOf<Int>()
        val coalescer = DetailStreamCoalescer(
            scope = this,
            windowMs = 60L,
            clockMs = { now },
            onPublish = { published += latestValue }
        )

        // First result publishes immediately with zero delay.
        latestValue = 1
        coalescer.submit()
        assertEquals(listOf(1), published)

        // Burst of 5 updates within the 60 ms window coalesces into a single publish.
        now += 10L
        latestValue = 2
        coalescer.submit()
        now += 10L
        latestValue = 3
        coalescer.submit()
        now += 10L
        latestValue = 4
        coalescer.submit()
        now += 5L
        latestValue = 5
        coalescer.submit()
        assertEquals(listOf(1), published)

        // Wait for the coalescing window to elapse -> publishes latest value (5) once.
        delay(90L)
        assertEquals(listOf(1, 5), published)

        // Another update within window followed by explicit flush -> always publishes final state.
        now += 10L
        latestValue = 6
        coalescer.submit()
        coalescer.flush()
        assertEquals(listOf(1, 5, 6), published)

        // Redundant flush with no pending update does nothing.
        coalescer.flush()
        assertEquals(listOf(1, 5, 6), published)
        coalescer.cancel()
    }
}
