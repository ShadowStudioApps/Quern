package com.quern.app.ui

import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailsBackStackTest {

    private val sampleMovie = MediaItem(
        id = "tmdb:movie:603",
        imdbId = "tt0133093",
        title = "Sample Movie",
        type = MediaType.MOVIE
    )

    @Test
    fun castRestoreMatchesActorByNameCaseInsensitivelyAndFallsBackToIndex() {
        val cast = listOf("Actor One", "Actor Two", "Actor Three")

        val exact = DetailsBackStackEntry(
            item = sampleMovie,
            focusedCastActor = "Actor Two",
            focusedCastIndex = 1
        )
        assertTrue(exact.isCastRestore)
        assertEquals(1, exact.resolveRestoreCastIndex(cast))

        val caseInsensitive = DetailsBackStackEntry(
            item = sampleMovie,
            focusedCastActor = "actor three",
            focusedCastIndex = 0
        )
        assertEquals(2, caseInsensitive.resolveRestoreCastIndex(cast))

        val fallbackClamped = DetailsBackStackEntry(
            item = sampleMovie,
            focusedCastActor = "Missing Actor",
            focusedCastIndex = 10
        )
        assertEquals(2, fallbackClamped.resolveRestoreCastIndex(cast))

        assertEquals(-1, exact.resolveRestoreCastIndex(emptyList()))
    }

    @Test
    fun moreLikeThisEntryIsNotTreatedAsCastRestore() {
        val recEntry = DetailsBackStackEntry(
            item = sampleMovie,
            focusedMoreLikeThisKey = "MOVIE_tt0133094",
            focusedMoreLikeThisIndex = 2
        )
        assertFalse(recEntry.isCastRestore)
    }

    @Test
    fun castReturnSnapshotPreservesOriginTabForBackStack() {
        val entry = DetailsBackStackEntry(
            item = sampleMovie,
            focusedCastActor = "Actor Five",
            focusedCastIndex = 4
        )
        val fromHome = CastReturnSnapshot(detailEntry = entry, originTab = QuernTab.HOME)
        val fromLibrary = CastReturnSnapshot(detailEntry = entry, originTab = QuernTab.LIBRARY)

        assertEquals(QuernTab.HOME, fromHome.originTab)
        assertEquals(QuernTab.LIBRARY, fromLibrary.originTab)
        assertEquals("Actor Five", fromHome.detailEntry.focusedCastActor)
    }
}
