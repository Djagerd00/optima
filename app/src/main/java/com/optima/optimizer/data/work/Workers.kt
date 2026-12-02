package com.optima.optimizer.data.work

import android.content.Context
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.optima.optimizer.OptimaApp
import com.optima.optimizer.R
import com.optima.optimizer.core.Notifications
import com.optima.optimizer.domain.model.AppSettings
import com.optima.optimizer.domain.model.toSample
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/**
 * Records one real measurement (battery, temperature, RAM, storage, CPU frequency) every
 * ~15 minutes — the minimum period WorkManager allows. Android may defer runs in Doze;
 * the history simply has fewer points then. Also warns about overheating.
 */
class MetricsSamplerWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as OptimaApp).container
        return try {
            val snapshot = container.deviceRepository.snapshot()
            container.historyRepository.addSample(snapshot.toSample())
            container.historyRepository.prune(System.currentTimeMillis() - RETENTION_MS)
            com.optima.optimizer.data.widget.OptimaWidget.updateAll(applicationContext)

            val settings = container.settingsRepository.current()
            val temp = snapshot.thermal.batteryTempC ?: snapshot.battery.temperatureC
            if (settings.overheatAlerts && temp != null && temp >= settings.tempAlertThresholdC) {
                Notifications.notifyIfAllowed(
                    applicationContext, Notifications.ID_OVERHEAT,
                    Notifications.builder(applicationContext, Notifications.CHANNEL_ALERTS)
                        .setContentTitle(applicationContext.getString(R.string.notif_overheat_title))
                        .setContentText(applicationContext.getString(R.string.notif_overheat_text, temp))
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setAutoCancel(true)
                        .setContentIntent(Notifications.openAppIntent(applicationContext, "performance", 4)),
                )
            }
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val NAME = "optima_metrics"
        private const val RETENTION_MS = 90L * 24 * 3_600_000
    }
}

/** Builds the weekly report from history and posts a short summary notification. */
class WeeklyReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as OptimaApp).container
        if (!container.settingsRepository.current().weeklyReport) return Result.success()
        return try {
            val report = container.buildWeeklyReport(System.currentTimeMillis())
            val ctx = applicationContext
            val freed = Formatter.formatShortFileSize(ctx, report.freedBytes)
            val text = if (report.maxTempC != null) {
                ctx.getString(R.string.notif_weekly_text, freed, report.scans, report.maxTempC)
            } else {
                ctx.getString(R.string.notif_weekly_text_no_temp, freed, report.scans)
            }
            Notifications.notifyIfAllowed(
                ctx, Notifications.ID_WEEKLY,
                Notifications.builder(ctx, Notifications.CHANNEL_REPORTS)
                    .setContentTitle(ctx.getString(R.string.notif_weekly_title))
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setAutoCancel(true)
                    .setContentIntent(Notifications.openAppIntent(ctx, "history", 5)),
            )
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val NAME = "optima_weekly_report"
    }
}

/**
 * Optional weekly auto-clean (the user turns it on in Settings). Removes only data that
 * apps regenerate (temporary files, thumbnail caches, logs, empty folders) and OPTIMA's
 * own cache, and only with All files access. Never touches photos, documents or downloads.
 */
class AutoCleanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as OptimaApp).container
        if (!container.settingsRepository.current().autoClean) return Result.success()
        if (com.optima.optimizer.core.Permissions.storageAccessLevel(applicationContext) !=
            com.optima.optimizer.domain.model.StorageAccessLevel.FULL
        ) return Result.success()
        return try {
            val engine = container.boostEngine
            val plan = engine.analyze(maxIndexAgeMs = 0)
            val result = engine.clean(plan, SOURCE)
            if (result.totalFreed > 0) {
                val ctx = applicationContext
                val text = ctx.getString(
                    R.string.notif_autoclean_text,
                    Formatter.formatShortFileSize(ctx, result.totalFreed),
                    result.deletedFiles,
                )
                Notifications.notifyIfAllowed(
                    ctx, Notifications.ID_AUTOCLEAN,
                    Notifications.builder(ctx, Notifications.CHANNEL_REPORTS)
                        .setContentTitle(ctx.getString(R.string.notif_autoclean_title))
                        .setContentText(text)
                        .setAutoCancel(true)
                        .setContentIntent(Notifications.openAppIntent(ctx, "history", 6)),
                )
            }
            com.optima.optimizer.data.widget.OptimaWidget.updateAll(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val NAME = "optima_auto_clean"
        const val SOURCE = "autoclean"
    }
}

object WorkScheduler {

    /** Applies the user's settings: enqueues or cancels the periodic jobs. */
    fun apply(context: Context, settings: AppSettings) {
        val wm = WorkManager.getInstance(context)
        if (settings.backgroundMonitoring) {
            wm.enqueueUniquePeriodicWork(
                MetricsSamplerWorker.NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<MetricsSamplerWorker>(15, TimeUnit.MINUTES).build(),
            )
        } else {
            wm.cancelUniqueWork(MetricsSamplerWorker.NAME)
        }

        if (settings.autoClean) {
            wm.enqueueUniquePeriodicWork(
                AutoCleanWorker.NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<AutoCleanWorker>(7, TimeUnit.DAYS)
                    .setInitialDelay(1, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(false).build())
                    .build(),
            )
        } else {
            wm.cancelUniqueWork(AutoCleanWorker.NAME)
        }

        if (settings.weeklyReport) {
            wm.enqueueUniquePeriodicWork(
                WeeklyReportWorker.NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<WeeklyReportWorker>(7, TimeUnit.DAYS)
                    .setInitialDelay(delayToNextSundayEvening(), TimeUnit.MILLISECONDS)
                    .build(),
            )
        } else {
            wm.cancelUniqueWork(WeeklyReportWorker.NAME)
        }
    }

    private fun delayToNextSundayEvening(): Long {
        val now = LocalDateTime.now()
        var target = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).withHour(19).withMinute(0).withSecond(0).withNano(0)
        if (!target.isAfter(now)) target = target.plusWeeks(1)
        return Duration.between(now, target).toMillis()
    }
}
