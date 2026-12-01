package com.optima.optimizer.data.game

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.optima.optimizer.OptimaApp
import com.optima.optimizer.R
import com.optima.optimizer.core.Notifications
import com.optima.optimizer.core.Permissions
import com.optima.optimizer.domain.model.AppSettings
import com.optima.optimizer.domain.model.GameRestoreState
import com.optima.optimizer.domain.model.GameSession
import com.optima.optimizer.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Live state of the running game session, observed by the Game Mode screen. */
data class ActiveGameSession(
    val packageName: String,
    val startTime: Long,
    val currentTempC: Float?,
    val maxTempC: Float?,
    val ramAvailableFraction: Float?,
    val batteryLevel: Int,
)

object GameSessionState {
    private val _active = MutableStateFlow<ActiveGameSession?>(null)
    val active: StateFlow<ActiveGameSession?> = _active.asStateFlow()
    internal fun set(value: ActiveGameSession?) {
        _active.value = value
    }
}

/**
 * Applies and restores the Game Mode system tweaks. Only settings the user explicitly
 * allowed in system settings are touched (Do Not Disturb access, Modify system settings).
 */
class GameProfileController(private val context: Context, private val settings: SettingsRepository) {

    private val nm get() = context.getSystemService(NotificationManager::class.java)

    suspend fun apply(profile: AppSettings) {
        var restore = GameRestoreState()
        if (profile.gameDnd && Permissions.hasDndAccess(context)) {
            val manager = nm
            if (manager != null) {
                restore = restore.copy(interruptionFilter = manager.currentInterruptionFilter)
                runCatching { manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY) }
            }
        }
        if (profile.gameMaxBrightness && Permissions.canWriteSettings(context)) {
            val cr = context.contentResolver
            restore = restore.copy(
                brightness = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, -1),
                brightnessMode = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, -1),
            )
            runCatching {
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 255)
            }
        }
        settings.setGameRestoreState(restore)
    }

    suspend fun restore() {
        val state = settings.gameRestoreState()
        if (state.interruptionFilter > 0 && Permissions.hasDndAccess(context)) {
            runCatching { nm?.setInterruptionFilter(state.interruptionFilter) }
        }
        if (Permissions.canWriteSettings(context)) {
            val cr = context.contentResolver
            if (state.brightness >= 0) runCatching { Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, state.brightness) }
            if (state.brightnessMode >= 0) runCatching { Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, state.brightnessMode) }
        }
        settings.setGameRestoreState(GameRestoreState())
    }
}

/**
 * Foreground service started by the user from Game Mode. Every 5 s it reads the real
 * battery temperature, thermal status and free RAM, shows them in a notification and
 * warns when the temperature crosses the user's threshold. Ending the session restores
 * Do Not Disturb / brightness and stores the session in history.
 */
class GameMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    @Volatile private var session: ActiveGameSession? = null
    private var tempSum = 0f
    private var tempCount = 0
    private var startBattery = 0
    private var lastAlertAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSession()
                return START_NOT_STICKY
            }
            else -> {
                val pkg = intent?.getStringExtra(EXTRA_PACKAGE) ?: run {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startSession(pkg)
            }
        }
        return START_NOT_STICKY
    }

    private fun startSession(pkg: String) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, Notifications.ID_GAME_MONITOR, buildNotification(null), type)
        if (loop?.isActive == true) return
        val container = (application as OptimaApp).container
        loop = scope.launch {
            val first = container.deviceRepository.snapshot()
            startBattery = first.battery.levelPercent
            session = ActiveGameSession(pkg, System.currentTimeMillis(), first.battery.temperatureC, first.battery.temperatureC, first.memory.availableFraction, startBattery)
            GameSessionState.set(session)
            while (isActive) {
                val s = container.deviceRepository.snapshot()
                val temp = s.thermal.batteryTempC ?: s.battery.temperatureC
                if (temp != null) {
                    tempSum += temp
                    tempCount++
                }
                val current = session ?: break
                val updated = current.copy(
                    currentTempC = temp,
                    maxTempC = listOfNotNull(current.maxTempC, temp).maxOrNull(),
                    ramAvailableFraction = s.memory.availableFraction,
                    batteryLevel = s.battery.levelPercent,
                )
                session = updated
                GameSessionState.set(updated)
                Notifications.notifyIfAllowed(this@GameMonitorService, Notifications.ID_GAME_MONITOR, builder(updated))

                val settings = container.settingsRepository.current()
                val now = System.currentTimeMillis()
                if (settings.overheatAlerts && temp != null && temp >= settings.tempAlertThresholdC && now - lastAlertAt > ALERT_INTERVAL_MS) {
                    lastAlertAt = now
                    Notifications.notifyIfAllowed(
                        this@GameMonitorService, Notifications.ID_OVERHEAT,
                        Notifications.builder(this@GameMonitorService, Notifications.CHANNEL_ALERTS)
                            .setContentTitle(getString(R.string.notif_overheat_title))
                            .setContentText(getString(R.string.notif_overheat_text, temp))
                            .setPriority(NotificationCompat.PRIORITY_HIGH)
                            .setAutoCancel(true)
                            .setContentIntent(Notifications.openAppIntent(this@GameMonitorService, "game", 2)),
                    )
                }
                delay(INTERVAL_MS)
            }
        }
    }

    private fun stopSession() {
        loop?.cancel()
        val container = (application as OptimaApp).container
        val finished = session
        session = null
        GameSessionState.set(null)
        scope.launch {
            withContext(Dispatchers.IO) {
                if (finished != null) {
                    container.historyRepository.addGameSession(
                        GameSession(
                            id = 0,
                            packageName = finished.packageName,
                            startTime = finished.startTime,
                            endTime = System.currentTimeMillis(),
                            maxTempC = finished.maxTempC,
                            avgTempC = if (tempCount > 0) tempSum / tempCount else null,
                            startBattery = startBattery,
                            endBattery = finished.batteryLevel,
                        )
                    )
                }
                container.gameProfileController.restore()
            }
            ServiceCompat.stopForeground(this@GameMonitorService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        // If the system kills the service, still try to restore the user's settings.
        if (session != null) {
            val container = (application as OptimaApp).container
            runBlocking { runCatching { container.gameProfileController.restore() } }
            GameSessionState.set(null)
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(s: ActiveGameSession?) = builder(s).build()

    private fun builder(s: ActiveGameSession?): NotificationCompat.Builder {
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, GameMonitorService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = if (s == null) {
            getString(R.string.notif_game_starting)
        } else {
            getString(
                R.string.notif_game_text,
                s.currentTempC ?: 0f,
                ((s.ramAvailableFraction ?: 0f) * 100).toInt(),
                s.batteryLevel,
            )
        }
        return Notifications.builder(this, Notifications.CHANNEL_MONITOR)
            .setContentTitle(getString(R.string.notif_game_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(Notifications.openAppIntent(this, "game", 3))
            .addAction(0, getString(R.string.notif_game_stop), stopIntent)
    }

    companion object {
        private const val ACTION_STOP = "com.optima.optimizer.action.STOP_GAME"
        private const val EXTRA_PACKAGE = "package"
        private const val INTERVAL_MS = 5_000L
        private const val ALERT_INTERVAL_MS = 5 * 60_000L

        fun start(context: Context, packageName: String) {
            val intent = Intent(context, GameMonitorService::class.java).putExtra(EXTRA_PACKAGE, packageName)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, GameMonitorService::class.java).setAction(ACTION_STOP))
        }
    }
}
