package com.quern.app.ui

import com.quern.app.domain.model.StreamSource
import com.quern.app.domain.model.SubtitleTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Pure coalescing scheduler for progressive Details source/subtitle emissions:
 * - The first update publishes immediately (0 ms delay).
 * - Subsequent updates publish at most once per [windowMs] (default 250 ms), coalescing bursts.
 * - [flush] always publishes any pending update immediately (used on load completion and Play/Resume).
 */
class DetailStreamCoalescer(
    private val scope: CoroutineScope,
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val onPublish: suspend () -> Unit
) {
    private val mutex = Mutex()
    private var hasPublishedFirst = false
    private var lastPublishedAtMs = 0L
    private var dirty = false
    private var scheduledJob: Job? = null

    suspend fun submit() {
        val shouldPublishNow: Boolean
        mutex.withLock {
            dirty = true
            val now = clockMs()
            val elapsed = now - lastPublishedAtMs
            if (!hasPublishedFirst || elapsed >= windowMs) {
                scheduledJob?.cancel()
                scheduledJob = null
                dirty = false
                hasPublishedFirst = true
                lastPublishedAtMs = now
                shouldPublishNow = true
            } else {
                shouldPublishNow = false
                if (scheduledJob?.isActive != true) {
                    val waitMs = (windowMs - elapsed).coerceAtLeast(1L)
                    scheduledJob = scope.launch {
                        delay(waitMs)
                        flush()
                    }
                }
            }
        }
        if (shouldPublishNow) {
            onPublish()
        }
    }

    suspend fun flush() {
        val shouldPublishNow: Boolean
        mutex.withLock {
            scheduledJob?.cancel()
            scheduledJob = null
            if (dirty) {
                dirty = false
                hasPublishedFirst = true
                lastPublishedAtMs = clockMs()
                shouldPublishNow = true
            } else {
                shouldPublishNow = false
            }
        }
        if (shouldPublishNow) {
            onPublish()
        }
    }

    fun cancel() {
        scheduledJob?.cancel()
        scheduledJob = null
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 250L
    }
}

internal data class DetailMergeResult(
    val ordered: List<StreamSource>,
    val topRecommended: StreamSource?,
    val topReason: com.quern.app.data.SourceSelectionReason?,
    val matchedSourceId: String?,
    val allSubs: List<SubtitleTrack>
)
