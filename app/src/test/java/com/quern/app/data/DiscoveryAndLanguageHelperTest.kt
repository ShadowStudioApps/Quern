package com.quern.app.data

import com.quern.app.domain.model.Episode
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
