package com.optima.optimizer.domain.model

/**
 * Pure-Kotlin device models. Every value here is read from a real Android API;
 * a `null` means "the device or Android version does not expose this value".
 */

enum class BatteryStatus { CHARGING, DISCHARGING, FULL, NOT_CHARGING, UNKNOWN }

enum class PlugType { NONE, AC, USB, WIRELESS, DOCK, UNKNOWN }

enum class BatteryHealth { GOOD, OVERHEAT, DEAD, OVER_VOLTAGE, COLD, FAILURE, UNKNOWN }

data class BatteryInfo(
    val levelPercent: Int,
    val status: BatteryStatus,
    val plugType: PlugType,
    val health: BatteryHealth,
    val temperatureC: Float?,
    val voltageMv: Int?,
    /** Instantaneous current in mA, positive = flowing into the battery. */
    val currentNowMa: Int?,
    val currentAvgMa: Int?,
    /** Remaining charge reported by the fuel gauge, mAh. */
    val chargeCounterMah: Int?,
    /** Estimated full capacity derived from charge counter and level, mAh. */
    val estimatedCapacityMah: Int?,
    val cycleCount: Int?,
    val technology: String?,
    val chargeTimeRemainingMs: Long?,
    val isPowerSaveMode: Boolean,
    val timestamp: Long,
) {
    val isCharging: Boolean get() = status == BatteryStatus.CHARGING || (status == BatteryStatus.FULL && plugType != PlugType.NONE)
}

data class MemoryInfo(
    val totalBytes: Long,
    val availableBytes: Long,
    val thresholdBytes: Long,
    val isLowMemory: Boolean,
    val cachedBytes: Long?,
    val swapTotalBytes: Long?,
    val swapFreeBytes: Long?,
) {
    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0)
    val usedFraction: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f
    val availableFraction: Float get() = if (totalBytes > 0) availableBytes.toFloat() / totalBytes else 0f
}

data class CpuCore(
    val index: Int,
    val online: Boolean,
    val curFreqKhz: Long?,
    val minFreqKhz: Long?,
    val maxFreqKhz: Long?,
) {
    /** Current frequency relative to the core maximum, 0..1, or null if unreadable. */
    val frequencyLoad: Float?
        get() {
            val cur = curFreqKhz ?: return null
            val max = maxFreqKhz ?: return null
            if (max <= 0) return null
            return (cur.toFloat() / max).coerceIn(0f, 1f)
        }
}

data class CpuCluster(val coreCount: Int, val maxFreqKhz: Long)

data class CpuInfo(
    val coreCount: Int,
    val cores: List<CpuCore>,
    val socName: String?,
    val hardware: String?,
    val abis: List<String>,
    val governor: String?,
) {
    val clusters: List<CpuCluster>
        get() = cores.mapNotNull { it.maxFreqKhz }
            .groupingBy { it }.eachCount()
            .map { (freq, count) -> CpuCluster(count, freq) }
            .sortedByDescending { it.maxFreqKhz }

    /** Average frequency load over cores whose frequency is readable. */
    val frequencyLoad: Float?
        get() {
            val loads = cores.filter { it.online }.mapNotNull { it.frequencyLoad }
            return if (loads.isEmpty()) null else loads.average().toFloat()
        }

    val frequenciesAvailable: Boolean get() = cores.any { it.curFreqKhz != null }
}

enum class ThermalStatus(val level: Int) {
    NONE(0), LIGHT(1), MODERATE(2), SEVERE(3), CRITICAL(4), EMERGENCY(5), SHUTDOWN(6), UNSUPPORTED(-1);

    companion object {
        fun fromLevel(level: Int): ThermalStatus = entries.firstOrNull { it.level == level } ?: UNSUPPORTED
    }
}

data class ThermalSensor(val name: String, val temperatureC: Float)

data class ThermalInfo(
    val status: ThermalStatus,
    /** PowerManager thermal headroom: 0 = cool, 1.0 = throttling threshold. Null if unsupported. */
    val headroom: Float?,
    val batteryTempC: Float?,
    val sensors: List<ThermalSensor>,
) {
    val cpuTempC: Float? get() = sensors.maxOfOrNull { it.temperatureC }
}

data class StorageInfo(
    val totalBytes: Long,
    val freeBytes: Long,
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0)
    val usedFraction: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f
    val freeFraction: Float get() = if (totalBytes > 0) freeBytes.toFloat() / totalBytes else 0f
}

data class DeviceSnapshot(
    val battery: BatteryInfo,
    val memory: MemoryInfo,
    val cpu: CpuInfo,
    val thermal: ThermalInfo,
    val storage: StorageInfo,
    val timestamp: Long,
)

enum class HealthGrade { EXCELLENT, GOOD, FAIR, POOR }

data class HealthScore(
    val total: Int,
    val storageScore: Int,
    val memoryScore: Int,
    val batteryScore: Int,
    val thermalScore: Int,
) {
    val grade: HealthGrade
        get() = when {
            total >= 85 -> HealthGrade.EXCELLENT
            total >= 70 -> HealthGrade.GOOD
            total >= 50 -> HealthGrade.FAIR
            else -> HealthGrade.POOR
        }
}
