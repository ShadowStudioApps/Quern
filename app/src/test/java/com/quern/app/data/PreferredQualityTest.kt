package com.quern.app.data

import com.quern.app.data.local.SourceMemoryEntity
import com.quern.app.domain.model.MaxResolutionCap
import com.quern.app.domain.model.PreferredQuality
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferredQualityTest {
    private fun source(
        id: String,
        title: String = "Movie $id",
        origin: SourceOrigin = SourceOrigin.ADDON,
        url: String? = "https://media.example/$id.mkv",
        cached: Boolean = true,
        addon: String? = null,
        badges: List<String> = emptyList()
    ) = StreamSource(
        id = id, title = title, providerName = "p", url = url, origin = origin,
        isCached = cached, sizeBytes = 1_000L, addonId = addon, qualityBadges = badges,
        infoHash = if (url == null) "hash-$id" else null
    )

    // Badges as the addon parser sets them; playback history is keyed by quality.
    private val uhd = source("4k", "Movie 2160p", badges = listOf("4K"))
    private val fhd = source("1080", "Movie 1080p", badges = listOf("1080p"))
    private val hd = source("720", "Movie 720p", badges = listOf("720p"))
    private val sd = source("480", "Movie 480p", badges = listOf("480p"))

    private fun rank(
        sources: List<StreamSource>,
        filter: DeviceSourceFilter = DeviceSourceFilter(preferredQuality = PreferredQuality.HIGHEST),
        memory: Map<Triple<String, String, String>, SourceMemoryEntity> = emptyMap(),
        preferredAddonId: String? = null
    ) = rankPlaybackSourcesWithMemory(
        sources = sources,
        memory = memory,
        deviceFilter = filter,
        preferredAddonId = preferredAddonId
    ).map { it.id }

    private fun history(source: StreamSource, successes: Int, failures: Int): Map<Triple<String, String, String>, SourceMemoryEntity> {
        val key = sourceMemoryKey(source)
        return mapOf(key to SourceMemoryEntity("t", key.first, key.second, key.third, successes, failures, 0L))
    }

    @Test
    fun highestListsTheLargestResolutionFirst() {
        val unknown = source("unknown", "Movie")
        assertEquals(listOf("4k", "1080", "720", "480", "unknown"), rank(listOf(sd, unknown, hd, uhd, fhd)))
    }

    @Test
    fun aChosenQualityComesFirstThenLowerThenHigher() {
        val filter = DeviceSourceFilter(preferredQuality = PreferredQuality.P1080)
        assertEquals(listOf("1080", "720", "480", "4k"), rank(listOf(uhd, sd, hd, fhd), filter))
    }

    @Test
    fun resolutionOutranksHistoryAndTheSeriesAddon() {
        val remembered = source("1080", "Movie 1080p", addon = "a", badges = listOf("1080p"))
        val order = rank(
            listOf(remembered, uhd),
            memory = history(remembered, successes = 5, failures = 0),
            preferredAddonId = "a"
        )
        assertEquals(listOf("4k", "1080"), order)
    }

    @Test
    fun aSourceThatKeepsFailingLosesToALowerQuality() {
        assertEquals(listOf("4k", "1080"), rank(listOf(fhd, uhd), memory = history(uhd, successes = 0, failures = 1)))
        assertEquals(listOf("1080", "4k"), rank(listOf(uhd, fhd), memory = history(uhd, successes = 0, failures = 2)))
    }

    @Test
    fun aStatedPixelCountBeatsA4kName() {
        val names = listOf("Movie.1080p.UHD.BluRay", "Movie 4K Remastered 1080p")
        names.forEach { assertEquals(it, 1080, HonestSourceInfo.resolutionHeight(source("x", it))) }
        assertEquals(2160, HonestSourceInfo.resolutionHeight(source("x", "Movie UHD BluRay")))
        assertEquals(2160, HonestSourceInfo.resolutionHeight(source("x", "Movie.2160p.UHD")))
    }

    @Test
    fun aSourceThatStillHasToDownloadLosesToAReadyOne() {
        val marked = source("marked", "Movie 2160p [XY download]")
        val hourglass = source("hourglass", "⏳ Movie 2160p")
        val uncachedHash = source("hash", "Movie 2160p", url = null, cached = false)
        assertEquals("1080", rank(listOf(marked, hourglass, uncachedHash, fhd)).first())
        assertTrue(HonestSourceInfo.isReady(source("web", "Movie 1080p WEB-DL download")))
        assertFalse(HonestSourceInfo.isReady(marked))
    }

    @Test
    fun theDeviceCapStillWins() {
        val filter = DeviceSourceFilter(
            maxResolutionCap = MaxResolutionCap.P1080,
            preferredQuality = PreferredQuality.HIGHEST
        )
        assertEquals(listOf("1080", "720", "4k"), rank(listOf(uhd, hd, fhd), filter))
    }

    @Test
    fun aPersonalServerWithoutAResolutionIsNotDemoted() {
        val server = source("server", "Movie", origin = SourceOrigin.JELLYFIN)
        assertEquals(listOf("server", "1080"), rank(listOf(fhd, server)))
    }

    @Test
    fun withoutAPreferenceTheOrderIsUnchanged() {
        assertEquals(listOf("720", "4k"), rank(listOf(hd, uhd), DeviceSourceFilter()))
    }

    @Test
    fun onlyAReadySourceOfTheWantedQualityEndsTheWaitEarly() {
        val highest = DeviceSourceFilter(preferredQuality = PreferredQuality.HIGHEST)
        assertTrue(HonestSourceInfo.isAtPreferredQuality(uhd, highest))
        assertFalse(HonestSourceInfo.isAtPreferredQuality(fhd, highest))
        assertFalse(HonestSourceInfo.isAtPreferredQuality(source("x", "⏳ Movie 2160p"), highest))
        assertTrue(HonestSourceInfo.isAtPreferredQuality(fhd, DeviceSourceFilter(preferredQuality = PreferredQuality.P1080)))
    }
}
