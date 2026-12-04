package com.quern.app.player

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

    fun resolveEffectiveSegments(
        requestIntroStartMs: Long?,
        requestIntroEndMs: Long?,
        requestOutroStartMs: Long?,
        requestOutroEndMs: Long?,
        chapterSegments: DetectedSkipSegments?,
        introDbSegments: DetectedSkipSegments?,
        mediaType: MediaType,
        durationMs: Long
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
        )
        val outro = firstValidOutro(
            listOf(
                requestOutroStartMs to requestOutroEndMs,
                chapterSegments?.outroStartMs to chapterSegments?.outroEndMs,
                introDbSegments?.outroStartMs to introDbSegments?.outroEndMs
            ),
            durationMs = durationMs
        )

        return DetectedSkipSegments(
            recapStartMs = recap?.first,
            recapEndMs = recap?.second,
            introStartMs = intro?.first,
            introEndMs = intro?.second,
            outroStartMs = outro?.first,
            outroEndMs = outro?.second
        )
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
