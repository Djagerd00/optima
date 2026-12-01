package com.optima.optimizer.domain

import com.optima.optimizer.domain.model.BatteryHealth
import com.optima.optimizer.domain.model.BatteryInfo
import com.optima.optimizer.domain.model.BatteryStatus
import com.optima.optimizer.domain.model.CpuInfo
import com.optima.optimizer.domain.model.DeviceSnapshot
import com.optima.optimizer.domain.model.FileCategory
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.model.MemoryInfo
import com.optima.optimizer.domain.model.MetricSample
import com.optima.optimizer.domain.model.PlugType
import com.optima.optimizer.domain.model.StorageInfo
import com.optima.optimizer.domain.model.ThermalInfo
import com.optima.optimizer.domain.model.ThermalStatus
import com.optima.optimizer.domain.usecase.FileClassifier

object TestData {
    const val GB = 1024L * 1024 * 1024
    const val MB = 1024L * 1024
    const val HOUR = 3_600_000L
    const val DAY = 24 * HOUR

    fun snapshot(
        freeFraction: Float = 0.5f,
        ramAvailFraction: Float = 0.5f,
        lowMemory: Boolean = false,
        tempC: Float? = 30f,
        thermal: ThermalStatus = ThermalStatus.NONE,
        health: BatteryHealth = BatteryHealth.GOOD,
        level: Int = 80,
        charging: Boolean = false,
        powerSave: Boolean = false,
        chargeCounterMah: Int? = null,
        estimatedCapacityMah: Int? = null,
    ): DeviceSnapshot {
        val total = 128 * GB
        val ram = 8 * GB
        return DeviceSnapshot(
            battery = BatteryInfo(
                levelPercent = level,
                status = if (charging) BatteryStatus.CHARGING else BatteryStatus.DISCHARGING,
                plugType = if (charging) PlugType.AC else PlugType.NONE,
                health = health,
                temperatureC = tempC,
                voltageMv = 4000,
                currentNowMa = null,
                currentAvgMa = null,
                chargeCounterMah = chargeCounterMah,
                estimatedCapacityMah = estimatedCapacityMah,
                cycleCount = null,
                technology = "Li-ion",
                chargeTimeRemainingMs = null,
                isPowerSaveMode = powerSave,
                timestamp = 0,
            ),
            memory = MemoryInfo(ram, (ram * ramAvailFraction).toLong(), 200 * MB, lowMemory, null, null, null),
            cpu = CpuInfo(8, emptyList(), null, null, listOf("arm64-v8a"), null),
            thermal = ThermalInfo(thermal, null, tempC, emptyList()),
            storage = StorageInfo(total, (total * freeFraction).toLong()),
            timestamp = 0,
        )
    }

    fun file(
        path: String,
        size: Long,
        modified: Long = 1_000L,
        mime: String? = null,
    ): FileItem {
        val name = path.substringAfterLast('/')
        val folder = path.substringBeforeLast('/', "")
        return FileItem(
            id = path,
            name = name,
            path = "/storage/emulated/0/$path",
            uri = null,
            sizeBytes = size,
            lastModified = modified,
            mimeType = mime,
            category = FileClassifier.categorize(name, mime),
            relativeFolder = folder,
        )
    }

    fun sample(t: Long, level: Int, charging: Boolean, temp: Float? = 30f, free: Long = 50 * GB) = MetricSample(
        timestamp = t,
        batteryLevel = level,
        isCharging = charging,
        batteryTempC = temp,
        voltageMv = 4000,
        currentMa = null,
        ramUsedFraction = 0.5f,
        ramAvailableBytes = 4 * GB,
        storageFreeBytes = free,
        storageTotalBytes = 128 * GB,
        cpuFreqLoad = 0.3f,
        thermalStatus = 0,
        cpuTempC = null,
    )
}
