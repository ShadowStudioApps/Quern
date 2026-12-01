package com.quern.app.data.plugins

import com.quern.app.BuildConfig
import com.quern.app.data.local.InstalledPluginEntity
import com.quern.app.data.local.PluginDao
import com.quern.app.data.local.PluginRepositoryEntity
import com.quern.app.data.local.toDomain
import com.quern.app.domain.model.InstalledPlugin
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.PluginManifest
import com.quern.app.domain.model.PluginRepository
import com.quern.app.domain.model.PluginValidationResult
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Preview of a validated v1 plugin repository manifest awaiting user confirmation in the
 * pre-enable disclosure dialog.
 */
data class PendingPluginRepoPreview(
    val manifestUrl: String,
    val manifest: PluginManifest,
    val existingRepoId: String? = null,
    val addedHosts: List<String> = emptyList(),
    val etag: String? = null
) {
    val hostDisplay: String
        get() = runCatching { URI(manifestUrl).host }.getOrNull().orEmpty().ifBlank { manifestUrl }
}

sealed interface PluginRefreshOutcome {
    data class Updated(val repository: PluginRepository) : PluginRefreshOutcome
    data class NeedsHostApproval(val preview: PendingPluginRepoPreview) : PluginRefreshOutcome
}

/**
 * Manages user-installed plugin repositories and their plugins in Room.
 *
 * Performs zero work at app startup: manifests are fetched only on explicit user action
 * (Add repository, Update repository, or phone companion submission).
 */
class PluginRepositoryManager(
    private val dao: PluginDao
) {
    private val publicHttpClient: OkHttpClient by lazy { PluginFetchBridge.defaultClient() }

    /**
     * Debug-only loopback client for local `adb reverse` UI verification (`http://127.0.0.1:<port>`).
     * Never used in release builds (`BuildConfig.DEBUG == false`).
     */
    private val debugLoopbackClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private val json = Json { ignoreUnknownKeys = true }

    val repositories: Flow<List<PluginRepository>> = dao.observeRepositories().map { list ->
        list.map { it.toDomain() }
    }

    val plugins: Flow<List<InstalledPlugin>> = dao.observePlugins().map { list ->
        list.map { it.toDomain() }
    }

    private val _pendingCompanionUrl = MutableStateFlow<String?>(null)
    val pendingCompanionUrl: StateFlow<String?> = _pendingCompanionUrl.asStateFlow()

    /** Called by the TV-only companion server when the user submits a repository URL from their phone. */
    fun queueCompanionRepositoryUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isNotEmpty()) {
            _pendingCompanionUrl.value = trimmed
        }
    }

    fun clearPendingCompanionUrl() {
        _pendingCompanionUrl.value = null
    }

    /**
     * Validates [rawUrl], fetches the manifest JSON (<= 256 KB), and validates it against v1 rules.
     * Does NOT save anything to Room until the user approves the disclosure dialog via
     * [confirmInstallRepository].
     */
    suspend fun previewRepository(rawUrl: String): Result<PendingPluginRepoPreview> =
        withContext(Dispatchers.IO) {
            val trimmed = rawUrl.trim()
            val isDebugLoopback = BuildConfig.DEBUG && isLoopbackDebugFixtureUrl(trimmed)
            val validatorUrl = if (isDebugLoopback) {
                "https://example.com/plugins.json"
            } else {
                PluginManifestValidator.validatePublicHttpsUrl(trimmed)
                    ?: return@withContext Result.failure(
                        IllegalArgumentException("Repository URL must be a valid https:// URL with a public hostname.")
                    )
            }

            val client = if (isDebugLoopback) debugLoopbackClient else publicHttpClient
            val request = Request.Builder()
                .url(trimmed)
                .header("Accept", "application/json")
                .get()
                .build()

            val (bytes, etag) = runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("HTTP ${response.code} fetching manifest")
                    }
                    val bodyBytes = readBoundedManifest(response.body)
                        ?: error("Manifest exceeds the 256 KB size limit")
                    bodyBytes to response.header("ETag")
                }
            }.getOrElse { err ->
                return@withContext Result.failure(err)
            }

            val manifest = when (val validated = PluginManifestValidator.validateManifest(bytes, validatorUrl)) {
                is PluginValidationResult.Valid -> validated.value
                is PluginValidationResult.Invalid -> {
                    return@withContext Result.failure(IllegalArgumentException(validated.message))
                }
            }

            val existing = dao.getRepositoryById(manifest.id) ?: dao.getRepositoryByUrl(trimmed)
            val existingHosts = if (existing != null) {
                dao.getPluginsForRepository(existing.id)
                    .flatMap { it.toDomain().declaredHosts }
                    .toSet()
            } else {
                emptySet()
            }
            val addedHosts = manifest.allDeclaredHosts.filter { it !in existingHosts }

            Result.success(
                PendingPluginRepoPreview(
                    manifestUrl = trimmed,
                    manifest = manifest,
                    existingRepoId = existing?.id,
                    addedHosts = addedHosts,
                    etag = etag
                )
            )
        }

    /**
     * Persists a user-approved repository preview and its plugins into Room.
     */
    suspend fun confirmInstallRepository(preview: PendingPluginRepoPreview): Result<PluginRepository> =
        withContext(Dispatchers.IO) {
            runCatching {
                val now = System.currentTimeMillis()
                val existingRepo = dao.getRepositoryById(preview.manifest.id)
                val existingRepos = dao.getRepositories()
                val nextPriority = existingRepo?.priority
                    ?: ((existingRepos.maxOfOrNull { it.priority } ?: -1) + 1)

                val repoEntity = PluginRepositoryEntity(
                    id = preview.manifest.id,
                    manifestUrl = preview.manifestUrl,
                    name = preview.manifest.name,
                    version = preview.manifest.version,
                    enabled = existingRepo?.enabled ?: true,
                    priority = nextPriority,
                    lastUpdatedAt = now,
                    manifestEtag = preview.etag
                )

                val existingPlugins = dao.getPluginsForRepository(preview.manifest.id)
                    .associateBy { it.pluginId }

                val updatedPlugins = preview.manifest.plugins.mapIndexed { idx, entry ->
                    val prev = existingPlugins[entry.id]
                    val versionChanged = prev != null &&
                        (prev.version != entry.version || prev.scriptUrl != entry.scriptUrl || prev.scriptSha256 != entry.sha256)
                    InstalledPluginEntity(
                        repoId = preview.manifest.id,
                        pluginId = entry.id,
                        name = entry.name,
                        version = entry.version,
                        scriptUrl = entry.scriptUrl,
                        scriptSha256 = entry.sha256,
                        typesJson = json.encodeToString(
                            entry.types.map { if (it == MediaType.SERIES) "series" else "movie" }
                        ),
                        hostsJson = json.encodeToString(entry.hosts),
                        cachedScript = if (versionChanged) null else prev?.cachedScript,
                        enabled = prev?.enabled ?: true,
                        autoDisabled = if (versionChanged) false else (prev?.autoDisabled ?: false),
                        consecutiveFailures = if (versionChanged) 0 else (prev?.consecutiveFailures ?: 0),
                        priority = prev?.priority ?: idx
                    )
                }

                dao.upsertRepository(repoEntity)
                dao.upsertPlugins(updatedPlugins)
                val keepIds = updatedPlugins.map { it.pluginId }
                if (keepIds.isNotEmpty()) {
                    dao.deleteRemovedPlugins(preview.manifest.id, keepIds)
                }
                repoEntity.toDomain()
            }
        }

    /**
     * Re-fetches an installed repository's manifest. If the update declares any new hosts that
     * were not previously approved, returns [PluginRefreshOutcome.NeedsHostApproval] so the UI
     * shows the disclosure dialog before applying.
     */
    suspend fun refreshRepository(repoId: String): Result<PluginRefreshOutcome> =
        withContext(Dispatchers.IO) {
            val repo = dao.getRepositoryById(repoId)
                ?: return@withContext Result.failure(IllegalArgumentException("Repository not found"))
            val preview = previewRepository(repo.manifestUrl).getOrElse {
                return@withContext Result.failure(it)
            }
            if (preview.addedHosts.isNotEmpty()) {
                Result.success(PluginRefreshOutcome.NeedsHostApproval(preview))
            } else {
                confirmInstallRepository(preview).map { PluginRefreshOutcome.Updated(it) }
            }
        }

    suspend fun setRepositoryEnabled(repoId: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        dao.setRepositoryEnabled(repoId, enabled)
    }

    suspend fun setPluginEnabled(repoId: String, pluginId: String, enabled: Boolean) =
        withContext(Dispatchers.IO) {
            dao.setPluginEnabled(repoId, pluginId, enabled)
        }

    suspend fun moveRepository(repoId: String, delta: Int) = withContext(Dispatchers.IO) {
        val list = dao.getRepositories().toMutableList()
        val idx = list.indexOfFirst { it.id == repoId }
        val target = idx + delta
        if (idx < 0 || target !in list.indices) return@withContext
        val item = list.removeAt(idx)
        list.add(target, item)
        list.forEachIndexed { index, entity ->
            dao.setRepositoryPriority(entity.id, index)
        }
    }

    suspend fun movePlugin(repoId: String, pluginId: String, delta: Int) = withContext(Dispatchers.IO) {
        val list = dao.getPluginsForRepository(repoId).toMutableList()
        val idx = list.indexOfFirst { it.pluginId == pluginId }
        val target = idx + delta
        if (idx < 0 || target !in list.indices) return@withContext
        val item = list.removeAt(idx)
        list.add(target, item)
        list.forEachIndexed { index, entity ->
            dao.setPluginPriority(repoId, entity.pluginId, index)
        }
    }

    suspend fun removeRepository(repoId: String) = withContext(Dispatchers.IO) {
        dao.deleteRepositoryAndPlugins(repoId)
    }

    private fun readBoundedManifest(body: okhttp3.ResponseBody?): ByteArray? {
        if (body == null) return null
        val contentLength = body.contentLength()
        if (contentLength > PluginManifestValidator.MAX_MANIFEST_BYTES) return null
        val stream = body.byteStream()
        val buf = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read == -1) break
            total += read
            if (total > PluginManifestValidator.MAX_MANIFEST_BYTES) return null
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun isLoopbackDebugFixtureUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme.equals("http", ignoreCase = true) && uri.host == "127.0.0.1"
    }
}
