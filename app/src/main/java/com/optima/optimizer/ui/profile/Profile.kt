package com.optima.optimizer.ui.profile

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.optima.optimizer.BuildConfig
import com.optima.optimizer.R
import com.optima.optimizer.core.Permissions
import com.optima.optimizer.core.SystemIntents
import com.optima.optimizer.domain.model.AppSettings
import com.optima.optimizer.domain.model.DeviceSnapshot
import com.optima.optimizer.ui.common.bytes
import com.optima.optimizer.ui.common.container
import com.optima.optimizer.ui.components.ConfirmDialog
import com.optima.optimizer.ui.components.DetailScaffold
import com.optima.optimizer.ui.components.IconBadge
import com.optima.optimizer.ui.components.ListRow
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.OptimaChip
import com.optima.optimizer.ui.components.PrimaryButton
import com.optima.optimizer.ui.components.ScreenHeader
import com.optima.optimizer.ui.components.SecondaryButton
import com.optima.optimizer.ui.components.SectionTitle
import com.optima.optimizer.ui.components.SettingSwitch
import com.optima.optimizer.ui.components.StatRow
import com.optima.optimizer.ui.navigation.LocalNavigator
import com.optima.optimizer.ui.navigation.Routes
import com.optima.optimizer.ui.performance.DesignCapacityDialog
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val snapshot by produceState<DeviceSnapshot?>(initialValue = null) {
        value = context.container().deviceRepository.snapshot()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenHeader(stringResource(R.string.profile_title), subtitle = stringResource(R.string.profile_subtitle)) }
        item {
            OptimaCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(OptimaIcons.Phone, OptimaColors.Accent, 52.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}", style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.profile_android, Build.VERSION.RELEASE, Build.VERSION.SDK_INT), style = MaterialTheme.typography.bodySmall)
                    }
                }
                snapshot?.let { s ->
                    Spacer(Modifier.height(10.dp))
                    StatRow(stringResource(R.string.ram_total), bytes(s.memory.totalBytes))
                    StatRow(stringResource(R.string.metric_storage), bytes(s.storage.totalBytes))
                    StatRow(stringResource(R.string.cpu_soc), s.cpu.socName ?: s.cpu.hardware ?: "—")
                    StatRow(stringResource(R.string.cpu_cores), "${s.cpu.coreCount}")
                }
            }
        }
        item { SectionTitle(stringResource(R.string.profile_tools)) }
        item {
            OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                ListRow(stringResource(R.string.boost_title), subtitle = stringResource(R.string.profile_boost_desc), icon = OptimaIcons.Bolt, iconTint = OptimaColors.Accent2, onClick = { navigator.open(Routes.BOOST) })
                ListRow(stringResource(R.string.history_title), subtitle = stringResource(R.string.profile_history_desc), icon = OptimaIcons.History, onClick = { navigator.open(Routes.HISTORY) })
                ListRow(stringResource(R.string.game_title), subtitle = stringResource(R.string.profile_game_desc), icon = OptimaIcons.Game, iconTint = OptimaColors.Violet, onClick = { navigator.open(Routes.GAME) })
                ListRow(stringResource(R.string.assistant_title), subtitle = stringResource(R.string.profile_assistant_desc), icon = OptimaIcons.Assistant, iconTint = OptimaColors.Accent2, onClick = { navigator.open(Routes.ASSISTANT) })
                ListRow(stringResource(R.string.privacy_title), subtitle = stringResource(R.string.profile_privacy_desc), icon = OptimaIcons.Privacy, onClick = { navigator.openTab(Routes.apps(1), restore = false) })
                ListRow(stringResource(R.string.tab_battery), subtitle = stringResource(R.string.profile_battery_desc), icon = OptimaIcons.Battery, iconTint = OptimaColors.Accent2, onClick = { navigator.openTab(Routes.performance(1), restore = false) })
            }
        }
        item { SectionTitle(stringResource(R.string.profile_app)) }
        item {
            OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                ListRow(stringResource(R.string.settings_title), icon = OptimaIcons.Settings, onClick = { navigator.open(Routes.SETTINGS) })
                ListRow(stringResource(R.string.permissions_title), icon = OptimaIcons.Lock, onClick = { navigator.open(Routes.PERMISSIONS) })
                ListRow(stringResource(R.string.about_title), icon = OptimaIcons.Info, onClick = { navigator.open(Routes.ABOUT) })
            }
        }
        item {
            Text(
                stringResource(R.string.profile_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(8.dp),
            )
        }
    }
}

@Composable
fun SettingsScreen() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val container = remember { context.container() }
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val scope = rememberCoroutineScope()
    var showClear by remember { mutableStateOf(false) }
    var showCapacity by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf(AppCompatDelegate.getApplicationLocales().toLanguageTags()) }
    var notificationsAllowed by remember { mutableStateOf(Permissions.hasNotificationPermission(context)) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsAllowed = Permissions.hasNotificationPermission(context)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notificationsAllowed = Permissions.hasNotificationPermission(context) }

    fun update(transform: (AppSettings) -> AppSettings) {
        scope.launch { container.settingsRepository.update(transform) }
    }

    DetailScaffold(title = stringResource(R.string.settings_title), onBack = navigator::back) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { SectionTitle(stringResource(R.string.settings_language)) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("" to R.string.lang_system, "ru" to R.string.lang_ru, "en" to R.string.lang_en).forEach { (tag, label) ->
                        OptimaChip(stringResource(label), language.substringBefore('-') == tag, {
                            language = tag
                            AppCompatDelegate.setApplicationLocales(
                                if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
                            )
                        })
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.settings_monitoring)) }
            item {
                OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                    SettingSwitch(
                        stringResource(R.string.settings_background), settings.backgroundMonitoring, { v -> update { it.copy(backgroundMonitoring = v) } },
                        subtitle = stringResource(R.string.settings_background_desc), icon = OptimaIcons.Insights,
                    )
                    SettingSwitch(
                        stringResource(R.string.settings_overheat), settings.overheatAlerts, { v -> update { it.copy(overheatAlerts = v) } },
                        subtitle = stringResource(R.string.settings_overheat_desc, settings.tempAlertThresholdC), icon = OptimaIcons.Temperature,
                    )
                    ChipChoice(listOf(40, 42, 45), settings.tempAlertThresholdC, { "$it°C" }) { v -> update { it.copy(tempAlertThresholdC = v) } }
                    SettingSwitch(
                        stringResource(R.string.settings_weekly), settings.weeklyReport, { v -> update { it.copy(weeklyReport = v) } },
                        subtitle = stringResource(R.string.settings_weekly_desc), icon = OptimaIcons.History,
                    )
                    if (!notificationsAllowed) {
                        SecondaryButton(
                            stringResource(R.string.settings_allow_notifications),
                            {
                                if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else SystemIntents.open(context, SystemIntents.appNotificationSettings(context))
                            },
                            Modifier.fillMaxWidth().padding(vertical = 6.dp), small = true,
                        )
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.settings_cleaning)) }
            item {
                OptimaCard {
                    Text(stringResource(R.string.settings_large_threshold), style = MaterialTheme.typography.titleMedium)
                    ChipChoice(listOf(50, 100, 250, 500), settings.largeFileThresholdMb, { "$it MB" }) { v -> update { it.copy(largeFileThresholdMb = v) } }
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.settings_old_downloads), style = MaterialTheme.typography.titleMedium)
                    ChipChoice(listOf(30, 60, 90), settings.oldDownloadsDays, { context.getString(R.string.days_value, it) }) { v -> update { it.copy(oldDownloadsDays = v) } }
                    Spacer(Modifier.height(6.dp))
                    val fullAccess = Permissions.hasAllFilesAccess(context)
                    SettingSwitch(
                        stringResource(R.string.settings_autoclean), settings.autoClean && fullAccess,
                        { v ->
                            if (fullAccess) update { it.copy(autoClean = v) }
                            else navigator.open(Routes.PERMISSIONS)
                        },
                        subtitle = stringResource(if (fullAccess) R.string.settings_autoclean_desc else R.string.settings_autoclean_needs_full),
                        icon = OptimaIcons.DeleteSweep,
                    )
                    SettingSwitch(
                        stringResource(R.string.settings_trash), settings.useTrash && Build.VERSION.SDK_INT >= 30, { v -> update { it.copy(useTrash = v) } },
                        subtitle = stringResource(if (Build.VERSION.SDK_INT >= 30) R.string.settings_trash_desc else R.string.settings_trash_unavailable),
                        icon = OptimaIcons.Delete, enabled = Build.VERSION.SDK_INT >= 30,
                    )
                }
            }

            item { SectionTitle(stringResource(R.string.tab_battery)) }
            item {
                OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                    ListRow(
                        stringResource(R.string.battery_design_capacity),
                        subtitle = if (settings.designCapacityMah > 0) stringResource(R.string.value_mah, settings.designCapacityMah) else stringResource(R.string.settings_not_set),
                        icon = OptimaIcons.Battery,
                        onClick = { showCapacity = true },
                    )
                }
            }

            item { SectionTitle(stringResource(R.string.settings_data)) }
            item {
                OptimaCard {
                    Text(stringResource(R.string.settings_data_desc), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(10.dp))
                    SecondaryButton(stringResource(R.string.settings_clear_history), { showClear = true }, Modifier.fillMaxWidth(), small = true, color = OptimaColors.Danger)
                }
            }
        }
    }

    if (showClear) {
        ConfirmDialog(
            title = stringResource(R.string.settings_clear_history),
            text = stringResource(R.string.settings_clear_history_confirm),
            confirmText = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                showClear = false
                scope.launch { container.historyRepository.clearAll() }
            },
            onDismiss = { showClear = false },
        )
    }
    if (showCapacity) {
        DesignCapacityDialog(settings.designCapacityMah, onDismiss = { showCapacity = false }) { v ->
            update { it.copy(designCapacityMah = v.coerceIn(0, 30_000)) }
            showCapacity = false
        }
    }
}

@Composable
private fun ChipChoice(options: List<Int>, selected: Int, label: (Int) -> String, onSelect: (Int) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
        items(options) { o -> OptimaChip(label(o), o == selected, { onSelect(o) }) }
    }
}

private data class PermissionItem(
    val title: Int,
    val purpose: Int,
    val granted: Boolean?,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val action: (() -> Unit)?,
)

@Composable
fun PermissionsScreen() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val storageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }

    val permissionItems = remember(refresh) {
        listOfNotNull(
            PermissionItem(
                R.string.perm_item_media, R.string.perm_item_media_desc, Permissions.hasMediaAccess(context), OptimaIcons.Image,
            ) { storageLauncher.launch(Permissions.storageRuntimePermissions()) },
            if (Permissions.supportsAllFilesAccess) PermissionItem(
                R.string.perm_item_all_files, R.string.perm_item_all_files_desc, Permissions.hasAllFilesAccess(context), OptimaIcons.Folder,
            ) { SystemIntents.open(context, SystemIntents.allFilesAccess(context)) } else null,
            PermissionItem(
                R.string.perm_item_usage, R.string.perm_item_usage_desc, Permissions.hasUsageAccess(context), OptimaIcons.Insights,
            ) { SystemIntents.open(context, SystemIntents.usageAccess()) },
            PermissionItem(
                R.string.perm_item_notifications, R.string.perm_item_notifications_desc, Permissions.hasNotificationPermission(context), OptimaIcons.Notifications,
            ) {
                if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                else SystemIntents.open(context, SystemIntents.appNotificationSettings(context))
            },
            PermissionItem(
                R.string.perm_item_dnd, R.string.perm_item_dnd_desc, Permissions.hasDndAccess(context), OptimaIcons.Dnd,
            ) { SystemIntents.open(context, SystemIntents.dndAccess()) },
            PermissionItem(
                R.string.perm_item_write_settings, R.string.perm_item_write_settings_desc, Permissions.canWriteSettings(context), OptimaIcons.Brightness,
            ) { SystemIntents.open(context, SystemIntents.writeSettings(context)) },
            PermissionItem(R.string.perm_item_packages, R.string.perm_item_packages_desc, true, OptimaIcons.Apps, null),
            PermissionItem(R.string.perm_item_uninstall, R.string.perm_item_uninstall_desc, true, OptimaIcons.Delete, null),
        )
    }

    DetailScaffold(title = stringResource(R.string.permissions_title), onBack = navigator::back) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Text(stringResource(R.string.permissions_intro), style = MaterialTheme.typography.bodyMedium, color = OptimaColors.TextSecondary) }
            items(permissionItems, key = { it.title }) { p ->
                OptimaCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(p.icon, if (p.granted == true) OptimaColors.Accent2 else OptimaColors.TextSecondary, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(p.title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(if (p.granted == true) R.string.perm_granted else R.string.perm_not_granted),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (p.granted == true) OptimaColors.Accent2 else OptimaColors.Warning,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(p.purpose), style = MaterialTheme.typography.bodySmall)
                    val action = p.action
                    if (action != null && p.granted != true) {
                        Spacer(Modifier.height(10.dp))
                        PrimaryButton(stringResource(R.string.action_grant), action, small = true)
                    } else if (action != null) {
                        Spacer(Modifier.height(6.dp))
                        SecondaryButton(stringResource(R.string.action_manage), action, small = true)
                    }
                }
            }
        }
    }
}

@Composable
fun AboutScreen() {
    val navigator = LocalNavigator.current
    DetailScaffold(title = stringResource(R.string.about_title), onBack = navigator::back) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                OptimaCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(OptimaIcons.Performance, OptimaColors.Accent, 52.dp)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(stringResource(R.string.app_name_full), style = MaterialTheme.typography.titleLarge)
                            Text(stringResource(R.string.profile_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodyMedium, color = OptimaColors.TextSecondary)
                }
            }
            item { SectionTitle(stringResource(R.string.about_principles)) }
            item { BulletCard(R.array.about_principles) }
            item { SectionTitle(stringResource(R.string.about_limits)) }
            item { BulletCard(R.array.about_limits) }
            item { SectionTitle(stringResource(R.string.about_quick_access)) }
            item {
                OptimaCard { Text(stringResource(R.string.about_quick_access_text), style = MaterialTheme.typography.bodyMedium, color = OptimaColors.TextSecondary) }
            }
            item { SectionTitle(stringResource(R.string.about_privacy)) }
            item {
                OptimaCard { Text(stringResource(R.string.about_privacy_text), style = MaterialTheme.typography.bodyMedium, color = OptimaColors.TextSecondary) }
            }
        }
    }
}

@Composable
private fun BulletCard(arrayRes: Int) {
    val context = LocalContext.current
    val lines = remember(arrayRes) { context.resources.getStringArray(arrayRes).toList() }
    OptimaCard {
        lines.forEachIndexed { i, line ->
            Row(Modifier.padding(vertical = 5.dp)) {
                Text("•", color = OptimaColors.Accent, modifier = Modifier.width(18.dp))
                Text(line, style = MaterialTheme.typography.bodyMedium)
            }
            if (i < lines.lastIndex) Spacer(Modifier.height(2.dp))
        }
    }
}
