package com.quern.app.data.servers

import com.quern.app.data.local.MediaServerEntity
import com.quern.app.domain.model.MediaServerType
import java.net.URLDecoder
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class ServerOrigin(val scheme: String, val host: String, val port: Int) {
    companion object {
        fun parse(url: String): ServerOrigin? = url.toHttpUrlOrNull()?.let {
            ServerOrigin(it.scheme, it.host, it.port)
        }
    }
}

// Disabled servers may still have credentials in historical URLs. No vault access needed.
internal fun List<MediaServerEntity>.serverOrigins(): Set<ServerOrigin> = mapNotNullTo(mutableSetOf()) {
    when (it.type) {
        MediaServerType.JELLYFIN.name, MediaServerType.EMBY.name, MediaServerType.PLEX.name ->
            ServerOrigin.parse(it.baseUrl)
        else -> null
    }
}

object ServerUrlSanitizer {
    private val keys = setOf("api_key", "apikey", "x-plex-token", "x-emby-token", "token")

    internal fun stripIfServer(url: String, contentId: String, serverOrigins: Set<ServerOrigin>): String {
        if ('?' !in url) return url
        if (contentId.startsWith("srv:")) return strip(url)
        if (serverOrigins.isEmpty() || ServerOrigin.parse(url) !in serverOrigins) return url
        return strip(url)
    }

    // Decode names only. Re-encoding a signed URL can change its meaning.
    fun strip(url: String): String {
        val start = url.indexOf('?')
        val end = url.indexOf('#').takeIf { it >= 0 } ?: url.length
        if (start < 0 || start >= end) return url
        val parts = url.substring(start + 1, end).split('&')
        val kept = parts.filterNot {
            val raw = it.substringBefore('=')
            val name = try { URLDecoder.decode(raw, "UTF-8") } catch (_: IllegalArgumentException) { raw }
            name.lowercase() in keys
        }
        if (parts.size == kept.size) return url
        val query = if (kept.isEmpty()) "" else kept.joinToString("&", prefix = "?")
        return url.substring(0, start) + query + url.substring(end)
    }
}

internal fun String?.cleanServerUrl(contentId: String, origins: Set<ServerOrigin>): String? =
    this?.let { ServerUrlSanitizer.stripIfServer(it, contentId, origins) }
