package com.quern.app.data.local

import com.quern.app.data.rankPlaybackSourcesWithMemory
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodecLearningTest {

    private fun stream(
        id: String,
        title: String,
        subtitle: String? = null,
        badges: List<String> = emptyList(),
        sizeBytes: Long? = 4_000_000_000L
    ) = StreamSource(
        id = id,
        title = title,
        subtitle = subtitle,
        url = "https://example.com/stream/$id.mkv",
        providerName = "Example Addon",
        origin = SourceOrigin.ADDON,
        qualityBadges = badges,
        isCached = true,
        sizeBytes = sizeBytes,
        addonId = "com.example.addon"
    )

    @Test
    fun extractsNormalizedCodecAndFormatTags() {
        val dvHevc = stream(
            id = "1",
            title = "Example 4K",
            subtitle = "Movie.2025.2160p.WEB-DL.DV.HEVC.TrueHD.Atmos.mkv",
            badges = listOf("4K", "Dolby Vision", "HEVC")
        )
        assertEquals(setOf("DV", "HEVC", "ATMOS", "4K"), CodecLearning.extractCodecTags(dvHevc))

        val av1HdrPlus = stream(
            id = "2",
            title = "Example 4K AV1",
            subtitle = "Movie.2025.2160p.AV1.HDR10+.DTS-HD.REMUX.mkv"
        )
        assertEquals(setOf("HDR10+", "AV1", "REMUX", "DTS", "4K"), CodecLearning.extractCodecTags(av1HdrPlus))
    }

    @Test
    fun distinguishesDecoderErrorsFromNetworkAndPlaceholderErrors() {
        assertTrue(CodecLearning.isCodecOrFormatError("ERROR_CODE_DECODER_INIT_FAILED"))
        assertTrue(CodecLearning.isCodecOrFormatError("ERROR_CODE_DECODING_FAILED"))
        assertTrue(CodecLearning.isCodecOrFormatError("ERROR_CODE_AUDIO_TRACK_INIT_FAILED"))
        assertTrue(CodecLearning.isCodecOrFormatError("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED"))

        assertFalse(CodecLearning.isCodecOrFormatError("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT"))
        assertFalse(CodecLearning.isCodecOrFormatError("ERROR_CODE_IO_BAD_HTTP_STATUS"))
        assertFalse(CodecLearning.isCodecOrFormatError("SHORT_DURATION_PLACEHOLDER"))
        assertFalse(CodecLearning.isCodecOrFormatError(null))
    }

    @Test
    fun failingCodecDropsInRankingAcrossAllMoviesWhileSuspectStaysLast() {
        val dvStream = stream(
            id = "dv",
            title = "Example 4K DV",
            subtitle = "New.Movie.2026.2160p.DV.HEVC.mkv",
            badges = listOf("4K", "Dolby Vision", "HEVC")
        )
        val hdrHevcStream = stream(
            id = "hdr",
            title = "Example 4K HDR",
            subtitle = "New.Movie.2026.2160p.HDR.HEVC.mkv",
            badges = listOf("4K", "HDR", "HEVC")
        )
        val h264Stream = stream(
            id = "h264",
            title = "Example 1080p",
            subtitle = "New.Movie.2026.1080p.x264.mkv",
            badges = listOf("1080p")
        )
        val suspect = stream(
            id = "suspect",
            title = "You must sign in",
            subtitle = null,
            badges = emptyList(),
            sizeBytes = null
        )

        // Device learned: 4K and HEVC work great, but Dolby Vision (DV) failed twice on this TV.
        val deviceStats = mapOf(
            "4K" to CodecStat(successes = 10, failures = 0),
            "HEVC" to CodecStat(successes = 8, failures = 0),
            "DV" to CodecStat(successes = 0, failures = 2)
        )

        val ranked = rankPlaybackSourcesWithMemory(
            sources = listOf(dvStream, suspect, h264Stream, hdrHevcStream),
            memory = emptyMap(), // brand-new movie with zero per-title history
            codecStats = deviceStats
        )

        // HDR+HEVC (boosted) -> H264 (neutral) -> DV (penalized across all movies) -> suspect (always last)
        assertEquals(listOf("hdr", "h264", "dv", "suspect"), ranked.map { it.id })
    }
}
