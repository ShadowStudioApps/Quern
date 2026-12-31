package com.quern.app.data

import com.quern.app.data.servers.cleanServerUrl
import androidx.room.withTransaction
import com.quern.app.data.addons.AddonRepository
import com.quern.app.data.addons.HomeCatalogSpec
import com.quern.app.data.debrid.DebridManager
import com.quern.app.data.local.FavoriteDao
import com.quern.app.data.local.FavoriteEntity
import com.quern.app.data.local.QuernDatabase
import com.quern.app.data.local.CodecLearning
import com.quern.app.data.local.CodecMemoryStore
import com.quern.app.data.local.CodecStat
import com.quern.app.data.local.RememberedSeriesSource
import com.quern.app.data.local.SourceMemoryDao
import com.quern.app.data.local.SourceMemoryEntity
import com.quern.app.data.local.TombstoneDao
import com.quern.app.data.local.TombstoneEntity
import com.quern.app.data.local.WatchHistoryDao
import com.quern.app.data.local.WatchHistoryEntity
import com.quern.app.data.metadata.TmdbClient
import com.quern.app.data.metadata.TraktClient
import com.quern.app.data.servers.MediaServerManager
import com.quern.app.data.local.CollectionStore
import com.quern.app.domain.model.CollectionFolder
import com.quern.app.domain.model.FolderSource
import com.quern.app.domain.model.HomeCollection
import com.quern.app.domain.model.CollectionSourceOption
import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import com.quern.app.domain.model.SubtitleTrack
import com.quern.app.domain.model.TmdbHomeRowSpec
import com.quern.app.domain.model.WatchProgress
import com.quern.app.domain.model.applyHomeRowOrder
import com.quern.app.domain.model.serverHomeRowKey
import com.quern.app.player.SeriesPlaybackPolicy
import com.quern.app.ui.screens.EpisodeWatchRecord
import com.quern.app.ui.screens.SpoilerShieldPolicy
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap
import java.security.MessageDigest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import android.os.SystemClock
import android.util.Log

/** Tombstone kinds shared with the sync engine. */
const val KIND_FAVORITE = "favorite"
const val KIND_PROGRESS = "progress"

class QuernRepository(
    val addonRepository: AddonRepository,
    val debridManager: DebridManager,
    val serverManager: MediaServerManager,
    val tmdbClient: TmdbClient,
    val traktClient: TraktClient,
    private val database: QuernDatabase,
    private val historyDao: WatchHistoryDao,
    private val favoriteDao: FavoriteDao,
    private val tombstoneDao: TombstoneDao,
    private val sourceMemoryDao: SourceMemoryDao,
    private val codecMemoryStore: CodecMemoryStore? = null,
    /** Active profile id; history and favorites are kept per profile. */
    activeProfileId: Flow<String>,
    /** Current active profile id, read at write time. */
    private val currentProfileId: () -> String
) {
    private val profileId: Flow<String> = activeProfileId.distinctUntilChanged()

    suspend fun rankPlaybackSources(
        title: MediaItem,
        sources: List<StreamSource>,
        preferredService: SourceOrigin? = null,
        deviceFilter: DeviceSourceFilter = DeviceSourceFilter(),
        preferredAddonId: String? = null,
        rememberedSource: RememberedSeriesSource? = null
    ): List<StreamSource> =
        playbackRanking(title, sources, preferredService, deviceFilter, preferredAddonId, rememberedSource).sources

    internal suspend fun playbackRanking(
        title: MediaItem,
        sources: List<StreamSource>,
        preferredService: SourceOrigin?,
        deviceFilter: DeviceSourceFilter,
        preferredAddonId: String?,
        rememberedSource: RememberedSeriesSource? = null
    ): PlaybackRanking {
        val memory = sourceMemoryDao.forTitle(sourceMemoryTitleId(title))
            .associateBy { Triple(it.addonId, it.quality, it.service) }
        val codecStats = codecMemoryStore?.snapshot().orEmpty()
        // Hundreds of sources are matched against several patterns: keep that off the UI thread.
        return withContext(Dispatchers.Default) {
            playbackRankingWithMemory(
                sources = sources,
                memory = memory,
                preferredService = preferredService,
                codecStats = codecStats,
                deviceFilter = deviceFilter,
                preferredAddonId = preferredAddonId,
                rememberedSource = rememberedSource
            )
        }
    }

    fun recordDeviceCodecResult(source: StreamSource, succeeded: Boolean) {
        if (succeeded && SourceStreamGuard.isSuspectStreamText(source)) return
        codecMemoryStore?.recordResult(source, succeeded)
    }

    suspend fun getWorkedTitleIds(): Set<String> =
        sourceMemoryDao.allWithSuccesses()
            .asSequence()
            .filter { !SourceStreamGuard.isSuspectText(it.lastTitle) }
            .map { it.titleId }
            .toSet()

    suspend fun recordPlaybackSourceResult(title: MediaItem, source: StreamSource, succeeded: Boolean) {
        if (source.addonId.isNullOrBlank()) return
        if (succeeded && SourceStreamGuard.isSuspectStreamText(source)) return
        val (addonId, quality, service) = sourceMemoryKey(source)
        sourceMemoryDao.record(
            SourceMemoryEntity(
                titleId = sourceMemoryTitleId(title),
                addonId = addonId,
                quality = quality,
                service = service,
                successes = if (succeeded) 1 else 0,
                failures = if (succeeded) 0 else 1,
                lastResultAt = System.currentTimeMillis(),
                lastTitle = SourceStreamGuard.sanitizeTitleForMemory(source)
            )
        )
    }

    suspend fun cleanupSuspectSourceMemory(): Int =
        cleanupSuspectSourceMemoryEntries(sourceMemoryDao)

    fun clearCodecMemory() {
        codecMemoryStore?.clear()
    }

    private fun sourceMemoryTitleId(title: MediaItem): String =
        hashSourceMemoryId("${title.type.name}:${title.imdbId ?: title.id}")

    @OptIn(ExperimentalCoroutinesApi::class)
    val continueWatching: Flow<List<WatchProgress>> = profileId.flatMapLatest { historyDao.observeRecent(it) }.map { list ->
        val origins = serverManager.configuredOrigins()
        list.map {
            WatchProgress(
                contentId = it.contentId,
                title = it.title,
                type = MediaType.fromStremio(it.mediaType),
                posterUrl = it.posterUrl.cleanServerUrl(it.contentId, origins),
                backdropUrl = it.backdropUrl.cleanServerUrl(it.contentId, origins),
                positionMs = it.positionMs,
                durationMs = it.durationMs,
                episodeId = it.episodeId,
                episodeLabel = it.episodeLabel,
                lastStreamUrl = it.lastStreamUrl.cleanServerUrl(it.contentId, origins),
                updatedAt = it.updatedAt,
                rawType = MediaType.customRawTypeOrNull(it.mediaType)
            )
        }
    }

    private val progressCacheLock = Any()
    @Volatile
    private var progressMemoryCache: Map<String, WatchProgress> = emptyMap()
    // Session detail cache (capped at 200) for fast A -> B -> BACK returns; never caches personal servers.
    private val detailMemoryCache = ConcurrentHashMap<String, MediaDetail>()

    private fun putProgressCache(contentId: String, progress: WatchProgress) {
        synchronized(progressCacheLock) {
            progressMemoryCache = progressMemoryCache + (contentId to progress)
        }
    }

    private fun removeProgressCache(contentId: String) {
        synchronized(progressCacheLock) {
            if (contentId in progressMemoryCache) {
                progressMemoryCache = progressMemoryCache - contentId
            }
        }
    }

    fun getCachedWatchProgress(contentId: String): WatchProgress? =
        progressMemoryCache[contentId]

    @OptIn(ExperimentalCoroutinesApi::class)
    val watchedMovieIds: Flow<Set<String>> = profileId.flatMapLatest { pid ->
        historyDao.observeAllForProfile(pid).map { rows ->
            val origins = serverManager.configuredOrigins()
            val nextCache = HashMap<String, WatchProgress>(rows.size)
            val watchedMovies = HashSet<String>()
            for (row in rows) {
                val wp = WatchProgress(
                    contentId = row.contentId,
                    title = row.title,
                    type = MediaType.fromStremio(row.mediaType),
                    posterUrl = row.posterUrl.cleanServerUrl(row.contentId, origins),
                    backdropUrl = row.backdropUrl.cleanServerUrl(row.contentId, origins),
                    positionMs = row.positionMs,
                    durationMs = row.durationMs,
                    episodeId = row.episodeId,
                    episodeLabel = row.episodeLabel,
                    lastStreamUrl = row.lastStreamUrl.cleanServerUrl(row.contentId, origins),
                    updatedAt = row.updatedAt,
                    rawType = MediaType.customRawTypeOrNull(row.mediaType)
                )
                nextCache[row.contentId] = wp
                if (!wp.isEpisodic && WatchedPolicy.isRecordWatched(row.positionMs, row.durationMs)) {
                    watchedMovies.add(row.contentId)
                }
            }
            synchronized(progressCacheLock) {
                progressMemoryCache = nextCache
            }
            watchedMovies.toSet()
        }
    }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    val episodeProgressMap: Flow<Map<String, Float>> = profileId.flatMapLatest { pid ->
        historyDao.observeAllForProfile(pid).map { rows ->
            buildMap {
                for (row in rows) {
                    val epId = row.episodeId?.takeIf { it.isNotBlank() } ?: continue
                    if (row.durationMs > 0L && row.positionMs > 0L && !WatchedPolicy.isRecordWatched(row.positionMs, row.durationMs)) {
                        put(epId, (row.positionMs.toFloat() / row.durationMs.toFloat()).coerceIn(0.02f, 0.92f))
                    }
                }
            }
        }
    }.distinctUntilChanged()

    val watchedEpisodeIds: Flow<Set<String>> = SpoilerShieldPolicy.observeWatchedEpisodeIds(
        activeProfileId = profileId,
        observeProfileRecords = { pid ->
            historyDao.observeAllForProfile(pid).map { rows ->
                rows.map { row ->
                    EpisodeWatchRecord(
                        profileId = row.profileId,
                        contentId = row.contentId,
                        episodeId = row.episodeId,
                        positionMs = row.positionMs,
                        durationMs = row.durationMs
                    )
                }
            }
        }
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val favorites: Flow<List<MediaItem>> = profileId.flatMapLatest { favoriteDao.observeAll(it) }.map { list ->
        val origins = serverManager.configuredOrigins()
        list.map {
            MediaItem(
                id = it.contentId,
                title = it.title,
                type = MediaType.fromStremio(it.mediaType),
                posterUrl = it.posterUrl.cleanServerUrl(it.contentId, origins),
                backdropUrl = it.backdropUrl.cleanServerUrl(it.contentId, origins),
                year = it.year,
                rating = it.rating,
                origin = runCatching { SourceOrigin.valueOf(it.origin) }.getOrDefault(SourceOrigin.ADDON),
                sourceId = it.sourceId,
                rawType = MediaType.customRawTypeOrNull(it.mediaType)
            )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeIsFavorite(contentId: String): Flow<Boolean> =
        profileId.flatMapLatest { favoriteDao.observeIsFavorite(it, contentId) }

    suspend fun toggleFavorite(item: MediaItem, currentlyFavorite: Boolean) {
        val pid = currentProfileId()
        if (currentlyFavorite) {
            val addedAt = favoriteDao.getAllRows()
                .firstOrNull { it.profileId == pid && it.contentId == item.id }?.addedAt ?: 0L
            favoriteDao.delete(pid, item.id)
            // Lets account sync remove it on the other devices too.
            val deletedAt = removalTimestamp(System.currentTimeMillis(), addedAt)
            tombstoneDao.upsert(TombstoneEntity(KIND_FAVORITE, pid, item.id, deletedAt))
        } else {
            val origins = serverManager.configuredOrigins()
            tombstoneDao.delete(KIND_FAVORITE, pid, item.id)
            favoriteDao.upsert(
                FavoriteEntity(
                    profileId = pid,
                    contentId = item.id,
                    title = item.title,
                    mediaType = item.effectiveStremioType,
                    posterUrl = item.posterUrl.cleanServerUrl(item.id, origins),
                    backdropUrl = item.backdropUrl.cleanServerUrl(item.id, origins),
                    year = item.year,
                    rating = item.rating,
                    origin = item.origin.name,
                    sourceId = item.sourceId,
                    addedAt = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun WatchProgress.withCleanServerUrls(): WatchProgress {
        val origins = serverManager.configuredOrigins()
        return copy(
            posterUrl = posterUrl.cleanServerUrl(contentId, origins),
            backdropUrl = backdropUrl.cleanServerUrl(contentId, origins),
            lastStreamUrl = lastStreamUrl.cleanServerUrl(contentId, origins)
        )
    }

    suspend fun saveWatchProgress(
        progress: WatchProgress,
        extraProfileIds: Set<String> = emptySet()
    ) {
        if (progress.durationMs <= 0L) return
        val pid = currentProfileId()
        val now = System.currentTimeMillis()
        val targetProfiles = LinkedHashSet<String>().apply {
            add(pid)
            extraProfileIds.forEach { if (it.isNotBlank()) add(it) }
        }
        val cleanProgress = progress.withCleanServerUrls()
        database.withTransaction {
            for (profile in targetProfiles) {
                val entity = WatchHistoryEntity(
                    profileId = profile,
                    contentId = progress.contentId,
                    title = progress.title,
                    mediaType = progress.effectiveStremioType,
                    posterUrl = cleanProgress.posterUrl,
                    backdropUrl = cleanProgress.backdropUrl,
                    positionMs = progress.positionMs,
                    durationMs = progress.durationMs,
                    episodeId = progress.episodeId,
                    episodeLabel = progress.episodeLabel,
                    lastStreamUrl = cleanProgress.lastStreamUrl,
                    updatedAt = now
                )
                tombstoneDao.delete(KIND_PROGRESS, profile, progress.contentId)
                historyDao.upsert(entity)
            }
        }
        putProgressCache(progress.contentId, cleanProgress.copy(updatedAt = now))
    }

    suspend fun markMovieWatched(item: MediaItem) {
        val ids = listOfNotNull(
            item.id.trim().takeIf { it.isNotEmpty() },
            item.imdbId?.trim()?.takeIf { it.isNotEmpty() }
        ).distinct()
        if (ids.isEmpty()) return
        val pid = currentProfileId()
        val now = System.currentTimeMillis()
        val duration = WatchedPolicy.MANUAL_WATCHED_DURATION_MS
        val origins = serverManager.configuredOrigins()
        database.withTransaction {
            for (cid in ids) {
                tombstoneDao.delete(KIND_PROGRESS, pid, cid)
                historyDao.upsert(
                    WatchHistoryEntity(
                        profileId = pid,
                        contentId = cid,
                        title = item.title,
                        mediaType = item.effectiveStremioType,
                        posterUrl = item.posterUrl.cleanServerUrl(cid, origins),
                        backdropUrl = item.backdropUrl.cleanServerUrl(cid, origins),
                        positionMs = duration,
                        durationMs = duration,
                        episodeId = null,
                        episodeLabel = null,
                        lastStreamUrl = null,
                        updatedAt = now
                    )
                )
                putProgressCache(
                    cid,
                    WatchProgress(
                        contentId = cid,
                        title = item.title,
                        type = item.type,
                        posterUrl = item.posterUrl.cleanServerUrl(cid, origins),
                        backdropUrl = item.backdropUrl.cleanServerUrl(cid, origins),
                        positionMs = duration,
                        durationMs = duration,
                        updatedAt = now,
                        rawType = item.rawType
                    )
                )
            }
        }
    }

    suspend fun markMovieUnwatched(item: MediaItem) {
        val ids = listOfNotNull(
            item.id.trim().takeIf { it.isNotEmpty() },
            item.imdbId?.trim()?.takeIf { it.isNotEmpty() }
        ).distinct()
        if (ids.isEmpty()) return
        val pid = currentProfileId()
        val now = System.currentTimeMillis()
        database.withTransaction {
            for (cid in ids) {
                historyDao.delete(pid, cid)
                tombstoneDao.upsert(TombstoneEntity(KIND_PROGRESS, pid, cid, now))
                removeProgressCache(cid)
            }
        }
    }

    suspend fun markEpisodesWatched(item: MediaItem, episodes: List<Episode>): Long {
        if (episodes.isEmpty()) return System.currentTimeMillis()
        val pid = currentProfileId()
        val now = System.currentTimeMillis()
        val duration = WatchedPolicy.MANUAL_WATCHED_DURATION_MS
        val origins = serverManager.configuredOrigins()
        var lastTs = now
        database.withTransaction {
            episodes.forEachIndexed { idx, ep ->
                val ts = now + idx
                lastTs = ts
                tombstoneDao.delete(KIND_PROGRESS, pid, ep.id)
                val label = "S${ep.seasonNumber}E${ep.episodeNumber} · ${ep.title}"
                historyDao.upsert(
                    WatchHistoryEntity(
                        profileId = pid,
                        contentId = ep.id,
                        title = item.title,
                        mediaType = item.effectiveStremioType,
                        posterUrl = item.posterUrl.cleanServerUrl(ep.id, origins),
                        backdropUrl = item.backdropUrl.cleanServerUrl(ep.id, origins),
                        positionMs = duration,
                        durationMs = duration,
                        episodeId = ep.id,
                        episodeLabel = label,
                        lastStreamUrl = null,
                        updatedAt = ts
                    )
                )
                putProgressCache(
                    ep.id,
                    WatchProgress(
                        contentId = ep.id,
                        title = item.title,
                        type = item.type,
                        posterUrl = item.posterUrl.cleanServerUrl(ep.id, origins),
                        backdropUrl = item.backdropUrl.cleanServerUrl(ep.id, origins),
                        positionMs = duration,
                        durationMs = duration,
                        episodeId = ep.id,
                        episodeLabel = label,
                        updatedAt = ts,
                        rawType = item.rawType
                    )
                )
            }
        }
        return lastTs
    }

    /**
     * Returns all live (non-tombstoned) watch-history records in the active profile that belong
     * to the given series [item] (matched by canonical series title ID).
     */
    suspend fun getSeriesWatchHistory(item: MediaItem): List<WatchProgress> {
        val pid = currentProfileId()
        val origins = serverManager.configuredOrigins()
        val candidateTitleIds = buildSet {
            item.id.trim().takeIf { it.isNotEmpty() }?.let { add(SeriesPlaybackPolicy.titleProgressKey(it)) }
            item.imdbId?.trim()?.takeIf { it.isNotEmpty() }?.let { add(SeriesPlaybackPolicy.titleProgressKey(it)) }
            item.tmdbId?.let { add(SeriesPlaybackPolicy.titleProgressKey("tmdb:series:$it")) }
        }
        if (candidateTitleIds.isEmpty()) return emptyList()
        return historyDao.getAllRows()
            .asSequence()
            .filter {
                it.profileId == pid && (
                    MediaType.fromStremio(it.mediaType) == MediaType.SERIES ||
                        !it.episodeId.isNullOrBlank() ||
                        !it.episodeLabel.isNullOrBlank()
                    )
            }
            .map {
                WatchProgress(
                    contentId = it.contentId,
                    title = it.title,
                    type = MediaType.fromStremio(it.mediaType),
                    posterUrl = it.posterUrl.cleanServerUrl(it.contentId, origins),
                    backdropUrl = it.backdropUrl.cleanServerUrl(it.contentId, origins),
                    positionMs = it.positionMs,
                    durationMs = it.durationMs,
                    episodeId = it.episodeId,
                    episodeLabel = it.episodeLabel,
                    lastStreamUrl = it.lastStreamUrl.cleanServerUrl(it.contentId, origins),
                    updatedAt = it.updatedAt,
                    rawType = MediaType.customRawTypeOrNull(it.mediaType)
                )
            }
            .filter { row ->
                SeriesPlaybackPolicy.titleProgressKey(
                    SeriesPlaybackPolicy.continueWatchingTitleId(row)
                ) in candidateTitleIds
            }
            .toList()
    }

    /**
     * Records the next unwatched episode for Continue Watching without ever erasing existing
     * progress: if a row already exists for [episode], keeps its position/duration and only bumps
     * `updatedAt`; otherwise inserts a zero-position "next up" entry and clears any tombstone.
     */
    suspend fun upsertNextUpEpisode(
        item: MediaItem,
        episode: Episode,
        minTimestampMs: Long = System.currentTimeMillis()
    ) {
        val pid = currentProfileId()
        val ts = maxOf(System.currentTimeMillis(), minTimestampMs)
        val origins = serverManager.configuredOrigins()
        database.withTransaction {
            val existingEntity = historyDao.getById(pid, episode.id)
            if (existingEntity != null) {
                val bumpedTs = maxOf(existingEntity.updatedAt, ts)
                val updated = existingEntity.copy(updatedAt = bumpedTs)
                tombstoneDao.delete(KIND_PROGRESS, pid, episode.id)
                historyDao.upsert(updated)
                putProgressCache(
                    episode.id,
                    WatchProgress(
                        contentId = updated.contentId,
                        title = updated.title,
                        type = MediaType.fromStremio(updated.mediaType),
                        posterUrl = updated.posterUrl.cleanServerUrl(updated.contentId, origins),
                        backdropUrl = updated.backdropUrl.cleanServerUrl(updated.contentId, origins),
                        positionMs = updated.positionMs,
                        durationMs = updated.durationMs,
                        episodeId = updated.episodeId,
                        episodeLabel = updated.episodeLabel,
                        lastStreamUrl = updated.lastStreamUrl.cleanServerUrl(updated.contentId, origins),
                        updatedAt = bumpedTs,
                        rawType = MediaType.customRawTypeOrNull(updated.mediaType)
                    )
                )
                return@withTransaction
            }
            val cleanPoster = item.posterUrl.cleanServerUrl(episode.id, origins)
            val cleanBackdrop = item.backdropUrl.cleanServerUrl(episode.id, origins)
            val nextUp = WatchedPolicy.buildNextUpProgress(
                item = item.copy(posterUrl = cleanPoster, backdropUrl = cleanBackdrop),
                episode = episode,
                existingProgress = null,
                updatedAtMs = ts
            )
            tombstoneDao.delete(KIND_PROGRESS, pid, episode.id)
            historyDao.upsert(
                WatchHistoryEntity(
                    profileId = pid,
                    contentId = nextUp.contentId,
                    title = nextUp.title,
                    mediaType = nextUp.effectiveStremioType,
                    posterUrl = nextUp.posterUrl,
                    backdropUrl = nextUp.backdropUrl,
                    positionMs = nextUp.positionMs,
                    durationMs = nextUp.durationMs,
                    episodeId = nextUp.episodeId,
                    episodeLabel = nextUp.episodeLabel,
                    lastStreamUrl = null,
                    updatedAt = nextUp.updatedAt
                )
            )
            putProgressCache(episode.id, nextUp)
        }
    }

    suspend fun markEpisodesUnwatched(episodes: List<Episode>) {
        if (episodes.isEmpty()) return
        val pid = currentProfileId()
        val now = System.currentTimeMillis()
        database.withTransaction {
            for (ep in episodes) {
                historyDao.delete(pid, ep.id)
                tombstoneDao.upsert(TombstoneEntity(KIND_PROGRESS, pid, ep.id, now))
                removeProgressCache(ep.id)
            }
        }
    }

    /**
     * Marks a Continue Watching card watched:
     * - Movie: marks the movie finished using the manual-mark sentinel (leaves Continue Watching).
     * - Series: marks ONLY that card's episode finished using the manual-mark sentinel (leaves Continue Watching).
     */
    suspend fun markContinueWatchingWatched(progress: WatchProgress) {
        if (!progress.isEpisodic) {
            val detailItem = SeriesPlaybackPolicy.continueWatchingDetailItem(progress)
            markMovieWatched(detailItem.copy(id = progress.contentId))
            return
        }
        val pid = currentProfileId()
        val now = System.currentTimeMillis()
        val duration = WatchedPolicy.MANUAL_WATCHED_DURATION_MS
        val epId = progress.episodeId?.takeIf { it.isNotBlank() } ?: progress.contentId
        val cleanProgress = progress.withCleanServerUrls()
        database.withTransaction {
            tombstoneDao.delete(KIND_PROGRESS, pid, progress.contentId)
            historyDao.upsert(
                WatchHistoryEntity(
                    profileId = pid,
                    contentId = progress.contentId,
                    title = progress.title,
                    mediaType = progress.effectiveStremioType,
                    posterUrl = cleanProgress.posterUrl,
                    backdropUrl = cleanProgress.backdropUrl,
                    positionMs = duration,
                    durationMs = duration,
                    episodeId = epId,
                    episodeLabel = progress.episodeLabel,
                    lastStreamUrl = cleanProgress.lastStreamUrl,
                    updatedAt = now
                )
            )
            putProgressCache(
                progress.contentId,
                cleanProgress.copy(
                    positionMs = duration,
                    durationMs = duration,
                    episodeId = epId,
                    updatedAt = now
                )
            )
        }
    }

    /**
     * Removes a title from Continue Watching and writes `progress` tombstones in one transaction
     * so sync does not resurrect it from an older remote copy.
     * For series, deletes every episode progress record matching the same series title id so
     * no older episode record brings the card back.
     */
    suspend fun removeFromContinueWatching(progress: WatchProgress) {
        val pid = currentProfileId()
        val now = System.currentTimeMillis()
        if (!progress.isEpisodic) {
            val titleId = SeriesPlaybackPolicy.continueWatchingTitleId(progress)
            val ids = listOfNotNull(
                progress.contentId.trim().takeIf { it.isNotEmpty() },
                titleId.takeIf { it.isNotEmpty() }
            ).distinct()
            database.withTransaction {
                for (cid in ids) {
                    historyDao.delete(pid, cid)
                    tombstoneDao.upsert(
                        TombstoneEntity(KIND_PROGRESS, pid, cid, removalTimestamp(now, progress.updatedAt))
                    )
                    removeProgressCache(cid)
                }
            }
            return
        }
        val origins = serverManager.configuredOrigins()
        val profileRows = historyDao.getAllRows()
            .asSequence()
            .filter { it.profileId == pid }
            .map {
                WatchProgress(
                    contentId = it.contentId,
                    title = it.title,
                    type = MediaType.fromStremio(it.mediaType),
                    posterUrl = it.posterUrl.cleanServerUrl(it.contentId, origins),
                    backdropUrl = it.backdropUrl.cleanServerUrl(it.contentId, origins),
                    positionMs = it.positionMs,
                    durationMs = it.durationMs,
                    episodeId = it.episodeId,
                    episodeLabel = it.episodeLabel,
                    lastStreamUrl = it.lastStreamUrl.cleanServerUrl(it.contentId, origins),
                    updatedAt = it.updatedAt,
                    rawType = MediaType.customRawTypeOrNull(it.mediaType)
                )
            }
            .toList()
        val idsToRemove = matchingSeriesProgressContentIds(profileRows, progress)
        val updatedAtById = profileRows.associate { it.contentId.trim() to it.updatedAt }
        database.withTransaction {
            for (cid in idsToRemove) {
                historyDao.delete(pid, cid)
                val deletedAt = removalTimestamp(now, updatedAtById[cid] ?: 0L)
                tombstoneDao.upsert(TombstoneEntity(KIND_PROGRESS, pid, cid, deletedAt))
                removeProgressCache(cid)
            }
        }
    }

    companion object {
        internal suspend fun loadPlaybackSources(
            detail: MediaDetail,
            episodeId: String?,
            serverStreams: suspend (String, String) -> List<StreamSource>,
            addonStreams: suspend (MediaType, String, String?) -> List<StreamSource>,
            addonSubtitles: suspend (MediaType, String, String?) -> List<SubtitleTrack>
        ): Pair<List<StreamSource>, List<SubtitleTrack>> = coroutineScope {
            val item = detail.item

            val serverStreamsTask = async {
                if (!item.sourceId.isNullOrBlank() && item.origin in setOf(
                        SourceOrigin.JELLYFIN, SourceOrigin.EMBY, SourceOrigin.PLEX, SourceOrigin.WEBDAV
                    )
                ) {
                    serverStreams(item.sourceId, episodeId ?: item.id)
                } else {
                    emptyList()
                }
            }

            val addonLookupId = playbackAddonLookupId(item, episodeId)

            val addonStreamsTask = async {
                if (addonLookupId != null) {
                    addonStreams(item.type, addonLookupId, item.rawType)
                } else {
                    emptyList()
                }
            }

            val subtitlesTask = async {
                if (addonLookupId != null) {
                    addonSubtitles(item.type, addonLookupId, item.rawType)
                } else {
                    emptyList()
                }
            }

            val allStreams = serverStreamsTask.await() + addonStreamsTask.await()
            val embeddedSubs = allStreams.flatMap { it.subtitles }
            val allSubtitles = (subtitlesTask.await() + embeddedSubs).distinctBy { it.url }

            allStreams to allSubtitles
        }

        /**
         * Sync keeps the newer of a row and its tombstone. A row written by a device with a fast
         * clock can be ahead of this one, so a removal must always be stamped after it.
         */
        internal fun removalTimestamp(nowMs: Long, rowUpdatedAtMs: Long): Long =
            maxOf(nowMs, rowUpdatedAtMs + 1)

        internal fun matchingSeriesProgressContentIds(
            allProfileRows: List<WatchProgress>,
            target: WatchProgress
        ): List<String> {
            val targetTitleId = SeriesPlaybackPolicy.continueWatchingTitleId(target)
            val ids = LinkedHashSet<String>()
            target.contentId.trim().takeIf { it.isNotEmpty() }?.let(ids::add)
            for (row in allProfileRows) {
                if (row.isEpisodic &&
                    SeriesPlaybackPolicy.continueWatchingTitleId(row) == targetTitleId
                ) {
                    row.contentId.trim().takeIf { it.isNotEmpty() }?.let(ids::add)
                }
            }
            return ids.toList()
        }
    }

    suspend fun getSavedPositionMs(contentId: String): Long {
        val entry = historyDao.getById(currentProfileId(), contentId) ?: return 0L
        return SourceStreamGuard.effectiveStartPositionMs(entry.positionMs, entry.durationMs)
    }

    suspend fun getSavedWatchProgress(contentId: String): WatchProgress? =
        historyDao.getById(currentProfileId(), contentId)?.let {
            val origins = serverManager.configuredOrigins()
            WatchProgress(
                contentId = it.contentId,
                title = it.title,
                type = MediaType.fromStremio(it.mediaType),
                posterUrl = it.posterUrl.cleanServerUrl(it.contentId, origins),
                backdropUrl = it.backdropUrl.cleanServerUrl(it.contentId, origins),
                positionMs = it.positionMs,
                durationMs = it.durationMs,
                episodeId = it.episodeId,
                episodeLabel = it.episodeLabel,
                lastStreamUrl = it.lastStreamUrl.cleanServerUrl(it.contentId, origins),
                updatedAt = it.updatedAt,
                rawType = MediaType.customRawTypeOrNull(it.mediaType)
            )
        }

    /** Removes a deleted profile's watch history and favorites, recording tombstones for sync. */
    suspend fun deleteProfileData(profileId: String) {
        val now = System.currentTimeMillis()
        favoriteDao.getContentIdsForProfile(profileId).forEach { contentId ->
            tombstoneDao.upsert(TombstoneEntity(KIND_FAVORITE, profileId, contentId, now))
        }
        clearProfileWatchHistory(profileId)
        favoriteDao.deleteAllForProfile(profileId)
    }

    suspend fun clearProfileWatchHistory(profileId: String) {
        val now = System.currentTimeMillis()
        historyDao.getContentIdsForProfile(profileId).forEach { contentId ->
            tombstoneDao.upsert(TombstoneEntity(KIND_PROGRESS, profileId, contentId, now))
        }
        historyDao.deleteAllForProfile(profileId)
    }

    val collectionStore = CollectionStore(database)

    suspend fun collectionCatalogOptions(): List<CollectionSourceOption> =
        addonRepository.planHomeCatalogSpecs(includeDisabled = true).distinctBy { it.visibilityKey }.map { spec ->
            CollectionSourceOption(spec.visibilityKey,
                "${spec.catalog.name ?: spec.catalog.id} · ${spec.addon.manifest.name}")
        }

    suspend fun loadCollectionFolder(folder: CollectionFolder): List<MediaItem> =
        if (folder.source == FolderSource.CATALOG) {
            addonRepository.planHomeCatalogSpecs().firstOrNull { it.visibilityKey == folder.sourceId }
                ?.let { addonRepository.fetchCatalogSpecRow(it)?.items }.orEmpty()
        } else {
            tmdbClient.collectionTitles(folder)
        }

    private sealed interface HomeRowTask {
        val key: String
        data class Server(override val key: String, val config: MediaServerConfig) : HomeRowTask
        data class Tmdb(override val key: String, val spec: TmdbHomeRowSpec) : HomeRowTask
        data class Collection(override val key: String, val collection: HomeCollection) : HomeRowTask
        data class Addon(override val key: String, val spec: HomeCatalogSpec) : HomeRowTask
    }

    private suspend fun fetchSingleHomeRowTask(task: HomeRowTask): List<CatalogRow> =
        when (task) {
            is HomeRowTask.Collection -> listOf(
                CatalogRow(
                    id = task.key, title = task.collection.name, origin = SourceOrigin.DIRECT,
                    items = task.collection.folders.map { folder ->
                        MediaItem(
                            id = "folder_${folder.id}", title = folder.title,
                            type = folder.mediaType, posterUrl = folder.image, origin = SourceOrigin.DIRECT
                        )
                    }
                )
            )
            is HomeRowTask.Server -> serverManager.getCatalogRowsForServer(task.config)
            is HomeRowTask.Tmdb -> listOfNotNull(tmdbClient.fetchHomeCatalogRow(task.spec))
            is HomeRowTask.Addon -> listOfNotNull(addonRepository.fetchCatalogSpecRow(task.spec))
        }

    /**
     * Streams the first 8 rows in effective order (custom [homeRowOrder] first, then default
     * servers -> TMDB -> addon priority -> manifest order) as each catalog answers so a slow or
     * failed catalog delays only its own row, then streams remaining rows in background batches
     * of 6 (skipped in Safe Mode) while keeping the saved row order.
     */
    suspend fun loadHomeCatalogsProgressive(
        hiddenCatalogKeys: Set<String> = emptySet(),
        homeRowOrder: List<String> = emptyList(),
        skipBackgroundBatches: Boolean = false,
        onRowsUpdated: (rows: List<CatalogRow>, isComplete: Boolean) -> Unit
    ) {
        val started = SystemClock.elapsedRealtime()
        val serverTasks = serverManager.getEnabledServers().map { srv ->
            HomeRowTask.Server(serverHomeRowKey(srv), srv)
        }
        val tmdbTasks = tmdbClient.plannedHomeRowSpecs().map { spec ->
            HomeRowTask.Tmdb(spec.key, spec)
        }
        val addonTasks = addonRepository.planHomeCatalogSpecs(hiddenCatalogKeys, homeRowOrder).map { spec ->
            HomeRowTask.Addon(spec.rowId, spec)
        }
        val collections = collectionStore.read().filter { it.pinned && it.folders.isNotEmpty() }
            .map { HomeRowTask.Collection(it.rowKey, it) }
        val orderedTasks = applyHomeRowOrder(
            defaultItems = serverTasks + tmdbTasks + addonTasks + collections,
            homeRowOrder = homeRowOrder
        ) { it.key }

        var loggedFirstBatch = false
        // Each row's artwork is parsed once, off the caller's (UI) thread; a snapshot then only fills
        // missing posters. Snapshots are still built and delivered on the caller, so they stay in order.
        val posters = CatalogRowPosters()
        streamHomeTasksProgressive(
            orderedTasks = orderedTasks,
            initialBatchSize = AddonRepository.INITIAL_HOME_BATCH_SIZE,
            backgroundBatchSize = AddonRepository.BACKGROUND_HOME_BATCH_SIZE,
            skipBackgroundBatches = skipBackgroundBatches,
            fetchTask = { task ->
                runSuspendCatching {
                    val rows = fetchSingleHomeRowTask(task)
                    withContext(Dispatchers.Default) { posters.prepare(rows) }
                    rows
                }.getOrDefault(emptyList())
            },
            onRowsUpdated = { rows, isComplete ->
                if (!loggedFirstBatch && rows.isNotEmpty()) {
                    loggedFirstBatch = true
                    Log.i("QuernCatalogs", "First Home row in ${SystemClock.elapsedRealtime() - started} ms (n=${rows.size})")
                }
                if (isComplete) {
                    Log.i("QuernCatalogs", "All Home rows in ${SystemClock.elapsedRealtime() - started} ms (n=${rows.size})")
                }
                onRowsUpdated(posters.enrich(rows), isComplete)
            }
        )
    }

    suspend fun searchAddonTitles(query: String): List<MediaItem> =
        addonRepository.searchCatalogs(query)

    suspend fun searchEverywhere(query: String): List<MediaItem> = coroutineScope {
        if (query.isBlank()) return@coroutineScope emptyList()
        val serverTask = async { serverManager.searchAll(query) }
        val tmdbTask = async { tmdbClient.search(query) }
        val addonTask = async { addonRepository.searchCatalogs(query) }

        val merged = (serverTask.await() + tmdbTask.await() + addonTask.await())
            .distinctBy { "${it.origin}_${it.type}_${it.id}" }
        PosterArtworkResolver.enrichMediaItems(merged)
    }

    private val heroMetaCache = ConcurrentHashMap<String, MediaItem>()

    fun cachedLogoUrl(item: MediaItem): String? =
        item.logoUrl?.takeIf { it.isNotBlank() }
            ?: heroMetaCache["${item.type.stremioValue}_${item.id}"]?.logoUrl?.takeIf { it.isNotBlank() }

    /**
     * Enriches a hero item with its transparent title logo, runtime, and genres from Stremio meta
     * addons (or TMDB `/images` if the user configured a TMDB key). Cached per session.
     */
    suspend fun resolveHeroMeta(item: MediaItem): MediaItem {
        val key = "${item.type.stremioValue}_${item.id}"
        heroMetaCache[key]?.let { return it }
        if (!item.logoUrl.isNullOrBlank() && !item.runtime.isNullOrBlank() && item.genres.isNotEmpty()) {
            heroMetaCache[key] = item
            return item
        }
        var enriched = item
        // 1. Stremio meta resource (gives `logo`, `runtime`, `genres`, `description`, `background`)
        if (item.origin == SourceOrigin.ADDON || !item.imdbId.isNullOrBlank()) {
            val lookupId = item.imdbId ?: item.id
            val detail = runSuspendCatching {
                addonRepository.fetchMeta(item.type, lookupId, rawType = item.rawType)
            }.getOrNull()
            if (detail != null) {
                val m = detail.item
                enriched = enriched.copy(
                    logoUrl = enriched.logoUrl ?: m.logoUrl,
                    runtime = enriched.runtime ?: detail.runtime ?: m.runtime,
                    genres = if (enriched.genres.isNotEmpty()) enriched.genres else m.genres,
                    overview = enriched.overview?.takeIf { it.isNotBlank() } ?: m.overview,
                    backdropUrl = enriched.backdropUrl?.takeIf { it.isNotBlank() } ?: m.backdropUrl,
                    rating = enriched.rating?.takeIf { it.isNotBlank() } ?: m.rating,
                    year = enriched.year?.takeIf { it.isNotBlank() } ?: m.year
                )
            }
        }
        // 2. TMDB `/images` fallback when a user TMDB key is configured and logo is still missing
        if (enriched.logoUrl.isNullOrBlank()) {
            val tmdbLogo = tmdbClient.fetchLogoUrl(enriched.tmdbId, enriched.imdbId, enriched.type)
            if (!tmdbLogo.isNullOrBlank()) {
                enriched = enriched.copy(logoUrl = tmdbLogo)
            }
        }
        if (heroMetaCache.size > 120) heroMetaCache.clear()
        heroMetaCache[key] = enriched
        return enriched
    }

    suspend fun loadDetail(item: MediaItem): MediaDetail =
        loadDetailProgressive(item = item, preferredSeason = 1, forceRefresh = false, onUpdate = { _, _ -> })

    /**
     * Fetches episodes for a followed series to check "Out today" air dates:
     * 1. In-memory detail cache (0 network).
     * 2. Personal media server (if server-origin).
     * 3. Installed addon meta (`videos[].released`).
     * 4. User-configured TMDB key ONLY (`TmdbClient.fetchLatestSeasonEpisodesWithUserKeyOnly`);
     *    never uses the built-in TMDB key.
     */
    suspend fun fetchSeriesEpisodesForOutToday(item: MediaItem): List<Episode> {
        val isPersonalServer = !item.sourceId.isNullOrBlank() && item.origin in setOf(
            SourceOrigin.JELLYFIN, SourceOrigin.EMBY, SourceOrigin.PLEX, SourceOrigin.WEBDAV
        )
        val cacheKey = "${item.effectiveStremioType}_${item.id}"
        val imdbCacheKey = item.imdbId?.takeIf { it.isNotBlank() }?.let { "${item.effectiveStremioType}_$it" }
        if (!isPersonalServer) {
            val cached = detailMemoryCache[cacheKey] ?: imdbCacheKey?.let { detailMemoryCache[it] }
            if (cached != null && cached.episodes.isNotEmpty()) {
                return cached.episodes
            }
        }
        if (isPersonalServer) {
            return runSuspendCatching { serverManager.getDetail(item.sourceId!!, item.id)?.episodes }
                .getOrNull().orEmpty()
        }
        val lookupId = item.imdbId?.takeIf { it.isNotBlank() } ?: item.id
        val addonEpisodes = runSuspendCatching {
            addonRepository.fetchEpisodes(item.type, lookupId, rawType = item.rawType)
        }.getOrDefault(emptyList())
        if (addonEpisodes.isNotEmpty()) return addonEpisodes

        return runSuspendCatching {
            tmdbClient.fetchLatestSeasonEpisodesWithUserKeyOnly(item)
        }.getOrDefault(emptyList())
    }

    /**
     * Returns all non-tombstoned series watch-history records in the active profile updated within
     * [windowMs] of [nowMs].
     */
    suspend fun getRecentSeriesWatchHistory(
        windowMs: Long = OutTodayPolicy.RECENT_WATCH_WINDOW_MS,
        nowMs: Long = System.currentTimeMillis()
    ): List<WatchProgress> {
        val pid = currentProfileId()
        val cutoff = nowMs - windowMs
        val origins = serverManager.configuredOrigins()
        return historyDao.getAllRows()
            .asSequence()
            .filter {
                it.profileId == pid &&
                    (MediaType.fromStremio(it.mediaType) == MediaType.SERIES || !it.episodeId.isNullOrBlank()) &&
                    it.updatedAt >= cutoff
            }
            .map {
                WatchProgress(
                    contentId = it.contentId,
                    title = it.title,
                    type = MediaType.fromStremio(it.mediaType),
                    posterUrl = it.posterUrl.cleanServerUrl(it.contentId, origins),
                    backdropUrl = it.backdropUrl.cleanServerUrl(it.contentId, origins),
                    positionMs = it.positionMs,
                    durationMs = it.durationMs,
                    episodeId = it.episodeId,
                    episodeLabel = it.episodeLabel,
                    lastStreamUrl = it.lastStreamUrl.cleanServerUrl(it.contentId, origins),
                    updatedAt = it.updatedAt,
                    rawType = MediaType.customRawTypeOrNull(it.mediaType)
                )
            }
            .toList()
    }

    /**
     * Loads Details progressively with cross-source fallback for series and a capped in-memory cache
     * (never caching personal media server items whose URLs may contain credentials).
     */
    suspend fun loadDetailProgressive(
        item: MediaItem,
        preferredSeason: Int = 1,
        forceRefresh: Boolean = false,
        onUpdate: suspend (detail: MediaDetail, source: String) -> Unit
    ): MediaDetail {
        val isPersonalServer = !item.sourceId.isNullOrBlank() && item.origin in setOf(
            SourceOrigin.JELLYFIN, SourceOrigin.EMBY, SourceOrigin.PLEX, SourceOrigin.WEBDAV
        )
        val cacheKey = "${item.effectiveStremioType}_${item.id}"
        val imdbCacheKey = item.imdbId?.takeIf { it.isNotBlank() }?.let { "${item.effectiveStremioType}_$it" }

        if (!isPersonalServer && !forceRefresh) {
            val cached = detailMemoryCache[cacheKey] ?: imdbCacheKey?.let { detailMemoryCache[it] }
            if (cached != null && (item.type != MediaType.SERIES || cached.episodes.isNotEmpty())) {
                onUpdate(cached, "cache")
                return cached
            }
        }

        fun storeInCache(detail: MediaDetail) {
            if (isPersonalServer) return
            if (detail.item.type == MediaType.SERIES && detail.episodes.isEmpty()) return
            if (detailMemoryCache.size >= 200) detailMemoryCache.clear()
            detailMemoryCache[cacheKey] = detail
            imdbCacheKey?.let { detailMemoryCache[it] = detail }
            detail.item.imdbId?.takeIf { it.isNotBlank() }?.let {
                detailMemoryCache["${detail.item.effectiveStremioType}_$it"] = detail
            }
        }

        // 1. Personal Media Server item (Jellyfin / Emby / Plex / WebDAV) — never cached
        if (isPersonalServer) {
            serverManager.getDetail(item.sourceId!!, item.id)?.let { srvDetail ->
                onUpdate(srvDetail, "server")
                return srvDetail
            }
        }

        // 2. TMDB item (direct tmdbId or tmdb: prefix)
        val directTmdbId = TmdbClient.extractTmdbId(item)
        if (directTmdbId != null) {
            val tmdbDetail = tmdbClient.getDetailProgressive(
                tmdbId = directTmdbId,
                type = item.type,
                preferredSeason = preferredSeason,
                onUpdate = { partial -> onUpdate(partial, "tmdb") }
            )
            if (tmdbDetail != null) {
                if (item.type != MediaType.SERIES || tmdbDetail.episodes.isNotEmpty()) {
                    storeInCache(tmdbDetail)
                    return tmdbDetail
                }
                // TMDB series returned 0 episodes -> try Addon meta fallback
                val fallbackLookupId = tmdbDetail.item.imdbId ?: item.imdbId ?: item.id
                val addonFallback = addonRepository.fetchMeta(item.type, fallbackLookupId, rawType = item.rawType)
                if (addonFallback != null && addonFallback.episodes.isNotEmpty()) {
                    val merged = tmdbDetail.copy(
                        episodes = addonFallback.episodes,
                        availableSeasons = addonFallback.seasons
                    )
                    storeInCache(merged)
                    onUpdate(merged, "addon_fallback")
                    return merged
                }
                return tmdbDetail
            }
        }

        // 3. Stremio Addon Protocol meta (parallel with per-addon timeout, preferring results with episodes)
        val addonDetail = addonRepository.fetchMeta(item.type, item.id, rawType = item.rawType)
        if (addonDetail != null) {
            if (item.type != MediaType.SERIES || addonDetail.episodes.isNotEmpty()) {
                storeInCache(addonDetail)
                onUpdate(addonDetail, "addon")
                return addonDetail
            }
            // Addon meta returned 0 episodes for a series -> try TMDB fallback
            val resolvedTmdbId = tmdbClient.resolveTmdbIdForItem(addonDetail.item)
                ?: tmdbClient.resolveTmdbIdForItem(item)
            if (resolvedTmdbId != null) {
                val tmdbFallback = tmdbClient.getDetailProgressive(
                    tmdbId = resolvedTmdbId,
                    type = item.type,
                    preferredSeason = preferredSeason,
                    onUpdate = { partial ->
                        if (partial.episodes.isNotEmpty()) {
                            onUpdate(
                                addonDetail.copy(
                                    episodes = partial.episodes,
                                    availableSeasons = partial.availableSeasons,
                                    cast = addonDetail.cast.ifEmpty { partial.cast },
                                    castPersonIds = addonDetail.castPersonIds.ifEmpty { partial.castPersonIds },
                                    castPhotoUrls = addonDetail.castPhotoUrls.ifEmpty { partial.castPhotoUrls }
                                ),
                                "tmdb_fallback"
                            )
                        }
                    }
                )
                if (tmdbFallback != null && tmdbFallback.episodes.isNotEmpty()) {
                    val merged = addonDetail.copy(
                        episodes = tmdbFallback.episodes,
                        availableSeasons = tmdbFallback.availableSeasons,
                        cast = addonDetail.cast.ifEmpty { tmdbFallback.cast },
                        castPersonIds = addonDetail.castPersonIds.ifEmpty { tmdbFallback.castPersonIds },
                        castPhotoUrls = addonDetail.castPhotoUrls.ifEmpty { tmdbFallback.castPhotoUrls }
                    )
                    storeInCache(merged)
                    return merged
                }
            }
            onUpdate(addonDetail, "addon")
            return addonDetail
        }

        // 4. Addon meta returned null -> try TMDB via IMDb /find before giving up
        val fallbackTmdbId = tmdbClient.resolveTmdbIdForItem(item)
        if (fallbackTmdbId != null) {
            val tmdbFallback = tmdbClient.getDetailProgressive(
                tmdbId = fallbackTmdbId,
                type = item.type,
                preferredSeason = preferredSeason,
                onUpdate = { partial -> onUpdate(partial, "tmdb_fallback") }
            )
            if (tmdbFallback != null) {
                storeInCache(tmdbFallback)
                return tmdbFallback
            }
        }

        // Fallback to preview data
        val fallback = MediaDetail(item = item)
        onUpdate(fallback, "none")
        return fallback
    }

    suspend fun enrichCastCredits(detail: MediaDetail): MediaDetail {
        val credits = tmdbClient.fetchCastCredits(detail.item) ?: return detail
        return TmdbClient.mergeCastCredits(detail, credits)
    }

    suspend fun loadRecommendations(item: MediaItem): List<MediaItem> =
        tmdbClient.fetchRecommendations(item)

    suspend fun loadStreamsAndSubtitles(
        detail: MediaDetail,
        episodeId: String? = null
    ): Pair<List<StreamSource>, List<SubtitleTrack>> = loadPlaybackSources(
        detail, episodeId, serverManager::getStreams,
        addonRepository::fetchAggregatedStreams, addonRepository::fetchAggregatedSubtitles
    )

    /** Subtitles for a title played straight from its saved link, which carries none. */
    suspend fun resumeSubtitles(progress: WatchProgress): List<SubtitleTrack> {
        val id = progress.episodeId ?: progress.contentId
        return when {
            id.startsWith("dav:") -> emptyList()
            id.startsWith("srv:") -> withTimeoutOrNull(6_000L) {
                serverManager.getStreams(id.split(':')[1], id).flatMap { it.subtitles }
            }.orEmpty()
            else -> addonRepository.fetchAggregatedSubtitles(progress.type, id, rawType = progress.rawType)
        }.distinctBy { it.url }
    }

    /**
     * Loads streams progressively as each server/addon responds without blocking on subtitles
     * or the slowest addon.
     */
    suspend fun loadStreamsAndSubtitlesProgressive(
        detail: MediaDetail,
        episodeId: String? = null,
        onStreamsUpdated: (List<StreamSource>) -> Unit,
        onSubtitlesUpdated: (List<SubtitleTrack>) -> Unit,
        onSubtitlesSettled: () -> Unit = {}
    ) = coroutineScope {
        val item = detail.item
        val mutex = Mutex()
        var serverStreams: List<StreamSource> = emptyList()
        var addonStreams: List<StreamSource> = emptyList()
        var externalSubs: List<SubtitleTrack> = emptyList()

        suspend fun emitMergedStreams() {
            val merged = mutex.withLock { serverStreams + addonStreams }
            onStreamsUpdated(merged)
            val embeddedSubs = merged.flatMap { it.subtitles }
            if (embeddedSubs.isNotEmpty()) {
                val mergedSubs = mutex.withLock { (externalSubs + embeddedSubs).distinctBy { it.url } }
                onSubtitlesUpdated(mergedSubs)
            }
        }

        val addonLookupId = playbackAddonLookupId(item, episodeId)

        val serverJob = launch {
            if (!item.sourceId.isNullOrBlank() && item.origin in setOf(
                    SourceOrigin.JELLYFIN, SourceOrigin.EMBY, SourceOrigin.PLEX, SourceOrigin.WEBDAV
                )
            ) {
                val res = withTimeoutOrNull(6_000L) {
                    runSuspendCatching { serverManager.getStreams(item.sourceId, episodeId ?: item.id) }.getOrDefault(emptyList())
                }.orEmpty()
                if (res.isNotEmpty()) {
                    mutex.withLock { serverStreams = res }
                    emitMergedStreams()
                }
            }
        }

        val addonJob = launch {
            if (addonLookupId != null) {
                addonRepository.fetchStreamsProgressive(item.type, addonLookupId, rawType = item.rawType) { latest ->
                    mutex.withLock { addonStreams = latest }
                    emitMergedStreams()
                }
            }
        }

        val subsJob = launch {
            if (addonLookupId != null) {
                val subs = runSuspendCatching {
                    addonRepository.fetchAggregatedSubtitles(item.type, addonLookupId, rawType = item.rawType)
                }.getOrDefault(emptyList())
                if (subs.isNotEmpty()) {
                    val mergedSubs = mutex.withLock {
                        externalSubs = subs
                        (externalSubs + (serverStreams + addonStreams).flatMap { it.subtitles }).distinctBy { it.url }
                    }
                    onSubtitlesUpdated(mergedSubs)
                }
            }
            onSubtitlesSettled()
        }

        serverJob.join()
        addonJob.join()
        // Wait briefly for subtitles only if already finishing; streams are already shown
        subsJob.join()
    }

    suspend fun fetchDiscoverCatalogPage(
        entry: DiscoverCatalogEntry,
        selection: DiscoverSelection,
        skip: Int?
    ): com.quern.app.data.addons.CatalogFetchResult = if (entry.addon == null) {
        tmdbClient.fetchDiscoverPage(selection, entry.rawType, skip ?: 1)
    } else addonRepository.fetchDiscoverCatalogPage(
        addon = entry.addon,
        rawType = entry.rawType,
        catalogId = entry.catalog.id,
        genre = DiscoverPolicy.resolveGenreParamForCatalog(entry, selection),
        skip = skip,
        extraParams = DiscoverPolicy.buildExtraParamsForCatalog(entry, selection),
        useKnownIds = selection.selectedLanguage != null
    )
}

/** The UI's early-start gate must consider exactly the IDs sent to addons. */
internal fun playbackAddonLookupId(item: MediaItem, episodeId: String?): String? = when {
    episodeId != null && !episodeId.startsWith("srv:") -> episodeId
    !item.imdbId.isNullOrBlank() -> item.imdbId
    !item.id.startsWith("srv:") && !item.id.startsWith("dav:") -> item.id
    else -> null
}

private data class RankedStreamCandidate(
    val source: StreamSource,
    val titleScore: Double,
    val isSuspect: Boolean,
    val matchesDeviceFilter: Boolean,
    val score: Double,
    val isKnownBad: Boolean,
    val isReady: Boolean,
    val seriesMatchRank: Int,
    val orderRank: Int,
    val qualityRank: Int
)

/**
 * History this bad puts a source behind every quality that still works. Title history is kept
 * per addon, quality and service rather than per link, so one failure is not enough: the title
 * score only reaches this after two failures without a success.
 */
private const val KNOWN_BAD_CODEC_SCORE = -0.1
private const val KNOWN_BAD_TITLE_SCORE = -0.5

/**
 * Order: placeholders last, then sources outside the device filter. With a preferred quality,
 * source order, or remembered series source set, sources known to fail come next, then sources
 * that are not ready, then a remembered series match (bingeGroup > res+hdr+group > addon+res),
 * then the user's source order, then resolution. Playback history, the series' addon and the
 * debrid service decide between sources that are still equal.
 */
internal fun rankPlaybackSourcesWithMemory(
    sources: List<StreamSource>,
    memory: Map<Triple<String, String, String>, SourceMemoryEntity>,
    preferredService: SourceOrigin? = null,
    codecStats: Map<String, CodecStat> = emptyMap(),
    deviceFilter: DeviceSourceFilter = DeviceSourceFilter(),
    preferredAddonId: String? = null,
    rememberedSource: RememberedSeriesSource? = null
): List<StreamSource> = playbackRankingWithMemory(
    sources, memory, preferredService, codecStats, deviceFilter, preferredAddonId, rememberedSource
).sources

internal data class PlaybackRanking(
    val sources: List<StreamSource>,
    val reason: SourceSelectionReason?,
    val matchedSourceId: String? = null
)

internal fun playbackRankingWithMemory(
    sources: List<StreamSource>,
    memory: Map<Triple<String, String, String>, SourceMemoryEntity>,
    preferredService: SourceOrigin? = null,
    codecStats: Map<String, CodecStat> = emptyMap(),
    deviceFilter: DeviceSourceFilter = DeviceSourceFilter(),
    preferredAddonId: String? = null,
    rememberedSource: RememberedSeriesSource? = null
): PlaybackRanking {
    val suspectIds = SourceStreamGuard.findSuspectSourceIds(sources)
    val effectiveAddonId = rememberedSource?.addonId?.takeIf { it.isNotBlank() } ?: preferredAddonId
    val candidates = sources
        .mapNotNull { source ->
            if (!source.isDirectlyPlayable && !source.needsDebridResolution) return@mapNotNull null
            val result = memory[sourceMemoryKey(source)]
            val titleScore = if (result == null) 0.0 else {
                (result.successes.toDouble() - result.failures) /
                    (result.successes.toDouble() + result.failures + 2.0)
            }
            val codecScore = CodecLearning.codecScoreAdjustment(source, codecStats)
            val addonBoost = if (!effectiveAddonId.isNullOrBlank() &&
                source.addonId == effectiveAddonId &&
                codecScore >= 0.0
            ) 0.35 else 0.0
            // A chosen order or remembered match must not put a broken or unready source ahead of one that plays.
            val byQuality = deviceFilter.preferredQuality != null ||
                deviceFilter.sourceOrder.isNotEmpty() ||
                rememberedSource != null
            val matchTier = SeriesSourceMatcher.matchTier(source, rememberedSource)
            RankedStreamCandidate(
                source = source,
                titleScore = titleScore,
                isSuspect = source.id in suspectIds,
                matchesDeviceFilter = HonestSourceInfo.matchesDeviceFilter(source, deviceFilter),
                score = titleScore + codecScore + addonBoost,
                isKnownBad = byQuality &&
                    (codecScore < KNOWN_BAD_CODEC_SCORE || titleScore <= KNOWN_BAD_TITLE_SCORE),
                isReady = !byQuality || HonestSourceInfo.isReady(source),
                seriesMatchRank = if (matchTier > 0) matchTier else Int.MAX_VALUE,
                orderRank = SourceOrder.rank(source, deviceFilter.sourceOrder),
                qualityRank = HonestSourceInfo.qualityRank(source, deviceFilter)
            )
        }
    fun comparator(useOrder: Boolean) = compareBy<RankedStreamCandidate> { it.isSuspect }
        .thenBy { !it.matchesDeviceFilter }
        .thenBy { it.isKnownBad }
        .thenBy { !it.isReady }
        .thenBy { it.seriesMatchRank }
        .thenBy { if (useOrder) it.orderRank else 0 }
        .thenBy { it.qualityRank }
        .thenByDescending { it.score }
        .thenByDescending { !effectiveAddonId.isNullOrBlank() && it.source.addonId == effectiveAddonId }
        .thenByDescending { it.source.origin == preferredService }
        .thenByDescending { it.source.isCached }

    val sorted = candidates.sortedWith(comparator(useOrder = true))
    val ranked = sorted.map { it.source }
    val best = sorted.firstOrNull { !it.isSuspect } ?: return PlaybackRanking(ranked, null, null)
    val bestIsSeriesMatch = best.seriesMatchRank < Int.MAX_VALUE &&
        best.matchesDeviceFilter && !best.isKnownBad && best.isReady
    // Compare the same candidates in their original arrival order, changing only the order criterion.
    val orderDecided = !bestIsSeriesMatch &&
        deviceFilter.sourceOrder.isNotEmpty() &&
        candidates.minWithOrNull(comparator(useOrder = false)) !== best
    val preferred = !effectiveAddonId.isNullOrBlank() && best.source.addonId == effectiveAddonId
    val reason = HonestSourceInfo.explainSelectionReason(
        chosen = best.source, allSources = sources,
        titleMemoryScore = if (preferred) maxOf(best.titleScore, 0.25) else best.titleScore,
        codecStats = codecStats, preferredService = preferredService, deviceFilter = deviceFilter,
        orderDecided = orderDecided,
        sameAsLastEpisode = bestIsSeriesMatch
    )
    return PlaybackRanking(
        sources = ranked,
        reason = reason,
        matchedSourceId = best.source.id.takeIf { bestIsSeriesMatch }
    )
}

internal suspend fun cleanupSuspectSourceMemoryEntries(sourceMemoryDao: SourceMemoryDao): Int {
    val entries = sourceMemoryDao.allWithSuccesses()
    var removed = 0
    for (entry in entries) {
        if (SourceStreamGuard.isSuspectText(entry.lastTitle)) {
            sourceMemoryDao.delete(entry.titleId, entry.addonId, entry.quality, entry.service)
            removed++
        }
    }
    return removed
}

internal fun sourceMemoryKey(source: StreamSource): Triple<String, String, String> {
    val addonId = source.addonId?.let(::hashSourceMemoryId) ?: source.origin.name
    val service = when (source.origin) {
        SourceOrigin.TORBOX, SourceOrigin.REAL_DEBRID, SourceOrigin.ALL_DEBRID,
        SourceOrigin.PREMIUMIZE -> source.origin.name
        else -> ""
    }
    return Triple(addonId, sourceQuality(source), service)
}

internal fun sourceQuality(source: StreamSource): String =
    source.qualityBadges.firstOrNull {
        it == "4K" || it == "1080p" || it == "720p" || it == "480p"
    }.orEmpty()

internal fun hashSourceMemoryId(value: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

/**
 * Pure streaming scheduler for Home catalog rows.
 * - Launches the first [initialBatchSize] tasks concurrently and emits an ordered snapshot as soon
 *   as each task returns non-empty rows, so a slow or failed catalog delays only its own row.
 * - Keeps the exact order of [orderedTasks] (saved row order first, then default order).
 * - Streams remaining tasks in chunks of [backgroundBatchSize] (skipped when [skipBackgroundBatches]
 *   is true, e.g. Safe Mode).
 */
internal suspend fun <T> streamHomeTasksProgressive(
    orderedTasks: List<T>,
    initialBatchSize: Int,
    backgroundBatchSize: Int,
    skipBackgroundBatches: Boolean,
    fetchTask: suspend (T) -> List<CatalogRow>,
    onRowsUpdated: (rows: List<CatalogRow>, isComplete: Boolean) -> Unit
) = coroutineScope {
    if (orderedTasks.isEmpty()) {
        onRowsUpdated(emptyList(), true)
        return@coroutineScope
    }
    val lock = Any()
    val slots = arrayOfNulls<List<CatalogRow>>(orderedTasks.size)

    fun buildOrderedSnapshot(): List<CatalogRow> {
        val out = ArrayList<CatalogRow>()
        for (slot in slots) {
            if (slot != null) out.addAll(slot)
        }
        return out
    }

    suspend fun runStreamingBatch(indices: List<Int>, isFinalBatch: Boolean) {
        var emittedAnything = false
        coroutineScope {
            for (idx in indices) {
                launch {
                    val rows = fetchTask(orderedTasks[idx])
                    if (rows.isNotEmpty()) {
                        val snapshot = synchronized(lock) {
                            slots[idx] = rows
                            emittedAnything = true
                            buildOrderedSnapshot()
                        }
                        onRowsUpdated(snapshot, false)
                    }
                }
            }
        }
        if (isFinalBatch || !emittedAnything) {
            val snapshot = synchronized(lock) { buildOrderedSnapshot() }
            onRowsUpdated(snapshot, isFinalBatch)
        }
    }

    val firstCount = minOf(initialBatchSize.coerceAtLeast(1), orderedTasks.size)
    val firstIndices = (0 until firstCount).toList()
    val remainingChunks = if (skipBackgroundBatches || firstCount >= orderedTasks.size) {
        emptyList()
    } else {
        (firstCount until orderedTasks.size).chunked(backgroundBatchSize.coerceAtLeast(1))
    }

    runStreamingBatch(firstIndices, isFinalBatch = remainingChunks.isEmpty())
    remainingChunks.forEachIndexed { chunkIdx, chunk ->
        runStreamingBatch(chunk, isFinalBatch = chunkIdx == remainingChunks.lastIndex)
    }
}
