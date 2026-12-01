package com.quern.app.data.plugins

import com.quern.app.data.local.InstalledPluginEntity
import com.quern.app.data.local.PluginRepositoryEntity
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class PluginSyncTest {
    private val repo = PluginRepositoryEntity("repo", "https://example.com/manifest", "Local name", "1")
    private val installed = InstalledPluginEntity("repo", "one", "Local plugin", "1",
        "https://example.com/script", "local-hash", "[]", "[]", "local-script", false, true, 3, 1)
    private val record = PluginSyncRecord.installed(repo.copy(enabled = false, priority = 2),
        listOf(installed), 20, 10)

    @Test fun roundTripIncludesOnlyPortableFields() {
        val section = PluginSync.encode(listOf(record))
        val row = section.getValue("repositories").jsonArray.single().jsonObject
        assertEquals(setOf("repoId", "updatedAt", "manifestUrl", "enabled", "order", "acceptedAt", "plugins"), row.keys)
        assertEquals(setOf("pluginId", "enabled", "order"), row.getValue("plugins").jsonArray.single().jsonObject.keys)
        assertEquals(listOf(record), PluginSync.decode(section))
        val changed = installed.copy(cachedScript = null, scriptSha256 = null, autoDisabled = false, consecutiveFailures = 0)
        assertEquals(record, PluginSyncRecord.installed(repo.copy(enabled = false, priority = 2), listOf(changed), 20, 10))
    }

    @Test fun skipsLoopbackInBothDirections() {
        val local = record.copy(manifestUrl = "http://127.0.0.1")
        assertTrue(PluginSync.decode(PluginSync.encode(listOf(local))).isEmpty())
        val incoming = PluginSync.encode(listOf(record)).toString().replace(repo.manifestUrl, local.manifestUrl!!)
        assertTrue(PluginSync.decode(PluginSync.json.parseToJsonElement(incoming).jsonObject).isEmpty())
    }

    @Test fun newestRepositoryWinsAndDeletionSurvivesOlderCopies() {
        val other = record.copy(repoId = "other")
        val newer = record.copy(updatedAt = 21, plugins = emptyList())
        val deleted = PluginSyncRecord(record.repoId, 21, deleted = true)
        assertEquals(newer, PluginSync.merge(listOf(newer, record))[record.repoId])
        assertEquals(mapOf(record.repoId to deleted, other.repoId to other),
            PluginSync.merge(listOf(deleted, newer, record, other)))
        assertEquals(newer.copy(updatedAt = 22), PluginSync.merge(listOf(deleted, newer.copy(updatedAt = 22)))[record.repoId])
    }

    @Test fun accountResetReleasesSandboxAndClearsRoomEvenOnReleaseFailure() {
        val calls = mutableListOf<String>()
        clearPluginAccountData({ calls.add("release") }, { calls.add("clear") })
        assertEquals(listOf("release", "clear"), calls)
        calls.clear()
        assertTrue(runCatching {
            clearPluginAccountData({ error("release failed") }, { calls.add("clear") })
        }.isFailure)
        assertEquals(listOf("clear"), calls)
    }
}
