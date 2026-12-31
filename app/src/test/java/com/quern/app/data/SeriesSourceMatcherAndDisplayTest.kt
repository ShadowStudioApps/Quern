package com.quern.app.data

import com.quern.app.data.local.NonSecretSettingsSnapshot
import com.quern.app.data.local.RememberedSeriesSource
import com.quern.app.data.local.SeriesPreference
import com.quern.app.data.local.SeriesPreferencePolicy
import com.quern.app.data.local.SourceMemoryEntity
import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.MaxResolutionCap
import com.quern.app.domain.model.PreferredQuality
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.SourceSelectionMode
import com.quern.app.domain.model.StreamSource
import com.quern.app.domain.model.SubtitleTrack
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesSourceMatcherAndDisplayTest {

    private fun stream(
        id: String,
        addonId: String? = "addon.a",
        providerName: String = "Provider A",
        title: String = "1080p",
        subtitle: String? = "Show.S01E02.1080p.WEB-DL.DDP5.1.H.264-GRP1.mkv",
        url: String? = "https://example.com/$id.mkv",
        infoHash: String? = null,
        isCached: Boolean = true,
        sizeBytes: Long? = 2L * 1024 * 1024 * 1024,
        badges: List<String> = emptyList(),
        fileName: String? = null,
        bingeGroup: String? = null,
        origin: SourceOrigin = SourceOrigin.ADDON,
        subtitles: List<SubtitleTrack> = emptyList()
    ) = StreamSource(
        id = id,
        title = title,
        subtitle = subtitle,
        url = url,
        infoHash = infoHash,
        providerName = providerName,
        origin = origin,
        qualityBadges = badges,
        isCached = isCached,
        sizeBytes = sizeBytes,
        subtitles = subtitles,
        addonId = addonId,
        fileName = fileName,
        bingeGroup = bingeGroup,
        sourceOrderKey = addonId
    )

    @Test
    fun `extractReleaseGroup parses valid suffixes and ignores tech tokens`() {
        assertEquals(
            "GRP1",
            SeriesSourceMatcher.extractReleaseGroup("Show.S01E01.2160p.WEB-DL.DDP5.1.DV.HDR.H.265-GRP1.mkv")
        )
        assertEquals(
            "GRP2",
            SeriesSourceMatcher.extractReleaseGroup("Show.S01E01.1080p.BluRay.x264-GRP2[tag].mkv")
        )
        assertEquals(
            "Team_A",
            SeriesSourceMatcher.extractReleaseGroup("Show.S01E01.1080p.WEB-DL-Team_A (2024).mp4")
        )
        assertNull(SeriesSourceMatcher.extractReleaseGroup("Show.S01E01.1080p.WEB-DL.mkv"))
        assertNull(SeriesSourceMatcher.extractReleaseGroup("Show.S01E01.1080p.x265.mkv"))
        assertNull(SeriesSourceMatcher.extractReleaseGroup("Show.S01E01.1080p.WEB-DL-1234.mkv"))
        assertNull(SeriesSourceMatcher.extractReleaseGroup("Show.S01E01.1080p-HDTV.mkv"))
        assertNull(SeriesSourceMatcher.extractReleaseGroup(null))
        assertNull(SeriesSourceMatcher.extractReleaseGroup("   "))
    }

    @Test
    fun `snapshotFrom requires addonId and captures metadata without URL`() {
        val noAddon = stream("s0", addonId = null)
        assertNull(SeriesSourceMatcher.snapshotFrom(noAddon))

        val s = stream(
            id = "s1",
            addonId = "addon.alpha",
            title = "4K DV",
            subtitle = null,
            fileName = "Show.S01E01.2160p.WEB-DL.DV.H.265-GRP1.mkv",
            bingeGroup = "alpha-2160p-dv",
            badges = listOf("4K", "DV")
        )
        val snap = SeriesSourceMatcher.snapshotFrom(s, nowMs = 42L)
        assertNotNull(snap)
        assertEquals("addon.alpha", snap!!.addonId)
        assertEquals("alpha-2160p-dv", snap.bingeGroup)
        assertEquals("4K", snap.resolution)
        assertEquals("Dolby Vision", snap.hdr)
        assertEquals("GRP1", snap.releaseGroup)
        assertEquals(42L, snap.updatedAt)
    }

    @Test
    fun `matchTier enforces bingeGroup then res hdr group then addon res`() {
        val remembered = RememberedSeriesSource(
            addonId = "addon.a",
            bingeGroup = "group-1",
            resolution = "4K",
            hdr = "Dolby Vision",
            releaseGroup = "GRP1"
        )
        val bingeMatch = stream(
            id = "t1",
            addonId = "addon.a",
            title = "1080p",
            fileName = "Show.S01E02.1080p.WEB-DL-OTHER.mkv",
            bingeGroup = "group-1"
        )
        val releaseMatch = stream(
            id = "t2",
            addonId = "addon.a",
            title = "4K DV",
            subtitle = null,
            fileName = "Show.S01E02.2160p.WEB-DL.DV.H.265-GRP1.mkv",
            badges = listOf("4K", "DV"),
            bingeGroup = "different"
        )
        val hdrMismatchFallsToRes = stream(
            id = "t3",
            addonId = "addon.a",
            title = "4K HDR",
            subtitle = null,
            fileName = "Show.S01E02.2160p.WEB-DL.HDR.H.265-GRP1.mkv",
            badges = listOf("4K", "HDR")
        )
        val otherAddon = stream(
            id = "t0",
            addonId = "addon.b",
            title = "4K DV",
            subtitle = null,
            fileName = "Show.S01E02.2160p.WEB-DL.DV.H.265-GRP1.mkv",
            bingeGroup = "group-1"
        )

        assertEquals(SeriesSourceMatcher.TIER_BINGE_GROUP, SeriesSourceMatcher.matchTier(bingeMatch, remembered))
        assertEquals(SeriesSourceMatcher.TIER_RELEASE_MATCH, SeriesSourceMatcher.matchTier(releaseMatch, remembered))
        assertEquals(SeriesSourceMatcher.TIER_ADDON_RESOLUTION, SeriesSourceMatcher.matchTier(hdrMismatchFallsToRes, remembered))
        assertEquals(SeriesSourceMatcher.TIER_NONE, SeriesSourceMatcher.matchTier(otherAddon, remembered))
    }

    @Test
    fun `stableStreamKeys stays constant when late sources insert above and handles duplicates`() {
        val original = listOf(stream("addonA_0"), stream("dup"), stream("dup"))
        val originalKeys = SeriesSourceMatcher.stableStreamKeys(original)
        assertEquals(listOf("addonA_0", "dup", "dup#2"), originalKeys)

        val withLateAbove = listOf(stream("addonB_0")) + original
        val updatedKeys = SeriesSourceMatcher.stableStreamKeys(withLateAbove)
        assertEquals(listOf("addonB_0", "addonA_0", "dup", "dup#2"), updatedKeys)
    }

    @Test
    fun `mergeRememberedSource sets preferredAddonId and clears isEmpty`() {
        val initial = SeriesPreference()
        assertTrue(initial.isEmpty)

        val remembered = RememberedSeriesSource(addonId = "addon.a", resolution = "1080p", updatedAt = 100L)
        val merged = SeriesPreferencePolicy.mergeRememberedSource(initial, remembered)
        assertFalse(merged.isEmpty)
        assertEquals("addon.a", merged.preferredAddonId)
        assertEquals(remembered, merged.rememberedSource)

        val unchanged = SeriesPreferencePolicy.mergeRememberedSource(merged, RememberedSeriesSource(addonId = "  "))
        assertEquals(merged, unchanged)
    }

    @Test
    fun `ranking prioritizes remembered match over source order and preferred quality`() {
        val remembered = RememberedSeriesSource(
            addonId = "addon.b",
            bingeGroup = "b-group",
            resolution = "1080p"
        )
        val preferredOther = stream(
            id = "a_4k",
            addonId = "addon.a",
            title = "4K HDR",
            subtitle = "Show.S01E02.2160p.WEB-DL.HDR.H.265-GRP9.mkv",
            badges = listOf("4K", "HDR")
        )
        val rememberedMatch = stream(
            id = "b_1080",
            addonId = "addon.b",
            title = "1080p",
            subtitle = "Show.S01E02.1080p.WEB-DL.H.264-GRP1.mkv",
            badges = listOf("1080p"),
            bingeGroup = "b-group"
        )

        val result = playbackRankingWithMemory(
            sources = listOf(preferredOther, rememberedMatch),
            memory = emptyMap(),
            deviceFilter = DeviceSourceFilter(
                preferredQuality = PreferredQuality.HIGHEST,
                sourceOrder = listOf("addon.a", "addon.b")
            ),
            rememberedSource = remembered
        )

        assertEquals("b_1080", result.sources.first().id)
        assertEquals("b_1080", result.matchedSourceId)
        assertEquals(SourceSelectionReason.SAME_AS_LAST_EPISODE, result.reason)
    }

    @Test
    fun `ranking never lets remembered match bypass device filter, known failures, suspect or unreadiness`() {
        val remembered = RememberedSeriesSource(
            addonId = "addon.b",
            bingeGroup = "b-group",
            resolution = "4K",
            hdr = "Dolby Vision"
        )
        val workingFallback = stream(
            id = "a_1080",
            addonId = "addon.a",
            title = "1080p",
            subtitle = "Show.S01E02.1080p.WEB-DL.H.264-GRP2.mkv",
            badges = listOf("1080p")
        )
        val filteredDv = stream(
            id = "b_dv",
            addonId = "addon.b",
            title = "4K DV",
            subtitle = "Show.S01E02.2160p.WEB-DL.DV.H.265-GRP1.mkv",
            badges = listOf("4K", "DV"),
            bingeGroup = "b-group"
        )
        val filteredResult = playbackRankingWithMemory(
            sources = listOf(filteredDv, workingFallback),
            memory = emptyMap(),
            deviceFilter = DeviceSourceFilter(hideDolbyVision = true, maxResolutionCap = MaxResolutionCap.P1080),
            rememberedSource = remembered
        )
        assertEquals("a_1080", filteredResult.sources.first().id)
        assertNull(filteredResult.matchedSourceId)

        val unready = stream(
            id = "b_uncached",
            addonId = "addon.b",
            title = "4K DV",
            subtitle = "⏳ Show.S01E02.2160p.WEB-DL.DV.H.265-GRP1.mkv",
            badges = listOf("4K", "DV"),
            bingeGroup = "b-group",
            isCached = false,
            url = null,
            infoHash = "abcdef1234567890"
        )
        val unreadyResult = playbackRankingWithMemory(
            sources = listOf(unready, workingFallback),
            memory = emptyMap(),
            rememberedSource = remembered
        )
        assertEquals("a_1080", unreadyResult.sources.first().id)
        assertNull(unreadyResult.matchedSourceId)

        val suspect = stream(
            id = "b_suspect",
            addonId = "addon.b",
            title = "Sign in required",
            subtitle = "Please sign in to your account to watch",
            sizeBytes = null,
            bingeGroup = "b-group"
        )
        val suspectResult = playbackRankingWithMemory(
            sources = listOf(suspect, workingFallback),
            memory = emptyMap(),
            rememberedSource = remembered
        )
        assertEquals("a_1080", suspectResult.sources.first().id)
        assertNull(suspectResult.matchedSourceId)

        val badKey = sourceMemoryKey(filteredDv)
        val knownBadMemory = mapOf(
            badKey to SourceMemoryEntity(
                titleId = "tt1",
                addonId = badKey.first,
                quality = badKey.second,
                service = badKey.third,
                successes = 0,
                failures = 2,
                lastResultAt = 1L
            )
        )
        val badResult = playbackRankingWithMemory(
            sources = listOf(filteredDv, workingFallback),
            memory = knownBadMemory,
            rememberedSource = remembered
        )
        assertEquals("a_1080", badResult.sources.first().id)
        assertNull(badResult.matchedSourceId)
    }

    @Test
    fun `PlayStartPolicy waits for remembered addon before early start`() {
        val otherBest = stream("other", addonId = "addon.other", badges = listOf("1080p"))
        val pending = PlayStartPolicy.pendingAddon("addon.remembered", listOf(otherBest))
        assertEquals("addon.remembered", pending)
        assertFalse(PlayStartPolicy.canStartEarly(otherBest, preferredAddonId = pending, requiredSourceKey = null))

        val rememberedArrived = stream("rem", addonId = "addon.remembered", badges = listOf("1080p"))
        val settled = PlayStartPolicy.pendingAddon("addon.remembered", listOf(otherBest, rememberedArrived))
        assertNull(settled)
        assertTrue(PlayStartPolicy.canStartEarly(otherBest, preferredAddonId = settled, requiredSourceKey = null))
    }

    @Test
    fun `SourceDisplayParser parses compact three lines and caps languages at three plus N`() {
        val s = stream(
            id = "full",
            providerName = "Provider One",
            title = "2160p HDR10+",
            subtitle = "Audio: EN, AR, ES, FR, DE\nShow.S01E01.2160p.WEB-DL.DDP5.1.HDR10+.H.265-GRP1.mkv",
            fileName = "Show.S01E01.2160p.WEB-DL.DDP5.1.HDR10+.H.265-GRP1.mkv",
            sizeBytes = 5L * 1024 * 1024 * 1024,
            badges = listOf("4K", "HDR10+")
        )
        val info = SourceDisplayParser.parse(s)
        assertFalse(info.useFallback)
        assertEquals("4K", info.resolution)
        assertEquals(listOf("HDR10+", "DD+ 5.1", "5.0 GB"), info.line1Meta)
        assertEquals("WEB-DL", info.sourceType)
        assertEquals("HEVC", info.codec)
        assertEquals(listOf("EN", "AR", "ES"), info.languages)
        assertEquals(2, info.overflowLanguageCount)
        assertEquals(listOf("EN", "AR", "ES", "+2"), info.languageTokens)
        assertEquals("Provider One", info.providerName)
        assertEquals("Show.S01E01.2160p.WEB-DL.DDP5.1.HDR10+.H.265-GRP1.mkv", info.fileName)
    }

    @Test
    fun `SourceDisplayParser avoids false languages and falls back cleanly for suspect text`() {
        val plain = stream(
            id = "plain",
            title = "1080p",
            subtitle = "This item is in it or on to go now",
            sizeBytes = null,
            badges = listOf("1080p")
        )
        val plainInfo = SourceDisplayParser.parse(plain)
        assertTrue(plainInfo.languages.isEmpty())

        val authError = stream(
            id = "err",
            title = "Account issue",
            subtitle = "Token expired\nPlease sign in again",
            sizeBytes = null
        )
        val errInfo = SourceDisplayParser.parse(authError, isSuspect = true)
        assertTrue(errInfo.useFallback)
        assertEquals("Account issue", errInfo.fallbackTitle)
        assertEquals("Token expired Please sign in again", errInfo.fallbackLine)
    }

    @Test
    fun `audio channels are not read from file sizes`() {
        val audio = SourceDisplayParser::extractAudioWithChannels
        assertEquals("AAC 2.0", audio("Show.S01E02.1080p.WEB-DL.AAC.2.0.x264-GRP.mkv 5.1 GB"))
        assertEquals("AAC", audio("AAC 5.1 GiB"))
        assertEquals("AAC", audio("AAC 15.1 GB"))
        assertNull(audio("1080p 7.1GB"))
        assertNull(audio("1080p 2.0 GB"))
    }

    @Test
    fun `audio channels are read from dot separated release names`() {
        val audio = SourceDisplayParser::extractAudioWithChannels
        assertEquals("DD+ 5.1", audio("Show.S01E02.1080p.DDP.5.1.H.264-GRP.mkv"))
        assertEquals("DD+ 5.1", audio("Show.S01E02.1080p.DDP5.1.H.264-GRP.mkv"))
        assertEquals("DD 5.1", audio("Show.S01E02.720p.AC3.5.1.x264-GRP.mkv"))
        assertEquals("AAC 2.0", audio("Show.S01E02.480p.AAC.2.0.x264-GRP.mkv"))
    }

    @Test
    fun `words from the title are not listed as languages`() {
        fun languages(name: String) = SourceDisplayParser.parse(
            stream("t", title = "1080p", subtitle = name, fileName = name)
        ).languages

        assertEquals(emptyList<String>(), languages("The.French.Dispatch.2021.1080p.WEB-DL.H.264-GRP.mkv"))
        assertEquals(emptyList<String>(), languages("Dan.in.Real.Life.2007.1080p.BluRay.x264-GRP.mkv"))
        assertEquals(emptyList<String>(), languages("The French Dispatch (2021) 1080p.mkv"))
        assertEquals(emptyList<String>(), languages("Dan in Real Life"))
        assertEquals(listOf("FR"), languages("Show.S01E02.FRENCH.1080p.WEB-DL.H.264-GRP.mkv"))
        assertEquals(listOf("FR"), languages("The.French.Dispatch.2021.TRUEFRENCH.1080p-GRP.mkv"))
        assertEquals(listOf("EN"), languages("Movie.2020.1080p.WEB-DL.ENG.H.264-GRP.mkv"))
        assertEquals(listOf("EN"), languages("Movie.2020.1080p.WEB-DL.eng.H.264-GRP.mkv"))
    }

    @Test
    fun `a language written beside the resolution on a plain line still counts`() {
        val info = SourceDisplayParser.parse(
            stream("t", title = "French 1080p", subtitle = "Arabic subtitles 1080p", fileName = null)
        )
        assertEquals(listOf("AR", "FR"), info.languages)
    }

    @Test
    fun `pickSecondaryChip enforces priority and at most one secondary chip`() {
        assertEquals(
            SourceSecondaryChip.MAY_NOT_PLAY,
            SourceDisplayParser.pickSecondaryChip(true, false, true, true, true)
        )
        assertEquals(
            SourceSecondaryChip.FILTERED_OUT,
            SourceDisplayParser.pickSecondaryChip(false, false, true, true, true)
        )
        assertEquals(
            SourceSecondaryChip.SAME_AS_LAST_EPISODE,
            SourceDisplayParser.pickSecondaryChip(false, true, true, true, true)
        )
        assertEquals(
            SourceSecondaryChip.RECOMMENDED,
            SourceDisplayParser.pickSecondaryChip(false, true, false, true, true)
        )
        assertEquals(
            SourceSecondaryChip.RESOLVE_VIA_DEBRID,
            SourceDisplayParser.pickSecondaryChip(false, true, false, false, true)
        )
        assertEquals(
            SourceSecondaryChip.NONE,
            SourceDisplayParser.pickSecondaryChip(false, true, false, false, false)
        )

        val plugin = stream("p", origin = SourceOrigin.PLUGIN, isCached = true)
        assertTrue(SourceDisplayParser.showReadyChip(plugin, isSuspect = false))
        assertTrue(SourceDisplayParser.showPluginChip(plugin))
        assertFalse(SourceDisplayParser.showReadyChip(plugin, isSuspect = true))
    }

    @Test
    fun `SourceSelectionMode defaults to CHOOSE_SOURCE and older snapshots omit it as null`() {
        assertEquals(SourceSelectionMode.CHOOSE_SOURCE, AppSettings().sourceSelectionMode)
        val json = Json { ignoreUnknownKeys = true }
        val snap = json.decodeFromString<NonSecretSettingsSnapshot>("""{"autoPlayNext":false}""")
        assertNull(snap.sourceSelectionMode)
        assertFalse(snap.autoPlayNext)
    }
}
