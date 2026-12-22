package com.quern.app.data

import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.WatchProgress
import com.quern.app.player.SeriesPlaybackPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class OutTodayRemovedSeriesTest {
    private val now = 1_750_000_000_000L
    private val today = "2026-12-14"
    private val series = MediaItem(id = "tt800", imdbId = "tt800", title = "Removed Show", type = MediaType.SERIES)
    private val watched = WatchProgress(
        contentId = "tt800:1:1", title = "Removed Show", type = MediaType.SERIES,
        posterUrl = null, backdropUrl = null,
        positionMs = 600_000L, durationMs = 2_700_000L,
        episodeId = "tt800:1:1", episodeLabel = "S1E1", updatedAt = now - 1_000L
    )
    private val entry = OutTodayEpisodeEntry(series, Episode("tt800:1:2", 1, 2, "Ep 2", airDate = today), today)

    /** What Home renders once the database rows are gone, given the overlay's history snapshot. */
    private fun cardsAfterRemoval(snapshot: List<WatchProgress>): List<String> =
        SeriesPlaybackPolicy.latestContinueWatchingCards(
            OutTodayPolicy.applyContinueWatchingOverlay(
                baseHistory = emptyList(),
                outTodayEpisodes = listOf(entry),
                recentSeriesHistory = snapshot,
                watchedEpisodeIds = emptySet(),
                todayIso = today,
                nowMs = now
            ).cards
        ).map { it.contentId }

    @Test
    fun staleSnapshotBringsARemovedSeriesBack() {
        assertEquals(listOf("tt800:1:2"), cardsAfterRemoval(listOf(watched)))
    }

    @Test
    fun removedSeriesStaysGone() {
        val snapshot = OutTodayPolicy.historyWithoutRemovedSeries(listOf(watched), watched)
        assertEquals(emptyList<String>(), cardsAfterRemoval(snapshot))
    }

    @Test
    fun otherSeriesAndMoviesStayInTheSnapshot() {
        val other = watched.copy(contentId = "tt801:1:1", episodeId = "tt801:1:1")
        val movie = watched.copy(contentId = "tt802", type = MediaType.MOVIE, episodeId = null, episodeLabel = null)
        assertEquals(
            listOf(other, movie),
            OutTodayPolicy.historyWithoutRemovedSeries(listOf(watched, other, movie), watched)
        )
    }
}
