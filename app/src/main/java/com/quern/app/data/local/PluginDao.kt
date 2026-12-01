package com.quern.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import com.quern.app.domain.model.InstalledPlugin
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.PluginRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Entity(
    tableName = "plugin_repositories",
    indices = [Index(value = ["manifestUrl"], unique = true)]
)
data class PluginRepositoryEntity(
    @PrimaryKey val id: String,
    val manifestUrl: String,
    val name: String,
    val version: String,
    val enabled: Boolean = true,
    val priority: Int = 0,
    val lastUpdatedAt: Long = 0L,
    val manifestEtag: String? = null
)

@Entity(
    tableName = "installed_plugins",
    primaryKeys = ["repoId", "pluginId"]
)
data class InstalledPluginEntity(
    val repoId: String,
    val pluginId: String,
    val name: String,
    val version: String,
    val scriptUrl: String,
    val scriptSha256: String? = null,
    val typesJson: String,
    val hostsJson: String,
    val cachedScript: String? = null,
    val enabled: Boolean = true,
    val autoDisabled: Boolean = false,
    val consecutiveFailures: Int = 0,
    val priority: Int = 0
)

/** Portable state plus a local flag for installations awaiting validation or consent. */
@Entity(tableName = "plugin_sync_state")
data class PluginSyncEntity(@PrimaryKey val repoId: String, val payload: String, val pending: Boolean)

@Dao
interface PluginDao {
    @Query("SELECT * FROM plugin_sync_state ORDER BY repoId")
    suspend fun syncRows(): List<PluginSyncEntity>

    @Query("SELECT * FROM plugin_sync_state ORDER BY repoId")
    fun observeSyncRows(): Flow<List<PluginSyncEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSyncRow(row: PluginSyncEntity)

    @Query("DELETE FROM plugin_sync_state WHERE repoId = :repoId")
    suspend fun deleteSyncRow(repoId: String)

    // Repositories
    @Query("SELECT * FROM plugin_repositories ORDER BY priority ASC, name ASC")
    fun observeRepositories(): Flow<List<PluginRepositoryEntity>>

    @Query("SELECT * FROM plugin_repositories ORDER BY priority ASC, name ASC")
    suspend fun getRepositories(): List<PluginRepositoryEntity>

    @Query("SELECT * FROM plugin_repositories WHERE id = :repoId")
    suspend fun getRepositoryById(repoId: String): PluginRepositoryEntity?

    @Query("SELECT * FROM plugin_repositories WHERE manifestUrl = :manifestUrl")
    suspend fun getRepositoryByUrl(manifestUrl: String): PluginRepositoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRepository(entity: PluginRepositoryEntity)

    @Query("UPDATE plugin_repositories SET enabled = :enabled WHERE id = :repoId")
    suspend fun setRepositoryEnabled(repoId: String, enabled: Boolean)

    @Query("UPDATE plugin_repositories SET priority = :priority WHERE id = :repoId")
    suspend fun setRepositoryPriority(repoId: String, priority: Int)

    @Query("DELETE FROM plugin_repositories WHERE id = :repoId")
    suspend fun deleteRepository(repoId: String)

    // Installed plugins
    @Query("SELECT * FROM installed_plugins ORDER BY priority ASC, name ASC")
    fun observePlugins(): Flow<List<InstalledPluginEntity>>

    @Query("SELECT * FROM installed_plugins ORDER BY priority ASC, name ASC")
    suspend fun getAllPlugins(): List<InstalledPluginEntity>

    @Query("SELECT * FROM installed_plugins WHERE repoId = :repoId ORDER BY priority ASC, name ASC")
    suspend fun getPluginsForRepository(repoId: String): List<InstalledPluginEntity>

    @Query("""
        SELECT p.* FROM installed_plugins p
        INNER JOIN plugin_repositories r ON p.repoId = r.id
        WHERE r.enabled = 1 AND p.enabled = 1 AND p.autoDisabled = 0
        ORDER BY r.priority ASC, p.priority ASC, p.name ASC
    """)
    suspend fun getActiveRunnablePlugins(): List<InstalledPluginEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlugin(entity: InstalledPluginEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlugins(entities: List<InstalledPluginEntity>)

    @Query("UPDATE installed_plugins SET enabled = :enabled, autoDisabled = CASE WHEN :enabled = 1 THEN 0 ELSE autoDisabled END, consecutiveFailures = CASE WHEN :enabled = 1 THEN 0 ELSE consecutiveFailures END WHERE repoId = :repoId AND pluginId = :pluginId")
    suspend fun setPluginEnabled(repoId: String, pluginId: String, enabled: Boolean)

    @Query("UPDATE installed_plugins SET enabled = :enabled, priority = :priority WHERE repoId = :repoId AND pluginId = :pluginId")
    suspend fun applySyncedChoice(repoId: String, pluginId: String, enabled: Boolean, priority: Int)

    @Query("UPDATE installed_plugins SET priority = :priority WHERE repoId = :repoId AND pluginId = :pluginId")
    suspend fun setPluginPriority(repoId: String, pluginId: String, priority: Int)

    @Query("UPDATE installed_plugins SET cachedScript = :script WHERE repoId = :repoId AND pluginId = :pluginId")
    suspend fun updateCachedScript(repoId: String, pluginId: String, script: String?)

    @Query("""
        UPDATE installed_plugins
        SET consecutiveFailures = consecutiveFailures + 1,
            autoDisabled = CASE WHEN consecutiveFailures + 1 >= :maxFailures THEN 1 ELSE autoDisabled END
        WHERE repoId = :repoId AND pluginId = :pluginId
    """)
    suspend fun recordPluginFailure(repoId: String, pluginId: String, maxFailures: Int = 3)

    @Query("UPDATE installed_plugins SET consecutiveFailures = 0, autoDisabled = 0 WHERE repoId = :repoId AND pluginId = :pluginId")
    suspend fun resetPluginFailures(repoId: String, pluginId: String)

    @Query("DELETE FROM installed_plugins WHERE repoId = :repoId")
    suspend fun deletePluginsForRepository(repoId: String)

    @Query("DELETE FROM installed_plugins WHERE repoId = :repoId AND pluginId NOT IN (:keepPluginIds)")
    suspend fun deleteRemovedPlugins(repoId: String, keepPluginIds: List<String>)

    @Transaction
    suspend fun deleteRepositoryAndPlugins(repoId: String) {
        deletePluginsForRepository(repoId)
        deleteRepository(repoId)
    }

    @Transaction
    suspend fun clearAll() {
        deleteAllPlugins()
        deleteAllRepositories()
    }

    @Query("DELETE FROM installed_plugins")
    suspend fun deleteAllPlugins()

    @Query("DELETE FROM plugin_repositories")
    suspend fun deleteAllRepositories()
}

private val pluginEntityJson = Json { ignoreUnknownKeys = true }

fun PluginRepositoryEntity.toDomain(): PluginRepository = PluginRepository(
    id = id,
    manifestUrl = manifestUrl,
    name = name,
    version = version,
    enabled = enabled,
    priority = priority,
    lastUpdatedAt = lastUpdatedAt,
    manifestEtag = manifestEtag
)

fun PluginRepository.toEntity(): PluginRepositoryEntity = PluginRepositoryEntity(
    id = id,
    manifestUrl = manifestUrl,
    name = name,
    version = version,
    enabled = enabled,
    priority = priority,
    lastUpdatedAt = lastUpdatedAt,
    manifestEtag = manifestEtag
)

fun InstalledPluginEntity.toDomain(): InstalledPlugin {
    val parsedTypes = runCatching {
        pluginEntityJson.decodeFromString<List<String>>(typesJson)
            .mapNotNull { raw ->
                when (raw.lowercase()) {
                    "movie" -> MediaType.MOVIE
                    "series" -> MediaType.SERIES
                    else -> null
                }
            }
            .distinct()
    }.getOrDefault(emptyList())

    val parsedHosts = runCatching {
        pluginEntityJson.decodeFromString<List<String>>(hostsJson)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
    }.getOrDefault(emptyList())

    return InstalledPlugin(
        repoId = repoId,
        pluginId = pluginId,
        name = name,
        version = version,
        scriptUrl = scriptUrl,
        scriptSha256 = scriptSha256,
        supportedTypes = parsedTypes,
        declaredHosts = parsedHosts,
        cachedScript = cachedScript,
        enabled = enabled,
        autoDisabled = autoDisabled,
        consecutiveFailures = consecutiveFailures,
        priority = priority
    )
}

fun InstalledPlugin.toEntity(): InstalledPluginEntity = InstalledPluginEntity(
    repoId = repoId,
    pluginId = pluginId,
    name = name,
    version = version,
    scriptUrl = scriptUrl,
    scriptSha256 = scriptSha256,
    typesJson = pluginEntityJson.encodeToString(
        supportedTypes.mapNotNull { type ->
            when (type) {
                MediaType.MOVIE -> "movie"
                MediaType.SERIES -> "series"
                else -> null
            }
        }.distinct()
    ),
    hostsJson = pluginEntityJson.encodeToString(
        declaredHosts.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
    ),
    cachedScript = cachedScript,
    enabled = enabled,
    autoDisabled = autoDisabled,
    consecutiveFailures = consecutiveFailures,
    priority = priority
)
