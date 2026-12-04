package com.quern.app.ui.screens

import com.quern.app.data.SourceStreamGuard
import com.quern.app.domain.model.Episode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

data class EpisodeWatchRecord(
    val profileId: String,
    val contentId: String,
    val episodeId: String?,
    val positionMs: Long,
    val durationMs: Long
)

data class PreviouslyOnRecap(
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val synopsis: String
)

/**
 * Pure policy for episode Spoiler Shield:
 * When enabled, unwatched or only partially watched episodes mask their thumbnail,
 * title, and "Previously on..." recap until the active profile finishes that exact episode.
 */
object SpoilerShieldPolicy {

    fun isEpisodeRecordWatched(positionMs: Long, durationMs: Long): Boolean =
        SourceStreamGuard.isFinishedProgress(positionMs, durationMs)

    fun watchedEpisodeIdsForProfile(
        activeProfileId: String,
        records: Collection<EpisodeWatchRecord>
    ): Set<String> {
        val targetProfile = activeProfileId.trim()
        if (targetProfile.isEmpty()) return emptySet()
        return records
            .asSequence()
            .filter { it.profileId == targetProfile && isEpisodeRecordWatched(it.positionMs, it.durationMs) }
            .mapNotNull { record ->
                record.episodeId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: record.contentId.trim().takeIf { it.isNotEmpty() }
            }
            .toSet()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeWatchedEpisodeIds(
        activeProfileId: Flow<String>,
        observeProfileRecords: (String) -> Flow<List<EpisodeWatchRecord>>
    ): Flow<Set<String>> = activeProfileId
        .distinctUntilChanged()
        .flatMapLatest { pid ->
            observeProfileRecords(pid).map { rows ->
                watchedEpisodeIdsForProfile(activeProfileId = pid, records = rows)
            }
        }
        .distinctUntilChanged()

    fun shouldMaskEpisode(
        hideSpoilers: Boolean,
        episodeId: String,
        watchedEpisodeIds: Set<String>
    ): Boolean {
        if (!hideSpoilers) return false
        val clean = episodeId.trim()
        if (clean.isEmpty()) return true
        return clean !in watchedEpisodeIds
    }

    fun shouldShowPreviouslyOnRecap(
        hideSpoilers: Boolean,
        previousEpisodeId: String,
        watchedEpisodeIds: Set<String>
    ): Boolean = !shouldMaskEpisode(
        hideSpoilers = hideSpoilers,
        episodeId = previousEpisodeId,
        watchedEpisodeIds = watchedEpisodeIds
    )

    fun resolvePreviouslyOnRecap(
        previousEpisode: Episode?,
        hideSpoilers: Boolean,
        watchedEpisodeIds: Set<String>
    ): PreviouslyOnRecap? {
        if (previousEpisode == null) return null
        val synopsis = previousEpisode.overview?.trim().orEmpty()
        if (synopsis.isEmpty()) return null
        if (!shouldShowPreviouslyOnRecap(hideSpoilers, previousEpisode.id, watchedEpisodeIds)) {
            return null
        }
        return PreviouslyOnRecap(
            seasonNumber = previousEpisode.seasonNumber,
            episodeNumber = previousEpisode.episodeNumber,
            title = previousEpisode.title,
            synopsis = synopsis
        )
    }

    fun safeEpisodeTitle(
        hideSpoilers: Boolean,
        episodeId: String,
        episodeNumber: Int,
        originalTitle: String,
        watchedEpisodeIds: Set<String>,
        isArabic: Boolean
    ): String {
        if (!shouldMaskEpisode(hideSpoilers, episodeId, watchedEpisodeIds)) {
            return originalTitle
        }
        return if (isArabic) "الحلقة $episodeNumber" else "Episode $episodeNumber"
    }
}
