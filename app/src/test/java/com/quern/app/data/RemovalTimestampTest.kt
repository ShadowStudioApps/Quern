package com.quern.app.data

import com.quern.app.data.sync.QuernSyncEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemovalTimestampTest {
    @Test
    fun usesTheClockForAnOrdinaryRow() {
        assertEquals(2_000L, QuernRepository.removalTimestamp(nowMs = 2_000L, rowUpdatedAtMs = 1_000L))
    }

    @Test
    fun removalBeatsARowStampedByAFasterClock() {
        val remoteRow = 9_000L
        val deletedAt = QuernRepository.removalTimestamp(nowMs = 2_000L, rowUpdatedAtMs = remoteRow)
        assertTrue(
            QuernSyncEngine.shouldKeepLocalItem(
                localUpdatedAt = deletedAt,
                localDeleted = true,
                remoteUpdatedAt = remoteRow,
                remoteDeleted = false
            )
        )
    }
}
