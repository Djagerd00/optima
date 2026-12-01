package com.optima.optimizer.ui.performance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.optima.optimizer.R
import com.optima.optimizer.core.SystemIntents
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.AssistantTopic
import com.optima.optimizer.domain.model.BatteryInfo
import com.optima.optimizer.domain.model.BatteryStats
import com.optima.optimizer.domain.model.BatteryStatus
import com.optima.optimizer.domain.model.Insight
import com.optima.optimizer.domain.model.MetricSample
import com.optima.optimizer.domain.model.PlugType
import com.optima.optimizer.ui.common.InsightCard
import com.optima.optimizer.ui.common.batteryHealthName
import com.optima.optimizer.ui.common.formatDecimal
import com.optima.optimizer.ui.common.formatDuration
import com.optima.optimizer.ui.common.formatTemp
import com.optima.optimizer.ui.common.formatTime
import com.optima.optimizer.ui.components.CircularGauge
import com.optima.optimizer.ui.components.LineChart
import com.optima.optimizer.ui.components.LoadingBox
import com.optima.optimizer.ui.components.MetricTile
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.SecondaryButton
import com.optima.optimizer.ui.components.SectionTitle
import com.optima.optimizer.ui.components.StatRow
import com.optima.optimizer.ui.theme.NumberStyle
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class BatteryState(
    val battery: BatteryInfo? = null,
    val day: List<MetricSample> = emptyList(),
    val stats: BatteryStats? = null,
    val insights: List<Insight> = emptyList(),
    val designCapacity: Int = 0,
)

class BatteryViewModel(private val c: AppContainer) : ViewModel() {
    private val stats = MutableStateFlow<BatteryStats?>(null)
    private val insights = MutableStateFlow<List<Insight>>(emptyList())

    val state: StateFlow<BatteryState> = combine(
        c.deviceRepository.observe(3_000).map { it.battery },
        c.historyRepository.observeSamples(System.currentTimeMillis() - 24 * 3_600_000L),
        stats,
        insights,
        c.settingsRepository.settings.map { it.designCapacityMah },
    ) { b, d, s, i, cap -> BatteryState(b, d, s, i, cap) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BatteryState())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            stats.value = c.batteryStats(7)
            val all = c.insightEngine.build(c.diagnostics(c.deviceRepository.snapshot(), deep = false))
            insights.value = c.insightEngine.forTopic(all, AssistantTopic.BATTERY)
        }
    }

    fun setDesignCapacity(mah: Int) {
        viewModelScope.launch {
            c.settingsRepository.update { it.copy(designCapacityMah = mah.coerceIn(0, 30_000)) }
            refresh()
        }
    }
}

@Composable
fun BatteryContent(vm: BatteryViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showCapacityDialog by rememberSaveable { mutableStateOf(false) }
    val b = state.battery

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (b == null) {
            item { LoadingBox(stringResource(R.string.loading_metrics)) }
            return@LazyColumn
        }
        item(key = "hero") { BatteryHero(b) }
        item(key = "grid") { BatteryGrid(b, state.designCapacity) { showCapacityDialog = true } }
        item(key = "charts") { BatteryCharts(state.day) }
        item(key = "stats") { StatsCard(state.stats) }
        if (state.insights.isNotEmpty()) {
            item(key = "rec_title") { SectionTitle(stringResource(R.string.dashboard_recommendations)) }
            items(state.insights, key = { it.type.name }) { InsightCard(it) }
        }
        item(key = "actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(
                    stringResource(R.string.battery_usage), { SystemIntents.open(context, SystemIntents.batteryUsage(), SystemIntents.batterySaver()) },
                    Modifier.weight(1f), small = true,
                )
                SecondaryButton(
                    stringResource(R.string.battery_saver), { SystemIntents.open(context, SystemIntents.batterySaver(), SystemIntents.allSettings()) },
                    Modifier.weight(1f), small = true,
                )
            }
        }
    }

    if (showCapacityDialog) {
        DesignCapacityDialog(state.designCapacity, onDismiss = { showCapacityDialog = false }) {
            vm.setDesignCapacity(it)
            showCapacityDialog = false
        }
    }
}

@Composable
private fun BatteryHero(b: BatteryInfo) {
    OptimaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularGauge(
                b.levelPercent / 100f, 132.dp, 12.dp,
                colors = if (b.levelPercent <= 20) listOf(OptimaColors.Danger, OptimaColors.Warning) else listOf(OptimaColors.Accent2, OptimaColors.Accent),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (b.isCharging) Icon(OptimaIcons.Bolt, null, tint = OptimaColors.Accent2, modifier = Modifier.size(18.dp))
                    Text("${b.levelPercent}%", style = MaterialTheme.typography.headlineLarge.merge(NumberStyle))
                }
            }
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Text(
                    stringResource(
                        when (b.status) {
                            BatteryStatus.CHARGING -> R.string.battery_charging
                            BatteryStatus.FULL -> R.string.battery_full
                            BatteryStatus.NOT_CHARGING -> R.string.battery_not_charging
                            BatteryStatus.DISCHARGING -> R.string.battery_discharging
                            BatteryStatus.UNKNOWN -> R.string.battery_unknown
                        }
                    ),
                    style = MaterialTheme.typography.titleLarge,
                )
                if (b.plugType != PlugType.NONE) {
                    Text(
                        stringResource(
                            when (b.plugType) {
                                PlugType.AC -> R.string.plug_ac
                                PlugType.USB -> R.string.plug_usb
                                PlugType.WIRELESS -> R.string.plug_wireless
                                PlugType.DOCK -> R.string.plug_dock
                                else -> R.string.plug_unknown
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium, color = OptimaColors.TextSecondary,
                    )
                }
                b.chargeTimeRemainingMs?.let {
                    Text(stringResource(R.string.battery_time_to_full, formatDuration(it)), style = MaterialTheme.typography.bodyMedium, color = OptimaColors.Accent2)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(if (b.isPowerSaveMode) R.string.battery_saver_on else R.string.battery_saver_off),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun BatteryGrid(b: BatteryInfo, designCapacity: Int, onSetCapacity: () -> Unit) {
    val context = LocalContext.current
    val dash = "—"
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricTile(OptimaIcons.Temperature, stringResource(R.string.battery_temp), formatTemp(b.temperatureC), null, OptimaColors.forTemperature(b.temperatureC), Modifier.weight(1f))
            MetricTile(
                OptimaIcons.Bolt, stringResource(R.string.battery_voltage),
                b.voltageMv?.let { stringResource(R.string.value_volts, formatDecimal(it / 1000f, 2)) } ?: dash, null, OptimaColors.Accent, Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricTile(
                OptimaIcons.Charging, stringResource(R.string.battery_current),
                b.currentNowMa?.let { stringResource(R.string.value_ma, it) } ?: dash,
                stringResource(if (b.currentNowMa == null) R.string.not_supported else R.string.battery_current_hint),
                OptimaColors.Accent2, Modifier.weight(1f),
            )
            MetricTile(
                OptimaIcons.Check, stringResource(R.string.battery_health), context.batteryHealthName(b.health), null,
                if (b.health == com.optima.optimizer.domain.model.BatteryHealth.GOOD) OptimaColors.Accent2 else OptimaColors.Warning,
                Modifier.weight(1f),
            )
        }
        OptimaCard {
            StatRow(stringResource(R.string.battery_technology), b.technology ?: dash)
            StatRow(stringResource(R.string.battery_cycles), b.cycleCount?.toString() ?: stringResource(R.string.not_supported))
            StatRow(stringResource(R.string.battery_charge_counter), b.chargeCounterMah?.let { stringResource(R.string.value_mah, it) } ?: dash)
            StatRow(
                stringResource(R.string.battery_estimated_capacity),
                b.estimatedCapacityMah?.let { stringResource(R.string.value_mah, it) } ?: stringResource(R.string.battery_capacity_unknown),
            )
            val est = b.estimatedCapacityMah
            if (designCapacity > 0) {
                StatRow(stringResource(R.string.battery_design_capacity), stringResource(R.string.value_mah, designCapacity))
                if (est != null) {
                    val health = (est * 100f / designCapacity).roundToInt().coerceIn(0, 150)
                    StatRow(stringResource(R.string.battery_capacity_health), "$health%", valueColor = if (health >= 80) OptimaColors.Accent2 else OptimaColors.Warning)
                }
            }
            Text(stringResource(R.string.battery_capacity_note), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            TextButton(onClick = onSetCapacity) {
                Text(stringResource(R.string.battery_set_design), color = OptimaColors.Accent)
            }
        }
    }
}

@Composable
private fun BatteryCharts(day: List<MetricSample>) {
    OptimaCard {
        Text(stringResource(R.string.history_24h), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.battery_level_chart), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
        LineChart(
            day.map { it.batteryLevel.toFloat() }, height = 100.dp, minY = 0f, maxY = 100f, color = OptimaColors.Accent2,
            emptyText = stringResource(R.string.chart_need_history), topLabel = "100%", bottomLabel = "0%",
            startLabel = day.firstOrNull()?.let { formatTime(it.timestamp) }, endLabel = day.lastOrNull()?.let { formatTime(it.timestamp) },
        )
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.battery_temp_chart), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
        val temps = day.mapNotNull { it.batteryTempC }
        LineChart(
            temps, height = 90.dp, color = OptimaColors.Warning, emptyText = stringResource(R.string.chart_need_history),
            topLabel = temps.maxOrNull()?.let { formatTemp(it) }, bottomLabel = temps.minOrNull()?.let { formatTemp(it) },
        )
    }
}

@Composable
private fun StatsCard(stats: BatteryStats?) {
    OptimaCard {
        Text(stringResource(R.string.battery_stats_7d), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        if (stats == null || !stats.hasEnoughData) {
            Text(stringResource(R.string.battery_stats_collecting), style = MaterialTheme.typography.bodySmall)
        } else {
            StatsRows(stats)
        }
    }
}

@Composable
private fun StatsRows(stats: BatteryStats) {
    Column {
        StatRow(stringResource(R.string.battery_sessions), "${stats.chargeSessions.size}")
        StatRow(stringResource(R.string.battery_avg_charge_speed), stats.avgChargeSpeed?.let { stringResource(R.string.value_pct_per_hour, formatDecimal(it)) } ?: "—")
        StatRow(stringResource(R.string.battery_avg_drain), stats.avgDischargeRate?.let { stringResource(R.string.value_pct_per_hour, formatDecimal(it)) } ?: "—")
        StatRow(stringResource(R.string.battery_full_charges), "${stats.chargedToFullCount}")
        StatRow(stringResource(R.string.battery_deep_discharges), "${stats.deepDischargeCount}")
        StatRow(stringResource(R.string.battery_max_temp), formatTemp(stats.maxTempC))
        StatRow(stringResource(R.string.battery_max_charging_temp), formatTemp(stats.maxChargingTempC))
        StatRow(stringResource(R.string.battery_samples), "${stats.sampleCount}")
    }
}

@Composable
fun DesignCapacityDialog(current: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var text by remember { mutableStateOf(if (current > 0) current.toString() else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OptimaColors.CardHigh,
        title = { Text(stringResource(R.string.battery_set_design)) },
        text = {
            Column {
                Text(stringResource(R.string.battery_design_hint), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter { it.isDigit() }.take(5) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    suffix = { Text("mAh") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OptimaColors.Accent,
                        unfocusedBorderColor = OptimaColors.Stroke,
                        cursorColor = OptimaColors.Accent,
                    ),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.toIntOrNull() ?: 0) }) { Text(stringResource(R.string.action_save), color = OptimaColors.Accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = OptimaColors.TextSecondary) }
        },
    )
}
