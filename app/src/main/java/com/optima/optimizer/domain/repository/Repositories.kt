package com.optima.optimizer.domain.repository

import com.optima.optimizer.domain.model.AppInfo
import com.optima.optimizer.domain.model.AppSettings
import com.optima.optimizer.domain.model.CleanupRecord
import com.optima.optimizer.domain.model.DeviceSnapshot
import com.optima.optimizer.domain.model.FileIndex
import com.optima.optimizer.domain.model.GameRestoreState
import com.optima.optimizer.domain.model.GameSession
import com.optima.optimizer.domain.model.MetricSample
import com.optima.optimizer.domain.model.PrivacyReport
import com.optima.optimizer.domain.model.ScanProgress
import com.optima.optimizer.domain.model.ScanRecord
import com.optima.optimizer.domain.model.ScanReport
import com.optima.optimizer.domain.model.StorageAccessLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface DeviceRepository {
    suspend fun snapshot(): DeviceSnapshot
    fun observe(intervalMs: Long): Flow<DeviceSnapshot>
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun current(): AppSettings
    suspend fun update(transform: (AppSettings) -> AppSettings)
    suspend fun gameRestoreState(): GameRestoreState
    suspend fun setGameRestoreState(state: GameRestoreState)
}

sealed interface ScanEvent {
    data class Progress(val progress: ScanProgress) : ScanEvent
    data class Completed(val report: ScanReport) : ScanEvent
}

interface StorageRepository {
    /** Last built file index, shared by Smart Scanner and Storage Manager. */
    val index: StateFlow<FileIndex?>
    val lastReport: StateFlow<ScanReport?>
    fun accessLevel(): StorageAccessLevel
    /** Index only (Storage Manager). Emits progress, completes with the index stored in [index]. */
    fun buildIndex(): Flow<ScanProgress>
    /** Full smart scan: index + analysis + duplicates + caches. */
    fun scan(settings: AppSettings): Flow<ScanEvent>
    /** Removes deleted files from the cached index and report. */
    fun forget(ids: Set<String>)
}

interface AppsRepository {
    suspend fun loadApps(): List<AppInfo>
    suspend fun launchableApps(): List<AppInfo>
}

interface PrivacyRepository {
    suspend fun analyze(): PrivacyReport
    val lastReport: StateFlow<PrivacyReport?>
}

interface HistoryRepository {
    fun observeScans(limit: Int = 50): Flow<List<ScanRecord>>
    fun observeCleanups(limit: Int = 50): Flow<List<CleanupRecord>>
    fun observeSamples(since: Long): Flow<List<MetricSample>>
    fun observeGameSessions(limit: Int = 20): Flow<List<GameSession>>
    suspend fun samplesBetween(from: Long, to: Long): List<MetricSample>
    suspend fun scansBetween(from: Long, to: Long): List<ScanRecord>
    suspend fun cleanupsBetween(from: Long, to: Long): List<CleanupRecord>
    suspend fun gameSessionsBetween(from: Long, to: Long): List<GameSession>
    suspend fun lastScan(): ScanRecord?
    suspend fun addSample(sample: MetricSample)
    /** Stores a sample only if the previous one is older than [minIntervalMs]. */
    suspend fun addSampleIfStale(sample: MetricSample, minIntervalMs: Long)
    suspend fun addScan(record: ScanRecord)
    suspend fun addCleanup(record: CleanupRecord)
    suspend fun addGameSession(session: GameSession)
    suspend fun prune(olderThan: Long)
    suspend fun clearAll()
}

interface GameRepository {
    fun observeFavorites(): Flow<List<String>>
    suspend fun addFavorites(packages: Collection<String>)
    suspend fun removeFavorite(packageName: String)
}
