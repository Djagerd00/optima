package com.optima.optimizer.di

import android.content.Context
import com.optima.optimizer.core.Permissions
import com.optima.optimizer.data.apps.AppsRepositoryImpl
import com.optima.optimizer.data.apps.PrivacyRepositoryImpl
import com.optima.optimizer.data.apps.UsageStatsReader
import com.optima.optimizer.data.boost.BoostEngine
import com.optima.optimizer.data.db.OptimaDatabase
import com.optima.optimizer.data.files.CacheInspector
import com.optima.optimizer.data.files.FileDeletionService
import com.optima.optimizer.data.files.FileIndexer
import com.optima.optimizer.data.files.FingerprintReader
import com.optima.optimizer.data.files.StorageRepositoryImpl
import com.optima.optimizer.data.game.GameProfileController
import com.optima.optimizer.data.game.GameRepositoryImpl
import com.optima.optimizer.data.history.HistoryRepositoryImpl
import com.optima.optimizer.data.prefs.SettingsRepositoryImpl
import com.optima.optimizer.data.system.BatteryReader
import com.optima.optimizer.data.system.CpuReader
import com.optima.optimizer.data.system.DeviceRepositoryImpl
import com.optima.optimizer.data.system.MemoryReader
import com.optima.optimizer.data.system.StorageReader
import com.optima.optimizer.data.system.ThermalReader
import com.optima.optimizer.domain.model.AppsSummary
import com.optima.optimizer.domain.model.BatteryStats
import com.optima.optimizer.domain.model.DeviceSnapshot
import com.optima.optimizer.domain.model.DiagnosticsInput
import com.optima.optimizer.domain.model.ScanRecord
import com.optima.optimizer.domain.model.ScanSummary
import com.optima.optimizer.domain.model.WeeklyReport
import com.optima.optimizer.domain.model.toSummary
import com.optima.optimizer.domain.repository.AppsRepository
import com.optima.optimizer.domain.repository.DeviceRepository
import com.optima.optimizer.domain.repository.GameRepository
import com.optima.optimizer.domain.repository.HistoryRepository
import com.optima.optimizer.domain.repository.PrivacyRepository
import com.optima.optimizer.domain.repository.SettingsRepository
import com.optima.optimizer.domain.usecase.BatteryStatsAnalyzer
import com.optima.optimizer.domain.usecase.HealthScoreCalculator
import com.optima.optimizer.domain.usecase.InsightEngine
import com.optima.optimizer.domain.usecase.PrivacyRiskScorer
import com.optima.optimizer.domain.usecase.WeeklyReportBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manual dependency injection: one instance per process, created by [com.optima.optimizer.OptimaApp].
 * Everything is lazy so cold start only pays for what the first screen needs.
 */
class AppContainer(context: Context) {
    private val app: Context = context.applicationContext

    /** Application context, for code that needs Android services (never an Activity). */
    val appContext: Context get() = app

    fun hasUsageAccess(): Boolean = Permissions.hasUsageAccess(app)

    val database: OptimaDatabase by lazy { OptimaDatabase.create(app) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepositoryImpl(app) }
    val storageReader: StorageReader by lazy { StorageReader(app) }
    val deviceRepository: DeviceRepository by lazy {
        DeviceRepositoryImpl(BatteryReader(app), MemoryReader(app), CpuReader(), ThermalReader(app), storageReader)
    }
    val historyRepository: HistoryRepository by lazy { HistoryRepositoryImpl(database) }
    val fileIndexer: FileIndexer by lazy { FileIndexer(app) }
    val cacheInspector: CacheInspector by lazy { CacheInspector(app) }
    val storageRepository: StorageRepositoryImpl by lazy {
        StorageRepositoryImpl(app, fileIndexer, FingerprintReader(app), cacheInspector, storageReader)
    }
    val deletionService: FileDeletionService by lazy { FileDeletionService(app, fileIndexer) }
    val usageReader: UsageStatsReader by lazy { UsageStatsReader(app) }
    val appsRepository: AppsRepository by lazy { AppsRepositoryImpl(app, usageReader) }
    val privacyRepository: PrivacyRepository by lazy { PrivacyRepositoryImpl(app, usageReader) }
    val gameRepository: GameRepository by lazy { GameRepositoryImpl(database) }
    val gameProfileController: GameProfileController by lazy { GameProfileController(app, settingsRepository) }
    val boostEngine: BoostEngine by lazy {
        BoostEngine(app, storageRepository, deletionService, cacheInspector, usageReader, historyRepository)
    }

    val healthCalculator = HealthScoreCalculator()
    val insightEngine = InsightEngine()
    val batteryAnalyzer = BatteryStatsAnalyzer()
    val weeklyReportBuilder = WeeklyReportBuilder(batteryAnalyzer)

    private val _appsSummary = MutableStateFlow<AppsSummary?>(null)
    /** Last computed apps summary (shared by App Manager, Dashboard and Assistant). */
    val appsSummary: StateFlow<AppsSummary?> = _appsSummary.asStateFlow()

    fun updateAppsSummary(summary: AppsSummary) {
        _appsSummary.value = summary
    }

    suspend fun batteryStats(days: Int = 7): BatteryStats {
        val now = System.currentTimeMillis()
        val from = now - days * DAY
        return batteryAnalyzer.analyze(historyRepository.samplesBetween(from, now), from, now)
    }

    suspend fun buildWeeklyReport(now: Long): WeeklyReport {
        val from = now - 7 * DAY
        val prevFrom = from - 7 * DAY
        return weeklyReportBuilder.build(
            periodStart = from,
            periodEnd = now,
            samples = historyRepository.samplesBetween(from, now),
            previousSamples = historyRepository.samplesBetween(prevFrom, from),
            scans = historyRepository.scansBetween(from, now),
            cleanups = historyRepository.cleanupsBetween(from, now),
            games = historyRepository.gameSessionsBetween(from, now),
        )
    }

    suspend fun lastScanSummary(): ScanSummary? =
        storageRepository.lastReport.value?.toSummary() ?: historyRepository.lastScan()?.toSummary()

    /**
     * Collects everything the insight engine needs. With [deep] = true the privacy
     * analysis and the app list are refreshed (a few hundred ms on a typical phone).
     */
    suspend fun diagnostics(snapshot: DeviceSnapshot?, deep: Boolean): DiagnosticsInput {
        val now = System.currentTimeMillis()
        val settings = settingsRepository.current()
        val privacyReport = if (deep) privacyRepository.analyze() else privacyRepository.lastReport.value
        if (deep) {
            _appsSummary.value = AppsRepositoryImpl.summarize(appsRepository.loadApps(), now)
        }
        return DiagnosticsInput(
            snapshot = snapshot,
            health = snapshot?.let { healthCalculator.calculate(it) },
            lastScan = lastScanSummary(),
            batteryStats = batteryStats(),
            privacy = privacyReport?.let { PrivacyRiskScorer.summarize(it, now) },
            apps = _appsSummary.value,
            storageAccess = Permissions.storageAccessLevel(app),
            hasUsageAccess = Permissions.hasUsageAccess(app),
            designCapacityMah = settings.designCapacityMah,
            now = now,
        )
    }

    private fun ScanRecord.toSummary() = ScanSummary(
        timestamp = timestamp,
        reclaimableBytes = reclaimableBytes,
        largeFilesBytes = largeFilesBytes,
        largeFilesCount = 0,
        duplicatesBytes = duplicatesBytes,
        duplicateGroups = 0,
        oldDownloadsBytes = oldDownloadsBytes,
        oldDownloadsCount = 0,
        apkBytes = 0,
        apkCount = 0,
        tempBytes = tempBytes,
    )

    private companion object {
        const val DAY = 24 * 3_600_000L
    }
}
