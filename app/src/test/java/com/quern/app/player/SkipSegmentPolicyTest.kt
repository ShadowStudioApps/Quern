package com.quern.app.player

import com.quern.app.data.metadata.DetectedSkipSegments
import com.quern.app.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkipSegmentPolicyTest {

    @Test
    fun computeSkipSeekTargetClampsSafelyBeforeEof() {
        // Normal intro end inside a 45-minute episode
        assertEquals(105_000L, SkipSegmentPolicy.computeSkipSeekTarget(105_000L, 2_700_000L))
        // Intro end past duration must clamp to duration - 2000ms (fixes previous coerceAtLeast bug)
        assertEquals(58_000L, SkipSegmentPolicy.computeSkipSeekTarget(90_000L, 60_000L))
        // Unknown duration (0L) preserves markerEnd safely
        assertEquals(90_000L, SkipSegmentPolicy.computeSkipSeekTarget(90_000L, 0L))
    }

    @Test
    fun resolveEffectiveSegmentsRejectsOutOfRangeMarkersWithoutSyntheticOutro() {
        val badIntroDb = DetectedSkipSegments(
            introStartMs = 3_000_000L, // Past 40m episode duration
            introEndMs = 3_100_000L,
            outroStartMs = 2_900_000L,
            outroEndMs = 2_950_000L
        )
        val resolved = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = null,
            introDbSegments = badIntroDb,
            mediaType = MediaType.SERIES,
            durationMs = 2_400_000L // 40m
        )
        // Out-of-range intro and outro are discarded cleanly without fabricating fallback markers
        assertNull(resolved.introStartMs)
        assertNull(resolved.introEndMs)
        assertNull(resolved.outroStartMs)
        assertNull(resolved.outroEndMs)
    }

    @Test
    fun fixtureWithAbsentSegmentsAndChaptersShowsNeitherSkipIntroNorSegmentOutroCard() {
        val durationMs = 2_700_000L // 45m episode fixture
        val resolved = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = null,
            introDbSegments = null,
            mediaType = MediaType.SERIES,
            durationMs = durationMs
        )
        assertTrue(resolved.isEmpty)

        // Probe start, mid, and late credits timestamps across the entire episode
        val probePositions = listOf(0L, 15_000L, 60_000L, 1_350_000L, durationMs - 45_000L, durationMs - 5_000L)
        for (pos in probePositions) {
            val showIntro = SkipSegmentPolicy.shouldShowSkipIntro(
                skipIntroEnabled = true,
                isPlaying = true,
                introDismissed = false,
                showingSkipRecap = false,
                inIntroWindow = SkipSegmentPolicy.isInRange(pos, resolved.introStartMs, resolved.introEndMs),
                hasBlockingModal = false
            )
            val showOutroCard = SkipSegmentPolicy.shouldShowSkipOutroCard(
                hasNextEpisode = true,
                skipOutroEnabled = true,
                finishEpisodeAndStop = false,
                inOutroWindow = SkipSegmentPolicy.isInOutroWindow(pos, resolved.outroStartMs, resolved.outroEndMs),
                nextEpisodeCancelled = false,
                hasBlockingModal = false
            )
            assertFalse("Skip Intro must stay hidden at ${pos}ms when no markers exist", showIntro)
            assertFalse("Segment-triggered Up Next card must stay hidden at ${pos}ms when no markers exist", showOutroCard)
        }
    }

    @Test
    fun skipIntroAndRecapHideWhilePausedAndReturnOnResumeInsideWindow() {
        val introStartMs = 6_000L
        val introEndMs = 105_000L
        val positionInsideIntro = 35_000L
        val inWindow = SkipSegmentPolicy.isInRange(positionInsideIntro, introStartMs, introEndMs)

        // Playing inside intro window -> visible
        assertTrue(
            SkipSegmentPolicy.shouldShowSkipIntro(
                skipIntroEnabled = true,
                isPlaying = true,
                introDismissed = false,
                showingSkipRecap = false,
                inIntroWindow = inWindow,
                hasBlockingModal = false
            )
        )
        // Paused inside intro window -> hidden so it cannot overlap pause overlay or steal focus
        assertFalse(
            SkipSegmentPolicy.shouldShowSkipIntro(
                skipIntroEnabled = true,
                isPlaying = false,
                introDismissed = false,
                showingSkipRecap = false,
                inIntroWindow = inWindow,
                hasBlockingModal = false
            )
        )
        // Resumed still inside intro window -> visible again
        assertTrue(
            SkipSegmentPolicy.shouldShowSkipIntro(
                skipIntroEnabled = true,
                isPlaying = true,
                introDismissed = false,
                showingSkipRecap = false,
                inIntroWindow = inWindow,
                hasBlockingModal = false
            )
        )
        // Same pause/resume rule for Skip Recap
        assertFalse(
            SkipSegmentPolicy.shouldShowSkipRecap(
                skipIntroEnabled = true,
                isPlaying = false,
                recapDismissed = false,
                inRecapWindow = true,
                hasBlockingModal = false
            )
        )
        assertTrue(
            SkipSegmentPolicy.shouldShowSkipRecap(
                skipIntroEnabled = true,
                isPlaying = true,
                recapDismissed = false,
                inRecapWindow = true,
                hasBlockingModal = false
            )
        )
    }

    @Test
    fun isolatedAutoPlayNextOffPreventsAutomaticAdvancementDuringOutroAndAtEpisodeEnd() {
        // Outro card still appears for manual Play Now when skipOutroEnabled is true
        val showCard = SkipSegmentPolicy.shouldShowSkipOutroCard(
            hasNextEpisode = true,
            skipOutroEnabled = true,
            finishEpisodeAndStop = false,
            inOutroWindow = true,
            nextEpisodeCancelled = false,
            hasBlockingModal = false
        )
        assertTrue(showCard)

        // Countdown reaching 0 must NOT auto-advance when autoPlayNext is false
        assertFalse(
            SkipSegmentPolicy.shouldAutoTriggerNextEpisode(
                showNextEpisodeCard = showCard,
                autoPlayNext = false,
                finishEpisodeAndStop = false,
                nextEpisodeCancelled = false,
                nextEpisodeTriggered = false,
                countdownRemaining = 0
            )
        )

        // STATE_ENDED must also NOT auto-advance when autoPlayNext is false
        assertFalse(
            HomeFeaturesPolicy.shouldAutoPlayNextEpisode(
                autoPlaySettingEnabled = false,
                hasNextEpisode = true,
                nextEpisodeCancelled = false,
                finishEpisodeAndStop = false
            )
        )
    }

    @Test
    fun resolveEffectiveSegmentsPrefersChaptersOverIntroDbAndPreservesMoviesWithNoOutro() {
        val chapters = DetectedSkipSegments(introStartMs = 10_000L, introEndMs = 80_000L)
        val introDb = DetectedSkipSegments(introStartMs = 12_000L, introEndMs = 85_000L, outroStartMs = 5_000_000L, outroEndMs = 5_100_000L)
        val resolved = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = chapters,
            introDbSegments = introDb,
            mediaType = MediaType.MOVIE,
            durationMs = 5_400_000L
        )
        assertEquals(10_000L, resolved.introStartMs)
        assertEquals(80_000L, resolved.introEndMs)
        assertEquals(5_000_000L, resolved.outroStartMs)
        assertEquals(5_100_000L, resolved.outroEndMs)
    }

    @Test
    fun skipOutroRespectsAutoPlayNextAndFinishEpisodeAndStop() {
        // Hidden when Finish Episode & Stop is armed
        assertFalse(
            SkipSegmentPolicy.shouldShowSkipOutroCard(
                hasNextEpisode = true,
                skipOutroEnabled = true,
                finishEpisodeAndStop = true,
                inOutroWindow = true,
                nextEpisodeCancelled = false,
                hasBlockingModal = false
            )
        )
        // Visible when Finish Episode & Stop is off, even if autoPlayNext is off (manual Play Now)
        assertTrue(
            SkipSegmentPolicy.shouldShowSkipOutroCard(
                hasNextEpisode = true,
                skipOutroEnabled = true,
                finishEpisodeAndStop = false,
                inOutroWindow = true,
                nextEpisodeCancelled = false,
                hasBlockingModal = false
            )
        )
        // Auto-trigger blocked when autoPlayNext is false
        assertFalse(
            SkipSegmentPolicy.shouldAutoTriggerNextEpisode(
                showNextEpisodeCard = true,
                autoPlayNext = false,
                finishEpisodeAndStop = false,
                nextEpisodeCancelled = false,
                nextEpisodeTriggered = false,
                countdownRemaining = 0
            )
        )
        // Auto-trigger blocked when finishEpisodeAndStop is true
        assertFalse(
            SkipSegmentPolicy.shouldAutoTriggerNextEpisode(
                showNextEpisodeCard = true,
                autoPlayNext = true,
                finishEpisodeAndStop = true,
                nextEpisodeCancelled = false,
                nextEpisodeTriggered = false,
                countdownRemaining = 0
            )
        )
        // Auto-trigger fires only when all conditions allow it
        assertTrue(
            SkipSegmentPolicy.shouldAutoTriggerNextEpisode(
                showNextEpisodeCard = true,
                autoPlayNext = true,
                finishEpisodeAndStop = false,
                nextEpisodeCancelled = false,
                nextEpisodeTriggered = false,
                countdownRemaining = 0
            )
        )
    }
}
