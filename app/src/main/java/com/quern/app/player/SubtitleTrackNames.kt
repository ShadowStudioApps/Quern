package com.quern.app.player

import java.util.Locale

/** Order and names of the tracks in the subtitle picker. Display only: stored labels stay as they are. */
object SubtitleTrackNames {
    private val aliases = mapOf(
        "ara" to "ar", "arb" to "ar", "eng" to "en", "fre" to "fr", "fra" to "fr",
        "ger" to "de", "deu" to "de", "spa" to "es", "tur" to "tr", "rus" to "ru",
        "por" to "pt", "ita" to "it", "jpn" to "ja"
    )

    /** A label that is only a language code, optionally followed by " • provider". */
    private val codeLabel = Regex("^([A-Z]{2,3}(?:-[A-Z0-9]+)?)(?= •|\$)")

    private fun canonical(code: String?): String? {
        val base = code?.lowercase(Locale.ROOT)?.substringBefore('-')?.substringBefore('_')
        return if (base.isNullOrBlank()) null else aliases[base] ?: base
    }

    /** Tracks in the preferred language first; otherwise the original order is kept. */
    fun <T> preferredFirst(tracks: List<T>, preferred: String?, languageOf: (T) -> String?): List<T> {
        val wanted = canonical(preferred) ?: return tracks
        return tracks.sortedBy { if (canonical(languageOf(it)) == wanted) 0 else 1 }
    }

    /** Replaces a bare code such as "ARA" with the language's own name and numbers identical entries. */
    fun displayLabels(tracks: List<Pair<String, String?>>): List<String> {
        val parts = tracks.map { (label, language) -> split(label, language) }
        val totals = parts.groupingBy { it }.eachCount()
        val seen = HashMap<Pair<String, String>, Int>()
        return parts.map { part ->
            val (name, rest) = part
            if (totals.getValue(part) < 2) {
                name + rest
            } else {
                val number = (seen[part] ?: 0) + 1
                seen[part] = number
                "$name $number$rest"
            }
        }
    }

    private fun split(label: String, language: String?): Pair<String, String> {
        val code = codeLabel.find(label)?.value
        val name = nativeName(language)
        if (code == null || name == null || canonical(code) != canonical(language)) return label to ""
        // Isolated, so a right-to-left name does not reorder the rest of the line.
        return "\u2068$name\u2069" to label.substring(code.length)
    }

    private fun nativeName(language: String?): String? {
        val code = canonical(language) ?: return null
        val locale = Locale.forLanguageTag(code)
        val name = locale.getDisplayLanguage(locale)
        if (name.isBlank() || name.equals(code, ignoreCase = true)) return null
        return name.replaceFirstChar { it.titlecase(locale) }
    }
}
