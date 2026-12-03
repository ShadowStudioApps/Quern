package com.quern.app.data.local

import com.quern.app.data.DeviceSourceFilter
import com.quern.app.data.rankPlaybackSourcesWithMemory
import com.quern.app.domain.model.MaxResolutionCap
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesPreferenceStoreTest {

    @Test
    fun storageKeyIsolatesProfilesAndSeries() {
        val k1 = SeriesPreferencePolicy.storageKey("profile_a", "tt1234567")
        val k2 = SeriesPreferencePolicy.storageKey("profile_b", "tt1234567")
        val k3 = SeriesPreferencePolicy.storageKey("profile_a", "tt7654321")
        assertNotEquals(k1, k2)
        assertNotEquals(k1, k3)
        assertEquals("profile_a::tt1234567", k1)
    }

    @Test
    fun mergePreservesUnrelatedFieldsAcrossUpdates() {
        val step1 = SeriesPreferencePolicy.mergeAudio(null, "ja", "Japanese 5.1", nowMs = 100L)
        assertEquals("ja", step1.audioLanguage)
        assertEquals("Japanese 5.1", step1.audioLabel)
        assertNull(step1.subtitleLanguage)

        val step2 = SeriesPreferencePolicy.mergeSubtitle(step1, disabled = false, language = "ar", label = "Arabic", nowMs = 200L)
        assertEquals("ja", step2.audioLanguage)
        assertEquals(false, step2.subtitlesDisabled)
        assertEquals("ar", step2.subtitleLanguage)

        val step3 = SeriesPreferencePolicy.mergePreferredAddon(step2, "example.addon.b", nowMs = 300L)
        assertEquals("ja", step3.audioLanguage)
        assertEquals("ar", step3.subtitleLanguage)
        assertEquals("example.addon.b", step3.preferredAddonId)

        val step4 = SeriesPreferencePolicy.mergeSubtitle(step3, disabled = true, language = null, label = null, nowMs = 400L)
        assertEquals(true, step4.subtitlesDisabled)
        assertNull(step4.subtitleLanguage)
        assertEquals("ja", step4.audioLanguage)
        assertEquals("example.addon.b", step4.preferredAddonId)
    }

    @Test
    fun rankingPrefersSeriesRememberedAddonWithoutOverridingDeviceFilter() {
        val addonA = StreamSource(
            id = "a",
            title = "Show.S01E02.1080p.HEVC",
            subtitle = null,
            url = "https://example.com/a.mkv",
            providerName = "Example Addon A",
            origin = SourceOrigin.REAL_DEBRID,
            addonId = "example.addon.a",
            isCached = true
        )
        val addonB = StreamSource(
            id = "b",
            title = "Show.S01E02.1080p.HEVC",
            subtitle = null,
            url = "https://example.com/b.mkv",
            providerName = "Example Addon B",
            origin = SourceOrigin.REAL_DEBRID,
            addonId = "example.addon.b",
            isCached = true
        )
        val addonB4k = StreamSource(
            id = "b4k",
            title = "Show.S01E02.2160p.DV.HEVC",
            subtitle = null,
            url = "https://example.com/b4k.mkv",
            providerName = "Example Addon B",
            origin = SourceOrigin.REAL_DEBRID,
            addonId = "example.addon.b",
            isCached = true
        )

        // Preferred addon B wins when both are compatible
        val rankedCompatible = rankPlaybackSourcesWithMemory(
            sources = listOf(addonA, addonB),
            memory = emptyMap(),
            preferredService = SourceOrigin.REAL_DEBRID,
            preferredAddonId = "example.addon.b"
        )
        assertEquals("b", rankedCompatible.first().id)

        // Device filter still protects against an incompatible 4K DV stream from preferred addon B
        val rankedFiltered = rankPlaybackSourcesWithMemory(
            sources = listOf(addonB4k, addonA),
            memory = emptyMap(),
            preferredService = SourceOrigin.REAL_DEBRID,
            deviceFilter = DeviceSourceFilter(maxResolutionCap = MaxResolutionCap.P1080, hideDolbyVision = true),
            preferredAddonId = "example.addon.b"
        )
        assertEquals("a", rankedFiltered.first().id)
        assertFalse(SeriesPreference(preferredAddonId = "example.addon.b").isEmpty)
        assertTrue(SeriesPreference().isEmpty)
    }
}
