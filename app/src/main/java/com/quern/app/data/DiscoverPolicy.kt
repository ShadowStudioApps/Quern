package com.quern.app.data

import com.quern.app.domain.model.CatalogDefinition
import com.quern.app.domain.model.CatalogExtra
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaItem
import kotlinx.serialization.Serializable

/**
 * A usable catalog entry exposed in Discover under Movies, Series, or Anime.
 * Always keeps [rawType] as the addon's declared catalog type for catalog/meta/stream requests.
 */
data class DiscoverCatalogEntry(
    val key: String,
    val addonKey: String,
    val addon: InstalledAddon?,
    val catalog: CatalogDefinition,
    val rawType: String,
    val presetGenre: String? = null,
    val supportsSkip: Boolean,
    val genreExtra: CatalogExtra?,
    val genreRequired: Boolean,
    val languageExtra: CatalogExtra?,
    val languageRequired: Boolean,
    val otherRequiredExtras: List<CatalogExtra>
) {
    val isTmdb: Boolean get() = addon == null
}

data class DiscoverAddonOption(
    val addonKey: String,
    val displayName: String
)

data class DiscoverSelection(
    val typeKey: String,
    val selectedAddonKey: String? = null,
    val selectedGenre: String? = null,
    val selectedLanguage: String? = null,
    val selectedYear: String? = null
)

@Serializable
data class SavedDiscoverChoice(
    val typeKey: String,
    val addonKey: String? = null,
    val genre: String? = null,
    val language: String? = null,
    val year: String? = null,
    // Legacy Step 1 field kept optional so older saved JSON deserializes cleanly without crashing.
    val catalogKey: String? = null,
    val otherExtras: Map<String, String> = emptyMap()
)

/**
 * Pure, testable selection, addon-grouping, and genre-union logic for Discover (Step 1).
 * Filter row: Movies / Series / Anime pills -> Addons: All -> Genre: All -> Language when supported.
 */
object DiscoverPolicy {
    const val TYPE_MOVIES = "movie"
    const val TYPE_SERIES = "series"
    const val TYPE_ANIME = "anime"

    const val MAX_ITEMS_PER_CHOICE = 600
    const val MAX_CONSECUTIVE_EMPTY_FILTERED_PAGES = 3
    const val MAX_CONSECUTIVE_EMPTY_YEAR_PAGES = 6
    const val MAX_CONCURRENT_REQUESTS = 4
    const val BATCH_CATALOG_COUNT = 4
    const val TURN_CHUNK_SIZE = 4
    const val PAGE_DISPLAY_TARGET = 24
    const val PER_REQUEST_TIMEOUT_MS = 8_000L

    private val ANIME_WORD_REGEX = Regex("(?i)(^|[^a-z])anime([^a-z]|$)")
    private val FULL_DATE_REGEX = Regex("""(\d{4})-(\d{2})-(\d{2})""")
    private val YEAR_REGEX = Regex("""\d{4}""")

    /**
     * Stable internal key for an installed addon (never displayed to the user).
     */
    fun addonKey(addon: InstalledAddon): String = addon.manifestUrl.ifBlank { addon.manifest.id }

    /**
     * A catalog is usable in Discover when it is not search-only and every required extra
     * declares non-empty options. Catalogs hidden from Home remain usable here.
     */
    fun isCatalogUsable(catalog: CatalogDefinition): Boolean {
        val req = catalog.requiredExtras
        if (req.any { it.name.equals("search", ignoreCase = true) }) return false
        return req.all { extra ->
            !extra.options.isNullOrEmpty() && extra.options.any { it.isNotBlank() }
        }
    }

    /**
     * Builds the ordered map of Discover type keys (Movies, Series, Anime only) -> usable catalogs
     * from enabled addons, ordered by addon priority then manifest order.
     * Custom types other than Anime are excluded from Discover (they remain on Home).
     *
     * Anime collects (in order, deduplicated per addon+type+id):
     * 1. Catalogs whose declared type is `anime`
     * 2. Catalogs whose id or name contains the word "anime" (any case)
     * 3. Movie or series catalogs whose `genre` extra options include "Anime" (opened with that genre preset)
     */
    fun buildCatalogsByType(enabledAddons: List<InstalledAddon>, tmdbAvailable: Boolean = false): LinkedHashMap<String, List<DiscoverCatalogEntry>> {
        val orderedAddons = enabledAddons
            .filter { it.enabled }
            .sortedBy { it.priority }

        val movieList = mutableListOf<DiscoverCatalogEntry>()
        val seriesList = mutableListOf<DiscoverCatalogEntry>()
        val allUsable = mutableListOf<Pair<InstalledAddon, CatalogDefinition>>()

        for (addon in orderedAddons) {
            for (catalog in addon.manifest.catalogs) {
                if (!isCatalogUsable(catalog)) continue
                allUsable += addon to catalog
                when (catalog.type.trim().lowercase()) {
                    TYPE_MOVIES -> movieList += toCatalogEntry(TYPE_MOVIES, addon, catalog, presetGenre = null)
                    TYPE_SERIES -> seriesList += toCatalogEntry(TYPE_SERIES, addon, catalog, presetGenre = null)
                }
            }
        }

        // Build Anime bucket in strict priority order, each catalog listed at most once
        val animeList = mutableListOf<DiscoverCatalogEntry>()
        val animeSeen = LinkedHashSet<String>()

        fun addAnime(addon: InstalledAddon, catalog: CatalogDefinition, presetGenre: String?) {
            val dedupKey = "${addonKey(addon)}_${catalog.type.lowercase()}_${catalog.id}"
            if (animeSeen.add(dedupKey)) {
                animeList += toCatalogEntry(TYPE_ANIME, addon, catalog, presetGenre = presetGenre)
            }
        }

        // 1. Declared type == anime
        for ((addon, catalog) in allUsable) {
            if (catalog.type.trim().equals(TYPE_ANIME, ignoreCase = true)) {
                addAnime(addon, catalog, null)
            }
        }
        // 2. Id or name contains the word "anime"
        for ((addon, catalog) in allUsable) {
            val idHit = ANIME_WORD_REGEX.containsMatchIn(catalog.id)
            val nameHit = !catalog.name.isNullOrBlank() && ANIME_WORD_REGEX.containsMatchIn(catalog.name)
            if (idHit || nameHit) {
                addAnime(addon, catalog, null)
            }
        }
        // 3. Movie or series catalogs whose `genre` options include "Anime"
        for ((addon, catalog) in allUsable) {
            val typeNorm = catalog.type.trim().lowercase()
            if (typeNorm == TYPE_MOVIES || typeNorm == TYPE_SERIES) {
                val animeGenreOpt = findGenreExtra(catalog)?.options
                    ?.firstOrNull { it.trim().equals("anime", ignoreCase = true) }
                if (animeGenreOpt != null) {
                    addAnime(addon, catalog, animeGenreOpt)
                }
            }
        }

        val result = LinkedHashMap<String, List<DiscoverCatalogEntry>>()
        val hasAnyAddonCatalog = movieList.isNotEmpty() || seriesList.isNotEmpty() || animeList.isNotEmpty()
        if (!hasAnyAddonCatalog) return result
        if (tmdbAvailable) {
            movieList += DiscoverGenres.entry(TYPE_MOVIES)
            seriesList += DiscoverGenres.entry(TYPE_SERIES)
            animeList += DiscoverGenres.entry(TYPE_MOVIES)
            animeList += DiscoverGenres.entry(TYPE_SERIES)
        }
        if (movieList.isNotEmpty()) result[TYPE_MOVIES] = movieList
        if (seriesList.isNotEmpty()) result[TYPE_SERIES] = seriesList
        if (animeList.isNotEmpty()) result[TYPE_ANIME] = animeList
        return result
    }

    /**
     * Returns the enabled addons that have at least one usable catalog for [typeKey], in addon
     * priority order. Disambiguates duplicate addon names without ever exposing an addon URL.
     */
    fun availableAddonsForType(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        typeKey: String
    ): List<DiscoverAddonOption> {
        val entries = catalogsByType[typeKey].orEmpty()
        if (entries.isEmpty()) return emptyList()
        val uniqueAddons = LinkedHashMap<String, InstalledAddon>()
        for (e in entries) {
            e.addon?.let { uniqueAddons.putIfAbsent(e.addonKey, it) }
        }
        val ordered = uniqueAddons.entries.toList()
        val nameCounts = ordered.groupingBy { it.value.manifest.name.trim().lowercase() }.eachCount()
        val seenPerName = mutableMapOf<String, Int>()
        return ordered.map { (key, addon) ->
            val baseName = addon.manifest.name.trim().ifEmpty { addon.manifest.id.ifBlank { "Addon" } }
            val norm = baseName.lowercase()
            val label = if ((nameCounts[norm] ?: 0) > 1) {
                val index = (seenPerName[norm] ?: 0) + 1
                seenPerName[norm] = index
                "$baseName ($index)"
            } else {
                baseName
            }
            DiscoverAddonOption(addonKey = key, displayName = label)
        }
    }

    /**
     * Returns the catalogs for [typeKey] narrowed by [selectedAddonKey] (null = All addons).
     */
    fun catalogsForAddonScope(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        typeKey: String,
        selectedAddonKey: String?
    ): List<DiscoverCatalogEntry> {
        val list = catalogsByType[typeKey].orEmpty()
        return if (selectedAddonKey == null) list else list.filter { it.addonKey == selectedAddonKey }
    }

    /**
     * Returns the catalogs that should be queried for [selection], ordered by addon priority then
     * manifest order:
     * - With a genre selected, keeps only catalogs that declare it.
     * - In Anime, catalogs included via their "Anime" genre (`presetGenre != null`) already use
     *   the genre parameter, so they are skipped when another genre is selected.
     */
    fun activeCatalogsForSelection(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        selection: DiscoverSelection
    ): List<DiscoverCatalogEntry> {
        var scoped = catalogsForAddonScope(catalogsByType, selection.typeKey, selection.selectedAddonKey)
        val lang = selection.selectedLanguage?.trim()?.takeIf { it.isNotEmpty() }
        scoped = scoped.filter {
            if (it.isTmdb) lang != null && DiscoverLanguage.code(lang) != null
            else lang == null || catalogLanguageSpelling(it, lang) != null
        }
        val genre = selection.selectedGenre?.trim()?.takeIf { it.isNotEmpty() } ?: return scoped
        return scoped.filter { entry ->
            if (entry.isTmdb) DiscoverGenres.id(entry.rawType, genre) != null
            else if (selection.typeKey == TYPE_ANIME && entry.presetGenre != null) {
                false
            } else {
                catalogGenreSpelling(entry, genre) != null
            }
        }
    }

    /**
     * True when the selected type has no addon catalogs and can only load from TMDB once the user
     * picks a specific language (Language is currently All and Addons is All).
     */
    fun needsLanguageToLoad(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        selection: DiscoverSelection?
    ): Boolean {
        val sel = selection ?: return false
        if (!sel.selectedLanguage.isNullOrBlank()) return false
        if (sel.selectedAddonKey != null) return false
        val entries = catalogsByType[sel.typeKey].orEmpty()
        return entries.isNotEmpty() && entries.all { it.isTmdb }
    }

    /**
     * Stable ordered signature of the active catalogs for a Discover choice so the ViewModel
     * reloads when addons are added, removed, enabled, disabled, reordered, or refreshed, while
     * leaving the grid untouched when nothing changed.
     */
    fun activeCatalogsSignature(entries: List<DiscoverCatalogEntry>): String =
        entries.joinToString("|") { e ->
            val genreOpts = e.genreExtra?.options.orEmpty().joinToString(",")
            val langOpts = e.languageExtra?.options.orEmpty().joinToString(",")
            val otherOpts = e.otherRequiredExtras.joinToString(";") { ex ->
                "${ex.name}=${ex.options?.firstOrNull { it.isNotBlank() }.orEmpty()}"
            }
            "${e.addonKey}:${e.rawType}:${e.catalog.id}:${e.presetGenre.orEmpty()}:${e.supportsSkip}:$genreOpts:$langOpts:$otherOpts"
        }

    /**
     * Union of genre options declared by catalogs in the current type + addon (+ language) choice:
     * - When [selectedLanguage] is set, includes matching catalogs and eligible TMDB genres so no
     *   impossible language+genre combination is offered.
     * - Merges names differing only by case or surrounding spaces, sorted alphabetically.
     * - In Anime, skips `presetGenre != null` catalogs and excludes "Anime" as a genre choice.
     */
    fun availableGenresForChoice(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        typeKey: String,
        selectedAddonKey: String?,
        selectedLanguage: String? = null
    ): List<String> {
        var scoped = catalogsForAddonScope(catalogsByType, typeKey, selectedAddonKey)
        val lang = selectedLanguage?.trim()?.takeIf { it.isNotEmpty() }
        scoped = scoped.filter {
            if (it.isTmdb) lang != null && DiscoverLanguage.code(lang) != null
            else lang == null || catalogLanguageSpelling(it, lang) != null
        }
        val merged = LinkedHashMap<String, String>()
        for (entry in scoped) {
            if (typeKey == TYPE_ANIME && entry.presetGenre != null) continue
            val opts = if (entry.isTmdb) DiscoverGenres.names(entry.rawType).keys else entry.genreExtra?.options.orEmpty()
            for (raw in opts) {
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) continue
                val norm = trimmed.lowercase()
                if (typeKey == TYPE_ANIME && norm == "anime") continue
                if (entry.isTmdb && merged.values.any {
                        DiscoverGenres.id(entry.rawType, it) == DiscoverGenres.id(entry.rawType, trimmed)
                    }) continue
                merged.putIfAbsent(norm, trimmed)
            }
        }
        return merged.values.sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    fun availableLanguagesForChoice(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        typeKey: String,
        selectedAddonKey: String?,
        appLanguage: String = "en"
    ): List<String> = DiscoverLanguage.options(
        catalogsForAddonScope(catalogsByType, typeKey, selectedAddonKey), appLanguage
    )

    /**
     * Resolves the exact genre spelling declared by [entry] for [canonicalGenre] (case/trim-insensitive).
     */
    fun catalogGenreSpelling(entry: DiscoverCatalogEntry, canonicalGenre: String?): String? {
        if (canonicalGenre.isNullOrBlank()) return null
        val target = canonicalGenre.trim()
        return entry.genreExtra?.options?.firstOrNull { it.trim().equals(target, ignoreCase = true) }
    }

    /**
     * Resolves the exact language spelling declared by [entry] for [canonicalLanguage] (case/trim-insensitive).
     */
    fun catalogLanguageSpelling(entry: DiscoverCatalogEntry, canonicalLanguage: String?): String? {
        if (canonicalLanguage.isNullOrBlank()) return null
        val target = DiscoverLanguage.key(canonicalLanguage)
        return entry.languageExtra?.options?.firstOrNull { DiscoverLanguage.key(it).equals(target, true) }
    }

    /**
     * Resolves the `genre` parameter to send for [entry] under [selection]:
     * - Uses the catalog's own spelling of `selection.selectedGenre` when selected;
     * - Uses `entry.presetGenre` for genre-backed Anime catalogs when Genre is All;
     * - Uses the first option when `genre` is required by the catalog and Genre is All.
     */
    fun resolveGenreParamForCatalog(entry: DiscoverCatalogEntry, selection: DiscoverSelection): String? {
        val chosen = selection.selectedGenre
        if (!chosen.isNullOrBlank()) {
            return catalogGenreSpelling(entry, chosen)
        }
        if (entry.presetGenre != null) return entry.presetGenre
        if (entry.genreRequired) {
            return entry.genreExtra?.options?.firstOrNull { it.isNotBlank() }
        }
        return null
    }

    /**
     * Builds extraParams for [entry] under [selection]:
     * - Applies `selection.selectedLanguage` (catalog's own spelling) when declared;
     * - Supplies the first option for any required extra not already covered by Genre or Language.
     */
    fun buildExtraParamsForCatalog(entry: DiscoverCatalogEntry, selection: DiscoverSelection): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        val langExtra = entry.languageExtra
        if (langExtra != null) {
            val chosenLang = selection.selectedLanguage?.trim()?.takeIf { it.isNotEmpty() }
            val matched = catalogLanguageSpelling(entry, chosenLang)
            val resolved = matched ?: if (entry.languageRequired) {
                langExtra.options?.firstOrNull { it.isNotBlank() }
            } else null
            if (!resolved.isNullOrBlank()) {
                map[langExtra.name] = resolved
            }
        }
        for (extra in entry.otherRequiredExtras) {
            val firstOpt = extra.options?.firstOrNull { it.isNotBlank() }
            if (!firstOpt.isNullOrBlank()) {
                map[extra.name] = firstOpt
            }
        }
        return map
    }

    /**
     * Resolves the initial selection from a per-profile saved choice.
     * Safely migrates older Step 1 saved choices (with `catalogKey` and no `addonKey`): keeps
     * `typeKey` and `genre` when valid and sets Addons to All (`null`). If a saved addon was
     * removed or disabled, returns Addons to All (`null`).
     */
    fun resolveInitialSelection(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        saved: SavedDiscoverChoice?
    ): DiscoverSelection? {
        if (catalogsByType.isEmpty()) return null
        val typeKey = if (saved != null && saved.typeKey in catalogsByType) {
            saved.typeKey
        } else {
            catalogsByType.keys.first()
        }
        val availableAddons = availableAddonsForType(catalogsByType, typeKey)
        val addonKey = saved?.addonKey?.takeIf { key -> availableAddons.any { it.addonKey == key } }
        return sanitizeSelection(
            catalogsByType = catalogsByType,
            typeKey = typeKey,
            desiredAddonKey = addonKey,
            desiredGenre = saved?.genre,
            desiredLanguage = saved?.language,
            desiredYear = saved?.year
        )
    }

    /**
     * Changes the selected type, keeping addon (if it has catalogs for the new type) and genre
     * (if still available), resetting otherwise.
     */
    fun onTypeChanged(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        current: DiscoverSelection,
        newTypeKey: String
    ): DiscoverSelection {
        if (newTypeKey !in catalogsByType) return current
        return sanitizeSelection(
            catalogsByType = catalogsByType,
            typeKey = newTypeKey,
            desiredAddonKey = current.selectedAddonKey,
            desiredGenre = current.selectedGenre,
            desiredLanguage = current.selectedLanguage,
            desiredYear = current.selectedYear
        )
    }

    /**
     * Changes the selected addon (`null` = All), keeping genre if still available and resetting otherwise.
     */
    fun onAddonChanged(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        current: DiscoverSelection,
        newAddonKey: String?
    ): DiscoverSelection = sanitizeSelection(
        catalogsByType = catalogsByType,
        typeKey = current.typeKey,
        desiredAddonKey = newAddonKey,
        desiredGenre = current.selectedGenre,
        desiredLanguage = current.selectedLanguage,
        desiredYear = current.selectedYear
    )

    fun onLanguageChanged(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        current: DiscoverSelection,
        newLanguage: String?
    ): DiscoverSelection = sanitizeSelection(
        catalogsByType = catalogsByType,
        typeKey = current.typeKey,
        desiredAddonKey = current.selectedAddonKey,
        desiredGenre = current.selectedGenre,
        desiredLanguage = newLanguage,
        desiredYear = current.selectedYear
    )

    fun sanitizeSelection(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        typeKey: String,
        desiredAddonKey: String?,
        desiredGenre: String?,
        desiredLanguage: String?,
        desiredYear: String? = null,
        currentYear: Int = DiscoverPagingController.defaultTodayYmdAndYear().second
    ): DiscoverSelection {
        val validAddons = availableAddonsForType(catalogsByType, typeKey)
        val resolvedAddon = desiredAddonKey?.takeIf { k -> validAddons.any { it.addonKey == k } }

        val validLanguages = availableLanguagesForChoice(catalogsByType, typeKey, resolvedAddon)
        val resolvedLanguage = desiredLanguage?.trim()?.takeIf { it.isNotEmpty() }?.let { wanted ->
            validLanguages.firstOrNull { it.equals(DiscoverLanguage.key(wanted), true) }
        }

        val validGenres = availableGenresForChoice(
            catalogsByType = catalogsByType,
            typeKey = typeKey,
            selectedAddonKey = resolvedAddon,
            selectedLanguage = resolvedLanguage
        )
        val resolvedGenre = desiredGenre?.trim()?.takeIf { it.isNotEmpty() }?.let { wanted ->
            validGenres.firstOrNull { it.equals(wanted, ignoreCase = true) }
                ?: if (resolvedLanguage != null && resolvedAddon == null) {
                    catalogsByType[typeKey].orEmpty().filter { it.isTmdb }.firstNotNullOfOrNull { entry ->
                        DiscoverGenres.id(entry.rawType, wanted)?.let { id ->
                            validGenres.firstOrNull { DiscoverGenres.id(entry.rawType, it) == id }
                        }
                    }
                } else null
        }

        return DiscoverSelection(
            typeKey = typeKey,
            selectedAddonKey = resolvedAddon,
            selectedGenre = resolvedGenre,
            selectedLanguage = resolvedLanguage,
            selectedYear = DiscoverYear.sanitize(desiredYear, currentYear)
        )
    }

    /**
     * Applies the "Hide unreleased" setting identically to HomeScreen.
     */
    fun filterUnreleased(
        items: List<MediaItem>,
        hideUnreleased: Boolean,
        todayYmd: Int,
        currentYear: Int
    ): List<MediaItem> {
        if (!hideUnreleased) return items
        return items.filter { item ->
            val fullDateMatch = FULL_DATE_REGEX.find(item.releaseDate ?: item.year.orEmpty())
            if (fullDateMatch != null) {
                val y = fullDateMatch.groupValues[1].toIntOrNull()
                val m = fullDateMatch.groupValues[2].toIntOrNull()
                val d = fullDateMatch.groupValues[3].toIntOrNull()
                if (y != null && m != null && d != null) {
                    (y * 10_000 + m * 100 + d) <= todayYmd
                } else true
            } else {
                val y = YEAR_REGEX.find(item.year.orEmpty())?.value?.toIntOrNull()
                y == null || y <= currentYear
            }
        }
    }

    fun itemDedupKey(item: MediaItem): String = "${item.effectiveStremioType.lowercase()}_${item.id}"

    private fun findGenreExtra(catalog: CatalogDefinition): CatalogExtra? =
        catalog.extra.firstOrNull {
            it.name.equals("genre", ignoreCase = true) && !it.options.isNullOrEmpty()
        }

    private fun findLanguageExtra(catalog: CatalogDefinition): CatalogExtra? =
        catalog.extra.firstOrNull {
            (it.name.equals("language", ignoreCase = true) || it.name.equals("lang", ignoreCase = true)) &&
                !it.options.isNullOrEmpty()
        }

    private fun toCatalogEntry(
        typeKey: String,
        addon: InstalledAddon,
        catalog: CatalogDefinition,
        presetGenre: String?
    ): DiscoverCatalogEntry {
        val reqNames = catalog.requiredExtras.map { it.name.lowercase() }.toSet()
        val genreExtra = findGenreExtra(catalog)
        val genreRequired = genreExtra != null && "genre" in reqNames
        val languageExtra = findLanguageExtra(catalog)
        val languageRequired = languageExtra != null && languageExtra.name.lowercase() in reqNames
        val otherRequired = catalog.requiredExtras.filter { extra ->
            val n = extra.name.lowercase()
            n != "genre" && n != "language" && n != "lang" && n != "search" && !extra.options.isNullOrEmpty()
        }
        val supportsSkip = catalog.extra.any { it.name.equals("skip", ignoreCase = true) }
        val aKey = addonKey(addon)
        val keySuffix = if (presetGenre != null && typeKey == TYPE_ANIME) "_anime" else ""
        return DiscoverCatalogEntry(
            key = "${aKey}_${catalog.type}_${catalog.id}$keySuffix",
            addonKey = aKey,
            addon = addon,
            catalog = catalog,
            rawType = catalog.type,
            presetGenre = presetGenre,
            supportsSkip = supportsSkip,
            genreExtra = genreExtra,
            genreRequired = genreRequired,
            languageExtra = languageExtra,
            languageRequired = languageRequired,
            otherRequiredExtras = otherRequired
        )
    }
}
