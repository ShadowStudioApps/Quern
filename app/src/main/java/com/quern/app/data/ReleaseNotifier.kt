package com.quern.app.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.quern.app.MainActivity
import com.quern.app.R
import com.quern.app.domain.model.MediaItem
import com.quern.app.ui.components.isTvHardware

/**
 * Posts at most one local notification per calendar day when Home loads and titles in
 * "Released Today" appear. Uses only standard Android SDK APIs (no extra dependencies),
 * requires explicit user opt-in, and safely skips when notification permission is denied
 * or revoked on Android 13+.
 */
class ReleaseNotifier(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasRuntimeNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < ReleaseAlertHelper.ANDROID_13_SDK_INT ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notifyIfNeeded(
        alertsEnabled: Boolean,
        items: List<MediaItem>,
        todayIso: String = ReleaseAlertHelper.todayIsoDate(),
        outTodayEpisodes: List<OutTodayEpisodeEntry> = emptyList()
    ): ReleaseAlertHelper.ReleaseNotificationResult {
        if (isTvHardware(context)) {
            return ReleaseAlertHelper.ReleaseNotificationResult.SKIPPED_DISABLED
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return ReleaseAlertHelper.ReleaseNotificationResult.FAILED
        val systemEnabled = runCatching {
            manager.areNotificationsEnabled()
        }.getOrDefault(true)

        val todayEpisodes = OutTodayPolicy.filterEpisodesForTodayNotification(outTodayEpisodes, todayIso)
        val combinedItems = buildList(todayEpisodes.size + items.size) {
            val seen = LinkedHashSet<String>()
            todayEpisodes.forEach { ep ->
                val key = OutTodayPolicy.canonicalSeriesKey(ep.seriesItem)
                if (seen.add(key)) add(ep.seriesItem)
            }
            items.forEach { item ->
                val key = OutTodayPolicy.canonicalSeriesKey(item)
                if (seen.add(key)) add(item)
            }
        }
        val firstEpisode = todayEpisodes.firstOrNull()

        return ReleaseAlertHelper.deliverIfEligible(
            alertsEnabled = alertsEnabled,
            items = combinedItems,
            todayIso = todayIso,
            readLastNotifiedDate = { prefs.getString(KEY_LAST_NOTIFIED_DATE, null) },
            writeLastNotifiedDate = { date -> prefs.edit().putString(KEY_LAST_NOTIFIED_DATE, date).apply() },
            sdkInt = Build.VERSION.SDK_INT,
            hasRuntimePermission = hasRuntimeNotificationPermission(),
            notificationsEnabledInSystem = systemEnabled,
            postNotification = { eligibleItems ->
                ensureChannel(manager)
                val title = context.getString(R.string.notif_released_today_title)
                val body = if (eligibleItems.size == 1) {
                    if (firstEpisode != null && todayEpisodes.size == 1 && items.isEmpty()) {
                        context.getString(
                            R.string.notif_released_today_episode_single,
                            firstEpisode.episodeCode,
                            firstEpisode.seriesItem.title
                        )
                    } else {
                        context.getString(R.string.notif_released_today_body_single, eligibleItems.first().title)
                    }
                } else {
                    val firstLabel = firstEpisode?.seriesItem?.title ?: eligibleItems.first().title
                    context.resources.getQuantityString(
                        R.plurals.notif_released_today_body_multi,
                        eligibleItems.size - 1,
                        firstLabel,
                        eligibleItems.size - 1
                    )
                }

                val launchIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                val pendingIntent = PendingIntent.getActivity(context, NOTIF_ID, launchIntent, pendingFlags)

                val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Notification.Builder(context, CHANNEL_ID)
                } else {
                    @Suppress("DEPRECATION")
                    Notification.Builder(context)
                }
                val notification = builder
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .build()

                manager.notify(NOTIF_ID, notification)
            }
        )
    }

    fun clearDedupState() {
        prefs.edit().clear().apply()
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_released_today_channel),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val PREFS_NAME = "quern_release_alerts"
        private const val KEY_LAST_NOTIFIED_DATE = "last_notified_date"
        private const val CHANNEL_ID = "quern_releases"
        private const val NOTIF_ID = 4107
    }
}
