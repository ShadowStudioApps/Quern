package com.quern.app.data

import com.quern.app.domain.model.PreferredQuality
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceOrderTest {
    private fun source(
        id: String,
        addon: String,
        quality: String,
        name: String = addon,
        playable: Boolean = true
    ) = StreamSource(
        id = id, title = quality, subtitle = "Example.Show.S01E01.$quality.mkv", providerName = name,
        url = if (playable) "https://media.example/$id.mkv" else "", origin = SourceOrigin.ADDON,
        isCached = true, sizeBytes = 1_000L, addonId = addon, qualityBadges = listOf(quality)
    )

    private val small = source("small", "first", "720p")
    private val large = source("large", "second", "2160p")
    private val firstThenSecond = listOf(SourceOrder.addonKey("first", "first"), SourceOrder.addonKey("second", "second"))

    private fun ranked(sources: List<StreamSource>, order: List<String>) = rankPlaybackSourcesWithMemory(
        sources = sources,
        memory = emptyMap(),
        deviceFilter = DeviceSourceFilter(preferredQuality = PreferredQuality.HIGHEST, sourceOrder = order)
    ).map { it.id }

    @Test
    fun anEmptyOrderRanksByQualityAsBefore() {
        assertEquals(listOf("large", "small"), ranked(listOf(small, large), emptyList()))
    }

    @Test
    fun theFirstSourceWinsEvenAtALowerQuality() {
        assertEquals(listOf("small", "large"), ranked(listOf(large, small), firstThenSecond))
    }

    @Test
    fun qualityStillDecidesInsideOneSource() {
        val better = source("better", "first", "1080p")
        assertEquals(listOf("better", "small", "large"), ranked(listOf(small, large, better), firstThenSecond))
    }

    @Test
    fun aSourceThatMayNotPlayStillLoses() {
        val notice = source("notice", "first", "720p").copy(title = "Please sign in to configure", sizeBytes = null)
        assertEquals("large", ranked(listOf(notice, large), firstThenSecond).first())
    }

    @Test
    fun unlistedSourcesComeAfterListedOnes() {
        val other = source("other", "third", "2160p")
        assertEquals(listOf("small", "large", "other"), ranked(listOf(other, large, small), firstThenSecond))
    }

    @Test
    fun twoInstallsOfOneAddonStaySeparate() {
        val a = source("a", "same", "720p", name = "Setup A")
        val b = source("b", "same", "2160p", name = "Setup B")
        val order = listOf(SourceOrder.addonKey("same", "Setup A"), SourceOrder.addonKey("same", "Setup B"))
        assertEquals(listOf("a", "b"), ranked(listOf(b, a), order))
    }

    @Test
    fun aMediaServerHasItsOwnPlace() {
        val server = source("server", "x", "720p", name = "Home server").copy(addonId = null, origin = SourceOrigin.JELLYFIN)
        val order = listOf(SourceOrder.serverKey("Home server"), SourceOrder.addonKey("second", "second"))
        assertEquals(listOf("server", "large"), ranked(listOf(large, server), order))
    }

    @Test
    fun hiddenEntriesAreKeptWhenTheShownOnesMove() {
        assertEquals(listOf("b", "a", "off"), SourceOrder.merge(listOf("b", "a"), listOf("a", "off", "b")))
    }

    @Test
    fun playStartsEarlyOnlyFromTheFirstSource() {
        val required = SourceOrder.addonKey("first", "first")
        assertFalse(PlayStartPolicy.canStartEarly(large, preferredAddonId = null, requiredSourceKey = required))
        assertTrue(PlayStartPolicy.canStartEarly(small, preferredAddonId = null, requiredSourceKey = required))
        assertTrue(PlayStartPolicy.canStartEarly(large, preferredAddonId = null))
    }
}
