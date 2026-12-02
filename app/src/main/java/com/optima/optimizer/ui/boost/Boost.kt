package com.optima.optimizer.ui.boost

import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.optima.optimizer.R
import com.optima.optimizer.core.SystemIntents
import com.optima.optimizer.data.boost.BoostEngine
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.CleanupMethod
import com.optima.optimizer.domain.model.CleanupRecord
import com.optima.optimizer.domain.model.DeviceSnapshot
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.model.toSample
import com.optima.optimizer.ui.cleaner.StorageAccessSection
import com.optima.optimizer.ui.common.AppIcon
import com.optima.optimizer.ui.common.BytesArg
import com.optima.optimizer.ui.common.UiMessage
import com.optima.optimizer.ui.common.bytes
import com.optima.optimizer.ui.common.formatTemp
import com.optima.optimizer.ui.common.formatTime
import com.optima.optimizer.ui.common.optimaViewModel
import com.optima.optimizer.ui.common.percent
import com.optima.optimizer.ui.common.rememberAppLabel
import com.optima.optimizer.ui.common.resolve
import com.optima.optimizer.ui.components.AnimatedNumber
import com.optima.optimizer.ui.components.CircularGauge
import com.optima.optimizer.ui.components.DetailScaffold
import com.optima.optimizer.ui.components.GradientButton
import com.optima.optimizer.ui.components.ListRow
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.PrimaryButton
import com.optima.optimizer.ui.components.SecondaryButton
import com.optima.optimizer.ui.components.SectionTitle
import com.optima.optimizer.ui.components.SpinningRing
import com.optima.optimizer.ui.components.StatRow
import com.optima.optimizer.ui.components.StepMark
import com.optima.optimizer.ui.components.glow
import com.optima.optimizer.ui.components.rememberSnackbarHost
import com.optima.optimizer.ui.navigation.LocalNavigator
import com.optima.optimizer.ui.navigation.Routes
import com.optima.optimizer.ui.theme.NumberStyle
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class BoostPhase { SCANNING, READY, CLEANING, DONE }

data class BoostState(
    val phase: BoostPhase = BoostPhase.SCANNING,
    val step: Int = 0,
    val before: DeviceSnapshot? = null,
    val after: DeviceSnapshot? = null,
    val healthBefore: Int? = null,
    val healthAfter: Int? = null,
    val plan: BoostEngine.Plan? = null,
    val result: BoostEngine.Result? = null,
    val message: UiMessage? = null,
)

/** Number of visible analysis steps (memory, junk, background apps, temperature). */
private const val STEPS = 4

class BoostViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(BoostState())
    val state: StateFlow<BoostState> = _state.asStateFlow()
    private var cacheFreeBefore = -1L

    init {
        analyze()
    }

    fun analyze() {
        _state.value = BoostState()
        viewModelScope.launch {
            val before = c.deviceRepository.snapshot()
            _state.update { it.copy(before = before, healthBefore = c.healthCalculator.calculate(before).total) }
            val work = async { c.boostEngine.analyze() }
            // The checklist advances while the real analysis runs; it never finishes before the work does.
            for (i in 1 until STEPS) {
                delay(450)
                _state.update { it.copy(step = i) }
            }
            val plan = work.await()
            _state.update { it.copy(step = STEPS, plan = plan, phase = BoostPhase.READY) }
        }
    }

    /** Called when the user returns from the storage permission screen. */
    fun refreshIfAccessChanged() {
        val plan = _state.value.plan ?: return
        if (_state.value.phase == BoostPhase.READY &&
            com.optima.optimizer.core.Permissions.storageAccessLevel(c.appContext) != plan.access
        ) analyze()
    }

    fun boost() {
        val plan = _state.value.plan ?: return
        _state.update { it.copy(phase = BoostPhase.CLEANING) }
        viewModelScope.launch {
            val result = c.boostEngine.clean(plan, SOURCE)
            c.storageReader.invalidate()
            val after = c.deviceRepository.snapshot()
            c.historyRepository.addSample(after.toSample())
            runCatching { com.optima.optimizer.data.widget.OptimaWidget.updateAll(c.appContext) }
            _state.update {
                it.copy(phase = BoostPhase.DONE, result = result, after = after, healthAfter = c.healthCalculator.calculate(after).total)
            }
        }
    }

    fun beginSystemCacheClear() {
        cacheFreeBefore = c.storageReader.read(maxAgeMs = 0).freeBytes
    }

    fun endSystemCacheClear(approved: Boolean) {
        val before = cacheFreeBefore
        cacheFreeBefore = -1
        viewModelScope.launch {
            val after = withContext(Dispatchers.IO) { c.storageReader.read(maxAgeMs = 0).freeBytes }
            val freed = if (before >= 0) (after - before).coerceAtLeast(0) else 0L
            if (approved && freed > 0) {
                c.historyRepository.addCleanup(CleanupRecord(0, System.currentTimeMillis(), 0, freed, CleanupMethod.SYSTEM_CACHE, SOURCE))
            }
            _state.update {
                it.copy(
                    message = if (approved) UiMessage(R.string.msg_system_cache_cleared, listOf(BytesArg(freed)))
                    else UiMessage(R.string.msg_delete_cancelled),
                )
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    companion object {
        const val SOURCE = "boost"
    }
}

@Composable
fun BoostScreen() {
    val vm = optimaViewModel { BoostViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val snackbar = rememberSnackbarHost()
    val cacheLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        vm.endSystemCacheClear(r.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(state.message) {
        val m = state.message ?: return@LaunchedEffect
        vm.messageShown()
        snackbar.showSnackbar(context.resolve(m))
    }

    DetailScaffold(title = stringResource(R.string.boost_title), onBack = navigator::back, snackbarHostState = snackbar) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "hero") { BoostHero(state) }
            when (state.phase) {
                BoostPhase.SCANNING -> item(key = "steps") { StepsCard(state.step) }
                BoostPhase.READY -> {
                    val plan = state.plan
                    if (plan != null) {
                        if (plan.access != StorageAccessLevel.FULL) {
                            item(key = "access") { StorageAccessSection(plan.access, onChanged = vm::refreshIfAccessChanged) }
                        }
                        item(key = "plan") { PlanCard(plan) }
                        item(key = "go") {
                            GradientButton(
                                text = if (plan.isEmpty) stringResource(R.string.boost_go_nothing) else stringResource(R.string.boost_go, bytes(plan.totalBytes)),
                                onClick = vm::boost,
                                icon = OptimaIcons.Bolt,
                            )
                        }
                        item(key = "note") {
                            Text(stringResource(R.string.boost_safe_note), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                BoostPhase.CLEANING -> item(key = "cleaning") {
                    Text(stringResource(R.string.boost_cleaning), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                BoostPhase.DONE -> {
                    item(key = "result") { ResultCard(state) }
                    val plan = state.plan
                    item(key = "more_title") { SectionTitle(stringResource(R.string.boost_more)) }
                    if (plan != null && Build.VERSION.SDK_INT >= 30 && plan.access == StorageAccessLevel.FULL && (plan.otherAppsCacheBytes ?: 0L) > 0L) {
                        item(key = "syscache") {
                            ActionCard(
                                title = stringResource(R.string.boost_system_cache, bytes(plan.otherAppsCacheBytes ?: 0L)),
                                text = stringResource(R.string.boost_system_cache_desc),
                                button = stringResource(R.string.cache_system_clear),
                            ) {
                                vm.beginSystemCacheClear()
                                try {
                                    cacheLauncher.launch(SystemIntents.clearAllAppsCache())
                                } catch (e: Exception) {
                                    vm.endSystemCacheClear(false)
                                }
                            }
                        }
                    }
                    val recent = plan?.recentApps
                    if (!recent.isNullOrEmpty()) {
                        item(key = "apps") { RecentAppsCard(recent) }
                    } else if (recent == null) {
                        item(key = "usage") {
                            ActionCard(stringResource(R.string.boost_usage_title), stringResource(R.string.boost_usage_text), stringResource(R.string.action_grant)) {
                                SystemIntents.open(context, SystemIntents.usageAccess())
                            }
                        }
                    }
                    val after = state.after
                    val temp = after?.let { it.thermal.batteryTempC ?: it.battery.temperatureC }
                    if (temp != null && temp >= 40f) {
                        item(key = "hot") { ActionCard(stringResource(R.string.ins_hot_t), stringResource(R.string.boost_hot_tip, formatTemp(temp)), null) {} }
                    }
                    if (after != null && !after.battery.isCharging && after.battery.levelPercent <= 25 && !after.battery.isPowerSaveMode) {
                        item(key = "saver") {
                            ActionCard(stringResource(R.string.ins_battery_low_t), stringResource(R.string.ins_battery_low_b, after.battery.levelPercent), stringResource(R.string.battery_saver)) {
                                SystemIntents.open(context, SystemIntents.batterySaver(), SystemIntents.allSettings())
                            }
                        }
                    }
                    item(key = "deep") {
                        ActionCard(stringResource(R.string.boost_deep_title), stringResource(R.string.boost_deep_text), stringResource(R.string.scanner_start)) {
                            navigator.openTab(Routes.cleaner(0, autoScan = true), restore = false)
                        }
                    }
                    item(key = "again") {
                        SecondaryButton(stringResource(R.string.boost_again), vm::analyze, Modifier.fillMaxWidth(), icon = OptimaIcons.Refresh, small = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun BoostHero(state: BoostState) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = state.phase,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "boostHero",
        ) { phase ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                when (phase) {
                    BoostPhase.SCANNING, BoostPhase.CLEANING -> SpinningRing(210.dp, 14.dp) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                stringResource(if (phase == BoostPhase.SCANNING) R.string.boost_analyzing else R.string.boost_cleaning_short),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            state.healthBefore?.let {
                                Text(stringResource(R.string.boost_health_now, it), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    BoostPhase.READY -> CircularGauge(
                        fraction = (state.healthBefore ?: 0) / 100f, size = 210.dp, strokeWidth = 14.dp,
                        modifier = Modifier.glow(OptimaColors.Accent, 0.6f),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(bytes(state.plan?.totalBytes ?: 0L), style = MaterialTheme.typography.headlineLarge.merge(NumberStyle), color = OptimaColors.Accent2)
                            Text(stringResource(R.string.boost_can_free), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
                        }
                    }
                    BoostPhase.DONE -> CircularGauge(
                        fraction = (state.healthAfter ?: 0) / 100f, size = 210.dp, strokeWidth = 14.dp,
                        colors = listOf(OptimaColors.Accent2, OptimaColors.Accent, OptimaColors.Accent2),
                        modifier = Modifier.glow(OptimaColors.Accent2, 0.6f),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AnimatedNumber(state.healthAfter ?: 0, MaterialTheme.typography.displayLarge)
                            Text(stringResource(R.string.dashboard_health_index), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepsCard(step: Int) {
    val labels = listOf(R.string.boost_step_memory, R.string.boost_step_junk, R.string.boost_step_apps, R.string.boost_step_thermal)
    OptimaCard {
        labels.forEachIndexed { i, label ->
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                StepMark(done = i < step, active = i == step)
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (i <= step) OptimaColors.TextPrimary else OptimaColors.TextTertiary,
                )
            }
        }
    }
}

@Composable
private fun PlanCard(plan: BoostEngine.Plan) {
    OptimaCard {
        Text(stringResource(R.string.boost_plan_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        StatRow(stringResource(R.string.junk_temp), stringResource(R.string.count_and_size, plan.tempFiles.size, bytes(plan.tempFiles.sumOf { it.sizeBytes })))
        StatRow(stringResource(R.string.junk_thumbnails), stringResource(R.string.count_and_size, plan.thumbnails.size, bytes(plan.thumbnails.sumOf { it.sizeBytes })))
        StatRow(stringResource(R.string.junk_logs), stringResource(R.string.count_and_size, plan.logs.size, bytes(plan.logs.sumOf { it.sizeBytes })))
        StatRow(stringResource(R.string.junk_empty_folders), stringResource(R.string.count_only, plan.emptyFolders.size))
        StatRow(stringResource(R.string.cache_own), bytes(plan.ownCacheBytes))
        plan.otherAppsCacheBytes?.let { StatRow(stringResource(R.string.cache_other), bytes(it)) }
        if (plan.access != StorageAccessLevel.FULL) {
            Text(stringResource(R.string.boost_limited_note), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun ResultCard(state: BoostState) {
    val r = state.result ?: return
    val before = state.before
    val after = state.after
    OptimaCard {
        Text(stringResource(R.string.boost_done_title), style = MaterialTheme.typography.titleLarge, color = OptimaColors.Accent2)
        Spacer(Modifier.height(6.dp))
        StatRow(stringResource(R.string.boost_freed), bytes(r.totalFreed), valueColor = OptimaColors.Accent2)
        StatRow(stringResource(R.string.boost_files_removed), "${r.deletedFiles}")
        if (r.removedFolders > 0) StatRow(stringResource(R.string.junk_empty_folders), "${r.removedFolders}")
        if (r.failed > 0) StatRow(stringResource(R.string.boost_failed), "${r.failed}", valueColor = OptimaColors.Warning)
        if (before != null && after != null) {
            StatRow(stringResource(R.string.boost_storage_free), stringResource(R.string.boost_before_after, bytes(before.storage.freeBytes), bytes(after.storage.freeBytes)))
            StatRow(stringResource(R.string.ram_available), stringResource(R.string.boost_before_after, percent(before.memory.availableFraction), percent(after.memory.availableFraction)))
            StatRow(
                stringResource(R.string.dashboard_health_index),
                stringResource(R.string.boost_before_after, "${state.healthBefore ?: "—"}", "${state.healthAfter ?: "—"}"),
            )
        }
        Text(stringResource(R.string.boost_ram_note), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun RecentAppsCard(apps: List<Pair<String, Long>>) {
    val context = LocalContext.current
    OptimaCard {
        Text(stringResource(R.string.boost_apps_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.boost_apps_text), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        apps.forEach { (pkg, time) ->
            ListRow(
                title = rememberAppLabel(pkg),
                subtitle = stringResource(R.string.booster_last_used, formatTime(time)),
                leading = { AppIcon(pkg, 36.dp) },
                trailing = { Text(stringResource(R.string.action_stop), style = MaterialTheme.typography.labelLarge, color = OptimaColors.Accent) },
                onClick = { SystemIntents.open(context, SystemIntents.appDetails(pkg)) },
            )
        }
    }
}

@Composable
private fun ActionCard(title: String, text: String, button: String?, onClick: () -> Unit) {
    OptimaCard {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
        if (button != null) {
            Spacer(Modifier.height(10.dp))
            PrimaryButton(button, onClick, small = true)
        }
    }
}
