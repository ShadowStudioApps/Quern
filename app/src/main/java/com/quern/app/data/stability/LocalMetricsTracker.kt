package com.quern.app.data.stability

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Serializable
enum class MetricEventType {
    HOME_FIRST_ROW,
    PLAYBACK_START,
    PLAYBACK_FIRST_FRAME,
    SOURCE_SWITCH,
    PLAYBACK_FAILURE
}

@Serializable
data class MetricEvent(
    val timestampMs: Long,
    val type: MetricEventType,
    val durationMs: Long? = null,
    val detail: String? = null
) {
    fun formattedTimestampUtc(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(timestampMs))
    }
}

@Serializable
data class MetricsSnapshot(
    val playbackStarts: Int = 0,
    val playbackFailures: Int = 0,
    val sourceSwitches: Int = 0,
    val events: List<MetricEvent> = emptyList()
) {
    /** failure rate = failures / playback starts (null when no playback starts recorded). */
    val failureRate: Double?
        get() = if (playbackStarts > 0) playbackFailures.toDouble() / playbackStarts.toDouble() else null
}

/**
 * Local-only ring buffer of the last [MAX_EVENTS] stability/performance events.
 * Shown only in the Diagnostic Report. Never transmitted anywhere.
 */
class LocalMetricsTracker(
    private val file: File? = null,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    private val elapsedClockMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val events = ArrayDeque<MetricEvent>(MAX_EVENTS)
    private var playbackStarts = 0
    private var playbackFailures = 0
    private var sourceSwitches = 0

    private var launchElapsedMs: Long = elapsedClockMs()
    private var homeFirstRowRecordedThisLaunch: Boolean = false

    private var activePlaybackSessionId: Long = -1L
    private var playbackStartElapsedMs: Long = 0L
    private var firstFrameRecordedForSession: Boolean = false

    init {
        loadFromDisk()
    }

    fun markAppLaunch(atElapsedMs: Long = elapsedClockMs()) = synchronized(lock) {
        launchElapsedMs = atElapsedMs
        homeFirstRowRecordedThisLaunch = false
    }

    fun recordHomeFirstRowLoaded() = synchronized(lock) {
        if (homeFirstRowRecordedThisLaunch) return
        homeFirstRowRecordedThisLaunch = true
        val elapsed = (elapsedClockMs() - launchElapsedMs).coerceAtLeast(0L)
        appendLocked(
            MetricEvent(
                timestampMs = wallClockMs(),
                type = MetricEventType.HOME_FIRST_ROW,
                durationMs = elapsed
            )
        )
    }

    fun recordPlaybackStart(sessionId: Long) = synchronized(lock) {
        if (activePlaybackSessionId == sessionId) return
        activePlaybackSessionId = sessionId
        playbackStartElapsedMs = elapsedClockMs()
        firstFrameRecordedForSession = false
        playbackStarts += 1
        appendLocked(
            MetricEvent(
                timestampMs = wallClockMs(),
                type = MetricEventType.PLAYBACK_START
            )
        )
    }

    fun recordFirstFrameRendered(sessionId: Long) = synchronized(lock) {
        if (activePlaybackSessionId != sessionId || firstFrameRecordedForSession) return
        firstFrameRecordedForSession = true
        val elapsed = (elapsedClockMs() - playbackStartElapsedMs).coerceAtLeast(0L)
        appendLocked(
            MetricEvent(
                timestampMs = wallClockMs(),
                type = MetricEventType.PLAYBACK_FIRST_FRAME,
                durationMs = elapsed
            )
        )
    }

    fun recordSourceSwitch(isAutoFailover: Boolean) = synchronized(lock) {
        sourceSwitches += 1
        appendLocked(
            MetricEvent(
                timestampMs = wallClockMs(),
                type = MetricEventType.SOURCE_SWITCH,
                detail = if (isAutoFailover) "auto" else "manual"
            )
        )
    }

    fun recordPlaybackFailure(errorCodeName: String) = synchronized(lock) {
        playbackFailures += 1
        val safeReason = DiagnosticSanitizer.sanitizeMessage(errorCodeName).take(64)
        appendLocked(
            MetricEvent(
                timestampMs = wallClockMs(),
                type = MetricEventType.PLAYBACK_FAILURE,
                detail = safeReason.ifBlank { "unknown" }
            )
        )
    }

    fun snapshot(): MetricsSnapshot = synchronized(lock) {
        MetricsSnapshot(
            playbackStarts = playbackStarts,
            playbackFailures = playbackFailures,
            sourceSwitches = sourceSwitches,
            events = events.toList()
        )
    }

    private fun appendLocked(event: MetricEvent) {
        if (events.size >= MAX_EVENTS) {
            events.removeFirst()
        }
        events.addLast(event)
        saveToDiskLocked()
    }

    private fun loadFromDisk() {
        val target = file ?: return
        runCatching { diskWriteExecutor.submit {}.get(2, java.util.concurrent.TimeUnit.SECONDS) }
        synchronized(lock) {
            if (!target.isFile) return
            runCatching {
                val raw = target.readText(Charsets.UTF_8)
                if (raw.isBlank()) return
                val snap = json.decodeFromString<MetricsSnapshot>(raw)
                playbackStarts = snap.playbackStarts
                playbackFailures = snap.playbackFailures
                sourceSwitches = snap.sourceSwitches
                events.clear()
                snap.events.takeLast(MAX_EVENTS).forEach { events.addLast(it) }
            }
        }
    }

    private fun saveToDiskLocked() {
        val target = file ?: return
        val encoded = runCatching {
            json.encodeToString(
                MetricsSnapshot(
                    playbackStarts = playbackStarts,
                    playbackFailures = playbackFailures,
                    sourceSwitches = sourceSwitches,
                    events = events.toList()
                )
            )
        }.getOrNull() ?: return
        diskWriteExecutor.execute {
            runCatching {
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "${target.name}.tmp")
                tmp.writeText(encoded, Charsets.UTF_8)
                if (!tmp.renameTo(target)) {
                    target.writeText(encoded, Charsets.UTF_8)
                    tmp.delete()
                }
            }
        }
    }

    companion object {
        const val MAX_EVENTS = 50
        const val FILE_NAME = "metrics.json"
        private val diskWriteExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "quern-metrics-io").apply { isDaemon = true }
        }
    }
}
