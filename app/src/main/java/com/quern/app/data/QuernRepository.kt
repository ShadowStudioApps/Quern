package com.quern.app.data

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
import com.quern.app.ui.screens.EpisodeWatchRecord
import com.quern.app.ui.screens.SpoilerShieldPolicy
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
        preferredQuality: String? = null,
        preferredService: SourceOrigin? = null,
        deviceFilter: DeviceSourceFilter = DeviceSourceFilter(),
        preferredAddonId: String? = null
    ): List<StreamSource> {
        val memory = sourceMemoryDao.forTitle(sourceMemoryTitleId(title))
            .associateBy { Triple(it.addonId, it.quality, it.service) }
        return rankPlaybackSourcesWithMemory(
            sources = sources,
            memory = memory,
            preferredQuality = preferredQuality,
            preferredService = preferredService,
            codecStats = codecMemoryStore?.snapshot().orEmpty(),
            deviceFilter = deviceFilter,
            preferredAddonId = preferredAddonId
        )
    }

    suspend fun explainBestSourceReason(
        title: MediaItem,
        chosen: StreamSource,
        allSources: List<StreamSource>,
        preferredService: SourceOrigin? = null,
        deviceFilter: DeviceSourceFilter = DeviceSourceFilter(),
        preferredAddonId: String? = null
    ): SourceSelectionReason {
        val memory = sourceMemoryDao.forTitle(sourceMemoryTitleId(title))
            .associateBy { Triple(it.addonId, it.quality, it.service) }
        val result = memory[sourceMemoryKey(chosen)]
        val baseTitleScore = if (result == null) 0.0 else {
            (result.successes.toDouble() - result.failures) /
                (result.successes.toDouble() + result.failures + 2.0)
        }
        val titleScore = if (!preferredAddonId.isNullOrBlank() && chosen.addonId == preferredAddonId) {
            maxOf(baseTitleScore, 0.25)
        } else {
            baseTitleScore
        }
        return HonestSourceInfo.explainSelectionReason(
            chosen = chosen,
            allSources = allSources,
            titleMemoryScore = titleScore,
            codecStats = codecMemoryStore?.snapshot().orEmpty(),
            preferredService = preferredService,
            deviceFilter = deviceFilter
        )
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

    fun clearKidsRatingCache() {
        tmdbClient.clearKidsRatingCache()
    }

    private fun sourceMemoryTitleId(title: MediaItem): String =
        hashSourceMemoryId("${title.type.name}:${title.imdbId ?: title.id}")

    @OptIn(ExperimentalCoroutinesApi::class)
    val continueWatching: Flow<List<WatchProgress>> = profileId.flatMapLatest { historyDao.observeRecent(it) }.map { list ->
        list.map {
            WatchProgress(
                contentId = it.contentId,
                title = it.title,
                type = MediaType.fromStremio(it.mediaType),
                posterUrl = it.posterUrl,
                backdropUrl = it.backdropUrl,
                positionMs = it.positionMs,
                durationMs = it.durationMs,
                episodeId = it.episodeId,
                episodeLabel = it.episodeLabel,
                lastStreamUrl = it.lastStreamUrl,
                updatedAt = it.updatedAt
            )
        }
    }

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
        list.map {
            MediaItem(
                id = it.contentId,
                title = it.title,
                type = MediaType.fromStremio(it.mediaType),
                posterUrl = it.posterUrl,
                backdropUrl = it.backdropUrl,
                year = it.year,
                rating = it.rating,
                origin = runCatching { SourceOrigin.valueOf(it.origin) }.getOrDefault(SourceOrigin.ADDON),
                sourceId = it.sourceId
            )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeIsFavorite(contentId: String): Flow<Boolean> =
        profileId.flatMapLatest { favoriteDao.observeIsFavorite(it, contentId) }

    suspend fun toggleFavorite(item: MediaItem, currentlyFavorite: Boolean) {
        val pid = currentProfileId()
        if (currentlyFavorite) {
            favoriteDao.delete(pid, item.id)
            // Lets account sync remove it on the other devices too.
            tombstoneDao.upsert(TombstoneEntity(KIND_FAVORITE, pid, item.id, System.currentTimeMillis()))
        } else {
            tombstoneDao.delete(KIND_FAVORITE, pid, item.id)
            favoriteDao.upsert(
                FavoriteEntity(
                    profileId = pid,
                    contentId = item.id,
                    title = item.title,
                    mediaType = item.type.stremioValue,
                    posterUrl = item.posterUrl,
                    backdropUrl = item.backdropUrl,
                    year = item.year,
                    rating = item.rating,
                    origin = item.origin.name,
                    sourceId = item.sourceId,
                    addedAt = System.currentTimeMillis()
                )
            )
        }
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
        database.withTransaction {
            for (profile in targetProfiles) {
                val entity = WatchHistoryEntity(
                    profileId = profile,
                    contentId = progress.contentId,
                    title = progress.title,
                    mediaType = progress.type.stremioValue,
                    posterUrl = progress.posterUrl,
                    backdropUrl = progress.backdropUrl,
                    positionMs = progress.positionMs,
                    durationMs = progress.durationMs,
                    episodeId = progress.episodeId,
                    episodeLabel = progress.episodeLabel,
                    lastStreamUrl = progress.lastStreamUrl,
                    updatedAt = now
                )
                tombstoneDao.delete(KIND_PROGRESS, profile, progress.contentId)
                historyDao.upsert(entity)
            }
        }
    }

    suspend fun getSavedPositionMs(contentId: String): Long {
        val entry = historyDao.getById(currentProfileId(), contentId) ?: return 0L
        return SourceStreamGuard.effectiveStartPositionMs(entry.positionMs, entry.durationMs)
    }

    suspend fun getSavedWatchProgress(contentId: String): WatchProgress? =
        historyDao.getById(currentProfileId(), contentId)?.let {
            WatchProgress(
                contentId = it.contentId,
                title = it.title,
                type = MediaType.fromStremio(it.mediaType),
                posterUrl = it.posterUrl,
                backdropUrl = it.backdropUrl,
                positionMs = it.positionMs,
                durationMs = it.durationMs,
                episodeId = it.episodeId,
                episodeLabel = it.episodeLabel,
                lastStreamUrl = it.lastStreamUrl,
                updatedAt = it.updatedAt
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

    private suspend fun fetchHomeRowBatch(
        tasks: List<HomeRowTask>,
        isKidsProfile: Boolean = false
    ): List<CatalogRow> = coroutineScope {
        if (tasks.isEmpty()) return@coroutineScope emptyList()
        tasks.map { task ->
            async {
                when (task) {
                    is HomeRowTask.Collection -> listOf(
                        CatalogRow(
                            id = task.key, title = task.collection.name, origin = SourceOrigin.DIRECT,
                            items = task.collection.folders.map { folder ->
                                MediaItem(id = "folder_${folder.id}", title = folder.title,
                                    type = folder.mediaType, posterUrl = folder.image, origin = SourceOrigin.DIRECT)
                            }
                        )
                    )
                    is HomeRowTask.Server -> serverManager.getCatalogRowsForServer(task.config)
                    is HomeRowTask.Tmdb -> listOfNotNull(tmdbClient.fetchHomeCatalogRow(task.spec, isKidsProfile))
                    is HomeRowTask.Addon -> listOfNotNull(addonRepository.fetchCatalogSpecRow(task.spec))
                }
            }
        }.awaitAll().flatten()
    }

    /**
     * Fetches the first 8 rows in effective order (custom [homeRowOrder] first, then default
     * servers -> TMDB -> addon priority -> manifest order) so Home appears quickly, then streams
     * remaining rows in background batches of 6 appending below without moving focus or scroll.
     */
    suspend fun loadHomeCatalogsProgressive(
        hiddenCatalogKeys: Set<String> = emptySet(),
        homeRowOrder: List<String> = emptyList(),
        skipBackgroundBatches: Boolean = false,
        isKidsProfile: Boolean = false,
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

        val firstTasks = orderedTasks.take(AddonRepository.INITIAL_HOME_BATCH_SIZE)
        val remainingChunks = if (skipBackgroundBatches) {
            emptyList()
        } else {
            orderedTasks.drop(AddonRepository.INITIAL_HOME_BATCH_SIZE)
                .chunked(AddonRepository.BACKGROUND_HOME_BATCH_SIZE)
        }

        coroutineScope {
            val rawFirst = fetchHomeRowBatch(firstTasks, isKidsProfile)
            val allRows = (if (isKidsProfile) applyCachedKidsRatings(rawFirst) else rawFirst).toMutableList()
            Log.i("QuernCatalogs", "First Home batch in ${SystemClock.elapsedRealtime() - started} ms (n=${allRows.size})")
            onRowsUpdated(PosterArtworkResolver.enrichCatalogRows(allRows), remainingChunks.isEmpty())

            remainingChunks.forEachIndexed { index, chunk ->
                val rawBatch = fetchHomeRowBatch(chunk, isKidsProfile)
                val batch = if (isKidsProfile) applyCachedKidsRatings(rawBatch) else rawBatch
                val isComplete = index == remainingChunks.lastIndex
                if (batch.isNotEmpty() || isComplete) {
                    allRows.addAll(batch)
                    onRowsUpdated(PosterArtworkResolver.enrichCatalogRows(allRows), isComplete)
                }
            }

            Log.i("QuernCatalogs", "All Home rows in ${SystemClock.elapsedRealtime() - started} ms (n=${allRows.size})")
        }
    }

    private suspend fun applyCachedKidsRatings(rows: List<CatalogRow>): List<CatalogRow> =
        rows.map { row ->
            if (row.id.startsWith("collection_")) row
            else row.copy(
                items = tmdbClient.enrichMissingAgeRatingsForKids(
                    items = row.items,
                    maxLookups = 0,
                    allowNetwork = false
                )
            )
        }

    suspend fun searchAddonTitles(query: String, isKidsProfile: Boolean = false): List<MediaItem> {
        val raw = addonRepository.searchCatalogs(query)
        if (!isKidsProfile) return raw
        return tmdbClient.enrichMissingAgeRatingsForKids(
            items = raw,
            maxLookups = TmdbClient.MAX_KIDS_SEARCH_LOOKUPS,
            allowNetwork = true
        )
    }

    suspend fun searchEverywhere(query: String, isKidsProfile: Boolean = false): List<MediaItem> = coroutineScope {
        if (query.isBlank()) return@coroutineScope emptyList()
        val serverTask = async { serverManager.searchAll(query) }
        val tmdbTask = async { tmdbClient.searchForProfile(query, isKidsProfile) }
        val addonTask = async { addonRepository.searchCatalogs(query) }

        val merged = (serverTask.await() + tmdbTask.await() + addonTask.await())
            .distinctBy { "${it.origin}_${it.type}_${it.id}" }
        val withRatings = if (isKidsProfile) {
            tmdbClient.enrichMissingAgeRatingsForKids(
                items = merged,
                maxLookups = TmdbClient.MAX_KIDS_SEARCH_LOOKUPS,
                allowNetwork = true
            )
        } else {
            merged
        }
        PosterArtworkResolver.enrichMediaItems(withRatings)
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
            val detail = runSuspendCatching { addonRepository.fetchMeta(item.type, lookupId) }.getOrNull()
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

    suspend fun loadDetail(item: MediaItem): MediaDetail {
        // 1. Personal Media Server item (Jellyfin / Emby / Plex / WebDAV)
        if (!item.sourceId.isNullOrBlank() && item.origin in setOf(
                SourceOrigin.JELLYFIN, SourceOrigin.EMBY, SourceOrigin.PLEX, SourceOrigin.WEBDAV
            )
        ) {
            serverManager.getDetail(item.sourceId, item.id)?.let { return it }
        }

        // 2. TMDB item
        if (item.tmdbId != null) {
            tmdbClient.getDetail(item.tmdbId, item.type)?.let { return it }
        }

        // 3. Stremio Addon Protocol meta
        addonRepository.fetchMeta(item.type, item.id)?.let { return it }

        // Fallback to preview data
        return MediaDetail(item = item)
    }

    suspend fun loadStreamsAndSubtitles(
        detail: MediaDetail,
        episodeId: String? = null
    ): Pair<List<StreamSource>, List<SubtitleTrack>> = coroutineScope {
        val item = detail.item
        val targetId = episodeId ?: item.imdbId ?: item.id

        val serverStreamsTask = async {
            if (!item.sourceId.isNullOrBlank() && item.origin in setOf(
                    SourceOrigin.JELLYFIN, SourceOrigin.EMBY, SourceOrigin.PLEX, SourceOrigin.WEBDAV
                )
            ) {
                serverManager.getStreams(item.sourceId, episodeId ?: item.id)
            } else {
                emptyList()
            }
        }

        val addonLookupId = when {
            episodeId != null && !episodeId.startsWith("srv:") -> episodeId
            !item.imdbId.isNullOrBlank() -> item.imdbId
            !item.id.startsWith("srv:") && !item.id.startsWith("dav:") -> item.id
            else -> null
        }

        val addonStreamsTask = async {
            if (addonLookupId != null) {
                addonRepository.fetchAggregatedStreams(item.type, addonLookupId)
            } else {
                emptyList()
            }
        }

        val subtitlesTask = async {
            if (addonLookupId != null) {
                addonRepository.fetchAggregatedSubtitles(item.type, addonLookupId)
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
     * Loads streams progressively as each server/addon responds without blocking on subtitles
     * or the slowest addon.
     */
    suspend fun loadStreamsAndSubtitlesProgressive(
        detail: MediaDetail,
        episodeId: String? = null,
        onStreamsUpdated: (List<StreamSource>) -> Unit,
        onSubtitlesUpdated: (List<SubtitleTrack>) -> Unit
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

        val addonLookupId = when {
            episodeId != null && !episodeId.startsWith("srv:") -> episodeId
            !item.imdbId.isNullOrBlank() -> item.imdbId
            !item.id.startsWith("srv:") && !item.id.startsWith("dav:") -> item.id
            else -> null
        }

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
                addonRepository.fetchStreamsProgressive(item.type, addonLookupId) { latest ->
                    mutex.withLock { addonStreams = latest }
                    emitMergedStreams()
                }
            }
        }

        val subsJob = launch {
            if (addonLookupId != null) {
                val subs = runSuspendCatching { addonRepository.fetchAggregatedSubtitles(item.type, addonLookupId) }
                    .getOrDefault(emptyList())
                if (subs.isNotEmpty()) {
                    val mergedSubs = mutex.withLock {
                        externalSubs = subs
                        (externalSubs + (serverStreams + addonStreams).flatMap { it.subtitles }).distinctBy { it.url }
                    }
                    onSubtitlesUpdated(mergedSubs)
                }
            }
        }

        serverJob.join()
        addonJob.join()
        // Wait briefly for subtitles only if already finishing; streams are already shown
        subsJob.join()
    }
}

private data class RankedStreamCandidate(
    val source: StreamSource,
    val isSuspect: Boolean,
    val matchesDeviceFilter: Boolean,
    val score: Double
)

internal fun rankPlaybackSourcesWithMemory(
    sources: List<StreamSource>,
    memory: Map<Triple<String, String, String>, SourceMemoryEntity>,
    preferredQuality: String? = null,
    preferredService: SourceOrigin? = null,
    codecStats: Map<String, CodecStat> = emptyMap(),
    deviceFilter: DeviceSourceFilter = DeviceSourceFilter(),
    preferredAddonId: String? = null
): List<StreamSource> {
    val suspectIds = SourceStreamGuard.findSuspectSourceIds(sources)
    return sources
        .mapNotNull { source ->
            if (!source.isDirectlyPlayable && !source.needsDebridResolution) return@mapNotNull null
            val result = memory[sourceMemoryKey(source)]
            val titleScore = if (result == null) 0.0 else {
                (result.successes.toDouble() - result.failures) /
                    (result.successes.toDouble() + result.failures + 2.0)
            }
            val codecScore = CodecLearning.codecScoreAdjustment(source, codecStats)
            val addonBoost = if (!preferredAddonId.isNullOrBlank() &&
                source.addonId == preferredAddonId &&
                codecScore >= 0.0
            ) 0.35 else 0.0
            RankedStreamCandidate(
                source = source,
                isSuspect = source.id in suspectIds,
                matchesDeviceFilter = HonestSourceInfo.matchesDeviceFilter(source, deviceFilter),
                score = titleScore + codecScore + addonBoost
            )
        }
        .sortedWith(
            compareBy<RankedStreamCandidate> { it.isSuspect }
                .thenBy { !it.matchesDeviceFilter }
                .thenByDescending { it.score }
                .thenByDescending { !preferredAddonId.isNullOrBlank() && it.source.addonId == preferredAddonId }
                .thenByDescending { preferredQuality != null && sourceQuality(it.source) == preferredQuality }
                .thenByDescending { it.source.origin == preferredService }
                .thenByDescending { it.source.isCached }
        )
        .map { it.source }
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
