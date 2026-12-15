package com.quern.app.player

import com.quern.app.data.WatchedPolicy
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaType

enum class EpisodeReason { MANUAL, COUNTDOWN, ENDED }

data class EpisodeSwitchState(val loadingId: String? = null, val missing: Episode? = null)

internal object PlayerEpisodes {
    fun visible(type: MediaType, episodes: List<Episode>) =
        type == MediaType.SERIES && episodes.distinctBy { it.id }.size >= 2

    fun ordered(episodes: List<Episode>, hideUnreleased: Boolean, today: String) =
        episodes.distinctBy { it.id }
            .filter { !hideUnreleased || WatchedPolicy.isEpisodeReleased(it, today) }
            .sortedWith(compareBy(Episode::seasonNumber, Episode::episodeNumber))

    fun currentIndex(episodes: List<Episode>, id: String?) =
        episodes.indexOfFirst { it.id == id }.coerceAtLeast(0)

    fun playable(episode: Episode, today: String) = WatchedPolicy.isEpisodeReleased(episode, today)

    fun closeOnFailure(reason: EpisodeReason) = reason == EpisodeReason.ENDED
}

// Main-thread tickets invalidate late results even for resolvers that ignore cancellation.
internal class EpisodeChoiceGate {
    private var generation = 0L
    fun advance(): Long = ++generation
    fun accepts(ticket: Long, original: Long, active: Long?) = generation == ticket && original == active
}
