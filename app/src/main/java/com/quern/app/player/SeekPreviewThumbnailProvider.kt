package com.quern.app.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.SystemClock
import com.quern.app.data.arrOrNull
import com.quern.app.data.asJsonObjectOrNull
import com.quern.app.data.intOrNull
import com.quern.app.data.objOrNull
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.Closeable
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Extracts and caches 320x180 seek preview thumbnails for a single playback stream.
 *
 * Priority order:
 * A. Jellyfin / Emby Trickplay sprite sheets (via [httpClient] with header auth, never tokens in URL).
 * B. Plex BIF preview index (via [httpClient] with header auth, never tokens in URL).
 * C. Reusable on-device [MediaMetadataRetriever] backed by a cancellable Range-request
 *    [HttpRangeMediaDataSource] (no cookies, never logs URLs, true 2 s non-blocking timeout).
 */
class SeekPreviewThumbnailProvider(
    private val stream: StreamSource,
    private val httpClient: OkHttpClient,
    private val extractionTimeoutMs: Long = SeekPreviewPolicy.EXTRACTION_TIMEOUT_MS,
    private val customDeviceExtractor: ((positionMs: Long) -> Bitmap?)? = null
) : Closeable {
    private val json = Json { ignoreUnknownKeys = true }
    private val bitmapCache = SeekThumbnailLru<Bitmap>(SeekPreviewPolicy.CACHE_MAX_ENTRIES)
    private val sheetCache = SeekThumbnailLru<Bitmap>(4)

    // Dedicated single-thread executor so MediaMetadataRetriever is always opened, queried,
    // and released on the exact same thread (never calling release() concurrently from another thread).
    private val extractorExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "quern-seek-thumb").apply { isDaemon = true }
    }

    @Volatile
    var disabledForStream: Boolean = false
        private set

    @Volatile
    private var closed: Boolean = false

    @Volatile
    var lastExtractionDurationMs: Long = 0L
        private set

    // Accessed only on extractorExecutor (except activeDataSource.abort() which is thread-safe).
    private var sharedRetriever: MediaMetadataRetriever? = null
    @Volatile
    private var activeDataSource: HttpRangeMediaDataSource? = null
    private val extractionInFlight = AtomicBoolean(false)

    private var serverMetaChecked = false
    private var trickplayBaseUrl: String? = null
    private var trickplayItemId: String? = null
    private var trickplaySpec: TrickplaySpec? = null
    private var plexBifUrl: String? = null
    private var plexBifIndexBytes: ByteArray? = null

    fun getCached(positionMs: Long, stepMs: Long): Bitmap? =
        bitmapCache.get(SeekPreviewPolicy.cacheKeyForPosition(positionMs, stepMs))

    suspend fun loadThumbnail(
        positionMs: Long,
        stepMs: Long,
        settingEnabled: Boolean,
        videoWidth: Int,
        videoHeight: Int,
        codecString: String?
    ): Bitmap? {
        if (!settingEnabled || disabledForStream || closed) return null
        val bucketKey = SeekPreviewPolicy.cacheKeyForPosition(positionMs, stepMs)
        bitmapCache.get(bucketKey)?.let { return it }

        // If a previous extraction is still unwinding, don't queue up or block
        if (!extractionInFlight.compareAndSet(false, true)) {
            return null
        }

        val startMs = runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
        val resultDeferred = CompletableDeferred<Bitmap?>()
        val submitted = runCatching {
            extractorExecutor.execute {
                try {
                    val bmp = runExtractionOnWorkerThread(
                        bucketKey = bucketKey,
                        settingEnabled = settingEnabled,
                        videoWidth = videoWidth,
                        videoHeight = videoHeight,
                        codecString = codecString
                    )
                    resultDeferred.complete(bmp)
                } catch (_: Throwable) {
                    disabledForStream = true
                    releaseRetrieverOnWorkerThread()
                    resultDeferred.complete(null)
                } finally {
                    if (disabledForStream || closed) {
                        releaseRetrieverOnWorkerThread()
                    }
                    extractionInFlight.set(false)
                }
            }
            true
        }.getOrDefault(false)

        if (!submitted) {
            extractionInFlight.set(false)
            return null
        }

        val outcome = withTimeoutOrNull(extractionTimeoutMs) {
            resultDeferred.await()
        }
        val elapsed = runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() } - startMs
        lastExtractionDurationMs = elapsed

        if (outcome == null) {
            if (!resultDeferred.isCompleted) {
                // True timeout: disable for this stream, abort the in-flight HTTP call so the
                // retriever unwinds quickly on its own thread, and return null immediately.
                disabledForStream = true
                activeDataSource?.close()
            }
            return null
        }

        if (!closed) {
            bitmapCache.put(bucketKey, outcome)
        }
        return outcome
    }

    private fun runExtractionOnWorkerThread(
        bucketKey: Long,
        settingEnabled: Boolean,
        videoWidth: Int,
        videoHeight: Int,
        codecString: String?
    ): Bitmap? {
        if (disabledForStream || closed) return null

        if (customDeviceExtractor != null) {
            if (!SeekPreviewPolicy.shouldAllowDeviceExtraction(
                    settingEnabled = settingEnabled,
                    streamDisabledForSession = disabledForStream,
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    codecString = codecString
                )
            ) {
                return null
            }
            return customDeviceExtractor.invoke(bucketKey)
        }

        // A & B: Server-provided trickplay (Jellyfin/Emby) or BIF (Plex)
        if (!serverMetaChecked) {
            serverMetaChecked = true
            probeServerThumbnailSource()
        }

        val trickSpec = trickplaySpec
        if (trickSpec != null && trickplayBaseUrl != null && trickplayItemId != null) {
            fetchTrickplayTile(trickplayBaseUrl!!, trickplayItemId!!, trickSpec, bucketKey)?.let {
                return it
            }
        }

        val bifUrl = plexBifUrl
        val bifIndex = plexBifIndexBytes
        if (bifUrl != null && bifIndex != null) {
            fetchPlexBifFrame(bifUrl, bifIndex, bucketKey)?.let {
                return it
            }
        }

        // C: Reusable on-device MediaMetadataRetriever for HTTP addon/Debrid files
        if (!SeekPreviewPolicy.shouldAllowDeviceExtraction(
                settingEnabled = settingEnabled,
                streamDisabledForSession = disabledForStream,
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                codecString = codecString
            )
        ) {
            return null
        }

        val url = stream.url?.takeIf { it.isNotBlank() } ?: return null
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return null
        }
        val lowerPath = runCatching { URI(url).path?.lowercase().orEmpty() }.getOrDefault("")
        if (lowerPath.endsWith(".m3u8") || lowerPath.endsWith(".mpd")) {
            return null
        }

        return extractFrameWithSharedRetriever(url, stream.headers, bucketKey)
    }

    private fun extractFrameWithSharedRetriever(
        url: String,
        headers: Map<String, String>,
        positionMs: Long
    ): Bitmap? {
        val retriever = sharedRetriever ?: run {
            val ds = HttpRangeMediaDataSource(url, headers, httpClient)
            activeDataSource = ds
            val created = MediaMetadataRetriever()
            try {
                created.setDataSource(ds)
                sharedRetriever = created
                created
            } catch (t: Throwable) {
                runCatching { created.release() }
                runCatching { ds.close() }
                if (activeDataSource === ds) activeDataSource = null
                throw t
            }
        }
        val timeUs = positionMs.coerceAtLeast(0L) * 1_000L
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(
                timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                SeekPreviewPolicy.THUMB_WIDTH,
                SeekPreviewPolicy.THUMB_HEIGHT
            )
        } else {
            val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            raw?.let {
                Bitmap.createScaledBitmap(it, SeekPreviewPolicy.THUMB_WIDTH, SeekPreviewPolicy.THUMB_HEIGHT, true)
            }
        }
    }

    private fun releaseRetrieverOnWorkerThread() {
        val r = sharedRetriever
        sharedRetriever = null
        if (r != null) {
            runCatching { r.release() }
        }
        val ds = activeDataSource
        activeDataSource = null
        if (ds != null) {
            runCatching { ds.close() }
        }
    }

    private fun probeServerThumbnailSource() {
        val url = stream.url?.takeIf { it.isNotBlank() } ?: return
        val uri = runCatching { URI(url) }.getOrNull() ?: return
        val scheme = uri.scheme ?: return
        val host = uri.host ?: return
        val portPart = if (uri.port > 0) ":${uri.port}" else ""
        val originBase = "$scheme://$host$portPart"
        val path = uri.path.orEmpty()

        when (stream.origin) {
            SourceOrigin.JELLYFIN, SourceOrigin.EMBY -> {
                val match = Regex("""/Videos/([^/]+)/""", RegexOption.IGNORE_CASE).find(path)
                val itemId = match?.groupValues?.getOrNull(1) ?: return
                val req = Request.Builder()
                    .url("$originBase/Items?Ids=$itemId&Fields=Trickplay")
                    .header("Accept", "application/json")
                    .build()
                runCatching {
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return
                        val root = json.parseToJsonElement(resp.body?.string().orEmpty()).asJsonObjectOrNull() ?: return
                        val firstItem = root.arrOrNull("Items")?.firstOrNull()?.asJsonObjectOrNull() ?: return
                        val trickObj = firstItem.objOrNull("Trickplay") ?: return
                        val mediaSourceMap = trickObj.values.firstOrNull()?.asJsonObjectOrNull() ?: return
                        val chosen = mediaSourceMap.values
                            .mapNotNull { it.asJsonObjectOrNull() }
                            .minByOrNull { kotlin.math.abs((it.intOrNull("Width") ?: 320) - 320) }
                            ?: return
                        val spec = TrickplaySpec(
                            width = chosen.intOrNull("Width") ?: return,
                            height = chosen.intOrNull("Height") ?: return,
                            tileWidth = chosen.intOrNull("TileWidth") ?: return,
                            tileHeight = chosen.intOrNull("TileHeight") ?: return,
                            intervalMs = (chosen.intOrNull("Interval") ?: return).toLong(),
                            thumbnailCount = chosen.intOrNull("ThumbnailCount") ?: return
                        )
                        trickplayBaseUrl = originBase
                        trickplayItemId = itemId
                        trickplaySpec = spec
                    }
                }
            }
            SourceOrigin.PLEX -> {
                val match = Regex("""/library/parts/(\d+)/""").find(path)
                val partId = match?.groupValues?.getOrNull(1) ?: return
                val bifUrl = "$originBase/library/parts/$partId/indexes/sd"
                val req = Request.Builder()
                    .url(bifUrl)
                    .header("Range", "bytes=0-65535")
                    .build()
                runCatching {
                    httpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful || resp.code == 206) {
                            val bytes = resp.body?.bytes()
                            if (bytes != null && SeekPreviewPolicy.parseBifFrameRange(bytes, 0L) != null) {
                                plexBifUrl = bifUrl
                                plexBifIndexBytes = bytes
                            }
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    private fun fetchTrickplayTile(
        originBase: String,
        itemId: String,
        spec: TrickplaySpec,
        positionMs: Long
    ): Bitmap? {
        val crop = SeekPreviewPolicy.resolveTrickplayTile(spec, positionMs) ?: return null
        val sheetKey = crop.sheetIndex.toLong()
        val sheet = sheetCache.get(sheetKey) ?: run {
            val req = Request.Builder()
                .url("$originBase/Videos/$itemId/Trickplay/${spec.width}/${crop.sheetIndex}.jpg")
                .build()
            val decoded = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }.getOrNull() ?: return null
            sheetCache.put(sheetKey, decoded)
            decoded
        }
        if (crop.srcLeft + crop.srcWidth > sheet.width || crop.srcTop + crop.srcHeight > sheet.height) {
            return null
        }
        return runCatching {
            val tile = Bitmap.createBitmap(sheet, crop.srcLeft, crop.srcTop, crop.srcWidth, crop.srcHeight)
            Bitmap.createScaledBitmap(tile, SeekPreviewPolicy.THUMB_WIDTH, SeekPreviewPolicy.THUMB_HEIGHT, true)
        }.getOrNull()
    }

    private fun fetchPlexBifFrame(bifUrl: String, indexBytes: ByteArray, positionMs: Long): Bitmap? {
        val range = SeekPreviewPolicy.parseBifFrameRange(indexBytes, positionMs) ?: return null
        val endByte = range.offsetBytes + range.lengthBytes - 1L
        val req = Request.Builder()
            .url(bifUrl)
            .header("Range", "bytes=${range.offsetBytes}-$endByte")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use null
                Bitmap.createScaledBitmap(bmp, SeekPreviewPolicy.THUMB_WIDTH, SeekPreviewPolicy.THUMB_HEIGHT, true)
            }
        }.getOrNull()
    }

    override fun close() {
        if (closed) return
        closed = true
        disabledForStream = true
        bitmapCache.clear()
        sheetCache.clear()
        plexBifIndexBytes = null
        // Abort any in-flight HTTP call immediately so a blocked retriever fails fast
        activeDataSource?.close()
        // Release the retriever safely on its own worker thread, then shut down the executor
        runCatching {
            extractorExecutor.execute { releaseRetrieverOnWorkerThread() }
        }
        extractorExecutor.shutdown()
    }
}

/**
 * Cancellable [MediaDataSource] backed by HTTP Range requests via [OkHttpClient] (no cookies,
 * player headers forwarded, never logs URLs). Closing cancels any in-flight OkHttp [Call] and
 * makes subsequent [readAt] calls return -1 immediately.
 */
internal class HttpRangeMediaDataSource(
    private val url: String,
    private val headers: Map<String, String>,
    private val httpClient: OkHttpClient
) : MediaDataSource() {
    @Volatile
    private var closed: Boolean = false
    @Volatile
    private var inFlightCall: Call? = null
    private var totalSize: Long = -1L
    private var cachedStart: Long = -1L
    private var cachedBytes: ByteArray? = null

    val isClosed: Boolean
        get() = closed

    override fun getSize(): Long {
        if (closed) return -1L
        if (totalSize >= 0L) return totalSize
        val call = httpClient.newCall(buildRangeRequest(0L, 0L))
        inFlightCall = call
        return try {
            if (closed) {
                call.cancel()
                return -1L
            }
            call.execute().use { resp ->
                val contentRange = resp.header("Content-Range")
                val fromRange = contentRange?.substringAfterLast('/')?.toLongOrNull()
                val fromLen = resp.header("Content-Length")?.toLongOrNull()
                totalSize = fromRange ?: fromLen ?: -1L
            }
            totalSize
        } catch (_: Throwable) {
            -1L
        } finally {
            if (inFlightCall === call) inFlightCall = null
        }
    }

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (closed) return -1
        if (size <= 0) return 0
        val fileSize = getSize()
        if (closed) return -1
        if (fileSize in 0L..position) return -1

        val cached = cachedBytes
        if (cached != null && cachedStart >= 0L &&
            position >= cachedStart && position < cachedStart + cached.size
        ) {
            val localOffset = (position - cachedStart).toInt()
            val available = cached.size - localOffset
            val toCopy = minOf(size, available)
            System.arraycopy(cached, localOffset, buffer, offset, toCopy)
            return toCopy
        }

        val chunkSize = maxOf(size, CHUNK_BYTES).coerceAtMost(MAX_CHUNK_BYTES)
        val endByte = if (fileSize > 0L) {
            minOf(position + chunkSize - 1L, fileSize - 1L)
        } else {
            position + chunkSize - 1L
        }
        val call = httpClient.newCall(buildRangeRequest(position, endByte))
        inFlightCall = call
        return try {
            if (closed) {
                call.cancel()
                return -1
            }
            call.execute().use { resp ->
                if (closed || (!resp.isSuccessful && resp.code != 206)) return -1
                val bytes = resp.body?.bytes() ?: return -1
                if (closed || bytes.isEmpty()) return -1
                cachedStart = position
                cachedBytes = bytes
                val toCopy = minOf(size, bytes.size)
                System.arraycopy(bytes, 0, buffer, offset, toCopy)
                toCopy
            }
        } catch (_: Throwable) {
            -1
        } finally {
            if (inFlightCall === call) inFlightCall = null
        }
    }

    private fun buildRangeRequest(start: Long, end: Long): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Range", "bytes=$start-$end")
        headers.forEach { (k, v) ->
            if (!k.equals("Cookie", ignoreCase = true) && !k.equals("Range", ignoreCase = true)) {
                builder.header(k, v)
            }
        }
        return builder.build()
    }

    override fun close() {
        closed = true
        inFlightCall?.cancel()
        inFlightCall = null
        cachedBytes = null
        cachedStart = -1L
    }

    companion object {
        private const val CHUNK_BYTES = 256 * 1024
        private const val MAX_CHUNK_BYTES = 512 * 1024
    }
}
