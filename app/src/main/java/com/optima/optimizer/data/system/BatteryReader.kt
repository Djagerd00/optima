package com.optima.optimizer.data.system

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.optima.optimizer.domain.model.BatteryHealth
import com.optima.optimizer.domain.model.BatteryInfo
import com.optima.optimizer.domain.model.BatteryStatus
import com.optima.optimizer.domain.model.PlugType
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Reads the battery from the sticky ACTION_BATTERY_CHANGED broadcast and BatteryManager
 * properties. Vendors report current/charge counter in different units, so values are
 * normalised with plausibility checks; anything implausible is reported as unavailable.
 */
class BatteryReader(private val context: Context) {

    private val batteryManager = context.getSystemService(BatteryManager::class.java)
    private val powerManager = context.getSystemService(PowerManager::class.java)

    fun read(): BatteryInfo {
        val intent: Intent? = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (e: Exception) {
            null
        }

        val rawLevel = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val level = if (rawLevel >= 0 && scale > 0) {
            (rawLevel * 100f / scale).roundToInt()
        } else {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: 0
        }

        val status = when (intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> BatteryStatus.CHARGING
            BatteryManager.BATTERY_STATUS_DISCHARGING -> BatteryStatus.DISCHARGING
            BatteryManager.BATTERY_STATUS_FULL -> BatteryStatus.FULL
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> BatteryStatus.NOT_CHARGING
            else -> BatteryStatus.UNKNOWN
        }

        val plug = when (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) {
            0 -> PlugType.NONE
            BatteryManager.BATTERY_PLUGGED_AC -> PlugType.AC
            BatteryManager.BATTERY_PLUGGED_USB -> PlugType.USB
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> PlugType.WIRELESS
            PLUGGED_DOCK -> PlugType.DOCK
            else -> PlugType.UNKNOWN
        }

        val health = when (intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> BatteryHealth.GOOD
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> BatteryHealth.OVERHEAT
            BatteryManager.BATTERY_HEALTH_DEAD -> BatteryHealth.DEAD
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> BatteryHealth.OVER_VOLTAGE
            BatteryManager.BATTERY_HEALTH_COLD -> BatteryHealth.COLD
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> BatteryHealth.FAILURE
            else -> BatteryHealth.UNKNOWN
        }

        val temperature = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE && it in -300..900 }
            ?.let { it / 10f }

        val voltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
            ?.takeIf { it > 0 }
            ?.let { if (it < 100) it * 1000 else it } // some devices report volts
            ?.takeIf { it in 2500..5500 }

        val charging = status == BatteryStatus.CHARGING || (status == BatteryStatus.FULL && plug != PlugType.NONE)
        val currentNow = normalizeCurrent(property(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW), charging)
        val currentAvg = normalizeCurrent(property(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE), charging)
        val counter = normalizeChargeCounter(property(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER), level)
        val estimated = if (counter != null && level >= 15) {
            (counter * 100f / level).roundToInt().takeIf { it in 500..30_000 }
        } else null

        val cycles = intent?.getIntExtra(EXTRA_CYCLE_COUNT, -1)?.takeIf { it >= 0 }
        val technology = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() }
        val remaining = if (Build.VERSION.SDK_INT >= 28 && charging) {
            batteryManager?.computeChargeTimeRemaining()?.takeIf { it > 0 }
        } else null

        return BatteryInfo(
            levelPercent = level.coerceIn(0, 100),
            status = status,
            plugType = plug,
            health = health,
            temperatureC = temperature,
            voltageMv = voltage,
            currentNowMa = currentNow,
            currentAvgMa = currentAvg,
            chargeCounterMah = counter,
            estimatedCapacityMah = estimated,
            cycleCount = cycles,
            technology = technology,
            chargeTimeRemainingMs = remaining,
            isPowerSaveMode = powerManager?.isPowerSaveMode == true,
            timestamp = System.currentTimeMillis(),
        )
    }

    private fun property(id: Int): Int? = try {
        batteryManager?.getIntProperty(id)?.takeIf { it != Int.MIN_VALUE && it != 0 }
    } catch (e: Exception) {
        null
    }

    companion object {
        private const val PLUGGED_DOCK = 8 // BatteryManager.BATTERY_PLUGGED_DOCK (API 33)
        private const val EXTRA_CYCLE_COUNT = "android.os.extra.CYCLE_COUNT" // API 34

        /** µA (standard) or mA (some vendors) -> mA, signed: + into the battery. */
        fun normalizeCurrent(raw: Int?, charging: Boolean): Int? {
            if (raw == null) return null
            val ma = if (abs(raw) >= 10_000) raw / 1000 else raw
            val magnitude = abs(ma)
            if (magnitude == 0 || magnitude > 20_000) return null
            return if (charging) magnitude else -magnitude
        }

        /** µAh (standard) or mAh (some vendors) -> mAh, validated against the level. */
        fun normalizeChargeCounter(raw: Int?, level: Int): Int? {
            if (raw == null || raw <= 0 || level < 2) return null
            val fraction = level / 100f
            val fullIfMicro = raw / fraction / 1000f
            val fullIfMilli = raw / fraction
            return when {
                fullIfMicro in 500f..30_000f -> raw / 1000
                fullIfMilli in 500f..30_000f -> raw
                else -> null
            }
        }
    }
}
