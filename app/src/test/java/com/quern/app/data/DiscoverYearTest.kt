package com.quern.app.data

import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverYearTest {
    private fun item(year: String?, releaseDate: String? = null) =
        MediaItem(id = "tt1", title = "T", type = MediaType.MOVIE, year = year, releaseDate = releaseDate)

    @Test
    fun optionsListCurrentDecadeYearsThenDecadesThenBefore() {
        assertEquals(
            listOf("2026", "2025", "2024", "2023", "2022", "2021", "2020", "2010s", "2000s", "1990s", "1980s", "before_1980"),
            DiscoverYear.options(2026)
        )
    }

    @Test
    fun sanitizeDropsKeysNoLongerOffered() {
        assertEquals("2024", DiscoverYear.sanitize("2024", 2026))
        assertEquals("1990s", DiscoverYear.sanitize("1990s", 2026))
        assertNull(DiscoverYear.sanitize("2024", 2031))
        assertNull(DiscoverYear.sanitize("1970s", 2026))
        assertNull(DiscoverYear.sanitize(null, 2026))
    }

    @Test
    fun matchesUsesTheFirstYearOfTheTitle() {
        assertTrue(DiscoverYear.matches(item("2015"), "2010s"))
        assertTrue(DiscoverYear.matches(item("2015–2019"), "2010s"))
        assertFalse(DiscoverYear.matches(item("2009–2015"), "2010s"))
        assertTrue(DiscoverYear.matches(item(null, "2024-05-01"), "2024"))
        assertTrue(DiscoverYear.matches(item("1975"), DiscoverYear.BEFORE_KEY))
        assertFalse(DiscoverYear.matches(item("1980"), DiscoverYear.BEFORE_KEY))
        assertFalse(DiscoverYear.matches(item(null), "2024"))
        assertTrue(DiscoverYear.matches(item(null), null))
    }

    @Test
    fun labelsShowRanges() {
        assertEquals("2010–2019", DiscoverYear.label("2010s") { "Before $it" })
        assertEquals("Before 1980", DiscoverYear.label(DiscoverYear.BEFORE_KEY) { "Before $it" })
        assertEquals("2026", DiscoverYear.label("2026") { "" })
    }

    @Test
    fun selectionKeepsTheYearAcrossTypeChanges() {
        val catalogs = linkedMapOf(
            DiscoverPolicy.TYPE_MOVIES to listOf(DiscoverGenres.entry(DiscoverPolicy.TYPE_MOVIES)),
            DiscoverPolicy.TYPE_SERIES to listOf(DiscoverGenres.entry(DiscoverPolicy.TYPE_SERIES))
        )
        val start = DiscoverSelection(typeKey = DiscoverPolicy.TYPE_MOVIES, selectedYear = "2000s")
        val next = DiscoverPolicy.onTypeChanged(catalogs, start, DiscoverPolicy.TYPE_SERIES)
        assertEquals("2000s", next.selectedYear)
    }
}
