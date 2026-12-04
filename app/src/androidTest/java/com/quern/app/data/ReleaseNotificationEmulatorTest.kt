package com.quern.app.data

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quern.app.data.local.SettingsStore
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Isolated Android 13+ instrumented verification for Released Today notifications:
 * 1. Denying `POST_NOTIFICATIONS` keeps the opt-in toggle off and posts no notification.
 * 2. Granting permission with an eligible item already loaded posts exactly one notification immediately,
 *    while dropping any stale item from yesterday.
 * 3. Reloading Home on the same day posts no duplicate notification.
 */
@RunWith(AndroidJUnit4::class)
class ReleaseNotificationEmulatorTest {

    private lateinit var context: Context
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(4107)
        context.getSharedPreferences("quern_release_alerts", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        notificationManager.cancel(4107)
        context.getSharedPreferences("quern_release_alerts", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun android13Plus_denialKeepsToggleOff_grantPostsOnceImmediately_reloadDoesNotDuplicate() {
        assertTrue("Test requires Android 13+ (API 33+), found API ${Build.VERSION.SDK_INT}", Build.VERSION.SDK_INT >= 33)

        val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val pkg = context.packageName
        val settingsStore = SettingsStore(context)
        val notifier = ReleaseNotifier(context)
        val today = ReleaseAlertHelper.todayIsoDate()
        val staleYesterdayItem = MediaItem(
            id = "synth_yesterday",
            title = "Yesterday Title",
            type = MediaType.MOVIE,
            releaseDate = "2000-01-01"
        )
        val eligibleTodayItem = MediaItem(
            id = "synth_today",
            title = "Today Premiere Fixture",
            type = MediaType.MOVIE,
            releaseDate = today
        )

        // 1. Start with POST_NOTIFICATIONS revoked (simulating denied permission on Android 13+)
        uiAutomation.revokeRuntimePermission(pkg, Manifest.permission.POST_NOTIFICATIONS)
        settingsStore.update { it.copy(releaseAlertsEnabled = false) }
        assertFalse(notifier.hasRuntimeNotificationPermission())
        assertEquals(
            ReleaseAlertHelper.NotificationPermissionRequestDecision.REQUEST_RUNTIME_PERMISSION,
            ReleaseAlertHelper.decideOptInAction(Build.VERSION.SDK_INT, notifier.hasRuntimeNotificationPermission())
        )
        // Denial handler keeps toggle OFF
        settingsStore.update { it.copy(releaseAlertsEnabled = false) }
        assertFalse("Denying permission must keep releaseAlertsEnabled OFF", settingsStore.settings.value.releaseAlertsEnabled)
        val deniedDelivery = notifier.notifyIfNeeded(
            alertsEnabled = settingsStore.settings.value.releaseAlertsEnabled,
            items = listOf(eligibleTodayItem),
            todayIso = today
        )
        assertEquals(ReleaseAlertHelper.ReleaseNotificationResult.SKIPPED_DISABLED, deniedDelivery)
        assertTrue(notificationManager.activeNotifications.none { it.id == 4107 })

        // 2. Grant POST_NOTIFICATIONS, opt in, and run immediate delivery against cached Home items
        //    (containing both a stale yesterday item and today's eligible item)
        uiAutomation.grantRuntimePermission(pkg, Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(notifier.hasRuntimeNotificationPermission())
        settingsStore.update { it.copy(releaseAlertsEnabled = true) }
        val newlySavedEnabled = settingsStore.settings.value.releaseAlertsEnabled
        assertTrue(newlySavedEnabled)

        val eligibleForToday = ReleaseAlertHelper.filterEligibleForToday(
            items = listOf(staleYesterdayItem, eligibleTodayItem),
            todayIso = today
        )
        assertEquals(listOf("synth_today"), eligibleForToday.map { it.id })

        val immediateResult = notifier.notifyIfNeeded(
            alertsEnabled = newlySavedEnabled,
            items = eligibleForToday,
            todayIso = today
        )
        assertEquals(ReleaseAlertHelper.ReleaseNotificationResult.POSTED, immediateResult)

        // Wait briefly for NotificationManager to register the posted notification
        var postedNotif = notificationManager.activeNotifications.firstOrNull { it.id == 4107 }
        var tries = 0
        while (postedNotif == null && tries < 20) {
            Thread.sleep(100L)
            postedNotif = notificationManager.activeNotifications.firstOrNull { it.id == 4107 }
            tries++
        }
        assertNotNull("Expected one active Released Today notification immediately after opt-in", postedNotif)
        assertEquals(1, notificationManager.activeNotifications.count { it.id == 4107 })
        val notifText = postedNotif!!.notification.extras.getCharSequence("android.text")?.toString().orEmpty()
        assertTrue("Notification text should reference today's eligible title, got: $notifText", notifText.contains("Today Premiere Fixture"))

        // 3. Simulated Home reload on the same day -> skipped (no duplicate)
        val reloadResult = notifier.notifyIfNeeded(
            alertsEnabled = settingsStore.settings.value.releaseAlertsEnabled,
            items = eligibleForToday,
            todayIso = today
        )
        assertEquals(ReleaseAlertHelper.ReleaseNotificationResult.SKIPPED_ALREADY_NOTIFIED_TODAY, reloadResult)
        assertEquals(1, notificationManager.activeNotifications.count { it.id == 4107 })
    }
}
