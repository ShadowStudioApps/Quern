package com.quern.app.data

import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayStartPolicyTest {
    private fun source(
        url: String? = "https://media.example/a.mkv",
        size: Long? = 1_000L,
        addon: String? = "a",
        hash: String? = null
    ) = StreamSource(
        id = "s", title = "t", providerName = "p", url = url, infoHash = hash, sizeBytes = size,
        origin = SourceOrigin.ADDON, addonId = addon
    )

    @Test
    fun onlyAReadyRealLookingSourceFromTheChosenAddonStartsEarly() {
        assertTrue(PlayStartPolicy.canStartEarly(source(), null))
        assertTrue(PlayStartPolicy.canStartEarly(source(), "a"))
        assertFalse(PlayStartPolicy.canStartEarly(source(), "b"))
        assertFalse(PlayStartPolicy.canStartEarly(source(url = null, hash = "abc"), null))
        assertFalse(PlayStartPolicy.canStartEarly(source(size = null), null))
        assertFalse(PlayStartPolicy.canStartEarly(null, null))
    }

    @Test
    fun theSeriesAddonOnlyHoldsTheStartUntilItAnswers() {
        val other = source(addon = "b")
        assertFalse(PlayStartPolicy.canStartEarly(other, PlayStartPolicy.pendingAddon("a", listOf(other))))
        assertTrue(PlayStartPolicy.canStartEarly(other, PlayStartPolicy.pendingAddon("a", listOf(other, source()))))
    }

    @Test
    fun startsAfterTheGracePeriodWithoutWaitingForSlowSources() = runBlocking {
        var clock = 0L
        var checks = 0
        PlayStartPolicy.await(
            finished = { ++checks > 1_000 },
            readyEarly = { true },
            graceMs = 300L,
            now = { clock.also { clock += 100L } }
        )
        assertTrue("checked $checks times", checks < 10)
    }

    @Test
    fun waitsLongerWhileTheBestSourceIsBelowThePreferredQuality() = runBlocking {
        var clock = 0L
        var checks = 0
        PlayStartPolicy.await(
            finished = { ++checks > 1_000 },
            readyEarly = { true },
            graceMs = 300L,
            atPreferredQuality = { false },
            lowerQualityGraceMs = 1_000L,
            now = { clock.also { clock += 100L } }
        )
        assertTrue("checked $checks times", checks in 10..20)
    }

    @Test
    fun aSourceThatStopsQualifyingRestartsTheWait() = runBlocking {
        var clock = 0L
        var checks = 0
        PlayStartPolicy.await(
            finished = { checks >= 6 },
            readyEarly = { ++checks % 2 == 1 },
            graceMs = 300L,
            now = { clock.also { clock += 100L } }
        )
        assertTrue(checks >= 6)
    }
}
