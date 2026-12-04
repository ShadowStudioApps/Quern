package com.quern.app.ui.screens

import com.quern.app.data.DiscoveryAndLanguageHelper
import com.quern.app.domain.model.Episode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpoilerShieldPolicyTest {

    private val ep1 = Episode(
        id = "tt1234567:1:1",
        seasonNumber = 1,
        episodeNumber = 1,
        title = "The Secret Revealed",
        overview = "The detective discovers the hidden vault beneath the harbor."
    )
    private val ep2 = Episode(
        id = "tt1234567:1:2",
        seasonNumber = 1,
        episodeNumber = 2,
        title = "Aftermath",
        overview = "The crew races to escape before dawn."
    )
    private val ep3 = Episode(
        id = "tt1234567:1:3",
        seasonNumber = 1,
        episodeNumber = 3,
        title = "Crossroads",
        overview = "An unexpected ally arrives."
    )
    private val episodes = listOf(ep1, ep2, ep3)

    @Test
    fun masksOnlyUnwatchedEpisodesWhenEnabled() {
        val watched = setOf("tt1234567:1:1", "tt1234567:1:2")
        assertFalse(SpoilerShieldPolicy.shouldMaskEpisode(false, "tt1234567:1:3", watched))
        assertFalse(SpoilerShieldPolicy.shouldMaskEpisode(true, "tt1234567:1:2", watched))
        assertTrue(SpoilerShieldPolicy.shouldMaskEpisode(true, "tt1234567:1:3", watched))
    }

    @Test
    fun safeEpisodeTitleReplacesUnwatchedTitleWithGenericNumber() {
        val watched = setOf("tt1234567:1:1")
        assertEquals(
            "Episode 2",
            SpoilerShieldPolicy.safeEpisodeTitle(
                hideSpoilers = true,
                episodeId = "tt1234567:1:2",
                episodeNumber = 2,
                originalTitle = "The Final Betrayal",
                watchedEpisodeIds = watched,
                isArabic = false
            )
        )
        assertEquals(
            "الحلقة 2",
            SpoilerShieldPolicy.safeEpisodeTitle(
                hideSpoilers = true,
                episodeId = "tt1234567:1:2",
                episodeNumber = 2,
                originalTitle = "The Final Betrayal",
                watchedEpisodeIds = watched,
                isArabic = true
            )
        )
        assertEquals(
            "Pilot",
            SpoilerShieldPolicy.safeEpisodeTitle(
                hideSpoilers = true,
                episodeId = "tt1234567:1:1",
                episodeNumber = 1,
                originalTitle = "Pilot",
                watchedEpisodeIds = watched,
                isArabic = false
            )
        )
    }

    @Test
    fun previouslyOnWithSpoilerShieldShowsRecapWhenActiveProfileWatchedExactPreviousEpisode() {
        val records = listOf(
            EpisodeWatchRecord(
                profileId = "profile_a",
                contentId = ep1.id,
                episodeId = ep1.id,
                positionMs = 2_800_000L,
                durationMs = 3_000_000L // ~93.3% -> watched
            )
        )
        val watched = SpoilerShieldPolicy.watchedEpisodeIdsForProfile("profile_a", records)
        val previous = DiscoveryAndLanguageHelper.findPreviousEpisode(episodes, ep2)

        val recap = SpoilerShieldPolicy.resolvePreviouslyOnRecap(
            previousEpisode = previous,
            hideSpoilers = true,
            watchedEpisodeIds = watched
        )

        assertNotNull(recap)
        assertEquals(1, recap!!.seasonNumber)
        assertEquals(1, recap.episodeNumber)
        assertEquals(ep1.title, recap.title)
        assertEquals(ep1.overview, recap.synopsis)
    }

    @Test
    fun previouslyOnWithSpoilerShieldHidesRecapWhenPartiallyWatchedUnwatchedOrOtherProfileOnly() {
        val previous = DiscoveryAndLanguageHelper.findPreviousEpisode(episodes, ep2)

        // 1. Partially watched by active profile (50% and 91% are below the 92% watched threshold)
        val partialRecords = listOf(
            EpisodeWatchRecord(
                profileId = "profile_a",
                contentId = ep1.id,
                episodeId = ep1.id,
                positionMs = 1_500_000L,
                durationMs = 3_000_000L
            ),
            EpisodeWatchRecord(
                profileId = "profile_a",
                contentId = ep1.id,
                episodeId = ep1.id,
                positionMs = 2_730_000L,
                durationMs = 3_000_000L // 91%
            )
        )
        val partialWatched = SpoilerShieldPolicy.watchedEpisodeIdsForProfile("profile_a", partialRecords)
        assertNull(
            SpoilerShieldPolicy.resolvePreviouslyOnRecap(
                previousEpisode = previous,
                hideSpoilers = true,
                watchedEpisodeIds = partialWatched
            )
        )

        // 2. Unwatched by active profile
        assertNull(
            SpoilerShieldPolicy.resolvePreviouslyOnRecap(
                previousEpisode = previous,
                hideSpoilers = true,
                watchedEpisodeIds = emptySet()
            )
        )

        // 3. Watched only by another profile
        val otherProfileRecords = listOf(
            EpisodeWatchRecord(
                profileId = "profile_b",
                contentId = ep1.id,
                episodeId = ep1.id,
                positionMs = 2_950_000L,
                durationMs = 3_000_000L
            )
        )
        val activeProfileWatched = SpoilerShieldPolicy.watchedEpisodeIdsForProfile("profile_a", otherProfileRecords)
        assertTrue(activeProfileWatched.isEmpty())
        assertNull(
            SpoilerShieldPolicy.resolvePreviouslyOnRecap(
                previousEpisode = previous,
                hideSpoilers = true,
                watchedEpisodeIds = activeProfileWatched
            )
        )

        // 4. Active profile watched S1E1, viewing S1E3 whose previous episode is unwatched S1E2
        val ep1OnlyWatched = setOf(ep1.id)
        val previousForEp3 = DiscoveryAndLanguageHelper.findPreviousEpisode(episodes, ep3)
        assertNull(
            SpoilerShieldPolicy.resolvePreviouslyOnRecap(
                previousEpisode = previousForEp3,
                hideSpoilers = true,
                watchedEpisodeIds = ep1OnlyWatched
            )
        )
    }

    @Test
    fun switchingProfilesUpdatesPreviouslyOnCardReactively() = runBlocking {
        val activeProfile = MutableStateFlow("profile_a")
        val allHistoryByProfile = mapOf(
            "profile_a" to MutableStateFlow(
                listOf(
                    EpisodeWatchRecord(
                        profileId = "profile_a",
                        contentId = ep1.id,
                        episodeId = ep1.id,
                        positionMs = 2_900_000L,
                        durationMs = 3_000_000L
                    )
                )
            ),
            "profile_b" to MutableStateFlow(
                listOf(
                    EpisodeWatchRecord(
                        profileId = "profile_b",
                        contentId = ep1.id,
                        episodeId = ep1.id,
                        positionMs = 600_000L, // only 20% watched
                        durationMs = 3_000_000L
                    )
                )
            )
        )
        val watchedFlow = SpoilerShieldPolicy.observeWatchedEpisodeIds(
            activeProfileId = activeProfile,
            observeProfileRecords = { pid -> allHistoryByProfile[pid] ?: MutableStateFlow(emptyList()) }
        )
        val previous = DiscoveryAndLanguageHelper.findPreviousEpisode(episodes, ep2)

        // Profile A watched S1E1 -> recap visible
        val watchedA = watchedFlow.first()
        val recapA = SpoilerShieldPolicy.resolvePreviouslyOnRecap(previous, hideSpoilers = true, watchedEpisodeIds = watchedA)
        assertNotNull(recapA)
        assertEquals(ep1.title, recapA!!.title)
        assertEquals(ep1.overview, recapA.synopsis)

        // Switch to Profile B (only partially watched S1E1) -> recap hidden
        activeProfile.value = "profile_b"
        val watchedB = watchedFlow.first()
        val recapB = SpoilerShieldPolicy.resolvePreviouslyOnRecap(previous, hideSpoilers = true, watchedEpisodeIds = watchedB)
        assertNull(recapB)

        // Switch back to Profile A -> recap visible again
        activeProfile.value = "profile_a"
        val watchedABack = watchedFlow.first()
        val recapABack = SpoilerShieldPolicy.resolvePreviouslyOnRecap(previous, hideSpoilers = true, watchedEpisodeIds = watchedABack)
        assertNotNull(recapABack)
        assertEquals(ep1.title, recapABack!!.title)
    }

    @Test
    fun disablingSpoilerShieldPreservesExistingPreviouslyOnBehavior() {
        val previous = DiscoveryAndLanguageHelper.findPreviousEpisode(episodes, ep2)

        val recap = SpoilerShieldPolicy.resolvePreviouslyOnRecap(
            previousEpisode = previous,
            hideSpoilers = false,
            watchedEpisodeIds = emptySet()
        )

        assertNotNull(recap)
        assertEquals(ep1.title, recap!!.title)
        assertEquals(ep1.overview, recap.synopsis)
    }
}
