package com.optima.optimizer.domain.model

data class MetricSample(
    val timestamp: Long,
    val batteryLevel: Int,
    val isCharging: Boolean,
    val batteryTempC: Float?,
    val voltageMv: Int?,
    val currentMa: Int?,
    val ramUsedFraction: Float,
    val ramAvailableBytes: Long,
    val storageFreeBytes: Long,
    val storageTotalBytes: Long,
    val cpuFreqLoad: Float?,
    val thermalStatus: Int,
    val cpuTempC: Float?,
)

data class ScanRecord(
    val id: Long,
    val timestamp: Long,
    val durationMs: Long,
    val filesIndexed: Int,
    val reclaimableBytes: Long,
    val largeFilesBytes: Long,
    val duplicatesBytes: Long,
    val oldDownloadsBytes: Long,
    val tempBytes: Long,
    val healthScore: Int?,
    val accessLevel: StorageAccessLevel,
)

enum class CleanupMethod { DELETED, TRASHED, SYSTEM_DIALOG, APP_CACHE, SYSTEM_CACHE }

data class CleanupRecord(
    val id: Long,
    val timestamp: Long,
    val itemsCount: Int,
    val freedBytes: Long,
    val method: CleanupMethod,
    val source: String,
)

data class GameSession(
    val id: Long,
    val packageName: String,
    val startTime: Long,
    val endTime: Long,
    val maxTempC: Float?,
    val avgTempC: Float?,
    val startBattery: Int,
    val endBattery: Int,
) {
    val durationMs: Long get() = (endTime - startTime).coerceAtLeast(0)
}

data class ChargeSession(
    val startTime: Long,
    val endTime: Long,
    val startLevel: Int,
    val endLevel: Int,
    val maxTempC: Float?,
) {
    val durationMs: Long get() = endTime - startTime
    /** Percent per hour. */
    val speed: Float
        get() {
            val hours = durationMs / 3_600_000f
            return if (hours > 0.05f) (endLevel - startLevel) / hours else 0f
        }
}

data class BatteryStats(
    val periodStart: Long,
    val periodEnd: Long,
    val sampleCount: Int,
    val chargeSessions: List<ChargeSession>,
    /** Average discharge rate, %/hour, null if not enough data. */
    val avgDischargeRate: Float?,
    val avgChargeSpeed: Float?,
    val chargedToFullCount: Int,
    val deepDischargeCount: Int,
    val maxTempC: Float?,
    val avgTempC: Float?,
    val maxChargingTempC: Float?,
) {
    val hasEnoughData: Boolean get() = sampleCount >= 4
}

data class WeeklyReport(
    val periodStart: Long,
    val periodEnd: Long,
    val scans: Int,
    val cleanups: Int,
    val freedBytes: Long,
    val avgTempC: Float?,
    val maxTempC: Float?,
    val previousAvgTempC: Float?,
    val storageFreeStart: Long?,
    val storageFreeEnd: Long?,
    val avgRamUsed: Float?,
    val avgDischargeRate: Float?,
    val chargeSessions: Int,
    val gameSessions: Int,
    val gameTimeMs: Long,
    val sampleCount: Int,
) {
    val storageFreeDelta: Long?
        get() = if (storageFreeStart != null && storageFreeEnd != null) storageFreeEnd - storageFreeStart else null
}
