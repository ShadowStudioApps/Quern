package com.quern.app.ui

import com.quern.app.domain.model.MediaItem

/**
 * Snapshot of a Details screen before navigating into a "More like this" title, so BACK returns
 * to the exact scroll position and focused card.
 */
data class DetailsBackStackEntry(
    val item: MediaItem,
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0,
    val moreLikeThisScrollIndex: Int = 0,
    val moreLikeThisScrollOffset: Int = 0,
    val focusedMoreLikeThisKey: String? = null,
    val focusedMoreLikeThisIndex: Int = 0,
    val castScrollIndex: Int = 0,
    val castScrollOffset: Int = 0,
    val focusedCastActor: String? = null,
    val focusedCastIndex: Int = -1
) {
    val isCastRestore: Boolean
        get() = !focusedCastActor.isNullOrBlank() || focusedCastIndex >= 0

    /**
     * Matches the restored Details item across pre-load (`MediaDetail(item)`) and post-load
     * (`loadDetail(item)`) even if the canonical id switched between IMDb and TMDB forms.
     */
    fun matches(candidate: MediaItem): Boolean {
        if (item.type != candidate.type) return false
        if (item.id == candidate.id) return true
        if (item.tmdbId != null && item.tmdbId == candidate.tmdbId) return true
        if (!item.imdbId.isNullOrBlank() && item.imdbId == candidate.imdbId) return true
        return false
    }

    /**
     * Resolves the card index to focus in "More like this" by stable item key first,
     * falling back to the saved index clamped to the list bounds.
     */
    fun resolveRestoreCardIndex(recommendations: List<MediaItem>): Int {
        if (recommendations.isEmpty()) return -1
        val byKey = focusedMoreLikeThisKey?.let { key ->
            recommendations.indexOfFirst { "${it.type}_${it.id}" == key }
        }?.takeIf { it >= 0 }
        return byKey ?: focusedMoreLikeThisIndex.coerceIn(0, recommendations.lastIndex)
    }

    /**
     * Resolves the cast avatar index to focus when returning from Cast results to Details:
     * matches the saved actor name first (exact, then case-insensitive), falling back to the
     * saved index clamped to the visible cast slice.
     */
    fun resolveRestoreCastIndex(cast: List<String>): Int {
        if (cast.isEmpty()) return -1
        val actor = focusedCastActor?.trim()?.takeIf { it.isNotEmpty() }
        if (actor != null) {
            val exact = cast.indexOfFirst { it == actor }
            if (exact >= 0) return exact
            val ci = cast.indexOfFirst { it.equals(actor, ignoreCase = true) }
            if (ci >= 0) return ci
        }
        return if (focusedCastIndex >= 0) focusedCastIndex.coerceIn(0, cast.lastIndex) else -1
    }
}

/**
 * Snapshot stored when opening a Cast person's results grid from Details, pairing the Details
 * restore entry (scroll + exact cast member) with the tab that originally opened Details so
 * BACK returns to Details on that cast photo and the next BACK returns to the original tab.
 */
data class CastReturnSnapshot(
    val detailEntry: DetailsBackStackEntry,
    val originTab: QuernTab
)

/**
 * Bounded LIFO back stack for Details -> "More like this" -> Details navigation.
 * Keeps at most [maxDepth] entries (dropping the oldest when full) so memory stays bounded.
 */
class DetailsBackStack(private val maxDepth: Int = MAX_DEPTH) {
    private val entries = ArrayDeque<DetailsBackStackEntry>()

    val size: Int get() = entries.size
    val isEmpty: Boolean get() = entries.isEmpty()

    fun push(entry: DetailsBackStackEntry) {
        if (maxDepth <= 0) return
        while (entries.size >= maxDepth) {
            entries.removeFirst()
        }
        entries.addLast(entry)
    }

    fun pop(): DetailsBackStackEntry? = if (entries.isEmpty()) null else entries.removeLast()

    fun peek(): DetailsBackStackEntry? = entries.lastOrNull()

    fun clear() = entries.clear()

    companion object {
        const val MAX_DEPTH = 5
    }
}
