package com.quern.app.data

import com.quern.app.data.metadata.TmdbClient
import com.quern.app.data.addons.AddonRepository
import com.quern.app.data.addons.StremioAddonClient
import com.quern.app.domain.model.AddonManifest
import com.quern.app.domain.model.ResourceDescriptor
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.TmdbConfig
import com.quern.app.domain.model.WatchProgress
import com.quern.app.player.SeriesPlaybackPolicy
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

class OutTodayEpisodesTest {

    @Test
    fun followedSeriesDeduplicatesByCanonicalIdSortsMostRecentFirstAndCapsAt40() {
        val now = 1_750_000_000_000L
        val cwSeries = WatchProgress(
            contentId = "tt1000001:1:3",
            title = "Show One",
            type = MediaType.SERIES,
            posterUrl = null,
            backdropUrl = null,
            positionMs = 600_000L,
            durationMs = 2_400_000L,
            episodeId = "tt1000001:1:3",
            episodeLabel = "S1E3",
            updatedAt = now - 1_000L
        )
        val favSameSeries = MediaItem(
            id = "tmdb:series:500",
            imdbId = "tt1000001",
            title = "Show One",
            type = MediaType.SERIES,
            posterUrl = "https://img.example/poster1.jpg"
        )
        val movieFav = MediaItem(
            id = "tt9999999",
            title = "A Movie",
            type = MediaType.MOVIE
        )
        val oldWatch = WatchProgress(
            contentId = "tt8888888:1:1",
            title = "Old Show",
            type = MediaType.SERIES,
            posterUrl = null,
            backdropUrl = null,
            positionMs = 1_000L,
            durationMs = 1_000L,
            episodeId = "tt8888888:1:1",
            updatedAt = now - OutTodayPolicy.RECENT_WATCH_WINDOW_MS - 10_000L
        )
        val recent = (2..46).map { i ->
            WatchProgress(
                contentId = "tt10000${"%02d".format(i)}:1:1",
                title = "Show $i",
                type = MediaType.SERIES,
                posterUrl = null,
                backdropUrl = null,
                positionMs = 100_000L,
                durationMs = 2_000_000L,
                episodeId = "tt10000${"%02d".format(i)}:1:1",
                updatedAt = now - i * 60_000L
            )
        } + oldWatch

        val followed = OutTodayPolicy.collectFollowedSeries(
            continueWatching = listOf(cwSeries),
            favorites = listOf(favSameSeries, movieFav),
            recentHistory = recent,
            nowMs = now
        )

        assertEquals(OutTodayPolicy.MAX_FOLLOWED_SERIES, followed.size)
        assertEquals("tt1000001", followed.first().imdbId ?: followed.first().id)
        assertEquals("https://img.example/poster1.jpg", followed.first().posterUrl)
        val keys = followed.map { OutTodayPolicy.canonicalSeriesKey(it) }
        assertEquals(keys.size, keys.toSet().size)
        assertFalse(followed.any { it.type == MediaType.MOVIE })
        assertFalse(followed.any { it.id.contains("tt8888888") })
    }

    @Test
    fun sevenDayWindowIncludesTodayDay1AndDay7AndExcludesDay8FutureAndWatched() {
        val series = MediaItem(id = "tt555", imdbId = "tt555", title = "Tracked Show", type = MediaType.SERIES)
        val today = "2026-12-14"

        val epDay8 = Episode("tt555:2:1", 2, 1, "8 Days Ago", airDate = "2026-12-06")
        val epDay7 = Episode("tt555:2:2", 2, 2, "7 Days Ago", airDate = "2026-12-07")
        val epDay1 = Episode("tt555:2:3", 2, 3, "Yesterday", airDate = "2026-12-13T20:00:00Z")
        val epToday = Episode("tt555:2:4", 2, 4, "Today", airDate = "2026-12-14")
        val epFuture = Episode("tt555:2:5", 2, 5, "Future", airDate = "2026-12-15")

        // Today (day 0) counts
        val matchToday = OutTodayPolicy.findOutTodayEpisode(series, listOf(epToday), emptySet(), today)
        assertNotNull(matchToday)
        assertEquals(epToday.id, matchToday!!.episode.id)
        assertEquals("S2 E4", matchToday.episodeCode)

        // 1 day ago counts
        val matchDay1 = OutTodayPolicy.findOutTodayEpisode(series, listOf(epDay1), emptySet(), today)
        assertNotNull(matchDay1)
        assertEquals(epDay1.id, matchDay1!!.episode.id)

        // 7 days ago counts (inclusive)
        val matchDay7 = OutTodayPolicy.findOutTodayEpisode(series, listOf(epDay7), emptySet(), today)
        assertNotNull(matchDay7)
        assertEquals(epDay7.id, matchDay7!!.episode.id)

        // 8 days ago does not count
        assertNull(OutTodayPolicy.findOutTodayEpisode(series, listOf(epDay8), emptySet(), today))

        // Future air date does not count
        assertNull(OutTodayPolicy.findOutTodayEpisode(series, listOf(epFuture), emptySet(), today))

        // Watched episode does not count even if it aired today
        assertNull(OutTodayPolicy.findOutTodayEpisode(series, listOf(epToday), setOf(epToday.id), today))
    }

    @Test
    fun picksEarliestUnwatchedEpisodeInWindowBySeasonAndEpisode() {
        val series = MediaItem(id = "tt556", imdbId = "tt556", title = "Multi Drop Show", type = MediaType.SERIES)
        val today = "2026-12-14"

        val epEarlier = Episode("tt556:1:4", 1, 4, "Ep 4", airDate = "2026-12-12")
        val epLater = Episode("tt556:1:5", 1, 5, "Ep 5", airDate = "2026-12-14")
        val epNextSeason = Episode("tt556:2:1", 2, 1, "S2E1", airDate = "2026-12-14")

        // Passed unsorted; must pick earliest unwatched (S1 E4)
        val chosen = OutTodayPolicy.findOutTodayEpisode(
            seriesItem = series,
            episodes = listOf(epNextSeason, epLater, epEarlier),
            watchedEpisodeIds = emptySet(),
            todayIso = today
        )
        assertNotNull(chosen)
        assertEquals(epEarlier.id, chosen!!.episode.id)

        // Once S1 E4 is watched, picks S1 E5
        val nextChosen = OutTodayPolicy.findOutTodayEpisode(
            seriesItem = series,
            episodes = listOf(epNextSeason, epLater, epEarlier),
            watchedEpisodeIds = setOf(epEarlier.id),
            todayIso = today
        )
        assertNotNull(nextChosen)
        assertEquals(epLater.id, nextChosen!!.episode.id)
    }

    @Test
    fun detailsNewAndContinueWatchingBadgeAgreeForSameInputs() {
        val series = MediaItem(id = "tt557", imdbId = "tt557", title = "Parity Show", type = MediaType.SERIES)
        val today = "2026-12-14"
        val cases = listOf(
            Episode("tt557:1:1", 1, 1, "Day 0", airDate = "2026-12-14") to true,
            Episode("tt557:1:2", 1, 2, "Day 1", airDate = "2026-12-13") to true,
            Episode("tt557:1:3", 1, 3, "Day 7", airDate = "2026-12-07") to true,
            Episode("tt557:1:4", 1, 4, "Day 8", airDate = "2026-12-06") to false,
            Episode("tt557:1:5", 1, 5, "Future", airDate = "2026-12-15") to false
        )

        cases.forEach { (ep, expected) ->
            val detailsNew = OutTodayPolicy.isEpisodeNewInDetails(ep, emptySet(), today)
            val detected = OutTodayPolicy.findOutTodayEpisode(series, listOf(ep), emptySet(), today) != null
            val badgeActive = OutTodayPolicy.isBadgeActive(
                OutTodayEpisodeEntry(series, ep, ep.airDate!!),
                emptySet(),
                today
            )
            assertEquals("Details mismatch for ${ep.title}", expected, detailsNew)
            assertEquals("Detection mismatch for ${ep.title}", expected, detected)
            assertEquals("Badge mismatch for ${ep.title}", expected, badgeActive)
        }

        // Watched episode disagrees nowhere: all three return false
        val watchedEp = cases.first().first
        val watchedSet = setOf(watchedEp.id)
        assertFalse(OutTodayPolicy.isEpisodeNewInDetails(watchedEp, watchedSet, today))
        assertNull(OutTodayPolicy.findOutTodayEpisode(series, listOf(watchedEp), watchedSet, today))
        assertFalse(
            OutTodayPolicy.isBadgeActive(
                OutTodayEpisodeEntry(series, watchedEp, watchedEp.airDate!!),
                watchedSet,
                today
            )
        )
    }

    @Test
    fun phoneNotificationCountsOnlyEpisodesAiringToday() {
        val seriesA = MediaItem(id = "tt558", imdbId = "tt558", title = "Today Show", type = MediaType.SERIES)
        val seriesB = MediaItem(id = "tt559", imdbId = "tt559", title = "Yesterday Show", type = MediaType.SERIES)
        val seriesC = MediaItem(id = "tt560", imdbId = "tt560", title = "Week Old Show", type = MediaType.SERIES)
        val today = "2026-12-14"

        val entries = listOf(
            OutTodayEpisodeEntry(seriesA, Episode("tt558:1:5", 1, 5, "Today", airDate = "2026-12-14"), "2026-12-14"),
            OutTodayEpisodeEntry(seriesB, Episode("tt559:1:4", 1, 4, "Yesterday", airDate = "2026-12-13"), "2026-12-13"),
            OutTodayEpisodeEntry(seriesC, Episode("tt560:1:3", 1, 3, "Day 7", airDate = "2026-12-07"), "2026-12-07")
        )

        val eligible = OutTodayPolicy.filterEpisodesForTodayNotification(entries, today)
        assertEquals(listOf("tt558:1:5"), eligible.map { it.episode.id })
    }

    @Test
    fun noBackwardsBadgeWhenCwCardIsAtE9AndEarlierE8IsUnwatched() {
        val now = 1_750_000_000_000L
        val today = "2026-12-14"
        val series = MediaItem(id = "tt700", imdbId = "tt700", title = "Show Backwards", type = MediaType.SERIES)
        val cwE9 = WatchProgress(
            contentId = "tt700:1:9", title = "Show Backwards", type = MediaType.SERIES,
            posterUrl = null, backdropUrl = null,
            positionMs = 600_000L, durationMs = 2_700_000L,
            episodeId = "tt700:1:9", episodeLabel = "S1E9", updatedAt = 5_000L
        )
        val ep8 = Episode("tt700:1:8", 1, 8, "Ep 8", airDate = "2026-12-12")
        val ep9 = Episode("tt700:1:9", 1, 9, "Ep 9", airDate = "2026-12-13")

        val furthest = OutTodayPolicy.furthestReachedEpisode(
            seriesKey = OutTodayPolicy.canonicalSeriesKey(series),
            episodes = listOf(ep8, ep9),
            continueWatchingCard = cwE9,
            progressRows = listOf(cwE9),
            watchedEpisodeIds = emptySet()
        )
        assertEquals(1 to 9, furthest)

        // Detection finds nothing because E8 is before E9 and E9 is at furthest
        assertNull(
            OutTodayPolicy.findOutTodayEpisode(
                seriesItem = series,
                episodes = listOf(ep8, ep9),
                watchedEpisodeIds = emptySet(),
                todayIso = today,
                furthestReached = furthest
            )
        )

        // Even if an E8 entry were passed into the overlay, it is filtered out and E9 stays untouched
        val overlay = OutTodayPolicy.applyContinueWatchingOverlay(
            baseHistory = listOf(cwE9),
            outTodayEpisodes = listOf(OutTodayEpisodeEntry(series, ep8, "2026-12-12")),
            recentSeriesHistory = listOf(cwE9),
            watchedEpisodeIds = emptySet(),
            todayIso = today,
            nowMs = now
        )
        val rendered = SeriesPlaybackPolicy.latestContinueWatchingCards(overlay.cards)
        assertEquals(listOf("tt700:1:9"), rendered.map { it.contentId })
        assertEquals(600_000L, rendered.first().positionMs)
        assertTrue(overlay.newBadgesByCardKey.isEmpty())
    }

    @Test
    fun badgeForwardWhenCwCardE9IsWatchedAndE10AiredToday() {
        val now = 1_750_000_000_000L
        val today = "2026-12-14"
        val otherMovie = WatchProgress(
            contentId = "tt701", title = "Recent Movie", type = MediaType.MOVIE,
            posterUrl = null, backdropUrl = null,
            positionMs = 500_000L, durationMs = 5_000_000L, updatedAt = 9_000L
        )
        val series = MediaItem(id = "tt702", imdbId = "tt702", title = "Show Forward", type = MediaType.SERIES)
        val cwE9Watched = WatchProgress(
            contentId = "tt702:1:9", title = "Show Forward", type = MediaType.SERIES,
            posterUrl = null, backdropUrl = null,
            positionMs = 2_600_000L, durationMs = 2_700_000L,
            episodeId = "tt702:1:9", episodeLabel = "S1E9", updatedAt = 3_000L
        )
        val ep9 = Episode("tt702:1:9", 1, 9, "Ep 9", airDate = "2026-12-10")
        val ep10 = Episode("tt702:1:10", 1, 10, "Ep 10", airDate = today)

        val furthest = OutTodayPolicy.furthestReachedEpisode(
            seriesKey = OutTodayPolicy.canonicalSeriesKey(series),
            episodes = listOf(ep9, ep10),
            continueWatchingCard = cwE9Watched,
            progressRows = listOf(cwE9Watched),
            watchedEpisodeIds = setOf(ep9.id)
        )
        val detected = OutTodayPolicy.findOutTodayEpisode(
            seriesItem = series,
            episodes = listOf(ep9, ep10),
            watchedEpisodeIds = setOf(ep9.id),
            todayIso = today,
            furthestReached = furthest
        )
        assertNotNull(detected)
        assertEquals(ep10.id, detected!!.episode.id)

        val overlay = OutTodayPolicy.applyContinueWatchingOverlay(
            baseHistory = listOf(otherMovie, cwE9Watched),
            outTodayEpisodes = listOf(detected),
            recentSeriesHistory = listOf(cwE9Watched),
            watchedEpisodeIds = setOf(ep9.id),
            todayIso = today,
            nowMs = now
        )
        val rendered = SeriesPlaybackPolicy.latestContinueWatchingCards(overlay.cards)
        assertEquals(listOf("tt702:1:10", "tt701"), rendered.map { it.contentId })
        assertEquals("S1 E10", overlay.newBadgesByCardKey[SeriesPlaybackPolicy.continueWatchingCardKey(rendered.first())])
    }

    @Test
    fun midwayCwCardAtE9KeepsPositionAndOrderWhenE10AiredToday() {
        val now = 1_750_000_000_000L
        val today = "2026-12-14"
        val otherMovie = WatchProgress(
            contentId = "tt703", title = "Recent Movie", type = MediaType.MOVIE,
            posterUrl = null, backdropUrl = null,
            positionMs = 500_000L, durationMs = 5_000_000L, updatedAt = 9_000L
        )
        val series = MediaItem(id = "tt704", imdbId = "tt704", title = "Show Midway", type = MediaType.SERIES)
        val cwE9Midway = WatchProgress(
            contentId = "tt704:1:9", title = "Show Midway", type = MediaType.SERIES,
            posterUrl = null, backdropUrl = null,
            positionMs = 1_200_000L, durationMs = 2_700_000L,
            episodeId = "tt704:1:9", episodeLabel = "S1E9", updatedAt = 3_000L
        )
        val ep10 = Episode("tt704:1:10", 1, 10, "Ep 10", airDate = today)

        val overlay = OutTodayPolicy.applyContinueWatchingOverlay(
            baseHistory = listOf(otherMovie, cwE9Midway),
            outTodayEpisodes = listOf(OutTodayEpisodeEntry(series, ep10, today)),
            recentSeriesHistory = listOf(cwE9Midway),
            watchedEpisodeIds = emptySet(),
            todayIso = today,
            nowMs = now
        )
        val rendered = SeriesPlaybackPolicy.latestContinueWatchingCards(overlay.cards)
        // Movie stays first; E9 stays second with its exact 1_200_000L position and gets the S1 E10 badge
        assertEquals(listOf("tt703", "tt704:1:9"), rendered.map { it.contentId })
        assertEquals(1_200_000L, rendered[1].positionMs)
        assertEquals("S1 E10", overlay.newBadgesByCardKey[SeriesPlaybackPolicy.continueWatchingCardKey(rendered[1])])
    }

    @Test
    fun detailsNewTagSuppressesEpisodesAtOrBeforeFurthestReached() {
        val today = "2026-12-14"
        val ep8 = Episode("tt705:1:8", 1, 8, "Ep 8", airDate = "2026-12-12")
        val ep9 = Episode("tt705:1:9", 1, 9, "Ep 9", airDate = "2026-12-13")
        val ep10 = Episode("tt705:1:10", 1, 10, "Ep 10", airDate = "2026-12-14")

        val furthest = 1 to 9
        assertFalse(OutTodayPolicy.isEpisodeNewInDetails(ep8, emptySet(), today, furthest))
        assertFalse(OutTodayPolicy.isEpisodeNewInDetails(ep9, emptySet(), today, furthest))
        assertTrue(OutTodayPolicy.isEpisodeNewInDetails(ep10, emptySet(), today, furthest))

        // With no history at all (furthest == null), all unwatched episodes in the 7-day window get New
        assertTrue(OutTodayPolicy.isEpisodeNewInDetails(ep8, emptySet(), today, furthestReached = null))
        assertTrue(OutTodayPolicy.isEpisodeNewInDetails(ep9, emptySet(), today, furthestReached = null))
    }

    @Test
    fun cwOverlayMovesNewEpisodeToFrontAndPreservesMidwayEarlierEpisodeInPlace() {
        val now = 1_750_000_000_000L
        val today = "2026-12-13"

        val movieCw = WatchProgress(
            contentId = "tt100", title = "Movie", type = MediaType.MOVIE,
            posterUrl = null, backdropUrl = null,
            positionMs = 600_000L, durationMs = 6_000_000L, updatedAt = 5_000L
        )
        // Series A: finished S1E4 in player (next-up), now S1E5 is out today -> moves to front pointing at S1E5
        val seriesA = MediaItem(id = "tt200", imdbId = "tt200", title = "Show A", type = MediaType.SERIES)
        val seriesACw = WatchProgress(
            contentId = "tt200:1:4", title = "Show A", type = MediaType.SERIES,
            posterUrl = null, backdropUrl = null,
            positionMs = 2_600_000L, durationMs = 2_700_000L,
            episodeId = "tt200:1:4", episodeLabel = "S1E4", updatedAt = 3_000L
        )
        val epA5 = Episode("tt200:1:5", 1, 5, "Ep 5", airDate = today)

        // Series B: mid-way through EARLIER episode S1E2 (at 15 min), while S1E5 is out today
        // -> stays in place (behind Movie), keeps S1E2 & 15 min progress, gets badge only
        val seriesB = MediaItem(id = "tt300", imdbId = "tt300", title = "Show B", type = MediaType.SERIES)
        val seriesBCw = WatchProgress(
            contentId = "tt300:1:2", title = "Show B", type = MediaType.SERIES,
            posterUrl = null, backdropUrl = null,
            positionMs = 900_000L, durationMs = 2_700_000L,
            episodeId = "tt300:1:2", episodeLabel = "S1E2", updatedAt = 2_000L
        )
        val epB5 = Episode("tt300:1:5", 1, 5, "Ep 5", airDate = today)

        val base = listOf(movieCw, seriesACw, seriesBCw)
        val overlay = OutTodayPolicy.applyContinueWatchingOverlay(
            baseHistory = base,
            outTodayEpisodes = listOf(
                OutTodayEpisodeEntry(seriesA, epA5, today),
                OutTodayEpisodeEntry(seriesB, epB5, today)
            ),
            recentSeriesHistory = listOf(seriesACw, seriesBCw),
            watchedEpisodeIds = emptySet(),
            todayIso = today,
            nowMs = now
        )

        // Pure in-memory overlay: base list was not mutated (and zero repository writes happen)
        assertEquals(3, base.size)

        val rendered = SeriesPlaybackPolicy.latestContinueWatchingCards(overlay.cards)
        assertEquals(listOf("tt200:1:5", "tt100", "tt300:1:2"), rendered.map { it.contentId })

        // Series B kept its exact 15 min position on S1E2 AND still has the "S1 E5" badge
        val renderedB = rendered.last()
        assertEquals(900_000L, renderedB.positionMs)
        assertEquals("S1 E5", overlay.newBadgesByCardKey[SeriesPlaybackPolicy.continueWatchingCardKey(renderedB)])
        assertEquals("S1 E5", overlay.newBadgesByCardKey[SeriesPlaybackPolicy.continueWatchingCardKey(rendered.first())])
    }

    @Test
    fun cwOverlayReaddsRecentDroppedSeriesButNeverAddsFavoritesOnlySeries() {
        val now = 1_750_000_000_000L
        val today = "2026-12-13"

        // Dropped-out series: watched 10 days ago (manual mark -> not currently in CW)
        val droppedSeries = MediaItem(id = "tt400", imdbId = "tt400", title = "Dropped Show", type = MediaType.SERIES)
        val droppedRecent = WatchProgress(
            contentId = "tt400:1:4", title = "Dropped Show", type = MediaType.SERIES,
            posterUrl = null, backdropUrl = null,
            positionMs = WatchedPolicy.MANUAL_WATCHED_DURATION_MS,
            durationMs = WatchedPolicy.MANUAL_WATCHED_DURATION_MS,
            episodeId = "tt400:1:4", episodeLabel = "S1E4",
            updatedAt = now - 10L * 24L * 60L * 60L * 1000L
        )
        val epDropped = Episode("tt400:1:5", 1, 5, "New Drop", airDate = today)

        // Favorites-only never-started series: NOT in baseHistory and NOT in recentSeriesHistory
        val favOnlySeries = MediaItem(id = "tt500", imdbId = "tt500", title = "Fav Only", type = MediaType.SERIES)
        val epFavOnly = Episode("tt500:1:1", 1, 1, "Pilot", airDate = today)

        val overlay = OutTodayPolicy.applyContinueWatchingOverlay(
            baseHistory = listOf(droppedRecent),
            outTodayEpisodes = listOf(
                OutTodayEpisodeEntry(droppedSeries, epDropped, today),
                OutTodayEpisodeEntry(favOnlySeries, epFavOnly, today)
            ),
            recentSeriesHistory = listOf(droppedRecent),
            watchedEpisodeIds = setOf("tt400:1:4"),
            todayIso = today,
            nowMs = now
        )

        val rendered = SeriesPlaybackPolicy.latestContinueWatchingCards(overlay.cards)
        assertEquals(listOf("tt400:1:5"), rendered.map { it.contentId })
        assertEquals("S1 E5", overlay.newBadgesByCardKey[SeriesPlaybackPolicy.continueWatchingCardKey(rendered.first())])
        assertFalse(rendered.any { it.contentId.startsWith("tt500") })
    }

    @Test
    fun badgeExpiresWhenWatchedOrAfter7Days() {
        val series = MediaItem(id = "tt600", imdbId = "tt600", title = "Show", type = MediaType.SERIES)
        val ep = Episode("tt600:1:5", 1, 5, "Ep 5", airDate = "2026-12-01")
        val entry = OutTodayEpisodeEntry(series, ep, "2026-12-01")

        // Day 0 and Day 7: active
        assertTrue(OutTodayPolicy.isBadgeActive(entry, watchedEpisodeIds = emptySet(), todayIso = "2026-12-01"))
        assertTrue(OutTodayPolicy.isBadgeActive(entry, watchedEpisodeIds = emptySet(), todayIso = "2026-12-08"))
        // Day 8 (> 7 days): expired
        assertFalse(OutTodayPolicy.isBadgeActive(entry, watchedEpisodeIds = emptySet(), todayIso = "2026-12-09"))
        // Marked watched: immediately hidden even on Day 0
        assertFalse(OutTodayPolicy.isBadgeActive(entry, watchedEpisodeIds = setOf(ep.id), todayIso = "2026-12-01"))
    }

    @Test
    fun detailsEpisodeScrollTargetFindsSelectedEpisodeIndex() {
        val eps = (1..8).map { Episode("tt9:1:$it", 1, it, "Ep $it") }
        assertEquals(4, OutTodayPolicy.resolveDetailsEpisodeScrollIndex(eps, "tt9:1:5"))
        assertEquals(0, OutTodayPolicy.resolveDetailsEpisodeScrollIndex(eps, "tt9:1:1"))
        assertEquals(-1, OutTodayPolicy.resolveDetailsEpisodeScrollIndex(eps, "tt9:2:1"))
        assertEquals(-1, OutTodayPolicy.resolveDetailsEpisodeScrollIndex(eps, null))
    }

    @Test
    fun builtInTmdbKeyIsNeverUsedForOutTodayRow() = runBlocking {
        assertFalse(
            OutTodayPolicy.shouldUseTmdbForHomeOutToday(
                TmdbConfig(apiKey = "built_in_key", language = "en-US", isUsingBuiltInKey = true)
            )
        )
        assertFalse(
            OutTodayPolicy.shouldUseTmdbForHomeOutToday(
                TmdbConfig(apiKey = "", language = "en-US", isUsingBuiltInKey = false)
            )
        )
        assertTrue(
            OutTodayPolicy.shouldUseTmdbForHomeOutToday(
                TmdbConfig(apiKey = "user_key_123", language = "en-US", isUsingBuiltInKey = false)
            )
        )

        val httpCalls = AtomicInteger(0)
        val countingClient = OkHttpClient.Builder()
            .addInterceptor { _ ->
                httpCalls.incrementAndGet()
                throw AssertionError("TMDB HTTP call must not be made with built-in key only")
            }
            .build()
        val tmdb = TmdbClient(
            vault = null,
            httpClient = countingClient,
            json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true },
            defaultApiKeyProvider = { "built_in_test_key" }
        )
        val series = MediaItem(id = "tmdb:series:1399", imdbId = "tt0944947", title = "Show", type = MediaType.SERIES)
        val episodes = tmdb.fetchLatestSeasonEpisodesWithUserKeyOnly(series)
        assertTrue(episodes.isEmpty())
        assertEquals(0, httpCalls.get())
    }

    @Test
    fun episodeDiskCacheEnforcesTtlAndMax40CapAndPersistsToDisk() {
        val tempDir = Files.createTempDirectory("out_today_cache_test").toFile()
        try {
            val cacheFile = File(tempDir, "out_today_episodes_cache.json")
            var now = 1_750_000_000_000L
            val cache = SeriesEpisodeDiskCache(
                cacheFile = cacheFile,
                maxEntries = 40,
                ttlMs = OutTodayPolicy.CACHE_TTL_MS,
                clockMs = { now }
            )

            for (i in 1..45) {
                now += 1_000L
                cache.put(
                    canonicalKey = "tt000$i",
                    episodes = listOf(Episode("tt000$i:1:1", 1, 1, "Ep $i", airDate = "2026-12-13"))
                )
            }
            assertEquals(40, cache.size())
            assertNull(cache.getIfFresh("tt0001"))
            assertNotNull(cache.getIfFresh("tt00045"))
            assertFalse("put only updates memory", cacheFile.exists())
            cache.flush()

            val reloaded = SeriesEpisodeDiskCache(
                cacheFile = cacheFile,
                maxEntries = 40,
                ttlMs = OutTodayPolicy.CACHE_TTL_MS,
                clockMs = { now }
            )
            assertEquals(40, reloaded.size())
            assertEquals("Ep 45", reloaded.getIfFresh("tt00045")?.firstOrNull()?.title)

            now += OutTodayPolicy.CACHE_TTL_MS + 1_000L
            assertNull(reloaded.getIfFresh("tt00045"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun episodeDiskCacheKeepsEveryConcurrentPutAndExpiresEmptyListsSooner() {
        val tempDir = Files.createTempDirectory("out_today_cache_flush_test").toFile()
        try {
            val cacheFile = File(tempDir, "out_today_episodes_cache.json")
            var now = 1_750_000_000_000L
            val cache = SeriesEpisodeDiskCache(cacheFile = cacheFile, clockMs = { now })
            val episode = Episode("tt1:1:1", 1, 1, "Ep", airDate = "2026-12-13")

            val writers = (1..39).map { i ->
                Thread {
                    cache.put("tt$i", listOf(episode))
                    cache.flush()
                }.apply { start() }
            }
            writers.forEach { it.join() }
            cache.put("empty", emptyList())
            cache.flush()

            val reloaded = SeriesEpisodeDiskCache(cacheFile = cacheFile, clockMs = { now })
            assertEquals(40, reloaded.size())
            assertEquals(emptyList<Episode>(), reloaded.getIfFresh("empty"))

            now += OutTodayPolicy.EMPTY_CACHE_TTL_MS + 1_000L
            assertNull(reloaded.getIfFresh("empty"))
            assertNotNull(reloaded.getIfFresh("tt39"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun daysBetweenIsoDatesAgreesWithTheCalendar() {
        val utc = TimeZone.getTimeZone("UTC")
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = utc }
        val day = GregorianCalendar(utc, Locale.US).apply {
            clear()
            set(1999, Calendar.JANUARY, 1)
        }
        repeat(14_000) { index ->
            val iso = format.format(day.time)
            assertEquals(iso, index.toLong(), OutTodayPolicy.daysBetweenIsoDates("1999-01-01", iso))
            day.add(Calendar.DAY_OF_MONTH, 1)
        }
        assertEquals(-1L, OutTodayPolicy.daysBetweenIsoDates("2026-12-14", "2026-12-13T05:00:00Z"))
        assertEquals(4L, OutTodayPolicy.daysBetweenIsoDates("2026-1-1", "2026-1-5T0"))
        for (bad in listOf("", "2026", "2026-12", "2026-13-01", "2026-02-29", "2026-12-00", "abcd-12-01", "-12-01-01")) {
            assertNull(bad, OutTodayPolicy.daysBetweenIsoDates(bad, "2026-12-14"))
            assertNull(bad, OutTodayPolicy.daysBetweenIsoDates("2026-12-14", bad))
        }
    }

    @Test
    fun backgroundEpisodeFetchStopsAtTheFirstAddonThatHasEpisodes() = runBlocking {
        val addons = listOf("fails", "empty", "has", "never").map { id ->
            val base = "https://example.com/$id"
            InstalledAddon("$base/manifest.json", base, AddonManifest(id, id))
        }
        val asked = mutableListOf<String>()
        val episode = Episode("tt1:1:1", 1, 1, "Ep")
        val show = MediaItem(id = "tt1", title = "Show", type = MediaType.SERIES)

        val episodes = AddonRepository.firstEpisodesFromAddons(addons) { addon ->
            asked += addon.manifest.id
            when (addon.manifest.id) {
                "fails" -> throw java.io.IOException("offline")
                "empty" -> MediaDetail(show)
                else -> MediaDetail(show, episodes = listOf(episode))
            }
        }

        assertEquals(listOf(episode), episodes)
        assertEquals(listOf("fails", "empty", "has"), asked)
    }

    @Test
    fun metaFetchWithATimeoutGivesUpOnAnAddonThatNeverAnswers() = runBlocking {
        // The connection is accepted by the backlog and no reply ever comes.
        ServerSocket(0).use { silentServer ->
            val base = "http://127.0.0.1:${silentServer.localPort}"
            val manifest = AddonManifest("silent", "silent", resources = listOf(ResourceDescriptor("meta")))
            val addon = InstalledAddon("$base/manifest.json", base, manifest)
            val client = StremioAddonClient(OkHttpClient(), Json)
            val startedAt = System.nanoTime()

            assertNull(client.fetchMeta(addon, MediaType.SERIES, "tt1", timeoutMs = 300L))

            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
            assertTrue("took $elapsedMs ms", elapsedMs < 5_000L)
        }
    }
}
