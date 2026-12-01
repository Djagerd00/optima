package com.optima.optimizer.domain.model

/** Converts a live snapshot into a history sample. */
fun DeviceSnapshot.toSample(): MetricSample = MetricSample(
    timestamp = timestamp,
    batteryLevel = battery.levelPercent,
    isCharging = battery.isCharging,
    batteryTempC = thermal.batteryTempC ?: battery.temperatureC,
    voltageMv = battery.voltageMv,
    currentMa = battery.currentNowMa,
    ramUsedFraction = memory.usedFraction,
    ramAvailableBytes = memory.availableBytes,
    storageFreeBytes = storage.freeBytes,
    storageTotalBytes = storage.totalBytes,
    cpuFreqLoad = cpu.frequencyLoad,
    thermalStatus = thermal.status.level,
    cpuTempC = thermal.cpuTempC,
)
