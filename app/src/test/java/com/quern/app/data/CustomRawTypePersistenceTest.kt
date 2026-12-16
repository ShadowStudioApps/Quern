package com.quern.app.data

import com.quern.app.data.local.FavoriteEntity
import com.quern.app.data.local.WatchHistoryEntity
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.WatchProgress
import com.quern.app.domain.model.homeEpisodeTag
import com.quern.app.domain.model.homeCardLabel
import com.quern.app.player.SeriesPlaybackPolicy
import com.quern.app.ui.components.CardActionMenuPolicy
import com.quern.app.ui.components.CardActionTarget
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomRawTypePersistenceTest {
    private val movie = WatchProgress("m", "M", MediaType.MOVIE, null, null,
        positionMs = 120_000L, durationMs = 120_000L, episodeLabel = "2024")

    @Test fun completedMovieWithYearIsWatchedAndLeavesHome() {
        assertFalse(WatchedPolicy.shouldIncludeInContinueWatching(movie))
        assertEquals(setOf("m"), WatchedPolicy.watchedMovieIdsFromRecords(listOf(movie)))
        assertFalse(movie.copy(episodeId = "old", episodeLabel = "S1E2").isEpisodic)
    }

    @Test fun unfinishedMovieKeepsYearAndResumesAsMovie() {
        val partial = movie.copy(positionMs = 30_000L)
        assertTrue(WatchedPolicy.shouldIncludeInContinueWatching(partial))
        assertEquals("2024", partial.homeCardLabel())
        assertEquals(MediaType.MOVIE, partial.playbackType)
        assertEquals(MediaType.MOVIE, SeriesPlaybackPolicy.continueWatchingDetailItem(partial).type)
    }

    @Test fun movieWithYearCannotSeedOutToday() {
        assertTrue(OutTodayPolicy.collectFollowedSeries(listOf(movie), emptyList(), listOf(movie)).isEmpty())
    }

    @Test fun customYearNeedsEpisodeIdOrActualEpisodeTag() {
        val single = movie.copy(type = MediaType.OTHER, rawType = "anime")
        assertFalse(single.isEpisodic)
        assertFalse(WatchedPolicy.shouldIncludeInContinueWatching(single))
        assertEquals("2024", single.homeCardLabel())
        val episode = single.copy(episodeId = "e")
        assertTrue(WatchedPolicy.shouldIncludeInContinueWatching(episode))
        assertEquals(MediaType.SERIES, episode.playbackType)
        assertTrue(WatchedPolicy.watchedMovieIdsFromRecords(listOf(episode)).isEmpty())
        assertTrue(movie.copy(type = MediaType.SERIES, episodeLabel = null).isEpisodic)
        for (label in listOf("S1 E1", "S1E1", "S1E1 • A", "S1 E1 · B", "S1E1 A"))
            assertTrue(label, single.copy(episodeLabel = label).isEpisodic)
        for (label in listOf("Text", "S1E", "S1E2x", "extra S1E2"))
            assertFalse(label, single.copy(episodeLabel = label, episodeId = "  ").isEpisodic)
    }


    @Test
    fun customRawTypeOrNullDistinguishesBuiltInAndCustomTypes() {
        assertNull(MediaType.customRawTypeOrNull("movie"))
        assertNull(MediaType.customRawTypeOrNull("series"))
        assertNull(MediaType.customRawTypeOrNull("tv"))
        assertNull(MediaType.customRawTypeOrNull("channel"))
        assertNull(MediaType.customRawTypeOrNull("other"))
        assertNull(MediaType.customRawTypeOrNull("  "))
        assertNull(MediaType.customRawTypeOrNull(null))

        assertEquals("anime", MediaType.customRawTypeOrNull("anime"))
        assertEquals("anime", MediaType.customRawTypeOrNull("  anime  "))
        assertEquals("documentary", MediaType.customRawTypeOrNull("documentary"))
    }

    @Test
    fun favoriteAndProgressRoundTripPreservesCustomRawTypeAndOldRowsStillWork() {
        val anime = MediaItem(
            id = "an_100",
            title = "Anime Show",
            type = MediaType.OTHER,
            rawType = "anime",
            origin = SourceOrigin.ADDON
        )
        // Stored in FavoriteEntity.mediaType using effectiveStremioType
        val favEntity = FavoriteEntity(
            profileId = "p1",
            contentId = anime.id,
            title = anime.title,
            mediaType = anime.effectiveStremioType,
            posterUrl = null,
            backdropUrl = null,
            year = "2026",
            rating = null,
            origin = anime.origin.name,
            sourceId = null,
            addedAt = 1000L
        )
        assertEquals("anime", favEntity.mediaType)

        // Sync / FullBackup JSON serialization uses the same mediaType string field
        val syncJson = buildJsonObject {
            put("profileId", favEntity.profileId)
            put("contentId", favEntity.contentId)
            put("title", favEntity.title)
            put("mediaType", favEntity.mediaType)
        }.toString()
        val parsedMediaType = Json.parseToJsonElement(syncJson).jsonObject["mediaType"]!!.jsonPrimitive.content
        // Older app versions call MediaType.fromStremio(parsedMediaType) without crashing
        assertEquals(MediaType.OTHER, MediaType.fromStremio(parsedMediaType))
        // New app version restores rawType verbatim
        val restoredFav = MediaItem(
            id = favEntity.contentId,
            title = favEntity.title,
            type = MediaType.fromStremio(parsedMediaType),
            rawType = MediaType.customRawTypeOrNull(parsedMediaType)
        )
        assertEquals("anime", restoredFav.rawType)
        assertEquals("anime", restoredFav.effectiveStremioType)

        // Older rows / older backups with "movie", "series", or "other" continue to work identically
        assertEquals(MediaType.MOVIE, MediaType.fromStremio("movie"))
        assertNull(MediaType.customRawTypeOrNull("movie"))
        assertEquals(MediaType.SERIES, MediaType.fromStremio("series"))
        assertNull(MediaType.customRawTypeOrNull("series"))
        assertEquals(MediaType.OTHER, MediaType.fromStremio("other"))
        assertNull(MediaType.customRawTypeOrNull("other"))
    }

    @Test
    fun customTypeWithEpisodesBehavesAsSeriesEverywhereWhileKeepingRawType() {
        val animeShow = MediaItem(
            id = "an_show",
            title = "Sky Knights",
            type = MediaType.OTHER,
            rawType = "anime"
        )
        val ep1 = Episode(id = "an_show:1:1", seasonNumber = 1, episodeNumber = 1, title = "Pilot")
        val ep2 = Episode(id = "an_show:1:2", seasonNumber = 1, episodeNumber = 2, title = "Second")
        val detail = MediaDetail(item = animeShow, episodes = listOf(ep1, ep2))
        assertTrue("Custom type with episodes must be episodic", detail.isEpisodic)

        val progress = WatchProgress(
            contentId = ep1.id,
            title = animeShow.title,
            type = animeShow.type,
            posterUrl = null,
            backdropUrl = null,
            positionMs = 600_000L,
            durationMs = 1_400_000L,
            episodeId = ep1.id,
            episodeLabel = "S1E1 · Pilot",
            updatedAt = 2_000L,
            rawType = animeShow.rawType
        )
        assertTrue(progress.isEpisodic)
        assertEquals("anime", progress.effectiveStremioType)
        assertEquals("S1E1", progress.homeEpisodeTag())
        assertEquals("an_show", SeriesPlaybackPolicy.continueWatchingTitleId(progress))
        assertEquals("anime:an_show", SeriesPlaybackPolicy.continueWatchingCardKey(progress))

        // Opening Details from Continue Watching preserves rawType for meta/stream requests
        val detailItem = SeriesPlaybackPolicy.continueWatchingDetailItem(progress)
        assertEquals("an_show", detailItem.id)
        assertEquals("anime", detailItem.rawType)
        assertEquals("anime", detailItem.effectiveStremioType)

        // Card menu title includes episode tag
        val dialogTitle = CardActionMenuPolicy.dialogTitle(CardActionTarget.ContinueWatching(progress, 0))
        assertEquals("Sky Knights · S1E1", dialogTitle)

        // Next-up progress preserves rawType and stores anime in WatchHistoryEntity.mediaType
        val nextUp = WatchedPolicy.buildNextUpProgress(animeShow, ep2, existingProgress = null, updatedAtMs = 3_000L)
        assertEquals("anime", nextUp.rawType)
        assertEquals("anime", nextUp.effectiveStremioType)
        assertTrue(nextUp.isEpisodic)

        val entity = WatchHistoryEntity(
            profileId = "p1",
            contentId = nextUp.contentId,
            title = nextUp.title,
            mediaType = nextUp.effectiveStremioType,
            posterUrl = null,
            backdropUrl = null,
            positionMs = nextUp.positionMs,
            durationMs = nextUp.durationMs,
            episodeId = nextUp.episodeId,
            episodeLabel = nextUp.episodeLabel,
            lastStreamUrl = null,
            updatedAt = nextUp.updatedAt
        )
        assertEquals("anime", entity.mediaType)

        // Episodic anime rows never pollute watchedMovieIds
        val finishedEp = progress.copy(positionMs = 1_350_000L)
        assertTrue(WatchedPolicy.watchedMovieIdsFromRecords(listOf(finishedEp)).isEmpty())
        assertTrue(WatchedPolicy.shouldIncludeInContinueWatching(finishedEp))
    }

    @Test
    fun customTypeWithoutEpisodesStaysSingleTitle() {
        val animeFilm = MediaItem(
            id = "an_film",
            title = "Starlight OVA",
            type = MediaType.OTHER,
            rawType = "anime"
        )
        val detail = MediaDetail(item = animeFilm, episodes = emptyList())
        assertFalse("Custom type without episodes must not be episodic", detail.isEpisodic)

        val progress = WatchProgress(
            contentId = animeFilm.id,
            title = animeFilm.title,
            type = animeFilm.type,
            posterUrl = null,
            backdropUrl = null,
            positionMs = 5_000_000L,
            durationMs = 5_200_000L,
            episodeId = null,
            episodeLabel = null,
            updatedAt = 4_000L,
            rawType = animeFilm.rawType
        )
        assertFalse(progress.isEpisodic)
        assertNull(progress.homeEpisodeTag())
        assertFalse(WatchedPolicy.shouldIncludeInContinueWatching(progress))
        val watchedIds = WatchedPolicy.watchedMovieIdsFromRecords(listOf(progress))
        assertTrue(WatchedPolicy.isMovieWatched(animeFilm, watchedIds))

        val restored = SeriesPlaybackPolicy.continueWatchingDetailItem(progress)
        assertEquals("anime", restored.rawType)
        assertEquals("anime", restored.effectiveStremioType)
    }
}
