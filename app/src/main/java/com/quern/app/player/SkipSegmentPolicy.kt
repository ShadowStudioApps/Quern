package com.quern.app.player

import com.quern.app.data.local.SeriesSkipTimings
import com.quern.app.data.metadata.DetectedSkipSegments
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
        val recap = firstValidRange(
            listOf(
                chapterSegments?.recapStartMs to chapterSegments?.recapEndMs,
                introDbSegments?.recapStartMs to introDbSegments?.recapEndMs
            ),
            durationMs = durationMs
        )
        val intro = firstValidRange(
            listOf(
                requestIntroStartMs to requestIntroEndMs,
                chapterSegments?.introStartMs to chapterSegments?.introEndMs,
                introDbSegments?.introStartMs to introDbSegments?.introEndMs
            ),
            durationMs = durationMs
        ) ?: episodeIntroTimings?.takeIf {
            mediaType == MediaType.SERIES && canMarkManualIntroEnd(it.introStartMs, it.introEndMs, durationMs)
        }?.let { requireNotNull(it.introStartMs) to requireNotNull(it.introEndMs) }
            ?: seriesIntroTimings?.takeIf {
                mediaType == MediaType.SERIES && isValidSeriesIntroMark(it.introStartMs, it.introEndMs, durationMs)
            }?.let { requireNotNull(it.introStartMs) to requireNotNull(it.introEndMs) }
        val realOutro = firstValidOutro(
            listOf(
                requestOutroStartMs to requestOutroEndMs,
                chapterSegments?.outroStartMs to chapterSegments?.outroEndMs,
                introDbSegments?.outroStartMs to introDbSegments?.outroEndMs
            ),
            durationMs = durationMs
        )
        val fallbackOutro = if (realOutro == null) {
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
            isFallbackOutro = realOutro == null && fallbackOutro != null
        )
    }

    enum class PlayerSegmentLabel {
        RECAP,
        INTRO,
        CREDITS,
        MAIN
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
     * Maps ([durationMs], [segments]) to sorted, deduplicated seek-bar marker fractions in (0f, 1f).
     * Includes recap end, intro start, intro end, and real outro start.
     * Skips boundaries at/outside 0 or [durationMs] and ignores fallback-estimated outro windows.
     */
    fun computeSegmentMarkerFractions(
        durationMs: Long,
        segments: DetectedSkipSegments
    ): List<Float> {
        if (durationMs <= 0L) return emptyList()
        val boundariesMs = ArrayList<Long>(4)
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
