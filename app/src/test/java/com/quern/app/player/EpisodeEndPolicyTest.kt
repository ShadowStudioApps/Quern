package com.quern.app.player

import com.quern.app.player.EpisodeEndAction.EXIT
import com.quern.app.player.EpisodeEndAction.PLAY_NEXT
import com.quern.app.player.EpisodeEndAction.SEASON_CARD
import com.quern.app.player.EpisodeEndAction.WAIT
import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeEndPolicyTest {
    private fun decide(
        switching: Boolean = false,
        stop: Boolean = false,
        panel: Boolean = false,
        pending: Boolean = false,
        auto: Boolean = false,
        next: Boolean = true
    ) = EpisodeEndPolicy.decide(switching, stop, panel, pending, auto, next)

    @Test
    fun aFinishedEpisodeNeverStaysFrozen() {
        // Watch credits, a failed Next and autoplay off all reach here with a next episode.
        assertEquals(EXIT, decide(auto = false))
        assertEquals(PLAY_NEXT, decide(auto = true))
        assertEquals(SEASON_CARD, decide(next = false))
        assertEquals(EXIT, decide(stop = true, auto = true))
    }

    @Test
    fun nothingHappensWhileSomethingElseIsInProgress() {
        assertEquals(WAIT, decide(switching = true, stop = true))
        assertEquals(WAIT, decide(pending = true))
        assertEquals(WAIT, decide(panel = true))
    }
}
