@file:OptIn(ExperimentalMaterial3Api::class)

package com.optima.optimizer.ui.apps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.optima.optimizer.R
import com.optima.optimizer.core.SystemIntents
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.AppPrivacy
import com.optima.optimizer.domain.model.AssistantTopic
import com.optima.optimizer.domain.model.CheckState
import com.optima.optimizer.domain.model.Insight
import com.optima.optimizer.domain.model.PermissionGroup
import com.optima.optimizer.domain.model.PrivacyReport
import com.optima.optimizer.domain.model.RiskLevel
import com.optima.optimizer.domain.model.SecurityCheck
import com.optima.optimizer.domain.model.SecurityCheckType
import com.optima.optimizer.domain.model.SpecialAccess
import com.optima.optimizer.ui.common.AppIcon
import com.optima.optimizer.ui.common.InsightCard
import com.optima.optimizer.ui.common.formatDate
import com.optima.optimizer.ui.components.IconBadge
import com.optima.optimizer.ui.components.ListRow
import com.optima.optimizer.ui.components.LoadingBox
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.OptimaChip
import com.optima.optimizer.ui.components.PrimaryButton
import com.optima.optimizer.ui.components.SecondaryButton
import com.optima.optimizer.ui.components.SectionTitle
import com.optima.optimizer.ui.components.SettingSwitch
import com.optima.optimizer.ui.theme.NumberStyle
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PrivacyFilter { RISKY, CAMERA, MICROPHONE, LOCATION, SPECIAL }

data class PrivacyState(
    val loading: Boolean = true,
    val report: PrivacyReport? = null,
    val filter: PrivacyFilter = PrivacyFilter.RISKY,
    val includeSystem: Boolean = false,
    val insights: List<Insight> = emptyList(),
) {
    val visibleApps: List<AppPrivacy>
        get() {
            val apps = report?.apps.orEmpty().filter { includeSystem || !it.isSystem }
            return when (filter) {
                PrivacyFilter.RISKY -> apps.filter { it.riskLevel != RiskLevel.LOW }
                PrivacyFilter.CAMERA -> apps.filter { PermissionGroup.CAMERA in it.grantedGroups }
                PrivacyFilter.MICROPHONE -> apps.filter { PermissionGroup.MICROPHONE in it.grantedGroups }
                PrivacyFilter.LOCATION -> apps.filter { PermissionGroup.LOCATION in it.grantedGroups || PermissionGroup.BACKGROUND_LOCATION in it.grantedGroups }
                PrivacyFilter.SPECIAL -> apps.filter { it.activeSpecial.isNotEmpty() || it.requestedSpecial.isNotEmpty() }
            }
        }
}

class PrivacyViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(PrivacyState(report = c.privacyRepository.lastReport.value))
    val state: StateFlow<PrivacyState> = _state.asStateFlow()

    fun analyze() {
        viewModelScope.launch {
            _state.update { it.copy(loading = it.report == null) }
            val report = c.privacyRepository.analyze()
            val all = c.insightEngine.build(c.diagnostics(null, deep = false))
            _state.update {
                it.copy(loading = false, report = report, insights = c.insightEngine.forTopic(all, AssistantTopic.SECURITY))
            }
        }
    }

    fun setFilter(f: PrivacyFilter) = _state.update { it.copy(filter = f) }
    fun setIncludeSystem(v: Boolean) = _state.update { it.copy(includeSystem = v) }
}

@Composable
fun PrivacyContent(vm: PrivacyViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selected by remember { mutableStateOf<AppPrivacy?>(null) }
    LaunchedEffect(Unit) { vm.analyze() }

    val report = state.report
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.loading || report == null) {
            item { LoadingBox(stringResource(R.string.privacy_analyzing)) }
            return@LazyColumn
        }
        item(key = "summary") { PrivacySummaryCard(report, state.includeSystem) }
        item(key = "checks_title") { SectionTitle(stringResource(R.string.privacy_security_checks)) }
        item(key = "checks") {
            OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                report.checks.forEach { CheckRow(it) }
            }
        }
        if (state.insights.isNotEmpty()) {
            item(key = "rec_title") { SectionTitle(stringResource(R.string.dashboard_recommendations)) }
            items(state.insights, key = { "ins_" + it.type.name }) { InsightCard(it) }
        }
        item(key = "apps_title") { SectionTitle(stringResource(R.string.privacy_apps_access)) }
        item(key = "filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PrivacyFilter.entries.toList()) { f ->
                    OptimaChip(
                        stringResource(
                            when (f) {
                                PrivacyFilter.RISKY -> R.string.privacy_filter_risky
                                PrivacyFilter.CAMERA -> R.string.perm_camera
                                PrivacyFilter.MICROPHONE -> R.string.perm_microphone
                                PrivacyFilter.LOCATION -> R.string.perm_location
                                PrivacyFilter.SPECIAL -> R.string.privacy_filter_special
                            }
                        ),
                        selected = state.filter == f,
                        onClick = { vm.setFilter(f) },
                    )
                }
            }
        }
        item(key = "system") {
            SettingSwitch(stringResource(R.string.privacy_include_system), state.includeSystem, vm::setIncludeSystem)
        }
        val apps = state.visibleApps
        if (apps.isEmpty()) {
            item(key = "none") {
                Text(stringResource(R.string.privacy_no_apps), style = MaterialTheme.typography.bodyMedium, color = OptimaColors.TextSecondary, modifier = Modifier.padding(8.dp))
            }
        }
        items(apps, key = { it.packageName }) { app -> PrivacyAppRow(app) { selected = app } }
        item(key = "dashboard") {
            SecondaryButton(
                stringResource(R.string.privacy_open_system),
                { SystemIntents.open(context, SystemIntents.privacySettings(), SystemIntents.securitySettings()) },
                Modifier.fillMaxWidth(), small = true, icon = OptimaIcons.Open,
            )
        }
    }

    selected?.let { PrivacyDetailSheet(it) { selected = null } }
}

@Composable
private fun PrivacySummaryCard(report: PrivacyReport, includeSystem: Boolean) {
    val apps = report.apps.filter { includeSystem || !it.isSystem }
    val high = apps.count { it.riskLevel == RiskLevel.HIGH }
    val medium = apps.count { it.riskLevel == RiskLevel.MEDIUM }
    val issues = report.checks.count { it.state == CheckState.RISK || it.state == CheckState.WARNING }
    OptimaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(OptimaIcons.Privacy, if (high > 0 || issues > 0) OptimaColors.Warning else OptimaColors.Accent2, 52.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.privacy_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.privacy_checked_apps, apps.size), style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SummaryNumber("$high", stringResource(R.string.risk_high), OptimaColors.Danger, Modifier.weight(1f))
            SummaryNumber("$medium", stringResource(R.string.risk_medium), OptimaColors.Warning, Modifier.weight(1f))
            SummaryNumber("$issues", stringResource(R.string.privacy_issues), OptimaColors.Accent, Modifier.weight(1f))
        }
        Text(stringResource(R.string.privacy_method_note), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun SummaryNumber(value: String, label: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    OptimaCard(modifier = modifier, color = OptimaColors.Background, contentPadding = PaddingValues(10.dp)) {
        Text(value, style = MaterialTheme.typography.headlineMedium.merge(NumberStyle), color = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = OptimaColors.TextSecondary, maxLines = 1)
    }
}

@Composable
private fun CheckRow(check: SecurityCheck) {
    val context = LocalContext.current
    val (title, detail) = checkTexts(check)
    val color = when (check.state) {
        CheckState.OK -> OptimaColors.Accent2
        CheckState.WARNING -> OptimaColors.Warning
        CheckState.RISK -> OptimaColors.Danger
        CheckState.UNKNOWN -> OptimaColors.TextSecondary
    }
    val icon = when (check.state) {
        CheckState.OK -> OptimaIcons.Check
        CheckState.WARNING -> OptimaIcons.Warning
        CheckState.RISK -> OptimaIcons.Error
        CheckState.UNKNOWN -> OptimaIcons.Info
    }
    ListRow(
        title = title,
        subtitle = detail,
        icon = icon,
        iconTint = color,
        onClick = if (check.state == CheckState.OK) null else ({ openCheckSettings(context, check.type) }),
    )
}

private fun openCheckSettings(context: android.content.Context, type: SecurityCheckType) {
    when (type) {
        SecurityCheckType.SCREEN_LOCK, SecurityCheckType.ENCRYPTION -> SystemIntents.open(context, SystemIntents.securitySettings(), SystemIntents.allSettings())
        SecurityCheckType.SECURITY_PATCH, SecurityCheckType.OS_VERSION -> SystemIntents.open(context, SystemIntents.deviceInfo(), SystemIntents.allSettings())
        SecurityCheckType.DEVELOPER_OPTIONS, SecurityCheckType.USB_DEBUGGING -> SystemIntents.open(context, SystemIntents.developerSettings(), SystemIntents.allSettings())
        SecurityCheckType.ACCESSIBILITY_APPS -> SystemIntents.open(context, SystemIntents.accessibilitySettings())
        SecurityCheckType.UNKNOWN_SOURCES_APPS -> SystemIntents.open(context, SystemIntents.securitySettings(), SystemIntents.allSettings())
    }
}

@Composable
private fun checkTexts(check: SecurityCheck): Pair<String, String> {
    val ok = check.state == CheckState.OK
    return when (check.type) {
        SecurityCheckType.SCREEN_LOCK -> stringResource(R.string.check_screen_lock) to
            stringResource(if (ok) R.string.check_screen_lock_ok else R.string.check_screen_lock_bad)
        SecurityCheckType.SECURITY_PATCH -> stringResource(R.string.check_patch) to
            (if (check.value != null) stringResource(R.string.check_patch_detail, check.text ?: "", check.value) else stringResource(R.string.check_unknown))
        SecurityCheckType.DEVELOPER_OPTIONS -> stringResource(R.string.check_developer) to
            stringResource(if (ok) R.string.check_off else R.string.check_developer_on)
        SecurityCheckType.USB_DEBUGGING -> stringResource(R.string.check_usb) to
            stringResource(if (ok) R.string.check_off else R.string.check_usb_on)
        SecurityCheckType.ENCRYPTION -> stringResource(R.string.check_encryption) to
            stringResource(if (ok) R.string.check_encryption_on else R.string.check_encryption_off)
        SecurityCheckType.OS_VERSION -> stringResource(R.string.check_os) to
            stringResource(R.string.check_os_detail, check.text ?: "", check.value ?: 0L)
        SecurityCheckType.ACCESSIBILITY_APPS -> stringResource(R.string.check_a11y) to
            stringResource(R.string.check_apps_count, check.value ?: 0L)
        SecurityCheckType.UNKNOWN_SOURCES_APPS -> stringResource(R.string.check_installers) to
            stringResource(R.string.check_apps_count, check.value ?: 0L)
    }
}

fun groupIcon(g: PermissionGroup): ImageVector = when (g) {
    PermissionGroup.CAMERA -> OptimaIcons.Camera
    PermissionGroup.MICROPHONE -> OptimaIcons.Mic
    PermissionGroup.LOCATION, PermissionGroup.BACKGROUND_LOCATION -> OptimaIcons.Location
    PermissionGroup.CONTACTS -> OptimaIcons.Contacts
    PermissionGroup.SMS -> OptimaIcons.Sms
    PermissionGroup.CALL_LOG, PermissionGroup.PHONE -> OptimaIcons.Call
    PermissionGroup.BODY_SENSORS -> OptimaIcons.Sensors
    PermissionGroup.CALENDAR -> OptimaIcons.Calendar
    PermissionGroup.NEARBY_DEVICES -> OptimaIcons.Nearby
    PermissionGroup.MEDIA -> OptimaIcons.Image
}

fun groupName(g: PermissionGroup): Int = when (g) {
    PermissionGroup.CAMERA -> R.string.perm_camera
    PermissionGroup.MICROPHONE -> R.string.perm_microphone
    PermissionGroup.LOCATION -> R.string.perm_location
    PermissionGroup.BACKGROUND_LOCATION -> R.string.perm_background_location
    PermissionGroup.CONTACTS -> R.string.perm_contacts
    PermissionGroup.SMS -> R.string.perm_sms
    PermissionGroup.CALL_LOG -> R.string.perm_call_log
    PermissionGroup.PHONE -> R.string.perm_phone
    PermissionGroup.BODY_SENSORS -> R.string.perm_sensors
    PermissionGroup.CALENDAR -> R.string.perm_calendar
    PermissionGroup.NEARBY_DEVICES -> R.string.perm_nearby
    PermissionGroup.MEDIA -> R.string.perm_media
}

fun specialName(s: SpecialAccess): Int = when (s) {
    SpecialAccess.ACCESSIBILITY_SERVICE -> R.string.special_accessibility
    SpecialAccess.NOTIFICATION_LISTENER -> R.string.special_notification_listener
    SpecialAccess.DEVICE_ADMIN -> R.string.special_device_admin
    SpecialAccess.DISPLAY_OVER_APPS -> R.string.special_overlay
    SpecialAccess.ALL_FILES_ACCESS -> R.string.special_all_files
    SpecialAccess.INSTALL_UNKNOWN_APPS -> R.string.special_install
    SpecialAccess.MODIFY_SYSTEM_SETTINGS -> R.string.special_write_settings
    SpecialAccess.USAGE_ACCESS -> R.string.special_usage
}

private fun riskColor(level: RiskLevel) = when (level) {
    RiskLevel.HIGH -> OptimaColors.Danger
    RiskLevel.MEDIUM -> OptimaColors.Warning
    RiskLevel.LOW -> OptimaColors.Accent2
}

@Composable
private fun PrivacyAppRow(app: AppPrivacy, onClick: () -> Unit) {
    OptimaCard(onClick = onClick, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.packageName, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    app.grantedGroups.sortedBy { it.ordinal }.take(7).forEach {
                        Icon(groupIcon(it), null, tint = OptimaColors.TextSecondary, modifier = Modifier.size(16.dp))
                    }
                    if (app.activeSpecial.isNotEmpty()) Icon(OptimaIcons.Admin, null, tint = OptimaColors.Warning, modifier = Modifier.size(16.dp))
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${app.riskScore}", style = MaterialTheme.typography.titleLarge.merge(NumberStyle), color = riskColor(app.riskLevel))
                Text(
                    stringResource(
                        when (app.riskLevel) {
                            RiskLevel.HIGH -> R.string.risk_high
                            RiskLevel.MEDIUM -> R.string.risk_medium
                            RiskLevel.LOW -> R.string.risk_low
                        }
                    ),
                    style = MaterialTheme.typography.labelSmall, color = riskColor(app.riskLevel),
                )
            }
        }
    }
}

@Composable
private fun PrivacyDetailSheet(app: AppPrivacy, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = OptimaColors.CardHigh,
    ) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.packageName, 52.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.label, style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.privacy_risk_score, app.riskScore), style = MaterialTheme.typography.bodySmall, color = riskColor(app.riskLevel))
                    app.lastUsedTime?.let {
                        Text(
                            if (it > 0) stringResource(R.string.apps_last_used, formatDate(it)) else stringResource(R.string.apps_not_used_recently),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (app.grantedGroups.isNotEmpty()) {
                SectionTitle(stringResource(R.string.privacy_granted))
                app.grantedGroups.sortedBy { it.ordinal }.forEach { g ->
                    ListRow(stringResource(groupName(g)), icon = groupIcon(g), iconTint = OptimaColors.Accent)
                }
            }
            if (app.activeSpecial.isNotEmpty()) {
                SectionTitle(stringResource(R.string.privacy_active_special))
                app.activeSpecial.forEach { s ->
                    ListRow(stringResource(specialName(s)), icon = OptimaIcons.Admin, iconTint = OptimaColors.Warning, onClick = {
                        when (s) {
                            SpecialAccess.ACCESSIBILITY_SERVICE -> SystemIntents.open(context, SystemIntents.accessibilitySettings())
                            else -> SystemIntents.open(context, SystemIntents.securitySettings(), SystemIntents.allSettings())
                        }
                    })
                }
            }
            val requestedOnly = app.requestedSpecial - app.activeSpecial
            if (requestedOnly.isNotEmpty()) {
                SectionTitle(stringResource(R.string.privacy_requested_special))
                requestedOnly.forEach { s ->
                    ListRow(stringResource(specialName(s)), subtitle = stringResource(R.string.privacy_requested_hint), icon = OptimaIcons.Layers, iconTint = OptimaColors.TextSecondary, onClick = {
                        when (s) {
                            SpecialAccess.DISPLAY_OVER_APPS -> SystemIntents.open(context, SystemIntents.overlaySettings(app.packageName), SystemIntents.appDetails(app.packageName))
                            SpecialAccess.INSTALL_UNKNOWN_APPS -> SystemIntents.open(context, SystemIntents.unknownSources(app.packageName), SystemIntents.appDetails(app.packageName))
                            SpecialAccess.USAGE_ACCESS -> SystemIntents.open(context, SystemIntents.usageAccess())
                            else -> SystemIntents.open(context, SystemIntents.appDetails(app.packageName))
                        }
                    })
                }
            }
            Spacer(Modifier.height(16.dp))
            PrimaryButton(
                stringResource(R.string.privacy_manage_permissions),
                { SystemIntents.open(context, SystemIntents.appDetails(app.packageName)) },
                Modifier.fillMaxWidth(), icon = OptimaIcons.Settings,
            )
        }
    }
}
