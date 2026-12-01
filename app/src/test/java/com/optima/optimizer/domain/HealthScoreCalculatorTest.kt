package com.optima.optimizer.domain

import com.optima.optimizer.domain.model.BatteryHealth
import com.optima.optimizer.domain.model.HealthGrade
import com.optima.optimizer.domain.model.ThermalStatus
import com.optima.optimizer.domain.usecase.HealthScoreCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthScoreCalculatorTest {
    private val calc = HealthScoreCalculator()

    @Test
    fun healthyDeviceScoresExcellent() {
        val score = calc.calculate(TestData.snapshot())
        assertEquals(100, score.total)
        assertEquals(HealthGrade.EXCELLENT, score.grade)
    }

    @Test
    fun storageScoreIsLinearBelowQuarterFree() {
        assertEquals(100, calc.storageScore(0.30f))
        assertEquals(40, calc.storageScore(0.10f))
        assertEquals(0, calc.storageScore(0f))
    }

    @Test
    fun lowMemoryCapsMemoryScore() {
        assertEquals(100, calc.memoryScore(0.5f, lowMemory = false))
        assertEquals(30, calc.memoryScore(0.5f, lowMemory = true))
        assertEquals(0, calc.memoryScore(0.04f, lowMemory = false))
    }

    @Test
    fun thermalScoreDropsWithTemperatureAndStatus() {
        assertEquals(100, calc.thermalScore(30f, ThermalStatus.NONE))
        assertEquals(70, calc.thermalScore(40f, ThermalStatus.NONE))
        assertEquals(40, calc.thermalScore(40f, ThermalStatus.MODERATE))
        assertEquals(20, calc.thermalScore(48f, ThermalStatus.NONE))
        assertEquals(20, calc.thermalScore(36f, ThermalStatus.SEVERE))
    }

    @Test
    fun badDeviceIsPoor() {
        val s = calc.calculate(
            TestData.snapshot(freeFraction = 0.03f, ramAvailFraction = 0.06f, lowMemory = true, tempC = 47f, health = BatteryHealth.DEAD)
        )
        assertTrue("score was ${s.total}", s.total < 50)
        assertEquals(HealthGrade.POOR, s.grade)
    }
}
