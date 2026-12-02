package com.optima.optimizer.data.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.text.format.Formatter
import android.widget.RemoteViews
import com.optima.optimizer.OptimaApp
import com.optima.optimizer.R
import com.optima.optimizer.core.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/** Home-screen widget: health index, free storage, battery, temperature and a Boost button. */
object OptimaWidget {

    suspend fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, OptimaWidgetProvider::class.java))
        if (ids == null || ids.isEmpty()) return
        val container = (context.applicationContext as OptimaApp).container
        val snapshot = container.deviceRepository.snapshot()
        val health = container.healthCalculator.calculate(snapshot)
        val temp = snapshot.thermal.batteryTempC ?: snapshot.battery.temperatureC

        val views = RemoteViews(context.packageName, R.layout.widget_optima).apply {
            setTextViewText(R.id.widget_score, health.total.toString())
            setTextViewText(
                R.id.widget_storage,
                context.getString(R.string.widget_storage, Formatter.formatShortFileSize(context, snapshot.storage.freeBytes)),
            )
            setTextViewText(
                R.id.widget_battery,
                context.getString(
                    R.string.widget_battery,
                    snapshot.battery.levelPercent,
                    temp?.let { String.format(Locale.getDefault(), "%.0f°C", it) } ?: "—",
                ),
            )
            setTextViewText(
                R.id.widget_ram,
                context.getString(R.string.widget_ram, (snapshot.memory.usedFraction * 100).roundToInt()),
            )
            setOnClickPendingIntent(R.id.widget_root, Notifications.openAppIntent(context, null, 20))
            setOnClickPendingIntent(R.id.widget_boost, Notifications.openAppIntent(context, "boost", 21))
        }
        manager.updateAppWidget(ids, views)
    }
}

class OptimaWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                OptimaWidget.updateAll(context.applicationContext)
            } catch (e: Exception) {
                // A widget update must never crash the app; the next update retries.
            } finally {
                pending.finish()
            }
        }
    }
}

/** Quick Settings tile that opens the one-tap Boost screen. */
class BoostTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.let { tile ->
            tile.state = Tile.STATE_INACTIVE
            tile.label = getString(R.string.tile_label)
            tile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val pending = Notifications.openAppIntent(this, "boost", 22)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(
                android.content.Intent(this, com.optima.optimizer.MainActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(Notifications.EXTRA_DESTINATION, "boost"),
            )
        }
    }
}
