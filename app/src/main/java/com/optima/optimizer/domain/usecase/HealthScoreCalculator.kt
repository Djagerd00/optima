package com.optima.optimizer.domain.usecase

import com.optima.optimizer.domain.model.BatteryHealth
import com.optima.optimizer.domain.model.DeviceSnapshot
import com.optima.optimizer.domain.model.HealthScore
import com.optima.optimizer.domain.model.ThermalStatus
import kotlin.math.roundToInt

/**
 * Transparent device health index (0..100). The formula is shown to the user in the app:
 *  - Storage (30%): 100 when >= 25% free, linear down to 0 at 0% free.
 *  - Memory (20%): 100 when >= 35% RAM available, linear down to 0 at 5%; capped at 30 if Android reports low memory.
 *  - Battery (25%): from the battery health reported by the fuel gauge.
 *  - Thermal (25%): from battery temperature and the system thermal status.
 */
class HealthScoreCalculator {

    fun calculate(snapshot: DeviceSnapshot): HealthScore {
        val storage = storageScore(snapshot.storage.freeFraction)
        val memory = memoryScore(snapshot.memory.availableFraction, snapshot.memory.isLowMemory)
        val battery = batteryScore(snapshot.battery.health)
        val thermal = thermalScore(snapshot.thermal.batteryTempC ?: snapshot.battery.temperatureC, snapshot.thermal.status)
        val total = (storage * W_STORAGE + memory * W_MEMORY + battery * W_BATTERY + thermal * W_THERMAL).roundToInt()
        return HealthScore(total.coerceIn(0, 100), storage, memory, battery, thermal)
    }

    fun storageScore(freeFraction: Float): Int =
        ((freeFraction / 0.25f).coerceIn(0f, 1f) * 100).roundToInt()

    fun memoryScore(availableFraction: Float, lowMemory: Boolean): Int {
        val base = (((availableFraction - 0.05f) / 0.30f).coerceIn(0f, 1f) * 100).roundToInt()
        return if (lowMemory) minOf(base, 30) else base
    }

    fun batteryScore(health: BatteryHealth): Int = when (health) {
        BatteryHealth.GOOD -> 100
        BatteryHealth.UNKNOWN -> 85
        BatteryHealth.OVERHEAT, BatteryHealth.COLD -> 60
        BatteryHealth.OVER_VOLTAGE -> 40
        BatteryHealth.DEAD, BatteryHealth.FAILURE -> 10
    }

    fun thermalScore(tempC: Float?, status: ThermalStatus): Int {
        var score = when {
            tempC == null -> 85f
            tempC <= 35f -> 100f
            tempC <= 45f -> 100f - (tempC - 35f) * 6f // 35°C -> 100, 45°C -> 40
            else -> 20f
        }
        score = when (status) {
            ThermalStatus.LIGHT -> score - 10f
            ThermalStatus.MODERATE -> score - 30f
            ThermalStatus.SEVERE, ThermalStatus.CRITICAL, ThermalStatus.EMERGENCY, ThermalStatus.SHUTDOWN -> minOf(score, 20f)
            else -> score
        }
        return score.roundToInt().coerceIn(0, 100)
    }

    companion object {
        const val W_STORAGE = 0.30f
        const val W_MEMORY = 0.20f
        const val W_BATTERY = 0.25f
        const val W_THERMAL = 0.25f
    }
}
