package com.quern.app.data

import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.random.Random

class CatalogRowPostersTest {

    private fun item(
        id: String,
        title: String,
        poster: String?,
        backdrop: String? = null,
        year: String? = "2024",
        type: MediaType = MediaType.MOVIE,
        imdbId: String? = null,
        tmdbId: Int? = null,
        sourceId: String? = "https://addon.example.com/path"
    ) = MediaItem(
        id = id,
        title = title,
        type = type,
        posterUrl = poster,
        backdropUrl = backdrop,
        year = year,
        imdbId = imdbId,
        tmdbId = tmdbId,
        sourceId = sourceId
    )

    private fun row(id: String, vararg items: MediaItem) =
        CatalogRow(id = id, title = id, origin = SourceOrigin.ADDON, items = items.toList())

    private val img = "https://images.example.com"

    /** Rows whose missing posters can only come from other rows, with traps for each rule. */
    private val rows = listOf(
        row(
            "gaps",
            item("tt0000001", "Starlight Harbor", null, imdbId = "tt0000001"),
            item("custom:2", "Starlight Harbor!", "N/A", backdrop = "$img/own-backdrop.jpg"),
            item("custom:3", "Paper Kites", "   "),
            item("tt0000009", "Night Ferry", null, imdbId = "tt0000009"),
            item("custom:4", "Unknown Road", null)
        ),
        row(
            "first-donors",
            item("tt0000001", "Starlight Harbor", "$img/starlight-a.jpg", imdbId = "tt0000001"),
            item("custom:5", "Paper Kites", "/kites-a.jpg"),
            item("custom:6", "Night Ferry", "$img/other-ferry.jpg", imdbId = "tt0000008")
        ),
        row(
            "second-donors",
            item("custom:7", "Starlight Harbor", "$img/starlight-b.jpg"),
            item("custom:8", "Paper Kites", "//images.example.com/kites-b.jpg"),
            item("custom:9", "Night Ferry", "$img/ferry.jpg", backdrop = "null", imdbId = "tt0000009")
        ),
        row(
            "not-the-same-title",
            item("custom:10", "Unknown Road", "$img/road-series.jpg", type = MediaType.SERIES),
            item("custom:11", "Unknown Road", "$img/road-1999.jpg", year = "1999"),
            item("custom:12", "Paper Kites", null)
        ),
        row(
            "nothing-to-change",
            item("custom:13", "Glass Orchard", "$img/orchard.jpg", backdrop = "$img/orchard-bg.jpg")
        )
    )

    /** What the whole snapshot gives when it is enriched in one go. */
    private fun oneShot(snapshot: List<CatalogRow>): List<List<MediaItem>> {
        val flat = PosterArtworkResolver.enrichMediaItems(snapshot.flatMap { it.items })
        var from = 0
        return snapshot.map { row -> flat.subList(from, from + row.items.size).also { from += row.items.size } }
    }

    @Test
    fun everyStepOfAnyArrivalOrderMatchesTheOneShotResult() {
        repeat(40) { seed ->
            val posters = CatalogRowPosters()
            val arrived = BooleanArray(rows.size)
            for (next in rows.indices.shuffled(Random(seed))) {
                posters.prepare(listOf(rows[next]))
                arrived[next] = true
                val snapshot = rows.filterIndexed { index, _ -> arrived[index] }

                assertEquals("seed $seed", oneShot(snapshot), posters.enrich(snapshot).map { it.items })
            }
        }
    }

    @Test
    fun aPosterArrivingInALaterRowFillsAnEarlierGap() {
        val posters = CatalogRowPosters()

        assertNull(posters.enrich(rows.take(1))[0].items[0].posterUrl)

        val filled = posters.enrich(rows.take(2))[0].items[0]
        assertEquals("$img/starlight-a.jpg", filled.posterUrl)
        assertEquals("$img/starlight-a.jpg", filled.backdropUrl)
    }

    @Test
    fun aRowThatDidNotChangeKeepsItsInstance() {
        val posters = CatalogRowPosters()
        val first = posters.enrich(rows)
        val second = posters.enrich(rows)

        first.indices.forEach { assertSame(first[it], second[it]) }
        assertSame(rows.last(), first.last())
    }

    @Test
    fun alternateLookupSkipsTheOwnPosterAndTakesTheEarliestRow() {
        val posters = CatalogRowPosters()
        val snapshot = posters.enrich(rows)
        val merged = PosterArtworkResolver.buildTrustworthyPosterIndex(snapshot.flatMap { it.items })
        val lookup = posters.alternatePosterLookup(snapshot)

        snapshot.flatMap { it.items }.forEach { item ->
            assertEquals(
                item.id,
                PosterArtworkResolver.findFallbackPosterUrl(item, merged, excludeUrl = item.posterUrl),
                lookup(item)
            )
        }
        assertEquals("$img/starlight-b.jpg", lookup(snapshot[1].items[0]))
    }
}
