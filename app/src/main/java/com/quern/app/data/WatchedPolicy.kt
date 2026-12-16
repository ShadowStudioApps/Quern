package com.quern.app.data

import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.WatchProgress
import com.quern.app.player.SeriesPlaybackPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure watched-state policy shared by poster badges, Details episode badges,
 * Mark as watched/unwatched actions, and next-unwatched episode selection.
 *
 * Reuses [SourceStreamGuard.isFinishedProgress] (>= 92%) and the existing Room
 * `watch_history` + `sync_tombstones` (`progress` section) storage with no parallel store.
 */
object WatchedPolicy {
    /**
     * Distinct sentinel duration written for manual "Mark as watched" entries (1.001 s, 100%).
     * Cannot collide with real video playback while still satisfying [SourceStreamGuard.isFinishedProgress].
     */
    const val MANUAL_WATCHED_DURATION_MS = 1_001L

    /** Legacy manual-mark duration written by early 10.3 builds; kept for backward-compatible reads. */
    const val LEGACY_MANUAL_WATCHED_DURATION_MS = 60_000L

    fun isManualWatchedMark(positionMs: Long, durationMs: Long): Boolean =
        positionMs == durationMs && (
            durationMs == MANUAL_WATCHED_DURATION_MS ||
                durationMs == LEGACY_MANUAL_WATCHED_DURATION_MS
            )

    /**
     * Determines whether a latest watch-history record belongs in Continue Watching:
     * - Partially watched items stay.
     * - Finished movies leave (whether played or marked by hand).
     * - Finished series episodes stay as "next up" when finished in the player,
     *   but leave when marked watched by hand.
     */
    fun shouldIncludeInContinueWatching(progress: WatchProgress): Boolean {
        val finished = SourceStreamGuard.isFinishedProgress(progress.positionMs, progress.durationMs)
        if (!finished) return true
        if (!progress.isEpisodic) return false
        return !isManualWatchedMark(progress.positionMs, progress.durationMs)
    }

    fun todayIso(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    fun isRecordWatched(positionMs: Long, durationMs: Long): Boolean =
        SourceStreamGuard.isFinishedProgress(positionMs, durationMs)

    fun watchedMovieIdsFromRecords(records: Collection<WatchProgress>): Set<String> =
        records.asSequence()
            .filter { !it.isEpisodic && isRecordWatched(it.positionMs, it.durationMs) }
            .map { it.contentId.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    /**
     * Poster cards (Home, Library, Search, "More like this") show the watched badge for
     * watched single-title items (movies and non-episodic custom types). Series watched status
     * is computed only where episodes are already loaded (Details).
     */
    fun isMovieWatched(item: MediaItem, watchedMovieIds: Set<String>): Boolean {
        if ((item.type != MediaType.MOVIE && item.type != MediaType.OTHER) || watchedMovieIds.isEmpty()) return false
        if (item.id in watchedMovieIds) return true
        val imdb = item.imdbId?.trim()
        return !imdb.isNullOrEmpty() && imdb in watchedMovieIds
    }

    fun isEpisodeReleased(episode: Episode, todayIso: String): Boolean {
        val air = episode.airDate?.trim()?.take(10)
        if (air.isNullOrEmpty() || air.length < 10) return true
        return air <= todayIso
    }

    fun releasedEpisodes(episodes: List<Episode>, todayIso: String): List<Episode> =
        episodes.filter { isEpisodeReleased(it, todayIso) }

    fun areAllReleasedEpisodesWatched(
        episodes: List<Episode>,
        watchedEpisodeIds: Set<String>,
        todayIso: String
    ): Boolean {
        val released = releasedEpisodes(episodes, todayIso)
        if (released.isEmpty()) return false
        return released.all { it.id in watchedEpisodeIds }
    }

    fun isSeasonWatched(
        episodes: List<Episode>,
        seasonNumber: Int,
        watchedEpisodeIds: Set<String>,
        todayIso: String
    ): Boolean = areAllReleasedEpisodesWatched(
        episodes = episodes.filter { it.seasonNumber == seasonNumber },
        watchedEpisodeIds = watchedEpisodeIds,
        todayIso = todayIso
    )

    fun isSeriesWatched(
        episodes: List<Episode>,
        watchedEpisodeIds: Set<String>,
        todayIso: String
    ): Boolean = areAllReleasedEpisodesWatched(
        episodes = episodes,
        watchedEpisodeIds = watchedEpisodeIds,
        todayIso = todayIso
    )

    /**
     * Picks the next unwatched episode in (season, episode) order:
     * - When [afterEpisode] is provided, searches strictly after it first, then wraps to the first
     *   unwatched episode overall if none remain after it.
     * - Returns `null` when every episode is watched or [episodes] is empty.
     */
    fun nextUnwatchedEpisode(
        episodes: List<Episode>,
        watchedEpisodeIds: Set<String>,
        afterEpisode: Episode? = null
    ): Episode? {
        if (episodes.isEmpty()) return null
        val ordered = episodes.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
        if (afterEpisode != null) {
            val idx = ordered.indexOfFirst { it.id == afterEpisode.id }
            if (idx >= 0) {
                ordered.drop(idx + 1).firstOrNull { it.id !in watchedEpisodeIds }?.let { return it }
            }
        }
        return ordered.firstOrNull { it.id !in watchedEpisodeIds }
    }

    data class NextUpResolution(
        val targetEpisode: Episode,
        val existingProgress: WatchProgress?
    )

    /**
     * Picks the next released unwatched episode for Continue Watching after marking an episode,
     * season, or Continue Watching series card watched. Returns `null` when all released episodes
     * are watched so the series leaves Continue Watching.
     */
    fun resolveNextContinueWatchingEpisode(
        episodes: List<Episode>,
        watchedEpisodeIds: Set<String>,
        afterEpisode: Episode? = null,
        todayIso: String = todayIso()
    ): Episode? {
        val released = releasedEpisodes(episodes, todayIso)
        if (released.isEmpty()) return null
        return nextUnwatchedEpisode(
            episodes = released,
            watchedEpisodeIds = watchedEpisodeIds,
            afterEpisode = afterEpisode
        )
    }

    /**
     * Decides whether a manual watched mark on a series should advance Continue Watching to a
     * "next up" episode, while preserving any existing in-progress record on that episode:
     * - Returns `null` if the series was not already in Continue Watching (never-started series
     *   must not be added to Continue Watching).
     * - Returns `null` if no released unwatched episode remains (finished series leave CW).
     * - Otherwise returns the next released unwatched episode along with any existing progress
     *   row for it so its saved position/duration are never overwritten with 0.
     */
    fun resolveNextUpAfterManualMark(
        episodes: List<Episode>,
        priorSeriesHistory: List<WatchProgress>,
        updatedWatchedIds: Set<String>,
        afterEpisode: Episode? = null,
        todayIso: String = todayIso()
    ): NextUpResolution? {
        if (SeriesPlaybackPolicy.latestContinueWatchingCards(priorSeriesHistory).isEmpty()) {
            return null
        }
        val nextEp = resolveNextContinueWatchingEpisode(
            episodes = episodes,
            watchedEpisodeIds = updatedWatchedIds,
            afterEpisode = afterEpisode,
            todayIso = todayIso
        ) ?: return null
        val existing = priorSeriesHistory.firstOrNull {
            it.contentId == nextEp.id || it.episodeId == nextEp.id
        }
        return NextUpResolution(targetEpisode = nextEp, existingProgress = existing)
    }

    /**
     * Pure merge rule for writing a "next up" row: if a non-tombstoned row already exists for
     * the target episode, preserve its saved position/duration (never overwrite with 0) and only
     * bump `updatedAt` so it becomes the series' Continue Watching entry.
     */
    fun buildNextUpProgress(
        item: MediaItem,
        episode: Episode,
        existingProgress: WatchProgress?,
        updatedAtMs: Long
    ): WatchProgress {
        if (existingProgress != null) {
            return existingProgress.copy(
                updatedAt = maxOf(existingProgress.updatedAt, updatedAtMs)
            )
        }
        val label = "S${episode.seasonNumber}E${episode.episodeNumber} · ${episode.title}"
        return WatchProgress(
            contentId = episode.id,
            title = item.title,
            type = item.type,
            posterUrl = item.posterUrl,
            backdropUrl = item.backdropUrl,
            positionMs = 0L,
            durationMs = 0L,
            episodeId = episode.id,
            episodeLabel = label,
            updatedAt = updatedAtMs,
            rawType = item.rawType
        )
    }

    /**
     * Resolves which episode Details Play CTA should target after toggling an episode's watched state:
     * - Marking watched advances from the toggled episode to the next unwatched episode.
     * - Marking unwatched returns to the earliest unwatched episode (including the newly unmarked one).
     */
    fun resolveTargetEpisodeAfterToggle(
        episodes: List<Episode>,
        toggledEpisode: Episode,
        markedWatched: Boolean,
        updatedWatchedIds: Set<String>,
        currentSelectedEpisode: Episode?
    ): Episode? {
        if (episodes.isEmpty()) return currentSelectedEpisode
        return if (markedWatched) {
            if (currentSelectedEpisode == null || currentSelectedEpisode.id == toggledEpisode.id) {
                nextUnwatchedEpisode(episodes, updatedWatchedIds, afterEpisode = toggledEpisode)
                    ?: currentSelectedEpisode
            } else {
                currentSelectedEpisode
            }
        } else {
            nextUnwatchedEpisode(episodes, updatedWatchedIds) ?: toggledEpisode
        }
    }
}
