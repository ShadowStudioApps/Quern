package com.quern.app.data

import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.DebridCloudItem
import com.quern.app.domain.model.DebridServiceType
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseAlertHelperTest {

    @Test
    fun findReleasedTodayPrioritizesFavoritesAndDeduplicates() {
        val today = "2026-12-03"
        val favToday = MediaItem(
            id = "tmdb:movie:100",
            imdbId = "tt0000100",
            title = "Fav Premiere",
            type = MediaType.MOVIE,
            releaseDate = "2026-12-03"
        )
        val duplicateInRow = favToday.copy(id = "tt0000100")
        val rowToday = MediaItem(
            id = "tmdb:series:200",
            imdbId = "tt0000200",
            title = "New Show",
            type = MediaType.SERIES,
            releaseDate = "2026-12-03T08:00:00Z"
        )
        val older = MediaItem(
            id = "tmdb:movie:300",
            title = "Old Movie",
            type = MediaType.MOVIE,
            releaseDate = "2025-05-01"
        )

        val rows = listOf(
            CatalogRow(id = "trending", title = "Trending", origin = SourceOrigin.TMDB, items = listOf(duplicateInRow, rowToday, older))
        )

        val found = ReleaseAlertHelper.findReleasedToday(rows = rows, favorites = listOf(favToday), todayIso = today)
        assertEquals(listOf("Fav Premiere", "New Show"), found.map { it.title })
    }

    @Test
    fun readyKeysMatchWorkedTitleIdsAndReadyDebridCloudItemsOnly() {
        val cloudReady = DebridCloudItem(
            id = "c1",
            name = "Dune.Part.Two.2024.2160p.WEB-DL.mkv",
            service = DebridServiceType.REAL_DEBRID,
            status = "downloaded",
            progressPercent = 100
        )
        val cloudQueued = DebridCloudItem(
            id = "c2",
            name = "Interstellar.2014.2160p.mkv",
            service = DebridServiceType.TORBOX,
            status = "downloading",
            progressPercent = 35
        )
        val readyKeys = ReleaseAlertHelper.buildReadyTitleKeys(
            cloudItems = listOf(cloudReady, cloudQueued),
            workedTitleIds = setOf("tt9999999")
        )

        val dune = MediaItem(id = "tmdb:movie:693134", title = "Dune: Part Two", type = MediaType.MOVIE)
        val interstellar = MediaItem(id = "tmdb:movie:157336", title = "Interstellar", type = MediaType.MOVIE)
        val workedShow = MediaItem(id = "tmdb:series:1", imdbId = "tt9999999", title = "Worked Show", type = MediaType.SERIES)

        assertTrue(ReleaseAlertHelper.isItemReady(dune, readyKeys))
        assertFalse(ReleaseAlertHelper.isItemReady(interstellar, readyKeys))
        assertTrue(ReleaseAlertHelper.isItemReady(workedShow, readyKeys))
    }
}
