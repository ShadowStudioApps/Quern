package com.quern.app.data

import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.MediaItem
import java.util.IdentityHashMap

/**
 * Poster artwork for catalog rows that arrive one at a time.
 *
 * A row instance is parsed once: its URLs are normalized and it gets its own poster index. After
 * that only the posters that are still missing are looked up again, so a newly arrived row no
 * longer means re-processing every earlier one. Lookups walk the rows in display order, so the
 * result does not depend on which catalog answered first.
 */
class CatalogRowPosters {
    private class Gap(
        val position: Int,
        val original: MediaItem,
        val identity: PosterArtworkResolver.Identity,
        val backdropUrl: String?
    )

    private class Normalized(val row: CatalogRow, val gaps: List<Gap>) {
        /** [row] with the gaps filled as of the last [enrich]. */
        var filled: CatalogRow = row
    }

    private class Entry(private val source: CatalogRow) {
        val index by lazy { PosterArtworkResolver.buildTrustworthyPosterIndex(source.items) }
        val normalized by lazy { normalize(source) }
    }

    private var entries = IdentityHashMap<CatalogRow, Entry>()

    private fun entryFor(row: CatalogRow): Entry =
        synchronized(this) { entries.getOrPut(row) { Entry(row) } }

    /** Does the parsing for [rows] now, so it can run off the UI thread. */
    fun prepare(rows: List<CatalogRow>) {
        rows.forEach { row ->
            val entry = entryFor(row)
            checkNotNull(entry.index)
            checkNotNull(entry.normalized)
        }
    }

    /**
     * [rows] with artwork URLs normalized and missing posters borrowed from the same title in any
     * of them. A row that needs no change is returned as the same instance on every call.
     */
    fun enrich(rows: List<CatalogRow>): List<CatalogRow> {
        val current = rows.map(::entryFor)
        val indexes = current.map { it.index }
        return current.map { fill(it.normalized, indexes) }
    }

    /**
     * A lookup for a poster other than the item's own, for a card whose poster fails to load.
     * Rows that are no longer in [rows] are forgotten.
     */
    fun alternatePosterLookup(rows: List<CatalogRow>): (MediaItem) -> String? {
        val indexes = rows.map { entryFor(it).index }
        synchronized(this) {
            val kept = IdentityHashMap<CatalogRow, Entry>(rows.size)
            rows.forEach { row -> entries[row]?.let { kept[row] = it } }
            entries = kept
        }
        return { item ->
            PosterArtworkResolver.findFallbackPosterUrl(item, indexes, excludeUrl = item.posterUrl)
        }
    }

    private fun fill(
        normalized: Normalized,
        indexes: List<Map<String, List<PosterArtworkResolver.IndexedPoster>>>
    ): CatalogRow {
        var changed: MutableList<MediaItem>? = null
        for (gap in normalized.gaps) {
            val poster = PosterArtworkResolver.findPosterUrl(gap.identity, indexes)
            val backdrop = gap.backdropUrl ?: poster
            val shown = normalized.filled.items[gap.position]
            if (shown.posterUrl == poster && shown.backdropUrl == backdrop) continue
            val items = changed ?: normalized.filled.items.toMutableList().also { changed = it }
            items[gap.position] = gap.original.withArtwork(poster, backdrop)
        }
        changed?.let { normalized.filled = normalized.row.copy(items = it) }
        return normalized.filled
    }

    private companion object {
        fun normalize(row: CatalogRow): Normalized {
            val gaps = ArrayList<Gap>()
            var changed = false
            val items = row.items.mapIndexed { position, item ->
                val poster = PosterArtworkResolver.normalizeImageUrl(item.posterUrl, item.sourceId)
                val backdrop = PosterArtworkResolver.normalizeImageUrl(item.backdropUrl, item.sourceId)
                if (poster == null) {
                    gaps += Gap(position, item, PosterArtworkResolver.identityOf(item), backdrop)
                }
                val result = item.withArtwork(poster, backdrop ?: poster)
                if (result !== item) changed = true
                result
            }
            return Normalized(if (changed) row.copy(items = items) else row, gaps)
        }

        fun MediaItem.withArtwork(poster: String?, backdrop: String?): MediaItem =
            if (poster == posterUrl && backdrop == backdropUrl) this
            else copy(posterUrl = poster, backdropUrl = backdrop)
    }
}
