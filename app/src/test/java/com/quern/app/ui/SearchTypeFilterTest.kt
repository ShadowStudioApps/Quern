package com.quern.app.ui.screens

import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTypeFilterTest {
    private fun item(id: String, type: MediaType) = MediaItem(id = id, type = type, title = id)

    @Test
    fun customTypesAreNeverHidden() {
        val anime = listOf(item("a", MediaType.OTHER).copy(rawType = "anime"))
        assertEquals(anime, SearchTypeFilter.MOVIES.apply(anime))
        assertEquals(anime, SearchTypeFilter.SERIES.apply(anime))
    }

    @Test
    fun moviesAndSeriesAreListedSeparately() {
        val results = listOf(item("m", MediaType.MOVIE), item("s", MediaType.SERIES), item("c", MediaType.CHANNEL))
        assertEquals(results, SearchTypeFilter.ALL.apply(results))
        assertEquals(listOf("m"), SearchTypeFilter.MOVIES.apply(results).map { it.id })
        assertEquals(listOf("s"), SearchTypeFilter.SERIES.apply(results).map { it.id })
    }
}
