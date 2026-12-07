package com.quern.app.data.plugins

import com.quern.app.domain.model.InstalledPlugin
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginStreamRunnerTest {

    @Test
    fun countsAsPluginFailure_onlyWithFullBudgetAndPluginFault() {
        val timedOut = PluginExecutionResult.TimedOut(elapsedMs = 6_000, sandboxPid = 1)
        val jsError = PluginExecutionResult.Failed("JS_ERROR", "boom")
        val bindFailed = PluginExecutionResult.Failed("SANDBOX_BIND_FAILED", "no bind")

        assertTrue(PluginStreamRunner.countsAsPluginFailure(timedOut, hadFullBudget = true))
        assertTrue(PluginStreamRunner.countsAsPluginFailure(jsError, hadFullBudget = true))
        // Leftover budget after a slow plugin: never the next plugin's fault.
        assertFalse(PluginStreamRunner.countsAsPluginFailure(timedOut, hadFullBudget = false))
        assertFalse(PluginStreamRunner.countsAsPluginFailure(jsError, hadFullBudget = false))
        // Host-side sandbox problems never count.
        assertFalse(PluginStreamRunner.countsAsPluginFailure(bindFailed, hadFullBudget = true))
    }

    @Test
    fun toStreamSources_mapsOriginHeadersQualitySizeAndSubtitles() {
        val plugin = InstalledPlugin(
            repoId = "com.example.repo",
            pluginId = "example_movies",
            name = "Example Movie Plugin",
            version = "1.0.0",
            scriptUrl = "https://example.com/plugins/example_movies.js",
            supportedTypes = listOf(MediaType.MOVIE),
            declaredHosts = listOf("cdn.example.com")
        )
        val sanitized = listOf(
            PluginStreamResult(
                title = "1080p Direct",
                url = "https://cdn.example.com/video/example.m3u8",
                headers = mapOf("Referer" to "https://example.com/", "User-Agent" to "Quern/1.0"),
                quality = "1080p",
                sizeBytes = 2_147_483_648L, // 2.00 GB
                subtitles = listOf(
                    PluginStreamSubtitle(
                        url = "https://cdn.example.com/subs/en.vtt",
                        language = "en",
                        label = "English"
                    )
                )
            )
        )

        val mapped = PluginStreamRunner.toStreamSources(plugin, sanitized)
        assertEquals(1, mapped.size)
        val s = mapped.single()
        assertEquals(SourceOrigin.PLUGIN, s.origin)
        assertEquals("Example Movie Plugin", s.providerName)
        assertEquals("https://cdn.example.com/video/example.m3u8", s.url)
        assertTrue(s.isDirectlyPlayable)
        assertEquals(mapOf("Referer" to "https://example.com/", "User-Agent" to "Quern/1.0"), s.headers)
        assertEquals(listOf("1080p", "2.00 GB"), s.qualityBadges)
        assertEquals(1, s.subtitles.size)
        assertEquals("https://cdn.example.com/subs/en.vtt", s.subtitles.single().url)
    }

    @Test
    fun releaseSandbox_invalidatesGenerationAndRefusesLateRuntimeCreation() {
        var createdCount = 0
        var closedCount = 0
        val fakeRuntime = object : PluginJsRuntime {
            override suspend fun evaluateStreams(
                script: String,
                declaredHosts: List<String>,
                request: PluginStreamRequest,
                timeoutMs: Long
            ): PluginExecutionResult = PluginExecutionResult.Success(emptyList(), sandboxPid = 1)
            override fun close() { closedCount++ }
        }
        val runner = PluginStreamRunner(
            context = null,
            pluginDao = null,
            runtimeFactory = {
                createdCount++
                fakeRuntime
            },
            closeExecutor = { it() }
        )

        val gen0 = runner.currentGenerationForTest()
        assertTrue(runner.getOrCreateRuntime(gen0) === fakeRuntime)
        assertEquals(1, createdCount)

        runner.releaseSandbox()
        assertEquals(1, closedCount)

        // A stale run using gen0 must NEVER respawn a runtime after releaseSandbox().
        assertTrue(runner.getOrCreateRuntime(gen0) == null)
        assertEquals(1, createdCount)

        // A fresh run using the new generation can create a runtime cleanly.
        val gen1 = runner.currentGenerationForTest()
        assertTrue(runner.getOrCreateRuntime(gen1) === fakeRuntime)
        assertEquals(2, createdCount)
    }
}
