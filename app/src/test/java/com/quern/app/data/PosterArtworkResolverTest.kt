package com.quern.app.data

import com.quern.app.domain.model.CardShapePreset
import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterArtworkResolverTest {

    @Test
    fun normalizeImageUrlHandlesValidProtocolRelativeRootRelativeAndRejectsInvalid() {
        assertEquals(
            "https://images.example.com/posters/alpha.jpg",
            PosterArtworkResolver.normalizeImageUrl("  https://images.example.com/posters/alpha.jpg  ")
        )
        assertEquals(
            "https://cdn.example.com/posters/beta.jpg",
            PosterArtworkResolver.normalizeImageUrl("//cdn.example.com/posters/beta.jpg")
        )
        assertEquals(
            "https://addon.example.com/static/gamma.jpg",
            PosterArtworkResolver.normalizeImageUrl("/static/gamma.jpg", baseUrl = "https://addon.example.com/v3")
        )
        assertNull(PosterArtworkResolver.normalizeImageUrl(null))
        assertNull(PosterArtworkResolver.normalizeImageUrl("   "))
        assertNull(PosterArtworkResolver.normalizeImageUrl("null"))
        assertNull(PosterArtworkResolver.normalizeImageUrl("N/A"))
        assertNull(PosterArtworkResolver.normalizeImageUrl("javascript:alert(1)"))
        assertNull(PosterArtworkResolver.normalizeImageUrl("file:///sdcard/poster.jpg"))
        assertNull(PosterArtworkResolver.normalizeImageUrl("not-a-valid-url"))
        assertNull(PosterArtworkResolver.normalizeImageUrl("/relative-without-base.jpg", baseUrl = null))
    }

    @Test
    fun enrichCatalogRowsUsesTrustworthySameTitlePosterWithoutCrossContamination() {
        val tmdbValid = MediaItem(
            id = "tmdb:movie:101",
            title = "Starlight Harbor",
            type = MediaType.MOVIE,
            posterUrl = "https://images.example.com/starlight-2024.jpg",
            backdropUrl = "https://images.example.com/starlight-2024-bg.jpg",
            year = "2024",
            imdbId = "tt1234567",
            tmdbId = 101,
            origin = SourceOrigin.TMDB
        )
        val addonMissingByImdb = MediaItem(
            id = "tt1234567",
            title = "Starlight Harbor",
            type = MediaType.MOVIE,
            posterUrl = null,
            backdropUrl = null,
            year = "2024",
            imdbId = "tt1234567",
            origin = SourceOrigin.ADDON,
            sourceId = "https://addon.example.com"
        )
        val addonInvalidByTitleYear = MediaItem(
            id = "custom:movie:99",
            title = "Starlight Harbor!",
            type = MediaType.MOVIE,
            posterUrl = "N/A",
            backdropUrl = "   ",
            year = "2024",
            origin = SourceOrigin.ADDON
        )
        val differentYearSameTitle = MediaItem(
            id = "custom:movie:100",
            title = "Starlight Harbor",
            type = MediaType.MOVIE,
            posterUrl = null,
            backdropUrl = null,
            year = "1998",
            origin = SourceOrigin.ADDON
        )
        val differentTypeSameTitle = MediaItem(
            id = "custom:series:101",
            title = "Starlight Harbor",
            type = MediaType.SERIES,
            posterUrl = null,
            backdropUrl = null,
            year = "2024",
            origin = SourceOrigin.ADDON
        )

        val rows = listOf(
            CatalogRow("row_tmdb", "Featured", SourceOrigin.TMDB, listOf(tmdbValid)),
            CatalogRow(
                "row_addon",
                "Catalog",
                SourceOrigin.ADDON,
                listOf(addonMissingByImdb, addonInvalidByTitleYear, differentYearSameTitle, differentTypeSameTitle)
            )
        )

        val enriched = PosterArtworkResolver.enrichCatalogRows(rows)
        val addonItems = enriched[1].items

        assertEquals("https://images.example.com/starlight-2024.jpg", addonItems[0].posterUrl)
        assertEquals("https://images.example.com/starlight-2024.jpg", addonItems[1].posterUrl)
        // Different year or media type must NOT inherit another title's poster
        assertNull(addonItems[2].posterUrl)
        assertNull(addonItems[3].posterUrl)
    }

    @Test
    fun resolveCardImageCandidatesOrdersFallbacksForPortraitAndLandscapeAndEmptyForPlaceholder() {
        val portraitCandidates = PosterArtworkResolver.resolveCardImageCandidates(
            posterUrl = "https://broken.example.com/404.jpg",
            backdropUrl = "https://images.example.com/backdrop.jpg",
            cardShape = CardShapePreset.PORTRAIT,
            fallbackPosterUrl = "https://images.example.com/trustworthy-poster.jpg"
        )
        assertEquals(
            listOf(
                "https://broken.example.com/404.jpg",
                "https://images.example.com/trustworthy-poster.jpg",
                "https://images.example.com/backdrop.jpg"
            ),
            portraitCandidates
        )

        val landscapeCandidates = PosterArtworkResolver.resolveCardImageCandidates(
            posterUrl = "https://images.example.com/poster.jpg",
            backdropUrl = "https://images.example.com/backdrop.jpg",
            cardShape = CardShapePreset.LANDSCAPE,
            fallbackPosterUrl = "https://images.example.com/poster.jpg"
        )
        assertEquals(
            listOf(
                "https://images.example.com/backdrop.jpg",
                "https://images.example.com/poster.jpg"
            ),
            landscapeCandidates
        )

        val unavailableCandidates = PosterArtworkResolver.resolveCardImageCandidates(
            posterUrl = "null",
            backdropUrl = "",
            cardShape = CardShapePreset.PORTRAIT,
            fallbackPosterUrl = null
        )
        assertTrue(unavailableCandidates.isEmpty())
    }

    @Test
    fun findFallbackPosterUrlExcludesBrokenPrimaryAndContinueWatchingFallsBackToCatalogArtwork() {
        val brokenItem = MediaItem(
            id = "tt7654321",
            title = "Northern Lights",
            type = MediaType.SERIES,
            posterUrl = "https://broken.example.com/dead.jpg",
            year = "2025",
            imdbId = "tt7654321",
            origin = SourceOrigin.ADDON
        )
        val trustworthyItem = MediaItem(
            id = "tmdb:series:555",
            title = "Northern Lights",
            type = MediaType.SERIES,
            posterUrl = "https://images.example.com/northern-lights.jpg",
            backdropUrl = "https://images.example.com/northern-lights-bg.jpg",
            year = "2025",
            imdbId = "tt7654321",
            tmdbId = 555,
            origin = SourceOrigin.TMDB
        )
        val index = PosterArtworkResolver.buildTrustworthyPosterIndex(listOf(trustworthyItem, brokenItem))
        assertEquals(
            "https://images.example.com/northern-lights.jpg",
            PosterArtworkResolver.findFallbackPosterUrl(
                item = brokenItem,
                posterIndex = index,
                excludeUrl = brokenItem.posterUrl
            )
        )

        val cwCandidates = PosterArtworkResolver.resolveContinueWatchingImageCandidates(
            backdropUrl = "   ",
            posterUrl = null,
            catalogFallbackBackdropUrl = trustworthyItem.backdropUrl,
            catalogFallbackPosterUrl = trustworthyItem.posterUrl
        )
        assertEquals(
            listOf(
                "https://images.example.com/northern-lights-bg.jpg",
                "https://images.example.com/northern-lights.jpg"
            ),
            cwCandidates
        )
    }

    @Test
    fun matchingTitleAndYearWithConflictingImdbOrTmdbIdsDoesNotBorrowArtwork() {
        val filmA = MediaItem(
            id = "tmdb:movie:5001",
            title = "Echoes of Dawn",
            type = MediaType.MOVIE,
            posterUrl = "https://images.example.com/echoes-film-a.jpg",
            year = "2023",
            imdbId = "tt1111111",
            tmdbId = 5001,
            origin = SourceOrigin.TMDB
        )
        val filmBConflictingImdb = MediaItem(
            id = "tt2222222",
            title = "Echoes of Dawn",
            type = MediaType.MOVIE,
            posterUrl = null,
            backdropUrl = null,
            year = "2023",
            imdbId = "tt2222222",
            origin = SourceOrigin.ADDON
        )
        val filmCConflictingTmdb = MediaItem(
            id = "tmdb:movie:9999",
            title = "Echoes of Dawn",
            type = MediaType.MOVIE,
            posterUrl = null,
            backdropUrl = null,
            year = "2023",
            tmdbId = 9999,
            origin = SourceOrigin.TMDB
        )

        val enriched = PosterArtworkResolver.enrichMediaItems(
            listOf(filmA, filmBConflictingImdb, filmCConflictingTmdb)
        )
        // Conflicting IMDb ID must NOT borrow filmA's poster
        assertNull(enriched[1].posterUrl)
        assertTrue(
            PosterArtworkResolver.resolveCardImageCandidates(
                posterUrl = enriched[1].posterUrl,
                backdropUrl = enriched[1].backdropUrl,
                cardShape = CardShapePreset.PORTRAIT
            ).isEmpty()
        )
        // Conflicting TMDB ID must NOT borrow filmA's poster
        assertNull(enriched[2].posterUrl)
        assertTrue(
            PosterArtworkResolver.resolveCardImageCandidates(
                posterUrl = enriched[2].posterUrl,
                backdropUrl = enriched[2].backdropUrl,
                cardShape = CardShapePreset.PORTRAIT
            ).isEmpty()
        )
    }

    @Test
    fun failedPrimaryUrlFallsBackToWorkingFallbackThenPlaceholderWhenExhausted() {
        val candidates = PosterArtworkResolver.resolveCardImageCandidates(
            posterUrl = "https://broken.example.com/missing-404.jpg",
            backdropUrl = "https://images.example.com/working-backdrop.jpg",
            cardShape = CardShapePreset.PORTRAIT,
            fallbackPosterUrl = "https://images.example.com/working-fallback-poster.jpg"
        )
        // Initial load tries primary URL
        var candidateIndex = 0
        assertEquals("https://broken.example.com/missing-404.jpg", candidates.getOrNull(candidateIndex))
        // Primary fails -> onError advances to trustworthy same-title fallback poster
        candidateIndex++
        assertEquals("https://images.example.com/working-fallback-poster.jpg", candidates.getOrNull(candidateIndex))
        // If fallback also fails -> advances to backdrop
        candidateIndex++
        assertEquals("https://images.example.com/working-backdrop.jpg", candidates.getOrNull(candidateIndex))
        // If all fail -> null triggers placeholder with readable title at same card size
        candidateIndex++
        assertNull(candidates.getOrNull(candidateIndex))
    }
}
