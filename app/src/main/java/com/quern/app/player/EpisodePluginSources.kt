package com.quern.app.player

import com.quern.app.data.SourceStreamGuard
import com.quern.app.data.runSuspendCatching
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.StreamSource
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Only an actual switch requests plugins. Speculative outro preloads stay on the ordinary path. */
internal suspend fun episodePluginStreams(
    detail: MediaDetail,
    target: Episode,
    enabled: () -> Boolean,
    fetch: suspend (MediaDetail, Episode?, Boolean, suspend (List<StreamSource>) -> Unit) -> Unit,
    release: () -> Unit
): List<StreamSource> {
    if (!enabled()) return emptyList()
    var latest = emptyList<StreamSource>()
    try {
        runSuspendCatching {
            // The runner sends cumulative snapshots, including already validated subtitles.
            fetch(detail, target, true) { latest = it }
        }
        currentCoroutineContext().ensureActive()
        return if (enabled()) latest else emptyList()
    } finally {
        release()
    }
}

internal suspend fun <T : Any> resolveEpisodeSources(
    ordinary: List<StreamSource>,
    plugins: Deferred<List<StreamSource>>?,
    resolve: suspend (List<StreamSource>) -> T?
): T? {
    if (plugins == null) return resolve(ordinary)
    val usable = ordinary.any {
        (it.isDirectlyPlayable || it.needsDebridResolution) && !SourceStreamGuard.isSuspect(it, ordinary)
    }
    if (plugins.isCompleted || !usable) return resolve(ordinary + plugins.await())
    // Never hold up a usable source. After resolution fails, try plugins without counting failures twice.
    return resolve(ordinary) ?: resolve(plugins.await())
}

/** Late arrivals may extend the current queue but must not move its cursor or replace playback. */
internal fun PlaybackRequest.withEpisodePlugins(
    expectedSession: Long, targetId: String, plugins: List<StreamSource>
): PlaybackRequest {
    if (sessionId != expectedSession || episodeId != targetId || plugins.isEmpty()) return this
    val known = availableSources.mapTo(HashSet()) { it.id }
    val added = plugins.filter { known.add(it.id) }
    if (added.isEmpty()) return this
    return copy(
        availableSources = availableSources + added,
        failoverQueue = failoverQueue + added.filter { it.url != stream.url && it.id != stream.id },
        externalSubtitles = (externalSubtitles + added.flatMap { it.subtitles }).distinctBy { it.url }
    )
}
