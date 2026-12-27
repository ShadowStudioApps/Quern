package com.quern.app.data.addons

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.quern.app.data.DiscoveryAndLanguageHelper
import com.quern.app.data.debrid.DebridManager
import com.quern.app.data.runSuspendCatching
import com.quern.app.data.local.AddonDao
import com.quern.app.data.local.AddonEntity
import com.quern.app.domain.model.AddonManifest
import com.quern.app.domain.model.CatalogDefinition
import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import com.quern.app.domain.model.SubtitleTrack
import com.quern.app.domain.model.applyHomeRowOrder
import com.quern.app.domain.model.formatCatalogBaseTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

data class AddonHealthResult(
    val manifestUrl: String,
    val reachable: Boolean,
    val manifestValid: Boolean,
    val latencyMs: Long,
    val error: String? = null
)

data class HomeCatalogSpec(
    val rowId: String,
    val visibilityKey: String,
    val addon: InstalledAddon,
    val catalog: CatalogDefinition,
    val extraArgs: Map<String, String>
)

data class AddonManifestRefreshResult(
    val totalCount: Int,
    val succeededCount: Int,
    val updatedCount: Int,
    val anyChanged: Boolean,
    val refreshedAddonIds: Set<String>,
    val allValidCatalogKeys: Set<String>
)

class AddonRepository(
    private val dao: AddonDao,
    private val client: StremioAddonClient,
    private val debridManager: DebridManager,
    private val json: Json,
    context: Context? = null
) {
    private val prefs: SharedPreferences? =
        context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val refreshMutex = Mutex()

    val addons: Flow<List<InstalledAddon>> = dao.observeAll().map { entities ->
        entities.mapNotNull { it.toInstalledAddon() }
    }

    suspend fun getEnabledAddons(): List<InstalledAddon> =
        dao.getAll().filter { it.enabled }.mapNotNull { it.toInstalledAddon() }

    suspend fun getAllAddonIds(): Set<String> =
        dao.getAll().map { it.addonId }.toSet()

    fun normalizeManifestUrl(rawUrl: String): String =
        client.normalizeManifestUrl(rawUrl).first

    suspend fun installAddon(rawManifestUrl: String): Result<InstalledAddon> = runSuspendCatching {
        storeFetchedAddon(fetchAddonManifest(rawManifestUrl))
    }

    internal suspend fun fetchAddonManifest(rawUrl: String, timeoutMs: Long? = null) =
        client.fetchManifest(rawUrl, timeoutMs)

    internal suspend fun storeFetchedAddon(manifest: Pair<InstalledAddon, String>): InstalledAddon {
        val (installed, rawJson) = manifest
        val nextPriority = dao.getAll().size
        dao.upsert(
            AddonEntity(
                manifestUrl = installed.manifestUrl,
                baseUrl = installed.baseUrl,
                addonId = installed.manifest.id,
                name = installed.manifest.name,
                manifestJson = rawJson,
                enabled = true,
                priority = nextPriority
            )
        )
        return installed.copy(priority = nextPriority)
    }

    suspend fun checkAddonHealth(manifestUrl: String): AddonHealthResult {
        val start = System.currentTimeMillis()
        return try {
            val (installed, _) = client.fetchManifest(manifestUrl)
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val valid = installed.manifest.id.isNotBlank() && installed.manifest.name.isNotBlank()
            AddonHealthResult(
                manifestUrl = manifestUrl,
                reachable = true,
                manifestValid = valid,
                latencyMs = elapsed,
                error = if (valid) null else "Invalid manifest fields"
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            AddonHealthResult(
                manifestUrl = manifestUrl,
                reachable = false,
                manifestValid = false,
                latencyMs = elapsed,
                error = e.message ?: "Connection failed"
            )
        }
    }

    suspend fun setAddonEnabled(manifestUrl: String, enabled: Boolean) {
        dao.setEnabled(manifestUrl, enabled)
    }

    suspend fun removeAddon(manifestUrl: String) {
        dao.delete(manifestUrl)
    }

    suspend fun moveAddonUp(manifestUrl: String) {
        val list = dao.getAll()
        val idx = list.indexOfFirst { it.manifestUrl == manifestUrl }
        if (idx <= 0) return
        val prev = list[idx - 1]
        val curr = list[idx]
        dao.setPriority(curr.manifestUrl, idx - 1)
        dao.setPriority(prev.manifestUrl, idx)
    }

    suspend fun moveAddonDown(manifestUrl: String) {
        val list = dao.getAll()
        val idx = list.indexOfFirst { it.manifestUrl == manifestUrl }
        if (idx < 0 || idx >= list.lastIndex) return
        val next = list[idx + 1]
        val curr = list[idx]
        dao.setPriority(curr.manifestUrl, idx + 1)
        dao.setPriority(next.manifestUrl, idx)
    }

    /**
     * Re-fetches each installed addon's manifest URL and updates stored `manifestJson`, `name`,
     * `addonId`, and `baseUrl` in place while preserving priority and enabled state.
     * When [force] is false, runs at most once every 6 hours; returns `null` when skipped by cooldown.
     */
    suspend fun refreshInstalledManifests(force: Boolean = false): AddonManifestRefreshResult? =
        withContext(Dispatchers.IO) {
            refreshMutex.withLock {
                val now = System.currentTimeMillis()
                if (!force) {
                    val lastRefresh = prefs?.getLong(KEY_LAST_MANIFEST_REFRESH_MS, 0L) ?: 0L
                    if (now - lastRefresh < MANIFEST_REFRESH_INTERVAL_MS) {
                        return@withLock null
                    }
                }
                val entities = dao.getAll()
                if (entities.isEmpty()) {
                    return@withLock AddonManifestRefreshResult(
                        totalCount = 0,
                        succeededCount = 0,
                        updatedCount = 0,
                        anyChanged = false,
                        refreshedAddonIds = emptySet(),
                        allValidCatalogKeys = emptySet()
                    )
                }

                val fetchedList = coroutineScope {
                    entities.map { entity ->
                        async {
                            entity to withTimeoutOrNull(MANIFEST_REFRESH_TIMEOUT_MS) {
                                runSuspendCatching { client.fetchManifest(entity.manifestUrl) }.getOrNull()
                            }
                        }
                    }.awaitAll()
                }

                var succeeded = 0
                var updated = 0
                val refreshedAddonIds = LinkedHashSet<String>()

                for ((entity, fetchedPair) in fetchedList) {
                    if (fetchedPair == null) continue
                    val (installed, rawJson) = fetchedPair
                    if (installed.manifest.id.isBlank() || installed.manifest.name.isBlank()) continue
                    succeeded++
                    refreshedAddonIds += entity.addonId
                    refreshedAddonIds += installed.manifest.id

                    val changed = rawJson != entity.manifestJson ||
                        installed.manifest.name != entity.name ||
                        installed.manifest.id != entity.addonId ||
                        installed.baseUrl != entity.baseUrl

                    if (changed) {
                        updated++
                        dao.upsert(
                            entity.copy(
                                baseUrl = installed.baseUrl,
                                addonId = installed.manifest.id,
                                name = installed.manifest.name,
                                manifestJson = rawJson
                            )
                        )
                    }
                }

                if (succeeded > 0) {
                    prefs?.edit()?.putLong(KEY_LAST_MANIFEST_REFRESH_MS, System.currentTimeMillis())?.apply()
                }

                val allValidKeys = dao.getAll()
                    .mapNotNull { it.toInstalledAddon() }
                    .flatMap { addon ->
                        addon.manifest.catalogs.map { cat -> cat.visibilityKey(addon.manifest.id) }
                    }
                    .toSet()

                Log.i(
                    TAG,
                    "Manifest refresh (force=$force): succeeded=$succeeded/${entities.size}, updated=$updated"
                )

                AddonManifestRefreshResult(
                    totalCount = entities.size,
                    succeededCount = succeeded,
                    updatedCount = updated,
                    anyChanged = updated > 0,
                    refreshedAddonIds = refreshedAddonIds,
                    allValidCatalogKeys = allValidKeys
                )
            }
        }

    /**
     * Builds the ordered list of all Home-eligible catalogs across enabled addons:
     * 1. Default order: addon priority (Settings > Addons) then manifest catalog order.
     * 2. Effective order: keys in [homeRowOrder] first (skipping missing/hidden), then remaining rows
     *    in default order. No per-addon or total cap.
     */
    suspend fun planHomeCatalogSpecs(
        hiddenCatalogKeys: Set<String> = emptySet(),
        homeRowOrder: List<String> = emptyList(),
        includeDisabled: Boolean = false
    ): List<HomeCatalogSpec> {
        val enabled = if (includeDisabled) dao.getAll().mapNotNull { it.toInstalledAddon() } else getEnabledAddons()
        val usedRowIds = HashSet<String>()
        val specs = ArrayList<HomeCatalogSpec>()

        for (addon in enabled) {
            for (catalog in addon.manifest.catalogs) {
                val extraArgs = catalog.defaultHomeExtraArgs() ?: continue
                val visKey = catalog.visibilityKey(addon.manifest.id)
                if (visKey in hiddenCatalogKeys) continue

                var rowId = visKey
                if (!usedRowIds.add(rowId)) {
                    var suffix = 2
                    while (!usedRowIds.add("${visKey}#$suffix")) suffix++
                    rowId = "${visKey}#$suffix"
                }
                specs += HomeCatalogSpec(
                    rowId = rowId,
                    visibilityKey = visKey,
                    addon = addon,
                    catalog = catalog,
                    extraArgs = extraArgs
                )
            }
        }

        val ordered = applyHomeRowOrder(specs, homeRowOrder) { it.rowId }
        Log.i(TAG, "Planned ${ordered.size} Home catalog(s) (customOrder=${homeRowOrder.isNotEmpty()})")
        return ordered
    }

    suspend fun fetchCatalogSpecRow(spec: HomeCatalogSpec): CatalogRow? {
        val items = withTimeoutOrNull(CATALOG_FETCH_TIMEOUT_MS) {
            client.fetchCatalog(
                addon = spec.addon,
                type = spec.catalog.type,
                catalogId = spec.catalog.id,
                extraParams = spec.extraArgs
            )
        }.orEmpty()
        if (items.isEmpty()) return null
        val firstOptionLabel = spec.extraArgs.values.firstOrNull { it.isNotBlank() }
        val title = formatCatalogTitle(
            rawName = spec.catalog.name?.takeIf { it.isNotBlank() } ?: spec.catalog.id,
            type = spec.catalog.type,
            addonName = spec.addon.manifest.name,
            optionLabel = firstOptionLabel
        )
        return CatalogRow(
            id = spec.rowId,
            title = title,
            origin = SourceOrigin.ADDON,
            items = items,
            sourceName = spec.addon.manifest.name
        )
    }

    suspend fun fetchCatalogBatch(specs: List<HomeCatalogSpec>): List<CatalogRow> = coroutineScope {
        if (specs.isEmpty()) return@coroutineScope emptyList()
        specs.map { spec -> async { fetchCatalogSpecRow(spec) } }
            .awaitAll()
            .filterNotNull()
    }

    private fun formatCatalogTitle(
        rawName: String,
        type: String,
        addonName: String,
        optionLabel: String? = null
    ): String {
        val withOption = formatCatalogBaseTitle(rawName = rawName, type = type, optionLabel = optionLabel)
        return "$withOption • $addonName"
    }

    suspend fun searchCatalogs(query: String): List<MediaItem> =
        searchAddonCatalogs(
            enabledAddons = getEnabledAddons(),
            query = query,
            client = client,
            timeoutMs = CATALOG_FETCH_TIMEOUT_MS
        )

    /**
     * Searches enabled addon catalogs with a single [timeoutMs] (10 s) total cap per catalog
     * including any Arabic fallback query, distinguishing Skipped / Success / Failure.
     */
    suspend fun searchCatalogsResult(
        query: String,
        timeoutMs: Long = com.quern.app.ui.SearchSessionCoordinator.SEARCH_SOURCE_TIMEOUT_MS
    ): com.quern.app.ui.SearchSourceResult = searchCatalogsStreaming(query, timeoutMs) {}

    /**
     * Streams each enabled addon catalog (max 6 search catalogs per addon) as soon as it answers,
     * with a single [timeoutMs] (10 s) total cap per catalog including any Arabic fallback query.
     */
    suspend fun searchCatalogsStreaming(
        query: String,
        timeoutMs: Long = com.quern.app.ui.SearchSessionCoordinator.SEARCH_SOURCE_TIMEOUT_MS,
        onCatalogItems: (List<MediaItem>) -> Unit
    ): com.quern.app.ui.SearchSourceResult = searchAddonCatalogsStreaming(
        enabledAddons = getEnabledAddons(),
        query = query,
        timeoutMs = timeoutMs,
        fetchCatalog = { addon, catalog, search ->
            client.fetchCatalogResult(
                addon = addon,
                type = catalog.type,
                catalogId = catalog.id,
                search = search
            )
        },
        onCatalogItems = onCatalogItems
    )

    suspend fun fetchDiscoverCatalogPage(
        addon: InstalledAddon,
        rawType: String,
        catalogId: String,
        genre: String? = null,
        skip: Int? = null,
        extraParams: Map<String, String> = emptyMap(),
        useKnownIds: Boolean = false
    ): CatalogFetchResult = client.fetchCatalogResult(
        addon = addon,
        type = rawType,
        catalogId = catalogId,
        genre = genre,
        skip = skip,
        extraParams = extraParams,
        discover = true,
        useKnownIds = useKnownIds
    )

    suspend fun fetchMeta(
        type: MediaType,
        id: String,
        timeoutMs: Long = META_FETCH_TIMEOUT_MS,
        rawType: String? = null
    ): MediaDetail? = fetchMetaFromAddons(
        enabledAddons = getEnabledAddons(),
        type = type,
        id = id,
        timeoutMs = timeoutMs,
        fetcher = { addon -> client.fetchMeta(addon, type, id, rawType = rawType) }
    )

    /**
     * Episodes for background checks. Addons are asked one at a time in priority order and the
     * first with episodes wins (the same pick as [fetchMeta]), so a series is downloaded and
     * parsed once rather than once per installed addon.
     */
    suspend fun fetchEpisodes(type: MediaType, id: String, rawType: String? = null): List<Episode> {
        val stremioType = rawType?.takeIf { it.isNotBlank() } ?: type.stremioValue
        val addons = getEnabledAddons().filter { it.manifest.supportsResource("meta", stremioType, id) }
        // The turns add up inside the caller's per-series budget, so with a fallback available a
        // hanging addon is cut off early enough for the next one to still answer.
        val timeoutMs = if (addons.size > 1) META_FETCH_WITH_FALLBACK_TIMEOUT_MS else META_FETCH_TIMEOUT_MS
        return firstEpisodesFromAddons(addons, timeoutMs) { addon ->
            client.fetchMeta(addon, type, id, rawType = rawType, timeoutMs = timeoutMs)
        }
    }

    suspend fun fetchAggregatedStreams(
        type: MediaType,
        id: String,
        rawType: String? = null
    ): List<StreamSource> = coroutineScope {
        val enabled = getEnabledAddons()
        val rawStreams = enabled.map { addon ->
            async { withTimeoutOrNull(7_000L) { client.fetchStreams(addon, type, id, rawType = rawType) }.orEmpty() }
        }.awaitAll().flatten()

        withTimeoutOrNull(3_500L) { debridManager.enrichAddonStreams(rawStreams) } ?: rawStreams
    }

    /**
     * Streams addon results progressively as each addon responds (capped at 7s per addon),
     * then enriches with Debrid cache status without blocking initial display.
     */
    suspend fun fetchStreamsProgressive(
        type: MediaType,
        id: String,
        rawType: String? = null,
        onStreamsUpdated: suspend (List<StreamSource>) -> Unit
    ): List<StreamSource> = coroutineScope {
        val enabled = getEnabledAddons()
        if (enabled.isEmpty()) return@coroutineScope emptyList()
        val mutex = Mutex()
        val collected = mutableListOf<StreamSource>()

        val jobs = enabled.map { addon ->
            launch {
                val batch = withTimeoutOrNull(7_000L) { client.fetchStreams(addon, type, id, rawType = rawType) }.orEmpty()
                if (batch.isNotEmpty()) {
                    val snapshot = mutex.withLock {
                        collected.addAll(batch)
                        collected.toList()
                    }
                    onStreamsUpdated(snapshot)
                }
            }
        }
        jobs.forEach { it.join() }

        val raw = mutex.withLock { collected.toList() }
        if (raw.isEmpty()) return@coroutineScope emptyList()
        val enriched = withTimeoutOrNull(3_500L) { debridManager.enrichAddonStreams(raw) } ?: raw
        onStreamsUpdated(enriched)
        enriched
    }

    suspend fun fetchAggregatedSubtitles(
        type: MediaType,
        id: String,
        rawType: String? = null
    ): List<SubtitleTrack> = coroutineScope {
        val enabled = getEnabledAddons()
        enabled.map { addon ->
            async { withTimeoutOrNull(6_000L) { client.fetchSubtitles(addon, type, id, rawType = rawType) }.orEmpty() }
        }.awaitAll().flatten().distinctBy { it.url }
    }

    /** Subtitles for the exact file being played; addons that ignore the hint answer as usual. */
    suspend fun fetchMatchedSubtitles(
        type: MediaType,
        id: String,
        stream: StreamSource,
        rawType: String? = null
    ): List<SubtitleTrack> = coroutineScope {
        val stremioType = rawType?.takeIf { it.isNotBlank() } ?: type.stremioValue
        val addons = getEnabledAddons().filter { it.manifest.supportsResource("subtitles", stremioType, id) }
        if (addons.isEmpty()) return@coroutineScope emptyList()
        val hint = client.subtitleFileHint(stream)
        if (hint.extraSegment().isEmpty()) return@coroutineScope emptyList()
        addons.map { addon ->
            async {
                withTimeoutOrNull(6_000L) {
                    client.fetchSubtitles(addon, type, id, rawType = rawType, hint = hint)
                }.orEmpty()
            }
        }.awaitAll().flatten().distinctBy { it.url }
    }

    private fun AddonEntity.toInstalledAddon(): InstalledAddon? = runCatching {
        InstalledAddon(
            manifestUrl = manifestUrl,
            baseUrl = baseUrl,
            manifest = json.decodeFromString<AddonManifest>(manifestJson),
            enabled = enabled,
            priority = priority
        )
    }.getOrNull()

    companion object {
        private const val TAG = "QuernCatalogs"
        private const val PREFS_NAME = "quern_addon_prefs"
        private const val KEY_LAST_MANIFEST_REFRESH_MS = "last_manifest_refresh_ms"
        const val MANIFEST_REFRESH_INTERVAL_MS = 6L * 60L * 60L * 1000L
        private const val MANIFEST_REFRESH_TIMEOUT_MS = 10_000L
        private const val CATALOG_FETCH_TIMEOUT_MS = 10_000L
        const val INITIAL_HOME_BATCH_SIZE = 8
        const val BACKGROUND_HOME_BATCH_SIZE = 6

        /**
         * Searches enabled addon catalogs using the original query first, then runs a normalized
         * Arabic fallback per catalog when Arabic normalization produces a distinct query.
         * Exact-match results always keep their original ordering ahead of deduplicated fallback items.
         */
        internal suspend fun searchAddonCatalogs(
            enabledAddons: List<InstalledAddon>,
            query: String,
            client: StremioAddonClient,
            timeoutMs: Long = CATALOG_FETCH_TIMEOUT_MS
        ): List<MediaItem> = coroutineScope {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@coroutineScope emptyList()
            val fallbackQuery = DiscoveryAndLanguageHelper.normalizedArabicFallbackQuery(trimmed)
            val tasks = enabledAddons.flatMap { addon ->
                addon.manifest.catalogs
                    .filter { it.supportsSearch }
                    .take(6)
                    .map { catalog ->
                        async {
                            val primary = withTimeoutOrNull(timeoutMs) {
                                client.fetchCatalog(addon, catalog.type, catalog.id, search = trimmed)
                            }.orEmpty()
                            val fallback = if (fallbackQuery != null) {
                                withTimeoutOrNull(timeoutMs) {
                                    client.fetchCatalog(addon, catalog.type, catalog.id, search = fallbackQuery)
                                }.orEmpty()
                            } else {
                                emptyList()
                            }
                            primary to fallback
                        }
                    }
            }
            val pairs = tasks.awaitAll()
            val primaryResults = pairs.flatMap { it.first }
            val fallbackResults = pairs.flatMap { it.second }
            (primaryResults + fallbackResults).distinctBy { "${it.type}_${it.id}" }
        }

        const val META_FETCH_TIMEOUT_MS = 6_500L
        /** Per-addon limit when another meta addon can still be asked within the same budget. */
        const val META_FETCH_WITH_FALLBACK_TIMEOUT_MS = 5_000L

        internal fun pickBestMeta(type: MediaType, orderedResults: List<MediaDetail?>): MediaDetail? {
            val nonNull = orderedResults.filterNotNull()
            if (nonNull.isEmpty()) return null
            if (type == MediaType.SERIES || type == MediaType.OTHER) {
                nonNull.firstOrNull { it.episodes.isNotEmpty() }?.let { return it }
            }
            return nonNull.first()
        }

        internal suspend fun firstEpisodesFromAddons(
            enabledAddons: List<InstalledAddon>,
            timeoutMs: Long = META_FETCH_TIMEOUT_MS,
            fetcher: suspend (InstalledAddon) -> MediaDetail?
        ): List<Episode> {
            for (addon in enabledAddons) {
                val episodes = com.quern.app.data.runSuspendCatching {
                    withTimeoutOrNull(timeoutMs) { fetcher(addon) }
                }.getOrNull()?.episodes
                if (!episodes.isNullOrEmpty()) return episodes
            }
            return emptyList()
        }

        internal suspend fun fetchMetaFromAddons(
            enabledAddons: List<InstalledAddon>,
            type: MediaType,
            id: String,
            timeoutMs: Long = META_FETCH_TIMEOUT_MS,
            fetcher: suspend (InstalledAddon) -> MediaDetail?
        ): MediaDetail? = coroutineScope {
            if (enabledAddons.isEmpty()) return@coroutineScope null
            val orderedResults = enabledAddons.map { addon ->
                async {
                    com.quern.app.data.runSuspendCatching {
                        withTimeoutOrNull(timeoutMs) { fetcher(addon) }
                    }.getOrNull()
                }
            }.awaitAll()
            pickBestMeta(type, orderedResults)
        }
    }
}

/**
 * Pure streaming multi-catalog search helper (max 6 search catalogs per addon, single [timeoutMs]
 * total cap per catalog including any Arabic fallback query).
 * Emits each catalog's primary results immediately without waiting for slower catalogs or fallback.
 */
internal suspend fun searchAddonCatalogsStreaming(
    enabledAddons: List<InstalledAddon>,
    query: String,
    timeoutMs: Long = com.quern.app.ui.SearchSessionCoordinator.SEARCH_SOURCE_TIMEOUT_MS,
    fetchCatalog: suspend (addon: InstalledAddon, catalog: com.quern.app.domain.model.CatalogDefinition, search: String) -> CatalogFetchResult,
    onCatalogItems: (List<MediaItem>) -> Unit
): com.quern.app.ui.SearchSourceResult = coroutineScope {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return@coroutineScope com.quern.app.ui.SearchSourceResult.Skipped
    val targets = enabledAddons.flatMap { addon ->
        addon.manifest.catalogs
            .filter { it.supportsSearch }
            .take(6)
            .map { addon to it }
    }
    if (targets.isEmpty()) return@coroutineScope com.quern.app.ui.SearchSourceResult.Skipped

    val fallbackQuery = DiscoveryAndLanguageHelper.normalizedArabicFallbackQuery(trimmed)
    val outcomes = targets.map { (addon, catalog) ->
        async {
            var catalogSucceeded = false
            var catalogHadFailure = false
            val collected = mutableListOf<MediaItem>()
            val completed = withTimeoutOrNull(timeoutMs) {
                val primaryRes = fetchCatalog(addon, catalog, trimmed)
                if (primaryRes is CatalogFetchResult.Success) {
                    catalogSucceeded = true
                    if (primaryRes.items.isNotEmpty()) {
                        collected.addAll(primaryRes.items)
                        onCatalogItems(primaryRes.items)
                    }
                } else {
                    catalogHadFailure = true
                }

                if (fallbackQuery != null) {
                    val fallbackRes = fetchCatalog(addon, catalog, fallbackQuery)
                    if (fallbackRes is CatalogFetchResult.Success) {
                        catalogSucceeded = true
                        if (fallbackRes.items.isNotEmpty()) {
                            collected.addAll(fallbackRes.items)
                            onCatalogItems(fallbackRes.items)
                        }
                    } else {
                        catalogHadFailure = true
                    }
                }
                true
            }
            if (completed == null) {
                catalogHadFailure = true
            }
            Triple(catalogSucceeded, catalogHadFailure, collected)
        }
    }.awaitAll()

    val anySucceeded = outcomes.any { it.first }
    val anyFailed = outcomes.any { it.second }
    if (!anySucceeded) {
        com.quern.app.ui.SearchSourceResult.Failure
    } else {
        val allItems = outcomes.flatMap { it.third }.distinctBy { "${it.type}_${it.id}" }
        com.quern.app.ui.SearchSourceResult.Success(
            items = allItems,
            hadFailure = anyFailed
        )
    }
}
