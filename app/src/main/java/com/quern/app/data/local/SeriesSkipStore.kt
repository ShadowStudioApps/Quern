package com.quern.app.data.local

import android.content.Context
import android.content.SharedPreferences
import com.quern.app.player.SeriesPlaybackPolicy
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Per-series user-configured skip timings (set once per series, applied to every episode).
 * - Recap and Intro are stored as [start, end) offsets from the start of the episode.
 * - Outro is stored as [outroFromEndMs] (duration before the end of the episode) so it adapts
 *   automatically when episodes in the same series have slightly different runtimes.
 */
@Serializable
data class SeriesSkipTimings(
    val recapStartMs: Long? = null,
    val recapEndMs: Long? = null,
    val introStartMs: Long? = null,
    val introEndMs: Long? = null,
    val outroFromEndMs: Long? = null
) {
    val hasValidRecap: Boolean
        get() = recapStartMs != null && recapEndMs != null && recapStartMs >= 0L && recapEndMs > recapStartMs

    val hasValidIntro: Boolean
        get() = introStartMs != null && introEndMs != null && introStartMs >= 0L && introEndMs > introStartMs

    val hasValidOutro: Boolean
        get() = outroFromEndMs != null && outroFromEndMs > 0L

    val isEmpty: Boolean
        get() = recapStartMs == null && recapEndMs == null &&
            introStartMs == null && introEndMs == null &&
            outroFromEndMs == null

    /**
     * Resolves the outro start timestamp for an episode of length [episodeDurationMs].
     * Returns null when no outro offset is set or the episode is shorter than the offset.
     */
    fun resolveOutroStartMs(episodeDurationMs: Long): Long? {
        val fromEnd = outroFromEndMs ?: return null
        if (fromEnd <= 0L || episodeDurationMs <= fromEnd) return null
        return (episodeDurationMs - fromEnd).coerceAtLeast(0L)
    }

    fun withRecapStart(positionMs: Long): SeriesSkipTimings {
        val start = positionMs.coerceAtLeast(0L)
        val end = recapEndMs?.takeIf { it > start }
        return copy(recapStartMs = start, recapEndMs = end)
    }

    fun withRecapEnd(positionMs: Long): SeriesSkipTimings {
        val end = positionMs.coerceAtLeast(1_000L)
        val start = (recapStartMs ?: 0L).coerceAtMost((end - 1_000L).coerceAtLeast(0L))
        return copy(recapStartMs = start, recapEndMs = end)
    }

    fun clearRecap(): SeriesSkipTimings = copy(recapStartMs = null, recapEndMs = null)

    fun withIntroStart(positionMs: Long): SeriesSkipTimings {
        val start = positionMs.coerceAtLeast(0L)
        val end = introEndMs?.takeIf { it > start }
        return copy(introStartMs = start, introEndMs = end)
    }

    fun withIntroEnd(positionMs: Long): SeriesSkipTimings {
        val end = positionMs.coerceAtLeast(1_000L)
        val start = (introStartMs ?: 0L).coerceAtMost((end - 1_000L).coerceAtLeast(0L))
        return copy(introStartMs = start, introEndMs = end)
    }

    fun clearIntro(): SeriesSkipTimings = copy(introStartMs = null, introEndMs = null)

    fun withOutroAt(positionMs: Long, durationMs: Long): SeriesSkipTimings {
        if (durationMs <= 0L) return this
        val remaining = (durationMs - positionMs.coerceAtLeast(0L)).coerceAtLeast(1_000L)
        if (remaining >= durationMs) return this
        return copy(outroFromEndMs = remaining)
    }

    fun clearOutro(): SeriesSkipTimings = copy(outroFromEndMs = null)
}

/**
 * Local SharedPreferences store for per-series skip timings (client-only, capped at 200 series).
 */
class SeriesSkipStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private var cache: LinkedHashMap<String, SeriesSkipTimings> = load()

    fun get(seriesKey: String): SeriesSkipTimings? {
        val normalized = SeriesPlaybackPolicy.titleProgressKey(seriesKey)
        if (normalized.isEmpty()) return null
        return synchronized(lock) { cache[normalized] }
    }

    fun save(seriesKey: String, timings: SeriesSkipTimings) {
        val normalized = SeriesPlaybackPolicy.titleProgressKey(seriesKey)
        if (normalized.isEmpty()) return
        synchronized(lock) {
            cache.remove(normalized)
            if (!timings.isEmpty) {
                cache[normalized] = timings
                while (cache.size > MAX_SERIES_ENTRIES) {
                    val oldestKey = cache.keys.firstOrNull() ?: break
                    cache.remove(oldestKey)
                }
            }
            persistLocked()
        }
    }

    fun getEpisodeIntro(episodeId: String): SeriesSkipTimings? =
        get(episodeIntroKey(episodeId))

    fun saveEpisodeIntro(episodeId: String, timings: SeriesSkipTimings) {
        save(episodeIntroKey(episodeId), timings)
    }

    // Keep exact episode IDs separate from the legacy whole-series records.
    private fun episodeIntroKey(episodeId: String) = "intro-episode/${episodeId.trim()}"

    fun clear(seriesKey: String) {
        save(seriesKey, SeriesSkipTimings())
    }

    fun clearAll() {
        synchronized(lock) {
            cache.clear()
            prefs.edit().clear().apply()
        }
    }

    private fun load(): LinkedHashMap<String, SeriesSkipTimings> {
        val raw = prefs.getString(KEY_MAP_JSON, null) ?: return LinkedHashMap()
        val parsed = runCatching { json.decodeFromString<Map<String, SeriesSkipTimings>>(raw) }
            .getOrDefault(emptyMap())
        return LinkedHashMap(parsed)
    }

    private fun persistLocked() {
        val encoded = runCatching { json.encodeToString<Map<String, SeriesSkipTimings>>(cache) }
            .getOrNull() ?: return
        prefs.edit().putString(KEY_MAP_JSON, encoded).apply()
    }

    companion object {
        private const val PREFS_NAME = "quern_series_skip_timings_v1"
        private const val KEY_MAP_JSON = "series_skip_timings_map"
        private const val MAX_SERIES_ENTRIES = 200
    }
}
