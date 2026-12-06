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
    fun kidsFilterKeepsEligibleRatedAndBlocksHorrorAndUnratedTitles() {
        val ratedCartoon = MediaItem(id = "1", title = "Toy Adventure", type = MediaType.MOVIE, ageRating = "PG", genres = listOf("Animation", "Family"))
        val horror = MediaItem(id = "2", title = "Scary Night", type = MediaType.MOVIE, ageRating = "R", genres = listOf("Horror", "Thriller"))
        val mixedHorror = MediaItem(id = "3", title = "Dark Comedy", type = MediaType.MOVIE, ageRating = "PG", genres = listOf("Comedy", "Horror"))
        val unratedAdultAnimation = MediaItem(id = "4", title = "Late Night Toon", type = MediaType.SERIES, genres = listOf("Animation", "Comedy"))
        val unratedFamilyOnly = MediaItem(id = "5", title = "Unrated Family Film", type = MediaType.MOVIE, genres = listOf("Family"))

        val filtered = DiscoveryAndLanguageHelper.filterForKids(
            listOf(ratedCartoon, horror, mixedHorror, unratedAdultAnimation, unratedFamilyOnly),
            isKidsProfile = true
        )
        assertEquals(listOf("1"), filtered.map { it.id })
    }

    @Test
    fun kidsAgeSuitabilityPolicyAppliesIdenticallyToRegularSearchAndActorSearch() {
        val ageAppropriate = MediaItem(
            id = "synth_pg",
            title = "Sunny Meadow",
            type = MediaType.MOVIE,
            ageRating = "PG",
            genres = listOf("Adventure")
        )
        val ratedAboveAllowed = MediaItem(
            id = "synth_r",
            title = "Adult Animated Comedy",
            type = MediaType.MOVIE,
            ageRating = "R",
            genres = listOf("Animation", "Comedy", "Family")
        )
        val tvMaAnimated = MediaItem(
            id = "synth_tvma",
            title = "Midnight Cartoons",
            type = MediaType.SERIES,
            ageRating = "TV-MA",
            genres = listOf("Animation", "Comedy")
        )
        val unratedComedyAnimation = MediaItem(
            id = "synth_unrated_null",
            title = "Unrated Sketch Show",
            type = MediaType.MOVIE,
            ageRating = null,
            genres = listOf("Animation", "Comedy")
        )
        val explicitlyUnrated = MediaItem(
            id = "synth_nr",
            title = "Unrated Festival Film",
            type = MediaType.MOVIE,
            ageRating = "NR",
            genres = listOf("Drama")
        )
        val unrecognizedRating = MediaItem(
            id = "synth_unknown",
            title = "Unknown Cert Film",
            type = MediaType.MOVIE,
            ageRating = "CUSTOM-XYZ",
            genres = listOf("Animation")
        )

        val fixtures = listOf(
            ageAppropriate,
            ratedAboveAllowed,
            tvMaAnimated,
            unratedComedyAnimation,
            explicitlyUnrated,
            unrecognizedRating
        )

        // Kids profile: regular search, TMDB actor search, and addon actor-search fallback all produce identical results
        val kidsRegular = DiscoveryAndLanguageHelper.resolveRegularSearchResults(
            remoteResults = fixtures,
            localMatches = emptyList(),
            isKidsProfile = true
        )
        val kidsActorTmdb = DiscoveryAndLanguageHelper.resolveActorSearchResults(
            personTitles = fixtures,
            addonFallbackTitles = emptyList(),
            isKidsProfile = true
        )
        val kidsActorFallback = DiscoveryAndLanguageHelper.resolveActorSearchResults(
            personTitles = null,
            addonFallbackTitles = fixtures,
            isKidsProfile = true
        )

        assertEquals(listOf("synth_pg"), kidsRegular.map { it.id })
        assertEquals(kidsRegular.map { it.id }, kidsActorTmdb.map { it.id })
        assertEquals(kidsRegular.map { it.id }, kidsActorFallback.map { it.id })

        // Standard profile: retains all existing search and actor-search results unfiltered
        val standardRegular = DiscoveryAndLanguageHelper.resolveRegularSearchResults(
            remoteResults = fixtures,
            localMatches = emptyList(),
            isKidsProfile = false
        )
        val standardActor = DiscoveryAndLanguageHelper.resolveActorSearchResults(
            personTitles = fixtures,
            addonFallbackTitles = emptyList(),
            isKidsProfile = false
        )
        assertEquals(fixtures.map { it.id }, standardRegular.map { it.id })
        assertEquals(fixtures.map { it.id }, standardActor.map { it.id })
    }

    @Test
    fun ageRatingClassifierRecognizesCommonInternationalAndBlockedRatings() {
        assertEquals(
            DiscoveryAndLanguageHelper.AgeRatingClassification.ALLOWED,
            DiscoveryAndLanguageHelper.classifyAgeRating("US:PG")
        )
        assertEquals(
            DiscoveryAndLanguageHelper.AgeRatingClassification.ALLOWED,
            DiscoveryAndLanguageHelper.classifyAgeRating("TV-Y7")
        )
        assertEquals(
            DiscoveryAndLanguageHelper.AgeRatingClassification.ALLOWED,
            DiscoveryAndLanguageHelper.classifyAgeRating("FSK 6")
        )
        assertEquals(
            DiscoveryAndLanguageHelper.AgeRatingClassification.BLOCKED,
            DiscoveryAndLanguageHelper.classifyAgeRating("PG-13")
        )
        assertEquals(
            DiscoveryAndLanguageHelper.AgeRatingClassification.BLOCKED,
            DiscoveryAndLanguageHelper.classifyAgeRating("TV-14")
        )
        assertEquals(
            DiscoveryAndLanguageHelper.AgeRatingClassification.BLOCKED,
            DiscoveryAndLanguageHelper.classifyAgeRating("16+")
        )
        assertEquals(
            DiscoveryAndLanguageHelper.AgeRatingClassification.UNRATED_OR_UNRECOGNIZED,
            DiscoveryAndLanguageHelper.classifyAgeRating("Unrated")
        )
        assertEquals(
            DiscoveryAndLanguageHelper.AgeRatingClassification.UNRATED_OR_UNRECOGNIZED,
            DiscoveryAndLanguageHelper.classifyAgeRating(null)
        )
    }

    @Test
    fun strictGenreFallbackRequiresAnimationAndFamilyOrKidsAlone() {
        // Family alone (English or Arabic) is no longer enough when unrated
        assertFalse(
            DiscoveryAndLanguageHelper.isKidsSafe(
                MediaItem(id = "f1", title = "Family Movie", type = MediaType.MOVIE, ageRating = null, genres = listOf("Family"))
            )
        )
        assertFalse(
            DiscoveryAndLanguageHelper.isKidsSafe(
                MediaItem(id = "f3", title = "فيلم عائلي", type = MediaType.MOVIE, ageRating = null, genres = listOf("عائلي"))
            )
        )
        // Animation + Family or Kids / أطفال alone -> allowed when unrated
        assertTrue(
            DiscoveryAndLanguageHelper.isKidsSafe(
                MediaItem(id = "af1", title = "Animated Family", type = MediaType.MOVIE, ageRating = null, genres = listOf("Animation", "Family"))
            )
        )
        assertTrue(
            DiscoveryAndLanguageHelper.isKidsSafe(
                MediaItem(id = "f2", title = "Kids Series", type = MediaType.SERIES, ageRating = null, genres = listOf("Kids"))
            )
        )
        assertTrue(
            DiscoveryAndLanguageHelper.isKidsSafe(
                MediaItem(id = "f4", title = "مسلسل أطفال", type = MediaType.SERIES, ageRating = null, genres = listOf("أطفال"))
            )
        )

        // Animation alone (or Animation + Comedy) is NOT enough
        assertFalse(
            DiscoveryAndLanguageHelper.isKidsSafe(
                MediaItem(id = "a1", title = "Anime Only", type = MediaType.SERIES, ageRating = null, genres = listOf("Animation"))
            )
        )
        assertFalse(
            DiscoveryAndLanguageHelper.isKidsSafe(
                MediaItem(id = "a2", title = "Animated Sitcom", type = MediaType.SERIES, ageRating = null, genres = listOf("Animation", "Comedy"))
            )
        )

        // Animation + Family + disallowed genres (Crime / Thriller / War / Mystery / Horror) -> rejected
        for (bad in listOf("Crime", "Thriller", "War", "Mystery", "Horror")) {
            assertFalse(
                "Expected Animation + Family + $bad to be rejected",
                DiscoveryAndLanguageHelper.isKidsSafe(
                    MediaItem(id = "bad_$bad", title = "Mixed", type = MediaType.MOVIE, ageRating = null, genres = listOf("Animation", "Family", bad))
                )
            )
        }

        // Blocked age rating ALWAYS wins over Animation / Family / Kids genres
        assertFalse(
            DiscoveryAndLanguageHelper.isKidsSafe(
                MediaItem(id = "r_fam", title = "Mature Family", type = MediaType.MOVIE, ageRating = "R", genres = listOf("Animation", "Family", "Kids"))
            )
        )
        assertFalse(
            DiscoveryAndLanguageHelper.isKidsSafe(
                MediaItem(id = "pg13_fam", title = "Teen Family", type = MediaType.MOVIE, ageRating = "PG-13", genres = listOf("Animation", "Family"))
            )
        )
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
