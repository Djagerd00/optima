package com.optima.optimizer.core

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.optima.optimizer.MainActivity
import com.optima.optimizer.R

object Notifications {
    const val CHANNEL_MONITOR = "monitor"
    const val CHANNEL_ALERTS = "alerts"
    const val CHANNEL_REPORTS = "reports"

    const val ID_GAME_MONITOR = 1001
    const val ID_OVERHEAT = 1002
    const val ID_WEEKLY = 1003
    const val ID_AUTOCLEAN = 1004

    const val EXTRA_DESTINATION = "destination"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_MONITOR, context.getString(R.string.channel_monitor), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.channel_monitor_desc)
                    setShowBadge(false)
                },
                NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = context.getString(R.string.channel_alerts_desc)
                },
                NotificationChannel(CHANNEL_REPORTS, context.getString(R.string.channel_reports), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.channel_reports_desc)
                },
            )
        )
    }

    /** PendingIntent that opens the app, optionally on a specific screen route. */
    fun openAppIntent(context: Context, destination: String? = null, requestCode: Int = 0): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (destination != null) putExtra(EXTRA_DESTINATION, destination)
        }
        return PendingIntent.getActivity(
            context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun builder(context: Context, channel: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_optima)
            .setColor(0xFF35C8FF.toInt())

    /** Posts only when the user allowed notifications; never throws. */
    @SuppressLint("MissingPermission")
    fun notifyIfAllowed(context: Context, id: Int, builder: NotificationCompat.Builder) {
        if (!Permissions.hasNotificationPermission(context)) return
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        try {
            manager.notify(id, builder.build())
        } catch (e: SecurityException) {
            // Permission revoked between the check and the call.
        }
    }
}
