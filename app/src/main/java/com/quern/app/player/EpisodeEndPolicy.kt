package com.quern.app.player

/** What the player does when a series episode reaches its end. */
internal enum class EpisodeEndAction { WAIT, EXIT, PLAY_NEXT, SEASON_CARD }

internal object EpisodeEndPolicy {
    fun decide(
        switchingSource: Boolean,
        finishEpisodeAndStop: Boolean,
        episodesPanelOpen: Boolean,
        switchPending: Boolean,
        canAutoPlayNext: Boolean,
        hasNextEpisode: Boolean
    ): EpisodeEndAction = when {
        switchingSource -> EpisodeEndAction.WAIT
        finishEpisodeAndStop -> EpisodeEndAction.EXIT
        // Leaving now would cancel a next episode that is still loading.
        episodesPanelOpen || switchPending -> EpisodeEndAction.WAIT
        !hasNextEpisode -> EpisodeEndAction.SEASON_CARD
        canAutoPlayNext -> EpisodeEndAction.PLAY_NEXT
        // Watch credits, a failed Next or autoplay off: leave like a finished movie.
        else -> EpisodeEndAction.EXIT
    }
}
