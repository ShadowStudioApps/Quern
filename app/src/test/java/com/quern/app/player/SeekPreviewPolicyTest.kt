package com.quern.app.player

import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SeekPreviewPolicyTest {

    @Test
    fun stateMachineHandlesEnterMoveClampCommitCancelAndIdle() {
        val duration = 3_600_000L // 1 hour

        // Enter preview at 10:00, step forward +10s
        val entered = SeekPreviewPolicy.enterOrMove(
            state = SeekPreviewState(),
            currentPositionMs = 600_000L,
            durationMs = duration,
            deltaMs = 10_000L,
            nowMs = 1_000L
        )
        assertTrue(entered.active)
        assertEquals(600_000L, entered.originPositionMs)
        assertEquals(610_000L, entered.previewPositionMs)

        // Move again (+30s accelerated) -> keeps original position, advances preview
        assertEquals(30_000L, SeekPreviewPolicy.computeStepMs(10_000L, repeatCount = 6))
        assertEquals(10_000L, SeekPreviewPolicy.computeStepMs(10_000L, repeatCount = 5))
        val moved = SeekPreviewPolicy.enterOrMove(
            state = entered,
            currentPositionMs = 602_000L, // live playback moved underneath
            durationMs = duration,
            deltaMs = 30_000L,
            nowMs = 2_000L
        )
        assertEquals(600_000L, moved.originPositionMs)
        assertEquals(640_000L, moved.previewPositionMs)

        // Clamps to [0, duration]
        val clampedHigh = SeekPreviewPolicy.enterOrMove(moved, 602_000L, duration, 10_000_000L, 3_000L)
        assertEquals(duration, clampedHigh.previewPositionMs)
        val clampedLow = SeekPreviewPolicy.enterOrMove(moved, 602_000L, duration, -10_000_000L, 4_000L)
        assertEquals(0L, clampedLow.previewPositionMs)

        // OK commits once and exits preview mode; second commit is a no-op
        val committed = SeekPreviewPolicy.commit(moved)
        assertFalse(committed.nextState.active)
        assertEquals(640_000L, committed.seekTargetMs)
        val secondCommit = SeekPreviewPolicy.commit(committed.nextState)
        assertNull(secondCommit.seekTargetMs)

        // BACK / source change cancels with no seek
        val cancelled = SeekPreviewPolicy.cancel(moved)
        assertFalse(cancelled.active)

        // 10 s idle expires
        assertFalse(SeekPreviewPolicy.isIdleExpired(moved, nowMs = 11_999L))
        assertTrue(SeekPreviewPolicy.isIdleExpired(moved, nowMs = 12_000L))

        // Unknown duration (live / 0) never enters preview
        assertFalse(SeekPreviewPolicy.canUsePreview(0L))
        val liveAttempt = SeekPreviewPolicy.enterOrMove(SeekPreviewState(), 5_000L, 0L, 10_000L, 1_000L)
        assertFalse(liveAttempt.active)

        // Phone touch drag back to origin seeks nowhere on release
        val dragged = SeekPreviewPolicy.onTouchDrag(SeekPreviewState(), 600_000L, 900_000L, duration, 1_000L)
        val draggedBack = SeekPreviewPolicy.onTouchDrag(dragged, 601_000L, 600_500L, duration, 2_000L)
        val releaseAtOrigin = SeekPreviewPolicy.onTouchRelease(draggedBack)
        assertFalse(releaseAtOrigin.nextState.active)
        assertNull(releaseAtOrigin.seekTargetMs)

        val releaseElsewhere = SeekPreviewPolicy.onTouchRelease(dragged)
        assertFalse(releaseElsewhere.nextState.active)
        assertEquals(900_000L, releaseElsewhere.seekTargetMs)
    }

    @Test
    fun rtlKeyMirroringReversesForwardAndBackward() {
        assertEquals(1, SeekPreviewPolicy.resolveDirection(isRightKey = true, isRtl = false))
        assertEquals(-1, SeekPreviewPolicy.resolveDirection(isRightKey = false, isRtl = false))
        assertEquals(-1, SeekPreviewPolicy.resolveDirection(isRightKey = true, isRtl = true))
        assertEquals(1, SeekPreviewPolicy.resolveDirection(isRightKey = false, isRtl = true))
    }

    @Test
    fun cacheKeyRoundingAndLruCapWorkCorrectly() {
        // Rounding to nearest 10 s step
        assertEquals(0L, SeekPreviewPolicy.cacheKeyForPosition(4_999L, 10_000L))
        assertEquals(10_000L, SeekPreviewPolicy.cacheKeyForPosition(5_000L, 10_000L))
        assertEquals(20_000L, SeekPreviewPolicy.cacheKeyForPosition(24_000L, 10_000L))
        assertEquals(30_000L, SeekPreviewPolicy.cacheKeyForPosition(25_000L, 10_000L))

        // LRU cap of 30 entries with access-order promotion
        val lru = SeekThumbnailLru<String>(maxEntries = 30)
        for (i in 0 until 30) {
            lru.put(i * 10_000L, "frame_$i")
        }
        assertEquals(30, lru.size())
        // Touch entry 0 so it becomes most-recently-used; entry 1 should be evicted next
        assertEquals("frame_0", lru.get(0L))
        lru.put(300_000L, "frame_30")
        assertEquals(30, lru.size())
        assertEquals("frame_0", lru.get(0L))
        assertNull(lru.get(10_000L))
        assertEquals("frame_30", lru.get(300_000L))
    }

    @Test
    fun trickplayTileIndexAndCropMathAreExact() {
        // 10x10 tiles per sheet (100 tiles/sheet), 320x180 each, 10s interval, 250 thumbnails
        val spec = TrickplaySpec(
            width = 320,
            height = 180,
            tileWidth = 10,
            tileHeight = 10,
            intervalMs = 10_000L,
            thumbnailCount = 250
        )

        // Position 0 -> sheet 0, row 0, col 0
        assertEquals(
            TrickplayTileCrop(sheetIndex = 0, srcLeft = 0, srcTop = 0, srcWidth = 320, srcHeight = 180),
            SeekPreviewPolicy.resolveTrickplayTile(spec, 0L)
        )

        // Position 125s -> frame 12 -> sheet 0, row 1, col 2 -> (640, 180)
        assertEquals(
            TrickplayTileCrop(sheetIndex = 0, srcLeft = 640, srcTop = 180, srcWidth = 320, srcHeight = 180),
            SeekPreviewPolicy.resolveTrickplayTile(spec, 125_000L)
        )

        // Position 1,230s -> frame 123 -> sheet 1, index 23 -> row 2, col 3 -> (960, 360)
        assertEquals(
            TrickplayTileCrop(sheetIndex = 1, srcLeft = 960, srcTop = 360, srcWidth = 320, srcHeight = 180),
            SeekPreviewPolicy.resolveTrickplayTile(spec, 1_230_000L)
        )

        // Past end clamps to last thumbnail (249 -> sheet 2, index 49 -> row 4, col 9)
        assertEquals(
            TrickplayTileCrop(sheetIndex = 2, srcLeft = 2880, srcTop = 720, srcWidth = 320, srcHeight = 180),
            SeekPreviewPolicy.resolveTrickplayTile(spec, 9_999_000L)
        )
    }

    @Test
    fun safetyGateBlocksDisabledSettingDolbyVisionP7AndAbove4k() {
        assertTrue(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, false, 1920, 1080, "avc1.640028"))
        assertTrue(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, false, 3840, 2160, "hvc1.2.4.L153.B0"))
        assertFalse(SeekPreviewPolicy.shouldAllowDeviceExtraction(false, false, 1920, 1080, "avc1"))
        assertFalse(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, true, 1920, 1080, "avc1"))
        assertFalse(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, false, 3840, 2160, "dvhe.07.06"))
        assertFalse(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, false, 7680, 4320, "hvc1"))
    }

    @Test
    fun plexBifIndexParserFindsFrameByteRange() {
        // Minimal valid BIF header + 2 frames + sentinel
        val buf = ByteBuffer.allocate(64 + 3 * 8).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0D, 0x0A, 0x1A, 0x0A))
        buf.putInt(8, 0) // version
        buf.putInt(12, 2) // 2 images
        buf.putInt(16, 10_000) // 10s timestamp multiplier
        buf.putInt(64, 0); buf.putInt(68, 1000) // frame 0 at 0s -> offset 1000
        buf.putInt(72, 1); buf.putInt(76, 3500) // frame 1 at 10s -> offset 3500
        buf.putInt(80, -1); buf.putInt(84, 6200) // end sentinel -> length 2700

        val range0 = SeekPreviewPolicy.parseBifFrameRange(buf.array(), 5_000L)
        assertNotNull(range0)
        assertEquals(1000L, range0!!.offsetBytes)
        assertEquals(2500, range0.lengthBytes)

        val range1 = SeekPreviewPolicy.parseBifFrameRange(buf.array(), 15_000L)
        assertNotNull(range1)
        assertEquals(3500L, range1!!.offsetBytes)
        assertEquals(2700, range1.lengthBytes)
    }

    @Test
    fun rootKeyRouterHandlesOkBackAndScrubWhenPreviewActiveRegardlessOfFocus() {
        // Preview active: OK commits, BACK cancels, LEFT/RIGHT scrub (mirrored in RTL)
        assertEquals(
            SeekPreviewRootKeyAction.COMMIT,
            SeekPreviewPolicy.resolveRootKeyAction(
                previewActive = true, isOkKey = true, isBackKey = false,
                isLeftKey = false, isRightKey = false, isRtl = false
            )
        )
        assertEquals(
            SeekPreviewRootKeyAction.CANCEL,
            SeekPreviewPolicy.resolveRootKeyAction(
                previewActive = true, isOkKey = false, isBackKey = true,
                isLeftKey = false, isRightKey = false, isRtl = false
            )
        )
        assertEquals(
            SeekPreviewRootKeyAction.SCRUB_FORWARD,
            SeekPreviewPolicy.resolveRootKeyAction(
                previewActive = true, isOkKey = false, isBackKey = false,
                isLeftKey = false, isRightKey = true, isRtl = false
            )
        )
        assertEquals(
            SeekPreviewRootKeyAction.SCRUB_BACKWARD,
            SeekPreviewPolicy.resolveRootKeyAction(
                previewActive = true, isOkKey = false, isBackKey = false,
                isLeftKey = false, isRightKey = true, isRtl = true
            )
        )
        // Preview inactive: OK passes through for normal play/pause or focused button click
        assertEquals(
            SeekPreviewRootKeyAction.PASS_THROUGH,
            SeekPreviewPolicy.resolveRootKeyAction(
                previewActive = false, isOkKey = true, isBackKey = false,
                isLeftKey = false, isRightKey = false, isRtl = false
            )
        )
    }

    @Test
    fun blockingExtractorTimesOutAt2sDisablesStreamAndNeverBlocksSecondCall() = runBlocking {
        val stream = StreamSource(
            id = "test_stream",
            title = "1080p",
            providerName = "Test",
            origin = SourceOrigin.ADDON,
            url = "https://example.com/video.mkv"
        )
        val provider = SeekPreviewThumbnailProvider(
            stream = stream,
            httpClient = OkHttpClient(),
            extractionTimeoutMs = SeekPreviewPolicy.EXTRACTION_TIMEOUT_MS,
            customDeviceExtractor = { _ ->
                // Simulate a stuck native blocking call (5 seconds)
                Thread.sleep(5_000L)
                null
            }
        )
        try {
            val t0 = System.currentTimeMillis()
            val first = provider.loadThumbnail(
                positionMs = 30_000L,
                stepMs = 10_000L,
                settingEnabled = true,
                videoWidth = 1920,
                videoHeight = 1080,
                codecString = "avc1"
            )
            val firstElapsedMs = System.currentTimeMillis() - t0
            assertNull(first)
            assertTrue("Expected timeout around 2s, was ${firstElapsedMs}ms", firstElapsedMs in 1_800L..3_200L)
            assertTrue("Stream must be disabled after timeout", provider.disabledForStream)

            // Second call returns null immediately without waiting for the stuck thread
            val t1 = System.currentTimeMillis()
            val second = provider.loadThumbnail(
                positionMs = 40_000L,
                stepMs = 10_000L,
                settingEnabled = true,
                videoWidth = 1920,
                videoHeight = 1080,
                codecString = "avc1"
            )
            val secondElapsedMs = System.currentTimeMillis() - t1
            assertNull(second)
            assertTrue("Second call must not block, took ${secondElapsedMs}ms", secondElapsedMs < 200L)
        } finally {
            provider.close()
        }
    }

    @Test
    fun closedHttpRangeDataSourceReturnsMinusOneImmediately() {
        val ds = HttpRangeMediaDataSource(
            url = "https://example.com/video.mkv",
            headers = emptyMap(),
            httpClient = OkHttpClient()
        )
        ds.close()
        assertTrue(ds.isClosed)
        assertEquals(-1L, ds.getSize())
        assertEquals(-1, ds.readAt(0L, ByteArray(16), 0, 16))
    }
}
