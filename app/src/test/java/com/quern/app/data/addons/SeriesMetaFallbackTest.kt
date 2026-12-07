package com.quern.app.data.addons

import com.quern.app.domain.model.AddonManifest
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesMetaFallbackTest {

    private fun addon(id: String, priority: Int) = InstalledAddon(
        manifestUrl = "https://$id.example/manifest.json",
        baseUrl = "https://$id.example",
        manifest = AddonManifest(id = id, name = id),
        priority = priority
    )

    private fun seriesDetail(title: String, episodes: List<Episode> = emptyList()) = MediaDetail(
        item = MediaItem(id = "tt1234567", title = title, type = MediaType.SERIES),
        episodes = episodes
    )

    private fun ep(season: Int, episode: Int) = Episode(
        id = "tt1234567:$season:$episode",
        seasonNumber = season,
        episodeNumber = episode,
        title = "Episode $episode"
    )

    @Test
    fun higherPriorityAddonWithoutEpisodesLosesToLowerPriorityAddonWithEpisodes() = runBlocking {
        val high = addon("high", priority = 0)
        val low = addon("low", priority = 1)
        val lowEpisodes = listOf(ep(1, 1), ep(1, 2))

        val result = AddonRepository.fetchMetaFromAddons(
            enabledAddons = listOf(high, low),
            type = MediaType.SERIES,
            id = "tt1234567",
            timeoutMs = 1_000L
        ) { current ->
            when (current.manifest.id) {
                "high" -> seriesDetail("From High (empty)", emptyList())
                "low" -> seriesDetail("From Low (with episodes)", lowEpisodes)
                else -> null
            }
        }

        assertNotNull(result)
        assertEquals("From Low (with episodes)", result!!.item.title)
        assertEquals(2, result.episodes.size)
    }

    @Test
    fun timedOutAddonDoesNotBlockFasterAddon() = runBlocking {
        val slow = addon("slow", priority = 0)
        val fast = addon("fast", priority = 1)
        val fastEpisodes = listOf(ep(1, 1))

        val startMs = System.currentTimeMillis()
        val result = AddonRepository.fetchMetaFromAddons(
            enabledAddons = listOf(slow, fast),
            type = MediaType.SERIES,
            id = "tt1234567",
            timeoutMs = 200L
        ) { current ->
            when (current.manifest.id) {
                "slow" -> {
                    delay(5_000L)
                    seriesDetail("Too Slow", listOf(ep(1, 1)))
                }
                "fast" -> {
                    delay(25L)
                    seriesDetail("Fast Addon", fastEpisodes)
                }
                else -> null
            }
        }
        val elapsedMs = System.currentTimeMillis() - startMs

        assertNotNull(result)
        assertEquals("Fast Addon", result!!.item.title)
        assertEquals(1, result.episodes.size)
        assertTrue("Expected timeout to prevent waiting 5s, took ${elapsedMs}ms", elapsedMs < 1_500L)
    }

    @Test
    fun allEmptyAddonsFallBackToFirstNonNullOrNull() = runBlocking {
        val a = addon("a", priority = 0)
        val b = addon("b", priority = 1)

        val emptyMeta = AddonRepository.fetchMetaFromAddons(
            enabledAddons = listOf(a, b),
            type = MediaType.SERIES,
            id = "tt1234567",
            timeoutMs = 500L
        ) { current ->
            if (current.manifest.id == "a") seriesDetail("Meta Only", emptyList()) else null
        }
        assertNotNull(emptyMeta)
        assertTrue(emptyMeta!!.episodes.isEmpty())

        val allNull = AddonRepository.fetchMetaFromAddons(
            enabledAddons = listOf(a, b),
            type = MediaType.SERIES,
            id = "tt1234567",
            timeoutMs = 500L
        ) { null }
        assertNull(allNull)
    }
}
