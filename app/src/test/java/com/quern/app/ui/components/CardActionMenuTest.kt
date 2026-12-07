package com.quern.app.ui.components

import com.quern.app.data.QuernRepository
import com.quern.app.data.sync.QuernSyncEngine
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.WatchProgress
import com.quern.app.player.SeriesPlaybackPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardActionMenuTest {

    private val sampleMovie = MediaItem(
        id = "tmdb:movie:603",
        imdbId = "tt0133093",
        title = "Sample Movie",
        type = MediaType.MOVIE
    )

    private val sampleSeries = MediaItem(
        id = "tmdb:series:1399",
        imdbId = "tt0944947",
        title = "Sample Series",
        type = MediaType.SERIES
    )

    private fun progress(
        contentId: String,
        title: String,
        type: MediaType,
        episodeLabel: String? = null,
        updatedAt: Long = 100L
    ) = WatchProgress(
        contentId = contentId,
        title = title,
        type = type,
        posterUrl = null,
        backdropUrl = null,
        positionMs = 300_000L,
        durationMs = 2_400_000L,
        episodeId = if (type == MediaType.SERIES) contentId else null,
        episodeLabel = episodeLabel,
        updatedAt = updatedAt
    )

    @Test
    fun menuActionsMatchCardTypeFavoriteAndWatchedState() {
        // Movie poster: unwatched + not favorite
        assertEquals(
            listOf(
                CardMenuAction.OPEN_DETAILS,
                CardMenuAction.ADD_FAVORITE,
                CardMenuAction.MARK_WATCHED
            ),
            CardActionMenuPolicy.actionsForPoster(sampleMovie, isFavorite = false, isWatched = false)
        )

        // Movie poster: watched + favorite
        assertEquals(
            listOf(
                CardMenuAction.OPEN_DETAILS,
                CardMenuAction.REMOVE_FAVORITE,
                CardMenuAction.MARK_UNWATCHED
            ),
            CardActionMenuPolicy.actionsForPoster(sampleMovie, isFavorite = true, isWatched = true)
        )

        // Series poster: never offers watched toggle
        val seriesActions = CardActionMenuPolicy.actionsForPoster(sampleSeries, isFavorite = false, isWatched = false)
        assertEquals(
            listOf(CardMenuAction.OPEN_DETAILS, CardMenuAction.ADD_FAVORITE),
            seriesActions
        )
        assertFalse(CardMenuAction.MARK_WATCHED in seriesActions)
        assertFalse(CardMenuAction.MARK_UNWATCHED in seriesActions)

        // Continue Watching movie
        val cwMovie = progress("tt0133093", "Sample Movie", MediaType.MOVIE)
        assertEquals(
            listOf(
                CardMenuAction.RESUME,
                CardMenuAction.OPEN_DETAILS,
                CardMenuAction.ADD_FAVORITE,
                CardMenuAction.MARK_WATCHED,
                CardMenuAction.REMOVE_FROM_CONTINUE_WATCHING
            ),
            CardActionMenuPolicy.actionsForContinueWatching(cwMovie, isFavorite = false)
        )
        assertEquals("Sample Movie", CardActionMenuPolicy.dialogTitle(CardActionTarget.ContinueWatching(cwMovie, 0)))

        // Continue Watching series (with episode tag in dialog title)
        val cwSeries = progress("tt0944947:1:3", "Sample Series", MediaType.SERIES, episodeLabel = "S1E3 · Lord Snow")
        assertEquals(
            listOf(
                CardMenuAction.RESUME,
                CardMenuAction.OPEN_DETAILS,
                CardMenuAction.REMOVE_FAVORITE,
                CardMenuAction.MARK_WATCHED,
                CardMenuAction.REMOVE_FROM_CONTINUE_WATCHING
            ),
            CardActionMenuPolicy.actionsForContinueWatching(cwSeries, isFavorite = true)
        )
        assertEquals(
            "Sample Series · S1E3",
            CardActionMenuPolicy.dialogTitle(CardActionTarget.ContinueWatching(cwSeries, 0))
        )
    }

    @Test
    fun removeFromContinueWatchingSeriesMatchesEveryEpisodeSoNoOlderEpisodeReturns() {
        val ep1 = progress("tt0944947:1:1", "Sample Series", MediaType.SERIES, "S1E1", updatedAt = 100L)
        val ep2 = progress("tt0944947:1:2", "Sample Series", MediaType.SERIES, "S1E2", updatedAt = 200L)
        val ep3 = progress("tt0944947:1:3", "Sample Series", MediaType.SERIES, "S1E3", updatedAt = 300L)
        val otherShow = progress("tt1234567:1:1", "Other Show", MediaType.SERIES, "S1E1", updatedAt = 150L)
        val allRows = listOf(ep1, ep2, ep3, otherShow)

        val removedIds = QuernRepository.matchingSeriesProgressContentIds(allRows, target = ep3).toSet()
        assertEquals(setOf("tt0944947:1:1", "tt0944947:1:2", "tt0944947:1:3"), removedIds)

        // After removing all matched episode records, no older episode brings the series back
        val remainingRows = allRows.filterNot { it.contentId in removedIds }
        val remainingCards = SeriesPlaybackPolicy.latestContinueWatchingCards(remainingRows)
        assertEquals(listOf("tt1234567:1:1"), remainingCards.map { it.contentId })
    }

    @Test
    fun removedContinueWatchingTombstoneSurvivesPullOfOlderRemoteRecord() {
        val remoteOlderAt = 1_700_000_000_000L
        val localRemovalAt = 1_700_000_120_000L

        assertTrue(
            QuernSyncEngine.shouldKeepLocalItem(
                localUpdatedAt = localRemovalAt,
                localDeleted = true,
                remoteUpdatedAt = remoteOlderAt,
                remoteDeleted = false
            )
        )
    }

    @Test
    fun focusTargetAfterContinueWatchingRemovalPicksNextPreviousOrNextRow() {
        val c0 = progress("tt1000001", "Movie 1", MediaType.MOVIE, updatedAt = 300L)
        val c1 = progress("tt1000002", "Movie 2", MediaType.MOVIE, updatedAt = 200L)
        val c2 = progress("tt1000003", "Movie 3", MediaType.MOVIE, updatedAt = 100L)

        // Remove middle card (index 1 of 3) -> focuses next card (now at index 1, which is c2)
        val afterMiddle = CardActionMenuPolicy.focusTargetAfterContinueWatchingRemoval(
            remainingCards = listOf(c0, c2),
            removedIndex = 1,
            hasNextRow = true
        )
        assertEquals(
            ContinueWatchingRemovalFocusTarget.CardAt(1, SeriesPlaybackPolicy.continueWatchingCardKey(c2)),
            afterMiddle
        )

        // Remove last card (index 2 of 3) -> focuses previous card (now at index 1, which is c1)
        val afterLast = CardActionMenuPolicy.focusTargetAfterContinueWatchingRemoval(
            remainingCards = listOf(c0, c1),
            removedIndex = 2,
            hasNextRow = true
        )
        assertEquals(
            ContinueWatchingRemovalFocusTarget.CardAt(1, SeriesPlaybackPolicy.continueWatchingCardKey(c1)),
            afterLast
        )

        // Row is now empty and another Home row exists -> focuses first card of next row
        assertEquals(
            ContinueWatchingRemovalFocusTarget.NextRowFirstCard,
            CardActionMenuPolicy.focusTargetAfterContinueWatchingRemoval(
                remainingCards = emptyList(),
                removedIndex = 0,
                hasNextRow = true
            )
        )

        // Row is empty and no other Home rows exist -> None
        assertEquals(
            ContinueWatchingRemovalFocusTarget.None,
            CardActionMenuPolicy.focusTargetAfterContinueWatchingRemoval(
                remainingCards = emptyList(),
                removedIndex = 0,
                hasNextRow = false
            )
        )
    }
}
