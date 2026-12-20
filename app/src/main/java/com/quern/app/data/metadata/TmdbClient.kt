package com.quern.app.data.metadata

import com.quern.app.BuildConfig
import com.quern.app.data.DiscoverGenres
import com.quern.app.data.DiscoverLanguage
import com.quern.app.data.DiscoverPolicy
import com.quern.app.data.DiscoverSelection
import com.quern.app.data.DiscoverYear
import com.quern.app.data.addons.CatalogFetchResult
import com.quern.app.data.awaitDiscoverPage
import com.quern.app.data.OutTodayPolicy
import com.quern.app.data.PosterArtworkResolver
import com.quern.app.data.arrOrNull
import com.quern.app.data.asJsonObjectOrNull
import com.quern.app.data.doubleOrNull
import com.quern.app.data.intOrNull
import com.quern.app.data.local.SecureVault
import com.quern.app.data.objOrNull
import com.quern.app.data.runSuspendCatching
import com.quern.app.data.strOrNull
import com.quern.app.domain.model.CollectionFolder
import com.quern.app.domain.model.CollectionSort
import com.quern.app.domain.model.CollectionSourceOption
import com.quern.app.domain.model.DiscoverBy
import com.quern.app.domain.model.FolderSource
import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.TMDB_HOME_ROW_SPECS
import com.quern.app.domain.model.TmdbConfig
import com.quern.app.domain.model.TmdbHomeRowSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * TMDB v3 API Client.
 * Supports both v3 API Key and v4 Bearer Read Access Token, Arabic/English metadata,
 * trending catalogs, search, full season/episode fetching, and IMDb external_id mapping
 * so TMDB items seamlessly fetch streams from Stremio addons!
 */
class TmdbClient(
    private val httpClient: OkHttpClient,
    private val json: Json,
    private val vault: SecureVault?,
    private val configOverride: (() -> TmdbConfig)? = null,
    private val defaultApiKeyProvider: () -> String = { BuildConfig.TMDB_DEFAULT_API_KEY }
) {
    internal data class TmdbCastCredits(
        val names: List<String>,
        val personIds: Map<String, Int>,
        val photoUrls: Map<String, String>
    )
    private val logoCache = ConcurrentHashMap<String, String>()
    private val imdbToTmdbCache = ConcurrentHashMap<String, Int>()
    private val castCreditsCache = ConcurrentHashMap<String, TmdbCastCredits>()
    private val recommendationsCache = ConcurrentHashMap<String, List<MediaItem>>()
    private val homeRowCache = ConcurrentHashMap<String, Pair<Long, CatalogRow>>()

    /**
     * Returns only the user's personal TMDB config stored in [SecureVault] — never the built-in key.
     * Used by sync and backup paths so the build-time key can never leave the device.
     */
    fun getUserConfig(): TmdbConfig = TmdbConfig(
        apiKey = vault?.getString(KEY_API)?.trim().orEmpty(),
        language = vault?.getString(KEY_LANG, "en-US") ?: "en-US",
        isUsingBuiltInKey = false
    )

    fun getConfig(): TmdbConfig {
        configOverride?.invoke()?.let { return it }
        val userKey = vault?.getString(KEY_API)?.trim().orEmpty()
        val lang = vault?.getString(KEY_LANG, "en-US") ?: "en-US"
        if (userKey.isNotBlank()) {
            return TmdbConfig(apiKey = userKey, language = lang, isUsingBuiltInKey = false)
        }
        val builtIn = defaultApiKeyProvider().trim()
        return TmdbConfig(apiKey = builtIn, language = lang, isUsingBuiltInKey = builtIn.isNotBlank())
    }

    /**
     * Fetches the transparent title logo PNG from TMDB `/images` when a user TMDB API key is
     * configured. Results (including misses) are cached in memory for the session.
     */
    suspend fun fetchLogoUrl(tmdbId: Int?, imdbId: String?, type: MediaType): String? = withContext(Dispatchers.IO) {
        val cfg = getConfig()
        if (!cfg.isConfigured) return@withContext null
        val cacheKey = "${type.stremioValue}_${tmdbId ?: imdbId.orEmpty()}"
        if (cacheKey.endsWith("_")) return@withContext null
        logoCache[cacheKey]?.let { return@withContext it.ifBlank { null } }

        val pathType = if (type == MediaType.SERIES) "tv" else "movie"
        val resolvedTmdbId = tmdbId ?: run {
            val id = imdbId?.takeIf { it.startsWith("tt") } ?: return@run null
            resolveTmdbIdFromImdb(id, type, cfg)
        } ?: run {
            if (logoCache.size >= 200) logoCache.clear()
            logoCache[cacheKey] = ""
            return@withContext null
        }

        val langPrefix = cfg.language.substringBefore("-").lowercase(Locale.US).ifBlank { "en" }
        val found = runSuspendCatching {
            val req = buildRequest(
                "/$pathType/$resolvedTmdbId/images?include_image_language=$langPrefix,en,null",
                cfg.apiKey,
                cfg.language
            )
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val logos = json.parseToJsonElement(resp.body?.string().orEmpty())
                    .asJsonObjectOrNull()?.arrOrNull("logos") ?: return@use null
                val candidates = logos.mapNotNull { it as? JsonObject }
                    .filter { !(it.strOrNull("file_path").isNullOrBlank()) }
                val chosen = candidates.firstOrNull {
                    it.strOrNull("iso_639_1").equals(langPrefix, ignoreCase = true)
                } ?: candidates.firstOrNull {
                    it.strOrNull("iso_639_1").equals("en", ignoreCase = true)
                } ?: candidates.firstOrNull()
                chosen?.strOrNull("file_path")?.let { "$IMG_LOGO$it" }
            }
        }.getOrNull()

        if (logoCache.size >= 200) logoCache.clear()
        logoCache[cacheKey] = found.orEmpty()
        found
    }

    fun saveConfig(config: TmdbConfig) {
        val prevLang = vault?.getString(KEY_LANG, "en-US") ?: "en-US"
        val nextLang = config.language.ifBlank { "en-US" }
        vault?.putString(KEY_API, config.apiKey.trim())
        vault?.putString(KEY_LANG, nextLang)
        if (prevLang != nextLang) {
            homeRowCache.clear()
            recommendationsCache.clear()
        }
    }

    suspend fun testConnection(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val trimmed = apiKey.trim()
        if (trimmed.isBlank()) return@withContext Result.failure(IllegalArgumentException("TMDB API Key is required"))
        runSuspendCatching {
            val req = buildRequest("/configuration", trimmed, "en-US")
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}: Invalid TMDB API key / token")
                "TMDB Connected Successfully"
            }
        }
    }

    // Home rows only with the user's own key; the built-in key is for images and Details only.
    fun plannedHomeRowSpecs(): List<TmdbHomeRowSpec> =
        getConfig().let { if (it.isConfigured && !it.isUsingBuiltInKey) TMDB_HOME_ROW_SPECS else emptyList() }

    suspend fun fetchHomeCatalogRow(
        spec: TmdbHomeRowSpec
    ): CatalogRow? = withContext(Dispatchers.IO) {
        val cfg = getConfig()
        if (!cfg.isConfigured || cfg.isUsingBuiltInKey) return@withContext null
        val cacheKey = "${cfg.language}_${spec.key}"
        val now = System.currentTimeMillis()
        homeRowCache[cacheKey]?.let { (cachedAt, row) ->
            if (now - cachedAt < HOME_ROW_CACHE_TTL_MS) return@withContext row
        }
        fetchList(spec.path, spec.mediaType, cfg).takeIf { it.isNotEmpty() }?.let { items ->
            val row = CatalogRow(spec.key, spec.fullRowTitle, SourceOrigin.TMDB, items)
            homeRowCache[cacheKey] = now to row
            row
        }
    }

    suspend fun getHomeCatalogRows(): List<CatalogRow> = withContext(Dispatchers.IO) {
        val cfg = getConfig()
        if (!cfg.isConfigured || cfg.isUsingBuiltInKey) return@withContext emptyList()
        TMDB_HOME_ROW_SPECS.mapNotNull { spec ->
            fetchList(spec.path, spec.mediaType, cfg).takeIf { it.isNotEmpty() }?.let { items ->
                CatalogRow(spec.key, spec.fullRowTitle, SourceOrigin.TMDB, items)
            }
        }
    }

    suspend fun search(query: String): List<MediaItem> =
        when (val res = searchResult(query)) {
            is com.quern.app.ui.SearchSourceResult.Success -> res.items
            else -> emptyList()
        }

    /**
     * Cancellable TMDB multi-search capped at [timeoutMs] (10 s by default).
     * Distinguishes Skipped (no key), Success (0+ titles), and Failure (network error / timeout).
     */
    suspend fun searchResult(
        query: String,
        timeoutMs: Long = com.quern.app.ui.SearchSessionCoordinator.SEARCH_SOURCE_TIMEOUT_MS
    ): com.quern.app.ui.SearchSourceResult = withContext(Dispatchers.IO) {
        val cfg = getConfig()
        if (!cfg.isConfigured || query.isBlank()) {
            return@withContext com.quern.app.ui.SearchSourceResult.Skipped
        }
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = withTimeoutOrNull(timeoutMs) {
            runSuspendCatching {
                val req = buildRequest("/search/multi?query=$encoded&include_adult=false", cfg.apiKey, cfg.language)
                httpClient.newCall(req).awaitDiscoverPage()
            }.getOrNull()
        } ?: return@withContext com.quern.app.ui.SearchSourceResult.Failure
        val results = runCatching {
            json.parseToJsonElement(body).asJsonObjectOrNull()?.arrOrNull("results")
        }.getOrNull() ?: return@withContext com.quern.app.ui.SearchSourceResult.Failure
        val items = results.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val mediaTypeRaw = obj.strOrNull("media_type")
            val type = when (mediaTypeRaw) {
                "movie" -> MediaType.MOVIE
                "tv" -> MediaType.SERIES
                else -> return@mapNotNull null
            }
            parseTmdbItem(obj, type)
        }
        com.quern.app.ui.SearchSourceResult.Success(items)
    }

    suspend fun personTitles(name: String, personId: Int?): Pair<String, List<MediaItem>>? =
        withContext(Dispatchers.IO) {
            val cfg = getConfig()
            if (!cfg.isConfigured || name.isBlank()) return@withContext null

            fun fetchObject(path: String): JsonObject? = runSuspendCatching {
                val request = buildRequest(path, cfg.apiKey, cfg.language)
                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        json.parseToJsonElement(response.body?.string().orEmpty()).asJsonObjectOrNull()
                    } else null
                }
            }.getOrNull()

            fun titles(entries: List<JsonElement>): List<Pair<String, MediaItem>> = entries.mapNotNull { entry ->
                val title = entry.asJsonObjectOrNull() ?: return@mapNotNull null
                val (type, dateField) = when (title.strOrNull("media_type")) {
                    "movie" -> MediaType.MOVIE to "release_date"
                    "tv" -> MediaType.SERIES to "first_air_date"
                    else -> return@mapNotNull null
                }
                val item = parseTmdbItem(title, type) ?: return@mapNotNull null
                title.strOrNull(dateField).orEmpty() to item
            }

            val encoded = URLEncoder.encode(name, "UTF-8")
            val matches = fetchObject("/search/person?query=$encoded&include_adult=false")
                ?.arrOrNull("results").orEmpty().mapNotNull { it.asJsonObjectOrNull() }
            val person = if (personId != null) {
                matches.firstOrNull { it.intOrNull("id") == personId }
            } else {
                matches.firstOrNull { it.strOrNull("name").equals(name, ignoreCase = true) }
                    ?: matches.firstOrNull()
            }
            val id = personId ?: person?.intOrNull("id") ?: return@withContext null
            val knownFor = titles(person?.arrOrNull("known_for").orEmpty()).map { it.second }
            val credits = fetchObject("/person/$id/combined_credits")
            val otherTitles = titles(credits?.arrOrNull("cast").orEmpty() + credits?.arrOrNull("crew").orEmpty())
                .sortedByDescending { it.first }
                .map { it.second }
            val results = (knownFor + otherTitles).distinctBy { it.id }
            if (results.isEmpty()) null else (person?.strOrNull("name") ?: name) to results
        }

    suspend fun getDetail(tmdbId: Int, type: MediaType): MediaDetail? =
        getDetailProgressive(tmdbId = tmdbId, type = type, preferredSeason = 1, onUpdate = {})

    /**
     * Fetches the latest season's episodes for a series using ONLY the user's own TMDB API key
     * (`getUserConfig()`). Never uses the built-in TMDB key (Home rows must not use it).
     */
    suspend fun fetchLatestSeasonEpisodesWithUserKeyOnly(item: MediaItem): List<Episode> =
        withContext(Dispatchers.IO) {
            val cfg = getUserConfig()
            if (!OutTodayPolicy.shouldUseTmdbForHomeOutToday(cfg)) return@withContext emptyList()
            val directTmdbId = extractTmdbId(item)
            val imdbId = item.imdbId?.takeIf { it.startsWith("tt") }
                ?: item.id.takeIf { it.startsWith("tt") }
            val tmdbId = directTmdbId
                ?: imdbId?.let { resolveTmdbIdFromImdb(it, MediaType.SERIES, cfg) }
                ?: return@withContext emptyList()
            runSuspendCatching {
                val showReq = buildRequest("/tv/$tmdbId", cfg.apiKey, cfg.language)
                val showObj = httpClient.newCall(showReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext emptyList()
                    json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull()
                        ?: return@withContext emptyList()
                }
                val latestSeason = showObj.arrOrNull("seasons").orEmpty()
                    .mapNotNull { it.asJsonObjectOrNull()?.intOrNull("season_number") }
                    .filter { it > 0 }
                    .maxOrNull() ?: return@withContext emptyList()
                fetchSeasonEpisodes(
                    tmdbId = tmdbId,
                    seasonNumber = latestSeason,
                    imdbId = imdbId,
                    cfg = cfg
                )
            }.getOrDefault(emptyList())
        }

    /**
     * Loads TMDB detail progressively for series:
     * 1. Fetches basic metadata + credits + external_ids in 1 request.
     * 2. Fetches ONLY [preferredSeason] first and emits via [onUpdate] so Details renders fast
     *    with all season pills (`availableSeasons`) and the active season's episodes.
     * 3. Fetches remaining seasons in parallel (concurrency cap 3) and emits the complete episode list.
     */
    suspend fun getDetailProgressive(
        tmdbId: Int,
        type: MediaType,
        preferredSeason: Int = 1,
        onUpdate: suspend (MediaDetail) -> Unit
    ): MediaDetail? = withContext(Dispatchers.IO) {
        val cfg = getConfig()
        if (!cfg.isConfigured) return@withContext null
        val pathType = if (type == MediaType.SERIES) "tv" else "movie"
        runSuspendCatching {
            val req = buildRequest("/$pathType/$tmdbId?append_to_response=external_ids,credits", cfg.apiKey, cfg.language)
            val obj = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull() ?: return@withContext null
            }
            val imdbId = obj.objOrNull("external_ids")?.strOrNull("imdb_id")
                ?: obj.strOrNull("imdb_id")
            val baseItem = parseTmdbItem(obj, type)?.copy(imdbId = imdbId) ?: return@withContext null

            val runtime = obj.intOrNull("runtime")?.let { "${it} min" }
            val parsedCast = parseCastCredits(obj.objOrNull("credits")?.arrOrNull("cast"), limit = 12)
            cacheCastCredits("${type.stremioValue}_$tmdbId", parsedCast)
            if (!imdbId.isNullOrBlank()) {
                cacheCastCredits("${type.stremioValue}_$imdbId", parsedCast)
            }

            if (type != MediaType.SERIES) {
                val movieDetail = MediaDetail(
                    item = baseItem,
                    runtime = runtime,
                    cast = parsedCast.names,
                    castPersonIds = parsedCast.personIds,
                    castPhotoUrls = parsedCast.photoUrls
                )
                onUpdate(movieDetail)
                return@runSuspendCatching movieDetail
            }

            val seasonsCount = minOf(obj.intOrNull("number_of_seasons") ?: 0, 15)
            val allSeasonNums = if (seasonsCount > 0) (1..seasonsCount).toList() else emptyList()
            val firstSeason = if (seasonsCount > 0) preferredSeason.coerceIn(1, seasonsCount) else 1

            val firstSeasonEpisodes = if (seasonsCount > 0) {
                fetchSeasonEpisodes(tmdbId, firstSeason, imdbId, cfg)
            } else {
                emptyList()
            }

            val initialDetail = MediaDetail(
                item = baseItem,
                runtime = runtime,
                cast = parsedCast.names,
                castPersonIds = parsedCast.personIds,
                castPhotoUrls = parsedCast.photoUrls,
                episodes = firstSeasonEpisodes,
                availableSeasons = allSeasonNums
            )
            onUpdate(initialDetail)

            val remainingSeasons = allSeasonNums.filter { it != firstSeason }
            if (remainingSeasons.isEmpty()) {
                return@runSuspendCatching initialDetail
            }

            val gate = Semaphore(3)
            val otherEpisodes = coroutineScope {
                remainingSeasons.map { seasonNum ->
                    async {
                        gate.withPermit {
                            fetchSeasonEpisodes(tmdbId, seasonNum, imdbId, cfg)
                        }
                    }
                }.awaitAll().flatten()
            }

            val allEpisodes = (firstSeasonEpisodes + otherEpisodes)
                .distinctBy { it.id }
                .sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
            val fullDetail = initialDetail.copy(episodes = allEpisodes)
            if (otherEpisodes.isNotEmpty()) {
                onUpdate(fullDetail)
            }
            fullDetail
        }.getOrNull()
    }

    suspend fun resolveTmdbIdForItem(item: MediaItem): Int? = withContext(Dispatchers.IO) {
        extractTmdbId(item)?.let { return@withContext it }
        val cfg = getConfig()
        if (!cfg.isConfigured) return@withContext null
        val imdbId = item.imdbId?.takeIf { it.startsWith("tt") }
            ?: item.id.takeIf { it.startsWith("tt") }
            ?: return@withContext null
        resolveTmdbIdFromImdb(imdbId, item.type, cfg)
    }

    /**
     * Fetches TMDB credits for a non-TMDB item (e.g. Stremio addon or personal media server)
     * so cast photos and person IDs can be enriched off the main thread. Cached per title.
     */
    internal suspend fun fetchCastCredits(item: MediaItem): TmdbCastCredits? = withContext(Dispatchers.IO) {
        val cfg = getConfig()
        if (!cfg.isConfigured) return@withContext null

        val directTmdbId = extractTmdbId(item)
        val imdbId = item.imdbId?.takeIf { it.startsWith("tt") }
            ?: item.id.takeIf { it.startsWith("tt") }
        val primaryKey = "${item.type.stremioValue}_${directTmdbId ?: imdbId.orEmpty()}"
        if (primaryKey.endsWith("_")) return@withContext null

        castCreditsCache[primaryKey]?.let { cached ->
            return@withContext cached.takeIf { it.names.isNotEmpty() }
        }

        val resolvedTmdbId = directTmdbId
            ?: imdbId?.let { resolveTmdbIdFromImdb(it, item.type, cfg) }
            ?: run {
                cacheCastCredits(primaryKey, EMPTY_CAST_CREDITS)
                return@withContext null
            }

        val tmdbKey = "${item.type.stremioValue}_$resolvedTmdbId"
        castCreditsCache[tmdbKey]?.let { cached ->
            cacheCastCredits(primaryKey, cached)
            return@withContext cached.takeIf { it.names.isNotEmpty() }
        }

        val pathType = if (item.type == MediaType.SERIES) "tv" else "movie"
        val fetched = runSuspendCatching {
            val req = buildRequest("/$pathType/$resolvedTmdbId/credits", cfg.apiKey, cfg.language)
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull()
                    ?: return@use null
                parseCastCredits(obj.arrOrNull("cast"), limit = 30)
            }
        }.getOrNull() ?: EMPTY_CAST_CREDITS

        cacheCastCredits(tmdbKey, fetched)
        cacheCastCredits(primaryKey, fetched)
        fetched.takeIf { it.names.isNotEmpty() }
    }

    /**
     * Fetches TMDB recommendations for Details ("More like this"), falling back to `/similar`
     * when recommendations returns fewer than [MORE_LIKE_THIS_MIN_RECS] unique items.
     * Excludes the title itself, deduplicates, caps at [MORE_LIKE_THIS_LIMIT], and caches per title.
     */
    suspend fun fetchRecommendations(item: MediaItem): List<MediaItem> = withContext(Dispatchers.IO) {
        val cfg = getConfig()
        if (!cfg.isConfigured) return@withContext emptyList()

        val directTmdbId = extractTmdbId(item)
        val imdbId = item.imdbId?.takeIf { it.startsWith("tt") }
            ?: item.id.takeIf { it.startsWith("tt") }
        val rawId = directTmdbId?.toString() ?: imdbId.orEmpty()
        if (rawId.isBlank()) return@withContext emptyList()

        val primaryKey = "${cfg.language}_${item.type.stremioValue}_$rawId"
        recommendationsCache[primaryKey]?.let { return@withContext it }

        val resolvedTmdbId = directTmdbId
            ?: imdbId?.let { resolveTmdbIdFromImdb(it, item.type, cfg) }
            ?: run {
                cacheRecommendations(primaryKey, emptyList())
                return@withContext emptyList()
            }

        val tmdbKey = "${cfg.language}_${item.type.stremioValue}_$resolvedTmdbId"
        recommendationsCache[tmdbKey]?.let { cached ->
            cacheRecommendations(primaryKey, cached)
            return@withContext cached
        }

        val pathType = if (item.type == MediaType.SERIES) "tv" else "movie"
        val recommendations = fetchList("/$pathType/$resolvedTmdbId/recommendations", item.type, cfg)
        val initialMerged = mergeRecommendationsAndSimilar(
            recommendations = recommendations,
            similar = emptyList(),
            excludeTmdbId = resolvedTmdbId,
            excludeItemId = item.id,
            excludeImdbId = imdbId
        )
        val finalList = if (initialMerged.size < MORE_LIKE_THIS_MIN_RECS) {
            val similar = fetchList("/$pathType/$resolvedTmdbId/similar", item.type, cfg)
            mergeRecommendationsAndSimilar(
                recommendations = recommendations,
                similar = similar,
                excludeTmdbId = resolvedTmdbId,
                excludeItemId = item.id,
                excludeImdbId = imdbId
            )
        } else {
            initialMerged
        }

        cacheRecommendations(tmdbKey, finalList)
        cacheRecommendations(primaryKey, finalList)
        finalList
    }

    private fun cacheRecommendations(key: String, items: List<MediaItem>) {
        if (recommendationsCache.size >= 200) recommendationsCache.clear()
        recommendationsCache[key] = items
    }

    private suspend fun resolveTmdbIdFromImdb(
        imdbId: String,
        type: MediaType,
        cfg: TmdbConfig
    ): Int? {
        val cacheKey = "${type.stremioValue}_$imdbId"
        imdbToTmdbCache[cacheKey]?.let { cached ->
            return cached.takeIf { it > 0 }
        }
        val found = runSuspendCatching {
            val req = buildRequest("/find/$imdbId?external_source=imdb_id", cfg.apiKey, cfg.language)
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull()
                    ?: return@use null
                val key = if (type == MediaType.SERIES) "tv_results" else "movie_results"
                obj.arrOrNull(key)?.firstOrNull()?.asJsonObjectOrNull()?.intOrNull("id")
            }
        }.getOrNull()
        if (imdbToTmdbCache.size > 200) imdbToTmdbCache.clear()
        imdbToTmdbCache[cacheKey] = found ?: -1
        return found
    }

    private fun cacheCastCredits(key: String, credits: TmdbCastCredits) {
        if (castCreditsCache.size > 200) castCreditsCache.clear()
        castCreditsCache[key] = credits
    }

    private fun fetchSeasonEpisodes(
        tmdbId: Int,
        seasonNumber: Int,
        imdbId: String?,
        cfg: TmdbConfig
    ): List<Episode> = runCatching {
        val req = buildRequest("/tv/$tmdbId/season/$seasonNumber", cfg.apiKey, cfg.language)
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = json.parseToJsonElement(resp.body?.string().orEmpty())
                .asJsonObjectOrNull()?.arrOrNull("episodes") ?: return emptyList()
            arr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val epNum = obj.intOrNull("episode_number") ?: return@mapNotNull null
                val idPrefix = imdbId ?: "tmdb:$tmdbId"
                val stillPath = obj.strOrNull("still_path")
                Episode(
                    id = "$idPrefix:$seasonNumber:$epNum",
                    seasonNumber = seasonNumber,
                    episodeNumber = epNum,
                    title = obj.strOrNull("name") ?: "Episode $epNum",
                    overview = obj.strOrNull("overview"),
                    thumbnailUrl = stillPath?.let { "$IMG_BACKDROP$it" },
                    airDate = obj.strOrNull("air_date"),
                    runtimeMinutes = obj.intOrNull("runtime")
                )
            }
        }
    }.getOrDefault(emptyList())

    suspend fun collectionSourceOptions(
        by: DiscoverBy,
        type: MediaType,
        query: String
    ): List<CollectionSourceOption> = withContext(Dispatchers.IO) {
        val config = getConfig()
        if (!config.isConfigured || (by != DiscoverBy.GENRE && query.isBlank())) return@withContext emptyList()
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val media = if (type == MediaType.SERIES) "tv" else "movie"
        val entries = when (by) {
            DiscoverBy.GENRE -> collectionResponse("/genre/$media/list", config)?.arrOrNull("genres").orEmpty()
            DiscoverBy.COMPANY -> collectionResponse("/search/company?query=$encoded", config)?.arrOrNull("results").orEmpty()
            DiscoverBy.KEYWORD -> collectionResponse("/search/keyword?query=$encoded", config)?.arrOrNull("results").orEmpty()
            DiscoverBy.NETWORK -> {
                // Network metadata is returned on TV details. Search shows as an entry point.
                val matchingShows = collectionResponse("/search/tv?query=$encoded&include_adult=false", config)
                    ?.arrOrNull("results").orEmpty().take(4)
                matchingShows.flatMap { show ->
                    val id = show.asJsonObjectOrNull()?.intOrNull("id") ?: return@flatMap emptyList()
                    collectionResponse("/tv/$id", config)?.arrOrNull("networks").orEmpty()
                }
            }
        }
        entries.mapNotNull { entry ->
            val item = entry.asJsonObjectOrNull() ?: return@mapNotNull null
            val id = item.intOrNull("id") ?: return@mapNotNull null
            val name = item.strOrNull("name") ?: return@mapNotNull null
            val logo = item.strOrNull("logo_path")?.let { "$IMG_POSTER$it" }
            CollectionSourceOption(id.toString(), name, logo)
        }.distinctBy { it.id }
            .filter { by != DiscoverBy.GENRE || it.label.contains(query, ignoreCase = true) }
            .take(30)
    }

    suspend fun collectionTitles(folder: CollectionFolder): List<MediaItem> = withContext(Dispatchers.IO) {
        val config = getConfig()
        val id = folder.sourceId.toIntOrNull()?.takeIf { it > 0 } ?: return@withContext emptyList()
        if (!config.isConfigured) return@withContext emptyList()
        when (folder.source) {
            FolderSource.LIST -> collectionResponse("/list/$id", config)?.arrOrNull("items").orEmpty()
                .mapNotNull { entry ->
                    val item = entry.asJsonObjectOrNull() ?: return@mapNotNull null
                    val type = when (item.strOrNull("media_type")) {
                        "tv" -> MediaType.SERIES
                        "movie", null -> MediaType.MOVIE
                        else -> return@mapNotNull null
                    }
                    parseTmdbItem(item, type)
                }
            FolderSource.DISCOVER -> {
                val media = if (folder.mediaType == MediaType.SERIES) "tv" else "movie"
                val sort = when (folder.sort) {
                    CollectionSort.NEWEST -> if (media == "tv") "first_air_date.desc" else "primary_release_date.desc"
                    else -> folder.sort.parameter
                }
                fetchList(
                    "/discover/$media?${folder.discoverBy.parameter}=$id&sort_by=$sort&include_adult=false",
                    folder.mediaType,
                    config
                )
            }
            FolderSource.CATALOG -> emptyList()
        }.distinctBy { it.id }
    }

    private fun collectionResponse(path: String, config: TmdbConfig): JsonObject? = runSuspendCatching {
        httpClient.newCall(buildRequest(path, config.apiKey, config.language)).execute().use { response ->
            if (response.isSuccessful) {
                json.parseToJsonElement(response.body?.string().orEmpty()).asJsonObjectOrNull()
            } else null
        }
    }.getOrNull()

    private data class DiscoverPage(val expires: Long, val result: CatalogFetchResult.Success)
    private val discoverPages = object : LinkedHashMap<String, DiscoverPage>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DiscoverPage>) = size > 90
    }

    internal suspend fun fetchDiscoverPage(
        selection: DiscoverSelection, type: String, page: Int
    ): CatalogFetchResult = withContext(Dispatchers.IO) {
        val failure = CatalogFetchResult.Failure("TMDB")
        val language = selection.selectedLanguage?.let(DiscoverLanguage::code) ?: return@withContext failure
        if (selection.selectedAddonKey != null || page !in 1..500) return@withContext failure
        val cfg = getConfig()
        if (!cfg.isConfigured) return@withContext failure
        val movie = type == DiscoverPolicy.TYPE_MOVIES
        val genres = linkedSetOf<Int>()
        if (selection.typeKey == DiscoverPolicy.TYPE_ANIME) genres += 16
        selection.selectedGenre?.let { genres += DiscoverGenres.id(type, it) ?: return@withContext failure }
        val path = buildString {
            append(if (movie) "/discover/movie" else "/discover/tv")
            append("?with_original_language=$language&sort_by=popularity.desc&page=$page")
            if (genres.isNotEmpty()) append("&with_genres=" + genres.joinToString(","))
            selection.selectedYear?.let(DiscoverYear::range)?.let { (from, to) ->
                val field = if (movie) "primary_release_date" else "first_air_date"
                if (from != null) append("&$field.gte=$from-01-01")
                append("&$field.lte=$to-12-31")
            }
        }
        val cacheKey = cfg.language + ":" + path
        synchronized(discoverPages) {
            discoverPages[cacheKey]?.takeIf { it.expires > System.nanoTime() }?.let { return@withContext it.result }
        }
        runSuspendCatching {
            val body = httpClient.newCall(buildRequest(path, cfg.apiKey, cfg.language)).awaitDiscoverPage()
                ?: return@withContext failure
            val obj = json.parseToJsonElement(body).asJsonObjectOrNull() ?: return@withContext failure
            val rows = obj.arrOrNull("results") ?: return@withContext failure
            val kind = if (movie) MediaType.MOVIE else MediaType.SERIES
            val items = rows.mapNotNull {
                val row = it.asJsonObjectOrNull() ?: return@mapNotNull null
                parseTmdbItem(row, kind)?.copy(imdbId = row.strOrNull("imdb_id"))
            }
            val result = CatalogFetchResult.Success(items, rows.size, page >= minOf(obj.intOrNull("total_pages") ?: 500, 500))
            synchronized(discoverPages) {
                discoverPages[cacheKey] = DiscoverPage(System.nanoTime() + TimeUnit.MINUTES.toNanos(30), result)
            }
            result
        }.getOrElse { failure }
    }

    private fun fetchList(path: String, type: MediaType, cfg: TmdbConfig): List<MediaItem> = runCatching {
        val req = buildRequest(path, cfg.apiKey, cfg.language)
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = json.parseToJsonElement(resp.body?.string().orEmpty())
                .asJsonObjectOrNull()?.arrOrNull("results") ?: return emptyList()
            arr.mapNotNull { (it as? JsonObject)?.let { obj -> parseTmdbItem(obj, type) } }
        }
    }.getOrDefault(emptyList())

    private fun parseTmdbItem(obj: JsonObject, type: MediaType): MediaItem? {
        val id = obj.intOrNull("id") ?: return null
        val title = obj.strOrNull("title")
            ?: obj.strOrNull("name")
            ?: return null
        val poster = obj.strOrNull("poster_path")?.trim()?.takeIf { it.startsWith("/") }
            ?.let { PosterArtworkResolver.normalizeImageUrl("$IMG_POSTER$it") }
        val backdrop = obj.strOrNull("backdrop_path")?.trim()?.takeIf { it.startsWith("/") }
            ?.let { PosterArtworkResolver.normalizeImageUrl("$IMG_BACKDROP$it") }
        val date = obj.strOrNull("release_date")
            ?: obj.strOrNull("first_air_date")
        val vote = obj.doubleOrNull("vote_average")?.takeIf { it > 0 }
            ?.let { String.format(Locale.US, "%.1f", it) }
        val isAdult = obj["adult"]?.toString()?.equals("true", ignoreCase = true) == true
        val parsedGenres = buildList {
            obj.arrOrNull("genres")?.forEach { elem ->
                elem.asJsonObjectOrNull()?.strOrNull("name")?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            }
            if (isEmpty()) {
                obj.arrOrNull("genre_ids")?.forEach { elem ->
                    elem.toString().toIntOrNull()?.let { gid -> TMDB_GENRE_NAMES[gid] }?.let(::add)
                }
            }
        }
        val parsedAgeRating = when {
            isAdult -> "NC-17"
            else -> obj.strOrNull("certification")?.trim()?.takeIf { it.isNotEmpty() }
                ?: obj.strOrNull("age_rating")?.trim()?.takeIf { it.isNotEmpty() }
                ?: extractTmdbCertification(obj, type)
        }

        return MediaItem(
            id = "tmdb:${type.stremioValue}:$id",
            title = title,
            type = type,
            posterUrl = poster,
            backdropUrl = backdrop ?: poster,
            overview = obj.strOrNull("overview"),
            year = date?.take(4),
            releaseDate = date?.take(10)?.takeIf { it.length == 10 },
            rating = vote,
            ageRating = parsedAgeRating,
            tmdbId = id,
            origin = SourceOrigin.TMDB,
            genres = parsedGenres
        )
    }

    private fun extractTmdbCertification(obj: JsonObject, type: MediaType): String? {
        return if (type == MediaType.SERIES) {
            val entries = obj.objOrNull("content_ratings")?.arrOrNull("results")
                ?.mapNotNull { it.asJsonObjectOrNull() }.orEmpty()
            val preferred = entries.firstOrNull { it.strOrNull("iso_3166_1").equals("US", ignoreCase = true) }
                ?: entries.firstOrNull { !it.strOrNull("rating").isNullOrBlank() }
            preferred?.strOrNull("rating")?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            val countries = obj.objOrNull("release_dates")?.arrOrNull("results")
                ?.mapNotNull { it.asJsonObjectOrNull() }.orEmpty()
            val ordered = listOfNotNull(
                countries.firstOrNull { it.strOrNull("iso_3166_1").equals("US", ignoreCase = true) }
            ) + countries
            ordered.firstNotNullOfOrNull { country ->
                country.arrOrNull("release_dates")
                    ?.mapNotNull { it.asJsonObjectOrNull()?.strOrNull("certification")?.trim() }
                    ?.firstOrNull { it.isNotEmpty() }
            }
        }
    }

    private fun buildRequest(path: String, apiKey: String, language: String): Request {
        val isBearer = apiKey.length > 45
        val url = "$BASE_URL$path".toHttpUrl().newBuilder().apply {
            if (!isBearer) addQueryParameter("api_key", apiKey)
            addQueryParameter("language", language)
        }.build()
        return Request.Builder().url(url).apply {
            if (isBearer) header("Authorization", "Bearer $apiKey")
            header("Accept", "application/json")
        }.build()
    }

    companion object {
        private const val BASE_URL = "https://api.themoviedb.org/3"
        private const val IMG_POSTER = "https://image.tmdb.org/t/p/w500"
        internal const val IMG_PROFILE = "https://image.tmdb.org/t/p/w185"
        private const val IMG_LOGO = "https://image.tmdb.org/t/p/w500"
        private const val IMG_BACKDROP = "https://image.tmdb.org/t/p/w1280"
        private const val KEY_API = "tmdb_api_key"
        private const val KEY_LANG = "tmdb_lang"
        private const val HOME_ROW_CACHE_TTL_MS = 15L * 60L * 1000L
        internal const val MORE_LIKE_THIS_MIN_RECS = 6
        internal const val MORE_LIKE_THIS_LIMIT = 20

        internal fun mergeRecommendationsAndSimilar(
            recommendations: List<MediaItem>,
            similar: List<MediaItem>,
            excludeTmdbId: Int?,
            excludeItemId: String? = null,
            excludeImdbId: String? = null,
            limit: Int = MORE_LIKE_THIS_LIMIT
        ): List<MediaItem> {
            val seenIds = HashSet<String>()
            val seenTmdbIds = HashSet<Int>()
            val result = ArrayList<MediaItem>(minOf(limit, recommendations.size + similar.size))

            fun consider(candidate: MediaItem) {
                if (result.size >= limit) return
                if (excludeTmdbId != null && candidate.tmdbId == excludeTmdbId) return
                if (!excludeItemId.isNullOrBlank() && candidate.id == excludeItemId) return
                if (!excludeImdbId.isNullOrBlank() && candidate.imdbId == excludeImdbId) return
                val candTmdb = candidate.tmdbId
                if (candTmdb != null && !seenTmdbIds.add(candTmdb)) return
                val compositeKey = "${candidate.type}_${candidate.id}"
                if (!seenIds.add(compositeKey)) return
                result.add(candidate)
            }

            recommendations.forEach(::consider)
            similar.forEach(::consider)
            return result
        }

        private val EMPTY_CAST_CREDITS = TmdbCastCredits(emptyList(), emptyMap(), emptyMap())

        internal fun extractTmdbId(item: MediaItem): Int? {
            item.tmdbId?.let { return it }
            if (item.id.startsWith("tmdb:", ignoreCase = true)) {
                return item.id.substringAfterLast(':').toIntOrNull()
            }
            return null
        }

        internal fun parseCastCredits(castArray: JsonArray?, limit: Int = 12): TmdbCastCredits {
            if (castArray == null || castArray.isEmpty()) return EMPTY_CAST_CREDITS
            val entries = castArray.take(limit).mapNotNull { it.asJsonObjectOrNull() }
            val names = ArrayList<String>(entries.size)
            val personIds = LinkedHashMap<String, Int>(entries.size)
            val photoUrls = LinkedHashMap<String, String>(entries.size)
            for (entry in entries) {
                val name = entry.strOrNull("name")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                names.add(name)
                entry.intOrNull("id")?.let { id -> personIds.putIfAbsent(name, id) }
                val profilePath = entry.strOrNull("profile_path")?.trim()?.takeIf { it.isNotEmpty() }
                if (profilePath != null) {
                    val url = if (profilePath.startsWith("http://") || profilePath.startsWith("https://")) {
                        profilePath
                    } else {
                        val normalizedPath = if (profilePath.startsWith("/")) profilePath else "/$profilePath"
                        "$IMG_PROFILE$normalizedPath"
                    }
                    photoUrls.putIfAbsent(name, url)
                }
            }
            return TmdbCastCredits(names = names, personIds = personIds, photoUrls = photoUrls)
        }

        internal fun mergeCastCredits(detail: MediaDetail, credits: TmdbCastCredits): MediaDetail {
            if (credits.names.isEmpty()) return detail
            if (detail.cast.isEmpty()) {
                val topNames = credits.names.take(12)
                val nameSet = topNames.toSet()
                return detail.copy(
                    cast = topNames,
                    castPersonIds = credits.personIds.filterKeys { it in nameSet },
                    castPhotoUrls = credits.photoUrls.filterKeys { it in nameSet }
                )
            }
            val photoByNorm = LinkedHashMap<String, String>(credits.photoUrls.size)
            for ((name, url) in credits.photoUrls) {
                photoByNorm.putIfAbsent(name.trim().lowercase(Locale.ROOT), url)
            }
            val idByNorm = LinkedHashMap<String, Int>(credits.personIds.size)
            for ((name, id) in credits.personIds) {
                idByNorm.putIfAbsent(name.trim().lowercase(Locale.ROOT), id)
            }
            val mergedPhotos = LinkedHashMap(detail.castPhotoUrls)
            val mergedIds = LinkedHashMap(detail.castPersonIds)
            var changed = false
            for (actor in detail.cast) {
                val norm = actor.trim().lowercase(Locale.ROOT)
                if (norm.isEmpty()) continue
                if (actor !in mergedPhotos) {
                    photoByNorm[norm]?.let { url ->
                        mergedPhotos[actor] = url
                        changed = true
                    }
                }
                if (actor !in mergedIds) {
                    idByNorm[norm]?.let { id ->
                        mergedIds[actor] = id
                        changed = true
                    }
                }
            }
            return if (changed) {
                detail.copy(castPersonIds = mergedIds, castPhotoUrls = mergedPhotos)
            } else {
                detail
            }
        }

        private val TMDB_GENRE_NAMES = mapOf(
            12 to "Adventure",
            14 to "Fantasy",
            16 to "Animation",
            18 to "Drama",
            27 to "Horror",
            28 to "Action",
            35 to "Comedy",
            36 to "History",
            37 to "Western",
            53 to "Thriller",
            80 to "Crime",
            99 to "Documentary",
            878 to "Science Fiction",
            9648 to "Mystery",
            10402 to "Music",
            10749 to "Romance",
            10751 to "Family",
            10752 to "War",
            10759 to "Action & Adventure",
            10762 to "Kids",
            10765 to "Sci-Fi & Fantasy"
        )
    }
}
