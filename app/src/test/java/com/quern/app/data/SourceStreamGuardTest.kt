package com.quern.app.data

import com.quern.app.data.local.SourceMemoryDao
import com.quern.app.data.local.SourceMemoryEntity
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceStreamGuardTest {

    private fun stream(
        id: String,
        title: String = "Example Addon",
        subtitle: String? = null,
        url: String? = "https://example.com/video/$id.mp4",
        qualityBadges: List<String> = emptyList(),
        sizeBytes: Long? = null,
        isCached: Boolean = true,
        addonId: String? = "com.example.addon"
    ): StreamSource = StreamSource(
        id = id,
        title = title,
        subtitle = subtitle,
        url = url,
        providerName = "Example Addon",
        origin = SourceOrigin.ADDON,
        qualityBadges = qualityBadges,
        isCached = isCached,
        sizeBytes = sizeBytes,
        addonId = addonId
    )

    @Test
    fun detectsAllSuspectPhrasesCaseInsensitively() {
        val phrases = listOf(
            "You must sign in",
            "SIGN-IN required",
            "Please Login first",
            "Log in at example.com",
            "Configure addon in settings",
            "Addon Not Configured",
            "Subscription EXPIRED",
            "Invalid API key",
            "Unauthorized access",
            "Upgrade your plan",
            "Subscribe to unlock",
            "Error: unable to fetch",
            "No results found"
        )
        for (phrase in phrases) {
            assertTrue("Expected suspect in title: $phrase", SourceStreamGuard.isSuspectText(phrase))
            val inTitle = stream(id = "t", title = phrase, qualityBadges = listOf("1080p"), sizeBytes = 2_000_000_000L)
            val inSubtitle = stream(id = "s", title = "Example Addon", subtitle = phrase, qualityBadges = listOf("1080p"))
            assertTrue("Expected suspect stream (title): $phrase", SourceStreamGuard.isSuspectStreamText(inTitle))
            assertTrue("Expected suspect stream (subtitle): $phrase", SourceStreamGuard.isSuspectStreamText(inSubtitle))
        }
    }

    @Test
    fun doesNotFalsePositiveOnSubstringsLikeTerror() {
        val clean = stream(
            id = "clean",
            title = "Example Addon 1080p",
            subtitle = "Reign.of.Terror.2024.1080p.WEB-DL.mkv",
            qualityBadges = listOf("1080p"),
            sizeBytes = 3_500_000_000L
        )
        assertFalse(SourceStreamGuard.isSuspectStreamText(clean))
        assertFalse(SourceStreamGuard.isSuspect(clean, listOf(clean)))
    }

    @Test
    fun flagsMissingMetadataOnlyWhenSiblingStreamsHaveMetadata() {
        val barePlaceholder = stream(
            id = "bare",
            title = "Example Addon",
            subtitle = "Watch now"
        )
        val realWithSize = stream(
            id = "real",
            title = "Example Addon",
            subtitle = "Movie.2024.1080p.WEB-DL.mkv 4.2 GB",
            qualityBadges = listOf("1080p"),
            sizeBytes = 4_200_000_000L
        )

        // Alone (no sibling has metadata) -> not flagged by missing-metadata rule
        assertFalse(SourceStreamGuard.isSuspect(barePlaceholder, listOf(barePlaceholder)))

        // Alongside a real stream with metadata -> flagged as suspect
        assertTrue(SourceStreamGuard.isSuspect(barePlaceholder, listOf(barePlaceholder, realWithSize)))
        assertFalse(SourceStreamGuard.isSuspect(realWithSize, listOf(barePlaceholder, realWithSize)))
        assertEquals(setOf("bare"), SourceStreamGuard.findSuspectSourceIds(listOf(barePlaceholder, realWithSize)))
    }

    @Test
    fun rankingMovesSuspectStreamsToEndEvenWithHighSourceMemoryScore() {
        val placeholder = stream(
            id = "placeholder",
            title = "You must sign in",
            subtitle = "Sign in at https://example.com/auth",
            addonId = "com.example.placeholder"
        )
        val goodA = stream(
            id = "goodA",
            title = "Example Addon 1080p",
            subtitle = "Movie.2024.1080p.mkv 3.1 GB",
            qualityBadges = listOf("1080p"),
            sizeBytes = 3_100_000_000L,
            addonId = "com.example.good"
        )
        val goodB = stream(
            id = "goodB",
            title = "Example Addon 4K",
            subtitle = "Movie.2024.2160p.mkv 12.4 GB",
            qualityBadges = listOf("4K"),
            sizeBytes = 12_400_000_000L,
            addonId = "com.example.good2"
        )

        // Simulate the TV bug: placeholder previously got recorded with 10 successes in SourceMemory.
        val placeholderKey = sourceMemoryKey(placeholder)
        val goodBKey = sourceMemoryKey(goodB)
        val memory = mapOf(
            placeholderKey to SourceMemoryEntity(
                titleId = "title1",
                addonId = placeholderKey.first,
                quality = placeholderKey.second,
                service = placeholderKey.third,
                successes = 10,
                failures = 0,
                lastResultAt = 1000L,
                lastTitle = "You must sign in"
            ),
            goodBKey to SourceMemoryEntity(
                titleId = "title1",
                addonId = goodBKey.first,
                quality = goodBKey.second,
                service = goodBKey.third,
                successes = 2,
                failures = 0,
                lastResultAt = 900L,
                lastTitle = "Example Addon 4K"
            )
        )

        val ranked = rankPlaybackSourcesWithMemory(
            sources = listOf(placeholder, goodA, goodB),
            memory = memory
        )

        assertEquals(listOf("goodB", "goodA", "placeholder"), ranked.map { it.id })
    }

    @Test
    fun sanitizeTitleForMemoryStripsUrls() {
        val s = stream(
            id = "s",
            title = "You must sign in",
            subtitle = "Visit https://example.com/login?token=abc to continue"
        )
        val sanitized = SourceStreamGuard.sanitizeTitleForMemory(s)
        assertFalse(sanitized.contains("https://"))
        assertFalse(sanitized.contains("token=abc"))
        assertTrue(SourceStreamGuard.isSuspectText(sanitized))
    }

    @Test
    fun parseRuntimeMinutesHandlesCommonFormats() {
        assertEquals(124, SourceStreamGuard.parseRuntimeMinutes("124 min"))
        assertEquals(124, SourceStreamGuard.parseRuntimeMinutes("2h 4m"))
        assertEquals(120, SourceStreamGuard.parseRuntimeMinutes("2h"))
        assertEquals(45, SourceStreamGuard.parseRuntimeMinutes("45"))
        assertNull(SourceStreamGuard.parseRuntimeMinutes(null))
        assertNull(SourceStreamGuard.parseRuntimeMinutes(""))
        assertNull(SourceStreamGuard.parseRuntimeMinutes("0 min"))
    }

    @Test
    fun shortDurationRuleRejectsPlaceholderClipsFor20PlusMinTitles() {
        // 120-minute movie: 25% is 30 minutes, capped at 10 minutes
        assertTrue(SourceStreamGuard.isStreamDurationTooShort(30_000L, expectedRuntimeMinutes = 120))
        assertTrue(SourceStreamGuard.isStreamDurationTooShort(10 * 60_000L - 1, expectedRuntimeMinutes = 120))
        assertFalse(SourceStreamGuard.isStreamDurationTooShort(10 * 60_000L, expectedRuntimeMinutes = 120))
        // One part of a 140-minute episode split into several files
        assertFalse(SourceStreamGuard.isStreamDurationTooShort(30 * 60_000L, expectedRuntimeMinutes = 140))
        assertTrue(SourceStreamGuard.isStreamDurationTooShort(2 * 60_000L, expectedRuntimeMinutes = 140))
        assertFalse(SourceStreamGuard.isStreamDurationTooShort(118 * 60_000L, expectedRuntimeMinutes = 120))

        // 20-minute episode: 25% is 5 minutes (300,000 ms)
        assertTrue(SourceStreamGuard.isStreamDurationTooShort(4 * 60_000L, expectedRuntimeMinutes = 20))
        assertFalse(SourceStreamGuard.isStreamDurationTooShort(5 * 60_000L, expectedRuntimeMinutes = 20))

        // Under 20-minute short film -> never rejected by this rule
        assertFalse(SourceStreamGuard.isStreamDurationTooShort(30_000L, expectedRuntimeMinutes = 19))

        // Unknown runtime or unknown/live duration -> never rejected
        assertFalse(SourceStreamGuard.isStreamDurationTooShort(30_000L, expectedRuntimeMinutes = null))
        assertFalse(SourceStreamGuard.isStreamDurationTooShort(0L, expectedRuntimeMinutes = 120))
        assertFalse(SourceStreamGuard.isStreamDurationTooShort(-1L, expectedRuntimeMinutes = 120))
    }

    @Test
    fun successRecordingWaitsForRealPlaybackAndBlocksShortPlaceholders() {
        val movieDurMs = 120 * 60_000L
        assertFalse(SourceStreamGuard.shouldRecordPlaybackSuccess(5_000L, movieDurMs, 120))
        assertFalse(SourceStreamGuard.shouldRecordPlaybackSuccess(59_000L, movieDurMs, 120))
        assertTrue(SourceStreamGuard.shouldRecordPlaybackSuccess(60_000L, movieDurMs, 120))

        // Short 5-minute title (not subject to 20+ min check): 10% = 30 s
        val shortDurMs = 5 * 60_000L
        assertFalse(SourceStreamGuard.shouldRecordPlaybackSuccess(29_000L, shortDurMs, 5))
        assertTrue(SourceStreamGuard.shouldRecordPlaybackSuccess(30_000L, shortDurMs, 5))

        // Short placeholder video for a 100-min movie must NEVER record success
        assertFalse(SourceStreamGuard.shouldRecordPlaybackSuccess(60_000L, 65_000L, 100))
    }

    @Test
    fun effectiveStartPositionResetsFinishedTitlesAndPreservesPartial() {
        val durationMs = 100 * 60_000L // 100 min -> 92% is 92 min (5,520,000 ms)

        // None / zero / negative -> 0
        assertEquals(0L, SourceStreamGuard.effectiveStartPositionMs(0L, 0L))
        assertEquals(0L, SourceStreamGuard.effectiveStartPositionMs(0L, durationMs))
        assertEquals(0L, SourceStreamGuard.effectiveStartPositionMs(-5_000L, durationMs))

        // Partial -> saved position preserved
        assertEquals(25 * 60_000L, SourceStreamGuard.effectiveStartPositionMs(25 * 60_000L, durationMs))
        assertEquals(92 * 60_000L - 1L, SourceStreamGuard.effectiveStartPositionMs(92 * 60_000L - 1L, durationMs))
        assertFalse(SourceStreamGuard.isFinishedProgress(92 * 60_000L - 1L, durationMs))

        // Unknown duration with positive position -> saved position preserved
        assertEquals(12 * 60_000L, SourceStreamGuard.effectiveStartPositionMs(12 * 60_000L, 0L))

        // Finished (>= 92% of duration) -> 0
        assertTrue(SourceStreamGuard.isFinishedProgress(92 * 60_000L, durationMs))
        assertEquals(0L, SourceStreamGuard.effectiveStartPositionMs(92 * 60_000L, durationMs))
        assertEquals(0L, SourceStreamGuard.effectiveStartPositionMs(96 * 60_000L, durationMs))
        assertEquals(0L, SourceStreamGuard.effectiveStartPositionMs(durationMs, durationMs))
    }

    @Test
    fun startupCleanupDropsSuspectSuccessesAndKeepsCleanAndFailureRows() = runBlocking {
        val fakeDao = FakeSourceMemoryDao(
            mutableListOf(
                SourceMemoryEntity(
                    titleId = "t1", addonId = "a1", quality = "", service = "",
                    successes = 3, failures = 0, lastResultAt = 100L,
                    lastTitle = "Example Addon | You must sign in"
                ),
                SourceMemoryEntity(
                    titleId = "t2", addonId = "a2", quality = "", service = "",
                    successes = 1, failures = 0, lastResultAt = 200L,
                    lastTitle = "API key expired"
                ),
                SourceMemoryEntity(
                    titleId = "t3", addonId = "a3", quality = "", service = "",
                    successes = 0, failures = 2, lastResultAt = 300L,
                    lastTitle = "You must sign in"
                ),
                SourceMemoryEntity(
                    titleId = "t4", addonId = "a4", quality = "1080p", service = "",
                    successes = 4, failures = 0, lastResultAt = 400L,
                    lastTitle = "Example Addon | Movie.2024.1080p.mkv"
                )
            )
        )

        val removed = cleanupSuspectSourceMemoryEntries(fakeDao)

        assertEquals(2, removed)
        assertEquals(listOf("t3", "t4"), fakeDao.rows.map { it.titleId })
    }

    private class FakeSourceMemoryDao(
        val rows: MutableList<SourceMemoryEntity>
    ) : SourceMemoryDao() {
        override suspend fun forTitle(titleId: String): List<SourceMemoryEntity> =
            rows.filter { it.titleId == titleId }

        override suspend fun allWithSuccesses(): List<SourceMemoryEntity> =
            rows.filter { it.successes > 0 }

        override suspend fun delete(titleId: String, addonId: String, quality: String, service: String) {
            rows.removeAll {
                it.titleId == titleId && it.addonId == addonId && it.quality == quality && it.service == service
            }
        }

        override suspend fun insert(result: SourceMemoryEntity): Long {
            val exists = rows.any {
                it.titleId == result.titleId && it.addonId == result.addonId &&
                    it.quality == result.quality && it.service == result.service
            }
            if (exists) return -1L
            rows += result
            return rows.size.toLong()
        }

        override suspend fun increment(
            titleId: String, addonId: String, quality: String, service: String,
            successes: Int, failures: Int, at: Long, lastTitle: String
        ) {
            val idx = rows.indexOfFirst {
                it.titleId == titleId && it.addonId == addonId && it.quality == quality && it.service == service
            }
            if (idx >= 0) {
                val cur = rows[idx]
                rows[idx] = cur.copy(
                    successes = cur.successes + successes,
                    failures = cur.failures + failures,
                    lastResultAt = at,
                    lastTitle = if (lastTitle.isNotEmpty()) lastTitle else cur.lastTitle
                )
            }
        }

        override suspend fun prune() = Unit
    }
}
