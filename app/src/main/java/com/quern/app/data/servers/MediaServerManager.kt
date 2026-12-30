package com.quern.app.data.servers

import com.quern.app.data.local.MediaServerDao
import com.quern.app.data.runSuspendCatching
import com.quern.app.data.local.MediaServerEntity
import com.quern.app.data.local.SecureVault
import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaItem
import com.quern.app.data.SourceOrder
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaServerType
import com.quern.app.domain.model.StreamSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class MediaServerManager(
    private val dao: MediaServerDao,
    private val vault: SecureVault,
    private val jellyfinEmbyClient: JellyfinEmbyClient,
    private val plexClient: PlexClient,
    private val webDavClient: WebDavClient
) {
    private val authCache = AtomicReference<List<ServerCredential>?>(null)
    private val serverWrites = Mutex()

    // Called by OkHttp workers. Only a cold cache needs Room and the vault.
    internal fun credentials(): List<ServerCredential> = authCache.get() ?: runBlocking(Dispatchers.IO) {
        serverWrites.withLock {
            authCache.get() ?: run {
                val loaded = try {
                    getAllServers().mapNotNull { it.credential() }
                } catch (e: Exception) {
                    // Leave the cache cold for a retry. Never attach stale credentials on failure.
                    return@withLock emptyList()
                }
                authCache.compareAndSet(null, loaded)
                authCache.get().orEmpty()
            }
        }
    }

    internal suspend fun configuredOrigins(): Set<ServerOrigin> = dao.getAll().serverOrigins()

    internal fun clearCredentials() = authCache.set(emptyList())

    val servers: Flow<List<MediaServerConfig>> = dao.observeAll().map { entities ->
        entities.map { it.toConfig() }
    }.flowOn(Dispatchers.IO)

    suspend fun getAllServers(): List<MediaServerConfig> = withContext(Dispatchers.IO) {
        dao.getAll().map { it.toConfig() }
    }

    suspend fun getServerById(id: String): MediaServerConfig? =
        getAllServers().firstOrNull { it.id == id }

    fun clientFor(type: MediaServerType): MediaServerClient = when (type) {
        MediaServerType.JELLYFIN, MediaServerType.EMBY -> jellyfinEmbyClient
        MediaServerType.PLEX -> plexClient
        MediaServerType.WEBDAV -> webDavClient
    }

    suspend fun testAndSaveServer(input: MediaServerConfig): ServerTestResult {
        val id = input.id.ifBlank { UUID.randomUUID().toString() }
        val result = clientFor(input.type).testConnection(input)
        val finalConfig = input.copy(
            id = id,
            userId = result.resolvedUserId?.takeIf { it.isNotBlank() } ?: input.userId,
            apiKeyOrToken = result.resolvedToken?.takeIf { it.isNotBlank() } ?: input.apiKeyOrToken
        )
        if (result.success) {
            saveServer(finalConfig)
        }
        return result
    }

    suspend fun saveServer(config: MediaServerConfig) = withContext(Dispatchers.IO) {
        serverWrites.withLock { saveLocked(config) }
    }

    // Acquire the same lock as normal writes before opening a Room transaction.
    // A cold credentials lookup must not observe a half-restored server list.
    internal suspend fun withBackupWriter(block: suspend (suspend (MediaServerConfig) -> Unit) -> Unit) {
        serverWrites.withLock { block(::saveLocked) }
    }

    private suspend fun saveLocked(config: MediaServerConfig) {
        authCache.set(null)
        val id = config.id.ifBlank { UUID.randomUUID().toString() }
        vault.putString(tokenKey(id), config.apiKeyOrToken)
        vault.putString(passKey(id), config.password)
        dao.upsert(
            MediaServerEntity(
                id = id,
                name = config.name.ifBlank { config.type.displayName },
                type = config.type.name,
                baseUrl = ServerUrlSanitizer.strip(config.baseUrl.trim()),
                username = config.username.trim(),
                userId = config.userId.trim(),
                enabled = config.enabled
            )
        )
    }

    suspend fun deleteServer(id: String) = withContext(Dispatchers.IO) {
        serverWrites.withLock {
            authCache.set(null)
            vault.remove(tokenKey(id))
            vault.remove(passKey(id))
            dao.delete(id)
        }
    }

    suspend fun getEnabledServers(): List<MediaServerConfig> =
        getAllServers().filter { it.enabled }

    suspend fun getCatalogRowsForServer(server: MediaServerConfig): List<CatalogRow> =
        runSuspendCatching { clientFor(server.type).getCatalogRows(server) }.getOrDefault(emptyList())

    suspend fun getAllCatalogRows(): List<CatalogRow> = coroutineScope {
        getEnabledServers().map { srv ->
            async { getCatalogRowsForServer(srv) }
        }.awaitAll().flatten()
    }

    suspend fun searchAll(query: String): List<MediaItem> =
        when (val res = searchAllResult(query)) {
            is com.quern.app.ui.SearchSourceResult.Success -> res.items
            else -> emptyList()
        }

    suspend fun searchAllResult(
        query: String,
        timeoutMs: Long = com.quern.app.ui.SearchSessionCoordinator.SEARCH_SOURCE_TIMEOUT_MS
    ): com.quern.app.ui.SearchSourceResult = searchAllStreaming(query, timeoutMs) {}

    /**
     * Streams each enabled media server's search results as soon as it answers, with a [timeoutMs]
     * cap per server. Reports `hadFailure = true` if any enabled server failed or timed out.
     */
    suspend fun searchAllStreaming(
        query: String,
        timeoutMs: Long = com.quern.app.ui.SearchSessionCoordinator.SEARCH_SOURCE_TIMEOUT_MS,
        onServerItems: (List<MediaItem>) -> Unit
    ): com.quern.app.ui.SearchSourceResult = searchMediaServersStreaming(
        enabledServers = getAllServers().filter { it.enabled },
        query = query,
        timeoutMs = timeoutMs,
        searchServer = { srv, q ->
            runSuspendCatching { clientFor(srv.type).searchResult(srv, q) }.getOrNull()
        },
        onServerItems = onServerItems
    )

    suspend fun getDetail(serverId: String, itemId: String): MediaDetail? {
        val srv = getServerById(serverId) ?: return null
        return clientFor(srv.type).getDetail(srv, itemId)
    }

    suspend fun getStreams(serverId: String, itemId: String): List<StreamSource> {
        val srv = getServerById(serverId) ?: return emptyList()
        return clientFor(srv.type).getStreams(srv, itemId).map {
            it.copy(sourceOrderKey = SourceOrder.serverKey(srv))
        }
    }

    suspend fun browseWebDav(serverId: String, directoryUrl: String? = null): List<WebDavEntry> {
        val srv = getServerById(serverId) ?: return emptyList()
        if (srv.type != MediaServerType.WEBDAV) return emptyList()
        return webDavClient.listDirectory(srv, directoryUrl ?: srv.baseUrl)
    }

    fun getWebDavAuthHeaders(config: MediaServerConfig, url: String): Map<String, String> =
        webDavClient.buildAuthHeaders(config, url)

    private fun MediaServerEntity.toConfig(): MediaServerConfig = MediaServerConfig(
        id = id,
        name = name,
        type = runCatching { MediaServerType.valueOf(type) }.getOrDefault(MediaServerType.JELLYFIN),
        baseUrl = ServerUrlSanitizer.strip(baseUrl),
        apiKeyOrToken = vault.getString(tokenKey(id)),
        username = username,
        password = vault.getString(passKey(id)),
        userId = userId,
        enabled = enabled
    )

    private fun tokenKey(id: String) = "srv_token_$id"
    private fun passKey(id: String) = "srv_pass_$id"
}

internal suspend fun searchMediaServersStreaming(
    enabledServers: List<MediaServerConfig>,
    query: String,
    timeoutMs: Long = com.quern.app.ui.SearchSessionCoordinator.SEARCH_SOURCE_TIMEOUT_MS,
    searchServer: suspend (MediaServerConfig, String) -> List<MediaItem>?,
    onServerItems: (List<MediaItem>) -> Unit
): com.quern.app.ui.SearchSourceResult = coroutineScope {
    if (enabledServers.isEmpty() || query.isBlank()) {
        return@coroutineScope com.quern.app.ui.SearchSourceResult.Skipped
    }
    val outcomes = enabledServers.map { srv ->
        async {
            val res = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                runSuspendCatching { searchServer(srv, query) }.getOrNull()
            }
            if (res != null && res.isNotEmpty()) {
                onServerItems(res)
            }
            res
        }
    }.awaitAll()
    val succeeded = outcomes.filterNotNull()
    val anyFailed = outcomes.any { it == null }
    if (succeeded.isEmpty()) {
        com.quern.app.ui.SearchSourceResult.Failure
    } else {
        com.quern.app.ui.SearchSourceResult.Success(
            items = succeeded.flatten(),
            hadFailure = anyFailed
        )
    }
}
