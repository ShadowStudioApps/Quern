package com.quern.app.data

import com.quern.app.data.local.RememberedSeriesSource
import com.quern.app.domain.model.StreamSource
import java.util.Locale

/**
 * Pure helper for remembering the last source that actually played for a series
 * and matching it across episodes without storing any URLs.
 */
object SeriesSourceMatcher {
    const val TIER_NONE = 0
    const val TIER_BINGE_GROUP = 1
    const val TIER_RELEASE_MATCH = 2
    const val TIER_ADDON_RESOLUTION = 3

    private val videoExtensionPattern = Regex(
        """\.(mkv|mp4|avi|m4v|ts|webm|mov)$""",
        RegexOption.IGNORE_CASE
    )
    private val trailingTagPattern = Regex("""(?:\s*\[[^\]]*]|\s*\([^)]*\))+$""")
    private val releaseGroupPattern = Regex("""-([A-Za-z0-9][A-Za-z0-9._]{1,19})$""")
    private val fileNameHintPattern = Regex(
        """\b(?:2160p|1080p|720p|480p|web[-._ ]?dl|web[-._ ]?rip|blu[-._ ]?ray|remux|hdtv|x264|x265|hevc|av1)\b""",
        RegexOption.IGNORE_CASE
    )

    private val nonGroupTokens = setOf(
        "dl", "rip", "hd", "ma", "x", "ray", "bluray", "bdrip", "brrip", "web", "webdl", "webrip",
        "hdtv", "tv", "cam", "hdcam", "ts", "hdts", "remux", "264", "265", "h264", "h265", "x264",
        "x265", "hevc", "avc", "av1", "10bit", "8bit", "hdr", "hdr10", "dv", "atmos", "ddp",
        "dd", "ac3", "eac3", "aac", "flac", "opus", "dts", "truehd", "proper", "repack", "internal",
        "extended", "uncut", "unrated", "multi", "dual", "sub", "subs", "dub", "eng", "ara"
    )

    /**
     * Extracts a release group suffix from a file name (e.g. `Show.S01E01.1080p.WEB-DL-GROUP.mkv`).
     * Returns null when the file name does not carry a plausible release group.
     */
    fun extractReleaseGroup(fileName: String?): String? {
        var cleaned = fileName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // Remove path segments if present.
        val slashIdx = maxOf(cleaned.lastIndexOf('/'), cleaned.lastIndexOf('\\'))
        if (slashIdx >= 0 && slashIdx < cleaned.lastIndex) {
            cleaned = cleaned.substring(slashIdx + 1)
        }
        cleaned = videoExtensionPattern.replace(cleaned, "")
        cleaned = trailingTagPattern.replace(cleaned, "").trim()
        val match = releaseGroupPattern.find(cleaned) ?: return null
        val token = match.groupValues[1].trim('.', '_')
        if (token.length < 2) return null
        if (token.all { it.isDigit() }) return null
        if (token.lowercase(Locale.ROOT) in nonGroupTokens) return null
        return token
    }

    private val leadingFileBulletPattern = Regex("""^(?:📄|📁|🎬|🎥|💾|[•\-\s])+""")

    /**
     * Extracts a plausible original file name line from an addon description when [StreamSource.fileName]
     * is missing.
     */
    fun extractFileNameFromText(text: String?): String? {
        if (text.isNullOrBlank()) return null
        for (rawLine in text.lineSequence()) {
            val line = leadingFileBulletPattern.replace(rawLine.trim(), "").trim()
            if (line.length < 5) continue
            if (videoExtensionPattern.containsMatchIn(line)) return line
            if (!line.contains(' ') && fileNameHintPattern.containsMatchIn(line)) return line
        }
        return null
    }

    /** Returns the original file name to display and inspect, if available. */
    fun displayFileName(source: StreamSource): String? =
        source.fileName?.trim()?.takeIf { it.isNotEmpty() }
            ?: extractFileNameFromText(source.subtitle)

    /**
     * Builds a URL-free [RememberedSeriesSource] snapshot for persistence.
     * Returns null when the stream has no `addonId`.
     */
    fun snapshotFrom(
        source: StreamSource,
        nowMs: Long = System.currentTimeMillis()
    ): RememberedSeriesSource? {
        val addonId = source.addonId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val badges = HonestSourceInfo.extractBadges(source)
        val group = extractReleaseGroup(source.fileName)
            ?: extractReleaseGroup(extractFileNameFromText(source.subtitle))
        return RememberedSeriesSource(
            addonId = addonId,
            bingeGroup = source.bingeGroup?.trim()?.takeIf { it.isNotEmpty() },
            resolution = badges.resolution,
            hdr = badges.hdr,
            releaseGroup = group,
            updatedAt = nowMs
        )
    }

    /**
     * Match tier against [remembered], lower positive number is stronger:
     * - [TIER_BINGE_GROUP] (1): same addon + same `bingeGroup`
     * - [TIER_RELEASE_MATCH] (2): same addon + resolution + HDR + release group
     * - [TIER_ADDON_RESOLUTION] (3): same addon + resolution
     * - [TIER_NONE] (0): no match
     */
    fun matchTier(source: StreamSource, remembered: RememberedSeriesSource?): Int {
        if (remembered == null) return TIER_NONE
        val addonId = source.addonId?.trim()?.takeIf { it.isNotEmpty() } ?: return TIER_NONE
        if (addonId != remembered.addonId.trim()) return TIER_NONE

        val wantedBinge = remembered.bingeGroup?.trim()?.takeIf { it.isNotEmpty() }
        val actualBinge = source.bingeGroup?.trim()?.takeIf { it.isNotEmpty() }
        if (wantedBinge != null && actualBinge != null && wantedBinge == actualBinge) {
            return TIER_BINGE_GROUP
        }

        val wantedRes = remembered.resolution?.trim()?.takeIf { it.isNotEmpty() }
        val actualBadges = HonestSourceInfo.extractBadges(source)
        val actualRes = actualBadges.resolution
        if (wantedRes != null && actualRes != null && wantedRes.equals(actualRes, ignoreCase = true)) {
            val wantedGroup = remembered.releaseGroup?.trim()?.takeIf { it.isNotEmpty() }
            val actualGroup = extractReleaseGroup(source.fileName)
                ?: extractReleaseGroup(extractFileNameFromText(source.subtitle))
            val wantedHdr = remembered.hdr?.trim()?.takeIf { it.isNotEmpty() }
            val actualHdr = actualBadges.hdr?.trim()?.takeIf { it.isNotEmpty() }
            val hdrMatches = if (wantedHdr == null) actualHdr == null else wantedHdr.equals(actualHdr, ignoreCase = true)
            if (wantedGroup != null &&
                actualGroup != null &&
                wantedGroup.equals(actualGroup, ignoreCase = true) &&
                hdrMatches
            ) {
                return TIER_RELEASE_MATCH
            }
            return TIER_ADDON_RESOLUTION
        }

        return TIER_NONE
    }

    /**
     * Produces stable, duplicate-safe keys for a stream list without depending on list position,
     * so inserting late sources above a focused row never shifts its key.
     */
    fun stableStreamKeys(sources: List<StreamSource>): List<String> {
        val seenCounts = HashMap<String, Int>(sources.size)
        return sources.map { source ->
            val base = source.id.ifBlank { "${source.addonId.orEmpty()}_${source.origin.name}" }
            val count = (seenCounts[base] ?: 0) + 1
            seenCounts[base] = count
            if (count == 1) base else "$base#$count"
        }
    }
}
