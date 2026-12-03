package com.quern.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpoilerShieldPolicyTest {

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
}
