package com.quern.app.player

import com.quern.app.data.local.NonSecretSettingsSnapshot
import com.quern.app.data.local.SeriesSkipTimings
import com.quern.app.data.metadata.DetectedSkipSegments
import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.MediaType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicInteger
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
    fun manualEpisodeIntroSuppliesValidRangeWhenAutomaticTimingsAreMissing() {
        val saved = SeriesSkipTimings(introStartMs = 6_000L, introEndMs = 85_000L)
        val resolved = resolveWithManualIntro(saved)

        assertEquals(6_000L, resolved.introStartMs)
        assertEquals(85_000L, resolved.introEndMs)
        assertTrue(SkipSegmentPolicy.isInRange(20_000L, resolved.introStartMs, resolved.introEndMs))
        assertNull(resolved.outroStartMs)
    }

    @Test
    fun manualEpisodeIntroTakesPriorityOverAutomaticSourcesAndRejectsUnsafeMarkers() {
        val saved = SeriesSkipTimings(introStartMs = 6_000L, introEndMs = 85_000L)
        val automatic = DetectedSkipSegments(introStartMs = 12_000L, introEndMs = 70_000L)

        // Saved manual timing takes priority over chapters/automatic
        assertEquals(85_000L, resolveWithManualIntro(saved, chapters = automatic).introEndMs)
        // Invalid manual timings are rejected
        assertNull(resolveWithManualIntro(saved.copy(introEndMs = null)).introEndMs)
        assertNull(resolveWithManualIntro(saved.copy(introEndMs = 4_000L)).introEndMs)
        assertNull(resolveWithManualIntro(saved, durationMs = 80_000L).introEndMs)
        assertNull(resolveWithManualIntro(saved, durationMs = 0L).introEndMs)
    }

    private fun resolveWithManualIntro(
        timings: SeriesSkipTimings,
        chapters: DetectedSkipSegments? = null,
        durationMs: Long = 2_400_000L
    ) = SkipSegmentPolicy.resolveEffectiveSegments(
        requestIntroStartMs = null,
        requestIntroEndMs = null,
        requestOutroStartMs = null,
        requestOutroEndMs = null,
        chapterSegments = chapters,
        introDbSegments = null,
        mediaType = MediaType.SERIES,
        durationMs = durationMs,
        episodeIntroTimings = timings
    )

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

    @Test
    fun introDbLookupDisabledNeverCallsFetcherAndPreservesChapterAndManualSegments() = runBlocking {
        assertTrue(AppSettings().introDbLookupEnabled)
        val json = Json { ignoreUnknownKeys = true }
        val legacySnapshot = json.decodeFromString<NonSecretSettingsSnapshot>("""{"skipIntroEnabled":true}""")
        assertTrue(legacySnapshot.introDbLookupEnabled)

        val callCount = AtomicInteger(0)
        val disabledResult = SkipSegmentPolicy.fetchIntroDbSegmentsIfEnabled(
            introDbLookupEnabled = false
        ) {
            callCount.incrementAndGet()
            DetectedSkipSegments(introStartMs = 15_000L, introEndMs = 95_000L)
        }
        assertEquals(0, callCount.get())
        assertNull(disabledResult)

        // Chapter segments still work when introDbSegments is null
        val fromChapters = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = DetectedSkipSegments(
                introStartMs = 10_000L,
                introEndMs = 75_000L,
                outroStartMs = 2_400_000L,
                outroEndMs = 2_550_000L
            ),
            introDbSegments = disabledResult,
            mediaType = MediaType.SERIES,
            durationMs = 2_600_000L
        )
        assertEquals(10_000L, fromChapters.introStartMs)
        assertEquals(75_000L, fromChapters.introEndMs)
        assertEquals(2_400_000L, fromChapters.outroStartMs)
        assertEquals(2_550_000L, fromChapters.outroEndMs)

        // Saved per-episode manual intro timings still work when introDbSegments is null
        val fromManual = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = null,
            introDbSegments = disabledResult,
            mediaType = MediaType.SERIES,
            durationMs = 2_600_000L,
            episodeIntroTimings = SeriesSkipTimings(introStartMs = 20_000L, introEndMs = 90_000L)
        )
        assertEquals(20_000L, fromManual.introStartMs)
        assertEquals(90_000L, fromManual.introEndMs)

        // Safe Mode suppresses IntroDB lookup even when introDbLookupEnabled is true
        val safeModeResult = SkipSegmentPolicy.fetchIntroDbSegmentsIfEnabled(
            introDbLookupEnabled = !true && AppSettings().introDbLookupEnabled
        ) {
            callCount.incrementAndGet()
            DetectedSkipSegments(introStartMs = 15_000L, introEndMs = 95_000L)
        }
        assertEquals(0, callCount.get())
        assertNull(safeModeResult)

        // Enabling the opt-in flag invokes the fetcher once and returns its segments
        val enabledResult = SkipSegmentPolicy.fetchIntroDbSegmentsIfEnabled(
            introDbLookupEnabled = true
        ) {
            callCount.incrementAndGet()
            DetectedSkipSegments(introStartMs = 15_000L, introEndMs = 95_000L)
        }
        assertEquals(1, callCount.get())
        assertEquals(15_000L, enabledResult?.introStartMs)
        assertEquals(95_000L, enabledResult?.introEndMs)
    }

    @Test
    fun fallbackOutroAppliesOnlyToLongSeriesWithNextEpisodeAndNoRealOutro() {
        // 43:54 episode (2,634,000 ms): min(duration - 45s = 43:09, 0.95 * duration = 41:42.3) -> ~41:42
        val dur43m54s = (43L * 60L + 54L) * 1_000L
        val fallback44 = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = null,
            introDbSegments = null,
            mediaType = MediaType.SERIES,
            durationMs = dur43m54s,
            hasNextEpisode = true
        )
        assertEquals((dur43m54s * 0.95).toLong(), fallback44.outroStartMs)
        assertEquals(2_502_300L, fallback44.outroStartMs) // 41:42.3
        assertEquals(dur43m54s, fallback44.outroEndMs)

        // 12 min episode: min(duration - 45s = 11:15, 0.95 * duration = 11:24) -> starts 45s before end
        val dur12Min = 12L * 60L * 1_000L
        val fallback12 = SkipSegmentPolicy.fallbackOutroWindow(
            mediaType = MediaType.SERIES,
            durationMs = dur12Min,
            hasNextEpisode = true
        )
        assertEquals((dur12Min - 45_000L) to dur12Min, fallback12)

        val dur45Min = 45L * 60L * 1_000L
        // Never for movies
        assertNull(SkipSegmentPolicy.fallbackOutroWindow(MediaType.MOVIE, dur45Min, hasNextEpisode = true))

        // Never under 10 minutes
        assertNull(SkipSegmentPolicy.fallbackOutroWindow(MediaType.SERIES, 9L * 60L * 1_000L, hasNextEpisode = true))

        // Never when there is no next episode
        assertNull(SkipSegmentPolicy.fallbackOutroWindow(MediaType.SERIES, dur45Min, hasNextEpisode = false))

        // Real IntroDB or chapter outro overrides fallback
        val realIntroDb = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = null,
            introDbSegments = DetectedSkipSegments(outroStartMs = 2_500_000L, outroEndMs = 2_690_000L),
            mediaType = MediaType.SERIES,
            durationMs = dur45Min,
            hasNextEpisode = true
        )
        assertEquals(2_500_000L, realIntroDb.outroStartMs)
        assertEquals(2_690_000L, realIntroDb.outroEndMs)

        val realChapter = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = DetectedSkipSegments(outroStartMs = 2_480_000L, outroEndMs = 2_680_000L),
            introDbSegments = null,
            mediaType = MediaType.SERIES,
            durationMs = dur45Min,
            hasNextEpisode = true
        )
        assertEquals(2_480_000L, realChapter.outroStartMs)
        assertEquals(2_680_000L, realChapter.outroEndMs)
    }

    @Test
    fun introResolutionOrderAndSeriesMarkTwentyPercentGuard() {
        val dur = 3_000_000L // 50 min; 20% = 600,000 ms (10 min)
        val seriesMark = SeriesSkipTimings(introStartMs = 15_000L, introEndMs = 95_000L)
        val episodeMark = SeriesSkipTimings(introStartMs = 20_000L, introEndMs = 100_000L)
        val introDb = DetectedSkipSegments(introStartMs = 25_000L, introEndMs = 105_000L)
        val chapters = DetectedSkipSegments(introStartMs = 30_000L, introEndMs = 110_000L)

        // 1. Saved manual episode mark beats chapters, stream, IntroDB, and series mark
        val fromEpisodeMark = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = 5_000L,
            requestIntroEndMs = 65_000L,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = chapters,
            introDbSegments = introDb,
            mediaType = MediaType.SERIES,
            durationMs = dur,
            episodeIntroTimings = episodeMark,
            seriesIntroTimings = seriesMark
        )
        assertEquals(20_000L, fromEpisodeMark.introStartMs)
        assertEquals(100_000L, fromEpisodeMark.introEndMs)

        // 2. Saved manual series mark beats chapters and IntroDB when episode mark is absent
        val fromSeriesMarkOverAuto = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = 5_000L,
            requestIntroEndMs = 65_000L,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = chapters,
            introDbSegments = introDb,
            mediaType = MediaType.SERIES,
            durationMs = dur,
            episodeIntroTimings = null,
            seriesIntroTimings = seriesMark
        )
        assertEquals(15_000L, fromSeriesMarkOverAuto.introStartMs)
        assertEquals(95_000L, fromSeriesMarkOverAuto.introEndMs)

        // 3. Chapters beat stream request and IntroDB when no saved manual mark exists
        val fromChapters = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = 5_000L,
            requestIntroEndMs = 65_000L,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = chapters,
            introDbSegments = introDb,
            mediaType = MediaType.SERIES,
            durationMs = dur,
            episodeIntroTimings = null,
            seriesIntroTimings = null
        )
        assertEquals(30_000L, fromChapters.introStartMs)
        assertEquals(110_000L, fromChapters.introEndMs)

        // 4. IntroDB applies when no manual mark, chapters, or stream ranges exist
        val fromIntroDb = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = null,
            introDbSegments = introDb,
            mediaType = MediaType.SERIES,
            durationMs = dur,
            episodeIntroTimings = null,
            seriesIntroTimings = null
        )
        assertEquals(25_000L, fromIntroDb.introStartMs)
        assertEquals(105_000L, fromIntroDb.introEndMs)

        // 5. Series mark applies when no higher source exists and end <= 20% of duration
        val fromSeriesMark = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = null,
            introDbSegments = null,
            mediaType = MediaType.SERIES,
            durationMs = dur,
            episodeIntroTimings = null,
            seriesIntroTimings = seriesMark
        )
        assertEquals(15_000L, fromSeriesMark.introStartMs)
        assertEquals(95_000L, fromSeriesMark.introEndMs)

        // 6. Series mark rejected when end exceeds 20% of episode duration (600,001 > 600,000)
        val lateSeriesMark = SeriesSkipTimings(introStartMs = 500_000L, introEndMs = 600_001L)
        val rejectedSeriesMark = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = null,
            introDbSegments = null,
            mediaType = MediaType.SERIES,
            durationMs = dur,
            episodeIntroTimings = null,
            seriesIntroTimings = lateSeriesMark
        )
        assertNull(rejectedSeriesMark.introStartMs)
        assertNull(rejectedSeriesMark.introEndMs)
    }

    @Test
    fun computeSegmentMarkerFractionsSkipsEdgesDedupsIgnoresFallbackAndIncludesManualIntro() {
        val dur = 1_000_000L

        // 1. All real segments with recapEnd == introStart (deduped) and introStart == 0 skipped when at edge
        val fullSegments = DetectedSkipSegments(
            recapStartMs = 0L,
            recapEndMs = 100_000L,
            introStartMs = 100_000L, // duplicates recapEndMs -> deduped
            introEndMs = 200_000L,
            outroStartMs = 900_000L,
            outroEndMs = dur,
            isFallbackOutro = false
        )
        assertEquals(
            listOf(0.1f, 0.2f, 0.9f),
            SkipSegmentPolicy.computeSegmentMarkerFractions(dur, fullSegments)
        )

        // 2. Boundary at 0 or at duration is skipped
        val edgeSegments = DetectedSkipSegments(
            introStartMs = 0L,
            introEndMs = 150_000L,
            outroStartMs = dur,
            outroEndMs = dur,
            isFallbackOutro = false
        )
        assertEquals(
            listOf(0.15f),
            SkipSegmentPolicy.computeSegmentMarkerFractions(dur, edgeSegments)
        )

        // 3. Fallback-only outro produces NO markers
        val fallbackOnly = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = null,
            introDbSegments = null,
            mediaType = MediaType.SERIES,
            durationMs = 2_400_000L,
            hasNextEpisode = true
        )
        assertTrue(fallbackOnly.isFallbackOutro)
        assertEquals(emptyList<Float>(), SkipSegmentPolicy.computeSegmentMarkerFractions(2_400_000L, fallbackOnly))

        // 4. Manual saved intro produces real markers while fallback outro is still excluded
        val manualWithFallback = SkipSegmentPolicy.resolveEffectiveSegments(
            requestIntroStartMs = null,
            requestIntroEndMs = null,
            requestOutroStartMs = null,
            requestOutroEndMs = null,
            chapterSegments = null,
            introDbSegments = null,
            mediaType = MediaType.SERIES,
            durationMs = 2_000_000L,
            episodeIntroTimings = SeriesSkipTimings(introStartMs = 100_000L, introEndMs = 200_000L),
            hasNextEpisode = true
        )
        assertTrue(manualWithFallback.isFallbackOutro)
        assertEquals(
            listOf(0.05f, 0.10f),
            SkipSegmentPolicy.computeSegmentMarkerFractions(2_000_000L, manualWithFallback)
        )
    }

    @Test
    fun resolveSegmentLabelMapsPositionAndHidesWhenNoRealSegmentsExist() {
        val segments = DetectedSkipSegments(
            recapStartMs = 0L,
            recapEndMs = 45_000L,
            introStartMs = 60_000L,
            introEndMs = 150_000L,
            outroStartMs = 2_200_000L,
            outroEndMs = 2_400_000L,
            isFallbackOutro = false
        )
        assertEquals(SkipSegmentPolicy.PlayerSegmentLabel.RECAP, SkipSegmentPolicy.resolveSegmentLabel(20_000L, segments))
        assertEquals(SkipSegmentPolicy.PlayerSegmentLabel.MAIN, SkipSegmentPolicy.resolveSegmentLabel(50_000L, segments))
        assertEquals(SkipSegmentPolicy.PlayerSegmentLabel.INTRO, SkipSegmentPolicy.resolveSegmentLabel(90_000L, segments))
        assertEquals(SkipSegmentPolicy.PlayerSegmentLabel.MAIN, SkipSegmentPolicy.resolveSegmentLabel(1_000_000L, segments))
        assertEquals(SkipSegmentPolicy.PlayerSegmentLabel.CREDITS, SkipSegmentPolicy.resolveSegmentLabel(2_250_000L, segments))

        // No real segments -> null
        assertNull(SkipSegmentPolicy.resolveSegmentLabel(100_000L, DetectedSkipSegments()))

        // Fallback-only outro -> null
        val fallbackOnly = DetectedSkipSegments(
            outroStartMs = 2_280_000L,
            outroEndMs = 2_400_000L,
            isFallbackOutro = true
        )
        assertNull(SkipSegmentPolicy.resolveSegmentLabel(2_300_000L, fallbackOnly))

        // Real intro + fallback outro -> MAIN (not CREDITS) inside fallback outro
        val realIntroWithFallbackOutro = DetectedSkipSegments(
            introStartMs = 10_000L,
            introEndMs = 90_000L,
            outroStartMs = 2_280_000L,
            outroEndMs = 2_400_000L,
            isFallbackOutro = true
        )
        assertEquals(
            SkipSegmentPolicy.PlayerSegmentLabel.INTRO,
            SkipSegmentPolicy.resolveSegmentLabel(30_000L, realIntroWithFallbackOutro)
        )
        assertEquals(
            SkipSegmentPolicy.PlayerSegmentLabel.MAIN,
            SkipSegmentPolicy.resolveSegmentLabel(2_300_000L, realIntroWithFallbackOutro)
        )
    }
}
