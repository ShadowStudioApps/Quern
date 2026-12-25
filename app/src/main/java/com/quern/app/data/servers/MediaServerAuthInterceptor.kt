package com.quern.app.data.servers

import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaServerType
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

internal class ServerCredential(val origin: HttpUrl, val header: String, val value: String)

internal fun MediaServerConfig.credential(): ServerCredential? {
    if (!enabled || apiKeyOrToken.isBlank() || apiKeyOrToken.any { it.code !in 32..126 }) return null
    val header = when (type) {
        MediaServerType.JELLYFIN, MediaServerType.EMBY -> "X-Emby-Token"
        MediaServerType.PLEX -> "X-Plex-Token"
        MediaServerType.WEBDAV -> return null
    }
    return ServerCredential(baseUrl.toHttpUrlOrNull() ?: return null, header, apiKeyOrToken)
}

internal fun HttpUrl.sameOrigin(other: HttpUrl) =
    scheme == other.scheme && host == other.host && port == other.port

/** A network interceptor sees each redirect, including custom headers inherited from a prior hop. */
internal class MediaServerAuthInterceptor(
    // Only the dedicated server API client may supply explicit credentials before first save.
    private val credentials: (() -> List<ServerCredential>)? = null
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val original = chain.call().request()
        val next = request.newBuilder()
            .removeHeader("X-Emby-Token")
            .removeHeader("X-Plex-Token")
            .removeHeader("X-Emby-Authorization")
        if (request.url.sameOrigin(original.url)) {
            if (credentials == null) {
                for (name in listOf("X-Emby-Token", "X-Plex-Token", "X-Emby-Authorization")) {
                    original.header(name)?.let { next.header(name, it) }
                }
            } else {
                credentials().firstOrNull { it.origin.sameOrigin(request.url) }?.let {
                    next.header(it.header, it.value)
                }
            }
        }
        return chain.proceed(next.build())
    }
}
