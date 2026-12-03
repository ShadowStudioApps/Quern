package com.quern.app.data

import com.quern.app.data.debrid.DebridStatusHelper
import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.DebridCloudItem
import com.quern.app.domain.model.MediaItem
import com.quern.app.player.SeriesPlaybackPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure helper for:
 * 1. Detecting titles released today ("Released Today" row + daily notification).
 * 2. Matching titles that are "Ready" to play (cached in Debrid cloud or previously worked).
 */
object ReleaseAlertHelper {
    const val RELEASED_TODAY_ROW_ID = "quern_released_today"

    private val nonAlphaNum = Regex("""[^a-z0-9]+""")

    fun todayIsoDate(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }
        return sdf.format(Date(nowMs))
    }

    fun isReleasedToday(releaseDate: String?, todayIso: String): Boolean {
        val raw = releaseDate?.trim()?.takeIf { it.length >= 10 } ?: return false
        return raw.substring(0, 10) == todayIso
    }

    /**
     * Collects unique items released on [todayIso] from [favorites] (prioritized first)
     * and [rows], excluding any existing Released Today row.
     */
    fun findReleasedToday(
        rows: List<CatalogRow>,
        favorites: List<MediaItem>,
        todayIso: String = todayIsoDate()
    ): List<MediaItem> {
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<MediaItem>()

        fun consider(item: MediaItem) {
            if (!isReleasedToday(item.releaseDate, todayIso)) return
            val key = SeriesPlaybackPolicy.titleProgressKey(item.imdbId ?: item.id)
                .ifEmpty { item.id }
            if (seen.add(key)) {
                result += item
            }
        }

        favorites.forEach(::consider)
        rows.forEach { row ->
            if (row.id != RELEASED_TODAY_ROW_ID) {
                row.items.forEach(::consider)
            }
        }
        return result
    }

    fun normalizeTitleForMatch(title: String?): String {
        if (title.isNullOrBlank()) return ""
        return nonAlphaNum.replace(title.lowercase(Locale.US), " ").trim()
    }

    /**
     * Builds a lookup set of keys (both ID keys and normalized title tokens) that are
     * immediately ready to play (ready Debrid cloud items or titles with working source history).
     */
    fun buildReadyTitleKeys(
        cloudItems: List<DebridCloudItem>,
        workedTitleIds: Set<String>
    ): Set<String> {
        val keys = HashSet<String>(workedTitleIds.size + cloudItems.size)
        workedTitleIds.forEach { raw ->
            val clean = SeriesPlaybackPolicy.titleProgressKey(raw)
            if (clean.isNotEmpty()) keys += "id:$clean"
            val trimmed = raw.trim().lowercase(Locale.US)
            if (trimmed.isNotEmpty()) keys += "id:$trimmed"
        }
        cloudItems.forEach { item ->
            if (!DebridStatusHelper.isUncachedOrQueued(item)) {
                val norm = normalizeTitleForMatch(item.name)
                if (norm.length >= 3) keys += "cloud:$norm"
            }
        }
        return keys
    }

    fun isItemReady(item: MediaItem, readyKeys: Set<String>): Boolean {
        if (readyKeys.isEmpty()) return false
        val idKey = SeriesPlaybackPolicy.titleProgressKey(item.id)
        if (idKey.isNotEmpty() && "id:$idKey" in readyKeys) return true
        val imdbKey = item.imdbId?.let { SeriesPlaybackPolicy.titleProgressKey(it) }
        if (!imdbKey.isNullOrEmpty() && "id:$imdbKey" in readyKeys) return true
        if ("id:${item.id.trim().lowercase(Locale.US)}" in readyKeys) return true

        val normTitle = normalizeTitleForMatch(item.title)
        if (normTitle.length >= 3) {
            return readyKeys.any { key ->
                key.startsWith("cloud:") && key.substring(6).contains(normTitle)
            }
        }
        return false
    }
}
