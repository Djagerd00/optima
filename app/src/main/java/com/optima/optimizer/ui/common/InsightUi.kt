package com.optima.optimizer.ui.common

import android.content.Context
import androidx.annotation.ArrayRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.optima.optimizer.R
import com.optima.optimizer.core.SystemIntents
import com.optima.optimizer.domain.model.BatteryHealth
import com.optima.optimizer.domain.model.Insight
import com.optima.optimizer.domain.model.InsightAction
import com.optima.optimizer.domain.model.InsightType
import com.optima.optimizer.domain.model.Severity
import com.optima.optimizer.ui.components.Dot
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.PrimaryButton
import com.optima.optimizer.ui.components.SecondaryButton
import com.optima.optimizer.ui.navigation.AppNavigator
import com.optima.optimizer.ui.navigation.LocalNavigator
import com.optima.optimizer.ui.navigation.Routes
import com.optima.optimizer.ui.theme.OptimaColors
import java.util.Locale

data class InsightText(val title: String, val body: String, val steps: List<String>)

fun Severity.color(): Color = when (this) {
    Severity.CRITICAL -> OptimaColors.Danger
    Severity.WARNING -> OptimaColors.Warning
    Severity.INFO -> OptimaColors.Accent
    Severity.GOOD -> OptimaColors.Accent2
}

fun Context.batteryHealthName(health: BatteryHealth): String = getString(
    when (health) {
        BatteryHealth.GOOD -> R.string.health_good
        BatteryHealth.OVERHEAT -> R.string.health_overheat
        BatteryHealth.DEAD -> R.string.health_dead
        BatteryHealth.OVER_VOLTAGE -> R.string.health_over_voltage
        BatteryHealth.COLD -> R.string.health_cold
        BatteryHealth.FAILURE -> R.string.health_failure
        BatteryHealth.UNKNOWN -> R.string.health_unknown
    }
)

/** Builds the localized texts of an insight from its measured values. */
fun Context.insightText(insight: Insight, locale: Locale): InsightText {
    val v = insight.values
    fun n(i: Int): Long = v.getOrElse(i) { 0L }
    fun b(i: Int): String = formatBytes(n(i))
    fun t(i: Int): String = String.format(locale, "%.1f°C", n(i) / 10f)
    fun steps(@ArrayRes id: Int): List<String> = resources.getStringArray(id).toList()
    fun text(title: Int, body: String, @ArrayRes stepsId: Int) = InsightText(getString(title), body, steps(stepsId))

    return when (insight.type) {
        InsightType.STORAGE_CRITICAL -> text(R.string.ins_storage_critical_t, getString(R.string.ins_storage_critical_b, b(0), n(1)), R.array.ins_storage_steps)
        InsightType.STORAGE_LOW -> text(R.string.ins_storage_low_t, getString(R.string.ins_storage_low_b, b(0), n(1)), R.array.ins_storage_steps)
        InsightType.JUNK_FOUND -> text(R.string.ins_junk_t, getString(R.string.ins_junk_b, b(0)), R.array.ins_junk_steps)
        InsightType.DUPLICATES_FOUND -> text(R.string.ins_duplicates_t, getString(R.string.ins_duplicates_b, b(0), n(1)), R.array.ins_duplicates_steps)
        InsightType.LARGE_FILES -> text(R.string.ins_large_t, getString(R.string.ins_large_b, n(1), b(0)), R.array.ins_large_steps)
        InsightType.OLD_DOWNLOADS -> text(R.string.ins_downloads_t, getString(R.string.ins_downloads_b, n(1), b(0)), R.array.ins_downloads_steps)
        InsightType.APK_LEFTOVERS -> text(R.string.ins_apk_t, getString(R.string.ins_apk_b, n(1), b(0)), R.array.ins_apk_steps)
        InsightType.NO_RECENT_SCAN -> text(
            R.string.ins_no_scan_t,
            if (n(0) < 0) getString(R.string.ins_no_scan_never_b) else getString(R.string.ins_no_scan_b, n(0)),
            R.array.ins_no_scan_steps,
        )
        InsightType.RAM_PRESSURE -> text(R.string.ins_ram_t, getString(R.string.ins_ram_b, n(0), b(1)), R.array.ins_ram_steps)
        InsightType.THERMAL_HIGH -> text(R.string.ins_hot_t, getString(R.string.ins_hot_b, t(0)), R.array.ins_hot_steps)
        InsightType.THERMAL_WARM -> text(R.string.ins_warm_t, getString(R.string.ins_warm_b, t(0)), R.array.ins_warm_steps)
        InsightType.BATTERY_HEALTH_BAD -> text(
            R.string.ins_battery_health_t,
            getString(R.string.ins_battery_health_b, batteryHealthName(BatteryHealth.entries.getOrElse(n(0).toInt()) { BatteryHealth.UNKNOWN })),
            R.array.ins_battery_health_steps,
        )
        InsightType.BATTERY_LOW_NO_SAVER -> text(R.string.ins_battery_low_t, getString(R.string.ins_battery_low_b, n(0)), R.array.ins_battery_low_steps)
        InsightType.BATTERY_FAST_DRAIN -> text(
            R.string.ins_drain_t,
            getString(R.string.ins_drain_b, String.format(locale, "%.1f", n(0) / 10f)),
            R.array.ins_drain_steps,
        )
        InsightType.BATTERY_HOT_CHARGING -> text(R.string.ins_hot_charging_t, getString(R.string.ins_hot_charging_b, t(0)), R.array.ins_hot_charging_steps)
        InsightType.BATTERY_OFTEN_FULL -> text(R.string.ins_often_full_t, getString(R.string.ins_often_full_b, n(0), n(1)), R.array.ins_often_full_steps)
        InsightType.BATTERY_DEEP_DISCHARGE -> text(R.string.ins_deep_discharge_t, getString(R.string.ins_deep_discharge_b, n(0)), R.array.ins_deep_discharge_steps)
        InsightType.BATTERY_WEAR -> text(R.string.ins_wear_t, getString(R.string.ins_wear_b, n(0), n(1), n(2)), R.array.ins_wear_steps)
        InsightType.UNUSED_APPS -> text(R.string.ins_unused_t, getString(R.string.ins_unused_b, n(0), b(1)), R.array.ins_unused_steps)
        InsightType.PRIVACY_HIGH_RISK -> text(R.string.ins_privacy_risk_t, getString(R.string.ins_privacy_risk_b, n(0)), R.array.ins_privacy_risk_steps)
        InsightType.PRIVACY_ACCESSIBILITY -> text(R.string.ins_a11y_t, getString(R.string.ins_a11y_b, n(0)), R.array.ins_a11y_steps)
        InsightType.PRIVACY_UNUSED_SENSITIVE -> text(R.string.ins_unused_sensitive_t, getString(R.string.ins_unused_sensitive_b, n(0)), R.array.ins_unused_sensitive_steps)
        InsightType.SECURITY_NO_LOCK -> text(R.string.ins_no_lock_t, getString(R.string.ins_no_lock_b), R.array.ins_no_lock_steps)
        InsightType.SECURITY_PATCH_OLD -> text(R.string.ins_patch_t, getString(R.string.ins_patch_b, n(0)), R.array.ins_patch_steps)
        InsightType.SECURITY_USB_DEBUG -> text(R.string.ins_usb_t, getString(R.string.ins_usb_b), R.array.ins_usb_steps)
        InsightType.GRANT_USAGE_ACCESS -> text(R.string.ins_grant_usage_t, getString(R.string.ins_grant_usage_b), R.array.ins_grant_usage_steps)
        InsightType.GRANT_STORAGE -> text(R.string.ins_grant_storage_t, getString(R.string.ins_grant_storage_b), R.array.ins_grant_storage_steps)
        InsightType.ALL_GOOD -> text(R.string.ins_all_good_t, getString(R.string.ins_all_good_b, n(0)), R.array.ins_all_good_steps)
    }
}

fun actionLabelRes(action: InsightAction): Int? = when (action) {
    InsightAction.NONE -> null
    InsightAction.RUN_SCAN -> R.string.ia_run_scan
    InsightAction.OPEN_CLEANER -> R.string.ia_open_cleaner
    InsightAction.OPEN_STORAGE -> R.string.ia_open_storage
    InsightAction.OPEN_PERFORMANCE -> R.string.ia_open_performance
    InsightAction.OPEN_BATTERY -> R.string.ia_open_battery
    InsightAction.OPEN_APPS_UNUSED -> R.string.ia_open_unused
    InsightAction.OPEN_PRIVACY -> R.string.ia_open_privacy
    InsightAction.GRANT_USAGE_ACCESS -> R.string.ia_grant_usage
    InsightAction.GRANT_STORAGE -> R.string.ia_grant_storage
    InsightAction.OPEN_BATTERY_SAVER -> R.string.ia_battery_saver
    InsightAction.OPEN_BATTERY_USAGE -> R.string.ia_battery_usage
    InsightAction.OPEN_SECURITY_SETTINGS -> R.string.ia_security
    InsightAction.OPEN_DEVELOPER_SETTINGS -> R.string.ia_developer
    InsightAction.OPEN_GAME_MODE -> R.string.ia_game
}

/** Executes an insight action: opens an OPTIMA screen or the right system settings page. */
fun performInsightAction(action: InsightAction, navigator: AppNavigator, context: Context) {
    when (action) {
        InsightAction.NONE -> Unit
        InsightAction.RUN_SCAN -> navigator.openTab(Routes.cleaner(0, autoScan = true), restore = false)
        InsightAction.OPEN_CLEANER -> navigator.openTab(Routes.cleaner(0), restore = false)
        InsightAction.OPEN_STORAGE -> navigator.openTab(Routes.cleaner(1), restore = false)
        InsightAction.OPEN_PERFORMANCE -> navigator.openTab(Routes.performance(0), restore = false)
        InsightAction.OPEN_BATTERY -> navigator.openTab(Routes.performance(1), restore = false)
        InsightAction.OPEN_APPS_UNUSED -> navigator.openTab(Routes.apps(0, "unused"), restore = false)
        InsightAction.OPEN_PRIVACY -> navigator.openTab(Routes.apps(1), restore = false)
        InsightAction.GRANT_USAGE_ACCESS -> SystemIntents.open(context, SystemIntents.usageAccess())
        InsightAction.GRANT_STORAGE -> navigator.open(Routes.PERMISSIONS)
        InsightAction.OPEN_BATTERY_SAVER -> SystemIntents.open(context, SystemIntents.batterySaver(), SystemIntents.allSettings())
        InsightAction.OPEN_BATTERY_USAGE -> SystemIntents.open(context, SystemIntents.batteryUsage(), SystemIntents.batterySaver())
        InsightAction.OPEN_SECURITY_SETTINGS -> SystemIntents.open(context, SystemIntents.securitySettings(), SystemIntents.allSettings())
        InsightAction.OPEN_DEVELOPER_SETTINGS -> SystemIntents.open(context, SystemIntents.developerSettings(), SystemIntents.allSettings())
        InsightAction.OPEN_GAME_MODE -> navigator.open(Routes.GAME)
    }
}

@Composable
fun rememberInsightText(insight: Insight): InsightText {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val locale = currentLocale()
    return remember(insight, config) { context.insightText(insight, locale) }
}

/** Card with severity, explanation, step-by-step fix and a one-tap action. */
@Composable
fun InsightCard(insight: Insight, modifier: Modifier = Modifier, initiallyExpanded: Boolean = false, numbered: Int? = null) {
    val text = rememberInsightText(insight)
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    var expanded by rememberSaveable(insight.type) { mutableStateOf(initiallyExpanded) }
    OptimaCard(modifier = modifier.animateContentSize(), onClick = { expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(insight.severity.color(), 10.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                if (numbered != null) "$numbered. ${text.title}" else text.title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(text.body, style = MaterialTheme.typography.bodyMedium, color = OptimaColors.TextSecondary)
        AnimatedVisibility(visible = expanded && text.steps.isNotEmpty()) {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.insight_how_to_fix), style = MaterialTheme.typography.labelMedium, color = OptimaColors.Accent)
                text.steps.forEachIndexed { i, step ->
                    Row {
                        Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium, color = OptimaColors.Accent, modifier = Modifier.width(22.dp))
                        Text(step, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        val label = actionLabelRes(insight.action)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (label != null) {
                PrimaryButton(stringResource(label), { performInsightAction(insight.action, navigator, context) }, small = true)
            }
            if (text.steps.isNotEmpty()) {
                SecondaryButton(
                    stringResource(if (expanded) R.string.insight_hide_steps else R.string.insight_show_steps),
                    { expanded = !expanded },
                    small = true,
                )
            }
        }
    }
}
