package com.quern.app.data.plugins

import com.quern.app.domain.model.MediaType
import kotlinx.serialization.Serializable

/**
 * Input passed to a v1 plugin's `getStreams(request)` entry point.
 */
@Serializable
data class PluginStreamRequest(
    val contractVersion: Int = 1,
    val type: String,
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null
) {
    companion object {
        fun forMedia(
            type: MediaType,
            tmdbId: Int?,
            imdbId: String?,
            title: String,
            year: Int?,
            season: Int? = null,
            episode: Int? = null
        ): PluginStreamRequest = PluginStreamRequest(
            contractVersion = 1,
            type = if (type == MediaType.SERIES) "series" else "movie",
            tmdbId = tmdbId,
            imdbId = imdbId,
            title = title,
            year = year,
            season = if (type == MediaType.SERIES) season else null,
            episode = if (type == MediaType.SERIES) episode else null
        )
    }
}

/**
 * Outcome of executing a single plugin script through [PluginJsRuntime].
 */
sealed interface PluginExecutionResult {
    data class Success(
        val streams: List<PluginStreamResult>,
        val sandboxPid: Int
    ) : PluginExecutionResult

    data class TimedOut(
        val elapsedMs: Long,
        val sandboxPid: Int
    ) : PluginExecutionResult

    data class Failed(
        val errorCode: String,
        val message: String,
        val sandboxPid: Int = -1
    ) : PluginExecutionResult
}

/**
 * Abstraction over the plugin JavaScript execution runtime.
 * Implementations must enforce the 6 s wall-clock timeout, 16 MB JS heap limit,
 * host-restricted `quernFetch`, and output sanitization.
 */
interface PluginJsRuntime : AutoCloseable {
    /**
     * Executes [script] with [request], allowing `quernFetch` only to [declaredHosts].
     */
    suspend fun evaluateStreams(
        script: String,
        declaredHosts: List<String>,
        request: PluginStreamRequest,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): PluginExecutionResult

    /**
     * Releases sandbox resources (e.g. unbinds and terminates the `:plugin` process).
     */
    override fun close()

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 6_000L
        const val DEFAULT_MEMORY_LIMIT_BYTES: Long = 16L * 1024L * 1024L
        const val DEFAULT_MAX_STACK_BYTES: Long = 512L * 1024L
    }
}
