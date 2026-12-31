package com.quern.app.data

import com.quern.app.data.local.CodecLearning
import com.quern.app.data.local.CodecStat
import com.quern.app.domain.model.MaxResolutionCap
import com.quern.app.domain.model.PreferredQuality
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
    val cachedOnly: Boolean = false,
    /** Orders sources by resolution. Never filters, so it does not count towards [isActive]. */
    val preferredQuality: PreferredQuality? = null,
    /** The user's own order of addons and servers (see [SourceOrder]). Never filters. */
    val sourceOrder: List<String> = emptyList()
) {
    val isActive: Boolean
        get() = maxResolutionCap != MaxResolutionCap.UNLIMITED ||
            hideDolbyVision ||
            hideRemux ||
            cachedOnly
}

enum class SourceSelectionReason {
    SAME_AS_LAST_EPISODE,
    WORKED_BEFORE,
    PREFERRED_CACHED,
    DEVICE_COMPATIBLE,
    CACHED_BEST_QUALITY,
    YOUR_ORDER,
    BEST_AVAILABLE
}

/**
 * Pure, client-only source transparency helper:
 * - Extracts structured honest badges (Cached, Resolution, HDR, Audio, Codec, Size).
 * - Evaluates per-device source filters (resolution cap, hide DV, hide REMUX, cached-only).
 * - Explains why the #1 ranked source was chosen.
 */
object HonestSourceInfo {
    private val res2160Pattern = Regex("""\b2160p\b""", RegexOption.IGNORE_CASE)
    private val res1080Pattern = Regex("""\b1080p\b""", RegexOption.IGNORE_CASE)
    private val res720Pattern = Regex("""\b720p\b""", RegexOption.IGNORE_CASE)
    private val res480Pattern = Regex("""\b480p\b""", RegexOption.IGNORE_CASE)
    private val res4kNamePattern = Regex("""\b(?:4k|uhd)\b""", RegexOption.IGNORE_CASE)
    private val resSdPattern = Regex("""\bsd\b""", RegexOption.IGNORE_CASE)
    private val notReadyPattern = Regex(
        """⏳|\buncached\b|\bnot[\s-]+cached\b|\[\s*[a-z]{2,3}\+?[\s-]+download\s*\]""",
        RegexOption.IGNORE_CASE
    )
    internal val serverOrigins = setOf(
        SourceOrigin.JELLYFIN, SourceOrigin.EMBY, SourceOrigin.PLEX, SourceOrigin.WEBDAV
    )
    private const val ABOVE_TARGET_RANK = 10_000

    private val atmosPattern = Regex("""\batmos\b""", RegexOption.IGNORE_CASE)
    private val trueHdPattern = Regex("""\btruehd\b""", RegexOption.IGNORE_CASE)
    private val dtsHdPattern = Regex("""\bdts[\s._-]*(?:hd|ma|x)\b""", RegexOption.IGNORE_CASE)
    private val dtsPattern = Regex("""\bdts\b""", RegexOption.IGNORE_CASE)
    private val eac3Pattern = Regex("""\b(?:dd\+|ddp|e-?ac-?3)\b""", RegexOption.IGNORE_CASE)
    private val ac3Pattern = Regex("""\b(?:ac-?3|dd5\.1|5\.1)\b""", RegexOption.IGNORE_CASE)
    private val surround71Pattern = Regex("""\b7\.1\b""")
    private val aacPattern = Regex("""\baac\b""", RegexOption.IGNORE_CASE)

    private val sizeTextPattern = Regex("""\b(\d+(?:\.\d+)?)\s*(TB|GB|MB|TiB|GiB|MiB)\b""", RegexOption.IGNORE_CASE)

    private fun searchableText(source: StreamSource): String = buildString {
        append(source.qualityBadges.joinToString(" "))
        append(' ')
        append(source.title)
        if (!source.subtitle.isNullOrBlank()) {
            append(' ')
            append(source.subtitle)
        }
        if (!source.fileName.isNullOrBlank()) {
            append(' ')
            append(source.fileName)
        }
    }

    /** A stated pixel count wins: "4K" or "UHD" often describes the master a 1080p file came from. */
    private fun resolutionLabel(text: String): String? = when {
        res2160Pattern.containsMatchIn(text) -> "4K"
        res1080Pattern.containsMatchIn(text) -> "1080p"
        res720Pattern.containsMatchIn(text) -> "720p"
        res480Pattern.containsMatchIn(text) -> "480p"
        res4kNamePattern.containsMatchIn(text) -> "4K"
        resSdPattern.containsMatchIn(text) -> "480p"
        else -> null
    }

    fun extractBadges(source: StreamSource): HonestSourceBadges {
        val combined = searchableText(source)
        val codecTags = CodecLearning.extractCodecTags(source)

        val resolution = resolutionLabel(combined)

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

    fun resolutionHeight(source: StreamSource): Int =
        when (resolutionLabel(searchableText(source))) {
            "4K" -> 2160
            "1080p" -> 1080
            "720p" -> 720
            "480p" -> 480
            else -> 0
        }

    /**
     * False for hash sources not confirmed cached, and for links whose own text says the file
     * still has to be downloaded (a link alone does not prove it is ready).
     */
    fun isReady(source: StreamSource): Boolean =
        source.isCached && (source.url.isNullOrBlank() || !notReadyPattern.containsMatchIn(searchableText(source)))

    /**
     * Sort key for [DeviceSourceFilter.preferredQuality], lower first: 0 is the wanted
     * resolution, then lower ones (nearest first), then higher ones, then unknown. The device
     * cap limits the wanted resolution. A personal server that does not state a resolution is
     * not demoted.
     */
    fun qualityRank(source: StreamSource, filter: DeviceSourceFilter): Int {
        val preference = filter.preferredQuality ?: return 0
        val height = resolutionHeight(source)
        if (height == 0) return if (source.origin in serverOrigins) 0 else Int.MAX_VALUE
        val target = minOf(preference.height, filter.maxResolutionCap.maxHeight)
        return if (height <= target) target - height else ABOVE_TARGET_RANK + height - target
    }

    /** True when nothing that is still loading could be a better quality than [source]. */
    fun isAtPreferredQuality(source: StreamSource, filter: DeviceSourceFilter): Boolean =
        filter.preferredQuality == null || (isReady(source) && qualityRank(source, filter) == 0)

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
        deviceFilter: DeviceSourceFilter,
        orderDecided: Boolean = false,
        sameAsLastEpisode: Boolean = false
    ): SourceSelectionReason {
        if (sameAsLastEpisode) return SourceSelectionReason.SAME_AS_LAST_EPISODE
        if (orderDecided) return SourceSelectionReason.YOUR_ORDER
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
        if (isReady(chosen) && preferredService != null && chosen.origin == preferredService) {
            return SourceSelectionReason.PREFERRED_CACHED
        }
        // "Best quality" is only true when the highest resolution is what was asked for.
        val wantsLower = deviceFilter.preferredQuality != null &&
            deviceFilter.preferredQuality != PreferredQuality.HIGHEST
        if (isReady(chosen) && !wantsLower) return SourceSelectionReason.CACHED_BEST_QUALITY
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
