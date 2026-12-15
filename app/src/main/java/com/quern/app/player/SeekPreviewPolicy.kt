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
    const val FIRST_EXTRACTION_TIMEOUT_MS = 8_000L
    const val SUBSEQUENT_EXTRACTION_TIMEOUT_MS = 4_000L
    const val EXTRACTION_TIMEOUT_MS = SUBSEQUENT_EXTRACTION_TIMEOUT_MS
    const val MAX_CONSECUTIVE_FAILURES = 3
    const val MIN_BUFFER_AHEAD_MS = 10_000L
    const val DECODER_IDLE_RELEASE_MS = 10_000L
    const val PREFETCH_COUNT = 2
    const val OPEN_MAX_BYTES = 24L * 1024L * 1024L // 24 MB
    const val OPEN_MAX_REQUESTS = 24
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
     * Playback protection gate: allow network thumbnail reads only when the player is paused or
     * has at least [MIN_BUFFER_AHEAD_MS] (10 s) buffered ahead of the current playback position.
     */
    fun shouldAllowNetworkRead(isPlaying: Boolean, bufferedAheadMs: Long): Boolean =
        !isPlaying || bufferedAheadMs >= MIN_BUFFER_AHEAD_MS

    fun isDolbyVisionProfile5(codecString: String?): Boolean {
        val c = codecString?.lowercase().orEmpty()
        return c.contains("dvhe.05") || c.contains("dvh1.05") ||
            (c.contains("dolby") && (c.contains("profile 5") || c.contains("p5")))
    }

    fun isDolbyVisionHevcCompatible(mime: String?, codecString: String?): Boolean {
        if (isDolbyVisionProfile5(codecString)) return false
        val m = mime?.lowercase().orEmpty()
        val c = codecString?.lowercase().orEmpty()
        return m == "video/dolby-vision" ||
            c.contains("dvhe.07") || c.contains("dvh1.07") ||
            c.contains("dvhe.08") || c.contains("dvh1.08")
    }

    fun isSoftwareOnlyCodecName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.startsWith("c2.android.") || lower.startsWith("omx.google.")
    }

    // Standard MediaCodecInfo.CodecProfileLevel numeric constants (pure JVM, no Android dependency)
    const val PROFILE_AVC_HIGH_10 = 16
    const val PROFILE_HEVC_MAIN = 1
    const val PROFILE_HEVC_MAIN_10 = 2
    const val PROFILE_HEVC_MAIN_10_HDR10 = 4096
    const val PROFILE_HEVC_MAIN_10_HDR10_PLUS = 8192
    const val PROFILE_VP9_PROFILE_2 = 4
    const val PROFILE_VP9_PROFILE_2_HDR = 4096
    const val PROFILE_VP9_PROFILE_2_HDR10_PLUS = 16384
    const val PROFILE_DV_DVHE_STN = 32 // DolbyVisionProfileDvheStn (Profile 5)
    const val COLOR_TRANSFER_ST2084 = 6
    const val COLOR_TRANSFER_HLG = 7
    const val HW_DECODER_ERROR_WINDOW_MS = 2_000L

    /**
     * Resolves effective base MIME, bit depth (8 or 10), required profile, and Dolby Vision flags
     * from track metadata and/or codec string.
     */
    fun resolveVideoSpec(
        rawMime: String?,
        trackProfile: Int?,
        codecString: String?,
        colorTransfer: Int?
    ): SeekVideoSpec {
        val mimeLower = rawMime?.lowercase().orEmpty()
        val codecLower = codecString?.lowercase().orEmpty()

        val isDv5 = isDolbyVisionProfile5(codecString) ||
            (mimeLower == "video/dolby-vision" && trackProfile == PROFILE_DV_DVHE_STN)
        if (isDv5) {
            return SeekVideoSpec(
                effectiveMime = "video/dolby-vision",
                requiredBitDepth = 10,
                requiredProfile = PROFILE_DV_DVHE_STN,
                isDolbyVision = true,
                isDolbyVisionProfile5 = true
            )
        }

        val isDvHevc = isDolbyVisionHevcCompatible(rawMime, codecString)
        val effectiveMime = when {
            isDvHevc -> "video/hevc"
            mimeLower.isNotBlank() -> mimeLower
            codecLower.startsWith("hvc1") || codecLower.startsWith("hev1") -> "video/hevc"
            codecLower.startsWith("avc1") || codecLower.startsWith("avc3") -> "video/avc"
            else -> mimeLower
        }

        val isHdrTransfer = colorTransfer == COLOR_TRANSFER_ST2084 || colorTransfer == COLOR_TRANSFER_HLG
        val is10Bit = when (effectiveMime) {
            "video/hevc" -> isDvHevc ||
                isHdrTransfer ||
                trackProfile == PROFILE_HEVC_MAIN_10 ||
                trackProfile == PROFILE_HEVC_MAIN_10_HDR10 ||
                trackProfile == PROFILE_HEVC_MAIN_10_HDR10_PLUS ||
                codecLower.startsWith("hvc1.2.") ||
                codecLower.startsWith("hev1.2.") ||
                codecLower.contains("main10") ||
                codecLower.contains("10bit")
            "video/avc" -> trackProfile == PROFILE_AVC_HIGH_10 ||
                codecLower.startsWith("avc1.6e") ||
                codecLower.startsWith("avc3.6e")
            "video/x-vnd.on2.vp9" -> isHdrTransfer ||
                trackProfile == PROFILE_VP9_PROFILE_2 ||
                trackProfile == PROFILE_VP9_PROFILE_2_HDR ||
                trackProfile == PROFILE_VP9_PROFILE_2_HDR10_PLUS ||
                codecLower.startsWith("vp09.02")
            "video/av01" -> isHdrTransfer || codecLower.contains(".10.")
            else -> isHdrTransfer
        }

        val requiredProfile = when {
            effectiveMime == "video/hevc" && is10Bit -> PROFILE_HEVC_MAIN_10
            effectiveMime == "video/hevc" -> trackProfile ?: PROFILE_HEVC_MAIN
            else -> trackProfile
        }

        return SeekVideoSpec(
            effectiveMime = effectiveMime,
            requiredBitDepth = if (is10Bit) 10 else 8,
            requiredProfile = requiredProfile,
            isDolbyVision = isDvHevc,
            isDolbyVisionProfile5 = false
        )
    }

    /**
     * Checks whether [codec]'s reported profile list covers [spec].
     * Software size limits are intentionally NOT checked (8-bit 4K decodes fine on software codecs).
     */
    fun canCodecDecodeProfile(codec: DecoderCandidateInfo, spec: SeekVideoSpec): Boolean {
        if (spec.isDolbyVisionProfile5) return false
        val profiles = codec.supportedProfiles
        if (spec.effectiveMime == "video/hevc") {
            return if (spec.requiredBitDepth >= 10) {
                PROFILE_HEVC_MAIN_10 in profiles ||
                    PROFILE_HEVC_MAIN_10_HDR10 in profiles ||
                    PROFILE_HEVC_MAIN_10_HDR10_PLUS in profiles
            } else {
                profiles.isEmpty() ||
                    PROFILE_HEVC_MAIN in profiles ||
                    PROFILE_HEVC_MAIN_10 in profiles
            }
        }
        if (spec.effectiveMime == "video/avc" && spec.requiredBitDepth >= 10) {
            return PROFILE_AVC_HIGH_10 in profiles
        }
        if (spec.effectiveMime == "video/x-vnd.on2.vp9" && spec.requiredBitDepth >= 10) {
            return PROFILE_VP9_PROFILE_2 in profiles ||
                PROFILE_VP9_PROFILE_2_HDR in profiles ||
                PROFILE_VP9_PROFILE_2_HDR10_PLUS in profiles
        }
        val req = spec.requiredProfile
        if (req != null && profiles.isNotEmpty() && req !in profiles) {
            // For 8-bit codecs where profile list is populated, allow if it's a lower/standard profile
            return spec.requiredBitDepth <= 8
        }
        return true
    }

    /**
     * Orders eligible decoders for [spec]:
     * 1. Software decoders whose profile list covers the video (c2.android.* preferred over OMX.google.*).
     * 2. Guarded hardware decoders (only when [!hardwarePreviewsDisabled], maxSupportedInstances >= 2,
     *    and >= 3 if matching [playerDecoderName]).
     */
    fun selectDecoderCandidates(
        spec: SeekVideoSpec,
        codecs: List<DecoderCandidateInfo>,
        playerDecoderName: String?,
        hardwarePreviewsDisabled: Boolean,
        excludedNames: Set<String> = emptySet()
    ): List<DecoderSelection> {
        if (spec.isDolbyVisionProfile5 || spec.effectiveMime.isBlank()) return emptyList()

        val eligible = codecs.filter { codec ->
            codec.name !in excludedNames && canCodecDecodeProfile(codec, spec)
        }

        val sw = eligible
            .filter { it.isSoftware }
            .sortedBy { if (it.name.startsWith("c2.android.", ignoreCase = true)) 0 else 1 }
            .map { DecoderSelection(it.name, isSoftware = true, it.supportsP010, it.supportsYuv420Flexible) }

        val hw = if (hardwarePreviewsDisabled) {
            emptyList()
        } else {
            eligible
                .filter { codec ->
                    if (codec.isSoftware) return@filter false
                    val isSameAsPlayer = playerDecoderName != null &&
                        codec.name.equals(playerDecoderName, ignoreCase = true)
                    val minInstances = if (isSameAsPlayer) 3 else 2
                    codec.maxSupportedInstances >= minInstances
                }
                .sortedByDescending { it.maxSupportedInstances }
                .map { DecoderSelection(it.name, isSoftware = false, it.supportsP010, it.supportsYuv420Flexible) }
        }

        return sw + hw
    }

    /**
     * Pure decision for whether the shared [android.media.MediaExtractor] must be discarded at the
     * end of an attempt and reopened on the next request:
     * - aborted read -> discard (yes)
     * - failed read -> discard (yes)
     * - cancel without any interrupted read -> keep (no)
     * - normal success -> keep (no)
     */
    fun shouldDiscardExtractorAfterAttempt(
        hadAbortedRead: Boolean,
        hadFailedRead: Boolean
    ): Boolean = hadAbortedRead || hadFailedRead

    /**
     * Returns true when a playback exception looks like a decoder error or reclaimed codec resource.
     */
    fun isDecoderOrReclaimError(errorCode: Int, causeSummary: String?): Boolean {
        // Media3 PlaybackException codes:
        // 4001 = DECODER_INIT_FAILED, 4002 = DECODER_QUERY_FAILED, 4003 = DECODING_FAILED,
        // 4006 = DECODING_RESOURCES_RECLAIMED
        if (errorCode in setOf(4001, 4002, 4003, 4006)) return true
        val msg = causeSummary?.lowercase().orEmpty()
        return msg.contains("reclaim") ||
            msg.contains("mediacodec") ||
            msg.contains("codec") && (msg.contains("resource") || msg.contains("decoder"))
    }

    /**
     * Computes up to [count] (2) prefetch bucket positions in [direction] (+1 forward, -1 backward),
     * clamped to `[0, durationMs]` and deduplicated against [bucketPosMs].
     */
    fun computePrefetchTargets(
        bucketPosMs: Long,
        direction: Int,
        stepMs: Long,
        durationMs: Long,
        count: Int = PREFETCH_COUNT
    ): List<Long> {
        if (direction == 0 || durationMs <= 0L || count <= 0) return emptyList()
        val safeStep = stepMs.coerceAtLeast(1_000L)
        val sign = if (direction > 0) 1L else -1L
        val out = ArrayList<Long>(count)
        for (i in 1..count) {
            val raw = (bucketPosMs + sign * safeStep * i).coerceIn(0L, durationMs)
            val key = cacheKeyForPosition(raw, safeStep)
            if (key != bucketPosMs && key !in out) {
                out += key
            }
        }
        return out
    }

    /**
     * Safety gate for software-only on-device extraction:
     * - skips when disabled in settings, disabled for stream, or above 4K;
     * - skips Dolby Vision profile 5 (IPTPQc2 colors would be wrong);
     * - allows up to 4K HEVC, HDR10, and Dolby Vision profiles 7 & 8 (HEVC base layer).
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
        if (isDolbyVisionProfile5(codecString)) return false
        return true
    }
}

/**
 * Consecutive failure tracker for a single playback stream:
 * 1 or 2 consecutive failures skip only that frame; [maxConsecutiveFailures] (3) in a row
 * disables thumbnails for the stream. Any single success resets the counter to 0.
 */
class SeekPreviewFailureTracker(
    private val maxConsecutiveFailures: Int = SeekPreviewPolicy.MAX_CONSECUTIVE_FAILURES
) {
    @Volatile
    var consecutiveFailures: Int = 0
        private set

    @Volatile
    var disabledForStream: Boolean = false
        private set

    @Synchronized
    fun recordSuccess() {
        consecutiveFailures = 0
    }

    @Synchronized
    fun recordFailure(): Boolean {
        consecutiveFailures += 1
        if (consecutiveFailures >= maxConsecutiveFailures) {
            disabledForStream = true
        }
        return disabledForStream
    }

    @Synchronized
    fun disableImmediately() {
        disabledForStream = true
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

data class SeekVideoSpec(
    val effectiveMime: String,
    val requiredBitDepth: Int,
    val requiredProfile: Int?,
    val isDolbyVision: Boolean,
    val isDolbyVisionProfile5: Boolean
)

data class DecoderCandidateInfo(
    val name: String,
    val isSoftware: Boolean,
    val supportedProfiles: Set<Int>,
    val maxSupportedInstances: Int,
    val supportsP010: Boolean = false,
    val supportsYuv420Flexible: Boolean = true
)

data class DecoderSelection(
    val name: String,
    val isSoftware: Boolean,
    val supportsP010: Boolean,
    val supportsYuv420Flexible: Boolean
)

/**
 * Process-wide and per-stream guard for hardware preview decoders:
 * - Tracks whether a preview hardware decoder is open or closed within the last 2 s.
 * - If ExoPlayer hits a decoder/reclaim error in that window, instructs the player to re-prepare
 *   once at the same position without counting a source failure or triggering failover, and
 *   disables hardware preview decoders for the rest of the app process lifetime.
 */
class SeekPreviewHardwareGuard(
    private val errorWindowMs: Long = SeekPreviewPolicy.HW_DECODER_ERROR_WINDOW_MS
) {
    @Volatile
    var hardwarePreviewsDisabledUntilRestart: Boolean = false
        private set

    @Volatile
    var hardwareDecoderOpen: Boolean = false
        private set

    @Volatile
    var lastHardwareClosedAtMs: Long = 0L
        private set

    @Synchronized
    fun onHardwareDecoderOpened() {
        hardwareDecoderOpen = true
    }

    @Synchronized
    fun onHardwareDecoderClosed(nowMs: Long) {
        if (hardwareDecoderOpen) {
            hardwareDecoderOpen = false
            lastHardwareClosedAtMs = nowMs
        }
    }

    @Synchronized
    fun disableHardwareUntilRestart(nowMs: Long) {
        hardwarePreviewsDisabledUntilRestart = true
        if (hardwareDecoderOpen) {
            hardwareDecoderOpen = false
            lastHardwareClosedAtMs = nowMs
        }
    }

    @Synchronized
    fun isWithinHardwareImpactWindow(nowMs: Long): Boolean {
        if (hardwareDecoderOpen) return true
        val closedAt = lastHardwareClosedAtMs
        return closedAt > 0L && (nowMs - closedAt) in 0L..errorWindowMs
    }

    /**
     * Decides whether a playback error should be recovered by disabling hardware previews and
     * re-preparing ExoPlayer once at the same position (instead of failing over / SourceMemory).
     */
    @Synchronized
    fun shouldRecoverPlayerError(
        errorCode: Int,
        causeSummary: String?,
        nowMs: Long,
        alreadyRecoveredForStream: Boolean
    ): Boolean {
        if (alreadyRecoveredForStream) return false
        if (!SeekPreviewPolicy.isDecoderOrReclaimError(errorCode, causeSummary)) return false
        if (!isWithinHardwareImpactWindow(nowMs)) return false
        disableHardwareUntilRestart(nowMs)
        return true
    }

    companion object {
        val processGlobal = SeekPreviewHardwareGuard()
    }
}
