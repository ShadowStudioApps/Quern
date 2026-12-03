package com.quern.app.data

import com.quern.app.data.local.CodecStat
import com.quern.app.domain.model.MaxResolutionCap
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HonestSourceInfoTest {

    private fun src(
        id: String,
        title: String,
        subtitle: String? = null,
        isCached: Boolean = true,
        origin: SourceOrigin = SourceOrigin.REAL_DEBRID,
        sizeBytes: Long? = null,
        qualityBadges: List<String> = emptyList()
    ) = StreamSource(
        id = id,
        title = title,
        subtitle = subtitle,
        url = "https://example.com/$id.mkv",
        providerName = "Example Addon",
        origin = origin,
        addonId = "example.addon",
        qualityBadges = qualityBadges,
        isCached = isCached,
        sizeBytes = sizeBytes
    )

    @Test
    fun extractBadgesParsesResolutionHdrAudioCodecAndSize() {
        val s = src(
            id = "s1",
            title = "Movie.2024.2160p.WEB-DL.DV.HDR10.HEVC.Atmos.DDP5.1",
            subtitle = "4.8 GB · Example Addon",
            isCached = true,
            sizeBytes = null
        )
        val b = HonestSourceInfo.extractBadges(s)
        assertTrue(b.isCached)
        assertEquals("4K", b.resolution)
        assertEquals("Dolby Vision", b.hdr)
        assertEquals("Atmos", b.audio)
        assertEquals("HEVC", b.codec)
        assertEquals("4.8 GB", b.sizeLabel)
    }

    @Test
    fun extractBadgesPrefersSizeBytesOverSubtitleText() {
        val s = src(
            id = "s2",
            title = "Show.S01E01.1080p.H264.AAC",
            subtitle = "999 MB",
            isCached = false,
            sizeBytes = 2L * 1024L * 1024L * 1024L
        )
        val b = HonestSourceInfo.extractBadges(s)
        assertFalse(b.isCached)
        assertEquals("1080p", b.resolution)
        assertNull(b.hdr)
        assertEquals("AAC", b.audio)
        assertEquals("H.264", b.codec)
        assertEquals("2.0 GB", b.sizeLabel)
    }

    @Test
    fun matchesDeviceFilterEnforcesResolutionDvRemuxAndCached() {
        val s4kDv = src("dv", "Movie.2160p.DV.HEVC")
        val s1080Remux = src("remux", "Movie.1080p.REMUX.HEVC")
        val s1080Uncached = src("uncached", "Movie.1080p.HEVC", isCached = false)
        val s1080Clean = src("clean", "Movie.1080p.HEVC", isCached = true)

        val filter = DeviceSourceFilter(
            maxResolutionCap = MaxResolutionCap.P1080,
            hideDolbyVision = true,
            hideRemux = true,
            cachedOnly = true
        )

        assertFalse(HonestSourceInfo.matchesDeviceFilter(s4kDv, filter))
        assertFalse(HonestSourceInfo.matchesDeviceFilter(s1080Remux, filter))
        assertFalse(HonestSourceInfo.matchesDeviceFilter(s1080Uncached, filter))
        assertTrue(HonestSourceInfo.matchesDeviceFilter(s1080Clean, filter))
    }

    @Test
    fun rankingDemotesSourcesOutsideDeviceFilterInsteadOfDroppingThem() {
        val s4kDv = src("dv", "Movie.2160p.DV.HEVC", isCached = true)
        val s1080 = src("sdr", "Movie.1080p.HEVC", isCached = true)

        val filter = DeviceSourceFilter(
            maxResolutionCap = MaxResolutionCap.P1080,
            hideDolbyVision = true
        )

        val ranked = rankPlaybackSourcesWithMemory(
            sources = listOf(s4kDv, s1080),
            preferredService = SourceOrigin.REAL_DEBRID,
            memory = emptyMap(),
            codecStats = emptyMap(),
            deviceFilter = filter
        )

        assertEquals(2, ranked.size)
        assertEquals("sdr", ranked.first().id)
        assertEquals("dv", ranked.last().id)
    }

    @Test
    fun explainSelectionReasonPrioritizesMemoryThenDeviceCompatibilityThenPreferredCached() {
        val sDv = src("dv", "Movie.2160p.DV.HEVC", isCached = true)
        val sSdr = src("sdr", "Movie.1080p.HEVC", isCached = true, origin = SourceOrigin.REAL_DEBRID)

        // 1. Worked before beats everything
        assertEquals(
            SourceSelectionReason.WORKED_BEFORE,
            HonestSourceInfo.explainSelectionReason(
                chosen = sSdr,
                allSources = listOf(sDv, sSdr),
                titleMemoryScore = 0.5,
                codecStats = emptyMap(),
                preferredService = SourceOrigin.REAL_DEBRID,
                deviceFilter = DeviceSourceFilter()
            )
        )

        // 2. Device compatible when another source was filtered out or failed on device
        assertEquals(
            SourceSelectionReason.DEVICE_COMPATIBLE,
            HonestSourceInfo.explainSelectionReason(
                chosen = sSdr,
                allSources = listOf(sDv, sSdr),
                titleMemoryScore = 0.0,
                codecStats = mapOf("DV" to CodecStat(successes = 0, failures = 2)),
                preferredService = SourceOrigin.REAL_DEBRID,
                deviceFilter = DeviceSourceFilter()
            )
        )

        // 3. Preferred cached debrid when no incompatibility
        assertEquals(
            SourceSelectionReason.PREFERRED_CACHED,
            HonestSourceInfo.explainSelectionReason(
                chosen = sSdr,
                allSources = listOf(sSdr),
                titleMemoryScore = 0.0,
                codecStats = emptyMap(),
                preferredService = SourceOrigin.REAL_DEBRID,
                deviceFilter = DeviceSourceFilter()
            )
        )

        // 4. Cached best quality when not preferred service
        assertEquals(
            SourceSelectionReason.CACHED_BEST_QUALITY,
            HonestSourceInfo.explainSelectionReason(
                chosen = sSdr,
                allSources = listOf(sSdr),
                titleMemoryScore = 0.0,
                codecStats = emptyMap(),
                preferredService = SourceOrigin.TORBOX,
                deviceFilter = DeviceSourceFilter()
            )
        )
    }
}
