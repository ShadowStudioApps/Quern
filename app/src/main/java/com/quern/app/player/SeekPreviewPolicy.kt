package com.quern.app.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

data class SeekPreviewState(
    val active: Boolean = false,
    val originPositionMs: Long = 0L,
    val previewPositionMs: Long = 0L,
    val lastInteractionMs: Long = 0L
)

data class SeekPreviewCommitResult(
    val nextState: SeekPreviewState,
    val seekTargetMs: Long?
)

data class TrickplaySpec(
    val width: Int,
    val height: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val intervalMs: Long,
    val thumbnailCount: Int
)

data class TrickplayTileCrop(
    val sheetIndex: Int,
    val srcLeft: Int,
    val srcTop: Int,
    val srcWidth: Int,
    val srcHeight: Int
)

data class BifFrameRange(
    val offsetBytes: Long,
    val lengthBytes: Int
)

enum class SeekPreviewRootKeyAction {
    COMMIT,
    CANCEL,
    SCRUB_FORWARD,
    SCRUB_BACKWARD,
    PASS_THROUGH
}

/**
 * Pure state machine and helpers for TV & phone seek preview ("scrub, OK to jump, BACK to cancel"),
 * thumbnail cache key rounding, Jellyfin/Emby trickplay tile math, Plex BIF index parsing, and
 * decoder safety gates.
 */
object SeekPreviewPolicy {
    const val IDLE_CANCEL_MS = 10_000L
    const val EXTRACT_DEBOUNCE_MS = 250L
    const val EXTRACTION_TIMEOUT_MS = 2_000L
    const val THUMB_WIDTH = 320
    const val THUMB_HEIGHT = 180
    const val CACHE_MAX_ENTRIES = 30
    const val MAX_EXTRACT_WIDTH = 3840
    const val MAX_EXTRACT_HEIGHT = 2160
    const val TOUCH_CANCEL_TOLERANCE_MS = 1_500L

    fun canUsePreview(durationMs: Long): Boolean = durationMs > 0L

    /**
     * Resolves directional sign (+1 forward, -1 backward) for DPAD LEFT/RIGHT with RTL mirroring.
     */
    fun resolveDirection(isRightKey: Boolean, isRtl: Boolean): Int {
        val isForward = if (isRtl) !isRightKey else isRightKey
        return if (isForward) 1 else -1
    }

    fun computeStepMs(baseStepMs: Long, repeatCount: Int): Long {
        val safeBase = baseStepMs.coerceAtLeast(1_000L)
        return if (repeatCount >= 6) safeBase * 3L else safeBase
    }

    fun enterOrMove(
        state: SeekPreviewState,
        currentPositionMs: Long,
        durationMs: Long,
        deltaMs: Long,
        nowMs: Long
    ): SeekPreviewState {
        if (!canUsePreview(durationMs)) return SeekPreviewState()
        val safeOrigin = if (state.active) {
            state.originPositionMs.coerceIn(0L, durationMs)
        } else {
            currentPositionMs.coerceIn(0L, durationMs)
        }
        val basePos = if (state.active) state.previewPositionMs else safeOrigin
        val nextPos = (basePos + deltaMs).coerceIn(0L, durationMs)
        return SeekPreviewState(
            active = true,
            originPositionMs = safeOrigin,
            previewPositionMs = nextPos,
            lastInteractionMs = nowMs
        )
    }

    fun onTouchDrag(
        state: SeekPreviewState,
        currentPositionMs: Long,
        targetPositionMs: Long,
        durationMs: Long,
        nowMs: Long
    ): SeekPreviewState {
        if (!canUsePreview(durationMs)) return SeekPreviewState()
        val origin = if (state.active) state.originPositionMs else currentPositionMs.coerceIn(0L, durationMs)
        return SeekPreviewState(
            active = true,
            originPositionMs = origin,
            previewPositionMs = targetPositionMs.coerceIn(0L, durationMs),
            lastInteractionMs = nowMs
        )
    }

    fun commit(state: SeekPreviewState): SeekPreviewCommitResult {
        if (!state.active) return SeekPreviewCommitResult(state, null)
        return SeekPreviewCommitResult(
            nextState = SeekPreviewState(),
            seekTargetMs = state.previewPositionMs
        )
    }

    fun onTouchRelease(
        state: SeekPreviewState,
        cancelToleranceMs: Long = TOUCH_CANCEL_TOLERANCE_MS
    ): SeekPreviewCommitResult {
        if (!state.active) return SeekPreviewCommitResult(state, null)
        val moved = abs(state.previewPositionMs - state.originPositionMs)
        return if (moved <= cancelToleranceMs) {
            SeekPreviewCommitResult(nextState = SeekPreviewState(), seekTargetMs = null)
        } else {
            SeekPreviewCommitResult(nextState = SeekPreviewState(), seekTargetMs = state.previewPositionMs)
        }
    }

    fun cancel(state: SeekPreviewState): SeekPreviewState = SeekPreviewState()

    fun isIdleExpired(state: SeekPreviewState, nowMs: Long): Boolean =
        state.active && (nowMs - state.lastInteractionMs) >= IDLE_CANCEL_MS

    /**
     * Root-level key router while seek preview is active: OK commits and BACK cancels regardless
     * of which HUD node currently holds focus; LEFT/RIGHT keep scrubbing with RTL mirroring.
     */
    fun resolveRootKeyAction(
        previewActive: Boolean,
        isOkKey: Boolean,
        isBackKey: Boolean,
        isLeftKey: Boolean,
        isRightKey: Boolean,
        isRtl: Boolean
    ): SeekPreviewRootKeyAction {
        if (!previewActive) return SeekPreviewRootKeyAction.PASS_THROUGH
        return when {
            isBackKey -> SeekPreviewRootKeyAction.CANCEL
            isOkKey -> SeekPreviewRootKeyAction.COMMIT
            isRightKey -> if (isRtl) SeekPreviewRootKeyAction.SCRUB_BACKWARD else SeekPreviewRootKeyAction.SCRUB_FORWARD
            isLeftKey -> if (isRtl) SeekPreviewRootKeyAction.SCRUB_FORWARD else SeekPreviewRootKeyAction.SCRUB_BACKWARD
            else -> SeekPreviewRootKeyAction.PASS_THROUGH
        }
    }

    /**
     * Rounds [positionMs] to the nearest multiple of [stepMs] for bounded LRU cache lookup.
     */
    fun cacheKeyForPosition(positionMs: Long, stepMs: Long): Long {
        val safeStep = stepMs.coerceAtLeast(1_000L)
        val clamped = positionMs.coerceAtLeast(0L)
        return ((clamped + safeStep / 2L) / safeStep) * safeStep
    }

    /**
     * Computes Jellyfin / Emby trickplay sprite sheet index and crop rectangle for [positionMs].
     */
    fun resolveTrickplayTile(spec: TrickplaySpec, positionMs: Long): TrickplayTileCrop? {
        if (spec.width <= 0 || spec.height <= 0 ||
            spec.tileWidth <= 0 || spec.tileHeight <= 0 ||
            spec.intervalMs <= 0L || spec.thumbnailCount <= 0
        ) {
            return null
        }
        val frameIndex = (positionMs.coerceAtLeast(0L) / spec.intervalMs)
            .toInt()
            .coerceIn(0, spec.thumbnailCount - 1)
        val tilesPerSheet = spec.tileWidth * spec.tileHeight
        val sheetIndex = frameIndex / tilesPerSheet
        val indexInSheet = frameIndex % tilesPerSheet
        val col = indexInSheet % spec.tileWidth
        val row = indexInSheet / spec.tileWidth
        return TrickplayTileCrop(
            sheetIndex = sheetIndex,
            srcLeft = col * spec.width,
            srcTop = row * spec.height,
            srcWidth = spec.width,
            srcHeight = spec.height
        )
    }

    /**
     * Parses a Roku/Plex BIF binary header + index table and returns the JPEG byte range closest
     * to [positionMs]. Returns null if the buffer is not a valid BIF index.
     */
    fun parseBifFrameRange(bifIndexBytes: ByteArray, positionMs: Long): BifFrameRange? {
        if (bifIndexBytes.size < 64) return null
        val magic = byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0D, 0x0A, 0x1A, 0x0A)
        for (i in magic.indices) {
            if (bifIndexBytes[i] != magic[i]) return null
        }
        val buf = ByteBuffer.wrap(bifIndexBytes).order(ByteOrder.LITTLE_ENDIAN)
        val imageCount = buf.getInt(12)
        if (imageCount <= 0) return null
        val timestampMultiplierMs = buf.getInt(16).let { if (it <= 0) 1000 else it }.toLong()
        val tableStart = 64
        val requiredBytes = tableStart + (imageCount + 1) * 8
        if (bifIndexBytes.size < requiredBytes) return null

        val targetTs = (positionMs.coerceAtLeast(0L) / timestampMultiplierMs).toInt()
        var chosenIdx = 0
        for (i in 0 until imageCount) {
            val ts = buf.getInt(tableStart + i * 8)
            if (ts <= targetTs) {
                chosenIdx = i
            } else {
                break
            }
        }
        val offset = buf.getInt(tableStart + chosenIdx * 8 + 4).toLong() and 0xFFFFFFFFL
        val nextOffset = buf.getInt(tableStart + (chosenIdx + 1) * 8 + 4).toLong() and 0xFFFFFFFFL
        val length = (nextOffset - offset).toInt()
        if (offset <= 0L || length <= 0 || length > 512 * 1024) return null
        return BifFrameRange(offsetBytes = offset, lengthBytes = length)
    }

    /**
     * Safety gate for on-device MediaMetadataRetriever extraction:
     * skips when disabled in settings, for Dolby Vision profile 7 / dual-layer, or above 4K.
     */
    fun shouldAllowDeviceExtraction(
        settingEnabled: Boolean,
        streamDisabledForSession: Boolean,
        videoWidth: Int,
        videoHeight: Int,
        codecString: String?
    ): Boolean {
        if (!settingEnabled || streamDisabledForSession) return false
        if (videoWidth > MAX_EXTRACT_WIDTH || videoHeight > MAX_EXTRACT_HEIGHT) return false
        val c = codecString?.lowercase().orEmpty()
        if (c.contains("dvhe.07") || c.contains("dvh1.07") ||
            (c.contains("dolby") && (c.contains("profile 7") || c.contains("p7") || c.contains("dual")))
        ) {
            return false
        }
        return true
    }
}

/**
 * Pure access-order LRU cache bounded to [maxEntries] entries (default 30 = ~7 MB at 320x180).
 */
class SeekThumbnailLru<T>(
    val maxEntries: Int = SeekPreviewPolicy.CACHE_MAX_ENTRIES
) {
    private val map = LinkedHashMap<Long, T>(maxEntries + 1, 0.75f, true)

    @Synchronized
    fun get(key: Long): T? = map[key]

    @Synchronized
    fun put(key: Long, value: T) {
        map[key] = value
        while (map.size > maxEntries) {
            val eldest = map.entries.iterator().next()
            map.remove(eldest.key)
        }
    }

    @Synchronized
    fun size(): Int = map.size

    @Synchronized
    fun clear() {
        map.clear()
    }
}
