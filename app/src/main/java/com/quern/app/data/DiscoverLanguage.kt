package com.quern.app.data

import com.quern.app.domain.model.CatalogDefinition
import com.quern.app.domain.model.MediaItem
import java.text.Normalizer
import java.util.Locale

internal object DiscoverLanguage {
    private val preferred = listOf("ar", "en", "tr", "ko", "ja", "hi", "de", "fr", "es", "it", "pt", "ru")
    private val aliases by lazy {
        buildMap {
            for (code in Locale.getISOLanguages().filter { it.length == 2 }) {
                val locale = Locale.forLanguageTag(code)
                val key = locale.language
                put(code, key)
                runCatching { locale.isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { put(it, key) }
                put(locale.getDisplayLanguage(Locale.ENGLISH).lowercase(), key)
                put(locale.getDisplayLanguage(locale).lowercase(), key)
            }
            putAll(mapOf("fre" to "fr", "ger" to "de", "chi" to "zh", "dut" to "nl", "per" to "fa"))
        }
    }

    fun code(value: String): String? = aliases[value.trim().lowercase()]
    fun key(value: String) = code(value) ?: value.trim()
    fun label(value: String, locale: Locale): String =
        code(value)?.let { Locale.forLanguageTag(it).getDisplayLanguage(locale).replaceFirstChar { c -> c.titlecase(locale) } }
            ?: value

    fun options(entries: List<DiscoverCatalogEntry>, appLanguage: String): List<String> {
        val declared = entries.flatMap { it.languageExtra?.options.orEmpty() }
            .filter { it.isNotBlank() }.map(::key).distinctBy { it.lowercase() }
        val all = entries.any { it.isTmdb }
        val ordered = listOfNotNull(code(appLanguage.substringBefore('-'))) + preferred
        return (ordered.filter { all || it in declared } + declared).distinct()
    }
}

internal object DiscoverGenres {
    private val common = mapOf("Animation" to 16, "Comedy" to 35, "Crime" to 80, "Documentary" to 99,
        "Drama" to 18, "Family" to 10751, "Mystery" to 9648, "Western" to 37)
    private val movie = common + mapOf("Action" to 28, "Adventure" to 12, "Fantasy" to 14,
        "History" to 36, "Horror" to 27, "Music" to 10402, "Romance" to 10749,
        "Science Fiction" to 878, "Thriller" to 53, "TV Movie" to 10770, "War" to 10752)
    private val tv = common + mapOf("Action & Adventure" to 10759, "Kids" to 10762, "News" to 10763,
        "Reality" to 10764, "Sci-Fi & Fantasy" to 10765, "Soap" to 10766, "Talk" to 10767,
        "War & Politics" to 10768)

    fun names(type: String) = if (type == DiscoverPolicy.TYPE_MOVIES) movie else tv

    fun id(type: String, genre: String): Int? {
        val label = when (genre.trim().lowercase()) {
            "sci-fi", "sci fi", "scifi", "science fiction" ->
                if (type == DiscoverPolicy.TYPE_MOVIES) "Science Fiction" else "Sci-Fi & Fantasy"
            "action", "adventure" -> if (type == DiscoverPolicy.TYPE_SERIES) "Action & Adventure" else genre
            "fantasy" -> if (type == DiscoverPolicy.TYPE_SERIES) "Sci-Fi & Fantasy" else genre
            else -> genre
        }
        return names(type).entries.firstOrNull { it.key.equals(label.trim(), true) }?.value
    }

    fun entry(type: String) = DiscoverCatalogEntry(
        key = "tmdb:$type", addonKey = "tmdb", addon = null,
        catalog = CatalogDefinition(type, "discover", "TMDB"), rawType = type,
        supportsSkip = true, genreExtra = null, genreRequired = false,
        languageExtra = null, languageRequired = false, otherRequiredExtras = emptyList()
    )
}

internal object DiscoverIdentity {
    private val punctuation = Regex("""[^\p{L}\p{N}]+""")
    private val yearPattern = Regex("""\d{4}""")

    fun add(item: MediaItem, seen: MutableSet<String>): Boolean {
        val type = item.effectiveStremioType.lowercase()
        val keys = buildList {
            add(DiscoverPolicy.itemDedupKey(item))
            val tmdb = item.tmdbId ?: item.id.takeIf { it.startsWith("tmdb:") }?.substringAfterLast(':')?.toIntOrNull()
            if (tmdb != null) add("$type:tmdb:$tmdb")
            val imdb = item.imdbId ?: item.id.takeIf { it.startsWith("tt") }
            if (!imdb.isNullOrBlank()) add("imdb:$imdb")
            val year = yearPattern.find(item.year ?: item.releaseDate.orEmpty())?.value
            if (year != null) {
                val title = Normalizer.normalize(item.title.lowercase(), Normalizer.Form.NFKD).replace(punctuation, "")
                if (title.isNotBlank()) add("$type:title:$title:$year")
            }
        }
        val fresh = keys.none { it in seen }
        seen.addAll(keys)
        return fresh
    }
}
