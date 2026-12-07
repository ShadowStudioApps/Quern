package com.quern.app.data.plugins

import android.content.Context
import com.quern.app.BuildConfig
import com.quern.app.data.local.PluginDao
import com.quern.app.data.local.toDomain
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.InstalledPlugin
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import com.quern.app.domain.model.SubtitleTrack
import com.quern.app.domain.model.PluginValidationResult
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Coordinates lazy plugin execution for the Details screen only.
 *
 * - Zero work at app start, Home, Search, or Library.
 * - Lazily instantiates [PluginJsRuntime] (which binds the isolated `:plugin` process) ONLY when
 *   [pluginsEnabled] is true and at least one active plugin supports the title's [MediaType].
 * - Enforces an overall 8 s cap and per-plugin 6 s cap, emits streams progressively as each
 *   plugin completes, updates the circuit breaker on failures, and releases `:plugin` on
 *   [releaseSandbox] when Details closes.
 */
class PluginStreamRunner(
    private val context: Context?,
    private val pluginDao: PluginDao?,
    private val runtimeFactory: (() -> PluginJsRuntime)? = null,
    private val closeExecutor: (() -> Unit) -> Unit = { task ->
        sandboxCloseScope.launch { task() }
    }
) {
    private val runtimeLock = Any()
    private val runGeneration = AtomicLong(0L)
    @Volatile private var runtime: PluginJsRuntime? = null

    private val publicScriptClient: OkHttpClient by lazy { PluginFetchBridge.defaultClient() }
    private val debugLoopbackClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Runs active plugins supporting [detail.item.type] under an 8 s overall timeout, invoking
     * [onStreamsUpdated] progressively as each plugin returns streams.
     */
    suspend fun fetchStreamsProgressive(
        detail: MediaDetail,
        episode: Episode?,
        pluginsEnabled: Boolean,
        onStreamsUpdated: suspend (List<StreamSource>) -> Unit
    ) = withContext(Dispatchers.IO) {
        if (!pluginsEnabled) return@withContext
        val dao = pluginDao ?: return@withContext
        val mediaType = detail.item.type
        if (mediaType != MediaType.MOVIE && mediaType != MediaType.SERIES) return@withContext

        val myGeneration = runGeneration.get()
        val candidates = dao.getActiveRunnablePlugins()
            .map { it.toDomain() }
            .filter { mediaType in it.supportedTypes }
        if (candidates.isEmpty()) return@withContext

        val reposById = dao.getRepositories().associateBy { it.id }
        val request = PluginStreamRequest.forMedia(
            type = mediaType,
            tmdbId = detail.item.tmdbId,
            imdbId = detail.item.imdbId,
            title = detail.item.title,
            year = detail.item.year?.take(4)?.toIntOrNull(),
            season = episode?.seasonNumber,
            episode = episode?.episodeNumber
        )

        fun isStillCurrent(): Boolean = coroutineContext.isActive && runGeneration.get() == myGeneration

        val accumulated = ArrayList<StreamSource>()
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(OVERALL_TIMEOUT_MS)
        fun remainingMs() = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime())

        // Script downloads and evaluation share the overall budget. Let the runtime's own
        // evaluation timeout kill the sandbox and report whether the plugin ran out of time.
        run {
            for (plugin in candidates) {
                if (!isStillCurrent()) break
                val scriptBudgetMs = remainingMs()
                if (scriptBudgetMs < MIN_PLUGIN_START_BUDGET_MS) break

                val repoManifestUrl = reposById[plugin.repoId]?.manifestUrl ?: continue
                // A debug repository can persist across an update. Block it before reading its cache.
                if (!BuildConfig.DEBUG && PluginManifestValidator.validatePublicHttpsUrl(repoManifestUrl) == null) {
                    continue
                }
                // null = the shared deadline cut the download (not the plugin's fault);
                // Result(null) = the script could not be downloaded or failed validation.
                val fetched: Result<String?>? = withTimeoutOrNull(scriptBudgetMs) {
                    Result.success(resolveCachedOrFetchScript(plugin, repoManifestUrl))
                }
                val executionBudgetMs = remainingMs()
                if (!isStillCurrent() || fetched == null || executionBudgetMs <= 0) break
                val script = fetched.getOrNull()
                if (script == null) {
                    dao.recordPluginFailure(plugin.repoId, plugin.pluginId)
                    continue
                }

                val activeRuntime = getOrCreateRuntime(expectedGeneration = myGeneration) ?: break
                val perPluginTimeoutMs = minOf(PluginJsRuntime.DEFAULT_TIMEOUT_MS, executionBudgetMs)
                val hadFullBudget = perPluginTimeoutMs >= PluginJsRuntime.DEFAULT_TIMEOUT_MS
                val outcome = activeRuntime.evaluateStreams(
                    script = script,
                    declaredHosts = plugin.declaredHosts,
                    request = request,
                    timeoutMs = perPluginTimeoutMs
                )
                if (!isStillCurrent()) break

                when (outcome) {
                    is PluginExecutionResult.Success -> {
                        dao.resetPluginFailures(plugin.repoId, plugin.pluginId)
                        val mapped = toStreamSources(plugin, outcome.streams)
                        if (mapped.isNotEmpty()) {
                            accumulated.addAll(mapped)
                            onStreamsUpdated(accumulated.toList())
                        }
                    }
                    is PluginExecutionResult.TimedOut,
                    is PluginExecutionResult.Failed -> {
                        // Only blame the plugin when it had its full 6 s and the sandbox itself
                        // worked. A plugin that runs after a slow one gets the leftover budget, and
                        // must not be paused by the circuit breaker for that.
                        if (countsAsPluginFailure(outcome, hadFullBudget)) {
                            dao.recordPluginFailure(plugin.repoId, plugin.pluginId)
                        }
                    }
                }
            }
        }
    }

    /**
     * Invalidates any in-flight run via [runGeneration], detaches the runtime immediately, and
     * dispatches `close()` fire-and-forget off the main thread so BACK from Details never blocks
     * on `bindingLock` or binder `terminateProcess()`/`unbindService()`.
     */
    fun releaseSandbox() {
        val toClose = synchronized(runtimeLock) {
            runGeneration.incrementAndGet()
            val current = runtime
            runtime = null
            current
        }
        if (toClose != null) {
            closeExecutor { runCatching { toClose.close() } }
        }
    }

    internal fun currentGenerationForTest(): Long = runGeneration.get()

    internal fun getOrCreateRuntime(expectedGeneration: Long): PluginJsRuntime? {
        return synchronized(runtimeLock) {
            if (runGeneration.get() != expectedGeneration) return null
            runtime ?: (runtimeFactory?.invoke() ?: IsolatedQuickJsPluginRuntime(
                context = requireNotNull(context) { "Context required for default runtime" },
                callFactory = publicScriptClient
            )).also { runtime = it }
        }
    }

    private suspend fun resolveCachedOrFetchScript(
        plugin: InstalledPlugin,
        repoManifestUrl: String?
    ): String? {
        plugin.cachedScript?.takeIf { it.isNotBlank() }?.let { return it }

        val fetchTarget = resolveScriptFetchTarget(plugin.scriptUrl, repoManifestUrl) ?: return null
        val client = if (fetchTarget.useDebugLoopback) debugLoopbackClient else publicScriptClient
        val request = Request.Builder()
            .url(fetchTarget.url)
            .header("Accept", "application/javascript, text/javascript, text/plain")
            .get()
            .build()

        val bytes = try {
            client.newCall(request).readPluginResponse { response ->
                if (response.isSuccessful) readBoundedScript(response.body) else null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } ?: return null

        val validated = PluginManifestValidator.validateScriptBytes(bytes, plugin.scriptSha256)
        val scriptText = (validated as? PluginValidationResult.Valid)?.value ?: return null
        pluginDao?.updateCachedScript(plugin.repoId, plugin.pluginId, scriptText)
        return scriptText
    }

    private data class ScriptFetchTarget(val url: String, val useDebugLoopback: Boolean)

    private fun resolveScriptFetchTarget(scriptUrl: String, repoManifestUrl: String?): ScriptFetchTarget? {
        if (BuildConfig.DEBUG && !repoManifestUrl.isNullOrBlank()) {
            val repoUri = runCatching { URI(repoManifestUrl) }.getOrNull()
            if (repoUri != null && repoUri.scheme.equals("http", ignoreCase = true) && repoUri.host == "127.0.0.1") {
                val scriptPath = runCatching { URI(scriptUrl).rawPath }.getOrNull().orEmpty()
                if (scriptPath.isNotBlank()) {
                    val portPart = if (repoUri.port > 0) ":${repoUri.port}" else ""
                    return ScriptFetchTarget(
                        url = "http://127.0.0.1$portPart$scriptPath",
                        useDebugLoopback = true
                    )
                }
            }
        }
        val validPublic = PluginManifestValidator.validatePublicHttpsUrl(scriptUrl) ?: return null
        return ScriptFetchTarget(url = validPublic, useDebugLoopback = false)
    }

    private fun readBoundedScript(body: okhttp3.ResponseBody?): ByteArray? {
        if (body == null) return null
        val contentLength = body.contentLength()
        if (contentLength > PluginManifestValidator.MAX_SCRIPT_BYTES) return null
        val stream = body.byteStream()
        val buf = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read == -1) break
            total += read
            if (total > PluginManifestValidator.MAX_SCRIPT_BYTES) return null
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    companion object {
        const val OVERALL_TIMEOUT_MS: Long = 8_000L
        private const val MIN_PLUGIN_START_BUDGET_MS: Long = 1_500L

        /** Sandbox problems on the host side; never the plugin's fault. */
        private val INFRASTRUCTURE_ERRORS = setOf("SANDBOX_BIND_FAILED", "SANDBOX_CLOSED", "IPC_SEND_FAILED")

        /**
         * Whether a timeout or failure should count toward the plugin's circuit breaker: only when
         * the plugin had its full per-plugin budget and the failure came from the plugin itself.
         */
        internal fun countsAsPluginFailure(outcome: PluginExecutionResult, hadFullBudget: Boolean): Boolean =
            hadFullBudget && when (outcome) {
                is PluginExecutionResult.TimedOut -> true
                is PluginExecutionResult.Failed -> outcome.errorCode !in INFRASTRUCTURE_ERRORS
                is PluginExecutionResult.Success -> false
            }

        /**
         * Maps sanitized [PluginStreamResult] items into Quern [StreamSource] entries ready for
         * Details display, [SourceMemory] ranking, playback failover, and header passthrough.
         */
        fun toStreamSources(
            plugin: InstalledPlugin,
            results: List<PluginStreamResult>
        ): List<StreamSource> = results.mapIndexed { idx, stream ->
            val sizeLabel = formatSizeBytes(stream.sizeBytes)
            val badges = buildList {
                stream.quality?.let { add(it) }
                sizeLabel?.let { add(it) }
            }
            StreamSource(
                id = "plugin:${plugin.compositeId}:$idx:${stream.url.hashCode()}",
                title = stream.title,
                subtitle = sizeLabel,
                url = stream.url,
                headers = stream.headers,
                qualityBadges = badges,
                providerName = plugin.name,
                origin = SourceOrigin.PLUGIN,
                subtitles = stream.subtitles.mapIndexed { subIdx, sub ->
                    SubtitleTrack(
                        id = "plugin-sub:${plugin.compositeId}:$idx:$subIdx",
                        url = sub.url,
                        language = sub.language ?: "und",
                        label = sub.label ?: sub.language ?: "Subtitle"
                    )
                }
            )
        }

        internal fun formatSizeBytes(sizeBytes: Long?): String? {
            if (sizeBytes == null || sizeBytes <= 0L) return null
            val gb = sizeBytes / (1024.0 * 1024.0 * 1024.0)
            if (gb >= 1.0) return String.format(Locale.US, "%.2f GB", gb)
            val mb = sizeBytes / (1024.0 * 1024.0)
            return String.format(Locale.US, "%.0f MB", mb)
        }

        private val sandboxCloseScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
