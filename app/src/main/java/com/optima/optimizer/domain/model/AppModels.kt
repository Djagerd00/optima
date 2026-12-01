package com.optima.optimizer.domain.model

data class AppInfo(
    val packageName: String,
    val label: String,
    val versionName: String?,
    val versionCode: Long,
    val isSystem: Boolean,
    val isUpdatedSystem: Boolean,
    val isGame: Boolean,
    val isLaunchable: Boolean,
    val firstInstallTime: Long,
    val lastUpdateTime: Long,
    val targetSdk: Int,
    /** APK (+ splits) size; always available. */
    val apkBytes: Long,
    /** From StorageStatsManager; null without Usage Access. */
    val appBytes: Long?,
    val dataBytes: Long?,
    val cacheBytes: Long?,
    /** From UsageStatsManager; null without Usage Access or if never used in the query window. */
    val lastUsedTime: Long?,
    val foregroundTimeMs: Long?,
    val installerPackage: String?,
) {
    val totalBytes: Long get() = if (appBytes != null) appBytes + (dataBytes ?: 0) + (cacheBytes ?: 0) else apkBytes
    val canUninstall: Boolean get() = !isSystem || isUpdatedSystem
}

enum class AppFilter { USER, SYSTEM, ALL }

enum class AppSort { NAME, SIZE, INSTALL_DATE, LAST_USED }

/** Groups of sensitive runtime permissions we report on. */
enum class PermissionGroup { CAMERA, MICROPHONE, LOCATION, BACKGROUND_LOCATION, CONTACTS, SMS, CALL_LOG, PHONE, BODY_SENSORS, CALENDAR, NEARBY_DEVICES, MEDIA }

/** Special access types. Some can only be detected as "requested" by a third-party app. */
enum class SpecialAccess { ACCESSIBILITY_SERVICE, NOTIFICATION_LISTENER, DEVICE_ADMIN, DISPLAY_OVER_APPS, ALL_FILES_ACCESS, INSTALL_UNKNOWN_APPS, MODIFY_SYSTEM_SETTINGS, USAGE_ACCESS }

enum class RiskLevel { LOW, MEDIUM, HIGH }

data class AppPrivacy(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    /** Runtime permissions currently GRANTED. */
    val grantedGroups: Set<PermissionGroup>,
    /** Special accesses that are confirmed ACTIVE (accessibility, notification listener, device admin). */
    val activeSpecial: Set<SpecialAccess>,
    /** Special accesses declared in the manifest (state not readable for other apps). */
    val requestedSpecial: Set<SpecialAccess>,
    val lastUsedTime: Long?,
    val riskScore: Int,
) {
    val riskLevel: RiskLevel
        get() = when {
            riskScore >= 45 -> RiskLevel.HIGH
            riskScore >= 20 -> RiskLevel.MEDIUM
            else -> RiskLevel.LOW
        }
}

enum class SecurityCheckType { SCREEN_LOCK, SECURITY_PATCH, DEVELOPER_OPTIONS, USB_DEBUGGING, ENCRYPTION, OS_VERSION, ACCESSIBILITY_APPS, UNKNOWN_SOURCES_APPS }

enum class CheckState { OK, WARNING, RISK, UNKNOWN }

data class SecurityCheck(
    val type: SecurityCheckType,
    val state: CheckState,
    /** Numeric detail: patch age in days, SDK level, number of apps, etc. */
    val value: Long? = null,
    val text: String? = null,
)

data class PrivacyReport(
    val apps: List<AppPrivacy>,
    val checks: List<SecurityCheck>,
    val timestamp: Long,
) {
    fun appsWith(group: PermissionGroup) = apps.filter { group in it.grantedGroups }
    val highRiskCount: Int get() = apps.count { it.riskLevel == RiskLevel.HIGH }
    val thirdPartyAccessibilityCount: Int
        get() = apps.count { !it.isSystem && SpecialAccess.ACCESSIBILITY_SERVICE in it.activeSpecial }
}

data class PrivacySummary(
    val highRiskApps: Int,
    val thirdPartyAccessibility: Int,
    val failedChecks: List<SecurityCheck>,
    val unusedAppsWithSensitive: Int,
)

data class AppsSummary(
    val userAppsCount: Int,
    /** Apps not used for 30+ days; null without Usage Access. */
    val unusedApps: Int?,
    val unusedAppsBytes: Long?,
)
