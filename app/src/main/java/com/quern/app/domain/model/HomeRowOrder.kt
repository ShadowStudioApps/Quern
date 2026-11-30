package com.quern.app.domain.model

/**
 * Metadata for a single visible row on the Home screen (used by Home loading and
 * Settings > Home & Layout > Home row order).
 */
data class HomeRowDescriptor(
    val key: String,
    val title: String,
    val sourceName: String
) {
    val displayLabel: String
        get() = "$title • $sourceName"
}

data class TmdbHomeRowSpec(
    val key: String,
    val title: String,
    val path: String,
    val mediaType: MediaType
) {
    val sourceName: String get() = "TMDB"
    val fullRowTitle: String get() = "$title • $sourceName"
}

val TMDB_HOME_ROW_SPECS: List<TmdbHomeRowSpec> = listOf(
    TmdbHomeRowSpec(
        key = "tmdb_trending_movies",
        title = "Trending Movies",
        path = "/trending/movie/week",
        mediaType = MediaType.MOVIE
    ),
    TmdbHomeRowSpec(
        key = "tmdb_trending_tv",
        title = "Trending Series",
        path = "/trending/tv/week",
        mediaType = MediaType.SERIES
    ),
    TmdbHomeRowSpec(
        key = "tmdb_top_movies",
        title = "Top Rated Movies",
        path = "/movie/top_rated",
        mediaType = MediaType.MOVIE
    )
)

fun serverHomeRowKey(server: MediaServerConfig): String = when (server.type) {
    MediaServerType.JELLYFIN, MediaServerType.EMBY -> "server_${server.id}_latest"
    MediaServerType.PLEX -> "server_${server.id}_recent"
    MediaServerType.WEBDAV -> "server_${server.id}_files"
}

fun serverHomeRowDescriptor(server: MediaServerConfig): HomeRowDescriptor {
    val rowTitle = when (server.type) {
        MediaServerType.JELLYFIN, MediaServerType.EMBY, MediaServerType.PLEX -> "Recently Added"
        MediaServerType.WEBDAV -> "Cloud Files"
    }
    return HomeRowDescriptor(
        key = serverHomeRowKey(server),
        title = rowTitle,
        sourceName = server.name.ifBlank { server.type.displayName }
    )
}

/**
 * Formats a Stremio catalog's base Home row title (without the addon source name suffix),
 * including the first required-extra option when applicable (`<Catalog> · <option>`).
 */
fun formatCatalogBaseTitle(
    rawName: String,
    type: String,
    optionLabel: String? = null
): String {
    val cleanType = when (type.lowercase()) {
        "movie", "movies" -> "Movies"
        "series", "tv", "show", "shows" -> "Series"
        else -> type.replaceFirstChar { it.uppercase() }
    }
    val normalized = rawName.trim().lowercase()
    val catalogTitle = when {
        normalized == "top" || normalized == "popular" -> "Popular $cleanType"
        normalized == "featured" -> "Featured $cleanType"
        normalized == "imdbrating" || normalized.contains("rating") -> "Top Rated $cleanType"
        normalized == "new" || normalized == "year" -> "New $cleanType"
        normalized.contains("movie") || normalized.contains("series") -> rawName.trim()
        else -> "${rawName.trim().replaceFirstChar { it.uppercase() }} $cleanType"
    }
    return if (!optionLabel.isNullOrBlank()) {
        "$catalogTitle · $optionLabel"
    } else {
        catalogTitle
    }
}

/**
 * Orders [defaultItems] according to [homeRowOrder]:
 * 1. Keys listed in [homeRowOrder] appear first in that order (skipping missing/hidden keys).
 * 2. Every remaining item not in [homeRowOrder] appends after them in [defaultItems] order.
 * Empty [homeRowOrder] returns [defaultItems] unchanged.
 */
fun <T> applyHomeRowOrder(
    defaultItems: List<T>,
    homeRowOrder: List<String>,
    keyOf: (T) -> String
): List<T> {
    if (homeRowOrder.isEmpty() || defaultItems.size <= 1) return defaultItems
    val byKey = LinkedHashMap<String, T>(defaultItems.size)
    for (item in defaultItems) {
        byKey.putIfAbsent(keyOf(item), item)
    }
    val ordered = ArrayList<T>(defaultItems.size)
    val placed = HashSet<String>(defaultItems.size)
    for (key in homeRowOrder) {
        val item = byKey[key] ?: continue
        if (placed.add(key)) {
            ordered += item
        }
    }
    for (item in defaultItems) {
        if (placed.add(keyOf(item))) {
            ordered += item
        }
    }
    return ordered
}

/**
 * Builds the default ordered list of every visible Home row across enabled media servers,
 * configured TMDB lists, and enabled addon catalogs (excluding [hiddenCatalogKeys]).
 * Matches [com.quern.app.data.QuernRepository.loadHomeCatalogsProgressive].
 */
fun buildDefaultHomeRowDescriptors(
    addons: List<InstalledAddon>,
    mediaServers: List<MediaServerConfig>,
    tmdbConfig: TmdbConfig,
    hiddenCatalogKeys: Set<String>
): List<HomeRowDescriptor> {
    val rows = ArrayList<HomeRowDescriptor>()

    mediaServers.filter { it.enabled }.forEach { server ->
        rows += serverHomeRowDescriptor(server)
    }

    if (tmdbConfig.isConfigured) {
        TMDB_HOME_ROW_SPECS.forEach { spec ->
            rows += HomeRowDescriptor(
                key = spec.key,
                title = spec.title,
                sourceName = spec.sourceName
            )
        }
    }

    val usedRowIds = HashSet<String>()
    for (addon in addons) {
        if (!addon.enabled) continue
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
            val firstOption = extraArgs.values.firstOrNull { it.isNotBlank() }
            val title = formatCatalogBaseTitle(
                rawName = catalog.name?.takeIf { it.isNotBlank() } ?: catalog.id,
                type = catalog.type,
                optionLabel = firstOption
            )
            rows += HomeRowDescriptor(
                key = rowId,
                title = title,
                sourceName = addon.manifest.name
            )
        }
    }

    return rows
}

fun buildEffectiveHomeRowDescriptors(
    addons: List<InstalledAddon>,
    mediaServers: List<MediaServerConfig>,
    tmdbConfig: TmdbConfig,
    hiddenCatalogKeys: Set<String>,
    homeRowOrder: List<String>
): List<HomeRowDescriptor> {
    val defaults = buildDefaultHomeRowDescriptors(addons, mediaServers, tmdbConfig, hiddenCatalogKeys)
    return applyHomeRowOrder(defaults, homeRowOrder) { it.key }
}
