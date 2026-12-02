package com.optima.optimizer.ui.dashboard

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.optima.optimizer.R
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.DeviceSnapshot
import com.optima.optimizer.domain.model.HealthGrade
import com.optima.optimizer.domain.model.HealthScore
import com.optima.optimizer.domain.model.Insight
import com.optima.optimizer.domain.model.ScanRecord
import com.optima.optimizer.domain.model.ThermalStatus
import com.optima.optimizer.domain.model.toSample
import com.optima.optimizer.ui.common.InsightCard
import com.optima.optimizer.ui.common.bytes
import com.optima.optimizer.ui.common.formatDateTime
import com.optima.optimizer.ui.common.formatTemp
import com.optima.optimizer.ui.common.optimaViewModel
import com.optima.optimizer.ui.common.percent
import com.optima.optimizer.ui.components.AnimatedNumber
import com.optima.optimizer.ui.components.CircularGauge
import com.optima.optimizer.ui.components.GradientButton
import com.optima.optimizer.ui.components.SecondaryButton
import com.optima.optimizer.ui.components.glow
import com.optima.optimizer.ui.components.LinearMeter
import com.optima.optimizer.ui.components.LoadingBox
import com.optima.optimizer.ui.components.MetricTile
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.PrimaryButton
import com.optima.optimizer.ui.components.ScreenHeader
import com.optima.optimizer.ui.components.SectionTitle
import com.optima.optimizer.ui.navigation.LocalNavigator
import com.optima.optimizer.ui.navigation.Routes
import com.optima.optimizer.ui.theme.NumberStyle
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardState(
    val snapshot: DeviceSnapshot? = null,
    val health: HealthScore? = null,
    val insights: List<Insight> = emptyList(),
    val insightsLoading: Boolean = true,
    val lastScan: ScanRecord? = null,
)

class DashboardViewModel(private val c: AppContainer) : ViewModel() {

    private val snapshot = c.deviceRepository.observe(3_000)
        .onEach { c.historyRepository.addSampleIfStale(it.toSample(), 10 * 60_000L) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val insights = MutableStateFlow<List<Insight>?>(null)
    private var lastRefresh = 0L
    private val lastScan = c.historyRepository.observeScans(1).map { it.firstOrNull() }

    val state: StateFlow<DashboardState> = combine(snapshot, insights, lastScan) { s, i, l ->
        DashboardState(s, s?.let { c.healthCalculator.calculate(it) }, i.orEmpty(), i == null, l)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState())

    init {
        refreshInsights()
    }

    fun refreshInsights() {
        val now = System.currentTimeMillis()
        if (now - lastRefresh < 5_000) return
        lastRefresh = now
        viewModelScope.launch {
            val snap = c.deviceRepository.snapshot()
            // First run does the deep analysis (apps + privacy); later refreshes reuse it.
            val deep = c.privacyRepository.lastReport.value == null
            insights.value = c.insightEngine.build(c.diagnostics(snap, deep))
            runCatching { com.optima.optimizer.data.widget.OptimaWidget.updateAll(c.appContext) }
        }
    }
}

@Composable
fun DashboardScreen() {
    val vm = optimaViewModel { DashboardViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    // Recommendations reflect what the user just did on other screens (cleaning, permissions).
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshInsights() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ScreenHeader(
                title = stringResource(R.string.app_name_caps),
                subtitle = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            ) {
                IconButton(onClick = { navigator.open(Routes.ASSISTANT) }) {
                    Icon(OptimaIcons.Assistant, stringResource(R.string.assistant_title), tint = OptimaColors.Accent)
                }
            }
        }
        val snap = state.snapshot
        val health = state.health
        if (snap == null || health == null) {
            item { LoadingBox(stringResource(R.string.loading_metrics)) }
            return@LazyColumn
        }
        item { HealthCard(health) }
        item {
            Column {
                GradientButton(
                    text = stringResource(R.string.boost_button),
                    onClick = { navigator.open(Routes.BOOST) },
                    icon = OptimaIcons.Bolt,
                )
                Spacer(Modifier.height(10.dp))
                SecondaryButton(
                    text = stringResource(R.string.dashboard_full_scan),
                    onClick = { navigator.openTab(Routes.cleaner(0, autoScan = true), restore = false) },
                    icon = OptimaIcons.Search,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    state.lastScan?.let { stringResource(R.string.dashboard_last_scan, formatDateTime(it.timestamp), bytes(it.reclaimableBytes)) }
                        ?: stringResource(R.string.dashboard_never_scanned),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }
        }
        item { MetricsGrid(snap) }
        item { SectionTitle(stringResource(R.string.dashboard_tools)) }
        item { ToolsRow() }
        item {
            SectionTitle(
                stringResource(R.string.dashboard_recommendations),
                action = stringResource(R.string.action_all),
                onAction = { navigator.open(Routes.ASSISTANT) },
            )
        }
        if (state.insightsLoading) {
            item { LoadingBox(stringResource(R.string.dashboard_analyzing)) }
        } else {
            items(state.insights.take(3), key = { it.type.name }) { InsightCard(it) }
        }
    }
}

@Composable
private fun HealthCard(health: HealthScore) {
    var showFormula by rememberSaveable { mutableStateOf(false) }
    val color = OptimaColors.forScore(health.total)
    OptimaCard(onClick = { showFormula = !showFormula }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularGauge(
                fraction = health.total / 100f, size = 150.dp, strokeWidth = 12.dp,
                modifier = Modifier.glow(color, 0.7f, 0.28f),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AnimatedNumber(health.total, MaterialTheme.typography.displayLarge)
                    Text(
                        stringResource(
                            when (health.grade) {
                                HealthGrade.EXCELLENT -> R.string.grade_excellent
                                HealthGrade.GOOD -> R.string.grade_good
                                HealthGrade.FAIR -> R.string.grade_fair
                                HealthGrade.POOR -> R.string.grade_poor
                            }
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = color,
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.dashboard_health_index), style = MaterialTheme.typography.titleMedium)
                FactorRow(stringResource(R.string.factor_storage), health.storageScore)
                FactorRow(stringResource(R.string.factor_memory), health.memoryScore)
                FactorRow(stringResource(R.string.factor_battery), health.batteryScore)
                FactorRow(stringResource(R.string.factor_thermal), health.thermalScore)
            }
        }
        AnimatedVisibility(showFormula) {
            Text(
                stringResource(R.string.dashboard_health_formula),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun FactorRow(label: String, score: Int) {
    Column {
        Row {
            Text(label, style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary, modifier = Modifier.weight(1f))
            Text("$score", style = MaterialTheme.typography.labelMedium.merge(NumberStyle))
        }
        Spacer(Modifier.height(4.dp))
        LinearMeter(score / 100f, color = OptimaColors.forScore(score), height = 5.dp)
    }
}

@Composable
private fun MetricsGrid(s: DeviceSnapshot) {
    val navigator = LocalNavigator.current
    val temp = s.thermal.batteryTempC ?: s.battery.temperatureC
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricTile(
                icon = OptimaIcons.Storage,
                title = stringResource(R.string.metric_storage),
                value = stringResource(R.string.value_free, bytes(s.storage.freeBytes)),
                subtitle = stringResource(R.string.value_of_total, bytes(s.storage.usedBytes), bytes(s.storage.totalBytes)),
                tint = OptimaColors.forUsage(s.storage.usedFraction),
                progress = s.storage.usedFraction,
                modifier = Modifier.weight(1f),
                onClick = { navigator.openTab(Routes.cleaner(1), restore = false) },
            )
            MetricTile(
                icon = OptimaIcons.Memory,
                title = stringResource(R.string.metric_ram),
                value = percent(s.memory.usedFraction),
                subtitle = stringResource(R.string.value_available, bytes(s.memory.availableBytes)),
                tint = OptimaColors.forUsage(s.memory.usedFraction),
                progress = s.memory.usedFraction,
                modifier = Modifier.weight(1f),
                onClick = { navigator.openTab(Routes.performance(0), restore = false) },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricTile(
                icon = if (s.battery.isCharging) OptimaIcons.Charging else OptimaIcons.Battery,
                title = stringResource(R.string.metric_battery),
                value = "${s.battery.levelPercent}%",
                subtitle = stringResource(if (s.battery.isCharging) R.string.battery_charging else R.string.battery_discharging),
                tint = if (s.battery.levelPercent <= 20) OptimaColors.Danger else OptimaColors.Accent2,
                progress = s.battery.levelPercent / 100f,
                modifier = Modifier.weight(1f),
                onClick = { navigator.openTab(Routes.performance(1), restore = false) },
            )
            MetricTile(
                icon = OptimaIcons.Temperature,
                title = stringResource(R.string.metric_temperature),
                value = formatTemp(temp),
                subtitle = thermalStatusLabel(s.thermal.status),
                tint = OptimaColors.forTemperature(temp),
                modifier = Modifier.weight(1f),
                onClick = { navigator.openTab(Routes.performance(0), restore = false) },
            )
        }
    }
}

@Composable
fun thermalStatusLabel(status: ThermalStatus): String = stringResource(
    when (status) {
        ThermalStatus.NONE -> R.string.thermal_none
        ThermalStatus.LIGHT -> R.string.thermal_light
        ThermalStatus.MODERATE -> R.string.thermal_moderate
        ThermalStatus.SEVERE -> R.string.thermal_severe
        ThermalStatus.CRITICAL, ThermalStatus.EMERGENCY, ThermalStatus.SHUTDOWN -> R.string.thermal_critical
        ThermalStatus.UNSUPPORTED -> R.string.thermal_unsupported
    }
)

@Composable
private fun ToolsRow() {
    val navigator = LocalNavigator.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ToolTile(OptimaIcons.Privacy, stringResource(R.string.tool_privacy), Modifier.weight(1f)) { navigator.openTab(Routes.apps(1), restore = false) }
        ToolTile(OptimaIcons.Game, stringResource(R.string.tool_game), Modifier.weight(1f)) { navigator.open(Routes.GAME) }
        ToolTile(OptimaIcons.Assistant, stringResource(R.string.tool_assistant), Modifier.weight(1f)) { navigator.open(Routes.ASSISTANT) }
        ToolTile(OptimaIcons.History, stringResource(R.string.tool_history), Modifier.weight(1f)) { navigator.open(Routes.HISTORY) }
    }
}

@Composable
private fun ToolTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    OptimaCard(modifier = modifier, onClick = onClick, contentPadding = PaddingValues(vertical = 14.dp, horizontal = 6.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            com.optima.optimizer.ui.components.IconBadge(icon, OptimaColors.Accent, 40.dp)
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}
