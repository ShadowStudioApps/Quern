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

/**
 * Posts at most one local notification per calendar day when titles in "Released Today" appear.
 * Uses only standard Android SDK APIs (no extra dependencies) and safely skips when notification
 * permission is not granted on Android 13+.
 */
class ReleaseNotifier(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun notifyIfNeeded(items: List<MediaItem>, todayIso: String = ReleaseAlertHelper.todayIsoDate()) {
        if (items.isEmpty()) return
        if (prefs.getString(KEY_LAST_NOTIFIED_DATE, null) == todayIso) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureChannel(manager)

        val title = context.getString(R.string.notif_released_today_title)
        val body = if (items.size == 1) {
            context.getString(R.string.notif_released_today_body_single, items.first().title)
        } else {
            context.getString(R.string.notif_released_today_body_multi, items.first().title, items.size - 1)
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

        runCatching {
            manager.notify(NOTIF_ID, notification)
            prefs.edit().putString(KEY_LAST_NOTIFIED_DATE, todayIso).apply()
        }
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
