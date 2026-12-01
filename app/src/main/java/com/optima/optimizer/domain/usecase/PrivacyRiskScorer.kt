package com.optima.optimizer.domain.usecase

import com.optima.optimizer.domain.model.CheckState
import com.optima.optimizer.domain.model.PermissionGroup
import com.optima.optimizer.domain.model.PrivacyReport
import com.optima.optimizer.domain.model.PrivacySummary
import com.optima.optimizer.domain.model.SpecialAccess

/**
 * Weighted risk score (0..100) per app. Weights reflect how much personal data an
 * access exposes. Confirmed special accesses weigh more than merely requested ones.
 */
object PrivacyRiskScorer {

    private val groupWeights = mapOf(
        PermissionGroup.CAMERA to 15,
        PermissionGroup.MICROPHONE to 15,
        PermissionGroup.LOCATION to 12,
        PermissionGroup.BACKGROUND_LOCATION to 12,
        PermissionGroup.CONTACTS to 10,
        PermissionGroup.SMS to 15,
        PermissionGroup.CALL_LOG to 10,
        PermissionGroup.PHONE to 5,
        PermissionGroup.BODY_SENSORS to 8,
        PermissionGroup.CALENDAR to 5,
        PermissionGroup.NEARBY_DEVICES to 3,
        PermissionGroup.MEDIA to 4,
    )

    private val activeWeights = mapOf(
        SpecialAccess.ACCESSIBILITY_SERVICE to 30,
        SpecialAccess.NOTIFICATION_LISTENER to 15,
        SpecialAccess.DEVICE_ADMIN to 20,
    )

    private val requestedWeights = mapOf(
        SpecialAccess.DISPLAY_OVER_APPS to 5,
        SpecialAccess.ALL_FILES_ACCESS to 6,
        SpecialAccess.INSTALL_UNKNOWN_APPS to 5,
        SpecialAccess.MODIFY_SYSTEM_SETTINGS to 2,
        SpecialAccess.USAGE_ACCESS to 3,
    )

    fun score(granted: Set<PermissionGroup>, active: Set<SpecialAccess>, requested: Set<SpecialAccess>): Int {
        val g = granted.sumOf { groupWeights[it] ?: 0 }
        val a = active.sumOf { activeWeights[it] ?: 0 }
        val r = (requested - active).sumOf { requestedWeights[it] ?: 0 }
        return (g + a + r).coerceIn(0, 100)
    }

    val sensitiveGroups = setOf(
        PermissionGroup.CAMERA, PermissionGroup.MICROPHONE, PermissionGroup.LOCATION,
        PermissionGroup.BACKGROUND_LOCATION, PermissionGroup.CONTACTS, PermissionGroup.SMS, PermissionGroup.CALL_LOG,
    )

    fun summarize(report: PrivacyReport, now: Long, unusedAfterMs: Long = 30L * 24 * 3_600_000): PrivacySummary {
        val unusedSensitive = report.apps.count { app ->
            !app.isSystem && app.lastUsedTime != null && now - app.lastUsedTime > unusedAfterMs &&
                app.grantedGroups.any { it in sensitiveGroups }
        }
        return PrivacySummary(
            highRiskApps = report.apps.count { !it.isSystem && it.riskLevel == com.optima.optimizer.domain.model.RiskLevel.HIGH },
            thirdPartyAccessibility = report.thirdPartyAccessibilityCount,
            failedChecks = report.checks.filter { it.state == CheckState.RISK || it.state == CheckState.WARNING },
            unusedAppsWithSensitive = unusedSensitive,
        )
    }
}
