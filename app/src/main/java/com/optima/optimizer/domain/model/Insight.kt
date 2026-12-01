package com.optima.optimizer.domain.model

enum class InsightCategory { STORAGE, PERFORMANCE, THERMAL, BATTERY, APPS, PRIVACY, SECURITY, GENERAL }

enum class Severity(val weight: Int) { CRITICAL(100), WARNING(60), INFO(25), GOOD(0) }

/** What the user can do right away; resolved to a screen or a system settings page by the UI. */
enum class InsightAction {
    NONE, RUN_SCAN, OPEN_CLEANER, OPEN_STORAGE, OPEN_PERFORMANCE, OPEN_BATTERY, OPEN_APPS_UNUSED,
    OPEN_PRIVACY, GRANT_USAGE_ACCESS, GRANT_STORAGE, OPEN_BATTERY_SAVER, OPEN_BATTERY_USAGE,
    OPEN_SECURITY_SETTINGS, OPEN_DEVELOPER_SETTINGS, OPEN_GAME_MODE,
}

/**
 * Every insight kind maps to localized title/explanation/steps in the UI layer.
 * [values] carries the real measured numbers used in the texts.
 */
enum class InsightType(val category: InsightCategory, val severity: Severity, val action: InsightAction) {
    STORAGE_CRITICAL(InsightCategory.STORAGE, Severity.CRITICAL, InsightAction.RUN_SCAN),
    STORAGE_LOW(InsightCategory.STORAGE, Severity.WARNING, InsightAction.RUN_SCAN),
    JUNK_FOUND(InsightCategory.STORAGE, Severity.WARNING, InsightAction.OPEN_CLEANER),
    DUPLICATES_FOUND(InsightCategory.STORAGE, Severity.INFO, InsightAction.OPEN_CLEANER),
    LARGE_FILES(InsightCategory.STORAGE, Severity.INFO, InsightAction.OPEN_CLEANER),
    OLD_DOWNLOADS(InsightCategory.STORAGE, Severity.INFO, InsightAction.OPEN_CLEANER),
    APK_LEFTOVERS(InsightCategory.STORAGE, Severity.INFO, InsightAction.OPEN_CLEANER),
    NO_RECENT_SCAN(InsightCategory.STORAGE, Severity.INFO, InsightAction.RUN_SCAN),
    RAM_PRESSURE(InsightCategory.PERFORMANCE, Severity.WARNING, InsightAction.OPEN_PERFORMANCE),
    THERMAL_HIGH(InsightCategory.THERMAL, Severity.CRITICAL, InsightAction.OPEN_PERFORMANCE),
    THERMAL_WARM(InsightCategory.THERMAL, Severity.WARNING, InsightAction.OPEN_PERFORMANCE),
    BATTERY_HEALTH_BAD(InsightCategory.BATTERY, Severity.CRITICAL, InsightAction.OPEN_BATTERY),
    BATTERY_LOW_NO_SAVER(InsightCategory.BATTERY, Severity.WARNING, InsightAction.OPEN_BATTERY_SAVER),
    BATTERY_FAST_DRAIN(InsightCategory.BATTERY, Severity.WARNING, InsightAction.OPEN_BATTERY_USAGE),
    BATTERY_HOT_CHARGING(InsightCategory.BATTERY, Severity.WARNING, InsightAction.OPEN_BATTERY),
    BATTERY_OFTEN_FULL(InsightCategory.BATTERY, Severity.INFO, InsightAction.OPEN_BATTERY),
    BATTERY_DEEP_DISCHARGE(InsightCategory.BATTERY, Severity.INFO, InsightAction.OPEN_BATTERY),
    BATTERY_WEAR(InsightCategory.BATTERY, Severity.WARNING, InsightAction.OPEN_BATTERY),
    UNUSED_APPS(InsightCategory.APPS, Severity.INFO, InsightAction.OPEN_APPS_UNUSED),
    PRIVACY_HIGH_RISK(InsightCategory.PRIVACY, Severity.WARNING, InsightAction.OPEN_PRIVACY),
    PRIVACY_ACCESSIBILITY(InsightCategory.PRIVACY, Severity.WARNING, InsightAction.OPEN_PRIVACY),
    PRIVACY_UNUSED_SENSITIVE(InsightCategory.PRIVACY, Severity.INFO, InsightAction.OPEN_PRIVACY),
    SECURITY_NO_LOCK(InsightCategory.SECURITY, Severity.CRITICAL, InsightAction.OPEN_SECURITY_SETTINGS),
    SECURITY_PATCH_OLD(InsightCategory.SECURITY, Severity.WARNING, InsightAction.OPEN_SECURITY_SETTINGS),
    SECURITY_USB_DEBUG(InsightCategory.SECURITY, Severity.INFO, InsightAction.OPEN_DEVELOPER_SETTINGS),
    GRANT_USAGE_ACCESS(InsightCategory.GENERAL, Severity.INFO, InsightAction.GRANT_USAGE_ACCESS),
    GRANT_STORAGE(InsightCategory.GENERAL, Severity.INFO, InsightAction.GRANT_STORAGE),
    ALL_GOOD(InsightCategory.GENERAL, Severity.GOOD, InsightAction.NONE),
}

data class Insight(
    val type: InsightType,
    /** Measured values for the localized text, e.g. bytes, percent, temperature. */
    val values: List<Long> = emptyList(),
    /** Higher = more important. */
    val priority: Int,
) {
    constructor(type: InsightType, values: List<Long>, priority: Long) : this(type, values, priority.toInt())

    val category: InsightCategory get() = type.category
    val severity: Severity get() = type.severity
    val action: InsightAction get() = type.action
}

/** Everything the rule engine looks at. Any part can be missing. */
data class DiagnosticsInput(
    val snapshot: DeviceSnapshot?,
    val health: HealthScore?,
    val lastScan: ScanSummary?,
    val batteryStats: BatteryStats?,
    val privacy: PrivacySummary?,
    val apps: AppsSummary?,
    val storageAccess: StorageAccessLevel,
    val hasUsageAccess: Boolean,
    val designCapacityMah: Int,
    val now: Long,
)

/** Topics the assistant can answer about. */
enum class AssistantTopic { STORAGE, HEAT, BATTERY, SLOW, SECURITY, PLAN }
