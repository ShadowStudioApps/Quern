package com.quern.app.player

import com.quern.app.data.local.SeriesSkipTimings
import com.quern.app.domain.model.Episode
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
    fun continueWatchingKeepsTheMostRecentEpisodeAndItsResumePosition() {
        val earlier = continueProgress("tt1234567:1:1", "S1 E1", updatedAt = 10L)
        val latest = continueProgress("tt1234567:1:2", "S1 E2", updatedAt = 30L).copy(positionMs = 2_000L)
        val otherSeries = continueProgress("tt7654321:1:1", "S1 E1", updatedAt = 20L)

        assertEquals(listOf(latest, otherSeries), SeriesPlaybackPolicy.latestContinueWatchingCards(
            listOf(earlier, otherSeries, latest)
        ))
        assertEquals(SeriesPlaybackPolicy.continueWatchingCardKey(earlier), SeriesPlaybackPolicy.continueWatchingCardKey(latest))
    }

    @Test
    fun continueWatchingResolvesTmdbAndVerifiedAddonSeriesIdsWithoutMergingOpaqueIds() {
        val tmdbEpisode = continueProgress("tmdb:series:404:1:2", "S1 E2", updatedAt = 10L)
        val addonEpisode = continueProgress("fixture:series:demo:2:7", "S2 E7 • Fixture", updatedAt = 20L)
        val opaqueFirst = continueProgress("srv:123:4", "S123 E4", updatedAt = 30L)
        val opaqueSecond = continueProgress("srv:123:5", "S123 E5", updatedAt = 40L)
        val film = continueProgress("tmdb:movie:404", "", updatedAt = 50L).copy(type = MediaType.MOVIE)

        assertEquals("tmdb:series:404", SeriesPlaybackPolicy.continueWatchingDetailItem(tmdbEpisode).id)
        assertEquals(404, SeriesPlaybackPolicy.continueWatchingDetailItem(tmdbEpisode).tmdbId)
        assertEquals("fixture:series:demo", SeriesPlaybackPolicy.continueWatchingTitleId(addonEpisode))
        assertEquals("fixture:series:demo:2:7", SeriesPlaybackPolicy.continueWatchingTitleId(
            addonEpisode.copy(episodeLabel = "S2 E8")
        ))
        assertEquals("tmdb:movie:404", SeriesPlaybackPolicy.continueWatchingDetailItem(film).id)
        assertEquals(listOf(film, opaqueSecond, opaqueFirst, addonEpisode, tmdbEpisode),
            SeriesPlaybackPolicy.latestContinueWatchingCards(listOf(opaqueFirst, addonEpisode, tmdbEpisode, film, opaqueSecond)))
    }

    private fun continueProgress(contentId: String, label: String, updatedAt: Long) = WatchProgress(
        contentId = contentId,
        title = "Fixture title",
        type = MediaType.SERIES,
        posterUrl = null,
        backdropUrl = null,
        positionMs = 8_000L,
        durationMs = 30_000L,
        episodeId = contentId,
        episodeLabel = label,
        updatedAt = updatedAt
    )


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

    @Test
    fun resolveEpisodeAndNextMapsMidSeasonSeasonBoundaryAndSeriesFinale() {
        val episodes = listOf(
            Episode(id = "tt1111111:2:1", seasonNumber = 2, episodeNumber = 1, title = "Season 2 Premiere"),
            Episode(id = "tt1111111:1:1", seasonNumber = 1, episodeNumber = 1, title = "Pilot"),
            Episode(id = "tt1111111:1:2", seasonNumber = 1, episodeNumber = 2, title = "Season 1 Finale"),
            Episode(id = "tt1111111:2:2", seasonNumber = 2, episodeNumber = 2, title = "Series Finale")
        )

        // Mid-season: S1E1 -> S1E2
        val (cur1, next1) = SeriesPlaybackPolicy.resolveEpisodeAndNext(episodes, "tt1111111:1:1")
        assertEquals("tt1111111:1:1", cur1?.id)
        assertEquals("tt1111111:1:2", next1?.id)

        // Last episode of Season 1 -> First episode of Season 2
        val (cur2, next2) = SeriesPlaybackPolicy.resolveEpisodeAndNext(episodes, "tt1111111:1:2")
        assertEquals("tt1111111:1:2", cur2?.id)
        assertEquals("tt1111111:2:1", next2?.id)

        // Last episode overall -> null next episode
        val (curLast, nextLast) = SeriesPlaybackPolicy.resolveEpisodeAndNext(episodes, "tt1111111:2:2")
        assertEquals("tt1111111:2:2", curLast?.id)
        assertNull(nextLast)

        // Fallback matching by episodeLabel when episodeId format differs
        val (curByLabel, nextByLabel) = SeriesPlaybackPolicy.resolveEpisodeAndNext(
            episodes = episodes,
            currentEpisodeId = "custom_id_s1e2",
            episodeLabel = "S1 E2 • Season 1 Finale"
        )
        assertEquals("tt1111111:1:2", curByLabel?.id)
        assertEquals("tt1111111:2:1", nextByLabel?.id)
    }
}
