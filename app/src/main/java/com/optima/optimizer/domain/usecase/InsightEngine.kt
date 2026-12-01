package com.optima.optimizer.domain.usecase

import com.optima.optimizer.domain.model.AssistantTopic
import com.optima.optimizer.domain.model.BatteryHealth
import com.optima.optimizer.domain.model.CheckState
import com.optima.optimizer.domain.model.DiagnosticsInput
import com.optima.optimizer.domain.model.Insight
import com.optima.optimizer.domain.model.InsightCategory
import com.optima.optimizer.domain.model.InsightType
import com.optima.optimizer.domain.model.SecurityCheckType
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.model.ThermalStatus
import kotlin.math.roundToLong

/**
 * On-device rule engine behind the "AI Assistant". It never invents numbers: every
 * insight is produced from measured diagnostics and carries those values to the UI.
 * Nothing leaves the device.
 */
class InsightEngine {

    fun build(input: DiagnosticsInput): List<Insight> {
        val out = mutableListOf<Insight>()
        val day = 24 * 3_600_000L

        input.snapshot?.let { s ->
            // Storage
            val freePct = (s.storage.freeFraction * 100).roundToLong()
            when {
                s.storage.freeFraction < 0.10f ->
                    out += Insight(InsightType.STORAGE_CRITICAL, listOf(s.storage.freeBytes, freePct), 100 + (10 - freePct).coerceAtLeast(0) * 3)
                s.storage.freeFraction < 0.20f ->
                    out += Insight(InsightType.STORAGE_LOW, listOf(s.storage.freeBytes, freePct), 60 + (20 - freePct).coerceAtLeast(0))
            }

            // Memory
            val availPct = (s.memory.availableFraction * 100).roundToLong()
            if (s.memory.isLowMemory || s.memory.availableFraction < 0.15f) {
                out += Insight(InsightType.RAM_PRESSURE, listOf(availPct, s.memory.availableBytes), 60 + (15 - availPct).coerceAtLeast(0) * 2)
            }

            // Thermal
            val temp = s.thermal.batteryTempC ?: s.battery.temperatureC
            val tenths = temp?.let { (it * 10).roundToLong() } ?: 0L
            val severeStatus = s.thermal.status.level >= ThermalStatus.MODERATE.level
            when {
                (temp != null && temp >= 42f) || severeStatus ->
                    out += Insight(InsightType.THERMAL_HIGH, listOf(tenths, s.thermal.status.level.toLong()), 100 + ((temp ?: 42f) - 42f).roundToLong().coerceAtLeast(0) * 4)
                temp != null && temp >= 38f ->
                    out += Insight(InsightType.THERMAL_WARM, listOf(tenths), 55 + ((temp - 38f) * 3).roundToLong())
            }

            // Battery
            when (s.battery.health) {
                BatteryHealth.DEAD, BatteryHealth.FAILURE, BatteryHealth.OVER_VOLTAGE, BatteryHealth.OVERHEAT ->
                    out += Insight(InsightType.BATTERY_HEALTH_BAD, listOf(s.battery.health.ordinal.toLong()), 110)
                else -> Unit
            }
            if (!s.battery.isCharging && s.battery.levelPercent <= 20 && !s.battery.isPowerSaveMode) {
                out += Insight(InsightType.BATTERY_LOW_NO_SAVER, listOf(s.battery.levelPercent.toLong()), 70 + (20 - s.battery.levelPercent))
            }
            val est = s.battery.estimatedCapacityMah
            if (est != null && input.designCapacityMah > 0) {
                val wear = ((1f - est.toFloat() / input.designCapacityMah) * 100).roundToLong()
                if (wear >= 20) out += Insight(InsightType.BATTERY_WEAR, listOf(wear, est.toLong(), input.designCapacityMah.toLong()), 60 + wear.coerceAtMost(40))
            }
        }

        // Battery history
        input.batteryStats?.takeIf { it.hasEnoughData }?.let { st ->
            st.avgDischargeRate?.let { rate ->
                if (rate >= 8f) out += Insight(InsightType.BATTERY_FAST_DRAIN, listOf((rate * 10).roundToLong()), 60 + ((rate - 8f) * 2).roundToLong().coerceAtMost(30))
            }
            st.maxChargingTempC?.let { t ->
                if (t >= 40f) out += Insight(InsightType.BATTERY_HOT_CHARGING, listOf((t * 10).roundToLong()), 62 + ((t - 40f) * 3).roundToLong())
            }
            val sessions = st.chargeSessions.size
            if (sessions >= 3 && st.chargedToFullCount * 10 >= sessions * 7) {
                out += Insight(InsightType.BATTERY_OFTEN_FULL, listOf(st.chargedToFullCount.toLong(), sessions.toLong()), 30)
            }
            if (st.deepDischargeCount >= 2) {
                out += Insight(InsightType.BATTERY_DEEP_DISCHARGE, listOf(st.deepDischargeCount.toLong()), 28 + st.deepDischargeCount)
            }
        }

        // Last scan results
        val scan = input.lastScan
        if (scan == null) {
            if (input.storageAccess != StorageAccessLevel.NONE) out += Insight(InsightType.NO_RECENT_SCAN, listOf(-1L), 35)
        } else {
            val days = (input.now - scan.timestamp) / day
            if (days >= 7) out += Insight(InsightType.NO_RECENT_SCAN, listOf(days), 30 + days.coerceAtMost(20))
            val gb = 1024L * 1024 * 1024
            if (scan.reclaimableBytes >= 500L * 1024 * 1024) {
                out += Insight(InsightType.JUNK_FOUND, listOf(scan.reclaimableBytes), 60 + (scan.reclaimableBytes / gb).coerceAtMost(30))
            }
            if (scan.duplicatesBytes >= 100L * 1024 * 1024) {
                out += Insight(InsightType.DUPLICATES_FOUND, listOf(scan.duplicatesBytes, scan.duplicateGroups.toLong()), 30 + (scan.duplicatesBytes / gb).coerceAtMost(20))
            }
            if (scan.largeFilesBytes >= gb) {
                out += Insight(InsightType.LARGE_FILES, listOf(scan.largeFilesBytes, scan.largeFilesCount.toLong()), 28 + (scan.largeFilesBytes / gb).coerceAtMost(15))
            }
            if (scan.oldDownloadsBytes >= 200L * 1024 * 1024) {
                out += Insight(InsightType.OLD_DOWNLOADS, listOf(scan.oldDownloadsBytes, scan.oldDownloadsCount.toLong()), 32)
            }
            if (scan.apkCount > 0 && scan.apkBytes >= 50L * 1024 * 1024) {
                out += Insight(InsightType.APK_LEFTOVERS, listOf(scan.apkBytes, scan.apkCount.toLong()), 31)
            }
        }

        // Apps
        input.apps?.let { a ->
            val unused = a.unusedApps
            if (unused != null && unused >= 5) out += Insight(InsightType.UNUSED_APPS, listOf(unused.toLong(), a.unusedAppsBytes ?: 0L), 35 + unused.coerceAtMost(20))
        }

        // Privacy & security
        input.privacy?.let { p ->
            if (p.thirdPartyAccessibility > 0) out += Insight(InsightType.PRIVACY_ACCESSIBILITY, listOf(p.thirdPartyAccessibility.toLong()), 66)
            if (p.highRiskApps > 0) out += Insight(InsightType.PRIVACY_HIGH_RISK, listOf(p.highRiskApps.toLong()), 58 + p.highRiskApps.coerceAtMost(10))
            if (p.unusedAppsWithSensitive > 0) out += Insight(InsightType.PRIVACY_UNUSED_SENSITIVE, listOf(p.unusedAppsWithSensitive.toLong()), 33)
            p.failedChecks.forEach { c ->
                when (c.type) {
                    SecurityCheckType.SCREEN_LOCK -> if (c.state == CheckState.RISK) out += Insight(InsightType.SECURITY_NO_LOCK, emptyList(), 120)
                    SecurityCheckType.SECURITY_PATCH -> out += Insight(InsightType.SECURITY_PATCH_OLD, listOf(c.value ?: 0L), 50 + ((c.value ?: 0L) / 30).coerceAtMost(20))
                    SecurityCheckType.USB_DEBUGGING -> out += Insight(InsightType.SECURITY_USB_DEBUG, emptyList(), 26)
                    else -> Unit
                }
            }
        }

        // Missing permissions limit the analysis: say so honestly.
        if (!input.hasUsageAccess) out += Insight(InsightType.GRANT_USAGE_ACCESS, emptyList(), 20)
        if (input.storageAccess == StorageAccessLevel.NONE) out += Insight(InsightType.GRANT_STORAGE, emptyList(), 40)

        if (out.none { it.severity.weight >= 60 }) {
            out += Insight(InsightType.ALL_GOOD, listOf((input.health?.total ?: 0).toLong()), 1)
        }
        return out.sortedByDescending { it.priority }
    }

    fun forTopic(insights: List<Insight>, topic: AssistantTopic): List<Insight> {
        val selected = when (topic) {
            AssistantTopic.STORAGE -> insights.filter {
                it.category == InsightCategory.STORAGE || it.type == InsightType.GRANT_STORAGE || it.type == InsightType.UNUSED_APPS
            }
            AssistantTopic.HEAT -> insights.filter {
                it.category == InsightCategory.THERMAL || it.type == InsightType.BATTERY_HOT_CHARGING || it.type == InsightType.RAM_PRESSURE
            }
            AssistantTopic.BATTERY -> insights.filter {
                it.category == InsightCategory.BATTERY || it.type == InsightType.THERMAL_HIGH
            }
            AssistantTopic.SLOW -> insights.filter {
                it.category == InsightCategory.PERFORMANCE || it.category == InsightCategory.THERMAL ||
                    it.type == InsightType.STORAGE_CRITICAL || it.type == InsightType.STORAGE_LOW || it.type == InsightType.UNUSED_APPS
            }
            AssistantTopic.SECURITY -> insights.filter {
                it.category == InsightCategory.PRIVACY || it.category == InsightCategory.SECURITY
            }
            AssistantTopic.PLAN -> insights.filter { it.type != InsightType.ALL_GOOD }.take(6)
        }
        return selected.sortedByDescending { it.priority }
    }

    /** Maps a free-form question (RU or EN) to a topic using keyword stems. */
    fun classify(question: String): AssistantTopic? {
        val q = question.lowercase()
        // Order matters only for ties: more specific topics come first.
        val rules = listOf(
            AssistantTopic.HEAT to listOf("грее", "горяч", "нагрев", "температур", "перегр", "heat", "hot", "warm", "temperat", "overheat"),
            AssistantTopic.BATTERY to listOf("батаре", "аккум", "заряд", "разряж", "разряд", "садит", "battery", "charg", "drain", "power"),
            AssistantTopic.SLOW to listOf("торм", "медлен", "лаг", "зависа", "оператив", "ram", "slow", "lag", "freez", "perform", "speed"),
            AssistantTopic.STORAGE to listOf("мест", "памят", "хранил", "файл", "мусор", "очист", "кэш", "storage", "space", "file", "junk", "clean", "cache", "disk"),
            AssistantTopic.SECURITY to listOf("безопас", "приват", "разреш", "камер", "микроф", "слеж", "вирус", "security", "privacy", "permission", "camera", "microphone", "tracking", "spy", "virus"),
            AssistantTopic.PLAN to listOf("план", "начать", "приоритет", "с чего", "что делать", "оптимиз", "plan", "where to start", "priorit", "optimi", "what should"),
        )
        // A stem must start a word ("hot" must not match "photo"). Most matches wins.
        return rules.map { (topic, stems) -> topic to stems.count { stem -> wordStart(stem).containsMatchIn(q) } }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }

    private val regexCache = HashMap<String, Regex>()

    private fun wordStart(stem: String): Regex =
        regexCache.getOrPut(stem) { Regex("(^|[^\\p{L}])" + Regex.escape(stem)) }
}
