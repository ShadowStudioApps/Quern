package com.quern.app.data

import com.quern.app.data.local.CodecLearning
import com.quern.app.data.local.CodecStat
import com.quern.app.domain.model.MaxResolutionCap
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import java.util.Locale

data class HonestSourceBadges(
    val isCached: Boolean,
    val resolution: String?,
    val hdr: String?,
    val audio: String?,
    val codec: String?,
    val sizeLabel: String?
)

data class DeviceSourceFilter(
    val maxResolutionCap: MaxResolutionCap = MaxResolutionCap.UNLIMITED,
    val hideDolbyVision: Boolean = false,
    val hideRemux: Boolean = false,
    val cachedOnly: Boolean = false
) {
    val isActive: Boolean
        get() = maxResolutionCap != MaxResolutionCap.UNLIMITED ||
            hideDolbyVision ||
            hideRemux ||
            cachedOnly
}

enum class SourceSelectionReason {
    WORKED_BEFORE,
    PREFERRED_CACHED,
    DEVICE_COMPATIBLE,
    CACHED_BEST_QUALITY,
    BEST_AVAILABLE
}

/**
 * Pure, client-only source transparency helper:
 * - Extracts structured honest badges (Cached, Resolution, HDR, Audio, Codec, Size).
 * - Evaluates per-device source filters (resolution cap, hide DV, hide REMUX, cached-only).
 * - Explains why the #1 ranked source was chosen.
 */
object HonestSourceInfo {
    private val res4kPattern = Regex("""\b(?:4k|2160p|uhd)\b""", RegexOption.IGNORE_CASE)
    private val res1080Pattern = Regex("""\b1080p\b""", RegexOption.IGNORE_CASE)
    private val res720Pattern = Regex("""\b720p\b""", RegexOption.IGNORE_CASE)
    private val res480Pattern = Regex("""\b(?:480p|sd)\b""", RegexOption.IGNORE_CASE)

    private val atmosPattern = Regex("""\batmos\b""", RegexOption.IGNORE_CASE)
    private val trueHdPattern = Regex("""\btruehd\b""", RegexOption.IGNORE_CASE)
    private val dtsHdPattern = Regex("""\bdts[\s._-]*(?:hd|ma|x)\b""", RegexOption.IGNORE_CASE)
    private val dtsPattern = Regex("""\bdts\b""", RegexOption.IGNORE_CASE)
    private val eac3Pattern = Regex("""\b(?:dd\+|ddp|e-?ac-?3)\b""", RegexOption.IGNORE_CASE)
    private val ac3Pattern = Regex("""\b(?:ac-?3|dd5\.1|5\.1)\b""", RegexOption.IGNORE_CASE)
    private val surround71Pattern = Regex("""\b7\.1\b""")
    private val aacPattern = Regex("""\baac\b""", RegexOption.IGNORE_CASE)

    private val sizeTextPattern = Regex("""\b(\d+(?:\.\d+)?)\s*(TB|GB|MB|TiB|GiB|MiB)\b""", RegexOption.IGNORE_CASE)

    fun extractBadges(source: StreamSource): HonestSourceBadges {
        val combined = buildString {
            append(source.qualityBadges.joinToString(" "))
            append(' ')
            append(source.title)
            if (!source.subtitle.isNullOrBlank()) {
                append(' ')
                append(source.subtitle)
            }
        }
        val codecTags = CodecLearning.extractCodecTags(source)

        val resolution = when {
            res4kPattern.containsMatchIn(combined) -> "4K"
            res1080Pattern.containsMatchIn(combined) -> "1080p"
            res720Pattern.containsMatchIn(combined) -> "720p"
            res480Pattern.containsMatchIn(combined) -> "480p"
            else -> null
        }

        val hdr = when {
            "DV" in codecTags -> "Dolby Vision"
            "HDR10+" in codecTags -> "HDR10+"
            "HDR" in codecTags -> "HDR"
            else -> null
        }

        val audio = when {
            atmosPattern.containsMatchIn(combined) -> "Atmos"
            trueHdPattern.containsMatchIn(combined) -> "TrueHD"
            dtsHdPattern.containsMatchIn(combined) -> "DTS-HD"
            dtsPattern.containsMatchIn(combined) -> "DTS"
            eac3Pattern.containsMatchIn(combined) -> "DD+"
            surround71Pattern.containsMatchIn(combined) -> "7.1"
            ac3Pattern.containsMatchIn(combined) -> "5.1"
            aacPattern.containsMatchIn(combined) -> "AAC"
            else -> null
        }

        val codec = when {
            "AV1" in codecTags -> "AV1"
            "HEVC" in codecTags -> "HEVC"
            "H264" in codecTags -> "H.264"
            else -> null
        }

        val sizeLabel = formatSize(source.sizeBytes) ?: extractSizeFromText(combined)

        return HonestSourceBadges(
            isCached = source.isCached,
            resolution = resolution,
            hdr = hdr,
            audio = audio,
            codec = codec,
            sizeLabel = sizeLabel
        )
    }

    fun resolutionHeight(source: StreamSource): Int {
        val badges = extractBadges(source)
        return when (badges.resolution) {
            "4K" -> 2160
            "1080p" -> 1080
            "720p" -> 720
            "480p" -> 480
            else -> 0
        }
    }

    fun matchesDeviceFilter(source: StreamSource, filter: DeviceSourceFilter): Boolean {
        if (!filter.isActive) return true
        val tags = CodecLearning.extractCodecTags(source)
        if (filter.hideDolbyVision && "DV" in tags) return false
        if (filter.hideRemux && "REMUX" in tags) return false
        if (filter.cachedOnly && !source.isCached) return false
        val height = resolutionHeight(source)
        if (height > 0 && height > filter.maxResolutionCap.maxHeight) return false
        return true
    }

    fun explainSelectionReason(
        chosen: StreamSource,
        allSources: List<StreamSource>,
        titleMemoryScore: Double,
        codecStats: Map<String, CodecStat>,
        preferredService: SourceOrigin?,
        deviceFilter: DeviceSourceFilter
    ): SourceSelectionReason {
        if (titleMemoryScore > 0.05) return SourceSelectionReason.WORKED_BEFORE
        val hadIncompatibleAlternative = allSources.any { other ->
            other.id != chosen.id && (
                !matchesDeviceFilter(other, deviceFilter) ||
                    CodecLearning.codecScoreAdjustment(other, codecStats) < -0.1
                )
        }
        if (hadIncompatibleAlternative &&
            matchesDeviceFilter(chosen, deviceFilter) &&
            CodecLearning.codecScoreAdjustment(chosen, codecStats) >= 0.0
        ) {
            return SourceSelectionReason.DEVICE_COMPATIBLE
        }
        if (chosen.isCached && preferredService != null && chosen.origin == preferredService) {
            return SourceSelectionReason.PREFERRED_CACHED
        }
        if (chosen.isCached) return SourceSelectionReason.CACHED_BEST_QUALITY
        return SourceSelectionReason.BEST_AVAILABLE
    }

    private fun formatSize(bytes: Long?): String? {
        if (bytes == null || bytes <= 0L) return null
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) {
            String.format(Locale.US, "%.1f GB", gb)
        } else {
            val mb = (bytes / (1024.0 * 1024.0)).toLong().coerceAtLeast(1L)
            "$mb MB"
        }
    }

    private fun extractSizeFromText(text: String): String? {
        val m = sizeTextPattern.find(text) ?: return null
        val value = m.groupValues[1]
        val unit = m.groupValues[2].uppercase()
        val cleanUnit = when (unit) {
            "GIB" -> "GB"
            "MIB" -> "MB"
            "TIB" -> "TB"
            else -> unit
        }
        return "$value $cleanUnit"
    }
}
