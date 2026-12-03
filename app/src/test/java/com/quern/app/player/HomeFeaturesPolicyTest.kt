package com.quern.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeaturesPolicyTest {

    @Test
    fun resolveWatchTogetherIncludesActiveAndValidCompanionsOnly() {
        val resolved = HomeFeaturesPolicy.resolveWatchTogetherProfileIds(
            activeProfileId = "p1",
            companionProfileIds = setOf("p1", "p2", "deleted_profile", "p3"),
            allProfileIds = setOf("p1", "p2", "p3")
        )
        assertEquals(listOf("p1", "p2", "p3"), resolved)
    }

    @Test
    fun toggleCompanionProfileAddsAndRemovesWithoutTouchingActive() {
        val s1 = HomeFeaturesPolicy.toggleCompanionProfile("p1", emptySet(), "p1")
        assertTrue(s1.isEmpty())

        val s2 = HomeFeaturesPolicy.toggleCompanionProfile("p1", s1, "p2")
        assertEquals(setOf("p2"), s2)

        val s3 = HomeFeaturesPolicy.toggleCompanionProfile("p1", s2, "p2")
        assertTrue(s3.isEmpty())
    }

    @Test
    fun finishEpisodeAndStopOverridesAutoPlayNext() {
        assertTrue(
            HomeFeaturesPolicy.shouldAutoPlayNextEpisode(
                autoPlaySettingEnabled = true,
                hasNextEpisode = true,
                nextEpisodeCancelled = false,
                finishEpisodeAndStop = false
            )
        )
        assertFalse(
            HomeFeaturesPolicy.shouldAutoPlayNextEpisode(
                autoPlaySettingEnabled = true,
                hasNextEpisode = true,
                nextEpisodeCancelled = false,
                finishEpisodeAndStop = true
            )
        )
    }
}
