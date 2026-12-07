package com.quern.app.ui.screens

import com.quern.app.domain.model.DebridCloudItem
import com.quern.app.domain.model.DebridServiceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DebridCloudRestoreTargetTest {

    private fun cloudItem(id: String, status: String = "ready") = DebridCloudItem(
        id = id,
        name = "Item $id",
        service = DebridServiceType.REAL_DEBRID,
        status = status
    )

    @Test
    fun `empty lists return null`() {
        assertNull(
            resolveDebridCloudRestoreTarget(
                queuedItems = emptyList(),
                readyItems = emptyList(),
                hasSubscriptionStrip = true,
                itemKey = "REAL_DEBRID_1",
                fallbackIndex = 0
            )
        )
    }

    @Test
    fun `ready only without strip maps directly`() {
        val ready = listOf(cloudItem("r0"), cloudItem("r1"), cloudItem("r2"))
        val target = resolveDebridCloudRestoreTarget(
            queuedItems = emptyList(),
            readyItems = ready,
            hasSubscriptionStrip = false,
            itemKey = "REAL_DEBRID_r2",
            fallbackIndex = 0
        )
        assertEquals(DebridCloudRestoreTarget(DebridCloudSection.READY, 2, 2), target)
    }

    @Test
    fun `ready item accounts for subscription strip, queue header, queued items, and ready header`() {
        val queued = listOf(cloudItem("q0", "downloading"), cloudItem("q1", "queued"))
        val ready = listOf(cloudItem("r0"), cloudItem("r1"))
        // Layout: 0=strip, 1=queue_header, 2=q0, 3=q1, 4=ready_header, 5=r0, 6=r1
        val target = resolveDebridCloudRestoreTarget(
            queuedItems = queued,
            readyItems = ready,
            hasSubscriptionStrip = true,
            itemKey = "REAL_DEBRID_r1",
            fallbackIndex = 0
        )
        assertEquals(DebridCloudRestoreTarget(DebridCloudSection.READY, 1, 6), target)
    }

    @Test
    fun `queued item accounts for subscription strip and queue header`() {
        val queued = listOf(cloudItem("q0", "downloading"), cloudItem("q1", "queued"))
        val ready = listOf(cloudItem("r0"))
        // Layout: 0=strip, 1=queue_header, 2=q0, 3=q1, 4=ready_header, 5=r0
        val target = resolveDebridCloudRestoreTarget(
            queuedItems = queued,
            readyItems = ready,
            hasSubscriptionStrip = true,
            itemKey = "REAL_DEBRID_q1",
            fallbackIndex = 0
        )
        assertEquals(DebridCloudRestoreTarget(DebridCloudSection.QUEUED, 1, 3), target)
    }

    @Test
    fun `missing key falls back to clamped ready index with offsets`() {
        val queued = listOf(cloudItem("q0", "downloading"))
        val ready = listOf(cloudItem("r0"), cloudItem("r1"))
        // Layout: 0=queue_header, 1=q0, 2=ready_header, 3=r0, 4=r1
        val target = resolveDebridCloudRestoreTarget(
            queuedItems = queued,
            readyItems = ready,
            hasSubscriptionStrip = false,
            itemKey = "REAL_DEBRID_deleted",
            fallbackIndex = 99
        )
        assertEquals(DebridCloudRestoreTarget(DebridCloudSection.READY, 1, 4), target)
    }
}
