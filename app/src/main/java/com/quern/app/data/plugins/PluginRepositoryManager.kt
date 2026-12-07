package com.quern.app.data.plugins

import androidx.room.withTransaction
import com.quern.app.data.local.QuernDatabase
import com.quern.app.data.local.SettingsStore
import com.quern.app.data.local.PluginSyncEntity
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
    val disclosureRevision: Long? = null,
    val accountGeneration: Long = 0,
    val etag: String? = null
) {
    val hostDisplay: String
        get() = runCatching { URI(manifestUrl).host }.getOrNull().orEmpty().ifBlank { manifestUrl }
}

data class PendingPluginDisclosure(val repoId: String, val url: String, val revision: Long)

sealed interface PluginRefreshOutcome {
    data class Updated(val repository: PluginRepository) : PluginRefreshOutcome
    data class NeedsHostApproval(val preview: PendingPluginRepoPreview) : PluginRefreshOutcome
}

/**
 * Manages user-installed plugin repositories and their plugins in Room.
 *
 * Fetches manifests on user action and when restoring accepted account repositories.
 */
class PluginRepositoryManager(
    private val database: QuernDatabase,
    private val settingsStore: SettingsStore
) {
    private val dao = database.pluginDao()
    private val accountGeneration = java.util.concurrent.atomic.AtomicLong()

    internal fun invalidateAccount() {
        accountGeneration.incrementAndGet()
        clearPendingCompanionUrl()
    }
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
    fun queueCompanionRepositoryUrl(url: String): Boolean {
        if (!pluginsEnabled()) return false
        val validUrl = PluginManifestValidator.validatePublicHttpsUrl(url) ?: return false
        _pendingCompanionUrl.value = validUrl
        return true
    }

    private fun pluginsEnabled() = settingsStore.settings.value.pluginsEnabled

    private fun disabledError() = IllegalStateException("Plugins are disabled")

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
            if (!pluginsEnabled()) return@withContext Result.failure(disabledError())
            val generation = accountGeneration.get()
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

            val (bytes, etag) = try {
                coroutineScope {
                    val call = client.newCall(request)
                    val cancelOnDisable = launch {
                        settingsStore.settings.first { !it.pluginsEnabled }
                        call.cancel()
                    }
                    try {
                        call.readPluginResponse { response ->
                            check(response.isSuccessful) { "HTTP ${response.code} fetching manifest" }
                            val bodyBytes = readBoundedManifest(response.body)
                                ?: error("Manifest exceeds the 256 KB size limit")
                            bodyBytes to response.header("ETag")
                        }
                    } finally {
                        cancelOnDisable.cancel()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                return@withContext Result.failure(error)
            }
            if (!pluginsEnabled()) return@withContext Result.failure(disabledError())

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
                    accountGeneration = generation,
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
                database.withTransaction {
                    val previous = records()[preview.manifest.id]
                    val pending = pendingRecords().firstOrNull {
                        it.repoId == preview.manifest.id && it.manifestUrl == preview.manifestUrl
                    }
                    if (preview.disclosureRevision != null) {
                        check(pending?.updatedAt == preview.disclosureRevision)
                    }
                    val now = nextTime(previous)
                    val repo = installValidated(preview, pending)
                    saveInstalled(repo.id, now, now)
                    repo
                }
            }
        }

    private suspend fun installValidated(preview: PendingPluginRepoPreview, desired: PluginSyncRecord?): PluginRepository {
        check(pluginsEnabled()) { "Plugins are disabled" }
        check(preview.accountGeneration == accountGeneration.get())
        val now = System.currentTimeMillis()
        val existingRepo = dao.getRepositoryById(preview.manifest.id)
        require(preview.existingRepoId == null || preview.existingRepoId == preview.manifest.id)
        require(dao.getRepositoryByUrl(preview.manifestUrl)?.id.let { it == null || it == preview.manifest.id })
        if (existingRepo != null) {
            require(isLoopbackDebugFixtureUrl(existingRepo.manifestUrl) == isLoopbackDebugFixtureUrl(preview.manifestUrl))
        }
        val existingRepos = dao.getRepositories()
        val nextPriority = existingRepo?.priority
            ?: ((existingRepos.maxOfOrNull { it.priority } ?: -1) + 1)

        val repoEntity = PluginRepositoryEntity(
            id = preview.manifest.id,
            manifestUrl = preview.manifestUrl,
            name = preview.manifest.name,
            version = preview.manifest.version,
            enabled = desired?.enabled ?: existingRepo?.enabled ?: true,
            priority = desired?.order ?: nextPriority,
            lastUpdatedAt = now,
            manifestEtag = preview.etag
        )

        val existingPlugins = dao.getPluginsForRepository(preview.manifest.id)
            .associateBy { it.pluginId }

        val choices = desired?.plugins.orEmpty().associateBy { it.pluginId }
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
                enabled = choices[entry.id]?.enabled ?: prev?.enabled ?: true,
                autoDisabled = if (versionChanged) false else (prev?.autoDisabled ?: false),
                consecutiveFailures = if (versionChanged) 0 else (prev?.consecutiveFailures ?: 0),
                priority = choices[entry.id]?.order ?: prev?.priority ?: idx
            )
        }

        dao.upsertRepository(repoEntity)
        dao.upsertPlugins(updatedPlugins)
        val keepIds = updatedPlugins.map { it.pluginId }
        if (keepIds.isNotEmpty()) {
            dao.deleteRemovedPlugins(preview.manifest.id, keepIds)
        }
        return repoEntity.toDomain()
    }

    /**
     * Re-fetches an installed repository's manifest. If the update declares any new hosts that
     * were not previously approved, returns [PluginRefreshOutcome.NeedsHostApproval] so the UI
     * shows the disclosure dialog before applying.
     */
    suspend fun refreshRepository(repoId: String): Result<PluginRefreshOutcome> =
        withContext(Dispatchers.IO) {
            if (!pluginsEnabled()) return@withContext Result.failure(disabledError())
            val repo = dao.getRepositoryById(repoId)
                ?: return@withContext Result.failure(IllegalArgumentException("Repository not found"))
            val preview = previewRepository(repo.manifestUrl).getOrElse {
                return@withContext Result.failure(it)
            }
            if (preview.addedHosts.isNotEmpty()) {
                Result.success(PluginRefreshOutcome.NeedsHostApproval(preview))
            } else {
                runCatching {
                    database.withTransaction {
                        val previous = records()[repoId]
                        val updated = installValidated(preview, null)
                        saveInstalled(repoId, nextTime(previous), previous?.acceptedAt)
                        PluginRefreshOutcome.Updated(updated)
                    }
                }
            }
        }

    suspend fun setRepositoryEnabled(repoId: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        database.withTransaction {
            dao.setRepositoryEnabled(repoId, enabled)
            markChanged(repoId)
        }
    }

    suspend fun setPluginEnabled(repoId: String, pluginId: String, enabled: Boolean) =
        withContext(Dispatchers.IO) {
            database.withTransaction {
                dao.setPluginEnabled(repoId, pluginId, enabled)
                markChanged(repoId)
            }
        }

    suspend fun moveRepository(repoId: String, delta: Int) = withContext(Dispatchers.IO) {
        database.withTransaction {
            val list = dao.getRepositories().toMutableList()
            val idx = list.indexOfFirst { it.id == repoId }
            val target = idx + delta
            if (idx < 0 || target !in list.indices) return@withTransaction
            val item = list.removeAt(idx)
            list.add(target, item)
            list.forEachIndexed { index, entity ->
                if (entity.priority != index) {
                    dao.setRepositoryPriority(entity.id, index)
                    markChanged(entity.id)
                }
            }
        }
    }

    suspend fun movePlugin(repoId: String, pluginId: String, delta: Int) = withContext(Dispatchers.IO) {
        database.withTransaction {
            val list = dao.getPluginsForRepository(repoId).toMutableList()
            val idx = list.indexOfFirst { it.pluginId == pluginId }
            val target = idx + delta
            if (idx < 0 || target !in list.indices) return@withTransaction
            val item = list.removeAt(idx)
            list.add(target, item)
            list.forEachIndexed { index, entity ->
                dao.setPluginPriority(repoId, entity.pluginId, index)
            }
            markChanged(repoId)
        }
    }

    suspend fun removeRepository(repoId: String) = withContext(Dispatchers.IO) {
        database.withTransaction {
            val previous = records()[repoId]
            val installedUrl = dao.getRepositoryById(repoId)?.manifestUrl
            if (previous != null && installedUrl?.let(::isLoopbackDebugFixtureUrl) != true) {
                save(PluginSyncRecord(repoId, nextTime(previous), deleted = true))
            }
            dao.deleteRepositoryAndPlugins(repoId)
        }
    }

    private fun nextTime(previous: PluginSyncRecord?) =
        maxOf(System.currentTimeMillis(), (previous?.updatedAt ?: 0L) + 1)

    private fun PluginSyncEntity.record() = PluginSync.json.decodeFromString<PluginSyncRecord>(payload)

    private suspend fun save(record: PluginSyncRecord, pending: Boolean = false) {
        dao.saveSyncRow(PluginSyncEntity(record.repoId, PluginSync.json.encodeToString(record), pending))
    }

    private suspend fun saveInstalled(id: String, time: Long, consent: Long?) {
        val repo = dao.getRepositoryById(id) ?: return
        val record = PluginSyncRecord.installed(repo, dao.getPluginsForRepository(id), time, consent)
        if (PluginSync.portable(record)) save(record)
    }

    private suspend fun markChanged(id: String) {
        val previous = records()[id]
        saveInstalled(id, nextTime(previous), previous?.acceptedAt)
    }

    private suspend fun records(): Map<String, PluginSyncRecord> {
        val rows = dao.syncRows().associate { it.repoId to it.record() }.toMutableMap()
        // Existing v6 installs have no recorded disclosure time.
        for (repo in dao.getRepositories()) {
            if (repo.id !in rows) {
                if (PluginManifestValidator.validatePublicHttpsUrl(repo.manifestUrl) == null) continue
                val record = PluginSyncRecord.installed(repo, dao.getPluginsForRepository(repo.id), repo.lastUpdatedAt, null)
                rows[repo.id] = record
                save(record)
            }
        }
        return rows
    }

    internal suspend fun syncPayload() = database.withTransaction {
        val cutoff = System.currentTimeMillis() - 60L * 24 * 60 * 60 * 1000
        val all = records()
        val expired = all.values.filter { it.deleted && it.updatedAt < cutoff }
        expired.forEach { dao.deleteSyncRow(it.repoId) }
        PluginSync.encode(all.values - expired.toSet())
    }

    internal suspend fun mergeSync(remote: List<PluginSyncRecord>) = database.withTransaction {
        val local = records()
        val merged = PluginSync.merge(local.values + remote)
        for ((id, winner) in merged) {
            if (winner == local[id]) continue
            val installed = dao.getRepositoryById(id)
            // Never replace an unrelated debug fixture with the same manifest ID.
            if (installed != null && isLoopbackDebugFixtureUrl(installed.manifestUrl)) {
                save(winner, pending = !winner.deleted)
                continue
            }
            if (winner.deleted) {
                dao.deleteRepositoryAndPlugins(id)
                save(winner)
            } else if (installed != null && installed.manifestUrl == winner.manifestUrl) {
                dao.setRepositoryEnabled(id, winner.enabled)
                dao.setRepositoryPriority(id, winner.order)
                winner.plugins.forEach { dao.applySyncedChoice(id, it.pluginId, it.enabled, it.order) }
                save(winner)
            } else {
                dao.deleteRepositoryAndPlugins(id)
                save(winner, pending = true)
            }
        }
    }

    private suspend fun pendingRecords() = dao.syncRows().filter { it.pending }.map { it.record() }

    val awaitingConsent = dao.observeSyncRows().map { rows ->
        rows.filter { it.pending }.map { it.record() }.filter { (it.acceptedAt ?: 0) <= 0 }
            .map { PendingPluginDisclosure(it.repoId, it.manifestUrl.orEmpty(), it.updatedAt) }
    }

    /** Retry unavailable manifests independently of server revisions and other account sections. */
    internal suspend fun restoreAccepted() {
        if (!pluginsEnabled()) return
        for (record in pendingRecords()) {
            if (!pluginsEnabled()) return
            if ((record.acceptedAt ?: 0) <= 0) continue
            if (dao.getRepositoryById(record.repoId)?.manifestUrl?.let(::isLoopbackDebugFixtureUrl) == true) continue
            val preview = previewRepository(record.manifestUrl ?: continue).getOrNull() ?: continue
            if (preview.manifest.id != record.repoId || preview.existingRepoId?.let { it != record.repoId } == true) continue
            database.withTransaction {
                if (pluginsEnabled() && preview.accountGeneration == accountGeneration.get() && record in pendingRecords()) {
                    installValidated(preview, record)
                    save(record)
                }
            }
        }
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
