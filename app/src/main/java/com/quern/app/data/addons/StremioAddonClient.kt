package com.quern.app.data.addons

import com.quern.app.data.PosterArtworkResolver
import com.quern.app.data.SourceOrder
import com.quern.app.data.awaitDiscoverPage
import com.quern.app.data.cancellable
import com.quern.app.data.runSuspendCatching
import com.quern.app.domain.model.AddonManifest
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import com.quern.app.domain.model.StremioCatalogResponse
import com.quern.app.domain.model.StremioMetaResponse
import com.quern.app.domain.model.StremioStreamResponse
import com.quern.app.domain.model.StremioSubtitlesResponse
import com.quern.app.domain.model.SubtitleTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed class CatalogFetchResult {
    data class Success(val items: List<MediaItem>, val rawCount: Int, val lastPage: Boolean = false) : CatalogFetchResult()
    data class Failure(val reason: String) : CatalogFetchResult()
}

/**
 * Implements the open Stremio Addon Protocol v3 (manifest, catalog, meta, stream, subtitles).
 */
// Compiled once: a catalog maps hundreds of items.
private val isoDatePattern = Regex("""\d{4}-\d{2}-\d{2}""")

class StremioAddonClient(
    private val httpClient: OkHttpClient,
    private val json: Json
) {

    fun normalizeManifestUrl(rawUrl: String): Pair<String, String> = normalizeAddonUrl(rawUrl)

    suspend fun fetchManifest(rawUrl: String, timeoutMs: Long? = null): Pair<InstalledAddon, String> = withContext(Dispatchers.IO) {
        val (manifestUrl, baseUrl) = normalizeManifestUrl(rawUrl)
        val req = Request.Builder().url(manifestUrl).build()
        val call = httpClient.newCall(req)
        if (timeoutMs != null) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        call.execute().use { resp ->
            if (!resp.isSuccessful) error("Failed to fetch addon manifest (HTTP ${resp.code})")
            val body = resp.body?.string().orEmpty()
            val manifest = json.decodeFromString<AddonManifest>(body)
            val installed = InstalledAddon(
                manifestUrl = manifestUrl,
                baseUrl = baseUrl,
                manifest = manifest,
                enabled = true
            )
            installed to body
        }
    }

    suspend fun fetchCatalog(
        addon: InstalledAddon,
        type: String,
        catalogId: String,
        search: String? = null,
        genre: String? = null,
        skip: Int? = null,
        extraParams: Map<String, String> = emptyMap()
    ): List<MediaItem> = when (
        val res = fetchCatalogResult(
            addon = addon,
            type = type,
            catalogId = catalogId,
            search = search,
            genre = genre,
            skip = skip,
            extraParams = extraParams
        )
    ) {
        is CatalogFetchResult.Success -> res.items
        is CatalogFetchResult.Failure -> emptyList()
    }

    /**
     * Fetches a Stremio catalog page while distinguishing failures from empty/end-of-list responses
     * and reporting the raw item count before deduplication (for accurate `skip` paging).
     */
    suspend fun fetchCatalogResult(
        addon: InstalledAddon,
        type: String,
        catalogId: String,
        search: String? = null,
        genre: String? = null,
        skip: Int? = null,
        extraParams: Map<String, String> = emptyMap(),
        discover: Boolean = false,
        useKnownIds: Boolean = false
    ): CatalogFetchResult = withContext(Dispatchers.IO) {
        fun encodeSegmentPart(raw: String): String =
            URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

        val extras = buildList {
            if (!search.isNullOrBlank()) add("search=${encodeSegmentPart(search)}")
            if (!genre.isNullOrBlank() && "genre" !in extraParams) add("genre=${encodeSegmentPart(genre)}")
            extraParams.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) {
                    add("${encodeSegmentPart(k)}=${encodeSegmentPart(v)}")
                }
            }
            if (skip != null && skip > 0) add("skip=$skip")
        }
        val extraSegment = if (extras.isEmpty()) "" else "/${extras.joinToString("&")}"
        val encodedCatalog = encodeSegmentPart(catalogId)
        val url = "${addon.baseUrl}/catalog/$type/$encodedCatalog$extraSegment.json"

        runSuspendCatching {
            val call = httpClient.newCall(Request.Builder().url(url).build())
            val body = if (discover || !search.isNullOrBlank()) call.awaitDiscoverPage() else {
                val (code, text) = call.cancellable {
                    execute().use { resp ->
                        resp.code to if (resp.isSuccessful) resp.body?.string() else null
                    }
                }
                if (code !in 200..299) return@withContext CatalogFetchResult.Failure("HTTP $code")
                text
            }
            if (body == null) return@withContext CatalogFetchResult.Failure("catalog")
            run {
                val parsed = json.decodeFromString<StremioCatalogResponse>(body)
                val rawCount = parsed.metas.size
                val items = parsed.metas.distinctBy { "${it.type}_${it.id}" }.map { dto ->
                    val normalizedPoster = PosterArtworkResolver.normalizeImageUrl(dto.poster, addon.baseUrl)
                    val normalizedBackdrop = PosterArtworkResolver.normalizeImageUrl(dto.background, addon.baseUrl)
                    val normalizedLogo = PosterArtworkResolver.normalizeImageUrl(dto.logo, addon.baseUrl)
                    val rawItemType = dto.type.takeIf { it.isNotBlank() } ?: type
                    MediaItem(
                        id = dto.id,
                        title = dto.name,
                        type = MediaType.fromStremio(rawItemType),
                        posterUrl = normalizedPoster,
                        backdropUrl = normalizedBackdrop ?: normalizedPoster,
                        logoUrl = normalizedLogo,
                        overview = dto.description,
                        year = dto.releaseInfo,
                        releaseDate = isoDatePattern.find(dto.released ?: dto.releaseInfo.orEmpty())?.value,
                        runtime = dto.runtime?.takeIf { it.isNotBlank() },
                        rating = dto.imdbRating,
                        ageRating = (dto.certification ?: dto.ageRating ?: dto.contentRating)?.trim()?.takeIf { it.isNotEmpty() },
                        imdbId = dto.id.takeIf { it.startsWith("tt") }
                            ?: if (useKnownIds) (dto.imdb_id as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.startsWith("tt") } else null,
                        tmdbId = if (useKnownIds) (dto.tmdb_id as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() else null,
                        origin = SourceOrigin.ADDON,
                        sourceId = addon.baseUrl,
                        genres = dto.genres,
                        rawType = rawItemType
                    )
                }
                CatalogFetchResult.Success(items = items, rawCount = rawCount)
            }
        }.getOrElse { err ->
            CatalogFetchResult.Failure(err.message ?: err.javaClass.simpleName)
        }
    }

    suspend fun fetchMeta(
        addon: InstalledAddon,
        type: MediaType,
        id: String,
        rawType: String? = null,
        timeoutMs: Long? = null
    ): MediaDetail? =
        withContext(Dispatchers.IO) {
            val stremioType = rawType?.takeIf { it.isNotBlank() } ?: type.stremioValue
            if (!addon.manifest.supportsResource("meta", stremioType, id)) return@withContext null
            val encodedId = URLEncoder.encode(id, "UTF-8")
            val url = "${addon.baseUrl}/meta/$stremioType/$encodedId.json"
            runSuspendCatching {
                val call = httpClient.newCall(Request.Builder().url(url).build())
                // A coroutine timeout cannot interrupt execute(); only the call's own deadline can.
                if (timeoutMs != null) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
                call.execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val parsed = json.decodeFromString<StremioMetaResponse>(resp.body?.string().orEmpty())
                    val meta = parsed.meta ?: return@withContext null
                    val normalizedPoster = PosterArtworkResolver.normalizeImageUrl(meta.poster, addon.baseUrl)
                    val normalizedBackdrop = PosterArtworkResolver.normalizeImageUrl(meta.background, addon.baseUrl)
                    val normalizedLogo = PosterArtworkResolver.normalizeImageUrl(meta.logo, addon.baseUrl)
                    val resolvedRawType = meta.type.takeIf { it.isNotBlank() } ?: stremioType
                    val item = MediaItem(
                        id = meta.id,
                        title = meta.name,
                        type = MediaType.fromStremio(resolvedRawType),
                        posterUrl = normalizedPoster,
                        backdropUrl = normalizedBackdrop ?: normalizedPoster,
                        logoUrl = normalizedLogo,
                        overview = meta.description,
                        year = meta.releaseInfo,
                        runtime = meta.runtime?.takeIf { it.isNotBlank() },
                        rating = meta.imdbRating,
                        ageRating = (meta.certification ?: meta.ageRating ?: meta.contentRating)?.trim()?.takeIf { it.isNotEmpty() },
                        imdbId = meta.id.takeIf { it.startsWith("tt") },
                        origin = SourceOrigin.ADDON,
                        sourceId = addon.baseUrl,
                        genres = meta.genres,
                        rawType = resolvedRawType
                    )
                    val episodes = meta.videos.mapNotNull { vid ->
                        val s = vid.season ?: return@mapNotNull null
                        val e = vid.episode ?: vid.number ?: return@mapNotNull null
                        Episode(
                            id = vid.id,
                            seasonNumber = s,
                            episodeNumber = e,
                            title = vid.title ?: vid.name ?: "Episode $e",
                            overview = vid.overview,
                            thumbnailUrl = vid.thumbnail,
                            airDate = vid.released?.take(10)
                        )
                    }.distinctBy { it.id }
                    MediaDetail(
                        item = item,
                        runtime = meta.runtime,
                        cast = meta.cast,
                        director = meta.director,
                        episodes = episodes
                    )
                }
            }.getOrNull()
        }

    suspend fun fetchStreams(
        addon: InstalledAddon,
        type: MediaType,
        id: String,
        rawType: String? = null
    ): List<StreamSource> =
        withContext(Dispatchers.IO) {
            val stremioType = rawType?.takeIf { it.isNotBlank() } ?: type.stremioValue
            if (!addon.manifest.supportsResource("stream", stremioType, id)) return@withContext emptyList()
            val encodedId = URLEncoder.encode(id, "UTF-8")
            val url = "${addon.baseUrl}/stream/$stremioType/$encodedId.json"
            runSuspendCatching {
                val body = httpClient.newCall(Request.Builder().url(url).build()).cancellable {
                    execute().use { resp -> if (resp.isSuccessful) resp.body?.string().orEmpty() else null }
                }
                body?.let { text ->
                    val parsed = json.decodeFromString<StremioStreamResponse>(text)
                    val installation = SourceOrder.addonKey(addon)
                    parsed.streams.mapIndexedNotNull { idx, dto ->
                        val playableUrl = dto.url?.takeIf { it.isNotBlank() }
                        val hash = dto.infoHash?.takeIf { it.isNotBlank() }
                        if (playableUrl == null && hash == null) return@mapIndexedNotNull null

                        val rawTitle = dto.title ?: dto.description ?: dto.behaviorHints?.filename ?: addon.manifest.name
                        val headerName = dto.name ?: addon.manifest.name
                        val badges = extractQualityBadges("$headerName $rawTitle")
                        val subs = dto.subtitles.mapIndexed { sIdx, sub ->
                            SubtitleTrack(
                                id = sub.id ?: "${addon.manifest.id}_sub_$sIdx",
                                url = sub.url,
                                language = sub.lang,
                                label = sub.lang.uppercase()
                            )
                        }
                        StreamSource(
                            id = "${installation}_${id}_$idx",
                            sourceOrderKey = installation,
                            title = headerName.replace('\n', ' ').trim(),
                            subtitle = rawTitle.trim(),
                            url = playableUrl,
                            infoHash = hash,
                            fileIdx = dto.fileIdx,
                            magnetUri = hash?.let { "magnet:?xt=urn:btih:$it" },
                            headers = dto.behaviorHints?.proxyHeaders?.request.orEmpty(),
                            providerName = addon.manifest.name,
                            origin = SourceOrigin.ADDON,
                            qualityBadges = badges,
                            isCached = playableUrl != null,
                            sizeBytes = dto.behaviorHints?.videoSize,
                            subtitles = subs,
                            addonId = addon.manifest.id,
                            fileName = dto.behaviorHints?.filename,
                            videoHash = dto.behaviorHints?.videoHash,
                            bingeGroup = dto.behaviorHints?.bingeGroup?.trim()?.takeIf { it.isNotEmpty() }
                        )
                    }
                }.orEmpty()
            }.getOrDefault(emptyList())
        }

    suspend fun fetchSubtitles(
        addon: InstalledAddon,
        type: MediaType,
        id: String,
        rawType: String? = null,
        hint: SubtitleFileHint? = null
    ): List<SubtitleTrack> =
        withContext(Dispatchers.IO) {
            val stremioType = rawType?.takeIf { it.isNotBlank() } ?: type.stremioValue
            if (!addon.manifest.supportsResource("subtitles", stremioType, id)) return@withContext emptyList()
            val encodedId = URLEncoder.encode(id, "UTF-8")
            val url = "${addon.baseUrl}/subtitles/$stremioType/$encodedId${hint?.extraSegment().orEmpty()}.json"
            runSuspendCatching {
                val body = httpClient.newCall(Request.Builder().url(url).build()).cancellable {
                    execute().use { resp -> if (resp.isSuccessful) resp.body?.string().orEmpty() else null }
                }
                body?.let { text ->
                    val parsed = json.decodeFromString<StremioSubtitlesResponse>(text)
                    parsed.subtitles.mapIndexed { idx, sub ->
                        SubtitleTrack(
                            id = sub.id ?: "${addon.manifest.id}_extsub_$idx",
                            url = sub.url,
                            language = sub.lang,
                            label = "${sub.lang.uppercase()} • ${addon.manifest.name}"
                        )
                    }
                }.orEmpty()
            }.getOrDefault(emptyList())
        }

    /** Reads what identifies this stream's file, for a subtitles request. */
    suspend fun subtitleFileHint(stream: StreamSource): SubtitleFileHint =
        SubtitleFileMatch.hintFor(httpClient, stream)

    private fun extractQualityBadges(text: String): List<String> {
        val badges = mutableListOf<String>()
        val upper = text.uppercase()
        when {
            "2160P" in upper || "4K" in upper || "UHD" in upper -> badges += "4K"
            "1080P" in upper -> badges += "1080p"
            "720P" in upper -> badges += "720p"
        }
        if ("DV" in upper || "DOLBY VISION" in upper) badges += "Dolby Vision"
        if ("HDR" in upper) badges += "HDR"
        if ("ATMOS" in upper) badges += "Atmos"
        if ("HEVC" in upper || "X265" in upper || "H265" in upper) badges += "HEVC"
        if ("REMUX" in upper) badges += "REMUX"
        return badges.distinct()
    }
}

/** The address an install really fetches: manifest URL to base URL. */
internal fun normalizeAddonUrl(rawUrl: String): Pair<String, String> {
    var cleaned = rawUrl.trim()
    if (cleaned.startsWith("stremio://", ignoreCase = true)) {
        cleaned = "https://" + cleaned.substring("stremio://".length)
    }
    if (!cleaned.startsWith("http://", ignoreCase = true) && !cleaned.startsWith("https://", ignoreCase = true)) {
        cleaned = "https://$cleaned"
    }
    val manifestUrl = if (cleaned.endsWith("/manifest.json", ignoreCase = true)) {
        cleaned
    } else {
        cleaned.trimEnd('/') + "/manifest.json"
    }
    val baseUrl = manifestUrl.removeSuffix("/manifest.json")
    return manifestUrl to baseUrl
}
