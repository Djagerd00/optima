package com.optima.optimizer.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.optima.optimizer.domain.model.AppSettings
import com.optima.optimizer.domain.model.GameRestoreState
import com.optima.optimizer.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepositoryImpl(context: Context) : SettingsRepository {

    private val store = context.applicationContext.dataStore

    private object Keys {
        val backgroundMonitoring = booleanPreferencesKey("background_monitoring")
        val weeklyReport = booleanPreferencesKey("weekly_report")
        val overheatAlerts = booleanPreferencesKey("overheat_alerts")
        val tempThreshold = intPreferencesKey("temp_threshold")
        val largeFileMb = intPreferencesKey("large_file_mb")
        val oldDownloadsDays = intPreferencesKey("old_downloads_days")
        val useTrash = booleanPreferencesKey("use_trash")
        val designCapacity = intPreferencesKey("design_capacity")
        val gameDnd = booleanPreferencesKey("game_dnd")
        val gameMaxBrightness = booleanPreferencesKey("game_max_brightness")
        val autoClean = booleanPreferencesKey("auto_clean")
        val restoreFilter = intPreferencesKey("restore_filter")
        val restoreBrightness = intPreferencesKey("restore_brightness")
        val restoreBrightnessMode = intPreferencesKey("restore_brightness_mode")
    }

    private val safeData: Flow<Preferences> = store.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    override val settings: Flow<AppSettings> = safeData.map { p ->
        val d = AppSettings()
        AppSettings(
            backgroundMonitoring = p[Keys.backgroundMonitoring] ?: d.backgroundMonitoring,
            weeklyReport = p[Keys.weeklyReport] ?: d.weeklyReport,
            overheatAlerts = p[Keys.overheatAlerts] ?: d.overheatAlerts,
            tempAlertThresholdC = p[Keys.tempThreshold] ?: d.tempAlertThresholdC,
            largeFileThresholdMb = p[Keys.largeFileMb] ?: d.largeFileThresholdMb,
            oldDownloadsDays = p[Keys.oldDownloadsDays] ?: d.oldDownloadsDays,
            useTrash = p[Keys.useTrash] ?: d.useTrash,
            designCapacityMah = p[Keys.designCapacity] ?: d.designCapacityMah,
            gameDnd = p[Keys.gameDnd] ?: d.gameDnd,
            gameMaxBrightness = p[Keys.gameMaxBrightness] ?: d.gameMaxBrightness,
            autoClean = p[Keys.autoClean] ?: d.autoClean,
        )
    }

    override suspend fun current(): AppSettings = settings.first()

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { p ->
            val d = AppSettings()
            val current = AppSettings(
                backgroundMonitoring = p[Keys.backgroundMonitoring] ?: d.backgroundMonitoring,
                weeklyReport = p[Keys.weeklyReport] ?: d.weeklyReport,
                overheatAlerts = p[Keys.overheatAlerts] ?: d.overheatAlerts,
                tempAlertThresholdC = p[Keys.tempThreshold] ?: d.tempAlertThresholdC,
                largeFileThresholdMb = p[Keys.largeFileMb] ?: d.largeFileThresholdMb,
                oldDownloadsDays = p[Keys.oldDownloadsDays] ?: d.oldDownloadsDays,
                useTrash = p[Keys.useTrash] ?: d.useTrash,
                designCapacityMah = p[Keys.designCapacity] ?: d.designCapacityMah,
                gameDnd = p[Keys.gameDnd] ?: d.gameDnd,
                gameMaxBrightness = p[Keys.gameMaxBrightness] ?: d.gameMaxBrightness,
                autoClean = p[Keys.autoClean] ?: d.autoClean,
            )
            val n = transform(current)
            p[Keys.backgroundMonitoring] = n.backgroundMonitoring
            p[Keys.weeklyReport] = n.weeklyReport
            p[Keys.overheatAlerts] = n.overheatAlerts
            p[Keys.tempThreshold] = n.tempAlertThresholdC
            p[Keys.largeFileMb] = n.largeFileThresholdMb
            p[Keys.oldDownloadsDays] = n.oldDownloadsDays
            p[Keys.useTrash] = n.useTrash
            p[Keys.designCapacity] = n.designCapacityMah
            p[Keys.gameDnd] = n.gameDnd
            p[Keys.gameMaxBrightness] = n.gameMaxBrightness
            p[Keys.autoClean] = n.autoClean
        }
    }

    override suspend fun gameRestoreState(): GameRestoreState {
        val p = safeData.first()
        return GameRestoreState(
            interruptionFilter = p[Keys.restoreFilter] ?: -1,
            brightness = p[Keys.restoreBrightness] ?: -1,
            brightnessMode = p[Keys.restoreBrightnessMode] ?: -1,
        )
    }

    override suspend fun setGameRestoreState(state: GameRestoreState) {
        store.edit { p ->
            p[Keys.restoreFilter] = state.interruptionFilter
            p[Keys.restoreBrightness] = state.brightness
            p[Keys.restoreBrightnessMode] = state.brightnessMode
        }
    }
}
