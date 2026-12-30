package com.quern.app.player

import com.quern.app.data.PlayStartPolicy
import com.quern.app.data.rankPlaybackSourcesWithMemory
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import com.quern.app.domain.model.SubtitleTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class EpisodePluginSourcesTest {
    private val target = Episode("ep2", 1, 2, "Episode")
    private val detail = MediaDetail(MediaItem("series", "Test", MediaType.SERIES), episodes = listOf(target))
    private val sub = SubtitleTrack("sub", "https://example.com/sub", "en")
    private val plugin = StreamSource("p", "1080p", url = "https://example.com/p", providerName = "Test",
        origin = SourceOrigin.PLUGIN, subtitles = listOf(sub))
    private val ordinary = plugin.copy(id = "a", origin = SourceOrigin.ADDON, url = "https://example.com/a",
        subtitles = emptyList())

    @Test fun pluginOnlyEpisodeUsesTargetAndFinalSnapshot() = runBlocking {
        var releases = 0
        val streams = episodePluginStreams(detail, target, { true }, { media, episode, enabled, emit ->
            assertEquals(detail, media)
            assertEquals(target, episode)
            assertTrue(enabled)
            emit(listOf(plugin))
            emit(listOf(plugin, plugin.copy(id = "q", url = "https://example.com/q")))
        }, { releases++ })
        val ranked = rankPlaybackSourcesWithMemory(streams, emptyMap())
        assertEquals(2, ranked.size)
        assertEquals(plugin, ranked.first())
        assertEquals("q", PlayStartPolicy.alternatives(ranked, plugin.id, plugin.url).single().id)
        assertEquals(1, releases)
    }

    @Test fun disabledAndSafeModeNeverInvokeRunner() = runBlocking {
        var calls = 0
        val streams = episodePluginStreams(detail, target, { false }, { _, _, _, _ -> calls++ }, { calls++ })
        assertEquals(0, calls)
        assertTrue(streams.isEmpty())
    }

    @Test fun disablingDuringLookupDropsResults() = runBlocking {
        var enabled = true
        val streams = episodePluginStreams(detail, target, { enabled }, { _, _, _, emit ->
            emit(listOf(plugin))
            enabled = false
        }, {})
        assertTrue(streams.isEmpty())
    }

    @Test fun cancellingSwitchReleasesRunnerWithoutPublishing() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var released = false
        var published = false
        val job = launch {
            episodePluginStreams(detail, target, { true }, { _, _, _, _ ->
                started.complete(Unit)
                awaitCancellation()
            }, { released = true })
            published = true
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(released)
        assertFalse(published)
    }

    @Test fun readySourceDoesNotWaitForPlugins() = runBlocking {
        val pending = CompletableDeferred<List<StreamSource>>()
        val first = withTimeout(1000) {
            resolveEpisodeSources(listOf(ordinary), pending) { it.firstOrNull() }
        }
        assertEquals(ordinary, first)
        assertFalse(pending.isCompleted)
        pending.cancel()
    }

    @Test fun emptyAndFailedOrdinarySourcesWaitForPluginsOnce() = runBlocking {
        for (sources in listOf(emptyList(), listOf(ordinary))) {
            val pending = CompletableDeferred<List<StreamSource>>()
            val seen = mutableListOf<String>()
            val result = async {
                resolveEpisodeSources(sources, pending) { batch ->
                    seen.addAll(batch.map { it.id })
                    batch.firstOrNull { it.origin == SourceOrigin.PLUGIN }
                }
            }
            yield()
            assertFalse(result.isCompleted)
            pending.complete(listOf(plugin))
            assertEquals(plugin, result.await())
            assertEquals(sources.map { it.id } + plugin.id, seen)
        }
    }

    @Test fun lateResultsPreserveQueueAndIgnoreOtherSessions() {
        val backup = ordinary.copy(id = "b", url = "https://example.com/b")
        val playing = PlaybackRequest(contentId = target.id, episodeId = target.id, title = "Test", stream = ordinary,
            sessionId = 5, startPositionMs = 12000, availableSources = listOf(ordinary, backup),
            failoverQueue = listOf(backup))
        val batch = listOf(plugin, plugin)
        assertSame(playing, playing.withEpisodePlugins(4, target.id, batch))
        assertSame(playing, playing.withEpisodePlugins(5, "ep3", batch))
        val updated = playing.withEpisodePlugins(5, target.id, batch)
        assertEquals(ordinary, updated.stream)
        assertEquals(12000L, updated.startPositionMs)
        assertEquals(listOf(ordinary, backup, plugin), updated.availableSources)
        assertEquals(listOf(backup, plugin), updated.failoverQueue)
        assertEquals(listOf(sub), updated.externalSubtitles)
        assertSame(updated, updated.withEpisodePlugins(5, target.id, batch))
    }
}
