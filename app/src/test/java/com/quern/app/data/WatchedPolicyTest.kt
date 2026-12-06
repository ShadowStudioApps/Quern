package com.quern.app.data

import com.quern.app.data.sync.QuernSyncEngine
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.WatchProgress
import com.quern.app.player.SeriesPlaybackPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchedPolicyTest {

    @Test
    fun watchedLogicCoversFinishedProgressManualMarkAndUnwatched() {
        // 92%+ playback counts as watched
        assertTrue(WatchedPolicy.isRecordWatched(positionMs = 92_000L, durationMs = 100_000L))
        assertFalse(WatchedPolicy.isRecordWatched(positionMs = 50_000L, durationMs = 100_000L))

        // Manual mark stores MANUAL_WATCHED_DURATION_MS / MANUAL_WATCHED_DURATION_MS
        val d = WatchedPolicy.MANUAL_WATCHED_DURATION_MS
        assertTrue(WatchedPolicy.isRecordWatched(d, d))
        // Manual mark resets effective start position to 0 (Resume -> Play from start)
        assertEquals(0L, SourceStreamGuard.effectiveStartPositionMs(d, d))

        val watchedMovie = WatchProgress(
            contentId = "tt0133093",
            title = "Sample Movie",
            type = MediaType.MOVIE,
            posterUrl = null,
            backdropUrl = null,
            positionMs = d,
            durationMs = d,
            updatedAt = 200L
        )
        val partialMovie = WatchProgress(
            contentId = "tt0000002",
            title = "Half Watched",
            type = MediaType.MOVIE,
            posterUrl = null,
            backdropUrl = null,
            positionMs = 20_000L,
            durationMs = 100_000L,
            updatedAt = 100L
        )
        val watchedSet = WatchedPolicy.watchedMovieIdsFromRecords(listOf(watchedMovie, partialMovie))
        assertEquals(setOf("tt0133093"), watchedSet)

        // Movie matched by either id or imdbId; series never shows poster movie-watched badge
        val movieByImdb = MediaItem(id = "tmdb:movie:603", imdbId = "tt0133093", title = "Sample", type = MediaType.MOVIE)
        val unwatchedMovie = MediaItem(id = "tt0000002", title = "Half", type = MediaType.MOVIE)
        val seriesItem = MediaItem(id = "tt0133093", title = "Series", type = MediaType.SERIES)

        assertTrue(WatchedPolicy.isMovieWatched(movieByImdb, watchedSet))
        assertFalse(WatchedPolicy.isMovieWatched(unwatchedMovie, watchedSet))
        assertFalse(WatchedPolicy.isMovieWatched(seriesItem, watchedSet))

        // Finished movie leaves Continue Watching; partial movie stays
        val cw = SeriesPlaybackPolicy.latestContinueWatchingCards(listOf(watchedMovie, partialMovie))
        assertEquals(listOf("tt0000002"), cw.map { it.contentId })
    }

    @Test
    fun seasonAndSeriesAllWatchedIgnoresUnreleasedEpisodes() {
        val today = "2026-12-07"
        val episodes = listOf(
            Episode("s1e1", 1, 1, "Ep 1", airDate = "2026-01-01"),
            Episode("s1e2", 1, 2, "Ep 2", airDate = "2026-01-08"),
            Episode("s2e1", 2, 1, "Ep 3", airDate = "2026-11-01"),
            Episode("s2e2", 2, 2, "Future Ep", airDate = "2027-03-01")
        )

        // Only season 1 watched -> season 1 watched, season 2 not, series not
        val s1Watched = setOf("s1e1", "s1e2")
        assertTrue(WatchedPolicy.isSeasonWatched(episodes, 1, s1Watched, today))
        assertFalse(WatchedPolicy.isSeasonWatched(episodes, 2, s1Watched, today))
        assertFalse(WatchedPolicy.isSeriesWatched(episodes, s1Watched, today))

        // All released episodes watched (future s2e2 not watched yet) -> season 2 & series watched
        val allReleasedWatched = setOf("s1e1", "s1e2", "s2e1")
        assertTrue(WatchedPolicy.isSeasonWatched(episodes, 2, allReleasedWatched, today))
        assertTrue(WatchedPolicy.isSeriesWatched(episodes, allReleasedWatched, today))

        // Marking one episode unwatched clears series watched status
        val afterUnmark = setOf("s1e1", "s2e1")
        assertFalse(WatchedPolicy.isSeasonWatched(episodes, 1, afterUnmark, today))
        assertFalse(WatchedPolicy.isSeriesWatched(episodes, afterUnmark, today))
    }

    @Test
    fun nextUnwatchedEpisodeSkipsWatchedAndAdvancesProperly() {
        val e1 = Episode("s1e1", 1, 1, "Ep 1")
        val e2 = Episode("s1e2", 1, 2, "Ep 2")
        val e3 = Episode("s1e3", 1, 3, "Ep 3")
        val e4 = Episode("s2e1", 2, 1, "Ep 4")
        val all = listOf(e3, e1, e4, e2) // unsorted input

        // After marking e1 watched when e2 is already watched -> jumps to e3
        assertEquals(
            e3,
            WatchedPolicy.nextUnwatchedEpisode(all, watchedEpisodeIds = setOf("s1e1", "s1e2"), afterEpisode = e1)
        )

        // After marking e4 watched when e1 is still unwatched -> wraps to e1
        assertEquals(
            e1,
            WatchedPolicy.nextUnwatchedEpisode(all, watchedEpisodeIds = setOf("s1e2", "s1e3", "s2e1"), afterEpisode = e4)
        )

        // All watched -> null
        assertNull(
            WatchedPolicy.nextUnwatchedEpisode(all, watchedEpisodeIds = setOf("s1e1", "s1e2", "s1e3", "s2e1"), afterEpisode = e4)
        )
    }

    @Test
    fun syncUnwatchedTombstoneSurvivesPullOfOlderRemoteWatchedRecord() {
        val remoteWatchedAt = 1_700_000_000_000L
        val localUnwatchedTombstoneAt = 1_700_000_060_000L

        // Local unwatched tombstone is newer than remote watched record -> local wins (stays unwatched)
        assertTrue(
            QuernSyncEngine.shouldKeepLocalItem(
                localUpdatedAt = localUnwatchedTombstoneAt,
                localDeleted = true,
                remoteUpdatedAt = remoteWatchedAt,
                remoteDeleted = false
            )
        )

        // Newer remote watched record (e.g. watched again on phone later) -> remote wins
        assertFalse(
            QuernSyncEngine.shouldKeepLocalItem(
                localUpdatedAt = localUnwatchedTombstoneAt,
                localDeleted = true,
                remoteUpdatedAt = localUnwatchedTombstoneAt + 10_000L,
                remoteDeleted = false
            )
        )
    }

    @Test
    fun manualMarkDetectionDistinguishesManualSentinelFromRealPlayback() {
        val sentinel = WatchedPolicy.MANUAL_WATCHED_DURATION_MS
        assertTrue(WatchedPolicy.isManualWatchedMark(sentinel, sentinel))
        assertTrue(
            WatchedPolicy.isManualWatchedMark(
                WatchedPolicy.LEGACY_MANUAL_WATCHED_DURATION_MS,
                WatchedPolicy.LEGACY_MANUAL_WATCHED_DURATION_MS
            )
        )
        // Real finished playback (45-min episode at 96% or 100%, or short 45s clip at 100%) -> NOT manual
        assertFalse(WatchedPolicy.isManualWatchedMark(2_592_000L, 2_700_000L))
        assertFalse(WatchedPolicy.isManualWatchedMark(2_700_000L, 2_700_000L))
        assertFalse(WatchedPolicy.isManualWatchedMark(45_000L, 45_000L))
        // Partial progress -> NOT manual
        assertFalse(WatchedPolicy.isManualWatchedMark(500L, sentinel))
    }

    @Test
    fun continueWatchingKeepsPlayerFinishedSeriesDropsFinishedMoviesAndManualSeriesAndFallsBackAfterUnwatch() {
        val sentinel = WatchedPolicy.MANUAL_WATCHED_DURATION_MS

        val playedMovie = WatchProgress(
            contentId = "tt1000001", title = "Played Movie", type = MediaType.MOVIE,
            posterUrl = null, backdropUrl = null, positionMs = 5_800_000L, durationMs = 6_000_000L, updatedAt = 500L
        )
        val manualMovie = WatchProgress(
            contentId = "tt1000002", title = "Manual Movie", type = MediaType.MOVIE,
            posterUrl = null, backdropUrl = null, positionMs = sentinel, durationMs = sentinel, updatedAt = 450L
        )
        val playerFinishedSeries = WatchProgress(
            contentId = "tt2000001:1:1", title = "Played Show", type = MediaType.SERIES,
            posterUrl = null, backdropUrl = null, positionMs = 2_600_000L, durationMs = 2_700_000L,
            episodeId = "tt2000001:1:1", episodeLabel = "S1E1", updatedAt = 400L
        )
        val manualMarkedSeries = WatchProgress(
            contentId = "tt3000001:1:2", title = "Manual Show", type = MediaType.SERIES,
            posterUrl = null, backdropUrl = null, positionMs = sentinel, durationMs = sentinel,
            episodeId = "tt3000001:1:2", episodeLabel = "S1E2", updatedAt = 350L
        )
        val earlierRecordForManualShow = WatchProgress(
            contentId = "tt3000001:1:1", title = "Manual Show", type = MediaType.SERIES,
            posterUrl = null, backdropUrl = null, positionMs = 1_200_000L, durationMs = 2_700_000L,
            episodeId = "tt3000001:1:1", episodeLabel = "S1E1", updatedAt = 200L
        )

        val cards = SeriesPlaybackPolicy.latestContinueWatchingCards(
            listOf(playedMovie, manualMovie, playerFinishedSeries, manualMarkedSeries, earlierRecordForManualShow)
        )
        // Only the player-finished series stays ("next up"); finished movies and manually marked series drop
        assertEquals(listOf("tt2000001:1:1"), cards.map { it.contentId })

        // After marking S1E2 unwatched (record deleted via tombstone), Continue Watching falls back to S1E1
        val afterUnwatch = SeriesPlaybackPolicy.latestContinueWatchingCards(
            listOf(playedMovie, manualMovie, playerFinishedSeries, earlierRecordForManualShow)
        )
        assertEquals(listOf("tt2000001:1:1", "tt3000001:1:1"), afterUnwatch.map { it.contentId })
    }

    @Test
    fun resolveTargetEpisodeAfterToggleAdvancesOnMarkAndRevertsOnUnmark() {
        val e1 = Episode("s1e1", 1, 1, "Pilot")
        val e2 = Episode("s1e2", 1, 2, "Second")
        val e3 = Episode("s1e3", 1, 3, "Third")
        val episodes = listOf(e1, e2, e3)

        // Marking S1E1 watched advances Play CTA target from S1E1 to S1E2
        val afterMark = WatchedPolicy.resolveTargetEpisodeAfterToggle(
            episodes = episodes,
            toggledEpisode = e1,
            markedWatched = true,
            updatedWatchedIds = setOf("s1e1"),
            currentSelectedEpisode = e1
        )
        assertEquals(e2, afterMark)

        // Marking S1E1 unwatched while S1E2 is selected reverts Play CTA target back to S1E1
        val afterUnmark = WatchedPolicy.resolveTargetEpisodeAfterToggle(
            episodes = episodes,
            toggledEpisode = e1,
            markedWatched = false,
            updatedWatchedIds = emptySet(),
            currentSelectedEpisode = e2
        )
        assertEquals(e1, afterUnmark)
    }
}
