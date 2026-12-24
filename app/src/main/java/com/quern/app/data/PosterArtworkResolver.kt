package com.quern.app.data

import com.quern.app.domain.model.CardShapePreset
import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.MediaItem
import java.net.URI
import java.util.Locale

/**
 * Normalizes artwork URLs, resolves trustworthy same-title poster fallbacks across catalogs/search,
 * and produces ordered image-load candidate lists for poster and Continue Watching cards.
 */
object PosterArtworkResolver {
    private val sentinelValues = setOf("null", "none", "n/a", "na", "undefined", "false")
    private val imdbIdPattern = Regex("""\b(tt\d{5,12})\b""", RegexOption.IGNORE_CASE)
    private val tmdbIdPattern = Regex("""^tmdb:(?:movie|series|tv):(\d+)$""", RegexOption.IGNORE_CASE)
    private val yearPattern = Regex("""\b((?:19|20)\d{2})\b""")
    private val titleCleanupPattern = Regex("""[^\p{L}\p{N}]+""")

    /**
     * Validates and normalizes an artwork URL to an absolute `http://` or `https://` URL.
     * Expands protocol-relative URLs (`//host/path`) and root-relative URLs (`/path`) against [baseUrl].
     * Returns null for blank strings, sentinel literals, non-HTTP schemes, or malformed URLs.
     */
    fun normalizeImageUrl(rawUrl: String?, baseUrl: String? = null): String? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed.lowercase(Locale.US) in sentinelValues) return null

        val expanded = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> resolveRelativeAgainstBase(trimmed, baseUrl) ?: return null
            else -> trimmed
        }

        val parsed = runCatching { URI(expanded) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase(Locale.US) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = parsed.host?.takeIf { it.isNotBlank() } ?: return null
        if (host.any { it.isWhitespace() }) return null
        return expanded
    }

    private fun resolveRelativeAgainstBase(relativePath: String, baseUrl: String?): String? {
        val cleanBase = baseUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val baseUri = runCatching { URI(cleanBase) }.getOrNull() ?: return null
        val scheme = baseUri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = baseUri.host?.takeIf { it.isNotBlank() } ?: return null
        val portPart = if (baseUri.port > 0) ":${baseUri.port}" else ""
        return "$scheme://$host$portPart$relativePath"
    }

    data class IndexedPoster(
        val url: String,
        val imdbId: String?,
        val tmdbId: Int?
    )

    /**
     * Builds an index of unambiguous same-title identity keys to trustworthy normalized posters.
     * Keys are scoped by [MediaItem.type] and use IMDb ID, TMDB ID, or normalized title + 4-digit year.
     * Each entry retains its IMDb/TMDB IDs so conflicting IDs never borrow artwork from the wrong title.
     */
    fun buildTrustworthyPosterIndex(items: Iterable<MediaItem>): Map<String, List<IndexedPoster>> {
        val index = LinkedHashMap<String, MutableList<IndexedPoster>>()
        for (item in items) {
            val poster = normalizeImageUrl(item.posterUrl, item.sourceId) ?: continue
            val entry = IndexedPoster(
                url = poster,
                imdbId = extractImdbId(item.imdbId) ?: extractImdbId(item.id),
                tmdbId = extractTmdbId(item)
            )
            for (key in identityKeysFor(item)) {
                val bucket = index.getOrPut(key) { ArrayList(2) }
                if (bucket.none { it.url == entry.url && it.imdbId == entry.imdbId && it.tmdbId == entry.tmdbId }) {
                    bucket += entry
                }
            }
        }
        return index
    }

    /**
     * Finds a trustworthy fallback poster URL for the same title from [posterIndex].
     * Rejects any candidate whose IMDb or TMDB ID conflicts with [item].
     * When [excludeUrl] is provided (e.g. the item's own primary poster URL), returns a different URL
     * so Coil error-fallback can retry an alternate trustworthy source for the same title.
     */
    fun findFallbackPosterUrl(
        item: MediaItem,
        posterIndex: Map<String, List<IndexedPoster>>,
        excludeUrl: String? = null
    ): String? = findFallbackPosterUrl(item, listOf(posterIndex), excludeUrl)

    /** The same lookup over several indexes without merging them; earlier indexes win. */
    fun findFallbackPosterUrl(
        item: MediaItem,
        posterIndexes: List<Map<String, List<IndexedPoster>>>,
        excludeUrl: String? = null
    ): String? {
        if (posterIndexes.all { it.isEmpty() }) return null
        return findPosterUrl(identityOf(item), posterIndexes, normalizeImageUrl(excludeUrl, item.sourceId))
    }

    /** What a poster lookup needs from an item, so repeated lookups don't parse it again. */
    internal class Identity(val keys: List<String>, val imdbId: String?, val tmdbId: Int?)

    internal fun identityOf(item: MediaItem): Identity = Identity(
        keys = identityKeysFor(item),
        imdbId = extractImdbId(item.imdbId) ?: extractImdbId(item.id),
        tmdbId = extractTmdbId(item)
    )

    internal fun findPosterUrl(
        identity: Identity,
        posterIndexes: List<Map<String, List<IndexedPoster>>>,
        excludeUrl: String? = null
    ): String? {
        for (key in identity.keys) {
            for (posterIndex in posterIndexes) {
                val candidates = posterIndex[key] ?: continue
                for (candidate in candidates) {
                    if (identity.imdbId != null && candidate.imdbId != null && identity.imdbId != candidate.imdbId) continue
                    if (identity.tmdbId != null && candidate.tmdbId != null && identity.tmdbId != candidate.tmdbId) continue
                    if (excludeUrl == null || candidate.url != excludeUrl) {
                        return candidate.url
                    }
                }
            }
        }
        return null
    }

    /**
     * Normalizes artwork URLs across [items] and fills missing/invalid posters from any trustworthy
     * same-title item in the same collection.
     */
    fun enrichMediaItems(items: List<MediaItem>): List<MediaItem> {
        if (items.isEmpty()) return items
        val index = buildTrustworthyPosterIndex(items)
        return items.map { enrichSingleItem(it, index) }
    }

    private fun enrichSingleItem(item: MediaItem, index: Map<String, List<IndexedPoster>>): MediaItem {
        val cleanPoster = normalizeImageUrl(item.posterUrl, item.sourceId)
        val cleanBackdrop = normalizeImageUrl(item.backdropUrl, item.sourceId)
        val resolvedPoster = cleanPoster ?: findFallbackPosterUrl(item, index)
        val resolvedBackdrop = cleanBackdrop ?: resolvedPoster
        return if (resolvedPoster == item.posterUrl && resolvedBackdrop == item.backdropUrl) {
            item
        } else {
            item.copy(
                posterUrl = resolvedPoster,
                backdropUrl = resolvedBackdrop
            )
        }
    }

    /**
     * Produces the ordered, deduplicated list of valid image URLs to try for a poster card.
     * On Coil load error, the card advances to the next candidate; when exhausted, it shows the placeholder.
     */
    fun resolveCardImageCandidates(
        posterUrl: String?,
        backdropUrl: String?,
        cardShape: CardShapePreset,
        fallbackPosterUrl: String? = null,
        baseUrl: String? = null
    ): List<String> {
        val poster = normalizeImageUrl(posterUrl, baseUrl)
        val fallback = normalizeImageUrl(fallbackPosterUrl)
        val backdrop = normalizeImageUrl(backdropUrl, baseUrl)
        val ordered = if (cardShape == CardShapePreset.LANDSCAPE) {
            listOfNotNull(backdrop, poster, fallback)
        } else {
            listOfNotNull(poster, fallback, backdrop)
        }
        return ordered.distinct()
    }

    /**
     * Produces the ordered, deduplicated list of valid image URLs for a Continue Watching card.
     */
    fun resolveContinueWatchingImageCandidates(
        backdropUrl: String?,
        posterUrl: String?,
        catalogFallbackBackdropUrl: String? = null,
        catalogFallbackPosterUrl: String? = null
    ): List<String> = listOfNotNull(
        normalizeImageUrl(backdropUrl),
        normalizeImageUrl(posterUrl),
        normalizeImageUrl(catalogFallbackBackdropUrl),
        normalizeImageUrl(catalogFallbackPosterUrl)
    ).distinct()

    internal fun identityKeysFor(item: MediaItem): List<String> {
        val typeKey = item.type.stremioValue
        val keys = ArrayList<String>(3)

        val imdb = extractImdbId(item.imdbId) ?: extractImdbId(item.id)
        if (imdb != null) keys += "imdb:$typeKey:$imdb"

        val tmdb = extractTmdbId(item)
        if (tmdb != null) keys += "tmdb:$typeKey:$tmdb"

        val cleanTitle = normalizeTitleForKey(item.title)
        val year = extractYear(item.releaseDate) ?: extractYear(item.year)
        if (cleanTitle.length >= 2 && year != null) {
            keys += "title:$typeKey:$cleanTitle:$year"
        }
        return keys
    }

    private fun extractTmdbId(item: MediaItem): Int? =
        (item.tmdbId ?: tmdbIdPattern.matchEntire(item.id.trim())?.groupValues?.get(1)?.toIntOrNull())
            ?.takeIf { it > 0 }

    private fun extractImdbId(raw: String?): String? =
        raw?.trim()?.let { imdbIdPattern.find(it)?.groupValues?.get(1)?.lowercase(Locale.US) }

    private fun extractYear(raw: String?): String? =
        raw?.trim()?.let { yearPattern.find(it)?.groupValues?.get(1) }

    private fun normalizeTitleForKey(title: String): String =
        titleCleanupPattern.replace(title.lowercase(Locale.US).trim(), " ").trim()
}
