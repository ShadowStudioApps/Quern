package com.quern.app.data.sync

import com.quern.app.data.plugins.PluginSync
import com.quern.app.data.plugins.PluginSyncRecord
import com.quern.app.domain.model.HomeCollection
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.*

internal class BackupFailure(val part: String, val seconds: Long = 0, val duringWrite: Boolean = false) : Exception()

internal data class Replacement<T>(
    val manifests: Map<String, T>,
    val collections: List<HomeCollection>,
    val plugins: List<PluginSyncRecord>
)

/** Only the commit callback may clear, persist or schedule a push. */
internal suspend fun <T : Any> withPreparedReplacement(
    plan: BackupPlan,
    deviceSettings: String,
    decodeCollections: (String) -> List<HomeCollection>,
    normalize: (String) -> String,
    fetch: suspend (String) -> T,
    connected: () -> Boolean,
    commit: suspend (Replacement<T>) -> Unit
) {
    plan.bad.firstOrNull()?.let { throw BackupFailure(it) }
    val sections = plan.sections
    for (key in listOf("profiles", "settings", deviceSettings, "servers", "favorites", "progress",
            "addons", "plugins", "collections")) {
        if (key !in sections) throw BackupFailure(key)
    }
    if (plan.count("profiles") == 0) throw BackupFailure("profiles")
    val collections = try {
        decodeCollections(sections.getValue("collections").toString())
    } catch (_: Exception) { throw BackupFailure("collections") }
    val plugins = try {
        PluginSync.decode(sections.getValue("plugins").jsonObject)
    } catch (_: Exception) { throw BackupFailure("plugins") }
    if (!connected()) throw BackupFailure("network")
    val manifests = try {
        val addons = sections.getValue("addons").jsonObject
        val urls = addons.getValue("addons").jsonArray.map {
            normalize(it.jsonObject.getValue("manifestUrl").jsonPrimitive.content)
        }
        require(urls.distinct().size == urls.size)
        coroutineScope {
            val limit = Semaphore(6)
            urls.associateWith { url -> async { limit.withPermit { fetch(url) } } }
                .mapValues { it.value.await() }
        }
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        throw BackupFailure("addons")
    }
    if (!connected()) throw BackupFailure("network")
    commit(Replacement(manifests, collections, plugins))
}
