package com.optima.optimizer.domain

import com.optima.optimizer.domain.TestData.DAY
import com.optima.optimizer.domain.TestData.GB
import com.optima.optimizer.domain.TestData.HOUR
import com.optima.optimizer.domain.TestData.sample
import com.optima.optimizer.domain.model.CleanupMethod
import com.optima.optimizer.domain.model.CleanupRecord
import com.optima.optimizer.domain.usecase.BatteryStatsAnalyzer
import com.optima.optimizer.domain.usecase.WeeklyReportBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryAndReportTest {
    private val q = 15 * 60_000L

    /** 4h discharging 80 -> 60, then 1h charging 60 -> 100. */
    private fun day(start: Long) = buildList {
        for (i in 0..16) add(sample(start + i * q, 80 - i * 20 / 16, charging = false))
        for (i in 1..4) add(sample(start + 16 * q + i * q, 60 + i * 10, charging = true, temp = 36f + i))
    }

    @Test
    fun dischargeRateAndChargeSession() {
        val samples = day(0)
        val stats = BatteryStatsAnalyzer().analyze(samples, 0, DAY)
        assertNotNull(stats.avgDischargeRate)
        assertEquals(5f, stats.avgDischargeRate!!, 0.01f) // 20% over 4h
        assertEquals(1, stats.chargeSessions.size)
        val session = stats.chargeSessions.single()
        assertEquals(70, session.startLevel)
        assertEquals(100, session.endLevel)
        assertEquals(1, stats.chargedToFullCount)
        assertEquals(40f, stats.maxChargingTempC!!, 0.01f)
    }

    @Test
    fun gapsSplitTimeline() {
        val samples = listOf(sample(0, 90, false), sample(5 * HOUR, 40, false), sample(5 * HOUR + q, 39, false))
        val stats = BatteryStatsAnalyzer().analyze(samples, 0, DAY)
        assertNull(stats.avgDischargeRate) // only 15 minutes of valid data
    }

    @Test
    fun deepDischargesAreCountedOncePerEvent() {
        val samples = listOf(20, 14, 12, 30, 10).mapIndexed { i, l -> sample(i * q, l, charging = l == 30) }
        assertEquals(2, BatteryStatsAnalyzer().analyze(samples, 0, DAY).deepDischargeCount)
    }

    @Test
    fun weeklyReportAggregates() {
        val start = 0L
        val end = 7 * DAY
        val samples = day(DAY).map { it.copy(storageFreeBytes = 10 * GB) } + sample(6 * DAY, 50, false, free = 12 * GB)
        val cleanups = listOf(
            CleanupRecord(1, 2 * DAY, 10, 2 * GB, CleanupMethod.DELETED, "scanner"),
            CleanupRecord(2, 8 * DAY, 1, 1 * GB, CleanupMethod.DELETED, "scanner"),
        )
        val r = WeeklyReportBuilder().build(start, end, samples, emptyList(), emptyList(), cleanups, emptyList())
        assertEquals(1, r.cleanups)
        assertEquals(2 * GB, r.freedBytes)
        assertEquals(2 * GB, r.storageFreeDelta)
        assertEquals(1, r.chargeSessions)
        assertNull(r.previousAvgTempC)
    }
}
