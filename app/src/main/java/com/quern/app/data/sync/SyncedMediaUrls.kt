package com.quern.app.data.sync

import com.quern.app.data.servers.ServerOrigin
import com.quern.app.data.servers.ServerUrlSanitizer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Shared wire boundary for favorites and progress, including legacy devices. */
internal fun JsonObject.cleanSyncedMediaUrls(origins: Set<ServerOrigin>): JsonObject {
    val contentId = (get("contentId") as? JsonPrimitive)?.content.orEmpty()
    var copy: MutableMap<String, kotlinx.serialization.json.JsonElement>? = null
    for (field in listOf("posterUrl", "backdropUrl")) {
        val raw = (get(field) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
        val clean = ServerUrlSanitizer.stripIfServer(raw, contentId, origins)
        if (clean != raw) {
            if (copy == null) copy = toMutableMap()
            copy[field] = JsonPrimitive(clean)
        }
    }
    if ("lastStreamUrl" in this) {
        if (copy == null) copy = toMutableMap()
        copy.remove("lastStreamUrl")
    }
    return copy?.let(::JsonObject) ?: this
}
