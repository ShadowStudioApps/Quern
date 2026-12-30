package com.quern.app.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Process
import android.util.Log
import com.quern.app.BuildConfig
import com.quern.app.data.arrOrNull
import com.quern.app.data.asJsonObjectOrNull
import com.quern.app.data.intOrNull
import com.quern.app.data.objOrNull
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.Closeable
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class SeekThumbnailUpdate(
    val bucketKey: Long,
    val bitmap: Bitmap
)

/**
 * Extracts and caches <= 320x180 seek preview thumbnails for a single playback stream.
 *
 * Priority order:
 * A. Jellyfin / Emby Trickplay sprite sheets (via [httpClient] with header auth, never tokens in URL).
 * B. Plex BIF preview index (via [httpClient] with header auth, never tokens in URL).
 * C. [MediaExtractor] + capability-matched [MediaCodec] over a block-cached cancellable Range
 *    [HttpRangeMediaDataSource]: software first whenever its profile list covers the video;
 *    guarded hardware decoder for 10-bit HEVC / HDR10 / Dolby Vision 7 & 8 base layer.
 *    Never uses [android.media.MediaMetadataRetriever].
 */
class SeekPreviewThumbnailProvider(
    private val stream: StreamSource,
    private val httpClient: OkHttpClient,
    private val firstTimeoutMs: Long = SeekPreviewPolicy.FIRST_EXTRACTION_TIMEOUT_MS,
    private val subsequentTimeoutMs: Long = SeekPreviewPolicy.SUBSEQUENT_EXTRACTION_TIMEOUT_MS,
    private val idleReleaseMs: Long = SeekPreviewPolicy.DECODER_IDLE_RELEASE_MS,
    private val hardwareGuard: SeekPreviewHardwareGuard = SeekPreviewHardwareGuard.processGlobal,
    private val customDeviceExtractor: ((positionMs: Long) -> Bitmap?)? = null
) : Closeable {

    private data class ScrubRequest(
        val bucketKey: Long,
        val stepMs: Long,
        val durationMs: Long,
        val direction: Int,
        val settingEnabled: Boolean,
        val videoWidth: Int,
        val videoHeight: Int,
        val codecString: String?,
        val allowNetworkRead: Boolean,
        val generation: Int,
        val completion: CompletableDeferred<Bitmap?>? = null
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val bitmapCache = SeekThumbnailLru<Bitmap>(SeekPreviewPolicy.CACHE_MAX_ENTRIES)
    private val sheetCache = SeekThumbnailLru<Bitmap>(4)
    private val failureTracker = SeekPreviewFailureTracker()

    private val _latestUpdate = MutableStateFlow<SeekThumbnailUpdate?>(null)
    val latestUpdate: StateFlow<SeekThumbnailUpdate?> = _latestUpdate.asStateFlow()

    private val _streamDisabled = MutableStateFlow(false)
    val streamDisabled: StateFlow<Boolean> = _streamDisabled.asStateFlow()

    // Dedicated single-thread background-priority worker: owns MediaExtractor, MediaCodec, and
    // HTTP Range reads so release() is never called concurrently from another thread.
    private val workerExecutor = Executors.newSingleThreadExecutor { r ->
        Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            r.run()
        }, "quern-seek-thumb").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }
    private val timerExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "quern-seek-timer").apply { isDaemon = true }
    }

    val disabledForStream: Boolean
        get() = failureTracker.disabledForStream || closed

    val consecutiveFailures: Int
        get() = failureTracker.consecutiveFailures

    @Volatile
    private var closed: Boolean = false

    @Volatile
    private var hasCompletedFirstFrame: Boolean = false

    @Volatile
    private var scrubbingActive: Boolean = false

    @Volatile
    private var latestNetworkAllowed: Boolean = true

    @Volatile
    private var playerDecoderName: String? = null

    @Volatile
    var lastExtractionDurationMs: Long = 0L
        private set

    // Incremented on scrubbing end / close to cancel any running extraction without counting a failure.
    private val scrubGeneration = AtomicInteger(0)
    // Monotonic attempt token shared with HttpRangeMediaDataSource so an abort stops all reads of
    // that attempt and a late abort never affects a newer attempt.
    private val nextAttemptId = AtomicLong(1L)
    @Volatile
    private var currentAttemptId: Long = 0L

    // Single-slot newest-position-wins request + worker loop gate
    private val pendingRequest = AtomicReference<ScrubRequest?>(null)
    private val workerScheduled = AtomicBoolean(false)
    @Volatile
    private var idleReleaseFuture: ScheduledFuture<*>? = null

    // Worker-owned decoder & data source state
    @Volatile
    private var activeDataSource: HttpRangeMediaDataSource? = null
    private var extractor: MediaExtractor? = null
    private var selectedTrackIndex: Int = -1
    private var selectedTrackFormat: MediaFormat? = null
    private var resolvedVideoSpec: SeekVideoSpec? = null
    private var activeSelection: DecoderSelection? = null
    private var activeCodec: MediaCodec? = null
    @Volatile
    private var activeCodecIsHardware: Boolean = false
    private var codecHasDecodedAnyFrame: Boolean = false
    private var codecHasReceivedInput: Boolean = false
    private var lastOutputFormat: MediaFormat? = null
    private val unsupportedDecoders = LinkedHashSet<String>()
    private var decoderOpenFailedPermanently: Boolean = false

    // Server-provided trickplay / BIF state (worker-owned)
    private var serverMetaChecked = false
    private var trickplayBaseUrl: String? = null
    private var trickplayItemId: String? = null
    private var trickplaySpec: TrickplaySpec? = null
    private var plexBifUrl: String? = null
    private var plexBifIndexBytes: ByteArray? = null

    fun setPlayerDecoderName(name: String?) {
        playerDecoderName = name
    }

    fun getCached(positionMs: Long, stepMs: Long): Bitmap? =
        bitmapCache.get(SeekPreviewPolicy.cacheKeyForPosition(positionMs, stepMs))

    /**
     * Called when the user enters seek preview mode. Opens the file index ahead of time on the
     * background worker (never when playback starts) if the buffer gate allows network reads.
     */
    fun onScrubbingStarted(
        settingEnabled: Boolean,
        videoWidth: Int,
        videoHeight: Int,
        codecString: String?,
        allowNetworkRead: Boolean
    ) {
        scrubbingActive = true
        latestNetworkAllowed = allowNetworkRead
        cancelIdleRelease()
        if (!settingEnabled || disabledForStream || !allowNetworkRead || customDeviceExtractor != null) return
        if (!SeekPreviewPolicy.shouldAllowDeviceExtraction(settingEnabled, disabledForStream, videoWidth, videoHeight, codecString)) {
            if (SeekPreviewPolicy.isDolbyVisionProfile5(codecString)) {
                markStreamDisabled()
            }
            return
        }
        val gen = scrubGeneration.get()
        runCatching {
            workerExecutor.execute {
                if (closed || disabledForStream || !scrubbingActive || !latestNetworkAllowed) return@execute
                if (scrubGeneration.get() != gen) return@execute
                prepareExtractorWithWatchdog(codecString, gen)
            }
        }
    }

    /**
     * Called when seek preview ends (commit, cancel, or idle):
     * - Immediately cancels any running request and in-flight attempt (not counted as a failure).
     * - Releases a hardware decoder right away asynchronously (never blocks main thread).
     * - Schedules the 10 s idle release for software decoders.
     */
    fun onScrubbingEnded() {
        scrubbingActive = false
        scrubGeneration.incrementAndGet()
        pendingRequest.getAndSet(null)?.completion?.complete(null)
        val activeId = currentAttemptId
        if (activeId > 0L) {
            activeDataSource?.abortAttempt(activeId)
        } else {
            activeDataSource?.abortInFlight()
        }
        if (activeCodecIsHardware) {
            cancelIdleRelease()
            runCatching {
                workerExecutor.execute {
                    if (!scrubbingActive && activeCodecIsHardware) {
                        releaseCodecOnlyOnWorker()
                    }
                }
            }
        } else {
            scheduleIdleDecoderRelease()
        }
    }

    /**
     * Called when ExoPlayer hits a decoder/reclaim error while a preview hardware decoder was open
     * or just closed: disables hardware previews until restart and releases immediately off-thread.
     */
    fun disableHardwareAndReleaseAsync() {
        hardwareGuard.disableHardwareUntilRestart(System.currentTimeMillis())
        scrubbingActive = false
        scrubGeneration.incrementAndGet()
        pendingRequest.getAndSet(null)?.completion?.complete(null)
        val activeId = currentAttemptId
        if (activeId > 0L) {
            activeDataSource?.abortAttempt(activeId)
        } else {
            activeDataSource?.abortInFlight()
        }
        cancelIdleRelease()
        runCatching {
            workerExecutor.execute {
                if (activeCodecIsHardware) {
                    releaseCodecOnlyOnWorker()
                }
            }
        }
    }

    private fun markStreamDisabled() {
        failureTracker.disableImmediately()
        _streamDisabled.value = true
    }

    fun updateBufferGate(allowNetworkRead: Boolean) {
        latestNetworkAllowed = allowNetworkRead
        if (allowNetworkRead && pendingRequest.get() != null) {
            scheduleWorkerLoop()
        }
    }

    /**
     * Requests a thumbnail for [positionMs].
     * - Returns cached bitmap immediately if present.
     * - Otherwise enqueues [positionMs] as the newest target (superseding any older waiting target)
     *   and wakes the background worker. Finished frames always land in the cache and emit on
     *   [latestUpdate], even if the user has already moved on.
     */
    fun requestPosition(
        positionMs: Long,
        stepMs: Long,
        durationMs: Long,
        direction: Int,
        settingEnabled: Boolean,
        videoWidth: Int,
        videoHeight: Int,
        codecString: String?,
        allowNetworkRead: Boolean
    ): Bitmap? {
        latestNetworkAllowed = allowNetworkRead
        if (!settingEnabled || disabledForStream) return null
        cancelIdleRelease()

        val bucketKey = SeekPreviewPolicy.cacheKeyForPosition(positionMs, stepMs)
        val gen = scrubGeneration.get()
        val cached = bitmapCache.get(bucketKey)
        if (cached != null) {
            if (allowNetworkRead && direction != 0 && durationMs > 0L) {
                enqueueRequest(
                    ScrubRequest(
                        bucketKey = bucketKey,
                        stepMs = stepMs,
                        durationMs = durationMs,
                        direction = direction,
                        settingEnabled = settingEnabled,
                        videoWidth = videoWidth,
                        videoHeight = videoHeight,
                        codecString = codecString,
                        allowNetworkRead = true,
                        generation = gen
                    )
                )
            }
            return cached
        }

        if (!allowNetworkRead) return null

        enqueueRequest(
            ScrubRequest(
                bucketKey = bucketKey,
                stepMs = stepMs,
                durationMs = durationMs,
                direction = direction,
                settingEnabled = settingEnabled,
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                codecString = codecString,
                allowNetworkRead = true,
                generation = gen
            )
        )
        return null
    }

    /**
     * Suspend helper (used by tests and direct callers) that submits [positionMs] to the
     * newest-position-wins worker and waits up to the active timeout for its result.
     * Even if the caller cancels or times out, the worker still caches any finished bitmap.
     */
    suspend fun loadThumbnail(
        positionMs: Long,
        stepMs: Long,
        settingEnabled: Boolean,
        videoWidth: Int,
        videoHeight: Int,
        codecString: String?,
        allowNetworkRead: Boolean = true,
        durationMs: Long = 0L,
        direction: Int = 0
    ): Bitmap? {
        latestNetworkAllowed = allowNetworkRead
        if (!settingEnabled || disabledForStream) return null
        val bucketKey = SeekPreviewPolicy.cacheKeyForPosition(positionMs, stepMs)
        bitmapCache.get(bucketKey)?.let { return it }
        if (!allowNetworkRead) return null

        val deferred = CompletableDeferred<Bitmap?>()
        val req = ScrubRequest(
            bucketKey = bucketKey,
            stepMs = stepMs,
            durationMs = durationMs,
            direction = direction,
            settingEnabled = settingEnabled,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            codecString = codecString,
            allowNetworkRead = true,
            generation = scrubGeneration.get(),
            completion = deferred
        )
        enqueueRequest(req)

        val waitBudget = (if (hasCompletedFirstFrame) subsequentTimeoutMs else firstTimeoutMs) + 250L
        return withTimeoutOrNull(waitBudget) {
            deferred.await()
        } ?: bitmapCache.get(bucketKey)
    }

    private fun enqueueRequest(req: ScrubRequest) {
        if (closed || disabledForStream) {
            req.completion?.complete(null)
            return
        }
        val replaced = pendingRequest.getAndSet(req)
        if (replaced != null && replaced.bucketKey != req.bucketKey) {
            replaced.completion?.complete(bitmapCache.get(replaced.bucketKey))
        }
        scheduleWorkerLoop()
    }

    private fun scheduleWorkerLoop() {
        if (closed || disabledForStream) return
        if (!workerScheduled.compareAndSet(false, true)) return
        val submitted = runCatching {
            workerExecutor.execute {
                try {
                    drainWorkerQueue()
                } finally {
                    workerScheduled.set(false)
                    if (!closed && !disabledForStream && pendingRequest.get() != null && latestNetworkAllowed) {
                        scheduleWorkerLoop()
                    }
                }
            }
            true
        }.getOrDefault(false)
        if (!submitted) {
            workerScheduled.set(false)
        }
    }

    private fun drainWorkerQueue() {
        while (!closed && !disabledForStream) {
            val req = pendingRequest.getAndSet(null) ?: break
            if (!req.settingEnabled || !latestNetworkAllowed || scrubGeneration.get() != req.generation) {
                req.completion?.complete(bitmapCache.get(req.bucketKey))
                continue
            }

            // Primary target (might already be cached if this request was only for prefetch)
            val existing = bitmapCache.get(req.bucketKey)
            val primaryBmp = existing ?: extractOneWithWatchdog(req.bucketKey, req, isPrefetch = false)
            req.completion?.complete(primaryBmp)

            // If user already moved on or ended scrubbing while we were decoding, loop immediately.
            if (pendingRequest.get() != null || scrubGeneration.get() != req.generation) continue

            // User stopped on this position: prepare at most 2 next positions in the same direction.
            if (scrubbingActive && !closed && !disabledForStream && latestNetworkAllowed &&
                req.direction != 0 && req.durationMs > 0L
            ) {
                val prefetchKeys = SeekPreviewPolicy.computePrefetchTargets(
                    bucketPosMs = req.bucketKey,
                    direction = req.direction,
                    stepMs = req.stepMs,
                    durationMs = req.durationMs,
                    count = SeekPreviewPolicy.PREFETCH_COUNT
                )
                for (nextKey in prefetchKeys) {
                    if (closed || disabledForStream || !scrubbingActive || !latestNetworkAllowed) break
                    if (pendingRequest.get() != null || scrubGeneration.get() != req.generation) break
                    if (bitmapCache.get(nextKey) != null) continue
                    extractOneWithWatchdog(nextKey, req, isPrefetch = true)
                }
            }
        }
    }

    private fun prepareExtractorWithWatchdog(codecString: String?, generation: Int) {
        if (closed || disabledForStream || !scrubbingActive || !latestNetworkAllowed) return
        val isCancelled: () -> Boolean = { closed || scrubGeneration.get() != generation }
        if (isCancelled()) return

        val attemptId = nextAttemptId.getAndIncrement()
        currentAttemptId = attemptId
        val timedOut = AtomicBoolean(false)
        val watchdog = runCatching {
            timerExecutor.schedule({
                timedOut.set(true)
                activeDataSource?.abortAttempt(attemptId)
            }, firstTimeoutMs, TimeUnit.MILLISECONDS)
        }.getOrNull()

        val totalStartMs = System.currentTimeMillis()
        activeDataSource?.resetMetrics()
        var reason = "ok"
        var opened = false
        try {
            if (!serverMetaChecked) {
                serverMetaChecked = true
                probeServerThumbnailSource()
            }
            if (trickplaySpec != null || plexBifUrl != null) {
                opened = true
            } else if (!isCancelled() && !timedOut.get()) {
                opened = ensureExtractorReady(
                    codecString = codecString,
                    attemptId = attemptId,
                    isTimedOutOrCancelled = { timedOut.get() || isCancelled() },
                    onReason = { reason = it }
                )
            }
        } catch (t: Throwable) {
            opened = false
            reason = t.javaClass.simpleName
        } finally {
            watchdog?.cancel(false)
        }

        val totalMs = (System.currentTimeMillis() - totalStartMs).coerceAtLeast(0L)
        val cancelled = isCancelled()
        val ds = activeDataSource
        val fatalHttp = ds?.fatalHttpStatus
        if (ds?.openLimitExceeded == true) {
            reason = "no_index"
            markStreamDisabled()
            releaseAllOnWorker()
        } else if (ds?.rangeUnsupported == true) {
            reason = "http_200"
            markStreamDisabled()
            releaseAllOnWorker()
        } else if (fatalHttp == 429 || fatalHttp == 503) {
            reason = "http_$fatalHttp"
            markStreamDisabled()
            releaseAllOnWorker()
        } else if (decoderOpenFailedPermanently) {
            if (reason == "ok") reason = "no_codec"
            markStreamDisabled()
            releaseAllOnWorker()
        } else if (!opened && !closed && !disabledForStream && !cancelled) {
            if (timedOut.get()) {
                reason = "timeout"
            } else if (reason == "cancelled") {
                reason = "open_read_failed"
            }
            val nowDisabled = failureTracker.recordFailure()
            if (nowDisabled) {
                _streamDisabled.value = true
                releaseAllOnWorker()
            }
        } else if (cancelled && !opened) {
            reason = "cancelled"
        }

        // Never reuse an extractor after an aborted or failed read.
        if (SeekPreviewPolicy.shouldDiscardExtractorAfterAttempt(
                hadAbortedRead = ds?.hadAbortedRead == true,
                hadFailedRead = ds?.hasAttemptReadFailed == true
            )
        ) {
            releaseExtractorOnlyOnWorker()
        }

        if (BuildConfig.DEBUG && !opened) {
            val reqs = ds?.totalRequests ?: 0
            val bytes = ds?.totalBytesDownloaded ?: 0L
            val readMs = ds?.totalReadTimeMs ?: 0L
            val bits = resolvedVideoSpec?.requiredBitDepth ?: 0
            runCatching {
                Log.d(
                    TAG,
                    "prepare openMs=$totalMs readMs=$readMs reqs=$reqs bytes=$bytes " +
                        "bits=$bits reason=$reason fails=${failureTracker.consecutiveFailures} disabled=$disabledForStream"
                )
            }
        }
    }

    private fun extractOneWithWatchdog(
        bucketKey: Long,
        req: ScrubRequest,
        isPrefetch: Boolean
    ): Bitmap? {
        if (closed || disabledForStream) return null
        val isCancelled: () -> Boolean = { closed || scrubGeneration.get() != req.generation }
        if (isCancelled()) return null

        val attemptId = nextAttemptId.getAndIncrement()
        currentAttemptId = attemptId
        val timeoutMs = if (hasCompletedFirstFrame) subsequentTimeoutMs else firstTimeoutMs
        val timedOut = AtomicBoolean(false)
        val watchdog = runCatching {
            timerExecutor.schedule({
                timedOut.set(true)
                activeDataSource?.abortAttempt(attemptId)
            }, timeoutMs, TimeUnit.MILLISECONDS)
        }.getOrNull()

        val totalStartMs = System.currentTimeMillis()
        activeDataSource?.resetMetrics()
        var openMs = 0L
        var decodeMs = 0L
        var result: Bitmap? = null
        var failureReason = "ok"

        try {
            val outcome = runExtractionOnWorker(
                bucketKey = bucketKey,
                attemptId = attemptId,
                settingEnabled = req.settingEnabled,
                videoWidth = req.videoWidth,
                videoHeight = req.videoHeight,
                codecString = req.codecString,
                deadlineMs = totalStartMs + timeoutMs,
                isTimedOutOrCancelled = { timedOut.get() || isCancelled() },
                onOpenMeasured = { openMs = it },
                onDecodeMeasured = { decodeMs = it },
                onReason = { failureReason = it }
            )
            result = outcome
        } catch (t: Throwable) {
            result = null
            failureReason = t.javaClass.simpleName
        } finally {
            watchdog?.cancel(false)
        }

        val totalMs = (System.currentTimeMillis() - totalStartMs).coerceAtLeast(0L)
        lastExtractionDurationMs = totalMs
        val cancelled = isCancelled()
        if (cancelled && result == null) {
            failureReason = "cancelled"
        } else if (result == null) {
            if (timedOut.get()) {
                failureReason = "timeout"
            } else if (failureReason == "cancelled") {
                failureReason = "read_failed"
            }
        }

        // Check fatal HTTP / index conditions (open limit, 200 instead of 206, 429, 503) or permanent codec absence.
        val ds = activeDataSource
        val fatalHttp = ds?.fatalHttpStatus
        if (ds?.openLimitExceeded == true) {
            failureReason = "no_index"
            markStreamDisabled()
            releaseAllOnWorker()
        } else if (ds?.rangeUnsupported == true) {
            failureReason = "http_200"
            markStreamDisabled()
            releaseAllOnWorker()
        } else if (fatalHttp == 429 || fatalHttp == 503) {
            failureReason = "http_$fatalHttp"
            markStreamDisabled()
            releaseAllOnWorker()
        } else if (decoderOpenFailedPermanently) {
            if (failureReason == "ok") failureReason = "no_codec"
            markStreamDisabled()
            releaseAllOnWorker()
        }

        // Never reuse an extractor after an aborted or failed read in any phase (open, seek, sample read, prefetch).
        if (SeekPreviewPolicy.shouldDiscardExtractorAfterAttempt(
                hadAbortedRead = ds?.hadAbortedRead == true,
                hadFailedRead = ds?.hasAttemptReadFailed == true
            )
        ) {
            releaseExtractorOnlyOnWorker()
        }

        if (result != null && !closed) {
            // Cache immediately on the worker even if the user already moved on!
            bitmapCache.put(bucketKey, result)
            _latestUpdate.value = SeekThumbnailUpdate(bucketKey, result)
            hasCompletedFirstFrame = true
            failureTracker.recordSuccess()
            failureReason = "ok"
        } else if (!closed && !disabledForStream && !cancelled && !isPrefetch) {
            // Cancelled extractions and failed prefetches never count towards the 3-failure limit.
            val nowDisabled = failureTracker.recordFailure()
            if (nowDisabled) {
                _streamDisabled.value = true
                releaseAllOnWorker()
            }
        }

        // If scrubbing ended while a hardware decoder was open, release it right away.
        if (!scrubbingActive && activeCodecIsHardware) {
            releaseCodecOnlyOnWorker()
        }

        if (BuildConfig.DEBUG) {
            val reqs = ds?.totalRequests ?: 0
            val bytes = ds?.totalBytesDownloaded ?: 0L
            val readMs = ds?.totalReadTimeMs ?: 0L
            val codecName = activeSelection?.name ?: "none"
            val isHw = activeSelection?.let { !it.isSoftware } ?: false
            val bits = resolvedVideoSpec?.requiredBitDepth ?: 0
            runCatching {
                Log.d(
                    TAG,
                    "bucket=${bucketKey}ms openMs=$openMs readMs=$readMs decodeMs=$decodeMs totalMs=$totalMs " +
                        "reqs=$reqs bytes=$bytes codec=$codecName hw=$isHw bits=$bits " +
                        "ok=${result != null} prefetch=$isPrefetch reason=$failureReason " +
                        "fails=${failureTracker.consecutiveFailures} disabled=$disabledForStream"
                )
            }
        }

        return result
    }

    private fun runExtractionOnWorker(
        bucketKey: Long,
        attemptId: Long,
        settingEnabled: Boolean,
        videoWidth: Int,
        videoHeight: Int,
        codecString: String?,
        deadlineMs: Long,
        isTimedOutOrCancelled: () -> Boolean,
        onOpenMeasured: (Long) -> Unit,
        onDecodeMeasured: (Long) -> Unit,
        onReason: (String) -> Unit
    ): Bitmap? {
        if (disabledForStream || closed || isTimedOutOrCancelled()) return null

        if (customDeviceExtractor != null) {
            if (!SeekPreviewPolicy.shouldAllowDeviceExtraction(
                    settingEnabled = settingEnabled,
                    streamDisabledForSession = disabledForStream,
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    codecString = codecString
                )
            ) {
                onReason("gated")
                return null
            }
            val t0 = System.currentTimeMillis()
            val bmp = customDeviceExtractor.invoke(bucketKey)
            onDecodeMeasured((System.currentTimeMillis() - t0).coerceAtLeast(0L))
            if (bmp == null) onReason("custom_null")
            return bmp
        }

        // A & B: Server-provided trickplay (Jellyfin/Emby) or BIF (Plex) remain first.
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

        // C: MediaExtractor + capability-matched MediaCodec (software first, guarded hardware fallback).
        if (!SeekPreviewPolicy.shouldAllowDeviceExtraction(
                settingEnabled = settingEnabled,
                streamDisabledForSession = disabledForStream,
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                codecString = codecString
            )
        ) {
            if (SeekPreviewPolicy.isDolbyVisionProfile5(codecString)) {
                decoderOpenFailedPermanently = true
                onReason("dv_profile_5")
            } else {
                onReason("gated")
            }
            return null
        }

        val openStart = System.currentTimeMillis()
        if (!ensureExtractorReady(codecString, attemptId, isTimedOutOrCancelled, onReason)) {
            onOpenMeasured((System.currentTimeMillis() - openStart).coerceAtLeast(0L))
            return null
        }
        onOpenMeasured((System.currentTimeMillis() - openStart).coerceAtLeast(0L))
        if (isTimedOutOrCancelled()) return null

        val decodeStart = System.currentTimeMillis()
        val bmp = decodeFrameWithCandidateFallback(bucketKey, deadlineMs, isTimedOutOrCancelled, onReason)
        onDecodeMeasured((System.currentTimeMillis() - decodeStart).coerceAtLeast(0L))
        return bmp
    }

    private fun ensureExtractorReady(
        codecString: String?,
        attemptId: Long,
        isTimedOutOrCancelled: () -> Boolean,
        onReason: (String) -> Unit
    ): Boolean {
        if (extractor != null && selectedTrackIndex >= 0 && resolvedVideoSpec != null) {
            // Already open: bind the new attempt token without open-mode limits.
            activeDataSource?.beginAttempt(attemptId, isOpen = false)
            return true
        }
        if (decoderOpenFailedPermanently || closed || disabledForStream || isTimedOutOrCancelled()) return false

        val url = stream.url?.takeIf { it.isNotBlank() } ?: run {
            onReason("no_url")
            return false
        }
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            decoderOpenFailedPermanently = true
            onReason("non_http")
            return false
        }
        val lowerPath = runCatching { URI(url).path?.lowercase().orEmpty() }.getOrDefault("")
        if (lowerPath.endsWith(".m3u8") || lowerPath.endsWith(".mpd")) {
            decoderOpenFailedPermanently = true
            onReason("manifest_stream")
            return false
        }

        val ds = activeDataSource ?: HttpRangeMediaDataSource(url, stream.headers, httpClient).also {
            activeDataSource = it
        }
        ds.beginAttempt(
            attemptId = attemptId,
            isOpen = true,
            maxOpenBytes = SeekPreviewPolicy.OPEN_MAX_BYTES,
            maxOpenRequests = SeekPreviewPolicy.OPEN_MAX_REQUESTS
        )
        if (isTimedOutOrCancelled()) {
            ds.abortAttempt(attemptId)
            return false
        }

        val ext = MediaExtractor()
        try {
            // Give each MediaExtractor its own thin adapter so ext.release() / failed setDataSource()
            // closes only the adapter and never closes the shared HttpRangeMediaDataSource or its cache.
            ext.setDataSource(ds.newExtractorAdapter())

            // If ANY read failed, was aborted, or hit open limits during setDataSource(), discard
            // this extractor immediately even if setDataSource() returned tracks, and never mark permanent.
            val openBroken = isTimedOutOrCancelled() ||
                ds.isAttemptAborted ||
                ds.hasAttemptReadFailed ||
                ds.openLimitExceeded
            if (openBroken) {
                runCatching { ext.release() }
                onReason(
                    when {
                        ds.openLimitExceeded -> "no_index"
                        else -> "open_read_failed"
                    }
                )
                return false
            }

            var trackIdx = -1
            var trackFmt: MediaFormat? = null
            for (i in 0 until ext.trackCount) {
                val fmt = ext.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/", ignoreCase = true)) {
                    trackIdx = i
                    trackFmt = fmt
                    break
                }
            }
            if (isTimedOutOrCancelled() || ds.isAttemptAborted || ds.hasAttemptReadFailed || ds.openLimitExceeded) {
                runCatching { ext.release() }
                onReason(if (ds.openLimitExceeded) "no_index" else "open_read_failed")
                return false
            }
            if (trackIdx < 0 || trackFmt == null) {
                runCatching { ext.release() }
                decoderOpenFailedPermanently = true
                onReason("no_video_track")
                return false
            }

            val rawMime = trackFmt.getString(MediaFormat.KEY_MIME).orEmpty()
            val trackProfile = if (trackFmt.containsKey(MediaFormat.KEY_PROFILE)) {
                runCatching { trackFmt.getInteger(MediaFormat.KEY_PROFILE) }.getOrNull()
            } else null
            val colorTransfer = if (trackFmt.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                runCatching { trackFmt.getInteger(MediaFormat.KEY_COLOR_TRANSFER) }.getOrNull()
            } else null

            val spec = SeekPreviewPolicy.resolveVideoSpec(
                rawMime = rawMime,
                trackProfile = trackProfile,
                codecString = codecString,
                colorTransfer = colorTransfer
            )
            resolvedVideoSpec = spec
            if (spec.isDolbyVisionProfile5) {
                runCatching { ext.release() }
                decoderOpenFailedPermanently = true
                onReason("dv_profile_5")
                return false
            }

            val candidates = pickDecoderCandidates(spec)
            if (candidates.isEmpty()) {
                runCatching { ext.release() }
                decoderOpenFailedPermanently = true
                onReason("no_codec")
                return false
            }

            ext.selectTrack(trackIdx)
            ds.endOpenPhase(attemptId)
            extractor = ext
            selectedTrackIndex = trackIdx
            selectedTrackFormat = trackFmt
            return true
        } catch (t: Throwable) {
            runCatching { ext.release() }
            onReason(
                when {
                    ds.openLimitExceeded -> "no_index"
                    else -> "open_${t.javaClass.simpleName}"
                }
            )
            return false
        }
    }

    private fun pickDecoderCandidates(spec: SeekVideoSpec): List<DecoderSelection> {
        val available = queryCodecCandidates(spec.effectiveMime)
        return SeekPreviewPolicy.selectDecoderCandidates(
            spec = spec,
            codecs = available,
            playerDecoderName = playerDecoderName,
            hardwarePreviewsDisabled = hardwareGuard.hardwarePreviewsDisabledUntilRestart,
            excludedNames = unsupportedDecoders
        )
    }

    /**
     * Tries the currently open decoder (or picks the best eligible candidate: software first,
     * guarded hardware fallback). If a decoder fails on its very first frame, it is marked
     * unsupported and we move to the next candidate without using up the 3-failure budget.
     */
    private fun decodeFrameWithCandidateFallback(
        positionMs: Long,
        deadlineMs: Long,
        isTimedOutOrCancelled: () -> Boolean,
        onReason: (String) -> Unit
    ): Bitmap? {
        val spec = resolvedVideoSpec ?: return null

        while (!isTimedOutOrCancelled() && System.currentTimeMillis() < deadlineMs) {
            val selection = activeSelection ?: pickDecoderCandidates(spec).firstOrNull()
            if (selection == null) {
                decoderOpenFailedPermanently = true
                onReason("no_codec")
                return null
            }

            val codec = ensureCodecReady(selection, spec, onReason)
            if (codec == null) {
                // Failed to configure/start -> treat as unsupported and move to next candidate.
                unsupportedDecoders.add(selection.name)
                releaseCodecOnlyOnWorker()
                continue
            }

            val wasFreshDecoder = !codecHasDecodedAnyFrame
            val attempt = decodeSingleFrame(codec, positionMs, deadlineMs, isTimedOutOrCancelled)
            if (attempt.bitmap != null) {
                codecHasDecodedAnyFrame = true
                return attempt.bitmap
            }

            onReason(attempt.reason)
            if (attempt.extractorError) {
                // Extractor threw after an aborted/failed read: release it so the next request reopens.
                releaseExtractorOnlyOnWorker()
            }
            if (!codecHasDecodedAnyFrame && codecHasReceivedInput) {
                // A fresh codec that already received input (sample or EOS) before cancel/timeout
                // must be recreated so we never reuse it without flush() or drop CSD config.
                releaseCodecOnlyOnWorker()
            }
            if (isTimedOutOrCancelled()) {
                return null
            }

            if (wasFreshDecoder && attempt.decoderError) {
                // Software/hardware decoder failed on the first picture -> unsupported, try next.
                unsupportedDecoders.add(selection.name)
                releaseCodecOnlyOnWorker()
                continue
            }

            // Transient failure on an already-working decoder -> reset instance and return null.
            if (attempt.decoderError) {
                releaseCodecOnlyOnWorker()
            }
            return null
        }
        return null
    }

    private data class DecodeAttempt(
        val bitmap: Bitmap?,
        val decoderError: Boolean,
        val extractorError: Boolean = false,
        val reason: String
    )

    private fun ensureCodecReady(
        selection: DecoderSelection,
        spec: SeekVideoSpec,
        onReason: (String) -> Unit
    ): MediaCodec? {
        if (activeCodec != null && activeSelection?.name == selection.name) {
            return activeCodec
        }
        releaseCodecOnlyOnWorker()
        val origFmt = selectedTrackFormat ?: return null

        // Never copy csd-2 from a Dolby Vision track into an HEVC decoder (may hold DV RPU/EL config).
        val csdKeys = if (spec.isDolbyVision) listOf("csd-0", "csd-1") else listOf("csd-0", "csd-1", "csd-2")

        val preferredColorFormat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            spec.requiredBitDepth >= 10 && selection.supportsP010
        ) {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010
        } else {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        }

        val cfgFormat = MediaFormat().apply {
            setString(MediaFormat.KEY_MIME, spec.effectiveMime)
            if (origFmt.containsKey(MediaFormat.KEY_WIDTH)) {
                setInteger(MediaFormat.KEY_WIDTH, origFmt.getInteger(MediaFormat.KEY_WIDTH))
            }
            if (origFmt.containsKey(MediaFormat.KEY_HEIGHT)) {
                setInteger(MediaFormat.KEY_HEIGHT, origFmt.getInteger(MediaFormat.KEY_HEIGHT))
            }
            for (csdKey in csdKeys) {
                if (origFmt.containsKey(csdKey)) {
                    origFmt.getByteBuffer(csdKey)?.let { buf ->
                        val dup = buf.duplicate()
                        dup.rewind()
                        setByteBuffer(csdKey, dup)
                    }
                }
            }
            for (colorKey in listOf(
                MediaFormat.KEY_COLOR_STANDARD,
                MediaFormat.KEY_COLOR_RANGE,
                MediaFormat.KEY_COLOR_TRANSFER
            )) {
                if (origFmt.containsKey(colorKey)) {
                    setInteger(colorKey, origFmt.getInteger(colorKey))
                }
            }
            setInteger(MediaFormat.KEY_COLOR_FORMAT, preferredColorFormat)
            if (!selection.isSoftware) {
                // Hardware decoder guards: lowest priority, low operating rate, and API 35+ lowest importance.
                setInteger(MediaFormat.KEY_PRIORITY, 1)
                setInteger(MediaFormat.KEY_OPERATING_RATE, 15)
                if (Build.VERSION.SDK_INT >= 35) {
                    setInteger("importance", Int.MAX_VALUE)
                }
            }
        }

        return try {
            val codec = MediaCodec.createByCodecName(selection.name)
            codec.configure(cfgFormat, null, null, 0)
            codec.start()
            activeCodec = codec
            activeSelection = selection
            activeCodecIsHardware = !selection.isSoftware
            codecHasDecodedAnyFrame = false
            codecHasReceivedInput = false
            lastOutputFormat = null
            if (!selection.isSoftware) {
                hardwareGuard.onHardwareDecoderOpened()
            }
            codec
        } catch (t: Throwable) {
            onReason("cfg_${t.javaClass.simpleName}")
            releaseCodecOnlyOnWorker()
            null
        }
    }

    private fun decodeSingleFrame(
        codec: MediaCodec,
        positionMs: Long,
        deadlineMs: Long,
        isTimedOutOrCancelled: () -> Boolean
    ): DecodeAttempt {
        val ext = extractor ?: return DecodeAttempt(null, decoderError = false, reason = "no_extractor")

        return try {
            val timeUs = positionMs.coerceAtLeast(0L) * 1_000L
            try {
                ext.seekTo(timeUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            } catch (t: Throwable) {
                return DecodeAttempt(null, decoderError = false, extractorError = true, reason = "seek_${t.javaClass.simpleName}")
            }
            if (isTimedOutOrCancelled()) {
                return DecodeAttempt(null, decoderError = false, reason = "cancelled")
            }
            // Skip flush() on a freshly started codec so Android never drops initial CSD config.
            if (codecHasDecodedAnyFrame) {
                codec.flush()
            }

            var inputEosSent = false
            var queuedSyncSample = false
            val bufferInfo = MediaCodec.BufferInfo()

            while (!isTimedOutOrCancelled() && System.currentTimeMillis() < deadlineMs) {
                if (!inputEosSent) {
                    val inIdx = codec.dequeueInputBuffer(15_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (!queuedSyncSample && inBuf != null) {
                            inBuf.clear()
                            val sampleSize = try {
                                ext.readSampleData(inBuf, 0)
                            } catch (t: Throwable) {
                                return DecodeAttempt(null, decoderError = false, extractorError = true, reason = "read_${t.javaClass.simpleName}")
                            }
                            if (sampleSize > 0) {
                                val pts = ext.sampleTime.coerceAtLeast(0L)
                                val flags = ext.sampleFlags
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, flags)
                                codecHasReceivedInput = true
                                queuedSyncSample = true
                                runCatching { ext.advance() }
                            } else {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                codecHasReceivedInput = true
                                inputEosSent = true
                            }
                        } else {
                            // Queue EOS right after the single sync sample so the decoder flushes the frame out.
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            codecHasReceivedInput = true
                            inputEosSent = true
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 25_000L)
                when {
                    outIdx >= 0 -> {
                        val hasData = bufferInfo.size > 0
                        val bmp = if (hasData) {
                            // Read per-frame output format so reused codecs never lose HDR / range metadata.
                            val frameFormat = runCatching { codec.getOutputFormat(outIdx) }.getOrNull()
                                ?: lastOutputFormat
                                ?: selectedTrackFormat
                            val img = runCatching { codec.getOutputImage(outIdx) }.getOrNull()
                            if (img != null) {
                                img.use { SeekPreviewImageConverter.imageToBitmap(it, frameFormat) }
                            } else {
                                // Fallback for decoders where getOutputImage returns null: read raw buffer safely.
                                val outBuf = runCatching { codec.getOutputBuffer(outIdx) }.getOrNull()
                                if (outBuf != null) {
                                    SeekPreviewImageConverter.outputBufferToBitmap(
                                        buf = outBuf,
                                        offset = bufferInfo.offset,
                                        size = bufferInfo.size,
                                        format = frameFormat
                                    )
                                } else null
                            }
                        } else null
                        codec.releaseOutputBuffer(outIdx, false)
                        if (bmp != null) {
                            return DecodeAttempt(bmp, decoderError = false, reason = "ok")
                        }
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            return DecodeAttempt(null, decoderError = queuedSyncSample, reason = "eos_no_frame")
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        lastOutputFormat = runCatching { codec.outputFormat }.getOrNull()
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputEosSent && System.currentTimeMillis() >= deadlineMs) {
                            return DecodeAttempt(null, decoderError = false, reason = "timeout")
                        }
                    }
                }
            }
            DecodeAttempt(null, decoderError = false, reason = "timeout")
        } catch (t: Throwable) {
            DecodeAttempt(null, decoderError = true, reason = "dec_${t.javaClass.simpleName}")
        }
    }

    private fun queryCodecCandidates(mime: String): List<DecoderCandidateInfo> {
        val list = MediaCodecList(MediaCodecList.ALL_CODECS)
        val out = ArrayList<DecoderCandidateInfo>()
        for (info in list.codecInfos) {
            if (info.isEncoder) continue
            if (info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) continue
            val isSoftware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                info.isSoftwareOnly
            } else {
                SeekPreviewPolicy.isSoftwareOnlyCodecName(info.name)
            }
            val caps = runCatching { info.getCapabilitiesForType(mime) }.getOrNull() ?: continue
            val profiles = caps.profileLevels?.map { it.profile }?.toSet().orEmpty()
            val maxInstances = runCatching { caps.maxSupportedInstances }.getOrDefault(1)
            val colorFormats = caps.colorFormats?.toSet().orEmpty()
            val supportsP010 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010 in colorFormats
            val supportsFlex = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible in colorFormats
            out += DecoderCandidateInfo(
                name = info.name,
                isSoftware = isSoftware,
                supportedProfiles = profiles,
                maxSupportedInstances = maxInstances,
                supportsP010 = supportsP010,
                supportsYuv420Flexible = supportsFlex
            )
        }
        return out
    }

    private fun scheduleIdleDecoderRelease() {
        cancelIdleRelease()
        if (closed) return
        idleReleaseFuture = runCatching {
            timerExecutor.schedule({
                if (!scrubbingActive && !closed) {
                    runCatching {
                        workerExecutor.execute {
                            if (!scrubbingActive) {
                                releaseCodecOnlyOnWorker()
                            }
                        }
                    }
                }
            }, idleReleaseMs, TimeUnit.MILLISECONDS)
        }.getOrNull()
    }

    private fun cancelIdleRelease() {
        idleReleaseFuture?.cancel(false)
        idleReleaseFuture = null
    }

    private fun releaseCodecOnlyOnWorker() {
        val c = activeCodec
        val wasHw = activeCodecIsHardware
        activeCodec = null
        activeSelection = null
        activeCodecIsHardware = false
        codecHasDecodedAnyFrame = false
        codecHasReceivedInput = false
        lastOutputFormat = null
        if (c != null) {
            runCatching { c.stop() }
            runCatching { c.release() }
        }
        if (wasHw) {
            hardwareGuard.onHardwareDecoderClosed(System.currentTimeMillis())
        }
    }

    private fun releaseExtractorOnlyOnWorker() {
        val ext = extractor
        extractor = null
        selectedTrackIndex = -1
        selectedTrackFormat = null
        resolvedVideoSpec = null
        if (ext != null) {
            runCatching { ext.release() }
        }
    }

    private fun releaseAllOnWorker() {
        releaseCodecOnlyOnWorker()
        releaseExtractorOnlyOnWorker()
        val ds = activeDataSource
        activeDataSource = null
        if (ds != null) {
            runCatching { ds.close() }
        }
    }

    // ---- A & B: Jellyfin / Emby Trickplay & Plex BIF (kept first, unchanged) ----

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
        scrubbingActive = false
        scrubGeneration.incrementAndGet()
        markStreamDisabled()
        cancelIdleRelease()
        pendingRequest.getAndSet(null)?.completion?.complete(null)
        bitmapCache.clear()
        sheetCache.clear()
        plexBifIndexBytes = null
        // Abort any in-flight HTTP Range request immediately so closing the player stays instant.
        activeDataSource?.close()
        runCatching {
            workerExecutor.execute { releaseAllOnWorker() }
        }
        workerExecutor.shutdown()
        timerExecutor.shutdownNow()
    }

    companion object {
        private const val TAG = "QuernSeekThumb"
    }
}
