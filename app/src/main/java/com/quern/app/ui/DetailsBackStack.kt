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
    val focusedMoreLikeThisIndex: Int = 0
) {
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
}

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
