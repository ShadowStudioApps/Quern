package com.quern.app.player

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import java.nio.ByteBuffer
import kotlin.math.pow
import kotlin.math.roundToInt

enum class ColorMatrixKind {
    BT601,
    BT709,
    BT2020
}

enum class ColorTransferKind {
    SDR,
    PQ,
    HLG
}

data class PlaneData(
    val bytes: ByteArray,
    val rowStride: Int,
    val pixelStride: Int
)

data class DecodedFrameDims(
    val outWidth: Int,
    val outHeight: Int
)

/**
 * Pure YUV-to-ARGB downsampler and color converter for software-decoded preview frames.
 * - Samples directly from Image planes to <= 320x180 (preserving aspect ratio, zero 4K RGB buffer).
 * - Respects crop rectangle, rowStride, and pixelStride for both 8-bit 4:2:0 and 10-bit P010.
 * - Applies BT.601 / BT.709 / BT.2020 matrices (limited or full range) and LUT tone mapping
 *   for PQ (HDR10 / DV8 base layer) and HLG so HDR previews don't look grey or washed out.
 */
object SeekPreviewImageConverter {

    private const val LUT_SIZE = 1024

    // Precomputed 10-bit normalized [0..1] -> sRGB [0..255] tone-map LUTs for PQ and HLG.
    private val pqToneMapLut: IntArray by lazy { buildPqToneMapLut() }
    private val hlgToneMapLut: IntArray by lazy { buildHlgToneMapLut() }

    fun computeTargetDimensions(
        cropWidth: Int,
        cropHeight: Int,
        maxWidth: Int = SeekPreviewPolicy.THUMB_WIDTH,
        maxHeight: Int = SeekPreviewPolicy.THUMB_HEIGHT
    ): DecodedFrameDims {
        if (cropWidth <= 0 || cropHeight <= 0) return DecodedFrameDims(1, 1)
        if (cropWidth <= maxWidth && cropHeight <= maxHeight) {
            return DecodedFrameDims(cropWidth, cropHeight)
        }
        val scaleW = maxWidth.toFloat() / cropWidth.toFloat()
        val scaleH = maxHeight.toFloat() / cropHeight.toFloat()
        val scale = minOf(scaleW, scaleH)
        val outW = (cropWidth * scale).roundToInt().coerceIn(1, maxWidth)
        val outH = (cropHeight * scale).roundToInt().coerceIn(1, maxHeight)
        return DecodedFrameDims(outW, outH)
    }

    /**
     * Pure JVM plane sampler: converts 8-bit 4:2:0 or 10-bit P010 planes into a downsampled
     * ARGB_8888 pixel array of size `dims.outWidth * dims.outHeight`.
     */
    fun sampleYuv420ToArgb(
        yPlane: PlaneData,
        uPlane: PlaneData,
        vPlane: PlaneData,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        is10BitP010: Boolean,
        matrix: ColorMatrixKind = ColorMatrixKind.BT709,
        fullRange: Boolean = false,
        transfer: ColorTransferKind = ColorTransferKind.SDR,
        maxWidth: Int = SeekPreviewPolicy.THUMB_WIDTH,
        maxHeight: Int = SeekPreviewPolicy.THUMB_HEIGHT
    ): Pair<DecodedFrameDims, IntArray> {
        val dims = computeTargetDimensions(cropWidth, cropHeight, maxWidth, maxHeight)
        val outW = dims.outWidth
        val outH = dims.outHeight
        val out = IntArray(outW * outH)

        // YCbCr -> RGB coefficients (Kr, Kb)
        val kr: Float
        val kb: Float
        when (matrix) {
            ColorMatrixKind.BT601 -> {
                kr = 0.299f
                kb = 0.114f
            }
            ColorMatrixKind.BT709 -> {
                kr = 0.2126f
                kb = 0.0722f
            }
            ColorMatrixKind.BT2020 -> {
                kr = 0.2627f
                kb = 0.0593f
            }
        }
        val kg = 1f - kr - kb
        val rv = 2f * (1f - kr)
        val gu = -2f * kb * (1f - kb) / kg
        val gv = -2f * kr * (1f - kr) / kg
        val bu = 2f * (1f - kb)

        val yMin = if (fullRange) 0f else if (is10BitP010) 64f else 16f
        val yScale = if (fullRange) {
            if (is10BitP010) 1f / 1023f else 1f / 255f
        } else {
            if (is10BitP010) 1f / 876f else 1f / 219f
        }
        val cMid = if (is10BitP010) 512f else 128f
        val cScale = if (fullRange) {
            if (is10BitP010) 1f / 1023f else 1f / 255f
        } else {
            if (is10BitP010) 1f / 896f else 1f / 224f
        }

        val yBytes = yPlane.bytes
        val uBytes = uPlane.bytes
        val vBytes = vPlane.bytes
        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixStride = vPlane.pixelStride

        val toneLut = when (transfer) {
            ColorTransferKind.PQ -> pqToneMapLut
            ColorTransferKind.HLG -> hlgToneMapLut
            ColorTransferKind.SDR -> null
        }

        for (oy in 0 until outH) {
            val sy = cropTop + ((oy.toLong() * cropHeight + cropHeight / 2L) / outH).toInt()
                .coerceIn(0, (cropHeight - 1).coerceAtLeast(0))
            val cy = sy shr 1
            val yRowBase = sy * yRowStride
            val uRowBase = cy * uRowStride
            val vRowBase = cy * vRowStride
            val outRowBase = oy * outW

            for (ox in 0 until outW) {
                val sx = cropLeft + ((ox.toLong() * cropWidth + cropWidth / 2L) / outW).toInt()
                    .coerceIn(0, (cropWidth - 1).coerceAtLeast(0))
                val cx = sx shr 1

                val yIdx = yRowBase + sx * yPixStride
                val uIdx = uRowBase + cx * uPixStride
                val vIdx = vRowBase + cx * vPixStride

                val yRaw: Int
                val uRaw: Int
                val vRaw: Int
                if (is10BitP010) {
                    yRaw = readP010Sample(yBytes, yIdx)
                    uRaw = readP010Sample(uBytes, uIdx)
                    vRaw = readP010Sample(vBytes, vIdx)
                } else {
                    yRaw = if (yIdx in yBytes.indices) yBytes[yIdx].toInt() and 0xFF else 16
                    uRaw = if (uIdx in uBytes.indices) uBytes[uIdx].toInt() and 0xFF else 128
                    vRaw = if (vIdx in vBytes.indices) vBytes[vIdx].toInt() and 0xFF else 128
                }

                val yNorm = ((yRaw - yMin) * yScale).coerceIn(0f, 1f)
                val cb = (uRaw - cMid) * cScale
                val cr = (vRaw - cMid) * cScale

                val rNorm = (yNorm + rv * cr).coerceIn(0f, 1f)
                val gNorm = (yNorm + gu * cb + gv * cr).coerceIn(0f, 1f)
                val bNorm = (yNorm + bu * cb).coerceIn(0f, 1f)

                val r8: Int
                val g8: Int
                val b8: Int
                if (toneLut != null) {
                    r8 = toneLut[(rNorm * (LUT_SIZE - 1)).toInt().coerceIn(0, LUT_SIZE - 1)]
                    g8 = toneLut[(gNorm * (LUT_SIZE - 1)).toInt().coerceIn(0, LUT_SIZE - 1)]
                    b8 = toneLut[(bNorm * (LUT_SIZE - 1)).toInt().coerceIn(0, LUT_SIZE - 1)]
                } else {
                    r8 = (rNorm * 255f + 0.5f).toInt().coerceIn(0, 255)
                    g8 = (gNorm * 255f + 0.5f).toInt().coerceIn(0, 255)
                    b8 = (bNorm * 255f + 0.5f).toInt().coerceIn(0, 255)
                }

                out[outRowBase + ox] = (0xFF shl 24) or (r8 shl 16) or (g8 shl 8) or b8
            }
        }
        return dims to out
    }

    /**
     * Zero-copy plane sampler: reads only the needed downsampled coordinates straight from
     * [yBuf]/[uBuf]/[vBuf] (never allocates full-frame 4K byte arrays).
     */
    fun sampleYuv420BuffersToArgb(
        yBuf: ByteBuffer,
        yBaseOffset: Int,
        yRowStride: Int,
        yPixStride: Int,
        uBuf: ByteBuffer,
        uBaseOffset: Int,
        uRowStride: Int,
        uPixStride: Int,
        vBuf: ByteBuffer,
        vBaseOffset: Int,
        vRowStride: Int,
        vPixStride: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        is10BitP010: Boolean,
        matrix: ColorMatrixKind = ColorMatrixKind.BT709,
        fullRange: Boolean = false,
        transfer: ColorTransferKind = ColorTransferKind.SDR,
        maxWidth: Int = SeekPreviewPolicy.THUMB_WIDTH,
        maxHeight: Int = SeekPreviewPolicy.THUMB_HEIGHT
    ): Pair<DecodedFrameDims, IntArray> {
        val dims = computeTargetDimensions(cropWidth, cropHeight, maxWidth, maxHeight)
        val outW = dims.outWidth
        val outH = dims.outHeight
        val out = IntArray(outW * outH)

        val kr: Float
        val kb: Float
        when (matrix) {
            ColorMatrixKind.BT601 -> {
                kr = 0.299f
                kb = 0.114f
            }
            ColorMatrixKind.BT709 -> {
                kr = 0.2126f
                kb = 0.0722f
            }
            ColorMatrixKind.BT2020 -> {
                kr = 0.2627f
                kb = 0.0593f
            }
        }
        val kg = 1f - kr - kb
        val rv = 2f * (1f - kr)
        val gu = -2f * kb * (1f - kb) / kg
        val gv = -2f * kr * (1f - kr) / kg
        val bu = 2f * (1f - kb)

        val yMin = if (fullRange) 0f else if (is10BitP010) 64f else 16f
        val yScale = if (fullRange) {
            if (is10BitP010) 1f / 1023f else 1f / 255f
        } else {
            if (is10BitP010) 1f / 876f else 1f / 219f
        }
        val cMid = if (is10BitP010) 512f else 128f
        val cScale = if (fullRange) {
            if (is10BitP010) 1f / 1023f else 1f / 255f
        } else {
            if (is10BitP010) 1f / 896f else 1f / 224f
        }

        val yLim = yBuf.limit()
        val uLim = uBuf.limit()
        val vLim = vBuf.limit()

        val toneLut = when (transfer) {
            ColorTransferKind.PQ -> pqToneMapLut
            ColorTransferKind.HLG -> hlgToneMapLut
            ColorTransferKind.SDR -> null
        }

        for (oy in 0 until outH) {
            val sy = cropTop + ((oy.toLong() * cropHeight + cropHeight / 2L) / outH).toInt()
                .coerceIn(0, (cropHeight - 1).coerceAtLeast(0))
            val cy = sy shr 1
            val yRowBase = yBaseOffset + sy * yRowStride
            val uRowBase = uBaseOffset + cy * uRowStride
            val vRowBase = vBaseOffset + cy * vRowStride
            val outRowBase = oy * outW

            for (ox in 0 until outW) {
                val sx = cropLeft + ((ox.toLong() * cropWidth + cropWidth / 2L) / outW).toInt()
                    .coerceIn(0, (cropWidth - 1).coerceAtLeast(0))
                val cx = sx shr 1

                val yIdx = yRowBase + sx * yPixStride
                val uIdx = uRowBase + cx * uPixStride
                val vIdx = vRowBase + cx * vPixStride

                val yRaw: Int
                val uRaw: Int
                val vRaw: Int
                if (is10BitP010) {
                    yRaw = readP010SampleBuffer(yBuf, yIdx, yLim)
                    uRaw = readP010SampleBuffer(uBuf, uIdx, uLim)
                    vRaw = readP010SampleBuffer(vBuf, vIdx, vLim)
                } else {
                    yRaw = if (yIdx in 0 until yLim) yBuf.get(yIdx).toInt() and 0xFF else 16
                    uRaw = if (uIdx in 0 until uLim) uBuf.get(uIdx).toInt() and 0xFF else 128
                    vRaw = if (vIdx in 0 until vLim) vBuf.get(vIdx).toInt() and 0xFF else 128
                }

                val yNorm = ((yRaw - yMin) * yScale).coerceIn(0f, 1f)
                val cb = (uRaw - cMid) * cScale
                val cr = (vRaw - cMid) * cScale

                val rNorm = (yNorm + rv * cr).coerceIn(0f, 1f)
                val gNorm = (yNorm + gu * cb + gv * cr).coerceIn(0f, 1f)
                val bNorm = (yNorm + bu * cb).coerceIn(0f, 1f)

                val r8: Int
                val g8: Int
                val b8: Int
                if (toneLut != null) {
                    r8 = toneLut[(rNorm * (LUT_SIZE - 1)).toInt().coerceIn(0, LUT_SIZE - 1)]
                    g8 = toneLut[(gNorm * (LUT_SIZE - 1)).toInt().coerceIn(0, LUT_SIZE - 1)]
                    b8 = toneLut[(bNorm * (LUT_SIZE - 1)).toInt().coerceIn(0, LUT_SIZE - 1)]
                } else {
                    r8 = (rNorm * 255f + 0.5f).toInt().coerceIn(0, 255)
                    g8 = (gNorm * 255f + 0.5f).toInt().coerceIn(0, 255)
                    b8 = (bNorm * 255f + 0.5f).toInt().coerceIn(0, 255)
                }

                out[outRowBase + ox] = (0xFF shl 24) or (r8 shl 16) or (g8 shl 8) or b8
            }
        }
        return dims to out
    }

    internal fun readP010SampleBuffer(buf: ByteBuffer, index: Int, limit: Int): Int {
        if (index < 0 || index + 1 >= limit) return 64
        val lo = buf.get(index).toInt() and 0xFF
        val hi = buf.get(index + 1).toInt() and 0xFF
        return ((hi shl 8) or lo) ushr 6
    }

    /**
     * Reads a P010 sample (unsigned 16-bit little-endian where the 10-bit value sits in the MSB
     * bits 15..6) and returns its 10-bit integer value in `[0, 1023]`.
     */
    internal fun readP010Sample(bytes: ByteArray, index: Int): Int {
        if (index < 0 || index + 1 >= bytes.size) return 64
        val lo = bytes[index].toInt() and 0xFF
        val hi = bytes[index + 1].toInt() and 0xFF
        return ((hi shl 8) or lo) ushr 6
    }

    private fun resolveColorParams(format: MediaFormat?, cropH: Int): Triple<ColorMatrixKind, Boolean, ColorTransferKind> {
        val colorStd = format?.let {
            if (it.containsKey(MediaFormat.KEY_COLOR_STANDARD)) it.getInteger(MediaFormat.KEY_COLOR_STANDARD) else -1
        } ?: -1
        val matrix = when (colorStd) {
            MediaFormat.COLOR_STANDARD_BT601_PAL,
            MediaFormat.COLOR_STANDARD_BT601_NTSC -> ColorMatrixKind.BT601
            MediaFormat.COLOR_STANDARD_BT2020 -> ColorMatrixKind.BT2020
            else -> if (cropH < 720) ColorMatrixKind.BT601 else ColorMatrixKind.BT709
        }

        val colorRange = format?.let {
            if (it.containsKey(MediaFormat.KEY_COLOR_RANGE)) it.getInteger(MediaFormat.KEY_COLOR_RANGE) else -1
        } ?: -1
        val fullRange = colorRange == MediaFormat.COLOR_RANGE_FULL

        val colorTransfer = format?.let {
            if (it.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) it.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else -1
        } ?: -1
        val transfer = when (colorTransfer) {
            MediaFormat.COLOR_TRANSFER_ST2084 -> ColorTransferKind.PQ
            MediaFormat.COLOR_TRANSFER_HLG -> ColorTransferKind.HLG
            else -> ColorTransferKind.SDR
        }
        return Triple(matrix, fullRange, transfer)
    }

    fun imageToBitmap(image: Image, format: MediaFormat?): Bitmap? {
        val planes = image.planes
        if (planes.size < 3) return null
        val crop = image.cropRect
        val cropW = crop.width().takeIf { it > 0 } ?: image.width
        val cropH = crop.height().takeIf { it > 0 } ?: image.height
        if (cropW <= 0 || cropH <= 0) return null

        val is10BitP010 = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && image.format == ImageFormat.YCBCR_P010) ||
            (planes[0].pixelStride >= 2 && image.format != ImageFormat.YUV_420_888)

        val (matrix, fullRange, transfer) = resolveColorParams(format, cropH)

        // Zero-copy: sample directly from Image.Plane ByteBuffers without copying whole 4K planes.
        val yBuf = planes[0].buffer.duplicate()
        val uBuf = planes[1].buffer.duplicate()
        val vBuf = planes[2].buffer.duplicate()

        val (dims, argb) = sampleYuv420BuffersToArgb(
            yBuf = yBuf,
            yBaseOffset = yBuf.position(),
            yRowStride = planes[0].rowStride,
            yPixStride = planes[0].pixelStride,
            uBuf = uBuf,
            uBaseOffset = uBuf.position(),
            uRowStride = planes[1].rowStride,
            uPixStride = planes[1].pixelStride,
            vBuf = vBuf,
            vBaseOffset = vBuf.position(),
            vRowStride = planes[2].rowStride,
            vPixStride = planes[2].pixelStride,
            cropLeft = crop.left.coerceAtLeast(0),
            cropTop = crop.top.coerceAtLeast(0),
            cropWidth = cropW,
            cropHeight = cropH,
            is10BitP010 = is10BitP010,
            matrix = matrix,
            fullRange = fullRange,
            transfer = transfer
        )
        return Bitmap.createBitmap(argb, dims.outWidth, dims.outHeight, Bitmap.Config.ARGB_8888)
    }

    /**
     * Fallback when `codec.getOutputImage(outIdx)` returns null on a hardware decoder:
     * reads the raw output [ByteBuffer] using its stride, sliceHeight, crop, and color format.
     * Returns null if the layout is not recognized (show no picture rather than a wrong one).
     */
    @Suppress("DEPRECATION")
    fun outputBufferToBitmap(buf: ByteBuffer, offset: Int, size: Int, format: MediaFormat?): Bitmap? {
        if (format == null || size <= 0) return null
        val width = if (format.containsKey(MediaFormat.KEY_WIDTH)) format.getInteger(MediaFormat.KEY_WIDTH) else return null
        val height = if (format.containsKey(MediaFormat.KEY_HEIGHT)) format.getInteger(MediaFormat.KEY_HEIGHT) else return null
        if (width <= 0 || height <= 0) return null

        val colorFormat = if (format.containsKey(MediaFormat.KEY_COLOR_FORMAT)) {
            format.getInteger(MediaFormat.KEY_COLOR_FORMAT)
        } else {
            return null
        }

        val rawStride = if (format.containsKey(MediaFormat.KEY_STRIDE)) {
            format.getInteger(MediaFormat.KEY_STRIDE)
        } else 0
        val rawSliceHeight = if (format.containsKey(MediaFormat.KEY_SLICE_HEIGHT)) {
            format.getInteger(MediaFormat.KEY_SLICE_HEIGHT)
        } else 0

        val cropLeft = if (format.containsKey("crop-left")) format.getInteger("crop-left").coerceAtLeast(0) else 0
        val cropTop = if (format.containsKey("crop-top")) format.getInteger("crop-top").coerceAtLeast(0) else 0
        val cropRight = if (format.containsKey("crop-right")) format.getInteger("crop-right") else width - 1
        val cropBottom = if (format.containsKey("crop-bottom")) format.getInteger("crop-bottom") else height - 1
        val cropW = (cropRight - cropLeft + 1).coerceIn(1, width)
        val cropH = (cropBottom - cropTop + 1).coerceIn(1, height)

        val sliceHeight = if (rawSliceHeight > 0) rawSliceHeight else height
        val (matrix, fullRange, transfer) = resolveColorParams(format, cropH)
        val dup = buf.duplicate()
        val endLimit = (offset + size).coerceAtMost(dup.capacity())
        dup.limit(endLimit)

        val (dims, argb) = when (colorFormat) {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010 -> {
                val yStride = if (rawStride >= width * 2) rawStride else maxOf(rawStride, width) * 2
                val yPlaneBytes = yStride * sliceHeight
                val uvStart = offset + yPlaneBytes
                if (uvStart + yStride * (cropH / 2) > endLimit) return null
                sampleYuv420BuffersToArgb(
                    yBuf = dup, yBaseOffset = offset, yRowStride = yStride, yPixStride = 2,
                    uBuf = dup, uBaseOffset = uvStart, uRowStride = yStride, uPixStride = 4,
                    vBuf = dup, vBaseOffset = uvStart + 2, vRowStride = yStride, vPixStride = 4,
                    cropLeft = cropLeft, cropTop = cropTop, cropWidth = cropW, cropHeight = cropH,
                    is10BitP010 = true, matrix = matrix, fullRange = fullRange, transfer = transfer
                )
            }
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar -> {
                val yStride = if (rawStride > 0) rawStride else width
                val uvStart = offset + yStride * sliceHeight
                if (uvStart + yStride * (cropH / 2) > endLimit) return null
                sampleYuv420BuffersToArgb(
                    yBuf = dup, yBaseOffset = offset, yRowStride = yStride, yPixStride = 1,
                    uBuf = dup, uBaseOffset = uvStart, uRowStride = yStride, uPixStride = 2,
                    vBuf = dup, vBaseOffset = uvStart + 1, vRowStride = yStride, vPixStride = 2,
                    cropLeft = cropLeft, cropTop = cropTop, cropWidth = cropW, cropHeight = cropH,
                    is10BitP010 = false, matrix = matrix, fullRange = fullRange, transfer = transfer
                )
            }
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedPlanar -> {
                val yStride = if (rawStride > 0) rawStride else width
                val uvStride = (yStride + 1) / 2
                val uvSliceHeight = (sliceHeight + 1) / 2
                val uStart = offset + yStride * sliceHeight
                val vStart = uStart + uvStride * uvSliceHeight
                if (vStart + uvStride * (cropH / 2) > endLimit) return null
                sampleYuv420BuffersToArgb(
                    yBuf = dup, yBaseOffset = offset, yRowStride = yStride, yPixStride = 1,
                    uBuf = dup, uBaseOffset = uStart, uRowStride = uvStride, uPixStride = 1,
                    vBuf = dup, vBaseOffset = vStart, vRowStride = uvStride, vPixStride = 1,
                    cropLeft = cropLeft, cropTop = cropTop, cropWidth = cropW, cropHeight = cropH,
                    is10BitP010 = false, matrix = matrix, fullRange = fullRange, transfer = transfer
                )
            }
            else -> return null
        }
        return Bitmap.createBitmap(argb, dims.outWidth, dims.outHeight, Bitmap.Config.ARGB_8888)
    }

    /**
     * ST.2084 PQ EOTF -> Reinhard-style tone map (203-nit reference white) -> sRGB [0..255].
     */
    private fun buildPqToneMapLut(): IntArray {
        val m1 = 2610.0 / 16384.0
        val m2 = (2523.0 / 4096.0) * 128.0
        val c1 = 3424.0 / 4096.0
        val c2 = (2413.0 / 4096.0) * 32.0
        val c3 = (2392.0 / 4096.0) * 32.0
        return IntArray(LUT_SIZE) { i ->
            val v = i.toDouble() / (LUT_SIZE - 1).toDouble()
            val vp = v.pow(1.0 / m2)
            val num = (vp - c1).coerceAtLeast(0.0)
            val den = (c2 - c3 * vp).coerceAtLeast(1e-9)
            val linearNits = (num / den).pow(1.0 / m1) * 10_000.0
            // Map 203 nits -> ~0.58 linear, compress highlights smoothly
            val x = (linearNits / 203.0).coerceAtLeast(0.0)
            val mapped = (x * (1.0 + x / 16.0)) / (1.0 + x)
            linearToSrgb8(mapped.coerceIn(0.0, 1.0))
        }
    }

    /**
     * HLG inverse OETF -> gentle highlight roll-off -> sRGB [0..255].
     */
    private fun buildHlgToneMapLut(): IntArray {
        val a = 0.17883277
        val b = 1.0 - 4.0 * a
        val c = 0.5 - a * kotlin.math.ln(4.0 * a)
        return IntArray(LUT_SIZE) { i ->
            val e = i.toDouble() / (LUT_SIZE - 1).toDouble()
            val scene = if (e <= 0.5) {
                (e * e) / 3.0
            } else {
                (kotlin.math.exp((e - c) / a) + b) / 12.0
            }
            val boosted = scene * 3.0
            val mapped = boosted / (1.0 + boosted * 0.75)
            linearToSrgb8(mapped.coerceIn(0.0, 1.0))
        }
    }

    private fun linearToSrgb8(linear: Double): Int {
        val srgb = if (linear <= 0.0031308) {
            12.92 * linear
        } else {
            1.055 * linear.pow(1.0 / 2.4) - 0.055
        }
        return (srgb * 255.0 + 0.5).toInt().coerceIn(0, 255)
    }
}
