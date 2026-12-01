@file:OptIn(ExperimentalMaterial3Api::class)

package com.optima.optimizer.ui.game

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.optima.optimizer.R
import com.optima.optimizer.core.Permissions
import com.optima.optimizer.core.SystemIntents
import com.optima.optimizer.data.game.ActiveGameSession
import com.optima.optimizer.data.game.GameMonitorService
import com.optima.optimizer.data.game.GameSessionState
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.AppInfo
import com.optima.optimizer.domain.model.AppSettings
import com.optima.optimizer.domain.model.DeviceSnapshot
import com.optima.optimizer.domain.model.GameSession
import com.optima.optimizer.ui.common.AppIcon
import com.optima.optimizer.ui.common.formatDateTime
import com.optima.optimizer.ui.common.formatDuration
import com.optima.optimizer.ui.common.formatTemp
import com.optima.optimizer.ui.common.optimaViewModel
import com.optima.optimizer.ui.common.percent
import com.optima.optimizer.ui.common.rememberAppLabel
import com.optima.optimizer.ui.components.DetailScaffold
import com.optima.optimizer.ui.components.EmptyState
import com.optima.optimizer.ui.components.IconBadge
import com.optima.optimizer.ui.components.ListRow
import com.optima.optimizer.ui.components.LoadingBox
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.OptimaCheckbox
import com.optima.optimizer.ui.components.PrimaryButton
import com.optima.optimizer.ui.components.SecondaryButton
import com.optima.optimizer.ui.components.SectionTitle
import com.optima.optimizer.ui.components.SettingSwitch
import com.optima.optimizer.ui.components.StatRow
import com.optima.optimizer.ui.dashboard.thermalStatusLabel
import com.optima.optimizer.ui.navigation.LocalNavigator
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GamePermissions(val dnd: Boolean = false, val writeSettings: Boolean = false, val notifications: Boolean = false)

data class GameState(
    val apps: List<AppInfo>? = null,
    val favorites: List<String> = emptyList(),
    val snapshot: DeviceSnapshot? = null,
    val settings: AppSettings = AppSettings(),
    val active: ActiveGameSession? = null,
    val sessions: List<GameSession> = emptyList(),
    val permissions: GamePermissions = GamePermissions(),
) {
    val favoriteApps: List<AppInfo> get() = apps?.let { all -> favorites.mapNotNull { f -> all.firstOrNull { it.packageName == f } } }.orEmpty()
}

class GameModeViewModel(private val c: AppContainer) : ViewModel() {
    private val apps = MutableStateFlow<List<AppInfo>?>(null)
    private val permissions = MutableStateFlow(GamePermissions())

    private val base = combine(
        apps, c.gameRepository.observeFavorites(), c.deviceRepository.observe(3_000), c.settingsRepository.settings, GameSessionState.active,
    ) { a, f, s, st, act -> GameState(a, f, s, st, act) }

    val state: StateFlow<GameState> = combine(base, c.historyRepository.observeGameSessions(5), permissions) { b, sessions, p ->
        b.copy(sessions = sessions, permissions = p)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GameState())

    init {
        viewModelScope.launch { apps.value = c.appsRepository.launchableApps() }
        refreshPermissions()
    }

    fun refreshPermissions() {
        val ctx = c.appContext
        permissions.value = GamePermissions(Permissions.hasDndAccess(ctx), Permissions.canWriteSettings(ctx), Permissions.hasNotificationPermission(ctx))
    }

    fun addFavorites(packages: Collection<String>) = viewModelScope.launch { c.gameRepository.addFavorites(packages) }
    fun removeFavorite(pkg: String) = viewModelScope.launch { c.gameRepository.removeFavorite(pkg) }
    fun updateSettings(transform: (AppSettings) -> AppSettings) = viewModelScope.launch { c.settingsRepository.update(transform) }

    /** Applies the profile (DND, brightness) before the game is launched. */
    suspend fun prepareSession() {
        c.gameProfileController.apply(c.settingsRepository.current())
    }
}

@Composable
fun GameModeScreen() {
    val vm = optimaViewModel { GameModeViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showPicker by remember { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refreshPermissions() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshPermissions() }

    fun startGame(pkg: String) {
        scope.launch {
            vm.prepareSession()
            GameMonitorService.start(context, pkg)
            SystemIntents.launchApp(context, pkg)?.let { SystemIntents.open(context, it) }
        }
    }

    DetailScaffold(title = stringResource(R.string.game_title), onBack = navigator::back) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.active?.let { active ->
                item(key = "active") { ActiveSessionCard(active) { GameMonitorService.stop(context) } }
            }
            state.snapshot?.let { s -> item(key = "ready") { ReadinessCard(s) } }

            item(key = "profile_title") { SectionTitle(stringResource(R.string.game_profile)) }
            item(key = "profile") {
                OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                    SettingSwitch(
                        stringResource(R.string.game_dnd), state.settings.gameDnd && state.permissions.dnd,
                        { v -> if (state.permissions.dnd) vm.updateSettings { it.copy(gameDnd = v) } else SystemIntents.open(context, SystemIntents.dndAccess()) },
                        subtitle = stringResource(if (state.permissions.dnd) R.string.game_dnd_desc else R.string.game_needs_access),
                        icon = OptimaIcons.Dnd,
                    )
                    SettingSwitch(
                        stringResource(R.string.game_brightness), state.settings.gameMaxBrightness && state.permissions.writeSettings,
                        { v -> if (state.permissions.writeSettings) vm.updateSettings { it.copy(gameMaxBrightness = v) } else SystemIntents.open(context, SystemIntents.writeSettings(context)) },
                        subtitle = stringResource(if (state.permissions.writeSettings) R.string.game_brightness_desc else R.string.game_needs_access),
                        icon = OptimaIcons.Brightness,
                    )
                    SettingSwitch(
                        stringResource(R.string.game_monitor), state.permissions.notifications,
                        { _ ->
                            if (Build.VERSION.SDK_INT >= 33 && !state.permissions.notifications) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else SystemIntents.open(context, SystemIntents.appNotificationSettings(context))
                        },
                        subtitle = stringResource(R.string.game_monitor_desc, state.settings.tempAlertThresholdC),
                        icon = OptimaIcons.Notifications,
                    )
                }
            }

            item(key = "fav_title") {
                SectionTitle(stringResource(R.string.game_favorites), action = stringResource(R.string.action_add), onAction = { showPicker = true })
            }
            when {
                state.apps == null -> item(key = "fav_loading") { LoadingBox(stringResource(R.string.apps_loading)) }
                state.favoriteApps.isEmpty() -> item(key = "fav_empty") {
                    EmptyState(
                        OptimaIcons.Game, stringResource(R.string.game_empty_title), stringResource(R.string.game_empty_text),
                        actionLabel = stringResource(R.string.game_add), onAction = { showPicker = true },
                    )
                }
                else -> items(state.favoriteApps, key = { it.packageName }) { app ->
                    OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        ListRow(
                            title = app.label,
                            subtitle = stringResource(if (app.isGame) R.string.game_detected else R.string.game_custom),
                            leading = { AppIcon(app.packageName, 44.dp) },
                            trailing = {
                                IconButton(onClick = { vm.removeFavorite(app.packageName) }) {
                                    Icon(OptimaIcons.Close, stringResource(R.string.action_remove), tint = OptimaColors.TextTertiary)
                                }
                                PrimaryButton(stringResource(R.string.game_play), { startGame(app.packageName) }, small = true, icon = OptimaIcons.Play)
                            },
                        )
                    }
                }
            }

            item(key = "quick_title") { SectionTitle(stringResource(R.string.game_quick_settings)) }
            item(key = "quick") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SecondaryButton(stringResource(R.string.battery_saver), { SystemIntents.open(context, SystemIntents.batterySaver(), SystemIntents.allSettings()) }, Modifier.weight(1f), small = true)
                        SecondaryButton(stringResource(R.string.game_display), { SystemIntents.open(context, SystemIntents.displaySettings()) }, Modifier.weight(1f), small = true)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SecondaryButton(stringResource(R.string.game_dnd_settings), { SystemIntents.open(context, SystemIntents.zenSettings(), SystemIntents.soundSettings()) }, Modifier.weight(1f), small = true)
                        SecondaryButton(stringResource(R.string.game_sound), { SystemIntents.open(context, SystemIntents.soundSettings()) }, Modifier.weight(1f), small = true)
                    }
                }
            }

            if (state.sessions.isNotEmpty()) {
                item(key = "sessions_title") { SectionTitle(stringResource(R.string.game_sessions)) }
                items(state.sessions, key = { "s_${it.id}" }) { s -> SessionRow(s) }
            }
            item(key = "note") {
                Text(stringResource(R.string.game_honest_note), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(4.dp))
            }
        }
    }

    if (showPicker) {
        GamePicker(
            apps = state.apps.orEmpty(),
            existing = state.favorites.toSet(),
            onDismiss = { showPicker = false },
            onAdd = {
                vm.addFavorites(it)
                showPicker = false
            },
        )
    }
}

@Composable
private fun ActiveSessionCard(active: ActiveGameSession, onStop: () -> Unit) {
    OptimaCard(color = OptimaColors.Accent.copy(alpha = 0.08f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(active.packageName, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.game_active), style = MaterialTheme.typography.labelMedium, color = OptimaColors.Accent)
                Text(rememberAppLabel(active.packageName), style = MaterialTheme.typography.titleMedium)
            }
        }
        Spacer(Modifier.height(8.dp))
        StatRow(stringResource(R.string.game_elapsed), formatDuration(System.currentTimeMillis() - active.startTime))
        StatRow(stringResource(R.string.battery_temp), formatTemp(active.currentTempC), valueColor = OptimaColors.forTemperature(active.currentTempC))
        StatRow(stringResource(R.string.game_max_temp), formatTemp(active.maxTempC))
        active.ramAvailableFraction?.let { StatRow(stringResource(R.string.ram_available), percent(it)) }
        StatRow(stringResource(R.string.metric_battery), "${active.batteryLevel}%")
        Spacer(Modifier.height(8.dp))
        PrimaryButton(stringResource(R.string.game_stop), onStop, Modifier.fillMaxWidth(), icon = OptimaIcons.Stop, color = OptimaColors.Danger, small = true)
    }
}

@Composable
private fun ReadinessCard(s: DeviceSnapshot) {
    val temp = s.thermal.batteryTempC ?: s.battery.temperatureC
    val (verdict, color) = when {
        temp != null && temp >= 40f -> R.string.game_ready_hot to OptimaColors.Danger
        !s.battery.isCharging && s.battery.levelPercent <= 20 -> R.string.game_ready_battery to OptimaColors.Warning
        s.memory.availableFraction < 0.15f -> R.string.game_ready_ram to OptimaColors.Warning
        else -> R.string.game_ready_ok to OptimaColors.Accent2
    }
    OptimaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(OptimaIcons.Game, color, 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.game_readiness), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
                Text(stringResource(verdict), style = MaterialTheme.typography.titleMedium, color = color)
            }
        }
        Spacer(Modifier.height(8.dp))
        StatRow(stringResource(R.string.battery_temp), formatTemp(temp), valueColor = OptimaColors.forTemperature(temp))
        StatRow(stringResource(R.string.thermal_title), thermalStatusLabel(s.thermal.status))
        StatRow(stringResource(R.string.ram_available), percent(s.memory.availableFraction))
        StatRow(stringResource(R.string.metric_battery), "${s.battery.levelPercent}%")
    }
}

@Composable
private fun SessionRow(s: GameSession) {
    OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        ListRow(
            title = rememberAppLabel(s.packageName),
            subtitle = stringResource(
                R.string.game_session_detail,
                formatDateTime(s.startTime), formatDuration(s.durationMs), formatTemp(s.maxTempC), s.startBattery - s.endBattery,
            ),
            leading = { AppIcon(s.packageName, 36.dp) },
        )
    }
}

@Composable
private fun GamePicker(apps: List<AppInfo>, existing: Set<String>, onDismiss: () -> Unit, onAdd: (Set<String>) -> Unit) {
    var chosen by remember { mutableStateOf(setOf<String>()) }
    val sorted = remember(apps) { apps.filter { it.packageName !in existing }.sortedWith(compareByDescending<AppInfo> { it.isGame }.thenBy { it.label.lowercase() }) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = OptimaColors.CardHigh) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.game_pick_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.game_pick_hint), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
                items(sorted, key = { it.packageName }) { app ->
                    Row(
                        Modifier.fillMaxWidth().clickable { chosen = if (app.packageName in chosen) chosen - app.packageName else chosen + app.packageName }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OptimaCheckbox(app.packageName in chosen, null)
                        AppIcon(app.packageName, 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, style = MaterialTheme.typography.bodyLarge)
                            if (app.isGame) Text(stringResource(R.string.game_detected), style = MaterialTheme.typography.labelSmall, color = OptimaColors.Violet)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            PrimaryButton(
                stringResource(R.string.game_add_selected, chosen.size), { onAdd(chosen) },
                Modifier.fillMaxWidth().padding(bottom = 12.dp), enabled = chosen.isNotEmpty(),
            )
        }
    }
}
