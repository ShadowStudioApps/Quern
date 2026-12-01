package com.quern.app.data.plugins

import com.quern.app.data.local.InstalledPluginEntity
import com.quern.app.data.local.PluginRepositoryEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

@Serializable
internal data class PluginChoice(val pluginId: String, val enabled: Boolean, val order: Int)

@Serializable
internal data class PluginSyncRecord(
    val repoId: String,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val manifestUrl: String? = null,
    val enabled: Boolean = true,
    val order: Int = 0,
    val acceptedAt: Long? = null,
    val plugins: List<PluginChoice> = emptyList()
) {
    companion object {
        fun installed(repo: PluginRepositoryEntity, plugins: List<InstalledPluginEntity>, time: Long, consent: Long?) =
            PluginSyncRecord(repo.id, time, manifestUrl = repo.manifestUrl, enabled = repo.enabled,
                order = repo.priority, acceptedAt = consent,
                plugins = plugins.sortedBy { it.pluginId }.map { PluginChoice(it.pluginId, it.enabled, it.priority) })
    }
}

@Serializable
private data class PluginSection(val formatVersion: Int, val repositories: List<PluginSyncRecord>)

internal object PluginSync {
    val json = Json { ignoreUnknownKeys = true }
    fun portable(record: PluginSyncRecord): Boolean = record.repoId.isNotBlank() &&
        (record.deleted || PluginManifestValidator.validatePublicHttpsUrl(record.manifestUrl.orEmpty()) != null)

    fun encode(records: Collection<PluginSyncRecord>): JsonObject =
        json.encodeToJsonElement(PluginSection(1, records.filter(::portable).sortedBy { it.repoId })).jsonObject

    fun decode(obj: JsonObject): List<PluginSyncRecord> {
        val section = json.decodeFromString<PluginSection>(obj.toString())
        require(section.formatVersion == 1)
        return section.repositories.filter(::portable).map { record ->
            if (record.deleted) PluginSyncRecord(record.repoId, record.updatedAt, deleted = true)
            else record.copy(plugins = record.plugins.sortedBy { it.pluginId })
        }
    }

    // A deterministic tie break converges even when two devices edit in the same millisecond.
    fun merge(records: Collection<PluginSyncRecord>): Map<String, PluginSyncRecord> =
        records.filter(::portable).groupBy { it.repoId }.mapValues { (_, versions) ->
            versions.maxWith(compareBy<PluginSyncRecord> { it.updatedAt }.thenBy { it.deleted }
                .thenBy { json.encodeToString(it) })
        }
}

internal fun clearPluginAccountData(releaseSandbox: () -> Unit, clearRoomTables: () -> Unit) {
    try {
        releaseSandbox()
    } finally {
        clearRoomTables()
    }
}
