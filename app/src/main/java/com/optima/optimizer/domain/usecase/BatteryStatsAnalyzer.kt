package com.optima.optimizer.domain.usecase

import com.optima.optimizer.domain.model.BatteryStats
import com.optima.optimizer.domain.model.ChargeSession
import com.optima.optimizer.domain.model.MetricSample

/**
 * Derives charging statistics from the periodic samples recorded by the background
 * worker (every ~15 min) and while the app is open. Gaps longer than [maxGapMs]
 * (phone off, Doze) split the timeline so they do not distort rates.
 */
class BatteryStatsAnalyzer(
    private val maxGapMs: Long = 45 * 60_000L,
    private val deepDischargeLevel: Int = 15,
) {

    fun analyze(samples: List<MetricSample>, periodStart: Long, periodEnd: Long): BatteryStats {
        val sorted = samples.filter { it.timestamp in periodStart..periodEnd }.sortedBy { it.timestamp }
        val sessions = chargeSessions(sorted)

        var drop = 0
        var dischargeMs = 0L
        var deep = 0
        for (i in 1 until sorted.size) {
            val a = sorted[i - 1]
            val b = sorted[i]
            val gap = b.timestamp - a.timestamp
            if (gap <= 0 || gap > maxGapMs) continue
            if (!a.isCharging && !b.isCharging && b.batteryLevel <= a.batteryLevel) {
                drop += a.batteryLevel - b.batteryLevel
                dischargeMs += gap
            }
            if (!b.isCharging && b.batteryLevel <= deepDischargeLevel && a.batteryLevel > deepDischargeLevel) deep++
        }
        val hours = dischargeMs / 3_600_000f
        val dischargeRate = if (hours >= 1f) drop / hours else null

        val speeds = sessions.filter { it.durationMs >= 15 * 60_000L && it.endLevel - it.startLevel >= 5 }.map { it.speed }
        val temps = sorted.mapNotNull { it.batteryTempC }
        val chargingTemps = sorted.filter { it.isCharging }.mapNotNull { it.batteryTempC }

        return BatteryStats(
            periodStart = periodStart,
            periodEnd = periodEnd,
            sampleCount = sorted.size,
            chargeSessions = sessions,
            avgDischargeRate = dischargeRate,
            avgChargeSpeed = if (speeds.isEmpty()) null else speeds.average().toFloat(),
            chargedToFullCount = sessions.count { it.endLevel >= 99 },
            deepDischargeCount = deep,
            maxTempC = temps.maxOrNull(),
            avgTempC = if (temps.isEmpty()) null else temps.average().toFloat(),
            maxChargingTempC = chargingTemps.maxOrNull(),
        )
    }

    fun chargeSessions(sorted: List<MetricSample>): List<ChargeSession> {
        val sessions = mutableListOf<ChargeSession>()
        var start: MetricSample? = null
        var last: MetricSample? = null
        var maxTemp: Float? = null

        fun close() {
            val s = start
            val e = last
            if (s != null && e != null && e.timestamp > s.timestamp && e.batteryLevel >= s.batteryLevel) {
                sessions += ChargeSession(s.timestamp, e.timestamp, s.batteryLevel, e.batteryLevel, maxTemp)
            }
            start = null
            last = null
            maxTemp = null
        }

        for (sample in sorted) {
            val prev = last
            if (prev != null && sample.timestamp - prev.timestamp > maxGapMs) close()
            if (sample.isCharging) {
                if (start == null) start = sample
                last = sample
                val t = sample.batteryTempC
                if (t != null) maxTemp = maxOf(maxTemp ?: t, t)
            } else if (start != null) {
                close()
            }
        }
        close()
        return sessions
    }
}
