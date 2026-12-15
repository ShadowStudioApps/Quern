package com.quern.app.player

import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaType
import org.junit.Assert.*
import org.junit.Test

class PlayerEpisodesTest {
    private val rows = listOf(
        Episode("last", 2, 1, "", airDate = "2031-02-01"),
        Episode("b", 1, 2, ""),
        Episode("special", 0, 1, ""),
        Episode("a", 1, 1, "", airDate = "2030-01-01")
    )
    private val today = "2030-01-01"

    @Test fun onlySeriesWithMultipleKnownEpisodes() {
        assertFalse(PlayerEpisodes.visible(MediaType.MOVIE, rows))
        assertFalse(PlayerEpisodes.visible(MediaType.SERIES, rows.take(1)))
        assertFalse(PlayerEpisodes.visible(MediaType.SERIES, listOf(rows.first(), rows.first())))
        assertTrue(PlayerEpisodes.visible(MediaType.SERIES, rows))
    }

    @Test fun orderAndSelectionIncludeSpecials() {
        val ordered = PlayerEpisodes.ordered(rows, false, today)
        assertEquals(listOf("special", "a", "b", "last"), ordered.map { it.id })
        assertEquals(2, PlayerEpisodes.currentIndex(ordered, "b"))
        assertEquals(0, PlayerEpisodes.currentIndex(ordered, "unknown"))
        assertEquals(1, PlayerEpisodes.currentIndex(ordered.filter { it.seasonNumber == 1 }, "b"))
    }

    @Test fun futureVisibleOnlyByPreferenceAndNeverPlayable() {
        assertFalse(PlayerEpisodes.playable(rows.first(), today))
        assertTrue(PlayerEpisodes.playable(rows.last(), today))
        assertEquals(3, PlayerEpisodes.ordered(rows, true, today).size)
        assertEquals(4, PlayerEpisodes.ordered(rows, false, today).size)
    }

    @Test fun mostRecentChoiceAndSessionWin() {
        val gate = EpisodeChoiceGate()
        val first = gate.advance()
        val second = gate.advance()
        assertFalse(gate.accepts(first, 3L, 3L))
        assertFalse(gate.accepts(second, 3L, 4L))
        assertTrue(gate.accepts(second, 3L, 3L))
        gate.advance()
        assertFalse(gate.accepts(second, 3L, 3L))
    }

    @Test fun failedChoiceKeepsPlaybackUnlessAlreadyEnded() {
        assertFalse(PlayerEpisodes.closeOnFailure(EpisodeReason.MANUAL))
        assertFalse(PlayerEpisodes.closeOnFailure(EpisodeReason.COUNTDOWN))
        assertTrue(PlayerEpisodes.closeOnFailure(EpisodeReason.ENDED))
    }

    @Test fun backClosesPanelBeforeControls() {
        val state = PlayerBackState(showEpisodes = true, controlsVisible = true)
        assertEquals(PlayerBackAction.CLOSE_EPISODES, PlayerBackPolicy.resolveBackAction(state, null, 0))
        assertEquals(PlayerBackAction.HIDE_CONTROLS, PlayerBackPolicy.resolveBackAction(state.copy(showEpisodes = false), null, 0))
    }

    @Test fun manualSelectionResetsStillWatching() {
        val result = SeriesPlaybackPolicy.onEpisodeTransition(2, false, true, 3)
        assertEquals(0, result.nextConsecutiveAutoPlays)
        assertFalse(result.shouldPauseAndPrompt)
    }
}
