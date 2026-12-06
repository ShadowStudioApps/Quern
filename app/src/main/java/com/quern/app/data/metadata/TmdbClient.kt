package com.quern.app.data.metadata

import com.quern.app.data.PosterArtworkResolver
import com.quern.app.data.arrOrNull
import com.quern.app.data.asJsonObjectOrNull
import com.quern.app.data.doubleOrNull
import com.quern.app.data.intOrNull
import com.quern.app.data.local.CacheLookup
import com.quern.app.data.local.CachedTmdbRef
import com.quern.app.data.local.InMemoryKidsRatingCache
import com.quern.app.data.local.KidsRatingCache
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
    private val ratingLookupTimeoutMs: Long = KIDS_RATING_TIMEOUT_MS,
    private val ratingCache: KidsRatingCache = InMemoryKidsRatingCache()
) {
    private val logoCache = ConcurrentHashMap<String, String>()
    private val debugRatingSources = ConcurrentHashMap<String, String>()

    fun clearKidsRatingCache() {
        ratingCache.clearAll()
        debugRatingSources.clear()
    }

    fun getConfig(): TmdbConfig = configOverride?.invoke() ?: TmdbConfig(
        apiKey = vault?.getString(KEY_API).orEmpty(),
        language = vault?.getString(KEY_LANG, "en-US") ?: "en-US"
    )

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
            runSuspendCatching {
                val req = buildRequest("/find/$id?external_source=imdb_id", cfg.apiKey, cfg.language)
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull() ?: return@use null
                    val key = if (type == MediaType.SERIES) "tv_results" else "movie_results"
                    obj.arrOrNull(key)?.firstOrNull()?.asJsonObjectOrNull()?.intOrNull("id")
                }
            }.getOrNull()
        } ?: run {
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

        logoCache[cacheKey] = found.orEmpty()
        found
    }

    fun saveConfig(config: TmdbConfig) {
        vault?.putString(KEY_API, config.apiKey.trim())
        vault?.putString(KEY_LANG, config.language.ifBlank { "en-US" })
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

    fun plannedHomeRowSpecs(): List<TmdbHomeRowSpec> =
        if (getConfig().isConfigured) TMDB_HOME_ROW_SPECS else emptyList()

    suspend fun fetchHomeCatalogRow(
        spec: TmdbHomeRowSpec,
        isKidsProfile: Boolean = false
    ): CatalogRow? = withContext(Dispatchers.IO) {
        val cfg = getConfig()
        if (!cfg.isConfigured) return@withContext null
        val rawItems = fetchList(spec.path, spec.mediaType, cfg)
        if (rawItems.isEmpty()) return@withContext null
        val effectiveItems = if (!isKidsProfile) {
            rawItems
        } else {
            enrichMissingAgeRatingsForKids(rawItems, maxLookups = 0, allowNetwork = false)
        }
        effectiveItems.takeIf { it.isNotEmpty() }?.let { items ->
            CatalogRow(spec.key, spec.fullRowTitle, SourceOrigin.TMDB, items)
        }
    }

    suspend fun getHomeCatalogRows(): List<CatalogRow> = withContext(Dispatchers.IO) {
        val cfg = getConfig()
        if (!cfg.isConfigured) return@withContext emptyList()
        TMDB_HOME_ROW_SPECS.mapNotNull { spec ->
            fetchList(spec.path, spec.mediaType, cfg).takeIf { it.isNotEmpty() }?.let { items ->
                CatalogRow(spec.key, spec.fullRowTitle, SourceOrigin.TMDB, items)
            }
        }
    }

    /**
     * Resolves a TMDB ID and media type for an IMDb-only item via `/find/{imdb_id}?external_source=imdb_id`.
     * Enforces [ratingLookupTimeoutMs] on the OkHttp [Call] and caches both hits and definitive misses.
     */
    suspend fun findTmdbIdByImdb(
        imdbId: String,
        preferredType: MediaType,
        onNetworkLookupConsumed: (() -> Unit)? = null
    ): CachedTmdbRef? = withContext(Dispatchers.IO) {
        val cleanImdb = extractImdbId(imdbId) ?: return@withContext null
        ratingCache.ensureLoaded()
        when (val cached = ratingCache.lookupImdbToTmdb(cleanImdb)) {
            is CacheLookup.Hit -> return@withContext cached.value
            CacheLookup.Miss -> Unit
        }
        val cfg = getConfig()
        if (!cfg.isConfigured) return@withContext null
        onNetworkLookupConsumed?.invoke()

        val encodedImdb = URLEncoder.encode(cleanImdb, "UTF-8")
        val req = buildRequest("/find/$encodedImdb?external_source=imdb_id", cfg.apiKey, cfg.language)
        val call = httpClient.newCall(req)
        call.timeout().timeout(ratingLookupTimeoutMs, TimeUnit.MILLISECONDS)

        val outcome = runSuspendCatching {
            suspendCancellableCoroutine<Pair<CachedTmdbRef?, Boolean>> { cont ->
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resume(null to false)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val result = response.use { resp ->
                            if (!resp.isSuccessful) {
                                null to false
                            } else {
                                val obj = runCatching {
                                    json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull()
                                }.getOrNull()
                                if (obj == null) {
                                    null to false
                                } else {
                                    val movieId = obj.arrOrNull("movie_results")
                                        ?.firstOrNull()?.asJsonObjectOrNull()?.intOrNull("id")
                                        ?.takeIf { it > 0 }
                                    val tvId = obj.arrOrNull("tv_results")
                                        ?.firstOrNull()?.asJsonObjectOrNull()?.intOrNull("id")
                                        ?.takeIf { it > 0 }
                                    val ref = if (preferredType == MediaType.SERIES) {
                                        tvId?.let { CachedTmdbRef(MediaType.SERIES, it) }
                                            ?: movieId?.let { CachedTmdbRef(MediaType.MOVIE, it) }
                                    } else {
                                        movieId?.let { CachedTmdbRef(MediaType.MOVIE, it) }
                                            ?: tvId?.let { CachedTmdbRef(MediaType.SERIES, it) }
                                    }
                                    ref to true
                                }
                            }
                        }
                        if (cont.isActive) cont.resume(result)
                    }
                })
            }
        }.getOrNull() ?: (null to false)

        val (resolved, cacheable) = outcome
        if (cacheable) {
            ratingCache.putImdbToTmdb(cleanImdb, resolved)
        }
        resolved
    }

    /**
     * Resolves a title's age certification from TMDB's `/movie/{id}/release_dates` or
     * `/tv/{id}/content_ratings` endpoint. Enforces [ratingLookupTimeoutMs] directly on the
     * OkHttp [Call] and cancels the underlying call when the coroutine is cancelled.
     * Definitive HTTP 200 responses (including "no rating") are persisted in [ratingCache];
     * transient errors/timeouts are not cached.
     */
    suspend fun fetchAgeRating(
        tmdbId: Int,
        type: MediaType,
        onNetworkLookupConsumed: (() -> Unit)? = null
    ): String? = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext null
        ratingCache.ensureLoaded()
        when (val cached = ratingCache.lookupRating(type, tmdbId)) {
            is CacheLookup.Hit -> return@withContext cached.value
            CacheLookup.Miss -> Unit
        }
        val cfg = getConfig()
        if (!cfg.isConfigured) return@withContext null
        onNetworkLookupConsumed?.invoke()

        val path = if (type == MediaType.SERIES) {
            "/tv/$tmdbId/content_ratings"
        } else {
            "/movie/$tmdbId/release_dates"
        }
        val req = buildRequest(path, cfg.apiKey, cfg.language)
        val call = httpClient.newCall(req)
        call.timeout().timeout(ratingLookupTimeoutMs, TimeUnit.MILLISECONDS)

        val outcome = runSuspendCatching {
            suspendCancellableCoroutine<Pair<String?, Boolean>> { cont ->
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resume(null to false)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val result = response.use { resp ->
                            if (!resp.isSuccessful) {
                                null to false
                            } else {
                                val obj = runCatching {
                                    json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull()
                                }.getOrNull()
                                if (obj == null) {
                                    null to false
                                } else {
                                    val (cert, source) = if (type == MediaType.SERIES) {
                                        extractTvContentRatingFromResultsWithSource(obj.arrOrNull("results"))
                                    } else {
                                        extractMovieCertificationFromResultsWithSource(obj.arrOrNull("results"))
                                    }
                                    if (com.quern.app.BuildConfig.DEBUG) {
                                        debugRatingSources["${type.stremioValue}:$tmdbId"] = source
                                    }
                                    cert to true
                                }
                            }
                        }
                        if (cont.isActive) cont.resume(result)
                    }
                })
            }
        }.getOrNull() ?: (null to false)

        val (resolved, cacheable) = outcome
        if (cacheable) {
            ratingCache.putRating(type, tmdbId, resolved)
        }
        resolved
    }

    /**
     * Unified Kids age-rating resolver for Home, Search, Actor Credits, and Released Today.
     * - Applies persisted cache immediately (even when [allowNetwork] is false or Safe Mode is active).
     * - When [allowNetwork] is true, resolves missing ratings for both TMDB-ID items and IMDb-only
     *   items (via `/find/{imdb_id}` -> certification) with bounded concurrency (6) and [maxLookups] budget.
     * - Never called for standard profiles.
     */
    suspend fun enrichMissingAgeRatingsForKids(
        items: List<MediaItem>,
        maxLookups: Int = MAX_KIDS_SEARCH_LOOKUPS,
        allowNetwork: Boolean = true,
        onNetworkLookupConsumed: (() -> Unit)? = null
    ): List<MediaItem> = coroutineScope {
        if (items.isEmpty()) return@coroutineScope items
        ratingCache.ensureLoaded()

        // Step 1: Apply persisted local cache immediately (0 network calls).
        val cacheApplied = items.map { item -> applyCachedRating(item) }
        if (!allowNetwork || !getConfig().isConfigured || maxLookups <= 0) {
            return@coroutineScope cacheApplied
        }

        // Step 2: Collect distinct uncached candidates needing network lookups.
        val remainingBudget = java.util.concurrent.atomic.AtomicInteger(maxLookups)
        val directCandidates = LinkedHashSet<Pair<MediaType, Int>>()
        val imdbCandidates = LinkedHashSet<Pair<MediaType, String>>()

        for (item in cacheApplied) {
            if (!item.ageRating.isNullOrBlank()) continue
            val tmdbId = item.tmdbId?.takeIf { it > 0 }
            if (tmdbId != null) {
                if (ratingCache.lookupRating(item.type, tmdbId) is CacheLookup.Miss) {
                    directCandidates += item.type to tmdbId
                }
            } else {
                val imdbId = extractImdbId(item.imdbId, item.id) ?: continue
                when (val mapped = ratingCache.lookupImdbToTmdb(imdbId)) {
                    is CacheLookup.Miss -> imdbCandidates += item.type to imdbId
                    is CacheLookup.Hit -> {
                        val ref = mapped.value
                        if (ref != null && ratingCache.lookupRating(ref.type, ref.tmdbId) is CacheLookup.Miss) {
                            directCandidates += ref.type to ref.tmdbId
                        }
                    }
                }
            }
        }
        if (directCandidates.isEmpty() && imdbCandidates.isEmpty()) {
            return@coroutineScope cacheApplied
        }

        val semaphore = Semaphore(KIDS_RATING_CONCURRENCY)
        fun tryConsumeBudget(): Boolean {
            while (true) {
                val cur = remainingBudget.get()
                if (cur <= 0) return false
                if (remainingBudget.compareAndSet(cur, cur - 1)) {
                    onNetworkLookupConsumed?.invoke()
                    return true
                }
            }
        }

        val directJobs = directCandidates.map { (type, tmdbId) ->
            async {
                semaphore.withPermit {
                    if (ratingCache.lookupRating(type, tmdbId) is CacheLookup.Miss && tryConsumeBudget()) {
                        withTimeoutOrNull(ratingLookupTimeoutMs) {
                            fetchAgeRating(tmdbId, type)
                        }
                    }
                }
            }
        }

        val imdbJobs = imdbCandidates.map { (preferredType, imdbId) ->
            async {
                semaphore.withPermit {
                    val ref = when (val cached = ratingCache.lookupImdbToTmdb(imdbId)) {
                        is CacheLookup.Hit -> cached.value
                        CacheLookup.Miss -> {
                            if (!tryConsumeBudget()) return@withPermit
                            withTimeoutOrNull(ratingLookupTimeoutMs) {
                                findTmdbIdByImdb(imdbId, preferredType)
                            }
                        }
                    } ?: return@withPermit
                    if (ratingCache.lookupRating(ref.type, ref.tmdbId) is CacheLookup.Miss && tryConsumeBudget()) {
                        withTimeoutOrNull(ratingLookupTimeoutMs) {
                            fetchAgeRating(ref.tmdbId, ref.type)
                        }
                    }
                }
            }
        }

        (directJobs + imdbJobs).awaitAll()
        ratingCache.flush()
        cacheApplied.map { item -> applyCachedRating(item) }
    }

    private fun applyCachedRating(item: MediaItem): MediaItem {
        if (!item.ageRating.isNullOrBlank()) return item
        val directId = item.tmdbId?.takeIf { it > 0 }
        if (directId != null) {
            val hit = ratingCache.lookupRating(item.type, directId) as? CacheLookup.Hit
            val rating = hit?.value?.takeIf { it.isNotBlank() }
            return if (rating != null) item.copy(ageRating = rating) else item
        }
        val imdbId = extractImdbId(item.imdbId, item.id) ?: return item
        val refHit = ratingCache.lookupImdbToTmdb(imdbId) as? CacheLookup.Hit ?: return item
        val ref = refHit.value ?: return item
        val ratingHit = ratingCache.lookupRating(ref.type, ref.tmdbId) as? CacheLookup.Hit
        val rating = ratingHit?.value?.takeIf { it.isNotBlank() }
        return if (rating != null) {
            item.copy(ageRating = rating, tmdbId = ref.tmdbId)
        } else {
            item.copy(tmdbId = ref.tmdbId)
        }
    }

    private fun extractImdbId(vararg candidates: String?): String? {
        for (raw in candidates) {
            val clean = raw?.trim()?.substringBefore(":")?.lowercase(Locale.US) ?: continue
            if (IMDB_ID_REGEX.matches(clean)) return clean
        }
        return null
    }

    suspend fun searchForProfile(query: String, isKidsProfile: Boolean): List<MediaItem> {
        val raw = search(query)
        if (!isKidsProfile) return raw
        val enriched = enrichMissingAgeRatingsForKids(raw, maxLookups = MAX_KIDS_SEARCH_LOOKUPS)
        return com.quern.app.data.DiscoveryAndLanguageHelper.filterForKids(enriched, isKidsProfile = true)
    }

    suspend fun personTitlesForProfile(
        name: String,
        personId: Int?,
        isKidsProfile: Boolean
    ): Pair<String, List<MediaItem>>? {
        val person = personTitles(name, personId) ?: return null
        if (!isKidsProfile) return person
        val enriched = enrichMissingAgeRatingsForKids(person.second, maxLookups = MAX_KIDS_SEARCH_LOOKUPS)
        val filtered = com.quern.app.data.DiscoveryAndLanguageHelper.filterForKids(enriched, isKidsProfile = true)
        return person.first to filtered
    }

    suspend fun search(query: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val cfg = getConfig()
        if (!cfg.isConfigured || query.isBlank()) return@withContext emptyList()
        val encoded = URLEncoder.encode(query, "UTF-8")
        runSuspendCatching {
            val req = buildRequest("/search/multi?query=$encoded&include_adult=false", cfg.apiKey, cfg.language)
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val results = json.parseToJsonElement(resp.body?.string().orEmpty())
                    .asJsonObjectOrNull()?.arrOrNull("results") ?: return@withContext emptyList()
                results.mapNotNull { elem ->
                    val obj = elem as? JsonObject ?: return@mapNotNull null
                    val mediaTypeRaw = obj.strOrNull("media_type")
                    val type = when (mediaTypeRaw) {
                        "movie" -> MediaType.MOVIE
                        "tv" -> MediaType.SERIES
                        else -> return@mapNotNull null
                    }
                    parseTmdbItem(obj, type)
                }
            }
        }.getOrDefault(emptyList())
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

    suspend fun getDetail(tmdbId: Int, type: MediaType): MediaDetail? = withContext(Dispatchers.IO) {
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
            val cast = obj.objOrNull("credits")?.arrOrNull("cast").orEmpty()
                .take(10).mapNotNull { it.asJsonObjectOrNull() }

            val episodes = if (type == MediaType.SERIES) {
                val seasonsCount = obj.intOrNull("number_of_seasons") ?: 0
                val epList = mutableListOf<Episode>()
                for (seasonNum in 1..minOf(seasonsCount, 15)) {
                    epList += fetchSeasonEpisodes(tmdbId, seasonNum, imdbId, cfg)
                }
                epList
            } else {
                emptyList()
            }

            MediaDetail(
                item = baseItem,
                runtime = runtime,
                cast = cast.mapNotNull { it.strOrNull("name") },
                castPersonIds = cast.mapNotNull {
                    val name = it.strOrNull("name") ?: return@mapNotNull null
                    val id = it.intOrNull("id") ?: return@mapNotNull null
                    name to id
                }.toMap(),
                episodes = episodes
            )
        }.getOrNull()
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
            extractTvContentRatingFromResults(obj.objOrNull("content_ratings")?.arrOrNull("results"))
        } else {
            extractMovieCertificationFromResults(obj.objOrNull("release_dates")?.arrOrNull("results"))
        }
    }

    internal fun debugRatingSourceFor(item: MediaItem, hadInitialRating: Boolean): String {
        if (hadInitialRating) return "item"
        val directId = item.tmdbId?.takeIf { it > 0 }
        if (directId != null) {
            debugRatingSources["${item.type.stremioValue}:$directId"]?.let { return it }
        } else {
            val imdbId = extractImdbId(item.imdbId, item.id)
            if (imdbId != null) {
                val cachedRef = (ratingCache.lookupImdbToTmdb(imdbId) as? CacheLookup.Hit)?.value
                if (cachedRef != null) {
                    debugRatingSources["${cachedRef.type.stremioValue}:${cachedRef.tmdbId}"]?.let { return it }
                }
            }
        }
        return if (item.ageRating.isNullOrBlank()) "none" else "strictest-country"
    }

    internal fun extractTvContentRatingFromResults(results: JsonArray?): String? =
        extractTvContentRatingFromResultsWithSource(results).first

    internal fun extractMovieCertificationFromResults(results: JsonArray?): String? =
        extractMovieCertificationFromResultsWithSource(results).first

    private fun extractTvContentRatingFromResultsWithSource(results: JsonArray?): Pair<String?, String> {
        val entries = results?.mapNotNull { it.asJsonObjectOrNull() }.orEmpty()
        val usRating = entries
            .firstOrNull { it.strOrNull("iso_3166_1").equals("US", ignoreCase = true) }
            ?.strOrNull("rating")?.trim()?.takeIf { it.isNotEmpty() }
        if (usRating != null) return usRating to "US"

        val nonBlankRatings = entries
            .mapNotNull { it.strOrNull("rating")?.trim()?.takeIf { r -> r.isNotEmpty() } }
        val strictest = pickStrictestRating(nonBlankRatings)
        return strictest to if (strictest != null) "strictest-country" else "none"
    }

    private fun extractMovieCertificationFromResultsWithSource(results: JsonArray?): Pair<String?, String> {
        val countries = results?.mapNotNull { it.asJsonObjectOrNull() }.orEmpty()
        val usRating = countries
            .firstOrNull { it.strOrNull("iso_3166_1").equals("US", ignoreCase = true) }
            ?.arrOrNull("release_dates")
            ?.mapNotNull { it.asJsonObjectOrNull()?.strOrNull("certification")?.trim() }
            ?.firstOrNull { it.isNotEmpty() }
        if (usRating != null) return usRating to "US"

        val allNonBlank = countries.flatMap { country ->
            country.arrOrNull("release_dates")
                ?.mapNotNull { it.asJsonObjectOrNull()?.strOrNull("certification")?.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        }
        val strictest = pickStrictestRating(allNonBlank)
        return strictest to if (strictest != null) "strictest-country" else "none"
    }

    private fun pickStrictestRating(ratings: List<String>): String? {
        var firstAllowed: String? = null
        for (rating in ratings) {
            when (com.quern.app.data.DiscoveryAndLanguageHelper.classifyAgeRating(rating)) {
                com.quern.app.data.DiscoveryAndLanguageHelper.AgeRatingClassification.BLOCKED -> return rating
                com.quern.app.data.DiscoveryAndLanguageHelper.AgeRatingClassification.ALLOWED ->
                    if (firstAllowed == null) firstAllowed = rating
                com.quern.app.data.DiscoveryAndLanguageHelper.AgeRatingClassification.UNRATED_OR_UNRECOGNIZED -> Unit
            }
        }
        return firstAllowed
    }

    private fun buildRequest(path: String, apiKey: String, language: String): Request {
        val separator = if ('?' in path) '&' else '?'
        val isBearer = apiKey.length > 45
        val url = if (isBearer) {
            "$BASE_URL$path${separator}language=$language"
        } else {
            "$BASE_URL$path${separator}api_key=$apiKey&language=$language"
        }
        return Request.Builder().url(url).apply {
            if (isBearer) header("Authorization", "Bearer $apiKey")
            header("Accept", "application/json")
        }.build()
    }

    companion object {
        private const val BASE_URL = "https://api.themoviedb.org/3"
        private const val IMG_POSTER = "https://image.tmdb.org/t/p/w500"
        private const val IMG_LOGO = "https://image.tmdb.org/t/p/w500"
        private const val IMG_BACKDROP = "https://image.tmdb.org/t/p/w1280"
        private const val KEY_API = "tmdb_api_key"
        private const val KEY_LANG = "tmdb_lang"
        internal const val MAX_KIDS_SEARCH_LOOKUPS = 40
        internal const val MAX_KIDS_CONTINUE_WATCHING_LOOKUPS = 30
        internal const val MAX_KIDS_HOME_SESSION_LOOKUPS = 400
        private const val KIDS_RATING_CONCURRENCY = 6
        private const val KIDS_RATING_TIMEOUT_MS = 4_000L
        private val IMDB_ID_REGEX = Regex("""^tt\d+$""")
        private const val MAX_CERT_CACHE_SIZE = 300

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
