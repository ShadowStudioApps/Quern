package com.quern.app.data

import com.quern.app.domain.model.MediaItem

/**
 * Year filter for Discover. Keys are stable strings saved per profile:
 * - "2026": one year (every year of the current decade is offered on its own)
 * - "2010s": one earlier decade (down to the 1980s)
 * - "before_1980": everything older
 * Addon catalogs are filtered on the device; TMDB lists get the same range server-side.
 */
object DiscoverYear {
    const val OLDEST_DECADE = 1980
    const val BEFORE_KEY = "before_$OLDEST_DECADE"

    private val yearPattern = Regex("""\d{4}""")
    private val decadePattern = Regex("""(\d{4})s""")

    fun options(currentYear: Int): List<String> {
        val decadeStart = currentYear - currentYear % 10
        return buildList {
            for (year in currentYear downTo decadeStart) add(year.toString())
            var decade = decadeStart - 10
            while (decade >= OLDEST_DECADE) {
                add("${decade}s")
                decade -= 10
            }
            add(BEFORE_KEY)
        }
    }

    fun sanitize(key: String?, currentYear: Int): String? =
        key?.trim()?.takeIf { it in options(currentYear) }

    /** Inclusive range for [key]; the first value is null for "before". */
    fun range(key: String): Pair<Int?, Int>? {
        if (key == BEFORE_KEY) return null to OLDEST_DECADE - 1
        decadePattern.matchEntire(key)?.let { m ->
            val start = m.groupValues[1].toInt()
            return start to start + 9
        }
        return key.toIntOrNull()?.let { it to it }
    }

    fun label(key: String, beforeLabel: (Int) -> String): String {
        if (key == BEFORE_KEY) return beforeLabel(OLDEST_DECADE)
        decadePattern.matchEntire(key)?.let { m ->
            val start = m.groupValues[1].toInt()
            return "$start–${start + 9}"
        }
        return key
    }

    /** First year of the title (a series' start year). */
    fun itemYear(item: MediaItem): Int? =
        yearPattern.find(item.year ?: item.releaseDate.orEmpty())?.value?.toIntOrNull()

    fun matches(item: MediaItem, key: String?): Boolean {
        if (key == null) return true
        val (from, to) = range(key) ?: return true
        val year = itemYear(item) ?: return false
        return (from == null || year >= from) && year <= to
    }
}
