package com.quern.app.player

import com.quern.app.data.local.SeriesSkipTimings
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesPlaybackPolicyTest {

    @Test
    fun preloadRuleUsesOutroMarkerWhenPresent() {
        val durationMs = 45 * 60_000L
        val outroStartMs = 42 * 60_000L // ~93.3%

        assertFalse(
            SeriesPlaybackPolicy.shouldPreloadNextEpisode(
                mediaType = MediaType.SERIES,
                hasNextEpisode = true,
                alreadyPreloaded = false,
                positionMs = 41 * 60_000L, // > 90%, but before explicit outro marker
                durationMs = durationMs,
                outroStartMs = outroStartMs
            )
        )
        assertTrue(
            SeriesPlaybackPolicy.shouldPreloadNextEpisode(
                mediaType = MediaType.SERIES,
                hasNextEpisode = true,
                alreadyPreloaded = false,
                positionMs = outroStartMs,
                durationMs = durationMs,
                outroStartMs = outroStartMs
            )
        )
        assertFalse(
            SeriesPlaybackPolicy.shouldPreloadNextEpisode(
                mediaType = MediaType.SERIES,
                hasNextEpisode = true,
                alreadyPreloaded = true, // once per episode
                positionMs = outroStartMs + 5_000L,
                durationMs = durationMs,
                outroStartMs = outroStartMs
            )
        )
    }

    @Test
    fun preloadRuleFallsBackTo90PercentWithoutOutroMarker() {
        val durationMs = 50 * 60_000L // 90% = 45 min

        assertFalse(
            SeriesPlaybackPolicy.shouldPreloadNextEpisode(
                mediaType = MediaType.SERIES,
                hasNextEpisode = true,
                alreadyPreloaded = false,
                positionMs = 45 * 60_000L - 1L,
                durationMs = durationMs,
                outroStartMs = null
            )
        )
        assertTrue(
            SeriesPlaybackPolicy.shouldPreloadNextEpisode(
                mediaType = MediaType.SERIES,
                hasNextEpisode = true,
                alreadyPreloaded = false,
                positionMs = 45 * 60_000L,
                durationMs = durationMs,
                outroStartMs = null
            )
        )
        // Movies or episodes without a next episode never preload
        assertFalse(
            SeriesPlaybackPolicy.shouldPreloadNextEpisode(
                mediaType = MediaType.MOVIE,
                hasNextEpisode = true,
                alreadyPreloaded = false,
                positionMs = 45 * 60_000L,
                durationMs = durationMs,
                outroStartMs = null
            )
        )
        assertFalse(
            SeriesPlaybackPolicy.shouldPreloadNextEpisode(
                mediaType = MediaType.SERIES,
                hasNextEpisode = false,
                alreadyPreloaded = false,
                positionMs = 45 * 60_000L,
                durationMs = durationMs,
                outroStartMs = null
            )
        )
    }

    @Test
    fun stillWatchingCounterIncrementsResetsAndPromptsAtThreshold() {
        // Default threshold = 3
        var count = 0
        val t1 = SeriesPlaybackPolicy.onEpisodeTransition(count, isAutoPlay = true, enabled = true, threshold = 3)
        assertEquals(1, t1.nextConsecutiveAutoPlays)
        assertFalse(t1.shouldPauseAndPrompt)
        count = t1.nextConsecutiveAutoPlays

        val t2 = SeriesPlaybackPolicy.onEpisodeTransition(count, isAutoPlay = true, enabled = true, threshold = 3)
        assertEquals(2, t2.nextConsecutiveAutoPlays)
        assertFalse(t2.shouldPauseAndPrompt)
        count = t2.nextConsecutiveAutoPlays

        // User presses a key -> resets counter to 0
        count = SeriesPlaybackPolicy.onUserInput()
        assertEquals(0, count)

        // Now 3 consecutive auto-plays without input -> 3rd triggers prompt and resets count
        val a1 = SeriesPlaybackPolicy.onEpisodeTransition(count, isAutoPlay = true, enabled = true, threshold = 3)
        val a2 = SeriesPlaybackPolicy.onEpisodeTransition(a1.nextConsecutiveAutoPlays, isAutoPlay = true, enabled = true, threshold = 3)
        val a3 = SeriesPlaybackPolicy.onEpisodeTransition(a2.nextConsecutiveAutoPlays, isAutoPlay = true, enabled = true, threshold = 3)
        assertFalse(a1.shouldPauseAndPrompt)
        assertFalse(a2.shouldPauseAndPrompt)
        assertTrue(a3.shouldPauseAndPrompt)
        assertEquals(0, a3.nextConsecutiveAutoPlays)

        // Manual Next resets counter and never prompts
        val manual = SeriesPlaybackPolicy.onEpisodeTransition(2, isAutoPlay = false, enabled = true, threshold = 3)
        assertEquals(0, manual.nextConsecutiveAutoPlays)
        assertFalse(manual.shouldPauseAndPrompt)

        // Threshold 2 triggers on 2nd auto-play
        val b1 = SeriesPlaybackPolicy.onEpisodeTransition(0, isAutoPlay = true, enabled = true, threshold = 2)
        val b2 = SeriesPlaybackPolicy.onEpisodeTransition(b1.nextConsecutiveAutoPlays, isAutoPlay = true, enabled = true, threshold = 2)
        assertFalse(b1.shouldPauseAndPrompt)
        assertTrue(b2.shouldPauseAndPrompt)

        // Disabled never prompts
        val disabled = SeriesPlaybackPolicy.onEpisodeTransition(2, isAutoPlay = true, enabled = false, threshold = 2)
        assertFalse(disabled.shouldPauseAndPrompt)
    }

    @Test
    fun heroResumeStateIsPerItemAndDropsFinishedTitles() {
        val movieA = MediaItem(id = "tmdb:movie:100", title = "Movie A", type = MediaType.MOVIE)
        val movieB = MediaItem(id = "tmdb:movie:200", title = "Movie B", type = MediaType.MOVIE)
        val movieFinished = MediaItem(id = "tmdb:movie:300", title = "Movie Finished", type = MediaType.MOVIE)
        val seriesC = MediaItem(id = "tmdb:tv:400", imdbId = "tt7654321", title = "Series C", type = MediaType.SERIES)

        val cwList = listOf(
            WatchProgress(
                contentId = "tmdb:movie:100",
                title = "Movie A",
                type = MediaType.MOVIE,
                posterUrl = null,
                backdropUrl = null,
                positionMs = 40 * 60_000L,
                durationMs = 100 * 60_000L
            ),
            WatchProgress(
                contentId = "tmdb:movie:300",
                title = "Movie Finished",
                type = MediaType.MOVIE,
                posterUrl = null,
                backdropUrl = null,
                positionMs = 95 * 60_000L, // 95% >= 92% -> finished
                durationMs = 100 * 60_000L
            ),
            WatchProgress(
                contentId = "tt7654321:2:5",
                title = "Series C",
                type = MediaType.SERIES,
                posterUrl = null,
                backdropUrl = null,
                positionMs = 15 * 60_000L,
                durationMs = 45 * 60_000L,
                episodeId = "tt7654321:2:5",
                episodeLabel = "S2 E5 • Episode Five"
            )
        )
        val byKey = cwList.associateBy { SeriesPlaybackPolicy.titleProgressKey(it.contentId) }

        // Movie A: partial -> Resume · 60 min left
        val resA = SeriesPlaybackPolicy.resolveHeroResumeState(movieA, byKey)
        assertNotNull(resA)
        assertEquals(60L, resA!!.minutesLeft)
        assertNull(resA.episodeTag)

        // Movie B: no saved progress -> must NOT inherit Movie A's "tmdb" prefix progress!
        assertNull(SeriesPlaybackPolicy.resolveHeroResumeState(movieB, byKey))

        // Movie Finished: >= 92% -> null (normal Play / View Details button)
        assertNull(SeriesPlaybackPolicy.resolveHeroResumeState(movieFinished, byKey))

        // Series C: matched via imdbId -> Resume S2 E5 · 30 min left
        val resC = SeriesPlaybackPolicy.resolveHeroResumeState(seriesC, byKey)
        assertNotNull(resC)
        assertEquals("S2 E5", resC!!.episodeTag)
        assertEquals(30L, resC.minutesLeft)
    }

    @Test
    fun formatEpisodeDisplayLabelShowsSeasonAndEpisodeForSeries() {
        assertEquals(
            "S1 E3 • Adar",
            SeriesPlaybackPolicy.formatEpisodeDisplayLabel(
                mediaType = MediaType.SERIES,
                subtitle = "S1 E3 • Adar",
                episodeId = "tt7631058:1:3",
                contentId = "tt7631058:1:3"
            )
        )
        assertEquals(
            "S2 E7",
            SeriesPlaybackPolicy.formatEpisodeDisplayLabel(
                mediaType = MediaType.SERIES,
                subtitle = null,
                episodeId = "tt7631058:2:7",
                contentId = "tt7631058:2:7"
            )
        )
        assertEquals(
            "S1 E4",
            SeriesPlaybackPolicy.formatEpisodeDisplayLabel(
                mediaType = MediaType.SERIES,
                subtitle = "",
                episodeId = null,
                contentId = "tmdb:tv:84773:1:4"
            )
        )
        assertNull(
            SeriesPlaybackPolicy.formatEpisodeDisplayLabel(
                mediaType = MediaType.MOVIE,
                subtitle = "2026",
                episodeId = null,
                contentId = "tmdb:movie:12345"
            )
        )
    }

    @Test
    fun seriesSkipTimingsHandlesRecapIntroAndOutroAcrossEpisodeLengths() {
        var timings = SeriesSkipTimings()
        assertTrue(timings.isEmpty)
        assertFalse(timings.hasValidRecap)
        assertFalse(timings.hasValidIntro)
        assertFalse(timings.hasValidOutro)

        // Recap: 0:00 -> 0:45
        timings = timings.withRecapStart(0L).withRecapEnd(45_000L)
        assertTrue(timings.hasValidRecap)
        assertEquals(0L, timings.recapStartMs)
        assertEquals(45_000L, timings.recapEndMs)

        // Intro: 1:10 -> 2:35
        timings = timings.withIntroStart(70_000L).withIntroEnd(155_000L)
        assertTrue(timings.hasValidIntro)
        assertEquals(70_000L, timings.introStartMs)
        assertEquals(155_000L, timings.introEndMs)

        // Outro set at 43:30 of a 45:00 episode -> 90 s before end
        timings = timings.withOutroAt(positionMs = 43 * 60_000L + 30_000L, durationMs = 45 * 60_000L)
        assertTrue(timings.hasValidOutro)
        assertEquals(90_000L, timings.outroFromEndMs)
        // Applies cleanly to a different episode of length 52:00 -> outro starts at 50:30
        assertEquals(50 * 60_000L + 30_000L, timings.resolveOutroStartMs(52 * 60_000L))
        // Episode shorter than outro offset -> null
        assertNull(timings.resolveOutroStartMs(60_000L))

        // Clearing all returns to empty
        val cleared = timings.clearRecap().clearIntro().clearOutro()
        assertTrue(cleared.isEmpty)
    }
}
