package com.optima.optimizer.domain

import com.optima.optimizer.domain.TestData.DAY
import com.optima.optimizer.domain.TestData.GB
import com.optima.optimizer.domain.model.AssistantTopic
import com.optima.optimizer.domain.model.CheckState
import com.optima.optimizer.domain.model.DiagnosticsInput
import com.optima.optimizer.domain.model.InsightType
import com.optima.optimizer.domain.model.PrivacySummary
import com.optima.optimizer.domain.model.ScanSummary
import com.optima.optimizer.domain.model.SecurityCheck
import com.optima.optimizer.domain.model.SecurityCheckType
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.usecase.HealthScoreCalculator
import com.optima.optimizer.domain.usecase.InsightEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightEngineTest {
    private val engine = InsightEngine()

    private fun input(
        snapshot: com.optima.optimizer.domain.model.DeviceSnapshot = TestData.snapshot(),
        scan: ScanSummary? = ScanSummary(9 * DAY, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        privacy: PrivacySummary? = null,
        usage: Boolean = true,
        access: StorageAccessLevel = StorageAccessLevel.FULL,
        design: Int = 0,
    ) = DiagnosticsInput(snapshot, HealthScoreCalculator().calculate(snapshot), scan, null, privacy, null, access, usage, design, 10 * DAY)

    @Test
    fun healthyPhoneGetsAllGood() {
        val result = engine.build(input())
        assertEquals(listOf(InsightType.ALL_GOOD), result.map { it.type })
    }

    @Test
    fun criticalStorageAndHeatComeFirst() {
        val snap = TestData.snapshot(freeFraction = 0.05f, tempC = 44f)
        val types = engine.build(input(snapshot = snap)).map { it.type }
        assertEquals(InsightType.STORAGE_CRITICAL, types[0])
        assertTrue(InsightType.THERMAL_HIGH in types)
        assertTrue(InsightType.ALL_GOOD !in types)
    }

    @Test
    fun scanFindingsProduceInsightsWithRealValues() {
        val scan = ScanSummary(9 * DAY, 3 * GB, 2 * GB, 4, 600 * 1024 * 1024L, 7, 300 * 1024 * 1024L, 12, 80 * 1024 * 1024L, 2, 0)
        val result = engine.build(input(scan = scan))
        val junk = result.first { it.type == InsightType.JUNK_FOUND }
        assertEquals(3 * GB, junk.values[0])
        assertTrue(result.any { it.type == InsightType.DUPLICATES_FOUND && it.values[1] == 7L })
        assertTrue(result.any { it.type == InsightType.APK_LEFTOVERS })
    }

    @Test
    fun securityChecksAndMissingPermissions() {
        val privacy = PrivacySummary(2, 1, listOf(SecurityCheck(SecurityCheckType.SCREEN_LOCK, CheckState.RISK)), 0)
        val result = engine.build(input(privacy = privacy, usage = false, access = StorageAccessLevel.NONE, scan = null))
        val types = result.map { it.type }
        assertEquals(InsightType.SECURITY_NO_LOCK, types[0])
        assertTrue(InsightType.PRIVACY_ACCESSIBILITY in types)
        assertTrue(InsightType.GRANT_USAGE_ACCESS in types)
        assertTrue(InsightType.GRANT_STORAGE in types)
    }

    @Test
    fun batteryWearNeedsDesignCapacity() {
        val snap = TestData.snapshot(estimatedCapacityMah = 3000)
        assertTrue(engine.build(input(snapshot = snap)).none { it.type == InsightType.BATTERY_WEAR })
        val wear = engine.build(input(snapshot = snap, design = 4500)).first { it.type == InsightType.BATTERY_WEAR }
        assertEquals(33L, wear.values[0])
    }

    @Test
    fun classifyUnderstandsRussianAndEnglish() {
        assertEquals(AssistantTopic.HEAT, engine.classify("Почему телефон так греется?"))
        assertEquals(AssistantTopic.BATTERY, engine.classify("Батарея быстро разряжается"))
        assertEquals(AssistantTopic.STORAGE, engine.classify("Как освободить место?"))
        assertEquals(AssistantTopic.SLOW, engine.classify("телефон тормозит"))
        assertEquals(AssistantTopic.SECURITY, engine.classify("Какие приложения имеют доступ к камере?"))
        assertEquals(AssistantTopic.PLAN, engine.classify("С чего начать оптимизацию?"))
        assertEquals(AssistantTopic.STORAGE, engine.classify("my photos take too much space"))
        assertEquals(AssistantTopic.BATTERY, engine.classify("battery drains fast"))
        assertEquals(null, engine.classify("hello"))
    }

    @Test
    fun topicFilteringKeepsRelevantInsights() {
        val snap = TestData.snapshot(freeFraction = 0.05f, tempC = 44f, ramAvailFraction = 0.08f)
        val all = engine.build(input(snapshot = snap))
        val heat = engine.forTopic(all, AssistantTopic.HEAT).map { it.type }
        assertTrue(InsightType.THERMAL_HIGH in heat)
        assertTrue(InsightType.STORAGE_CRITICAL !in heat)
        val slow = engine.forTopic(all, AssistantTopic.SLOW).map { it.type }
        assertTrue(InsightType.RAM_PRESSURE in slow && InsightType.STORAGE_CRITICAL in slow)
    }
}
