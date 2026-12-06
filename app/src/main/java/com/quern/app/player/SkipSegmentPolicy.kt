package com.quern.app.player

import com.quern.app.data.local.SeriesSkipTimings
import com.quern.app.data.metadata.DetectedSkipSegments
import com.quern.app.data.metadata.MediaChapter
import com.quern.app.domain.model.MediaType

/**
 * Pure, unit-testable skip segment resolution and action policy for Recap, Intro, and Outro.
 * Guarantees:
 * - Out-of-range or reversed timestamps are rejected instead of breaking playback.
 * - Skip seek targets are clamped safely inside [0, durationMs - 2000] so seeking never jumps past EOF.
 * - Skip Outro respects both `autoPlayNext` and `finishEpisodeAndStop`.
 */
object SkipSegmentPolicy {
    private const val SEEK_EOF_GUARD_MS = 2_000L
    private const val FALLBACK_OUTRO_MIN_DURATION_MS = 10L * 60L * 1_000L
    private const val FALLBACK_OUTRO_LEAD_MS = 45_000L
    private const val FALLBACK_OUTRO_RATIO = 0.95
    private const val SERIES_INTRO_MAX_END_RATIO = 0.20
    private const val MAX_CHAPTER_LABEL_CHARS = 24
    private val genericChapterNamePattern = Regex(
        """^(?:chapter|ch\.?|part|scene|track|title|فصل|الفصل)?\s*\d+(?:\s*[:.\-]\s*\d+)*$""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Opt-in privacy gate for IntroDB lookups. When [introDbLookupEnabled] is false,
     * [fetch] is never invoked and null is returned so zero requests are sent to introdb.app.
     */
    suspend fun fetchIntroDbSegmentsIfEnabled(
        introDbLookupEnabled: Boolean,
        fetch: suspend () -> DetectedSkipSegments?
    ): DetectedSkipSegments? = if (introDbLookupEnabled) fetch() else null

    /**
     * Computes a fallback outro window for series episodes when no real outro/credits marker exists:
     * starts at min(duration - 45 s, 0.95 * duration) when [mediaType] is SERIES, [hasNextEpisode]
     * is true, and [durationMs] >= 10 minutes. Returns null otherwise.
     */
    fun fallbackOutroWindow(
        mediaType: MediaType,
        durationMs: Long,
        hasNextEpisode: Boolean
    ): Pair<Long, Long>? {
        if (mediaType != MediaType.SERIES || !hasNextEpisode || durationMs < FALLBACK_OUTRO_MIN_DURATION_MS) {
            return null
        }
        val startMs = minOf(
            durationMs - FALLBACK_OUTRO_LEAD_MS,
            (durationMs * FALLBACK_OUTRO_RATIO).toLong()
        ).coerceIn(0L, durationMs - 1L)
        return startMs to durationMs
    }

    /**
     * Validates a series-level manual intro mark against the current episode's duration:
     * only applies if the intro end falls within the first 20% of the episode duration.
     */
    fun isValidSeriesIntroMark(startMs: Long?, endMs: Long?, durationMs: Long): Boolean {
        if (startMs == null || endMs == null || startMs < 0L || endMs <= startMs) return false
        if (durationMs <= 0L) return false
        val maxAllowedEndMs = (durationMs * SERIES_INTRO_MAX_END_RATIO).toLong()
        return endMs <= maxAllowedEndMs && canMarkManualIntroPosition(endMs, durationMs)
    }

    /**
     * Resolves effective skip segments in strict priority order:
     * 1. Saved manual timings (existing data only)
     * 2. File chapters (ID3 + MKV reader) / stream-provided ranges
     * 3. IntroDB for this episode (respecting no_recap / no_intro / no_outro)
     * 4. IntroDB borrowed from sibling episodes (already merged into [introDbSegments] when allowed)
     * 5. Fallback outro (only when no_outro is false)
     */
    fun resolveEffectiveSegments(
        requestIntroStartMs: Long?,
        requestIntroEndMs: Long?,
        requestOutroStartMs: Long?,
        requestOutroEndMs: Long?,
        chapterSegments: DetectedSkipSegments?,
        introDbSegments: DetectedSkipSegments?,
        mediaType: MediaType,
        durationMs: Long,
        episodeIntroTimings: SeriesSkipTimings? = null,
        seriesIntroTimings: SeriesSkipTimings? = null,
        hasNextEpisode: Boolean = false
    ): DetectedSkipSegments {
        val suppressRecap = introDbSegments?.noRecap == true
        val suppressIntro = introDbSegments?.noIntro == true
        val suppressOutro = introDbSegments?.noOutro == true

        val recap = firstValidRange(
            listOfNotNull(
                chapterSegments?.recapStartMs to chapterSegments?.recapEndMs,
                if (!suppressRecap) introDbSegments?.recapStartMs to introDbSegments?.recapEndMs else null
            ),
            durationMs = durationMs
        )

        val savedManualIntro = episodeIntroTimings?.takeIf {
            mediaType == MediaType.SERIES && canMarkManualIntroEnd(it.introStartMs, it.introEndMs, durationMs)
        }?.let { requireNotNull(it.introStartMs) to requireNotNull(it.introEndMs) }
            ?: seriesIntroTimings?.takeIf {
                mediaType == MediaType.SERIES && isValidSeriesIntroMark(it.introStartMs, it.introEndMs, durationMs)
            }?.let { requireNotNull(it.introStartMs) to requireNotNull(it.introEndMs) }

        val intro = savedManualIntro ?: firstValidRange(
            listOfNotNull(
                chapterSegments?.introStartMs to chapterSegments?.introEndMs,
                requestIntroStartMs to requestIntroEndMs,
                if (!suppressIntro) introDbSegments?.introStartMs to introDbSegments?.introEndMs else null
            ),
            durationMs = durationMs
        )

        val realOutro = firstValidOutro(
            listOfNotNull(
                chapterSegments?.outroStartMs to chapterSegments?.outroEndMs,
                requestOutroStartMs to requestOutroEndMs,
                if (!suppressOutro) introDbSegments?.outroStartMs to introDbSegments?.outroEndMs else null
            ),
            durationMs = durationMs
        )
        val fallbackOutro = if (realOutro == null && !suppressOutro) {
            fallbackOutroWindow(
                mediaType = mediaType,
                durationMs = durationMs,
                hasNextEpisode = hasNextEpisode
            )
        } else {
            null
        }
        val outro = realOutro ?: fallbackOutro

        return DetectedSkipSegments(
            recapStartMs = recap?.first,
            recapEndMs = recap?.second,
            introStartMs = intro?.first,
            introEndMs = intro?.second,
            outroStartMs = outro?.first,
            outroEndMs = outro?.second,
            isFallbackOutro = realOutro == null && fallbackOutro != null,
            noRecap = suppressRecap,
            noIntro = suppressIntro,
            noOutro = suppressOutro
        )
    }

    enum class PlayerSegmentLabel {
        RECAP,
        INTRO,
        CREDITS,
        MAIN
    }

    data class SegmentDisplay(
        val customChapterName: String? = null,
        val label: PlayerSegmentLabel? = null
    ) {
        val isVisible: Boolean get() = customChapterName != null || label != null
    }

    fun isGenericChapterName(rawTitle: String?): Boolean {
        val trimmed = rawTitle?.trim()?.takeIf { it.isNotEmpty() } ?: return true
        return genericChapterNamePattern.matches(trimmed)
    }

    /**
     * Formats a chapter name for the seek bar label: trimmed, max 24 chars, or null if empty/generic.
     */
    fun formatChapterDisplayName(rawTitle: String?): String? {
        val trimmed = rawTitle?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (isGenericChapterName(trimmed)) return null
        return if (trimmed.length > MAX_CHAPTER_LABEL_CHARS) {
            trimmed.take(MAX_CHAPTER_LABEL_CHARS).trimEnd()
        } else {
            trimmed
        }
    }

    /**
     * Returns true when [segments] contains at least one real (non-fallback) segment.
     */
    fun hasRealSegments(segments: DetectedSkipSegments): Boolean {
        val hasRecap = segments.recapStartMs != null && segments.recapEndMs != null &&
            segments.recapEndMs > segments.recapStartMs
        val hasIntro = segments.introStartMs != null && segments.introEndMs != null &&
            segments.introEndMs > segments.introStartMs
        val hasRealOutro = !segments.isFallbackOutro && segments.outroStartMs != null &&
            (segments.outroEndMs == null || segments.outroEndMs > segments.outroStartMs)
        return hasRecap || hasIntro || hasRealOutro
    }

    /**
     * Maps ([durationMs], [segments], [chapters]) to sorted, deduplicated seek-bar marker fractions in (0f, 1f).
     * Includes recap end, intro start, intro end, real outro start, and (when the file has named chapters)
     * every chapter start. Skips boundaries at/outside 0 or [durationMs] and ignores fallback-estimated outro.
     */
    fun computeSegmentMarkerFractions(
        durationMs: Long,
        segments: DetectedSkipSegments,
        chapters: List<MediaChapter> = emptyList()
    ): List<Float> {
        if (durationMs <= 0L) return emptyList()
        val boundariesMs = ArrayList<Long>(4 + chapters.size)
        if (segments.recapStartMs != null && segments.recapEndMs != null &&
            segments.recapEndMs > segments.recapStartMs
        ) {
            boundariesMs += segments.recapEndMs
        }
        if (segments.introStartMs != null && segments.introEndMs != null &&
            segments.introEndMs > segments.introStartMs
        ) {
            boundariesMs += segments.introStartMs
            boundariesMs += segments.introEndMs
        }
        if (!segments.isFallbackOutro && segments.outroStartMs != null &&
            (segments.outroEndMs == null || segments.outroEndMs > segments.outroStartMs)
        ) {
            boundariesMs += segments.outroStartMs
        }
        val hasNamedChapters = chapters.any { formatChapterDisplayName(it.title) != null }
        if (hasNamedChapters) {
            for (ch in chapters) {
                boundariesMs += ch.startMs
            }
        }
        return boundariesMs
            .asSequence()
            .filter { it in 1L until durationMs }
            .distinct()
            .sorted()
            .map { (it.toDouble() / durationMs.toDouble()).toFloat().coerceIn(0f, 1f) }
            .distinct()
            .toList()
    }

    /**
     * Resolves the active segment label for [positionMs] when the title has at least one real segment.
     * Returns null when there are no real segments (including when only a fallback outro exists).
     */
    fun resolveSegmentLabel(
        positionMs: Long,
        segments: DetectedSkipSegments
    ): PlayerSegmentLabel? {
        if (!hasRealSegments(segments)) return null
        if (isInRange(positionMs, segments.recapStartMs, segments.recapEndMs)) {
            return PlayerSegmentLabel.RECAP
        }
        if (isInRange(positionMs, segments.introStartMs, segments.introEndMs)) {
            return PlayerSegmentLabel.INTRO
        }
        if (!segments.isFallbackOutro && isInOutroWindow(positionMs, segments.outroStartMs, segments.outroEndMs)) {
            return PlayerSegmentLabel.CREDITS
        }
        return PlayerSegmentLabel.MAIN
    }

    /**
     * Resolves the seek-bar label for [positionMs]: prefers the current chapter's formatted name when
     * non-empty and non-generic (e.g. not "Chapter 01"), falling back to Recap / Intro / Credits / Main.
     */
    fun resolveChapterOrSegmentDisplay(
        positionMs: Long,
        segments: DetectedSkipSegments,
        chapters: List<MediaChapter> = emptyList()
    ): SegmentDisplay? {
        val currentChapter = findChapterAt(positionMs, chapters)
        val formattedChapter = currentChapter?.let { formatChapterDisplayName(it.title) }
        if (formattedChapter != null) {
            return SegmentDisplay(customChapterName = formattedChapter)
        }
        val segLabel = resolveSegmentLabel(positionMs, segments)
        if (segLabel != null) {
            return SegmentDisplay(label = segLabel)
        }
        val hasAnyNamedChapter = chapters.any { formatChapterDisplayName(it.title) != null }
        return if (hasAnyNamedChapter) SegmentDisplay(label = PlayerSegmentLabel.MAIN) else null
    }

    private fun findChapterAt(positionMs: Long, chapters: List<MediaChapter>): MediaChapter? {
        if (chapters.isEmpty() || positionMs < 0L) return null
        for (i in chapters.indices) {
            val ch = chapters[i]
            val end = ch.endMs ?: chapters.getOrNull(i + 1)?.startMs
            if (positionMs >= ch.startMs && (end == null || positionMs < end)) {
                return ch
            }
        }
        return null
    }

    /**
     * Clamps a skip target safely inside the stream duration so seeking never overshoots EOF.
     */
    fun computeSkipSeekTarget(markerEndMs: Long, durationMs: Long): Long {
        val cleanEnd = markerEndMs.coerceAtLeast(0L)
        return if (durationMs > SEEK_EOF_GUARD_MS) {
            cleanEnd.coerceAtMost(durationMs - SEEK_EOF_GUARD_MS)
        } else {
            cleanEnd
        }
    }

    fun canMarkManualIntroPosition(positionMs: Long, durationMs: Long): Boolean =
        positionMs >= 0L && durationMs > SEEK_EOF_GUARD_MS && positionMs <= durationMs - SEEK_EOF_GUARD_MS

    fun canMarkManualIntroEnd(startMs: Long?, endMs: Long?, durationMs: Long): Boolean =
        startMs != null && startMs >= 0L && endMs != null && endMs > startMs &&
            canMarkManualIntroPosition(endMs, durationMs)

    fun isInRange(positionMs: Long, startMs: Long?, endMs: Long?): Boolean {
        if (startMs == null || endMs == null || endMs <= startMs) return false
        return positionMs in startMs..endMs
    }

    fun isInOutroWindow(positionMs: Long, outroStartMs: Long?, outroEndMs: Long?): Boolean {
        if (outroStartMs == null) return false
        if (outroEndMs != null && outroEndMs <= outroStartMs) return false
        return positionMs >= outroStartMs && (outroEndMs == null || positionMs <= outroEndMs)
    }

    fun shouldShowSkipRecap(
        skipIntroEnabled: Boolean,
        isPlaying: Boolean,
        recapDismissed: Boolean,
        inRecapWindow: Boolean,
        hasBlockingModal: Boolean
    ): Boolean = skipIntroEnabled &&
        isPlaying &&
        !recapDismissed &&
        inRecapWindow &&
        !hasBlockingModal

    fun shouldShowSkipIntro(
        skipIntroEnabled: Boolean,
        isPlaying: Boolean,
        introDismissed: Boolean,
        showingSkipRecap: Boolean,
        inIntroWindow: Boolean,
        hasBlockingModal: Boolean
    ): Boolean = skipIntroEnabled &&
        isPlaying &&
        !introDismissed &&
        !showingSkipRecap &&
        inIntroWindow &&
        !hasBlockingModal

    fun shouldShowSkipOutroCard(
        hasNextEpisode: Boolean,
        skipOutroEnabled: Boolean,
        finishEpisodeAndStop: Boolean,
        inOutroWindow: Boolean,
        nextEpisodeCancelled: Boolean,
        hasBlockingModal: Boolean
    ): Boolean = hasNextEpisode &&
        skipOutroEnabled &&
        !finishEpisodeAndStop &&
        inOutroWindow &&
        !nextEpisodeCancelled &&
        !hasBlockingModal

    fun shouldAutoTriggerNextEpisode(
        showNextEpisodeCard: Boolean,
        autoPlayNext: Boolean,
        finishEpisodeAndStop: Boolean,
        nextEpisodeCancelled: Boolean,
        nextEpisodeTriggered: Boolean,
        countdownRemaining: Int
    ): Boolean = showNextEpisodeCard &&
        autoPlayNext &&
        !finishEpisodeAndStop &&
        !nextEpisodeCancelled &&
        !nextEpisodeTriggered &&
        countdownRemaining <= 0

    private fun firstValidRange(
        candidates: List<Pair<Long?, Long?>>,
        durationMs: Long
    ): Pair<Long, Long>? {
        for ((rawStart, rawEnd) in candidates) {
            val start = rawStart?.takeIf { it >= 0L } ?: continue
            val end = rawEnd?.takeIf { it > start } ?: continue
            if (durationMs > 0L) {
                if (start >= durationMs) continue
                val clampedEnd = end.coerceAtMost(durationMs)
                if (clampedEnd <= start) continue
                return start to clampedEnd
            }
            return start to end
        }
        return null
    }

    private fun firstValidOutro(
        candidates: List<Pair<Long?, Long?>>,
        durationMs: Long
    ): Pair<Long, Long?>? {
        for ((rawStart, rawEnd) in candidates) {
            val start = rawStart?.takeIf { it >= 0L } ?: continue
            if (durationMs > 0L && start >= durationMs) continue
            val validEnd = rawEnd?.takeIf { it > start }?.let { end ->
                if (durationMs > 0L) end.coerceAtMost(durationMs).takeIf { it > start } else end
            }
            return start to validEnd
        }
        return null
    }
}
