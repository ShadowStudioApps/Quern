package com.quern.app.player

import android.graphics.Bitmap
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
    fun safetyGateAllowsDv7And8AndBlocksDv5DisabledAndAbove4k() {
        assertTrue(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, false, 1920, 1080, "avc1.640028"))
        assertTrue(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, false, 3840, 2160, "hvc1.2.4.L153.B0"))
        // Dolby Vision profiles 7 and 8 have an HEVC base layer -> allowed via software HEVC decoder
        assertTrue(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, false, 3840, 2160, "dvhe.07.06"))
        assertTrue(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, false, 3840, 2160, "dvhe.08.06"))
        assertTrue(SeekPreviewPolicy.isDolbyVisionHevcCompatible(mime = "video/dolby-vision", codecString = "dvhe.07.06"))
        assertTrue(SeekPreviewPolicy.isDolbyVisionHevcCompatible(mime = null, codecString = "dvh1.08.09"))
        assertFalse(SeekPreviewPolicy.isDolbyVisionHevcCompatible(mime = "video/dolby-vision", codecString = "dvhe.05.06"))
        // Dolby Vision profile 5 uses IPTPQc2 -> blocked
        assertFalse(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, false, 3840, 2160, "dvhe.05.06"))
        assertFalse(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, false, 3840, 2160, "dvh1.05.06"))
        assertTrue(SeekPreviewPolicy.isDolbyVisionProfile5("dvhe.05.06"))
        // Disabled setting, disabled stream, or above 4K -> blocked
        assertFalse(SeekPreviewPolicy.shouldAllowDeviceExtraction(false, false, 1920, 1080, "avc1"))
        assertFalse(SeekPreviewPolicy.shouldAllowDeviceExtraction(true, true, 1920, 1080, "avc1"))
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

    private fun fakeBitmap(): Bitmap {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val unsafeField = unsafeClass.getDeclaredField("theUnsafe")
        unsafeField.isAccessible = true
        val unsafe = unsafeField.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        return allocateInstance.invoke(unsafe, Bitmap::class.java) as Bitmap
    }

    private fun testStream(url: String = "https://example.com/video.mkv") = StreamSource(
        id = "test_stream",
        title = "1080p",
        providerName = "Test",
        origin = SourceOrigin.ADDON,
        url = url
    )

    @Test
    fun failureTrackerAllowsSingleFailureResetsOnSuccessAndDisablesAfterThreeOrFatalHttp() {
        val tracker = SeekPreviewFailureTracker(maxConsecutiveFailures = 3)
        assertFalse(tracker.disabledForStream)
        assertEquals(0, tracker.consecutiveFailures)

        // 1st and 2nd failures do NOT disable the stream
        assertFalse(tracker.recordFailure())
        assertEquals(1, tracker.consecutiveFailures)
        assertFalse(tracker.disabledForStream)

        assertFalse(tracker.recordFailure())
        assertEquals(2, tracker.consecutiveFailures)
        assertFalse(tracker.disabledForStream)

        // 1 success resets consecutive failures back to 0
        tracker.recordSuccess()
        assertEquals(0, tracker.consecutiveFailures)
        assertFalse(tracker.disabledForStream)

        // 3 consecutive failures disable the stream
        assertFalse(tracker.recordFailure())
        assertFalse(tracker.recordFailure())
        assertTrue(tracker.recordFailure())
        assertTrue(tracker.disabledForStream)

        // Immediate disable (e.g. HTTP 429/503 or unsupported codec)
        val rateLimited = SeekPreviewFailureTracker()
        rateLimited.disableImmediately()
        assertTrue(rateLimited.disabledForStream)
    }

    @Test
    fun bufferGateAndSoftwareCodecNameChecksWorkCorrectly() {
        // Paused always allows network reads even with 0 ms buffered ahead
        assertTrue(SeekPreviewPolicy.shouldAllowNetworkRead(isPlaying = false, bufferedAheadMs = 0L))
        // Playing requires at least 10 s buffered ahead
        assertFalse(SeekPreviewPolicy.shouldAllowNetworkRead(isPlaying = true, bufferedAheadMs = 9_999L))
        assertTrue(SeekPreviewPolicy.shouldAllowNetworkRead(isPlaying = true, bufferedAheadMs = 10_000L))
        assertTrue(SeekPreviewPolicy.shouldAllowNetworkRead(isPlaying = true, bufferedAheadMs = 25_000L))

        // Software codec name matching (API < 29 fallback)
        assertTrue(SeekPreviewPolicy.isSoftwareOnlyCodecName("c2.android.hevc.decoder"))
        assertTrue(SeekPreviewPolicy.isSoftwareOnlyCodecName("OMX.google.h264.decoder"))
        assertFalse(SeekPreviewPolicy.isSoftwareOnlyCodecName("c2.mtk.hevc.decoder"))
        assertFalse(SeekPreviewPolicy.isSoftwareOnlyCodecName("c2.mtk.dvhe.sth.decoder"))
    }

    @Test
    fun providerContinuesAfterOneTimeoutAndDisablesOnlyAfterThreeConsecutiveFailures() = runBlocking {
        val calls = AtomicInteger(0)
        val provider = SeekPreviewThumbnailProvider(
            stream = testStream(),
            httpClient = OkHttpClient(),
            firstTimeoutMs = 200L,
            subsequentTimeoutMs = 200L,
            customDeviceExtractor = { _ ->
                calls.incrementAndGet()
                Thread.sleep(350L)
                null
            }
        )
        try {
            // 1st failure: times out, returns null, stream stays enabled
            val r1 = provider.loadThumbnail(10_000L, 10_000L, true, 1920, 1080, "avc1")
            assertNull(r1)
            assertFalse("Stream must NOT disable after 1 timeout", provider.disabledForStream)
            assertEquals(1, provider.consecutiveFailures)

            // Wait briefly for worker thread to finish the simulated 350ms sleep
            Thread.sleep(220L)

            // 2nd failure: stream still enabled
            val r2 = provider.loadThumbnail(20_000L, 10_000L, true, 1920, 1080, "avc1")
            assertNull(r2)
            assertFalse("Stream must NOT disable after 2 failures", provider.disabledForStream)
            assertEquals(2, provider.consecutiveFailures)

            Thread.sleep(220L)

            // 3rd consecutive failure: disables stream
            val r3 = provider.loadThumbnail(30_000L, 10_000L, true, 1920, 1080, "avc1")
            assertNull(r3)
            assertTrue("Stream must disable after 3 consecutive failures", provider.disabledForStream)

            // 4th call returns null immediately without touching the extractor
            val callsBeforeFourth = calls.get()
            val t0 = System.currentTimeMillis()
            val r4 = provider.loadThumbnail(40_000L, 10_000L, true, 1920, 1080, "avc1")
            val elapsed = System.currentTimeMillis() - t0
            assertNull(r4)
            assertTrue("Disabled stream must return immediately, took ${elapsed}ms", elapsed < 100L)
            assertEquals(callsBeforeFourth, calls.get())
        } finally {
            provider.close()
        }
    }

    @Test
    fun newestPositionWinsAndIntermediatePositionsAreSkipped() {
        val firstStarted = CountDownLatch(1)
        val allowFirstToFinish = CountDownLatch(1)
        val lastFinished = CountDownLatch(1)
        val extractedPositions = CopyOnWriteArrayList<Long>()
        val bitmaps = mapOf(
            10_000L to fakeBitmap(),
            20_000L to fakeBitmap(),
            30_000L to fakeBitmap()
        )
        val provider = SeekPreviewThumbnailProvider(
            stream = testStream(),
            httpClient = OkHttpClient(),
            firstTimeoutMs = 2_000L,
            subsequentTimeoutMs = 2_000L,
            customDeviceExtractor = { pos ->
                extractedPositions.add(pos)
                if (pos == 10_000L) {
                    firstStarted.countDown()
                    allowFirstToFinish.await(2, TimeUnit.SECONDS)
                }
                val bmp = bitmaps[pos]
                if (pos == 30_000L) {
                    lastFinished.countDown()
                }
                bmp
            }
        )
        try {
            // Start extraction at 10s
            provider.requestPosition(10_000L, 10_000L, 600_000L, 0, true, 1920, 1080, "avc1", true)
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS))

            // While 10s is running, scrub to 20s and immediately to 30s
            provider.requestPosition(20_000L, 10_000L, 600_000L, 0, true, 1920, 1080, "avc1", true)
            provider.requestPosition(30_000L, 10_000L, 600_000L, 0, true, 1920, 1080, "avc1", true)

            // Let 10s finish -> worker should jump straight to 30s and skip 20s
            allowFirstToFinish.countDown()
            assertTrue("Worker must automatically process newest position 30s", lastFinished.await(2, TimeUnit.SECONDS))
            // Give worker a moment to write cache
            Thread.sleep(80L)

            assertEquals(listOf(10_000L, 30_000L), extractedPositions.toList())
            assertSame(bitmaps[10_000L], provider.getCached(10_000L, 10_000L))
            assertNull(provider.getCached(20_000L, 10_000L))
            assertSame(bitmaps[30_000L], provider.getCached(30_000L, 10_000L))
        } finally {
            provider.close()
        }
    }

    @Test
    fun lateFinishedPictureStillLandsInCacheAfterCallerTimeout() = runBlocking {
        val lateBitmap = fakeBitmap()
        val finishLatch = CountDownLatch(1)
        val provider = SeekPreviewThumbnailProvider(
            stream = testStream(),
            httpClient = OkHttpClient(),
            firstTimeoutMs = 1_500L,
            subsequentTimeoutMs = 1_500L,
            customDeviceExtractor = { _ ->
                Thread.sleep(300L)
                finishLatch.countDown()
                lateBitmap
            }
        )
        try {
            // Caller cancels after 80 ms (simulating the user moving to another position before decode finishes)
            val immediate = kotlinx.coroutines.withTimeoutOrNull(80L) {
                provider.loadThumbnail(50_000L, 10_000L, true, 1920, 1080, "avc1")
            }
            assertNull(immediate)

            // Wait for background worker to finish at ~300ms
            assertTrue(finishLatch.await(2, TimeUnit.SECONDS))
            Thread.sleep(80L)

            // Late finished bitmap must still be cached and available immediately
            assertSame(lateBitmap, provider.getCached(50_000L, 10_000L))
        } finally {
            provider.close()
        }
    }

    @Test
    fun blockCacheEnforcesMaxBytesEvictsLruAndPlansCoalescedRanges() {
        val cache = SeekByteBlockCache(blockSizeBytes = 1024, maxTotalBytes = 4096)
        for (i in 0L..4L) {
            cache.putBlock(i, ByteArray(1024) { i.toByte() })
        }
        // Cap is 4096 bytes -> 4 blocks max; block 0 evicted
        assertEquals(4, cache.cachedBlockCount())
        assertEquals(4096L, cache.cachedTotalBytes())
        assertNull(cache.getBlock(0L))
        assertNotNull(cache.getBlock(1L)) // Touch block 1 so block 2 becomes eldest

        cache.putBlock(5L, ByteArray(1024) { 5 })
        assertEquals(4, cache.cachedBlockCount())
        assertNotNull(cache.getBlock(1L))
        assertNull(cache.getBlock(2L))
        assertNotNull(cache.getBlock(5L))

        // Range planning: aligns to 1 MB blocks, coalesces multi-block reads, clamps to maxFetchBytes & fileSize
        val mbCache = SeekByteBlockCache() // 1 MB blocks, 8 MB cap
        val singleBlock = mbCache.planRangeFetch(position = 123_456L, requestedSize = 65_536, fileSize = 50_000_000L)
        assertEquals(0L..1_048_575L, singleBlock)

        val multiBlock = mbCache.planRangeFetch(position = 1_500_000L, requestedSize = 2_200_000, fileSize = 50_000_000L)
        assertEquals(1_048_576L..4_194_303L, multiBlock) // blocks 1..3 (3 MB)

        val capped = mbCache.planRangeFetch(position = 0L, requestedSize = 10_000_000, fileSize = 50_000_000L)
        assertEquals(0L..4_194_303L, capped) // capped at 4 MB

        val clampedToFile = mbCache.planRangeFetch(position = 2_000_000L, requestedSize = 2_000_000, fileSize = 2_500_000L)
        assertEquals(1_048_576L..2_499_999L, clampedToFile)
    }

    @Test
    fun httpRangeDataSourceReusesCachedBlocksAndStopsOnHttp200WithoutReadingBody() {
        val fileBytes = ByteArray(8192) { (it and 0xFF).toByte() }
        val httpCallCount = AtomicInteger(0)
        val rangeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                httpCallCount.incrementAndGet()
                val rangeHeader = chain.request().header("Range") ?: ""
                val m = Regex("bytes=(\\d+)-(\\d+)").find(rangeHeader)
                val start = m!!.groupValues[1].toInt()
                val end = minOf(m.groupValues[2].toInt(), fileBytes.size - 1)
                val slice = fileBytes.copyOfRange(start, end + 1)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes $start-$end/${fileBytes.size}")
                    .body(slice.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val ds = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/movie.mkv",
            headers = mapOf("X-Custom" to "val"),
            httpClient = rangeClient,
            blockCache = SeekByteBlockCache(blockSizeBytes = 2048, maxTotalBytes = 8192)
        )
        try {
            val out = ByteArray(512)
            assertEquals(512, ds.readAt(100L, out, 0, 512))
            assertEquals(1, httpCallCount.get())
            assertEquals(8192L, ds.getSize()) // Learned from first response, no separate probe

            // Second read inside the same 2048-byte block hits cache -> 0 extra HTTP requests
            val out2 = ByteArray(256)
            assertEquals(256, ds.readAt(1500L, out2, 0, 256))
            assertEquals(1, httpCallCount.get())
            assertEquals((1500 and 0xFF).toByte(), out2[0])
        } finally {
            ds.close()
        }

        // Server ignoring Range (HTTP 200) -> stop immediately without reading body
        val bodyWasRead = AtomicBoolean(false)
        val nonRangeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val trackingSource = object : okio.Source {
                    override fun read(sink: okio.Buffer, byteCount: Long): Long {
                        bodyWasRead.set(true)
                        return -1L
                    }
                    override fun timeout() = okio.Timeout.NONE
                    override fun close() = Unit
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(object : okhttp3.ResponseBody() {
                        override fun contentType() = "application/octet-stream".toMediaType()
                        override fun contentLength() = 100_000_000L
                        override fun source(): okio.BufferedSource = trackingSource.buffer()
                    })
                    .build()
            })
            .build()

        val ds200 = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/no-range.mkv",
            headers = emptyMap(),
            httpClient = nonRangeClient
        )
        try {
            val res = ds200.readAt(0L, ByteArray(64), 0, 64)
            assertEquals(-1, res)
            assertTrue("HTTP 200 must mark rangeUnsupported", ds200.rangeUnsupported)
            assertFalse("HTTP 200 response body must never be read", bodyWasRead.get())
        } finally {
            ds200.close()
        }
    }

    @Test
    fun httpRangeDataSourceReusesRedirectStripsCrossHostHeadersAndReResolvesOnceOn403() {
        val seenRequests = CopyOnWriteArrayList<Pair<String, String?>>()
        val expireOnce = AtomicBoolean(true)
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                seenRequests.add(url to req.header("X-Addon-Secret"))
                when {
                    url.startsWith("https://origin.example.com/") -> {
                        // Simulate OkHttp following a 302 redirect from origin -> cdn1 (or cdn2 after expiry)
                        val target = if (expireOnce.get()) {
                            "https://cdn1.example.net/file.mkv"
                        } else {
                            "https://cdn2.example.net/file.mkv"
                        }
                        val payload = ByteArray(1024) { 42 }
                        Response.Builder()
                            .request(req.newBuilder().url(target).build())
                            .protocol(Protocol.HTTP_1_1)
                            .code(206)
                            .message("Partial Content")
                            .header("Content-Range", "bytes 0-1023/4096")
                            .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                            .build()
                    }
                    url == "https://cdn1.example.net/file.mkv" -> {
                        expireOnce.set(false)
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(403)
                            .message("Forbidden")
                            .body(ByteArray(0).toResponseBody(null))
                            .build()
                    }
                    else -> {
                        val payload = ByteArray(1024) { 42 }
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(206)
                            .message("Partial Content")
                            .header("Content-Range", "bytes 1024-2047/4096")
                            .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                            .build()
                    }
                }
            })
            .build()

        val ds = HttpRangeMediaDataSource(
            originalUrl = "https://origin.example.com/resolve",
            headers = mapOf("X-Addon-Secret" to "topsecret"),
            httpClient = client,
            blockCache = SeekByteBlockCache(blockSizeBytes = 1024, maxTotalBytes = 4096)
        )
        try {
            // 1st read resolves redirect to cdn1 and caches resolvedUrl
            assertEquals(16, ds.readAt(0L, ByteArray(16), 0, 16))
            assertEquals("https://cdn1.example.net/file.mkv", ds.resolvedUrl)

            // 2nd read (different block) hits cdn1 directly -> gets 403 -> re-resolves via origin to cdn2
            assertEquals(16, ds.readAt(1024L, ByteArray(16), 0, 16))
            assertEquals("https://cdn2.example.net/file.mkv", ds.resolvedUrl)

            // Verify custom header was sent to origin.example.com, NEVER to cdn1/cdn2
            val cdnRequestsWithHeader = seenRequests.filter { (url, hdr) ->
                url.contains("cdn") && hdr != null
            }
            assertTrue("Custom addon headers must never be sent to redirected host", cdnRequestsWithHeader.isEmpty())
        } finally {
            ds.close()
        }
    }

    @Test
    fun planeSamplerHandles8BitStridesCropAnd10BitP010ToneMapping() {
        // 1) 8-bit 4:2:0 semi-planar with extra rowStride padding and non-zero crop (left=4, top=2)
        val fullW = 20
        val fullH = 12
        val yStride = 24 // 4 bytes padding per row
        val uvStride = 24 // semi-planar pixelStride = 2
        val yBytes = ByteArray(yStride * fullH) { 16 } // black outside crop
        val uvBytes = ByteArray(uvStride * (fullH / 2)) { 128.toByte() } // neutral chroma

        // Paint crop region (x in 4..19, y in 2..9 -> 16x8) bright white (Y=235, U=128, V=128)
        for (y in 2 until 10) {
            for (x in 4 until 20) {
                yBytes[y * yStride + x] = 235.toByte()
            }
        }
        val (dims8, argb8) = SeekPreviewImageConverter.sampleYuv420ToArgb(
            yPlane = PlaneData(yBytes, rowStride = yStride, pixelStride = 1),
            uPlane = PlaneData(uvBytes, rowStride = uvStride, pixelStride = 2),
            vPlane = PlaneData(uvBytes.copyOfRange(1, uvBytes.size), rowStride = uvStride, pixelStride = 2),
            cropLeft = 4,
            cropTop = 2,
            cropWidth = 16,
            cropHeight = 8,
            is10BitP010 = false,
            matrix = ColorMatrixKind.BT709,
            fullRange = false,
            transfer = ColorTransferKind.SDR
        )
        assertEquals(16, dims8.outWidth)
        assertEquals(8, dims8.outHeight)
        // Every pixel inside the cropped white region should be near 255 white (not black padding)
        for (px in argb8) {
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            assertTrue("Expected bright white pixel from crop, got ($r,$g,$b)", r >= 245 && g >= 245 && b >= 245)
        }

        // Aspect ratio preservation for 4K downsampling to <= 320x180
        val dims4k = SeekPreviewImageConverter.computeTargetDimensions(3840, 1600)
        assertEquals(320, dims4k.outWidth)
        assertEquals(133, dims4k.outHeight)

        // 2) 10-bit P010 (BT.2020 + PQ and HLG): 10-bit value stored in top 10 bits (value << 6, little-endian)
        fun writeP010(buf: ByteArray, offset: Int, sample10Bit: Int) {
            val word = (sample10Bit.coerceIn(0, 1023) shl 6)
            buf[offset] = (word and 0xFF).toByte()
            buf[offset + 1] = ((word ushr 8) and 0xFF).toByte()
        }

        val w10 = 8
        val h10 = 4
        val yStride10 = w10 * 2 + 4 // extra stride bytes
        val uvStride10 = (w10 / 2) * 4 + 4
        val y10 = ByteArray(yStride10 * h10)
        val u10 = ByteArray(uvStride10 * (h10 / 2))
        val v10 = ByteArray(uvStride10 * (h10 / 2))
        for (y in 0 until h10) {
            for (x in 0 until w10) {
                // Left half: black (64), Right half: bright HDR (700 in limited 10-bit PQ)
                val yVal = if (x < w10 / 2) 64 else 700
                writeP010(y10, y * yStride10 + x * 2, yVal)
            }
        }
        for (cy in 0 until h10 / 2) {
            for (cx in 0 until w10 / 2) {
                writeP010(u10, cy * uvStride10 + cx * 4, 512)
                writeP010(v10, cy * uvStride10 + cx * 4, 512)
            }
        }

        val (_, pqPixels) = SeekPreviewImageConverter.sampleYuv420ToArgb(
            yPlane = PlaneData(y10, rowStride = yStride10, pixelStride = 2),
            uPlane = PlaneData(u10, rowStride = uvStride10, pixelStride = 4),
            vPlane = PlaneData(v10, rowStride = uvStride10, pixelStride = 4),
            cropLeft = 0, cropTop = 0, cropWidth = w10, cropHeight = h10,
            is10BitP010 = true,
            matrix = ColorMatrixKind.BT2020,
            fullRange = false,
            transfer = ColorTransferKind.PQ
        )
        val pqDark = (pqPixels[0] shr 16) and 0xFF
        val pqBright = (pqPixels[w10 - 1] shr 16) and 0xFF
        assertTrue("PQ black should be dark, was $pqDark", pqDark <= 10)
        assertTrue("PQ bright HDR should tone-map brightly (not grey/zero), was $pqBright", pqBright >= 180)

        val (_, hlgPixels) = SeekPreviewImageConverter.sampleYuv420ToArgb(
            yPlane = PlaneData(y10, rowStride = yStride10, pixelStride = 2),
            uPlane = PlaneData(u10, rowStride = uvStride10, pixelStride = 4),
            vPlane = PlaneData(v10, rowStride = uvStride10, pixelStride = 4),
            cropLeft = 0, cropTop = 0, cropWidth = w10, cropHeight = h10,
            is10BitP010 = true,
            matrix = ColorMatrixKind.BT2020,
            fullRange = false,
            transfer = ColorTransferKind.HLG
        )
        val hlgDark = (hlgPixels[0] shr 16) and 0xFF
        val hlgBright = (hlgPixels[w10 - 1] shr 16) and 0xFF
        assertTrue("HLG black should be dark, was $hlgDark", hlgDark <= 10)
        assertTrue("HLG bright HDR should tone-map brightly, was $hlgBright", hlgBright >= 160)
    }

    @Test
    fun decoderSelectionHandles8Bit10Bit4kDv578AndInstanceLimits() {
        val swHevc8BitOnly = DecoderCandidateInfo(
            name = "c2.android.hevc.decoder",
            isSoftware = true,
            supportedProfiles = setOf(SeekPreviewPolicy.PROFILE_HEVC_MAIN),
            maxSupportedInstances = 16,
            supportsP010 = false
        )
        val hwHevcOneInstance = DecoderCandidateInfo(
            name = "c2.vendor.hevc.single",
            isSoftware = false,
            supportedProfiles = setOf(SeekPreviewPolicy.PROFILE_HEVC_MAIN, SeekPreviewPolicy.PROFILE_HEVC_MAIN_10),
            maxSupportedInstances = 1,
            supportsP010 = true
        )
        val hwHevcTwoInstances = DecoderCandidateInfo(
            name = "c2.mtk.hevc.decoder",
            isSoftware = false,
            supportedProfiles = setOf(SeekPreviewPolicy.PROFILE_HEVC_MAIN, SeekPreviewPolicy.PROFILE_HEVC_MAIN_10),
            maxSupportedInstances = 2,
            supportsP010 = true
        )
        val hwHevcThreeInstances = DecoderCandidateInfo(
            name = "c2.mtk.hevc.multi",
            isSoftware = false,
            supportedProfiles = setOf(SeekPreviewPolicy.PROFILE_HEVC_MAIN, SeekPreviewPolicy.PROFILE_HEVC_MAIN_10),
            maxSupportedInstances = 3,
            supportsP010 = true
        )
        val allCodecs = listOf(swHevc8BitOnly, hwHevcOneInstance, hwHevcTwoInstances, hwHevcThreeInstances)

        // 1) 8-bit 4K HEVC: software comes FIRST (size limit is not a reason to skip software)
        val spec8 = SeekPreviewPolicy.resolveVideoSpec("video/hevc", SeekPreviewPolicy.PROFILE_HEVC_MAIN, "hvc1.1.6.L150", null)
        assertEquals(8, spec8.requiredBitDepth)
        val picks8 = SeekPreviewPolicy.selectDecoderCandidates(spec8, allCodecs, playerDecoderName = "c2.mtk.hevc.decoder", hardwarePreviewsDisabled = false)
        assertEquals("c2.android.hevc.decoder", picks8.first().name)
        assertTrue(picks8.first().isSoftware)

        // 2) 10-bit HEVC / HDR10: 8-bit-only SW skipped; 1-instance HW skipped; same-as-player 2-instance HW skipped; 3-instance HW picked!
        val spec10 = SeekPreviewPolicy.resolveVideoSpec("video/hevc", SeekPreviewPolicy.PROFILE_HEVC_MAIN_10, "hvc1.2.4.L153", SeekPreviewPolicy.COLOR_TRANSFER_ST2084)
        assertEquals(10, spec10.requiredBitDepth)
        val picks10 = SeekPreviewPolicy.selectDecoderCandidates(spec10, allCodecs, playerDecoderName = "c2.mtk.hevc.decoder", hardwarePreviewsDisabled = false)
        assertEquals(listOf("c2.mtk.hevc.multi"), picks10.map { it.name })
        assertFalse(picks10.first().isSoftware)
        assertTrue(picks10.first().supportsP010)

        // When player uses a DIFFERENT decoder (e.g. DV decoder), 2-instance HEVC HW IS eligible too
        val picks10DiffPlayer = SeekPreviewPolicy.selectDecoderCandidates(spec10, allCodecs, playerDecoderName = "c2.mtk.dvhe.sth.decoder", hardwarePreviewsDisabled = false)
        assertEquals(listOf("c2.mtk.hevc.multi", "c2.mtk.hevc.decoder"), picks10DiffPlayer.map { it.name })

        // 3) Dolby Vision 7 & 8 -> maps to 10-bit HEVC base layer
        val specDv7 = SeekPreviewPolicy.resolveVideoSpec("video/dolby-vision", null, "dvhe.07.06", SeekPreviewPolicy.COLOR_TRANSFER_ST2084)
        assertEquals("video/hevc", specDv7.effectiveMime)
        assertEquals(10, specDv7.requiredBitDepth)
        assertTrue(specDv7.isDolbyVision)
        assertFalse(specDv7.isDolbyVisionProfile5)

        val specDv8 = SeekPreviewPolicy.resolveVideoSpec("video/dolby-vision", null, "dvhe.08.06", SeekPreviewPolicy.COLOR_TRANSFER_ST2084)
        assertEquals("video/hevc", specDv8.effectiveMime)
        assertFalse(specDv8.isDolbyVisionProfile5)

        // 4) Dolby Vision 5 -> empty candidate list (no picture)
        val specDv5 = SeekPreviewPolicy.resolveVideoSpec("video/dolby-vision", SeekPreviewPolicy.PROFILE_DV_DVHE_STN, "dvhe.05.06", null)
        assertTrue(specDv5.isDolbyVisionProfile5)
        assertTrue(SeekPreviewPolicy.selectDecoderCandidates(specDv5, allCodecs, null, false).isEmpty())

        // 5) Hardware previews disabled -> only software candidates remain (none for 10-bit on 8-bit SW)
        assertTrue(SeekPreviewPolicy.selectDecoderCandidates(spec10, allCodecs, null, hardwarePreviewsDisabled = true).isEmpty())

        // 6) Unsupported decoder excluded -> moves cleanly to next candidate without incrementing failures
        val excluded = SeekPreviewPolicy.selectDecoderCandidates(
            spec8, allCodecs, playerDecoderName = null, hardwarePreviewsDisabled = false,
            excludedNames = setOf("c2.android.hevc.decoder")
        )
        assertEquals("c2.mtk.hevc.multi", excluded.first().name)
    }

    @Test
    fun hardwareGuardRecoversOnceWithinWindowDisablesHwAndIgnoresOtherErrors() {
        val guard = SeekPreviewHardwareGuard(errorWindowMs = 2_000L)

        // Not open & never closed -> must NOT intercept playback error
        assertFalse(guard.shouldRecoverPlayerError(4003, "MediaCodecVideoRenderer", nowMs = 10_000L, alreadyRecoveredForStream = false))
        assertFalse(guard.hardwarePreviewsDisabledUntilRestart)

        // Open HW decoder -> non-decoder error (e.g. network 2001) must NOT be intercepted
        guard.onHardwareDecoderOpened()
        assertFalse(guard.shouldRecoverPlayerError(2001, "IOException", nowMs = 10_500L, alreadyRecoveredForStream = false))
        assertFalse(guard.hardwarePreviewsDisabledUntilRestart)

        // Close HW decoder at t=11_000; reclaim error within 2 s (t=12_500) -> recover once & disable HW until restart
        guard.onHardwareDecoderClosed(nowMs = 11_000L)
        assertTrue(guard.shouldRecoverPlayerError(4006, "reclaim", nowMs = 12_500L, alreadyRecoveredForStream = false))
        assertTrue(guard.hardwarePreviewsDisabledUntilRestart)

        // Second error on the SAME stream must NOT recover again
        assertFalse(guard.shouldRecoverPlayerError(4006, "reclaim", nowMs = 12_600L, alreadyRecoveredForStream = true))

        // Separate guard: error > 2 s after HW closed -> must NOT recover
        val expiredGuard = SeekPreviewHardwareGuard(errorWindowMs = 2_000L)
        expiredGuard.onHardwareDecoderOpened()
        expiredGuard.onHardwareDecoderClosed(nowMs = 1_000L)
        assertFalse(expiredGuard.shouldRecoverPlayerError(4003, "MediaCodec", nowMs = 3_500L, alreadyRecoveredForStream = false))
    }

    @Test
    fun cancelledExtractionAndFailedPrefetchDoNotCountTowardsThreeFailures() {
        val firstStarted = CountDownLatch(1)
        val allowFinish = CountDownLatch(1)
        val provider = SeekPreviewThumbnailProvider(
            stream = testStream(),
            httpClient = OkHttpClient(),
            firstTimeoutMs = 2_000L,
            subsequentTimeoutMs = 2_000L,
            customDeviceExtractor = { pos ->
                if (pos == 10_000L) {
                    firstStarted.countDown()
                    allowFinish.await(2, TimeUnit.SECONDS)
                    null
                } else {
                    // Prefetch positions fail (return null)
                    null
                }
            }
        )
        try {
            // Start extraction at 10s, then immediately end scrubbing (cancels running extraction)
            provider.onScrubbingStarted(true, 1920, 1080, "avc1", true)
            provider.requestPosition(10_000L, 10_000L, 600_000L, 1, true, 1920, 1080, "avc1", true)
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS))
            provider.onScrubbingEnded()
            allowFinish.countDown()
            Thread.sleep(100L)
            assertEquals("Cancelled extraction must not increment failures", 0, provider.consecutiveFailures)
            assertFalse(provider.disabledForStream)
        } finally {
            provider.close()
        }

        // Now test failed prefetches: primary position succeeds, next 2 prefetches return null -> 0 failures
        val bmp10 = fakeBitmap()
        val prefetchDone = CountDownLatch(2)
        val provider2 = SeekPreviewThumbnailProvider(
            stream = testStream(),
            httpClient = OkHttpClient(),
            firstTimeoutMs = 2_000L,
            subsequentTimeoutMs = 2_000L,
            customDeviceExtractor = { pos ->
                if (pos == 10_000L) {
                    bmp10
                } else {
                    prefetchDone.countDown()
                    null
                }
            }
        )
        try {
            provider2.onScrubbingStarted(true, 1920, 1080, "avc1", true)
            provider2.requestPosition(10_000L, 10_000L, 600_000L, 1, true, 1920, 1080, "avc1", true)
            assertTrue("Expected 2 prefetch attempts", prefetchDone.await(2, TimeUnit.SECONDS))
            Thread.sleep(100L)
            assertEquals("Failed prefetches must not count towards failures", 0, provider2.consecutiveFailures)
            assertFalse(provider2.disabledForStream)
        } finally {
            provider2.close()
        }
    }

    @Test
    fun sequentialBlockMissesEscalateReadAheadTo2MbAnd4MbWithinCacheCap() {
        val cache = SeekByteBlockCache() // 1 MB blocks, 8 MB total, 4 MB max fetch
        val miss0 = cache.planRangeFetch(0L, 16_384, fileSize = 50_000_000L, consecutiveSequentialMisses = 0)
        assertEquals(0L..1_048_575L, miss0) // 1 MB

        val miss1 = cache.planRangeFetch(1_048_576L, 16_384, fileSize = 50_000_000L, consecutiveSequentialMisses = 1)
        assertEquals(1_048_576L..3_145_727L, miss1) // 2 MB read-ahead

        val miss2 = cache.planRangeFetch(3_145_728L, 16_384, fileSize = 50_000_000L, consecutiveSequentialMisses = 2)
        assertEquals(3_145_728L..7_340_031L, miss2) // 4 MB read-ahead

        // End-to-end with HttpRangeMediaDataSource: small sequential reads across 3 blocks escalate fetch size
        val requestedRanges = CopyOnWriteArrayList<Long>()
        val blockSz = 1024
        val fileBytes = ByteArray(blockSz * 8) { (it and 0xFF).toByte() }
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val rangeHeader = chain.request().header("Range") ?: ""
                val m = Regex("bytes=(\\d+)-(\\d+)").find(rangeHeader)!!
                val s = m.groupValues[1].toInt()
                val e = minOf(m.groupValues[2].toInt(), fileBytes.size - 1)
                requestedRanges.add((e - s + 1).toLong())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes $s-$e/${fileBytes.size}")
                    .body(fileBytes.copyOfRange(s, e + 1).toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val ds = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/seq.mkv",
            headers = emptyMap(),
            httpClient = client,
            blockCache = SeekByteBlockCache(blockSizeBytes = blockSz, maxTotalBytes = blockSz * 8)
        )
        try {
            val tiny = ByteArray(64)
            // Block 0 -> fetches 1 block (1024 bytes)
            assertEquals(64, ds.readAt(0L, tiny, 0, 64))
            // Block 1 (sequential miss #1) -> fetches 2 blocks (2048 bytes: blocks 1 & 2)
            assertEquals(64, ds.readAt(blockSz.toLong(), tiny, 0, 64))
            // Block 2 is already cached -> 0 new HTTP requests
            assertEquals(64, ds.readAt(blockSz * 2L, tiny, 0, 64))
            // Block 3 (sequential miss #2) -> fetches 4 blocks (4096 bytes: blocks 3..6)
            assertEquals(64, ds.readAt(blockSz * 3L, tiny, 0, 64))

            assertEquals(listOf(1024L, 2048L, 4096L), requestedRanges.toList())
        } finally {
            ds.close()
        }
    }

    @Test
    fun zeroCopyBufferSamplerMatchesPlaneDataOutput() {
        val w = 8
        val h = 4
        val yBuf = ByteBuffer.wrap(ByteArray(w * h) { 235.toByte() })
        val uvBuf = ByteBuffer.wrap(ByteArray((w / 2) * (h / 2) * 2) { 128.toByte() })
        val (dims, argb) = SeekPreviewImageConverter.sampleYuv420BuffersToArgb(
            yBuf = yBuf, yBaseOffset = 0, yRowStride = w, yPixStride = 1,
            uBuf = uvBuf, uBaseOffset = 0, uRowStride = w, uPixStride = 2,
            vBuf = uvBuf, vBaseOffset = 1, vRowStride = w, vPixStride = 2,
            cropLeft = 0, cropTop = 0, cropWidth = w, cropHeight = h,
            is10BitP010 = false, matrix = ColorMatrixKind.BT709, fullRange = false, transfer = ColorTransferKind.SDR
        )
        assertEquals(w, dims.outWidth)
        assertEquals(h, dims.outHeight)
        val r = (argb[0] shr 16) and 0xFF
        assertTrue("Expected bright white from zero-copy buffer sampler, got r=$r", r >= 245)
    }

    @Test
    fun abortAttemptStopsAllLaterReadsAndNewAttemptReusesCacheWhileLateAbortIsIgnored() {
        val blockSz = 1024
        val fileBytes = ByteArray(blockSz * 8) { (it and 0xFF).toByte() }
        val requestCount = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                requestCount.incrementAndGet()
                val rangeHeader = chain.request().header("Range") ?: ""
                val m = Regex("bytes=(\\d+)-(\\d+)").find(rangeHeader)!!
                val s = m.groupValues[1].toInt()
                val e = minOf(m.groupValues[2].toInt(), fileBytes.size - 1)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes $s-$e/${fileBytes.size}")
                    .body(fileBytes.copyOfRange(s, e + 1).toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val ds = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/movie.mkv",
            headers = emptyMap(),
            httpClient = client,
            blockCache = SeekByteBlockCache(blockSizeBytes = blockSz, maxTotalBytes = blockSz * 8)
        )
        try {
            // Attempt 1 reads block 0 (caches it), then gets aborted
            ds.beginAttempt(attemptId = 1L, isOpen = false)
            val buf = ByteArray(64)
            assertEquals(64, ds.readAt(0L, buf, 0, 64))
            assertEquals(1, requestCount.get())

            ds.abortAttempt(1L)
            assertTrue(ds.isAttemptAborted)
            // Every subsequent readAt / getSize of attempt 1 fails immediately with ZERO new HTTP requests
            assertEquals(-1, ds.readAt(blockSz * 2L, buf, 0, 64))
            assertEquals(-1, ds.readAt(blockSz * 3L, buf, 0, 64))
            assertEquals(-1L, ds.getSize())
            assertEquals("Aborted attempt must send zero new HTTP requests", 1, requestCount.get())

            // Attempt 2 begins: reuses cached block 0 (0 extra HTTP calls) AND reads block 2 normally
            ds.beginAttempt(attemptId = 2L, isOpen = false)
            assertFalse(ds.isAttemptAborted)
            assertEquals(64, ds.readAt(0L, buf, 0, 64))
            assertEquals("Cached block 0 must be reused without HTTP", 1, requestCount.get())

            // A late abort for attempt 1 must NOT stop attempt 2
            ds.abortAttempt(1L)
            assertFalse("Late abort of old attempt must not abort new attempt", ds.isAttemptAborted)
            assertEquals(64, ds.readAt(blockSz * 2L, buf, 0, 64))
            assertEquals(2, requestCount.get())
        } finally {
            ds.close()
        }
    }

    @Test
    fun failedReadDuringOpenBlocksRestOfOpenWithZeroFurtherRequests() {
        val blockSz = 1024
        val requestCount = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val n = requestCount.incrementAndGet()
                if (n == 1) {
                    // First read succeeds (e.g. MKV header)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .header("Content-Range", "bytes 0-1023/65536")
                        .body(ByteArray(blockSz) { 7 }.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                } else {
                    // Second read fails with HTTP 500 (e.g. failed Cues read)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(500)
                        .message("Internal Server Error")
                        .body(ByteArray(0).toResponseBody(null))
                        .build()
                }
            })
            .build()

        val ds = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/broken-open.mkv",
            headers = emptyMap(),
            httpClient = client,
            blockCache = SeekByteBlockCache(blockSizeBytes = blockSz, maxTotalBytes = blockSz * 8)
        )
        try {
            ds.beginAttempt(attemptId = 10L, isOpen = true)
            val buf = ByteArray(64)
            assertEquals(64, ds.readAt(0L, buf, 0, 64))
            assertEquals(-1, ds.readAt(blockSz * 4L, buf, 0, 64))
            assertTrue(ds.hasAttemptReadFailed)
            assertEquals(2, requestCount.get())

            // Further reads during the same open must fail immediately with zero new requests
            assertEquals(-1, ds.readAt(blockSz * 5L, buf, 0, 64))
            assertEquals(-1, ds.readAt(blockSz * 6L, buf, 0, 64))
            assertEquals(-1L, ds.getSize())
            assertEquals("Failed open must stop all later reads", 2, requestCount.get())
        } finally {
            ds.close()
        }
    }

    @Test
    fun openByteLimitAndRequestLimitEachStopOpenAndFlagNoIndex() {
        // Verify named policy constants
        assertEquals(24L * 1024L * 1024L, SeekPreviewPolicy.OPEN_MAX_BYTES)
        assertEquals(24, SeekPreviewPolicy.OPEN_MAX_REQUESTS)

        val blockSz = 1024
        val fileBytes = ByteArray(blockSz * 32) { 1 }
        val requestCount = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                requestCount.incrementAndGet()
                val rangeHeader = chain.request().header("Range") ?: ""
                val m = Regex("bytes=(\\d+)-(\\d+)").find(rangeHeader)!!
                val s = m.groupValues[1].toInt()
                val e = minOf(m.groupValues[2].toInt(), fileBytes.size - 1)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes $s-$e/${fileBytes.size}")
                    .body(fileBytes.copyOfRange(s, e + 1).toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        // 1) Byte limit stops open (cap at 3 KB -> 4th non-sequential 1 KB block exceeds limit)
        val dsBytes = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/no-index-bytes.mkv",
            headers = emptyMap(),
            httpClient = client,
            blockCache = SeekByteBlockCache(blockSizeBytes = blockSz, maxTotalBytes = blockSz * 8)
        )
        try {
            dsBytes.beginAttempt(attemptId = 1L, isOpen = true, maxOpenBytes = 3L * blockSz, maxOpenRequests = 24)
            val buf = ByteArray(16)
            assertEquals(16, dsBytes.readAt(0L, buf, 0, 16)) // 1 KB
            assertEquals(16, dsBytes.readAt(blockSz * 3L, buf, 0, 16)) // 2 KB
            assertEquals(16, dsBytes.readAt(blockSz * 6L, buf, 0, 16)) // 3 KB
            assertEquals(-1, dsBytes.readAt(blockSz * 9L, buf, 0, 16)) // > 3 KB -> stops
            assertTrue("Byte limit must set openLimitExceeded (no_index)", dsBytes.openLimitExceeded)
            val reqsAtLimit = requestCount.get()
            assertEquals(-1, dsBytes.readAt(blockSz * 12L, buf, 0, 16))
            assertEquals("No network requests after open byte limit", reqsAtLimit, requestCount.get())
        } finally {
            dsBytes.close()
        }

        // 2) Request limit stops open (cap at 2 requests -> 3rd miss stops)
        requestCount.set(0)
        val dsReqs = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/no-index-reqs.mkv",
            headers = emptyMap(),
            httpClient = client,
            blockCache = SeekByteBlockCache(blockSizeBytes = blockSz, maxTotalBytes = blockSz * 8)
        )
        try {
            dsReqs.beginAttempt(attemptId = 2L, isOpen = true, maxOpenBytes = 100L * blockSz, maxOpenRequests = 2)
            val buf = ByteArray(16)
            assertEquals(16, dsReqs.readAt(0L, buf, 0, 16))
            assertEquals(16, dsReqs.readAt(blockSz * 4L, buf, 0, 16))
            assertEquals(-1, dsReqs.readAt(blockSz * 8L, buf, 0, 16))
            assertTrue("Request limit must set openLimitExceeded (no_index)", dsReqs.openLimitExceeded)
            assertEquals(2, requestCount.get())
        } finally {
            dsReqs.close()
        }
    }

    @Test
    fun closeFromAnotherThreadStopsReaderMidManyReads() {
        val blockSz = 1024
        val firstReadEntered = CountDownLatch(1)
        val requestCount = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val n = requestCount.incrementAndGet()
                if (n == 2) {
                    firstReadEntered.countDown()
                    Thread.sleep(250L)
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes 0-1023/1048576")
                    .body(ByteArray(blockSz) { 3 }.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val ds = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/many-reads.mkv",
            headers = emptyMap(),
            httpClient = client,
            blockCache = SeekByteBlockCache(blockSizeBytes = blockSz, maxTotalBytes = blockSz * 4)
        )
        ds.beginAttempt(attemptId = 1L, isOpen = true)

        val readerDone = CountDownLatch(1)
        val readsCompleted = AtomicInteger(0)
        val readerThread = Thread {
            val buf = ByteArray(32)
            for (i in 0 until 50) {
                val r = ds.readAt(i.toLong() * blockSz * 2L, buf, 0, 32)
                if (r < 0) break
                readsCompleted.incrementAndGet()
            }
            readerDone.countDown()
        }
        readerThread.start()

        assertTrue(firstReadEntered.await(2, TimeUnit.SECONDS))
        ds.close()
        assertTrue("Reader thread must exit promptly after close()", readerDone.await(2, TimeUnit.SECONDS))
        assertTrue(ds.isClosed)
        assertTrue("Reader should stop far before 50 reads, did ${readsCompleted.get()}", readsCompleted.get() < 5)
    }

    @Test
    fun cancelledOpenDoesNotSetPermanentDisableOrAddFailure() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val provider = SeekPreviewThumbnailProvider(
            stream = testStream(),
            httpClient = OkHttpClient(),
            firstTimeoutMs = 2_000L,
            subsequentTimeoutMs = 2_000L,
            customDeviceExtractor = { _ ->
                started.countDown()
                release.await(2, TimeUnit.SECONDS)
                null
            }
        )
        try {
            provider.onScrubbingStarted(true, 1920, 1080, "avc1", true)
            provider.requestPosition(20_000L, 10_000L, 600_000L, 1, true, 1920, 1080, "avc1", true)
            assertTrue(started.await(2, TimeUnit.SECONDS))

            // Cancel while in flight
            provider.onScrubbingEnded()
            release.countDown()
            Thread.sleep(100L)

            assertFalse("Cancelled open/extraction must not disable stream permanently", provider.disabledForStream)
            assertFalse("streamDisabled flow must remain false", provider.streamDisabled.value)
            assertEquals("Cancelled open/extraction must add zero failures", 0, provider.consecutiveFailures)
        } finally {
            provider.close()
        }
    }

    @Test
    fun extractorAdapterCloseLeavesSharedReaderAndCacheUsableForNextAdapter() {
        val blockSz = 1024
        val fileBytes = ByteArray(blockSz * 4) { (it and 0xFF).toByte() }
        val requestCount = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                requestCount.incrementAndGet()
                val rangeHeader = chain.request().header("Range") ?: ""
                val m = Regex("bytes=(\\d+)-(\\d+)").find(rangeHeader)!!
                val s = m.groupValues[1].toInt()
                val e = minOf(m.groupValues[2].toInt(), fileBytes.size - 1)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes $s-$e/${fileBytes.size}")
                    .body(fileBytes.copyOfRange(s, e + 1).toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val shared = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/adapter-test.mkv",
            headers = emptyMap(),
            httpClient = client,
            blockCache = SeekByteBlockCache(blockSizeBytes = blockSz, maxTotalBytes = blockSz * 4)
        )
        try {
            shared.beginAttempt(attemptId = 1L, isOpen = true)
            val adapter1 = shared.newExtractorAdapter()
            val buf = ByteArray(64)
            assertEquals(64, adapter1.readAt(0L, buf, 0, 64))
            assertEquals(fileBytes.size.toLong(), adapter1.getSize())
            assertEquals(1, requestCount.get())

            // Simulate MediaExtractor.release() / failed setDataSource() closing the adapter
            adapter1.close()
            assertEquals(-1, adapter1.readAt(0L, buf, 0, 64))
            assertEquals(-1L, adapter1.getSize())
            assertFalse("Closing adapter must never close shared reader", shared.isClosed)

            // A second adapter on a new attempt reads cached block 0 with ZERO new HTTP requests
            shared.beginAttempt(attemptId = 2L, isOpen = true)
            val adapter2 = shared.newExtractorAdapter()
            val buf2 = ByteArray(64)
            assertEquals(64, adapter2.readAt(0L, buf2, 0, 64))
            assertEquals(fileBytes.size.toLong(), adapter2.getSize())
            assertEquals("Second adapter must reuse cached block with zero new requests", 1, requestCount.get())
            assertEquals(buf.toList(), buf2.toList())
        } finally {
            shared.close()
        }
    }

    @Test
    fun closingSharedReaderMakesEveryAdapterReturnMinusOne() {
        val blockSz = 1024
        val fileBytes = ByteArray(blockSz * 2) { 9 }
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes 0-1023/${fileBytes.size}")
                    .body(fileBytes.copyOfRange(0, blockSz).toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val shared = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/shared-close.mkv",
            headers = emptyMap(),
            httpClient = client,
            blockCache = SeekByteBlockCache(blockSizeBytes = blockSz, maxTotalBytes = blockSz * 2)
        )
        shared.beginAttempt(attemptId = 1L, isOpen = false)
        val adapter1 = shared.newExtractorAdapter()
        val adapter2 = shared.newExtractorAdapter()
        val buf = ByteArray(16)
        assertEquals(16, adapter1.readAt(0L, buf, 0, 16))
        assertEquals(16, adapter2.readAt(0L, buf, 0, 16))

        // Provider closes shared reader -> every adapter immediately returns -1 / -1L
        shared.close()
        assertTrue(shared.isClosed)
        assertEquals(-1, adapter1.readAt(0L, buf, 0, 16))
        assertEquals(-1L, adapter1.getSize())
        assertEquals(-1, adapter2.readAt(0L, buf, 0, 16))
        assertEquals(-1L, adapter2.getSize())
    }

    @Test
    fun discardExtractorDecisionCoversAbortedFailedCancelWithoutReadAndSuccess() {
        // Pure policy truth table
        assertTrue(
            "Aborted read must discard extractor",
            SeekPreviewPolicy.shouldDiscardExtractorAfterAttempt(hadAbortedRead = true, hadFailedRead = false)
        )
        assertTrue(
            "Failed read must discard extractor",
            SeekPreviewPolicy.shouldDiscardExtractorAfterAttempt(hadAbortedRead = false, hadFailedRead = true)
        )
        assertFalse(
            "Cancel without any interrupted read keeps extractor",
            SeekPreviewPolicy.shouldDiscardExtractorAfterAttempt(hadAbortedRead = false, hadFailedRead = false)
        )
        assertFalse(
            "Successful attempt keeps extractor",
            SeekPreviewPolicy.shouldDiscardExtractorAfterAttempt(hadAbortedRead = false, hadFailedRead = false)
        )

        // Verify HttpRangeMediaDataSource distinguishes cancel-without-read vs interrupted-read
        val ds = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/abort-flag.mkv",
            headers = emptyMap(),
            httpClient = OkHttpClient()
        )
        try {
            ds.beginAttempt(attemptId = 1L, isOpen = false)
            // Cancel with no read in flight and no subsequent read -> hadAbortedRead stays false
            ds.abortAttempt(1L)
            assertTrue(ds.isAttemptAborted)
            assertFalse("Abort with no interrupted read must not flag hadAbortedRead", ds.hadAbortedRead)

            // Once a read actually hits the aborted attempt -> hadAbortedRead flips to true
            assertEquals(-1, ds.readAt(0L, ByteArray(16), 0, 16))
            assertTrue("Blocked read on aborted attempt must flag hadAbortedRead", ds.hadAbortedRead)
        } finally {
            ds.close()
        }
    }

    @Test
    fun closedHttpRangeDataSourceReturnsMinusOneImmediately() {
        val ds = HttpRangeMediaDataSource(
            originalUrl = "https://example.com/video.mkv",
            headers = emptyMap(),
            httpClient = OkHttpClient()
        )
        ds.close()
        assertTrue(ds.isClosed)
        assertEquals(-1L, ds.getSize())
        assertEquals(-1, ds.readAt(0L, ByteArray(16), 0, 16))
    }
}
