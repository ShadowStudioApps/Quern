package com.quern.app.data

import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.TmdbConfig
import com.quern.app.domain.model.WatchProgress
import com.quern.app.player.SeriesPlaybackPolicy
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

data class OutTodayEpisodeEntry(
    val seriesItem: MediaItem,
    val episode: Episode,
    val airDateIso: String
) {
    val episodeCode: String
        get() = "S${episode.seasonNumber} E${episode.episodeNumber}"
}

data class ContinueWatchingOverlay(
    val cards: List<WatchProgress>,
    val newBadgesByCardKey: Map<String, String>
)

@Serializable
data class CachedSeriesEpisode(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val airDate: String? = null
) {
    fun toEpisode(): Episode = Episode(
        id = id,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        title = title,
        airDate = airDate
    )

    companion object {
        fun fromEpisode(ep: Episode): CachedSeriesEpisode = CachedSeriesEpisode(
            id = ep.id,
            seasonNumber = ep.seasonNumber,
            episodeNumber = ep.episodeNumber,
            title = ep.title,
            airDate = ep.airDate
        )
    }
}

@Serializable
data class CachedSeriesEpisodesRecord(
    val canonicalKey: String,
    val fetchedAtMs: Long,
    val episodes: List<CachedSeriesEpisode>
)

@Serializable
private data class OutTodayCacheFilePayload(
    val version: Int = 1,
    val entries: List<CachedSeriesEpisodesRecord> = emptyList()
)

/**
 * Pure policies for "Out today" episodes of followed series:
 * - Followed series collection (Continue Watching + Favorites + watched in last 60 days), deduped & capped at 40.
 * - Single shared 7-day unwatched episode window used by detection, Continue Watching badges, and Details "New" pills.
 * - Display-only Continue Watching overlay ("New · S1 E5" badge, zero DB/sync writes).
 * - Details episode "New" tag and selected-episode scroll target.
 * - Today-only filter for daily phone notifications.
 * - Strict user-only TMDB key gating (never uses the built-in TMDB key for Home rows).
 */
object OutTodayPolicy {
    const val MAX_FOLLOWED_SERIES = 40
    const val RECENT_WATCH_WINDOW_DAYS = 60L
    const val RECENT_WATCH_WINDOW_MS = RECENT_WATCH_WINDOW_DAYS * 24L * 60L * 60L * 1000L
    const val BADGE_EXPIRY_DAYS = 7L
    const val CACHE_TTL_MS = 12L * 60L * 60L * 1000L
    /** An empty episode list usually means the request failed, so it is retried much sooner. */
    const val EMPTY_CACHE_TTL_MS = 60L * 60L * 1000L
    const val CACHE_MAX_ENTRIES = 40
    const val MAX_CONCURRENT_REQUESTS = 4
    const val PER_SERIES_TIMEOUT_MS = 8_000L

    private val seasonEpPattern = Regex("""S(\d+)\s*E(\d+)""", RegexOption.IGNORE_CASE)
    private val trailingColonSePattern = Regex(""":(\d+):(\d+)$""")

    fun canonicalSeriesKey(item: MediaItem): String =
        SeriesPlaybackPolicy.titleProgressKey(item.imdbId ?: item.id).ifEmpty { item.id }

    fun canonicalSeriesKey(progress: WatchProgress): String =
        SeriesPlaybackPolicy.titleProgressKey(SeriesPlaybackPolicy.continueWatchingTitleId(progress))
            .ifEmpty { progress.contentId }

    /**
     * Built-in TMDB keys must never feed any Home row. Only a user-supplied TMDB key is allowed.
     */
    fun shouldUseTmdbForHomeOutToday(userConfig: TmdbConfig): Boolean =
        userConfig.isConfigured && !userConfig.isUsingBuiltInKey

    /**
     * Collects followed series for the active profile from:
     * 1. Continue Watching (non-tombstoned progress),
     * 2. Series watched within the last 60 days,
     * 3. Favorite series.
     *
     * Deduplicated by [SeriesPlaybackPolicy.titleProgressKey], ordered most recently watched first,
     * and capped at [maxCount] (40).
     */
    fun collectFollowedSeries(
        continueWatching: List<WatchProgress>,
        favorites: List<MediaItem>,
        recentHistory: List<WatchProgress>,
        nowMs: Long = System.currentTimeMillis(),
        maxCount: Int = MAX_FOLLOWED_SERIES
    ): List<MediaItem> {
        data class Acc(val item: MediaItem, val lastWatchedMs: Long)

        val cutoffMs = nowMs - RECENT_WATCH_WINDOW_MS
        val byKey = LinkedHashMap<String, Acc>()

        fun merge(item: MediaItem, activityMs: Long) {
            if (item.type != MediaType.SERIES && item.rawType.isNullOrBlank()) return
            val key = canonicalSeriesKey(item)
            if (key.isBlank()) return
            val existing = byKey[key]
            if (existing == null) {
                byKey[key] = Acc(item = item, lastWatchedMs = activityMs)
            } else {
                val mergedItem = existing.item.copy(
                    posterUrl = existing.item.posterUrl ?: item.posterUrl,
                    backdropUrl = existing.item.backdropUrl ?: item.backdropUrl,
                    imdbId = existing.item.imdbId ?: item.imdbId,
                    tmdbId = existing.item.tmdbId ?: item.tmdbId,
                    sourceId = existing.item.sourceId ?: item.sourceId,
                    rawType = existing.item.rawType ?: item.rawType
                )
                byKey[key] = Acc(
                    item = mergedItem,
                    lastWatchedMs = maxOf(existing.lastWatchedMs, activityMs)
                )
            }
        }

        continueWatching.forEach { wp ->
            if (wp.isEpisodic) {
                merge(SeriesPlaybackPolicy.continueWatchingDetailItem(wp), wp.updatedAt.coerceAtLeast(1L))
            }
        }

        recentHistory.forEach { wp ->
            if (wp.isEpisodic && wp.updatedAt >= cutoffMs) {
                merge(SeriesPlaybackPolicy.continueWatchingDetailItem(wp), wp.updatedAt.coerceAtLeast(1L))
            }
        }

        favorites.forEach { fav ->
            if (fav.type == MediaType.SERIES) {
                merge(fav, 0L)
            }
        }

        return byKey.values
            .sortedByDescending { it.lastWatchedMs }
            .take(maxCount.coerceAtLeast(0))
            .map { it.item }
    }

    /**
     * Compares two `(seasonNumber, episodeNumber)` coordinates.
     * Returns true when `(seasonNumber, episodeNumber)` is strictly after [furthest],
     * or when [furthest] is `null` (no history at all for this series).
     */
    fun isAfterFurthest(
        seasonNumber: Int,
        episodeNumber: Int,
        furthest: Pair<Int, Int>?
    ): Boolean {
        if (furthest == null) return true
        return seasonNumber > furthest.first ||
            (seasonNumber == furthest.first && episodeNumber > furthest.second)
    }

    /**
     * Finds the furthest `(seasonNumber, episodeNumber)` the user has reached for [seriesKey],
     * taking the maximum over:
     * - the current Continue Watching card for this series,
     * - any watch-progress row for this series,
     * - any episode in [watchedEpisodeIds],
     * - any episode in [inProgressEpisodeIds] (for Details' `episodeProgressMap`).
     *
     * Returns `null` when the user has no history at all for this series.
     */
    fun furthestReachedEpisode(
        seriesKey: String,
        episodes: List<Episode> = emptyList(),
        continueWatchingCard: WatchProgress? = null,
        progressRows: List<WatchProgress> = emptyList(),
        watchedEpisodeIds: Set<String> = emptySet(),
        inProgressEpisodeIds: Set<String> = emptySet()
    ): Pair<Int, Int>? {
        var maxSe: Pair<Int, Int>? = null
        fun consider(se: Pair<Int, Int>?) {
            if (se == null) return
            val cur = maxSe
            if (cur == null || se.first > cur.first || (se.first == cur.first && se.second > cur.second)) {
                maxSe = se
            }
        }

        val episodesById = if (episodes.isNotEmpty()) episodes.associateBy { it.id } else emptyMap()

        fun considerProgress(wp: WatchProgress) {
            if (!wp.isEpisodic) return
            if (canonicalSeriesKey(wp) != seriesKey) return
            val fromEp = wp.episodeId?.let { episodesById[it] } ?: episodesById[wp.contentId]
            if (fromEp != null) {
                consider(fromEp.seasonNumber to fromEp.episodeNumber)
            } else {
                consider(extractSeasonEpisode(wp))
            }
        }

        continueWatchingCard?.let { considerProgress(it) }
        progressRows.forEach { considerProgress(it) }

        if (episodes.isNotEmpty()) {
            episodes.forEach { ep ->
                if (ep.id in watchedEpisodeIds || ep.id in inProgressEpisodeIds) {
                    consider(ep.seasonNumber to ep.episodeNumber)
                }
            }
        }

        fun considerEpisodeId(rawId: String) {
            if (SeriesPlaybackPolicy.titleProgressKey(rawId) != seriesKey) return
            val fromEp = episodesById[rawId]
            if (fromEp != null) {
                consider(fromEp.seasonNumber to fromEp.episodeNumber)
            } else {
                consider(extractSeasonEpisodeFromId(rawId))
            }
        }
        watchedEpisodeIds.forEach { considerEpisodeId(it) }
        inProgressEpisodeIds.forEach { considerEpisodeId(it) }

        return maxSe
    }

    /**
     * Single shared rule across Continue Watching detection/overlay, Details "New" pills,
     * and the notification filter:
     * an episode counts as "new" iff:
     * 1. it is unwatched (`episodeId !in watchedEpisodeIds`),
     * 2. it is strictly after [furthestReached] (or [furthestReached] is null = no history),
     * 3. its air date falls in `[today - BADGE_EXPIRY_DAYS, today]` (inclusive; future dates never count).
     */
    fun isNewEpisodeInWindow(
        episodeId: String,
        seasonNumber: Int,
        episodeNumber: Int,
        airDate: String?,
        watchedEpisodeIds: Set<String>,
        todayIso: String,
        furthestReached: Pair<Int, Int>? = null
    ): Boolean {
        if (episodeId in watchedEpisodeIds) return false
        if (!isAfterFurthest(seasonNumber, episodeNumber, furthestReached)) return false
        val airIso = normalizeAirDate(airDate) ?: return false
        val ageDays = daysBetweenIsoDates(airIso, todayIso) ?: return false
        return ageDays in 0L..BADGE_EXPIRY_DAYS
    }

    /**
     * Picks the earliest unwatched episode (by season and episode number) for [seriesItem]
     * that is strictly after [furthestReached] and whose air date falls within
     * `[today - BADGE_EXPIRY_DAYS, today]`.
     */
    fun findOutTodayEpisode(
        seriesItem: MediaItem,
        episodes: List<Episode>,
        watchedEpisodeIds: Set<String>,
        todayIso: String,
        furthestReached: Pair<Int, Int>? = null
    ): OutTodayEpisodeEntry? {
        if (episodes.isEmpty()) return null
        val ordered = episodes.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
        val chosen = ordered.firstOrNull { ep ->
            isNewEpisodeInWindow(
                episodeId = ep.id,
                seasonNumber = ep.seasonNumber,
                episodeNumber = ep.episodeNumber,
                airDate = ep.airDate,
                watchedEpisodeIds = watchedEpisodeIds,
                todayIso = todayIso,
                furthestReached = furthestReached
            )
        } ?: return null
        val airIso = normalizeAirDate(chosen.airDate) ?: return null
        return OutTodayEpisodeEntry(
            seriesItem = seriesItem,
            episode = chosen,
            airDateIso = airIso
        )
    }

    /**
     * Option C: returns true when [episode] should carry the "New" pill in Details.
     * Uses the same [isNewEpisodeInWindow] rule as Continue Watching detection and expiry.
     */
    fun isEpisodeNewInDetails(
        episode: Episode,
        watchedEpisodeIds: Set<String>,
        todayIso: String,
        furthestReached: Pair<Int, Int>? = null
    ): Boolean = isNewEpisodeInWindow(
        episodeId = episode.id,
        seasonNumber = episode.seasonNumber,
        episodeNumber = episode.episodeNumber,
        airDate = episode.airDate,
        watchedEpisodeIds = watchedEpisodeIds,
        todayIso = todayIso,
        furthestReached = furthestReached
    )

    /**
     * Option A badge lifetime: hides as soon as the episode is watched, at/before [furthestReached],
     * or more than [BADGE_EXPIRY_DAYS] (7) days after its air date.
     */
    fun isBadgeActive(
        entry: OutTodayEpisodeEntry,
        watchedEpisodeIds: Set<String>,
        todayIso: String,
        furthestReached: Pair<Int, Int>? = null
    ): Boolean = isNewEpisodeInWindow(
        episodeId = entry.episode.id,
        seasonNumber = entry.episode.seasonNumber,
        episodeNumber = entry.episode.episodeNumber,
        airDate = entry.airDateIso,
        watchedEpisodeIds = watchedEpisodeIds,
        todayIso = todayIso,
        furthestReached = furthestReached
    )

    /**
     * Phone notifications stay strictly "today only" and share [isNewEpisodeInWindow]
     * so a 1..7 day old episode or an episode at/before the user's furthest point never notifies.
     */
    fun filterEpisodesForTodayNotification(
        entries: List<OutTodayEpisodeEntry>,
        todayIso: String,
        watchedEpisodeIds: Set<String> = emptySet(),
        furthestBySeriesKey: Map<String, Pair<Int, Int>?> = emptyMap()
    ): List<OutTodayEpisodeEntry> =
        entries.filter { entry ->
            normalizeAirDate(entry.airDateIso) == todayIso &&
                isNewEpisodeInWindow(
                    episodeId = entry.episode.id,
                    seasonNumber = entry.episode.seasonNumber,
                    episodeNumber = entry.episode.episodeNumber,
                    airDate = entry.airDateIso,
                    watchedEpisodeIds = watchedEpisodeIds,
                    todayIso = todayIso,
                    furthestReached = furthestBySeriesKey[canonicalSeriesKey(entry.seriesItem)]
                )
        }

    /**
     * Drops a series the user just removed from Continue Watching out of the overlay's history
     * snapshot, so [applyContinueWatchingOverlay] can't promote it back into the row.
     */
    fun historyWithoutRemovedSeries(
        history: List<WatchProgress>,
        removed: WatchProgress
    ): List<WatchProgress> {
        if (!removed.isEpisodic) return history
        val key = canonicalSeriesKey(removed)
        return history.filterNot { it.isEpisodic && canonicalSeriesKey(it) == key }
    }

    /**
     * Pure display-only Continue Watching overlay (zero DB writes, zero sync impact):
     * - Never badges an episode at or before the user's furthest reached episode.
     * - Series already in Continue Watching:
     *   - If the CW card has unfinished progress (not finished / not at 92%+ threshold),
     *     keeps that card and its position untouched, adds only the "New · S# E#" badge,
     *     and does not move it to the front.
     *   - If the CW card is finished (watched, >=92%, or next-up with position 0),
     *     points the card at the new episode and moves it to the front.
     * - Series dropped out of CW but watched in the last 60 days: shows it at the front with the new episode.
     * - Favorites-only never-started series: never added to Continue Watching.
     */
    fun applyContinueWatchingOverlay(
        baseHistory: List<WatchProgress>,
        outTodayEpisodes: List<OutTodayEpisodeEntry>,
        recentSeriesHistory: List<WatchProgress>,
        watchedEpisodeIds: Set<String>,
        todayIso: String,
        nowMs: Long = System.currentTimeMillis()
    ): ContinueWatchingOverlay {
        if (outTodayEpisodes.isEmpty()) {
            return ContinueWatchingOverlay(cards = baseHistory, newBadgesByCardKey = emptyMap())
        }

        val currentCwCards = SeriesPlaybackPolicy.latestContinueWatchingCards(baseHistory)
        val cwByCanonicalKey = currentCwCards.associateBy { canonicalSeriesKey(it) }
        val allProgressRows = if (recentSeriesHistory.isEmpty()) baseHistory else baseHistory + recentSeriesHistory

        val activeEntries = outTodayEpisodes.filter { entry ->
            val key = canonicalSeriesKey(entry.seriesItem)
            val furthest = furthestReachedEpisode(
                seriesKey = key,
                continueWatchingCard = cwByCanonicalKey[key],
                progressRows = allProgressRows,
                watchedEpisodeIds = watchedEpisodeIds
            )
            isBadgeActive(
                entry = entry,
                watchedEpisodeIds = watchedEpisodeIds,
                todayIso = todayIso,
                furthestReached = furthest
            )
        }
        if (activeEntries.isEmpty()) {
            return ContinueWatchingOverlay(cards = baseHistory, newBadgesByCardKey = emptyMap())
        }

        val cutoffMs = nowMs - RECENT_WATCH_WINDOW_MS
        val recentSeriesKeys = recentSeriesHistory
            .asSequence()
            .filter { it.isEpisodic && it.updatedAt >= cutoffMs }
            .map { canonicalSeriesKey(it) }
            .toSet()

        val maxBaseUpdatedAt = baseHistory.maxOfOrNull { it.updatedAt } ?: nowMs
        val overlayRows = ArrayList<WatchProgress>(baseHistory.size + activeEntries.size)
        overlayRows.addAll(baseHistory)
        val badges = LinkedHashMap<String, String>()

        activeEntries.forEachIndexed { idx, entry ->
            val key = canonicalSeriesKey(entry.seriesItem)
            val existingCw = cwByCanonicalKey[key]
            val ep = entry.episode
            val label = "S${ep.seasonNumber}E${ep.episodeNumber} · ${ep.title}"
            val promotedUpdatedAt = maxBaseUpdatedAt + (activeEntries.size - idx) * 1_000L

            if (existingCw != null) {
                val cardKey = SeriesPlaybackPolicy.continueWatchingCardKey(existingCw)
                val existingEpId = existingCw.episodeId?.takeIf { it.isNotBlank() } ?: existingCw.contentId
                val isExistingWatched = existingEpId in watchedEpisodeIds ||
                    WatchedPolicy.isRecordWatched(existingCw.positionMs, existingCw.durationMs)
                val hasUnfinishedProgress = !isExistingWatched &&
                    SourceStreamGuard.effectiveStartPositionMs(
                        existingCw.positionMs,
                        existingCw.durationMs
                    ) > 0L

                if (hasUnfinishedProgress) {
                    // Keep the in-progress card and its position untouched; add only the badge.
                    badges[cardKey] = entry.episodeCode
                } else {
                    // CW card's episode is finished (watched, >=92%, or next-up at position 0):
                    // point at the new episode and move to the front.
                    val promoted = WatchProgress(
                        contentId = ep.id,
                        title = existingCw.title.ifBlank { entry.seriesItem.title },
                        type = existingCw.type,
                        posterUrl = existingCw.posterUrl ?: entry.seriesItem.posterUrl,
                        backdropUrl = existingCw.backdropUrl ?: entry.seriesItem.backdropUrl,
                        positionMs = 0L,
                        durationMs = 0L,
                        episodeId = ep.id,
                        episodeLabel = label,
                        lastStreamUrl = null,
                        updatedAt = promotedUpdatedAt,
                        rawType = existingCw.rawType ?: entry.seriesItem.rawType
                    )
                    overlayRows += promoted
                    badges[SeriesPlaybackPolicy.continueWatchingCardKey(promoted)] = entry.episodeCode
                }
            } else if (key in recentSeriesKeys) {
                // Dropped out of CW after finishing all released episodes, watched within last 60 days.
                val promoted = WatchProgress(
                    contentId = ep.id,
                    title = entry.seriesItem.title,
                    type = entry.seriesItem.type,
                    posterUrl = entry.seriesItem.posterUrl,
                    backdropUrl = entry.seriesItem.backdropUrl,
                    positionMs = 0L,
                    durationMs = 0L,
                    episodeId = ep.id,
                    episodeLabel = label,
                    updatedAt = promotedUpdatedAt,
                    rawType = entry.seriesItem.rawType
                )
                overlayRows += promoted
                badges[SeriesPlaybackPolicy.continueWatchingCardKey(promoted)] = entry.episodeCode
            }
            // Else: favorites-only series the user never started -> never added to Continue Watching.
        }

        return ContinueWatchingOverlay(cards = overlayRows, newBadgesByCardKey = badges)
    }

    /**
     * Option C: resolves the horizontal scroll index in Details' episode row so the selected
     * episode (e.g. S1E5) is scrolled into view without stealing initial Play focus.
     */
    fun resolveDetailsEpisodeScrollIndex(
        episodesInSeason: List<Episode>,
        selectedEpisodeId: String?
    ): Int {
        if (episodesInSeason.isEmpty() || selectedEpisodeId.isNullOrBlank()) return -1
        return episodesInSeason.indexOfFirst { it.id == selectedEpisodeId }
    }

    private fun extractSeasonEpisode(progress: WatchProgress): Pair<Int, Int>? {
        progress.episodeLabel?.let { lbl ->
            seasonEpPattern.find(lbl)?.let { m ->
                val s = m.groupValues[1].toIntOrNull()
                val e = m.groupValues[2].toIntOrNull()
                if (s != null && e != null) return s to e
            }
        }
        val rawId = progress.episodeId?.takeIf { it.isNotBlank() } ?: progress.contentId
        return extractSeasonEpisodeFromId(rawId)
    }

    private fun extractSeasonEpisodeFromId(rawId: String): Pair<Int, Int>? {
        trailingColonSePattern.find(rawId.trim())?.let { m ->
            val s = m.groupValues[1].toIntOrNull()
            val e = m.groupValues[2].toIntOrNull()
            if (s != null && e != null) return s to e
        }
        return null
    }

    /** Whole days from [fromIso] to [toIso] (`yyyy-MM-dd` prefixes), or null if either is not a date. */
    internal fun daysBetweenIsoDates(fromIso: String, toIso: String): Long? {
        val from = epochDayOf(fromIso) ?: return null
        val to = epochDayOf(toIso) ?: return null
        return to - from
    }

    /**
     * Days since 1970-01-01 (Howard Hinnant's days_from_civil). This runs for the episodes of
     * every followed series and for episode cards in Details, so it must not build a date
     * formatter per call: that was a large share of the garbage created at launch.
     */
    private fun epochDayOf(iso: String): Long? {
        val firstDash = iso.indexOf('-')
        val secondDash = iso.indexOf('-', firstDash + 1)
        if (firstDash <= 0 || secondDash < 0) return null
        var dayEnd = secondDash + 1
        while (dayEnd < iso.length && iso[dayEnd] in '0'..'9') dayEnd++
        val year = numberIn(iso, 0, firstDash)
        val month = numberIn(iso, firstDash + 1, secondDash)
        val day = numberIn(iso, secondDash + 1, dayEnd)
        if (year < 1 || month !in 1..12 || day !in 1..daysInMonth(year, month)) return null
        val shiftedYear = if (month <= 2) year - 1 else year
        val era = shiftedYear / 400
        val yearOfEra = shiftedYear - era * 400
        val dayOfYear = (153 * ((month + 9) % 12) + 2) / 5 + day - 1
        val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
        return era * 146_097L + dayOfEra - 719_468L
    }

    /** The unsigned number in [from, until), or -1 if it is empty, longer than 4 or not digits. */
    private fun numberIn(text: String, from: Int, until: Int): Int {
        if (until - from !in 1..4) return -1
        var value = 0
        for (i in from until until) {
            val digit = text[i] - '0'
            if (digit !in 0..9) return -1
            value = value * 10 + digit
        }
        return value
    }

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    private fun normalizeAirDate(raw: String?): String? {
        val trimmed = raw?.trim() ?: return null
        return if (trimmed.length >= 10) trimmed.substring(0, 10) else null
    }
}

/**
 * Small bounded in-memory + single-file JSON cache for followed series' episode lists.
 * Holds at most [maxEntries] (40) series with a [ttlMs] (12 h) TTL so Home avoids hitting addons
 * on every open; empty lists expire after [emptyTtlMs].
 *
 * [put] only updates memory. Call [flush] once after a batch: writing the whole file for every
 * series meant rewriting megabytes dozens of times while Home was still on screen.
 */
class SeriesEpisodeDiskCache(
    private val cacheFile: File?,
    private val maxEntries: Int = OutTodayPolicy.CACHE_MAX_ENTRIES,
    private val ttlMs: Long = OutTodayPolicy.CACHE_TTL_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val emptyTtlMs: Long = OutTodayPolicy.EMPTY_CACHE_TTL_MS
) {
    private val lock = Any()
    private val writeLock = Any()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var loaded = false
    private var dirty = false
    private val memory = LinkedHashMap<String, CachedSeriesEpisodesRecord>()

    private fun ttlFor(record: CachedSeriesEpisodesRecord): Long =
        if (record.episodes.isEmpty()) minOf(emptyTtlMs, ttlMs) else ttlMs

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        val file = cacheFile ?: return
        if (!file.isFile) return
        runCatching {
            val payload = json.decodeFromString<OutTodayCacheFilePayload>(file.readText())
            val now = clockMs()
            payload.entries
                .filter { now - it.fetchedAtMs <= ttlFor(it) && it.fetchedAtMs <= now + 60_000L }
                .sortedByDescending { it.fetchedAtMs }
                .take(maxEntries)
                .forEach { rec -> memory[rec.canonicalKey] = rec }
        }
    }

    fun getIfFresh(canonicalKey: String): List<Episode>? = synchronized(lock) {
        ensureLoadedLocked()
        val rec = memory[canonicalKey] ?: return null
        val age = clockMs() - rec.fetchedAtMs
        if (age > ttlFor(rec) || age < -60_000L) {
            memory.remove(canonicalKey)
            return null
        }
        rec.episodes.map { it.toEpisode() }
    }

    fun put(canonicalKey: String, episodes: List<Episode>) {
        synchronized(lock) {
            ensureLoadedLocked()
            val now = clockMs()
            memory.remove(canonicalKey)
            memory[canonicalKey] = CachedSeriesEpisodesRecord(
                canonicalKey = canonicalKey,
                fetchedAtMs = now,
                episodes = episodes.map { CachedSeriesEpisode.fromEpisode(it) }
            )
            val expiredKeys = memory.entries
                .filter { now - it.value.fetchedAtMs > ttlFor(it.value) }
                .map { it.key }
            expiredKeys.forEach { memory.remove(it) }
            if (memory.size > maxEntries) {
                val sortedOldest = memory.values.sortedBy { it.fetchedAtMs }
                val toDrop = memory.size - maxEntries
                for (i in 0 until toDrop) {
                    memory.remove(sortedOldest[i].canonicalKey)
                }
            }
            dirty = true
        }
    }

    /** Writes the cache file if anything was [put] since the last write. */
    fun flush() {
        synchronized(writeLock) {
            val snapshot = synchronized(lock) {
                if (!dirty) return
                dirty = false
                OutTodayCacheFilePayload(version = 1, entries = memory.values.toList())
            }
            persistSnapshot(snapshot)
        }
    }

    fun size(): Int = synchronized(lock) {
        ensureLoadedLocked()
        memory.size
    }

    fun clear() {
        synchronized(writeLock) {
            synchronized(lock) {
                loaded = true
                dirty = false
                memory.clear()
            }
            runCatching { cacheFile?.delete() }
        }
    }

    private fun persistSnapshot(payload: OutTodayCacheFilePayload) {
        val file = cacheFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(payload))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(payload))
                tmp.delete()
            }
        }
    }
}
