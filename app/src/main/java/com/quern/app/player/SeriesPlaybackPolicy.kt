package com.quern.app.player

import com.quern.app.data.SourceStreamGuard
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.WatchProgress
import com.quern.app.domain.model.homeEpisodeTag

/**
 * Pure policies for series playback (background next-episode preload, "Still watching?" prompt)
 * and per-item Home hero resume resolution.
 */
object SeriesPlaybackPolicy {
    const val DEFAULT_PRELOAD_PROGRESS_RATIO = 0.90
    const val STILL_WATCHING_DEFAULT_ENABLED = true
    const val STILL_WATCHING_DEFAULT_EPISODES = 3
    const val STILL_WATCHING_TIMEOUT_SECONDS = 60
    val STILL_WATCHING_ALLOWED_COUNTS = listOf(2, 3, 4)

    /**
     * Returns true once an active series episode reaches its outro marker, or 90% of its duration
     * when no outro marker is present. Triggers at most once per episode ([alreadyPreloaded] = false).
     */
    fun shouldPreloadNextEpisode(
        mediaType: MediaType,
        hasNextEpisode: Boolean,
        alreadyPreloaded: Boolean,
        positionMs: Long,
        durationMs: Long,
        outroStartMs: Long?
    ): Boolean {
        if (mediaType != MediaType.SERIES || !hasNextEpisode || alreadyPreloaded) return false
        if (positionMs < 0L) return false
        if (outroStartMs != null && outroStartMs > 0L) {
            return positionMs >= outroStartMs
        }
        if (durationMs <= 0L) return false
        return positionMs >= (durationMs * DEFAULT_PRELOAD_PROGRESS_RATIO).toLong()
    }

    fun sanitizeStillWatchingEpisodes(count: Int): Int =
        if (count in STILL_WATCHING_ALLOWED_COUNTS) count else STILL_WATCHING_DEFAULT_EPISODES

    data class StillWatchingTransition(
        val nextConsecutiveAutoPlays: Int,
        val shouldPauseAndPrompt: Boolean
    )

    /**
     * Tracks consecutive auto-played episodes without user input.
     * - Manual transitions ([isAutoPlay] = false) reset the counter to 0 without prompting.
     * - Auto-play transitions increment the counter; once it reaches [threshold] (when [enabled]),
     *   returns `shouldPauseAndPrompt = true` and resets the counter to 0.
     */
    fun onEpisodeTransition(
        currentConsecutiveAutoPlays: Int,
        isAutoPlay: Boolean,
        enabled: Boolean,
        threshold: Int = STILL_WATCHING_DEFAULT_EPISODES
    ): StillWatchingTransition {
        if (!isAutoPlay) {
            return StillWatchingTransition(nextConsecutiveAutoPlays = 0, shouldPauseAndPrompt = false)
        }
        val nextCount = (currentConsecutiveAutoPlays.coerceAtLeast(0)) + 1
        if (!enabled) {
            return StillWatchingTransition(nextConsecutiveAutoPlays = nextCount, shouldPauseAndPrompt = false)
        }
        val effectiveThreshold = sanitizeStillWatchingEpisodes(threshold)
        return if (nextCount >= effectiveThreshold) {
            StillWatchingTransition(nextConsecutiveAutoPlays = 0, shouldPauseAndPrompt = true)
        } else {
            StillWatchingTransition(nextConsecutiveAutoPlays = nextCount, shouldPauseAndPrompt = false)
        }
    }

    /** Any remote key press or touch input resets the consecutive auto-play counter. */
    fun onUserInput(): Int = 0

    /**
     * Normalizes a content ID into a per-title lookup key without collapsing prefixed IDs such as
     * `tmdb:movie:12345` or `jellyfin:srv:item` onto their namespace prefix.
     */
    fun titleProgressKey(contentId: String): String {
        val trimmed = contentId.trim()
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.startsWith("tt") -> trimmed.substringBefore(":")
            trimmed.startsWith("tmdb:") -> {
                val parts = trimmed.split(":")
                if (parts.size >= 3) "${parts[0]}:${parts[1]}:${parts[2]}" else trimmed
            }
            else -> trimmed
        }
    }

    data class HeroResumeState(
        val progress: WatchProgress,
        val episodeTag: String?,
        val minutesLeft: Long
    )

    /**
     * Resolves whether a specific Home hero [item] has an active, unfinished (partial) resume state
     * from [progressByTitleKey]. Finished titles (>= 92% per [SourceStreamGuard.effectiveStartPositionMs])
     * and items without matching progress return null so the normal Play / View Details CTA is shown.
     */
    fun resolveHeroResumeState(
        item: MediaItem,
        progressByTitleKey: Map<String, WatchProgress>
    ): HeroResumeState? {
        val primaryKey = titleProgressKey(item.id)
        val matched = progressByTitleKey[primaryKey]
            ?: item.imdbId?.takeIf { it.isNotBlank() }?.let { progressByTitleKey[titleProgressKey(it)] }
            ?: return null
        val effectivePos = SourceStreamGuard.effectiveStartPositionMs(matched.positionMs, matched.durationMs)
        if (effectivePos <= 5_000L) return null
        val minsLeft = if (matched.durationMs > 0L) {
            ((matched.durationMs - effectivePos).coerceAtLeast(0L) / 60_000L)
        } else {
            0L
        }
        val episodeTag = matched.homeEpisodeTag().takeIf { item.type == MediaType.SERIES }
        return HeroResumeState(
            progress = matched,
            episodeTag = episodeTag,
            minutesLeft = minsLeft
        )
    }

    private val trailingSeasonEpisodePattern = Regex(""":(\d+):(\d+)$""")
    private val labelSeasonEpisodePattern = Regex("""\bS(\d+)\s*E(\d+)\b""", RegexOption.IGNORE_CASE)

    /**
     * Returns a compact season/episode code for series headlines (e.g. "S1E2"), or null for non-series.
     */
    fun formatCompactEpisodeCode(
        mediaType: MediaType,
        subtitle: String?,
        episodeId: String?,
        contentId: String
    ): String? {
        if (mediaType != MediaType.SERIES) return null
        subtitle?.let { raw ->
            labelSeasonEpisodePattern.find(raw)?.let { m ->
                val s = m.groupValues[1].toIntOrNull()
                val e = m.groupValues[2].toIntOrNull()
                if (s != null && e != null) return "S${s}E${e}"
            }
        }
        val rawId = episodeId?.takeIf { it.isNotBlank() } ?: contentId
        val match = trailingSeasonEpisodePattern.find(rawId.trim()) ?: return null
        val season = match.groupValues[1].toIntOrNull() ?: return null
        val episode = match.groupValues[2].toIntOrNull() ?: return null
        return "S${season}E${episode}"
    }

    /**
     * Formats a clear season/episode label for series playback (e.g. "S1 E3 • Title" or "S1 E3"),
     * falling back to parsing `:season:episode` from [episodeId] or [contentId] when [subtitle] is blank.
     * Returns null for non-series titles.
     */
    fun formatEpisodeDisplayLabel(
        mediaType: MediaType,
        subtitle: String?,
        episodeId: String?,
        contentId: String
    ): String? {
        if (mediaType != MediaType.SERIES) return null
        subtitle?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        val rawId = episodeId?.takeIf { it.isNotBlank() } ?: contentId
        val match = trailingSeasonEpisodePattern.find(rawId.trim()) ?: return null
        val season = match.groupValues[1].toIntOrNull() ?: return null
        val episode = match.groupValues[2].toIntOrNull() ?: return null
        return "S$season E$episode"
    }
}
