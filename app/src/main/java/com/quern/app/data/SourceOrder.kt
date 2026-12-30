package com.quern.app.data

import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.StreamSource

/**
 * The user's own order of where playback sources come from, separate from the addon list that
 * orders Home. Keys never hold addon addresses, since the order syncs. Empty means automatic.
 */
internal object SourceOrder {
    fun addonKey(addon: InstalledAddon): String = "install:" + hashSourceMemoryId(addon.manifestUrl)

    fun serverKey(server: MediaServerConfig): String = "server-id:" + server.id

    // Read earlier, name-based preferences until the next explicit edit.
    fun addonKey(addonId: String, name: String): String = "addon:$addonId|$name"

    fun serverKey(name: String): String = "server:$name"

    fun keyOf(source: StreamSource): String? = source.sourceOrderKey ?: legacyKey(source)

    private fun legacyKey(source: StreamSource): String? {
        val addonId = source.addonId
        return when {
            !addonId.isNullOrBlank() -> addonKey(addonId, source.providerName)
            source.origin in HonestSourceInfo.serverOrigins -> serverKey(source.providerName)
            else -> null
        }
    }

    fun expandLegacy(order: List<String>, addons: List<InstalledAddon>, servers: List<MediaServerConfig>): List<String> {
        if (order.none { it.startsWith("addon:") || it.startsWith("server:") }) return order
        val replacements = (addons.map { addonKey(it.manifest.id, it.manifest.name) to addonKey(it) } +
            servers.map { serverKey(it.name) to serverKey(it) }).groupBy({ it.first }, { it.second })
        return order.flatMap { replacements[it] ?: listOf(it) }.distinct()
    }

    /** Resolve installation keys once per Play, outside the early-start polling loop. */
    class PlaybackOrder(order: List<String>, addons: List<InstalledAddon>, servers: List<MediaServerConfig>) {
        private val keys = expandLegacy(order, addons, servers)
        private val manifests = addons.filter { it.enabled }.associate { addonKey(it) to it.manifest }
        private val serverIds = servers.filter { it.enabled }.associate { serverKey(it) to it.id }

        fun firstForTitle(item: MediaItem, episodeId: String?): String? {
            val lookupId = playbackAddonLookupId(item, episodeId)
            return keys.firstOrNull { key ->
                (lookupId != null && manifests[key]?.supportsResource("stream", item.effectiveStremioType, lookupId) == true) ||
                    (item.origin in HonestSourceInfo.serverOrigins && !item.sourceId.isNullOrBlank() &&
                        serverIds[key] == item.sourceId)
            }
        }
    }

    /** Position in [order]; anything not listed comes after every listed entry. */
    fun rank(source: StreamSource, order: List<String>): Int {
        if (order.isEmpty()) return 0
        val index = keyOf(source)?.let(order::indexOf) ?: -1
        if (index >= 0) return index
        return legacyKey(source)?.let(order::indexOf)?.takeIf { it >= 0 } ?: order.size
    }

    /**
     * [shown] is the order after a move. Entries that are not shown right now, such as a switched
     * off addon, keep their places at the end so switching them on again does not lose them.
     */
    fun merge(shown: List<String>, saved: List<String>): List<String> =
        shown + saved.filterNot { it in shown }
}
