package com.quern.app.data.debrid

import com.quern.app.domain.model.DebridCloudItem
import com.quern.app.domain.model.DebridServiceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebridStatusHelperTest {

    @Test
    fun daysRemainingParsesIso8601AndEpochTimestamps() {
        // Fixed reference: 2026-12-01T00:00:00Z = 1796083200000L
        val nowMs = 1_796_083_200_000L

        assertEquals(15, DebridStatusHelper.daysRemaining("2026-12-16T00:00:00Z", nowMs))
        assertEquals(3, DebridStatusHelper.daysRemaining("2026-12-04T12:00:00.000000Z", nowMs))
        assertEquals(0, DebridStatusHelper.daysRemaining("2026-12-01T18:00:00Z", nowMs))
        assertEquals(-2, DebridStatusHelper.daysRemaining("2026-11-29T00:00:00Z", nowMs))

        // Epoch seconds (+10 days)
        val tenDaysLaterSec = (nowMs / 1000L) + (10L * 86_400L)
        assertEquals(10, DebridStatusHelper.daysRemaining(tenDaysLaterSec.toString(), nowMs))

        assertNull(DebridStatusHelper.daysRemaining(null, nowMs))
        assertNull(DebridStatusHelper.daysRemaining("not-a-date", nowMs))
    }

    @Test
    fun isExpiringSoonFlagsSevenDaysOrLess() {
        assertFalse(DebridStatusHelper.isExpiringSoon(null))
        assertFalse(DebridStatusHelper.isExpiringSoon(8))
        assertTrue(DebridStatusHelper.isExpiringSoon(7))
        assertTrue(DebridStatusHelper.isExpiringSoon(0))
        assertTrue(DebridStatusHelper.isExpiringSoon(-1))
    }

    @Test
    fun partitionCloudItemsSeparatesUncachedQueueFromReadyFiles() {
        val downloading = DebridCloudItem(
            id = "1",
            name = "Movie.2026.2160p",
            service = DebridServiceType.REAL_DEBRID,
            status = "downloading",
            progressPercent = 42
        )
        val queued = DebridCloudItem(
            id = "2",
            name = "Show.S01.Pack",
            service = DebridServiceType.TORBOX,
            status = "queued",
            progressPercent = 0
        )
        val ready = DebridCloudItem(
            id = "3",
            name = "Movie.2025.1080p",
            service = DebridServiceType.REAL_DEBRID,
            status = "downloaded",
            progressPercent = 100
        )

        val (uncachedQueue, readyToPlay) = DebridStatusHelper.partitionCloudItems(
            listOf(downloading, ready, queued)
        )
        assertEquals(listOf("1", "2"), uncachedQueue.map { it.id })
        assertEquals(listOf("3"), readyToPlay.map { it.id })
    }
}
