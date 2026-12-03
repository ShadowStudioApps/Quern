package com.quern.app.data

import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryAndLanguageHelperTest {

    @Test
    fun arabicNormalizationMatchesVariantsAndDiacritics() {
        assertTrue(DiscoveryAndLanguageHelper.containsArabic("أفلام الأكشن"))
        assertFalse(DiscoveryAndLanguageHelper.containsArabic("Dune Part Two"))

        assertEquals("افلام الحياه", DiscoveryAndLanguageHelper.normalizeArabic("أَفْلام الحَياة"))
        assertTrue(DiscoveryAndLanguageHelper.matchesNormalizedQuery("المدرسة الكبرى", "المدرسه الكبري"))
        assertTrue(DiscoveryAndLanguageHelper.matchesNormalizedQuery("إبراهيم", "ابراهيم"))
    }

    @Test
    fun kidsFilterKeepsFamilyAndBlocksHorror() {
        val cartoon = MediaItem(id = "1", title = "Toy Adventure", type = MediaType.MOVIE, genres = listOf("Animation", "Family"))
        val horror = MediaItem(id = "2", title = "Scary Night", type = MediaType.MOVIE, genres = listOf("Horror", "Thriller"))
        val mixedHorror = MediaItem(id = "3", title = "Dark Comedy", type = MediaType.MOVIE, genres = listOf("Comedy", "Horror"))

        val filtered = DiscoveryAndLanguageHelper.filterForKids(listOf(cartoon, horror, mixedHorror), isKidsProfile = true)
        assertEquals(listOf("1"), filtered.map { it.id })
    }

    @Test
    fun underOneHourFilterKeepsShortMoviesAndSeries() {
        val shortDoc = MediaItem(id = "1", title = "Short Doc", type = MediaType.MOVIE, runtime = "48 min")
        val longMovie = MediaItem(id = "2", title = "Epic Movie", type = MediaType.MOVIE, runtime = "165 min")
        val series = MediaItem(id = "3", title = "Sitcom", type = MediaType.SERIES, runtime = "25 min")

        val rows = listOf(CatalogRow("r1", "Trending", SourceOrigin.TMDB, listOf(shortDoc, longMovie, series)))
        val filtered = DiscoveryAndLanguageHelper.filterRowsUnderMinutes(rows, maxMinutes = 60)
        assertEquals(listOf("1", "3"), filtered.first().items.map { it.id })
    }

    @Test
    fun findPreviousEpisodeReturnsImmediatePredecessor() {
        val e1 = Episode("s1e1", 1, 1, "Pilot", overview = "The journey begins.")
        val e2 = Episode("s1e2", 1, 2, "Second", overview = "The stakes rise.")
        val e3 = Episode("s1e3", 1, 3, "Third", overview = "Climax.")

        assertNull(DiscoveryAndLanguageHelper.findPreviousEpisode(listOf(e1, e2, e3), e1))
        assertEquals(e1, DiscoveryAndLanguageHelper.findPreviousEpisode(listOf(e1, e2, e3), e2))
        assertEquals(e2, DiscoveryAndLanguageHelper.findPreviousEpisode(listOf(e1, e2, e3), e3))
    }

    @Test
    fun formatPauseClockFormatsRemainingMinutesAndEndClock() {
        val pairEn = DiscoveryAndLanguageHelper.formatPauseClock(
            positionMs = 15 * 60_000L,
            durationMs = 45 * 60_000L,
            nowMs = 1_700_000_000_000L,
            isArabic = false
        )
        assertNotNull(pairEn)
        assertEquals("30m left", pairEn!!.first)
        assertTrue(pairEn.second.startsWith("Ends at "))

        val pairAr = DiscoveryAndLanguageHelper.formatPauseClock(
            positionMs = 15 * 60_000L,
            durationMs = 45 * 60_000L,
            nowMs = 1_700_000_000_000L,
            isArabic = true
        )
        assertEquals("باقي 30 دقيقة", pairAr!!.first)
        assertTrue(pairAr.second.startsWith("ينتهي الساعة "))
    }
}
