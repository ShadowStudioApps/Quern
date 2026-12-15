package com.quern.app.player

import android.media.MediaDataSource
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI

/**
 * Bounded LRU cache of fixed-size byte blocks (default 1 MB per block, 8 MB total) so file
 * indexes (MKV Cues / MP4 moov) stay hot in memory while scrubbing across the timeline.
 */
internal class SeekByteBlockCache(
    val blockSizeBytes: Int = DEFAULT_BLOCK_SIZE_BYTES,
    val maxTotalBytes: Int = DEFAULT_MAX_TOTAL_BYTES
) {
    private val blocks = LinkedHashMap<Long, ByteArray>(16, 0.75f, true)
    private var totalBytes: Long = 0L

    @Synchronized
    fun getBlock(blockIndex: Long): ByteArray? = blocks[blockIndex]

    @Synchronized
    fun putBlock(blockIndex: Long, data: ByteArray) {
        val prev = blocks.remove(blockIndex)
        if (prev != null) totalBytes -= prev.size
        blocks[blockIndex] = data
        totalBytes += data.size
        while (totalBytes > maxTotalBytes && blocks.size > 1) {
            val eldest = blocks.entries.iterator().next()
            blocks.remove(eldest.key)
            totalBytes -= eldest.value.size
        }
    }

    @Synchronized
    fun cachedBlockCount(): Int = blocks.size

    @Synchronized
    fun cachedTotalBytes(): Long = totalBytes

    @Synchronized
    fun clear() {
        blocks.clear()
        totalBytes = 0L
    }

    /**
     * Plans a single coalesced byte range covering `[position, position + requestedSize)` aligned
     * to [blockSizeBytes] boundaries, expanding forward to 2–4 MB when [consecutiveSequentialMisses]
     * indicates sequential reading (e.g. a 4K keyframe read in small extractor chunks), capped at
     * [maxFetchBytes] (default 4 MB), [maxTotalBytes] (8 MB), and [fileSize].
     */
    fun planRangeFetch(
        position: Long,
        requestedSize: Int,
        fileSize: Long,
        maxFetchBytes: Int = DEFAULT_MAX_FETCH_BYTES,
        consecutiveSequentialMisses: Int = 0
    ): LongRange {
        val safePos = position.coerceAtLeast(0L)
        val firstBlock = safePos / blockSizeBytes
        val blockStart = firstBlock * blockSizeBytes
        val readAheadBlocks = when {
            consecutiveSequentialMisses >= 2 -> 4L
            consecutiveSequentialMisses == 1 -> 2L
            else -> 1L
        }
        val desiredEndExclusive = safePos + requestedSize.coerceAtLeast(1)
        val requestedLastBlock = ((desiredEndExclusive - 1L) / blockSizeBytes).coerceAtLeast(firstBlock)
        val lastBlock = maxOf(requestedLastBlock, firstBlock + readAheadBlocks - 1L)
        val capBytes = minOf(maxFetchBytes, maxTotalBytes)
        val maxBlocks = (capBytes / blockSizeBytes).coerceAtLeast(1)
        val clampedLastBlock = minOf(lastBlock, firstBlock + maxBlocks - 1L)
        var endInclusive = (clampedLastBlock + 1L) * blockSizeBytes - 1L
        if (fileSize > 0L) {
            endInclusive = minOf(endInclusive, fileSize - 1L)
        }
        return blockStart..maxOf(blockStart, endInclusive)
    }

    companion object {
        const val DEFAULT_BLOCK_SIZE_BYTES = 1024 * 1024 // 1 MB
        const val DEFAULT_MAX_TOTAL_BYTES = 8 * 1024 * 1024 // 8 MB
        const val DEFAULT_MAX_FETCH_BYTES = 4 * 1024 * 1024 // 4 MB
    }
}

/**
 * Cancellable [MediaDataSource] backed by HTTP Range requests via [OkHttpClient]:
 * - Uses [SeekByteBlockCache] (1 MB blocks, 8 MB total LRU) so MKV/MP4 indexes stay in memory.
 * - Coalesces consecutive missing blocks into one larger Range request.
 * - Learns file size from the first real response (no separate 1-byte probe).
 * - Reuses the final redirected URL; re-resolves once on 401/403/404/410.
 * - Never sends custom addon headers to a different host than the original URL, never sends Cookie,
 *   and never logs any URL.
 * - Stops immediately if the server ignores Range (HTTP 200) or returns HTTP 429/503.
 */
internal class HttpRangeMediaDataSource(
    private val originalUrl: String,
    private val headers: Map<String, String>,
    private val httpClient: OkHttpClient,
    internal val blockCache: SeekByteBlockCache = SeekByteBlockCache()
) : MediaDataSource() {

    private val originalHost: String? = runCatching { URI(originalUrl).host?.lowercase() }.getOrNull()
    private val attemptLock = Any()

    @Volatile
    private var closed: Boolean = false
    private var inFlightCall: Call? = null
    private var activeAttemptId: Long = 0L
    @Volatile
    private var attemptAborted: Boolean = false
    @Volatile
    private var attemptReadInterruptedByAbort: Boolean = false
    @Volatile
    private var attemptReadFailed: Boolean = false
    @Volatile
    private var inOpenMode: Boolean = false
    private var openMaxBytes: Long = Long.MAX_VALUE
    private var openMaxRequests: Int = Int.MAX_VALUE
    private var openRequestsUsed: Int = 0
    private var openBytesDownloaded: Long = 0L
    @Volatile
    var openLimitExceeded: Boolean = false
        private set

    @Volatile
    var resolvedUrl: String = originalUrl
        private set
    @Volatile
    var rangeUnsupported: Boolean = false
        private set
    @Volatile
    var fatalHttpStatus: Int? = null
        private set

    private var totalSize: Long = -1L
    private var lastFetchedEndBlock: Long = -2L
    private var consecutiveSequentialMisses: Int = 0

    // Per-extraction telemetry (read on worker thread, never contains URLs)
    @Volatile
    var totalRequests: Int = 0
        private set
    @Volatile
    var totalBytesDownloaded: Long = 0L
        private set
    @Volatile
    var totalReadTimeMs: Long = 0L
        private set

    val isClosed: Boolean
        get() = closed

    val isAttemptAborted: Boolean
        get() = attemptAborted

    val hadAbortedRead: Boolean
        get() = attemptReadInterruptedByAbort

    val hasAttemptReadFailed: Boolean
        get() = attemptReadFailed

    /**
     * Creates a thin [MediaDataSource] adapter for one [android.media.MediaExtractor] instance.
     * Android's `MediaExtractor` calls `close()` on its data source when `setDataSource()` fails
     * or when the extractor is released; closing this adapter closes ONLY the adapter so the
     * shared reader, its cached blocks, resolved URL, and file size stay usable.
     */
    fun newExtractorAdapter(): MediaDataSource = ExtractorAdapter(this)

    private class ExtractorAdapter(
        private val delegate: HttpRangeMediaDataSource
    ) : MediaDataSource() {
        @Volatile
        private var adapterClosed: Boolean = false

        override fun getSize(): Long {
            if (adapterClosed) return -1L
            return delegate.getSize()
        }

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (adapterClosed) return -1
            return delegate.readAt(position, buffer, offset, size)
        }

        override fun close() {
            adapterClosed = true
        }
    }

    fun resetMetrics() {
        totalRequests = 0
        totalBytesDownloaded = 0L
        totalReadTimeMs = 0L
    }

    /**
     * Starts a new read attempt identified by [attemptId]. Blocks already in [blockCache] are
     * preserved for reuse. When [isOpen] is true, any failed network read immediately blocks all
     * remaining reads of this open, and [maxOpenBytes] / [maxOpenRequests] cap the open phase.
     */
    fun beginAttempt(
        attemptId: Long,
        isOpen: Boolean = false,
        maxOpenBytes: Long = SeekPreviewPolicy.OPEN_MAX_BYTES,
        maxOpenRequests: Int = SeekPreviewPolicy.OPEN_MAX_REQUESTS
    ) {
        synchronized(attemptLock) {
            if (closed) return
            activeAttemptId = attemptId
            attemptAborted = false
            attemptReadInterruptedByAbort = false
            attemptReadFailed = false
            inOpenMode = isOpen
            openMaxBytes = if (isOpen) maxOpenBytes else Long.MAX_VALUE
            openMaxRequests = if (isOpen) maxOpenRequests else Int.MAX_VALUE
            openRequestsUsed = 0
            openBytesDownloaded = 0L
            openLimitExceeded = false
        }
    }

    /**
     * Transitions the current attempt out of open mode once `MediaExtractor.setDataSource()`
     * succeeds, keeping the attempt token active for cancellation without enforcing open limits.
     */
    fun endOpenPhase(attemptId: Long) {
        synchronized(attemptLock) {
            if (activeAttemptId == attemptId) {
                inOpenMode = false
                openMaxBytes = Long.MAX_VALUE
                openMaxRequests = Int.MAX_VALUE
            }
        }
    }

    /**
     * Aborts attempt [attemptId] if it is still the active attempt. A late abort from an older
     * attempt never affects a newer attempt. Once aborted, every later `readAt()` and `getSize()`
     * of that attempt fails immediately without network until a new attempt begins.
     */
    fun abortAttempt(attemptId: Long) {
        val callToCancel: Call?
        synchronized(attemptLock) {
            if (activeAttemptId != attemptId) return
            attemptAborted = true
            callToCancel = inFlightCall
            if (callToCancel != null) {
                attemptReadInterruptedByAbort = true
            }
        }
        callToCancel?.cancel()
    }

    private fun isBlockedForRead(): Boolean = synchronized(attemptLock) {
        if (attemptAborted && !closed) {
            attemptReadInterruptedByAbort = true
        }
        closed ||
            rangeUnsupported ||
            fatalHttpStatus != null ||
            attemptAborted ||
            openLimitExceeded ||
            (inOpenMode && attemptReadFailed)
    }

    override fun getSize(): Long {
        if (isBlockedForRead()) return -1L
        if (totalSize >= 0L) return totalSize
        // Fetch block 0 directly so the very first real response gives us BOTH totalSize and block 0.
        if (!fetchRangeIntoCache(0L, blockCache.blockSizeBytes)) {
            return -1L
        }
        return if (isBlockedForRead()) -1L else totalSize
    }

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (isBlockedForRead()) return -1
        if (size <= 0) return 0
        if (position < 0L) return -1
        if (totalSize in 0L..position) return -1

        var copied = 0
        var curPos = position
        var remaining = size

        while (remaining > 0) {
            if (isBlockedForRead()) {
                return -1
            }
            if (totalSize in 0L..curPos) break

            val blockIdx = curPos / blockCache.blockSizeBytes
            val blockOffset = (curPos % blockCache.blockSizeBytes).toInt()
            var block = blockCache.getBlock(blockIdx)
            if (block == null) {
                if (!fetchRangeIntoCache(curPos, remaining)) {
                    return if (isBlockedForRead()) -1 else if (copied > 0) copied else -1
                }
                block = blockCache.getBlock(blockIdx) ?: break
            }
            if (blockOffset >= block.size) break
            val avail = block.size - blockOffset
            val toCopy = minOf(remaining, avail)
            System.arraycopy(block, blockOffset, buffer, offset + copied, toCopy)
            copied += toCopy
            curPos += toCopy
            remaining -= toCopy
        }

        return if (isBlockedForRead()) -1 else if (copied > 0) copied else -1
    }

    private fun fetchRangeIntoCache(position: Long, requestedSize: Int): Boolean {
        if (isBlockedForRead()) return false
        val blockIdx = position.coerceAtLeast(0L) / blockCache.blockSizeBytes
        if (blockIdx == lastFetchedEndBlock + 1L) {
            consecutiveSequentialMisses = (consecutiveSequentialMisses + 1).coerceAtMost(4)
        } else {
            consecutiveSequentialMisses = 0
        }
        val range = blockCache.planRangeFetch(
            position = position,
            requestedSize = requestedSize,
            fileSize = totalSize,
            consecutiveSequentialMisses = consecutiveSequentialMisses
        )
        val ok = executeRangeFetch(resolvedUrl, range, allowReResolve = resolvedUrl != originalUrl)
        if (ok) {
            lastFetchedEndBlock = range.last / blockCache.blockSizeBytes
        }
        return ok
    }

    private fun markAttemptFailed(attemptId: Long) {
        synchronized(attemptLock) {
            if (activeAttemptId == attemptId) {
                attemptReadFailed = true
            }
        }
    }

    private fun executeRangeFetch(
        targetUrl: String,
        range: LongRange,
        allowReResolve: Boolean
    ): Boolean {
        val attemptId: Long
        val call: Call
        val request = buildRangeRequest(targetUrl, range.first, range.last)
        synchronized(attemptLock) {
            if (closed || rangeUnsupported || fatalHttpStatus != null ||
                attemptAborted || openLimitExceeded || (inOpenMode && attemptReadFailed)
            ) {
                return false
            }
            attemptId = activeAttemptId
            if (inOpenMode) {
                if (openRequestsUsed >= openMaxRequests || openBytesDownloaded >= openMaxBytes) {
                    openLimitExceeded = true
                    attemptAborted = true
                    return false
                }
                openRequestsUsed++
            }
            call = httpClient.newCall(request)
            inFlightCall = call
        }

        val t0 = System.currentTimeMillis()
        return try {
            totalRequests++
            call.execute().use { resp ->
                if (isAttemptStopped(attemptId)) return false
                val code = resp.code
                if (code == 429 || code == 503) {
                    fatalHttpStatus = code
                    markAttemptFailed(attemptId)
                    return false
                }
                if ((code == 401 || code == 403 || code == 404 || code == 410) && allowReResolve) {
                    // Resolved redirect expired: resolve once more from originalUrl.
                    resolvedUrl = originalUrl
                    clearInFlightIfSame(call)
                    return executeRangeFetch(originalUrl, range, allowReResolve = false)
                }
                if (code == 200) {
                    // Server ignored Range header: do NOT read the body, close and stop for this stream.
                    rangeUnsupported = true
                    markAttemptFailed(attemptId)
                    return false
                }
                if (code != 206) {
                    markAttemptFailed(attemptId)
                    return false
                }

                // Cache final redirected URL for subsequent requests.
                val finalUrl = resp.request.url.toString()
                if (finalUrl.isNotBlank()) {
                    resolvedUrl = finalUrl
                }

                // Parse total file size from Content-Range: bytes start-end/total
                val contentRange = resp.header("Content-Range")
                val parsedTotal = contentRange?.substringAfterLast('/')?.trim()?.toLongOrNull()
                if (parsedTotal != null && parsedTotal > 0L) {
                    totalSize = parsedTotal
                }

                // Pre-check open byte budget against Content-Length before reading body
                val declaredLen = resp.body?.contentLength() ?: -1L
                if (declaredLen > 0L && wouldExceedOpenBytes(attemptId, declaredLen)) {
                    return false
                }

                val bytes = resp.body?.bytes() ?: run {
                    markAttemptFailed(attemptId)
                    return false
                }
                if (isAttemptStopped(attemptId) || bytes.isEmpty()) {
                    if (bytes.isEmpty()) markAttemptFailed(attemptId)
                    return false
                }
                totalBytesDownloaded += bytes.size
                if (recordOpenBytesAndCheckLimit(attemptId, bytes.size.toLong())) {
                    return false
                }

                // Slice response into aligned blocks in the LRU cache.
                val blockSize = blockCache.blockSizeBytes
                var srcOffset = 0
                var filePos = range.first
                while (srcOffset < bytes.size) {
                    val idx = filePos / blockSize
                    val inBlockOffset = (filePos % blockSize).toInt()
                    val len = minOf(blockSize - inBlockOffset, bytes.size - srcOffset)
                    if (inBlockOffset == 0) {
                        val slice = bytes.copyOfRange(srcOffset, srcOffset + len)
                        blockCache.putBlock(idx, slice)
                    }
                    srcOffset += len
                    filePos += len
                }
                true
            }
        } catch (_: Throwable) {
            synchronized(attemptLock) {
                if (activeAttemptId == attemptId) {
                    if (attemptAborted) {
                        attemptReadInterruptedByAbort = true
                    } else {
                        attemptReadFailed = true
                    }
                }
            }
            false
        } finally {
            totalReadTimeMs += (System.currentTimeMillis() - t0).coerceAtLeast(0L)
            clearInFlightIfSame(call)
        }
    }

    private fun isAttemptStopped(attemptId: Long): Boolean = synchronized(attemptLock) {
        val aborted = attemptAborted && activeAttemptId == attemptId
        if (aborted && !closed) {
            attemptReadInterruptedByAbort = true
        }
        closed || attemptAborted || openLimitExceeded || activeAttemptId != attemptId
    }

    private fun wouldExceedOpenBytes(attemptId: Long, incomingBytes: Long): Boolean = synchronized(attemptLock) {
        if (!inOpenMode || activeAttemptId != attemptId) return@synchronized false
        if (openBytesDownloaded + incomingBytes > openMaxBytes) {
            openLimitExceeded = true
            attemptAborted = true
            return@synchronized true
        }
        false
    }

    private fun recordOpenBytesAndCheckLimit(attemptId: Long, downloadedBytes: Long): Boolean = synchronized(attemptLock) {
        if (!inOpenMode || activeAttemptId != attemptId) return@synchronized false
        openBytesDownloaded += downloadedBytes
        if (openBytesDownloaded > openMaxBytes) {
            openLimitExceeded = true
            attemptAborted = true
            return@synchronized true
        }
        false
    }

    private fun clearInFlightIfSame(call: Call) {
        synchronized(attemptLock) {
            if (inFlightCall === call) inFlightCall = null
        }
    }

    private fun buildRangeRequest(targetUrl: String, start: Long, end: Long): Request {
        val builder = Request.Builder()
            .url(targetUrl)
            .header("Range", "bytes=$start-$end")
        val targetHost = runCatching { URI(targetUrl).host?.lowercase() }.getOrNull()
        val sameHost = originalHost != null && targetHost == originalHost
        if (sameHost) {
            headers.forEach { (k, v) ->
                if (!k.equals("Cookie", ignoreCase = true) && !k.equals("Range", ignoreCase = true)) {
                    builder.header(k, v)
                }
            }
        }
        return builder.build()
    }

    fun abortInFlight() {
        val callToCancel: Call?
        synchronized(attemptLock) {
            attemptAborted = true
            callToCancel = inFlightCall
        }
        callToCancel?.cancel()
    }

    override fun close() {
        val callToCancel: Call?
        synchronized(attemptLock) {
            closed = true
            attemptAborted = true
            callToCancel = inFlightCall
            inFlightCall = null
        }
        callToCancel?.cancel()
        blockCache.clear()
    }
}
