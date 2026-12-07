package com.quern.app.ui.screens

import com.quern.app.data.plugins.PluginExecutionResult
import com.quern.app.data.plugins.PluginJsRuntime
import com.quern.app.data.plugins.PluginStreamRequest
import com.quern.app.data.plugins.PluginStreamRunner
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailSectionPlaceholderPolicyTest {

    @Test
    fun castPlaceholderReservesSpaceOnlyWhileLoadingWithEmptyCast() {
        assertTrue(DetailSectionPlaceholderPolicy.shouldShowCastPlaceholder(isLoading = true, cast = emptyList()))
        assertFalse(DetailSectionPlaceholderPolicy.shouldShowCastPlaceholder(isLoading = false, cast = emptyList()))
        assertFalse(DetailSectionPlaceholderPolicy.shouldShowCastPlaceholder(isLoading = true, cast = listOf("Actor A")))
        assertFalse(DetailSectionPlaceholderPolicy.shouldShowCastPlaceholder(isLoading = false, cast = listOf("Actor A")))
    }

    @Test
    fun moreLikeThisPlaceholderReservesSpaceUntilRecommendationsSettle() {
        val sample = listOf(MediaItem(id = "tmdb:movie:1", title = "One", type = MediaType.MOVIE))
        assertTrue(
            DetailSectionPlaceholderPolicy.shouldShowMoreLikeThisPlaceholder(
                recommendationsLoaded = false,
                recommendations = emptyList()
            )
        )
        assertFalse(
            DetailSectionPlaceholderPolicy.shouldShowMoreLikeThisPlaceholder(
                recommendationsLoaded = true,
                recommendations = emptyList()
            )
        )
        assertFalse(
            DetailSectionPlaceholderPolicy.shouldShowMoreLikeThisPlaceholder(
                recommendationsLoaded = false,
                recommendations = sample
            )
        )
        assertFalse(
            DetailSectionPlaceholderPolicy.shouldShowMoreLikeThisPlaceholder(
                recommendationsLoaded = true,
                recommendations = sample
            )
        )
    }

    @Test
    fun releaseSandboxReturnsWithoutBlockingAndAllowsImmediateFreshRuntime() {
        val closeStarted = CountDownLatch(1)
        val allowCloseFinish = CountDownLatch(1)
        val closeFinished = CountDownLatch(1)

        fun newRuntime(): PluginJsRuntime = object : PluginJsRuntime {
            override suspend fun evaluateStreams(
                script: String,
                declaredHosts: List<String>,
                request: PluginStreamRequest,
                timeoutMs: Long
            ): PluginExecutionResult = PluginExecutionResult.Success(emptyList(), sandboxPid = -1)

            override fun close() {
                closeStarted.countDown()
                allowCloseFinish.await(2, TimeUnit.SECONDS)
                closeFinished.countDown()
            }
        }

        val runner = PluginStreamRunner(
            context = null,
            pluginDao = null,
            runtimeFactory = ::newRuntime
        )
        val gen0 = runner.currentGenerationForTest()
        val firstRuntime = runner.getOrCreateRuntime(gen0)!!

        // releaseSandbox() must return immediately without waiting on slow close()
        val startNs = System.nanoTime()
        runner.releaseSandbox()
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue("releaseSandbox blocked for ${elapsedMs}ms", elapsedMs < 200L)
        assertTrue("Background close should start", closeStarted.await(2, TimeUnit.SECONDS))

        // While old close() is still blocked in the background, a new Details open gets a fresh runtime safely
        val gen1 = runner.currentGenerationForTest()
        val secondRuntime = runner.getOrCreateRuntime(gen1)!!
        assertNotSame(firstRuntime, secondRuntime)

        allowCloseFinish.countDown()
        assertTrue(closeFinished.await(2, TimeUnit.SECONDS))
    }

    @Test
    fun seriesWithAllEmptyEpisodesAfterLoadingShowsRetryState() {
        val sampleEp = listOf(Episode(id = "tt1:1:1", seasonNumber = 1, episodeNumber = 1, title = "Pilot"))
        assertTrue(
            DetailSectionPlaceholderPolicy.shouldShowEpisodesEmptyRetry(
                type = MediaType.SERIES,
                isLoading = false,
                episodes = emptyList()
            )
        )
        assertFalse(
            DetailSectionPlaceholderPolicy.shouldShowEpisodesEmptyRetry(
                type = MediaType.SERIES,
                isLoading = true,
                episodes = emptyList()
            )
        )
        assertFalse(
            DetailSectionPlaceholderPolicy.shouldShowEpisodesEmptyRetry(
                type = MediaType.SERIES,
                isLoading = false,
                episodes = sampleEp
            )
        )
        assertFalse(
            DetailSectionPlaceholderPolicy.shouldShowEpisodesEmptyRetry(
                type = MediaType.MOVIE,
                isLoading = false,
                episodes = emptyList()
            )
        )
    }
}
