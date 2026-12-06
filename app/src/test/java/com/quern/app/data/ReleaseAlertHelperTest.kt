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

    @Test
    fun android13OptInRequiresRuntimePermissionWhileOlderSdkEnablesImmediately() {
        assertEquals(
            ReleaseAlertHelper.NotificationPermissionRequestDecision.REQUEST_RUNTIME_PERMISSION,
            ReleaseAlertHelper.decideOptInAction(sdkInt = 33, hasNotificationPermission = false)
        )
        assertEquals(
            ReleaseAlertHelper.NotificationPermissionRequestDecision.REQUEST_RUNTIME_PERMISSION,
            ReleaseAlertHelper.decideOptInAction(sdkInt = 34, hasNotificationPermission = false)
        )
        assertEquals(
            ReleaseAlertHelper.NotificationPermissionRequestDecision.ENABLE_IMMEDIATELY,
            ReleaseAlertHelper.decideOptInAction(sdkInt = 33, hasNotificationPermission = true)
        )
        assertEquals(
            ReleaseAlertHelper.NotificationPermissionRequestDecision.ENABLE_IMMEDIATELY,
            ReleaseAlertHelper.decideOptInAction(sdkInt = 32, hasNotificationPermission = false)
        )
    }

    @Test
    fun deliveryHandlesDenialRevocationGrantAndDeduplicatesRepeatedHomeLoads() {
        val today = "2026-12-05"
        val nextDay = "2026-12-06"
        val releasedItem = MediaItem(
            id = "tmdb:movie:777",
            title = "Premiere Today",
            type = MediaType.MOVIE,
            releaseDate = today
        )

        var lastNotifiedDate: String? = null
        var postedCount = 0

        // 1. User has not opted in (or denied opt-in) -> skipped cleanly without posting
        val disabledResult = ReleaseAlertHelper.deliverIfEligible(
            alertsEnabled = false,
            items = listOf(releasedItem),
            todayIso = today,
            readLastNotifiedDate = { lastNotifiedDate },
            writeLastNotifiedDate = { lastNotifiedDate = it },
            sdkInt = 34,
            hasRuntimePermission = false,
            notificationsEnabledInSystem = true,
            postNotification = { postedCount++ }
        )
        assertEquals(ReleaseAlertHelper.ReleaseNotificationResult.SKIPPED_DISABLED, disabledResult)
        assertEquals(0, postedCount)

        // 2. Opted in, but permission revoked in Android 14 system settings -> safely skipped, does not burn today's date
        val revokedResult = ReleaseAlertHelper.deliverIfEligible(
            alertsEnabled = true,
            items = listOf(releasedItem),
            todayIso = today,
            readLastNotifiedDate = { lastNotifiedDate },
            writeLastNotifiedDate = { lastNotifiedDate = it },
            sdkInt = 34,
            hasRuntimePermission = false,
            notificationsEnabledInSystem = true,
            postNotification = { postedCount++ }
        )
        assertEquals(ReleaseAlertHelper.ReleaseNotificationResult.SKIPPED_NO_PERMISSION, revokedResult)
        assertEquals(0, postedCount)
        assertEquals(null, lastNotifiedDate)

        // 3. Permission granted -> posts eligible notification once
        val grantedResult = ReleaseAlertHelper.deliverIfEligible(
            alertsEnabled = true,
            items = listOf(releasedItem),
            todayIso = today,
            readLastNotifiedDate = { lastNotifiedDate },
            writeLastNotifiedDate = { lastNotifiedDate = it },
            sdkInt = 34,
            hasRuntimePermission = true,
            notificationsEnabledInSystem = true,
            postNotification = { postedCount++ }
        )
        assertEquals(ReleaseAlertHelper.ReleaseNotificationResult.POSTED, grantedResult)
        assertEquals(1, postedCount)
        assertEquals(today, lastNotifiedDate)

        // 4. Repeated Home loads on the same day -> deduplicated (no duplicate notification)
        val secondHomeLoad = ReleaseAlertHelper.deliverIfEligible(
            alertsEnabled = true,
            items = listOf(releasedItem),
            todayIso = today,
            readLastNotifiedDate = { lastNotifiedDate },
            writeLastNotifiedDate = { lastNotifiedDate = it },
            sdkInt = 34,
            hasRuntimePermission = true,
            notificationsEnabledInSystem = true,
            postNotification = { postedCount++ }
        )
        assertEquals(ReleaseAlertHelper.ReleaseNotificationResult.SKIPPED_ALREADY_NOTIFIED_TODAY, secondHomeLoad)
        assertEquals(1, postedCount)

        // 5. Next calendar day -> eligible again and posts once
        val nextDayResult = ReleaseAlertHelper.deliverIfEligible(
            alertsEnabled = true,
            items = listOf(releasedItem.copy(releaseDate = nextDay)),
            todayIso = nextDay,
            readLastNotifiedDate = { lastNotifiedDate },
            writeLastNotifiedDate = { lastNotifiedDate = it },
            sdkInt = 34,
            hasRuntimePermission = true,
            notificationsEnabledInSystem = true,
            postNotification = { postedCount++ }
        )
        assertEquals(ReleaseAlertHelper.ReleaseNotificationResult.POSTED, nextDayResult)
        assertEquals(2, postedCount)
        assertEquals(nextDay, lastNotifiedDate)
    }

    @Test
    fun deliveryHandlesRuntimeNotificationExceptionWithoutDisruptingApp() {
        val today = "2026-12-05"
        val item = MediaItem(id = "tmdb:movie:888", title = "Safe Fallback", type = MediaType.MOVIE, releaseDate = today)
        var lastNotifiedDate: String? = null

        val result = ReleaseAlertHelper.deliverIfEligible(
            alertsEnabled = true,
            items = listOf(item),
            todayIso = today,
            readLastNotifiedDate = { lastNotifiedDate },
            writeLastNotifiedDate = { lastNotifiedDate = it },
            sdkInt = 34,
            hasRuntimePermission = true,
            notificationsEnabledInSystem = true,
            postNotification = { throw SecurityException("Permission revoked mid-call") }
        )
        assertEquals(ReleaseAlertHelper.ReleaseNotificationResult.FAILED, result)
        assertEquals(null, lastNotifiedDate)
    }

    @Test
    fun filterEligibleForTodayDropsStaleCachedItemsFromYesterday() {
        val today = "2026-12-05"
        val yesterdayItem = MediaItem(
            id = "tmdb:movie:901",
            title = "Yesterday Premiere",
            type = MediaType.MOVIE,
            releaseDate = "2026-12-04"
        )
        val todayItem = MediaItem(
            id = "tmdb:movie:902",
            title = "Today Premiere",
            type = MediaType.MOVIE,
            releaseDate = "2026-12-05"
        )

        val eligible = ReleaseAlertHelper.filterEligibleForToday(
            items = listOf(yesterdayItem, todayItem),
            todayIso = today
        )
        assertEquals(listOf("tmdb:movie:902"), eligible.map { it.id })
        assertTrue(
            ReleaseAlertHelper.filterEligibleForToday(listOf(yesterdayItem), todayIso = today).isEmpty()
        )
    }

    @Test
    fun kidsFilteredRowsPreventMatureTitlesFromTriggeringReleasedTodayAlerts() {
        val today = "2026-12-06"
        val kidsMovie = MediaItem(
            id = "kids_1",
            title = "Family Adventure",
            type = MediaType.MOVIE,
            releaseDate = today,
            ageRating = "PG",
            genres = listOf("Family")
        )
        val matureMovie = MediaItem(
            id = "adult_1",
            title = "Midnight Thriller",
            type = MediaType.MOVIE,
            releaseDate = today,
            ageRating = "R",
            genres = listOf("Thriller")
        )
        val unratedMovie = MediaItem(
            id = "unrated_1",
            title = "Unknown Film",
            type = MediaType.MOVIE,
            releaseDate = today
        )
        val rows = listOf(
            CatalogRow("addon_row", "New Releases", SourceOrigin.ADDON, listOf(kidsMovie, matureMovie, unratedMovie))
        )
        val kidsRows = DiscoveryAndLanguageHelper.filterRowsForKids(rows, isKidsProfile = true)
        val released = ReleaseAlertHelper.findReleasedToday(rows = kidsRows, favorites = emptyList(), todayIso = today)
        assertEquals(listOf("kids_1"), released.map { it.id })
    }
}
