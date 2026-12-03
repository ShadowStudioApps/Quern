package com.quern.app.data.debrid

import com.quern.app.domain.model.DebridCloudItem
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.floor

/**
 * Pure helper for Debrid subscription expiry calculation and cloud queue partitioning
 * (uncached / downloading queue vs. ready-to-play items).
 */
object DebridStatusHelper {
    private const val DAY_MS = 86_400_000L

    private val dateFormats = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd"
    )

    private val readyStatuses = setOf(
        "ready", "downloaded", "cached", "completed", "complete", "finished", "seeding"
    )

    private val queuedStatusKeywords = listOf(
        "download", "queue", "wait", "magnet", "meta", "compress", "upload", "check", "pause", "pending", "stalled", "caching"
    )

    /**
     * Parses [expiresAt] (ISO-8601 string or Unix epoch seconds/millis) and returns
     * whole days remaining relative to [nowMs]. Returns 0 if expiring within the next 24h,
     * negative if already expired, or null if [expiresAt] cannot be parsed.
     */
    fun daysRemaining(expiresAt: String?, nowMs: Long = System.currentTimeMillis()): Int? {
        val raw = expiresAt?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val expiryMs = parseExpiryMillis(raw) ?: return null
        val diffMs = expiryMs - nowMs
        return floor(diffMs.toDouble() / DAY_MS.toDouble()).toInt()
    }

    fun isExpiringSoon(daysRemaining: Int?): Boolean = daysRemaining != null && daysRemaining <= 7

    fun isUncachedOrQueued(item: DebridCloudItem): Boolean {
        val pct = item.progressPercent
        if (pct != null && pct in 0..99) return true
        val norm = item.status.trim().lowercase(Locale.US)
        if (norm in readyStatuses) return false
        if (norm.contains("error") || norm.contains("fail") || norm.contains("dead")) return true
        return queuedStatusKeywords.any { norm.contains(it) }
    }

    /**
     * Partitions Debrid cloud items into `(uncachedQueue, readyToPlay)`.
     */
    fun partitionCloudItems(items: List<DebridCloudItem>): Pair<List<DebridCloudItem>, List<DebridCloudItem>> {
        val queued = mutableListOf<DebridCloudItem>()
        val ready = mutableListOf<DebridCloudItem>()
        for (item in items) {
            if (isUncachedOrQueued(item)) queued += item else ready += item
        }
        return queued to ready
    }

    private fun parseExpiryMillis(raw: String): Long? {
        // 1. Numeric Unix epoch (seconds or milliseconds)
        raw.toLongOrNull()?.let { numeric ->
            if (numeric <= 0L) return null
            return if (numeric < 10_000_000_000L) numeric * 1000L else numeric
        }
        // Normalize fractional seconds longer than 3 digits (e.g. .000000Z -> .000Z)
        val normalized = raw.replace(Regex("""\.(\d{3})\d+"""), ".$1")
        for (pattern in dateFormats) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }.parse(normalized)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
}
