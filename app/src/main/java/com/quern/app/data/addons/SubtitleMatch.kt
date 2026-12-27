package com.quern.app.data.addons

import com.quern.app.data.cancellable
import com.quern.app.data.runSuspendCatching
import com.quern.app.data.servers.sameOrigin
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import com.quern.app.domain.model.SubtitleTrack
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** What a subtitles addon needs to pick the subtitle made for one exact video file. */
data class SubtitleFileHint(
    val videoHash: String? = null,
    val videoSize: Long? = null,
    val filename: String? = null
) {
    /** The extra path segment of a Stremio subtitles request, or an empty string. */
    fun extraSegment(): String {
        val parts = listOfNotNull(
            videoHash?.takeIf { it.isNotBlank() }?.let { "videoHash=${encode(it)}" },
            videoSize?.takeIf { it > 0 }?.let { "videoSize=$it" },
            filename?.takeIf { it.isNotBlank() }?.let { "filename=${encode(it)}" }
        )
        return if (parts.isEmpty()) "" else "/" + parts.joinToString("&")
    }

    private fun encode(raw: String): String = URLEncoder.encode(raw, "UTF-8").replace("+", "%20")
}

object SubtitleFileMatch {
    const val HASH_CHUNK_BYTES = 65_536
    private const val HASH_TIMEOUT_MS = 3_000L

    private val videoExtensions =
        setOf("mkv", "mp4", "m4v", "avi", "mov", "webm", "ts", "m2ts", "wmv", "flv", "mpg", "mpeg")

    /** File names and hashes of a personal server's library are never sent to addons. */
    private val personalOrigins =
        setOf(SourceOrigin.JELLYFIN, SourceOrigin.EMBY, SourceOrigin.PLEX, SourceOrigin.WEBDAV)

    fun isEligible(stream: StreamSource, contentId: String): Boolean =
        stream.origin !in personalOrigins &&
            !contentId.startsWith("srv:") &&
            !contentId.startsWith("dav:") &&
            stream.url?.toHttpUrlOrNull() != null

    /** True when [url] points at one of the user's own media servers. */
    fun isServedBy(url: String, serverBaseUrls: List<String>): Boolean {
        val target = url.toHttpUrlOrNull() ?: return false
        return serverBaseUrls.any { it.toHttpUrlOrNull()?.sameOrigin(target) == true }
    }

    /** The `videoHash` of a subtitles request: file size plus the 64-bit words of both 64 KB ends. */
    fun videoFileHash(size: Long, head: ByteArray, tail: ByteArray): String {
        var hash = size
        for (chunk in listOf(head, tail)) {
            val words = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).asLongBuffer()
            while (words.hasRemaining()) hash += words.get()
        }
        return java.lang.Long.toHexString(hash).padStart(16, '0')
    }

    fun filenameFromUrl(url: String): String? {
        val segment = url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()?.trim() ?: return null
        return segment.takeIf { it.substringAfterLast('.', "").lowercase() in videoExtensions }
    }

    fun totalSizeFromContentRange(header: String?): Long? =
        header?.substringAfterLast('/', "")?.trim()?.toLongOrNull()?.takeIf { it > 0 }

    /** Hash and size read with two range requests. Null when the host does not serve ranges. */
    private suspend fun readHashAndSize(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>
    ): Pair<String, Long>? {
        suspend fun range(value: String): Pair<ByteArray, String?>? {
            val request = Request.Builder().url(url).header("Range", value)
            headers.forEach { (name, header) -> runCatching { request.header(name, header) } }
            return client.newCall(request.build()).cancellable {
                execute().use { response ->
                    if (response.code != 206) return@use null
                    val source = response.body?.source() ?: return@use null
                    if (!source.request(HASH_CHUNK_BYTES.toLong())) return@use null
                    source.readByteArray(HASH_CHUNK_BYTES.toLong()) to response.header("Content-Range")
                }
            }
        }
        val (head, contentRange) = range("bytes=0-${HASH_CHUNK_BYTES - 1}") ?: return null
        val size = totalSizeFromContentRange(contentRange)?.takeIf { it >= 2L * HASH_CHUNK_BYTES } ?: return null
        val (tail, _) = range("bytes=${size - HASH_CHUNK_BYTES}-${size - 1}") ?: return null
        return videoFileHash(size, head, tail) to size
    }

    suspend fun hintFor(client: OkHttpClient, stream: StreamSource): SubtitleFileHint = withContext(Dispatchers.IO) {
        val url = stream.url.orEmpty()
        val path = url.toHttpUrlOrNull()?.encodedPath?.lowercase().orEmpty()
        val isPlaylist = path.endsWith(".m3u8") || path.endsWith(".mpd")
        val supplied = stream.videoHash != null && stream.sizeBytes != null
        val computed = if (isPlaylist || supplied) null else withTimeoutOrNull(HASH_TIMEOUT_MS) {
            runSuspendCatching { readHashAndSize(client, url, stream.headers) }.getOrNull()
        }
        SubtitleFileHint(
            videoHash = stream.videoHash ?: computed?.first,
            videoSize = computed?.second ?: stream.sizeBytes?.takeIf { stream.origin == SourceOrigin.ADDON },
            filename = stream.fileName ?: filenameFromUrl(url)
        )
    }
}

object MatchedSubtitlePolicy {
    private val arabicCodes = setOf("ar", "ara", "arb")

    /** File-matched tracks go first: the player picks the first track of the wanted language. */
    fun merge(current: List<SubtitleTrack>, matched: List<SubtitleTrack>): List<SubtitleTrack> =
        (matched + current).distinctBy { it.url }

    /** Re-attaching subtitles interrupts playback, so it must change what some language shows first. */
    fun changesFirstChoice(current: List<SubtitleTrack>, merged: List<SubtitleTrack>): Boolean =
        firstPerLanguage(current) != firstPerLanguage(merged)

    private fun firstPerLanguage(tracks: List<SubtitleTrack>): Map<String, String> {
        val first = LinkedHashMap<String, String>()
        tracks.forEach { track ->
            val code = track.language.lowercase()
            val language = if (code in arabicCodes) "ar" else code
            if (language !in first) first[language] = track.url
        }
        return first
    }
}
