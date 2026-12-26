package com.quern.app.data

import com.quern.app.domain.model.StreamSource

/**
 * Pure, client-only guards that prevent placeholder / sign-in-wall streams from being
 * auto-selected, auto-played, or rewarded in SourceMemory.
 */
object SourceStreamGuard {
    const val MIN_RUNTIME_FOR_DURATION_CHECK_MINUTES = 20
    const val MIN_VALID_DURATION_RATIO = 0.25
    private const val MAX_PLACEHOLDER_DURATION_MS = 10 * 60_000L
    const val MIN_SUCCESS_PLAYBACK_MS = 60_000L
    const val MIN_SUCCESS_RUNTIME_RATIO = 0.10
    const val MIN_SUCCESS_FLOOR_MS = 15_000L
    const val FINISHED_PROGRESS_RATIO = 0.92

    private val suspectTextPattern = Regex(
        """\b(?:sign[\s-]+in|log\s*in|not\s+configured|configure|expired|invalid|unauthorized|upgrade|subscribe|error|no\s+results)\b""",
        RegexOption.IGNORE_CASE
    )

    private val sizeTextPattern = Regex(
        """\b\d+(?:\.\d+)?\s*(?:TB|GB|MB|TiB|GiB|MiB)\b""",
        RegexOption.IGNORE_CASE
    )

    private val qualityTextPattern = Regex(
        """\b(?:2160p|1080p|720p|480p|360p|4K|UHD|HDR10\+?|HDR|DV|Dolby\s+Vision|REMUX|BluRay|Blu-Ray|BDRip|WEB-DL|WEBRip|HDTV|HEVC|x265|x264|H\.?265|H\.?264|AV1|10bit)\b""",
        RegexOption.IGNORE_CASE
    )

    private val fileNameExtensionPattern = Regex(
        """\S+\.(?:mkv|mp4|avi|mov|m4v|ts|m2ts|webm|flv|wmv)\b""",
        RegexOption.IGNORE_CASE
    )

    private val urlPattern = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val hoursMinutesPattern = Regex("""(\d+)\s*h(?:ours?)?(?:\s*(\d+)\s*m(?:in(?:utes?)?)?)?""", RegexOption.IGNORE_CASE)
    private val plainMinutesPattern = Regex("""(\d+)""")

    /**
     * Returns true when [text] contains any known placeholder / error / auth-wall phrase.
     */
    fun isSuspectText(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        return suspectTextPattern.containsMatchIn(text)
    }

    /**
     * Returns true when a stream's title or subtitle/description matches suspect placeholder phrases.
     */
    fun isSuspectStreamText(source: StreamSource): Boolean =
        isSuspectText(source.title) || isSuspectText(source.subtitle)

    /**
     * Returns true if the stream declares any size, resolution/quality info, or video file name.
     */
    fun hasStreamMetadata(source: StreamSource): Boolean {
        if (source.sizeBytes != null && source.sizeBytes > 0L) return true
        if (source.qualityBadges.isNotEmpty()) return true
        val combined = listOfNotNull(source.title, source.subtitle).joinToString(" ")
        if (combined.isBlank()) return false
        return sizeTextPattern.containsMatchIn(combined) ||
            qualityTextPattern.containsMatchIn(combined) ||
            fileNameExtensionPattern.containsMatchIn(combined)
    }

    /**
     * Returns true when [source] is suspect in the context of [allSourcesForTitle]:
     * either its title/description matches suspect phrases, OR it has no size, no resolution/quality
     * info, and no file name while at least one other stream for the same title does.
     */
    fun isSuspect(source: StreamSource, allSourcesForTitle: List<StreamSource>): Boolean {
        if (isSuspectStreamText(source)) return true
        if (hasStreamMetadata(source)) return false
        return allSourcesForTitle.any { sibling -> sibling !== source && hasStreamMetadata(sibling) }
    }

    /**
     * Returns the set of [StreamSource.id] values marked suspect within [allSourcesForTitle].
     */
    fun findSuspectSourceIds(allSourcesForTitle: List<StreamSource>): Set<String> {
        if (allSourcesForTitle.isEmpty()) return emptySet()
        val anyHasMetadata = allSourcesForTitle.any { hasStreamMetadata(it) }
        val result = HashSet<String>()
        for (source in allSourcesForTitle) {
            if (isSuspectStreamText(source) || (anyHasMetadata && !hasStreamMetadata(source))) {
                result += source.id
            }
        }
        return result
    }

    /**
     * Sanitizes a stream's title/subtitle for storage in SourceMemory without URLs or credentials.
     */
    fun sanitizeTitleForMemory(source: StreamSource): String =
        listOfNotNull(
            source.title.trim().takeIf { it.isNotBlank() },
            source.subtitle?.trim()?.takeIf { it.isNotBlank() }
        )
            .joinToString(" | ")
            .replace(urlPattern, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(200)

    /**
     * Parses a TMDB/addon runtime string (e.g. "124 min", "2h 4m", "95") into whole minutes.
     */
    fun parseRuntimeMinutes(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        hoursMinutesPattern.find(trimmed)?.let { match ->
            val hours = match.groupValues[1].toIntOrNull() ?: 0
            val mins = match.groupValues[2].toIntOrNull() ?: 0
            val total = hours * 60 + mins
            if (total > 0) return total
        }
        val plain = plainMinutesPattern.find(trimmed)?.groupValues?.get(1)?.toIntOrNull()
        return plain?.takeIf { it > 0 }
    }

    /**
     * Returns true when a known runtime is at least 20 minutes and the stream duration is strictly
     * under 25% of that expected runtime and under 10 minutes (a short placeholder/error clip).
     * The absolute cap keeps real parts of long episodes that were split into several files.
     */
    fun isStreamDurationTooShort(
        streamDurationMs: Long,
        expectedRuntimeMinutes: Int?
    ): Boolean {
        if (streamDurationMs <= 0L) return false
        if (expectedRuntimeMinutes == null || expectedRuntimeMinutes < MIN_RUNTIME_FOR_DURATION_CHECK_MINUTES) {
            return false
        }
        val expectedMs = expectedRuntimeMinutes * 60_000L
        val ratioLimitMs = (expectedMs * MIN_VALID_DURATION_RATIO).toLong()
        return streamDurationMs < minOf(ratioLimitMs, MAX_PLACEHOLDER_DURATION_MS)
    }

    /**
     * Minimum continuous playback time before SourceMemory records a source as a success:
     * 60 seconds, or 10% of the runtime for shorter titles (never less than 15 seconds).
     */
    fun requiredSuccessPlaybackMs(
        expectedRuntimeMinutes: Int?,
        streamDurationMs: Long = 0L
    ): Long {
        val referenceMs = when {
            expectedRuntimeMinutes != null && expectedRuntimeMinutes > 0 ->
                expectedRuntimeMinutes * 60_000L
            streamDurationMs > 0L -> streamDurationMs
            else -> 0L
        }
        if (referenceMs <= 0L) return MIN_SUCCESS_PLAYBACK_MS
        val tenPercentMs = (referenceMs * MIN_SUCCESS_RUNTIME_RATIO).toLong()
        return minOf(MIN_SUCCESS_PLAYBACK_MS, tenPercentMs).coerceAtLeast(MIN_SUCCESS_FLOOR_MS)
    }

    /**
     * Returns true only when the stream is not a rejected short placeholder and has played long
     * enough to confirm real playback.
     */
    fun shouldRecordPlaybackSuccess(
        playedMs: Long,
        streamDurationMs: Long,
        expectedRuntimeMinutes: Int?
    ): Boolean {
        if (isStreamDurationTooShort(streamDurationMs, expectedRuntimeMinutes)) return false
        return playedMs >= requiredSuccessPlaybackMs(expectedRuntimeMinutes, streamDurationMs)
    }

    /**
     * Returns true when saved playback progress has reached the finished threshold (>= 92% of duration).
     */
    fun isFinishedProgress(positionMs: Long, durationMs: Long): Boolean =
        durationMs > 0L && positionMs >= (durationMs * FINISHED_PROGRESS_RATIO).toLong()

    /**
     * Resolves the effective start position for playback:
     * - No progress (or <= 0) -> 0L
     * - Finished progress (position >= 92% of duration) -> 0L
     * - Partial progress -> saved [positionMs]
     */
    fun effectiveStartPositionMs(positionMs: Long, durationMs: Long): Long {
        if (positionMs <= 0L) return 0L
        if (isFinishedProgress(positionMs, durationMs)) return 0L
        return positionMs
    }
}
