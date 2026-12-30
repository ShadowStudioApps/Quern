package com.quern.app.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.quern.app.data.servers.sameOrigin
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/**
 * Headers the player may send to [url]. The data source also loads subtitles and playlist
 * segments, so WebDAV credentials stay on the origin of the stream they belong to.
 */
internal fun streamHeadersFor(stream: StreamSource, url: String): Map<String, String> {
    if (stream.origin != SourceOrigin.WEBDAV) return stream.headers
    val server = stream.url?.toHttpUrlOrNull() ?: return emptyMap()
    return if (url.toHttpUrlOrNull()?.sameOrigin(server) == true) stream.headers else emptyMap()
}

@OptIn(UnstableApi::class)
internal fun createStreamDataSource(client: OkHttpClient, stream: StreamSource): DataSource {
    val upstream = OkHttpDataSource.Factory(client)
    if (stream.headers.isEmpty()) return upstream.createDataSource()
    return ResolvingDataSource.Factory(upstream) { spec ->
        spec.withAdditionalHeaders(streamHeadersFor(stream, spec.uri.toString()))
    }.createDataSource()
}
