package com.optima.optimizer.domain.usecase

import com.optima.optimizer.domain.model.CleanupMethod
import com.optima.optimizer.domain.model.CleanupRecord
import com.optima.optimizer.domain.model.GameSession
import com.optima.optimizer.domain.model.MetricSample
import com.optima.optimizer.domain.model.ScanRecord
import com.optima.optimizer.domain.model.WeeklyReport

/** Aggregates one week of history into a report (compared against the previous week). */
class WeeklyReportBuilder(private val batteryAnalyzer: BatteryStatsAnalyzer = BatteryStatsAnalyzer()) {

    fun build(
        periodStart: Long,
        periodEnd: Long,
        samples: List<MetricSample>,
        previousSamples: List<MetricSample>,
        scans: List<ScanRecord>,
        cleanups: List<CleanupRecord>,
        games: List<GameSession>,
    ): WeeklyReport {
        val inPeriod = samples.filter { it.timestamp in periodStart..periodEnd }.sortedBy { it.timestamp }
        val temps = inPeriod.mapNotNull { it.batteryTempC }
        val prevTemps = previousSamples.mapNotNull { it.batteryTempC }
        val battery = batteryAnalyzer.analyze(inPeriod, periodStart, periodEnd)
        return WeeklyReport(
            periodStart = periodStart,
            periodEnd = periodEnd,
            scans = scans.count { it.timestamp in periodStart..periodEnd },
            cleanups = cleanups.count { it.timestamp in periodStart..periodEnd },
            // Trashed files still occupy space until the trash is emptied, so they are not "freed".
            freedBytes = cleanups.filter { it.timestamp in periodStart..periodEnd && it.method != CleanupMethod.TRASHED }
                .sumOf { it.freedBytes },
            avgTempC = temps.averageOrNull(),
            maxTempC = temps.maxOrNull(),
            previousAvgTempC = prevTemps.averageOrNull(),
            storageFreeStart = inPeriod.firstOrNull()?.storageFreeBytes,
            storageFreeEnd = inPeriod.lastOrNull()?.storageFreeBytes,
            avgRamUsed = inPeriod.map { it.ramUsedFraction }.averageOrNull(),
            avgDischargeRate = battery.avgDischargeRate,
            chargeSessions = battery.chargeSessions.size,
            gameSessions = games.count { it.startTime in periodStart..periodEnd },
            gameTimeMs = games.filter { it.startTime in periodStart..periodEnd }.sumOf { it.durationMs },
            sampleCount = inPeriod.size,
        )
    }

    private fun List<Float>.averageOrNull(): Float? = if (isEmpty()) null else average().toFloat()
}
