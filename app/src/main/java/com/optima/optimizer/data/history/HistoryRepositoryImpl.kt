package com.optima.optimizer.data.history

import com.optima.optimizer.data.db.CleanupRecordEntity
import com.optima.optimizer.data.db.GameSessionEntity
import com.optima.optimizer.data.db.MetricSampleEntity
import com.optima.optimizer.data.db.OptimaDatabase
import com.optima.optimizer.data.db.ScanRecordEntity
import com.optima.optimizer.domain.model.CleanupMethod
import com.optima.optimizer.domain.model.CleanupRecord
import com.optima.optimizer.domain.model.GameSession
import com.optima.optimizer.domain.model.MetricSample
import com.optima.optimizer.domain.model.ScanRecord
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.repository.HistoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class HistoryRepositoryImpl(private val db: OptimaDatabase) : HistoryRepository {

    private val sampleMutex = Mutex()

    override fun observeScans(limit: Int): Flow<List<ScanRecord>> =
        db.scanDao().observe(limit).map { list -> list.map { it.toDomain() } }

    override fun observeCleanups(limit: Int): Flow<List<CleanupRecord>> =
        db.cleanupDao().observe(limit).map { list -> list.map { it.toDomain() } }

    override fun observeSamples(since: Long): Flow<List<MetricSample>> =
        db.metricsDao().observeSince(since).map { list -> list.map { it.toDomain() } }

    override fun observeGameSessions(limit: Int): Flow<List<GameSession>> =
        db.gameDao().observeSessions(limit).map { list -> list.map { it.toDomain() } }

    override suspend fun samplesBetween(from: Long, to: Long) = db.metricsDao().between(from, to).map { it.toDomain() }

    override suspend fun scansBetween(from: Long, to: Long) = db.scanDao().between(from, to).map { it.toDomain() }

    override suspend fun cleanupsBetween(from: Long, to: Long) = db.cleanupDao().between(from, to).map { it.toDomain() }

    override suspend fun gameSessionsBetween(from: Long, to: Long) = db.gameDao().sessionsBetween(from, to).map { it.toDomain() }

    override suspend fun lastScan(): ScanRecord? = db.scanDao().last()?.toDomain()

    override suspend fun addSample(sample: MetricSample) {
        db.metricsDao().insert(sample.toEntity())
    }

    override suspend fun addSampleIfStale(sample: MetricSample, minIntervalMs: Long) {
        sampleMutex.withLock {
            val last = db.metricsDao().lastTimestamp() ?: 0L
            if (sample.timestamp - last >= minIntervalMs) db.metricsDao().insert(sample.toEntity())
        }
    }

    override suspend fun addScan(record: ScanRecord) {
        db.scanDao().insert(
            ScanRecordEntity(
                timestamp = record.timestamp,
                durationMs = record.durationMs,
                filesIndexed = record.filesIndexed,
                reclaimableBytes = record.reclaimableBytes,
                largeFilesBytes = record.largeFilesBytes,
                duplicatesBytes = record.duplicatesBytes,
                oldDownloadsBytes = record.oldDownloadsBytes,
                tempBytes = record.tempBytes,
                healthScore = record.healthScore,
                accessLevel = record.accessLevel.ordinal,
            )
        )
    }

    override suspend fun addCleanup(record: CleanupRecord) {
        db.cleanupDao().insert(
            CleanupRecordEntity(
                timestamp = record.timestamp,
                itemsCount = record.itemsCount,
                freedBytes = record.freedBytes,
                method = record.method.ordinal,
                source = record.source,
            )
        )
    }

    override suspend fun addGameSession(session: GameSession) {
        db.gameDao().insertSession(
            GameSessionEntity(
                packageName = session.packageName,
                startTime = session.startTime,
                endTime = session.endTime,
                maxTempC = session.maxTempC,
                avgTempC = session.avgTempC,
                startBattery = session.startBattery,
                endBattery = session.endBattery,
            )
        )
    }

    override suspend fun prune(olderThan: Long) {
        db.metricsDao().deleteOlderThan(olderThan)
        db.scanDao().deleteOlderThan(olderThan)
        db.cleanupDao().deleteOlderThan(olderThan)
    }

    override suspend fun clearAll() {
        db.metricsDao().clear()
        db.scanDao().clear()
        db.cleanupDao().clear()
        db.gameDao().clearSessions()
    }

    private fun MetricSample.toEntity() = MetricSampleEntity(
        timestamp = timestamp,
        batteryLevel = batteryLevel,
        isCharging = isCharging,
        batteryTempC = batteryTempC,
        voltageMv = voltageMv,
        currentMa = currentMa,
        ramUsedFraction = ramUsedFraction,
        ramAvailableBytes = ramAvailableBytes,
        storageFreeBytes = storageFreeBytes,
        storageTotalBytes = storageTotalBytes,
        cpuFreqLoad = cpuFreqLoad,
        thermalStatus = thermalStatus,
        cpuTempC = cpuTempC,
    )

    private fun MetricSampleEntity.toDomain() = MetricSample(
        timestamp, batteryLevel, isCharging, batteryTempC, voltageMv, currentMa, ramUsedFraction,
        ramAvailableBytes, storageFreeBytes, storageTotalBytes, cpuFreqLoad, thermalStatus, cpuTempC,
    )

    private fun ScanRecordEntity.toDomain() = ScanRecord(
        id, timestamp, durationMs, filesIndexed, reclaimableBytes, largeFilesBytes, duplicatesBytes,
        oldDownloadsBytes, tempBytes, healthScore,
        StorageAccessLevel.entries.getOrElse(accessLevel) { StorageAccessLevel.NONE },
    )

    private fun CleanupRecordEntity.toDomain() = CleanupRecord(
        id, timestamp, itemsCount, freedBytes,
        CleanupMethod.entries.getOrElse(method) { CleanupMethod.DELETED }, source,
    )

    private fun GameSessionEntity.toDomain() = GameSession(
        id, packageName, startTime, endTime, maxTempC, avgTempC, startBattery, endBattery,
    )
}
