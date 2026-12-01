package com.optima.optimizer.ui.performance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.optima.optimizer.core.SystemIntents
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.CpuInfo
import com.optima.optimizer.domain.model.DeviceSnapshot
import com.optima.optimizer.domain.model.MemoryInfo
import com.optima.optimizer.domain.model.MetricSample
import com.optima.optimizer.domain.model.ThermalInfo
import com.optima.optimizer.domain.model.ThermalStatus
import com.optima.optimizer.ui.common.AppIcon
import com.optima.optimizer.ui.common.bytes
import com.optima.optimizer.ui.common.formatFreq
import com.optima.optimizer.ui.common.formatTemp
import com.optima.optimizer.ui.common.formatTime
import com.optima.optimizer.ui.common.percent
import com.optima.optimizer.ui.common.rememberAppLabel
import com.optima.optimizer.ui.components.BarChart
import com.optima.optimizer.ui.components.CircularGauge
import com.optima.optimizer.ui.components.InfoBanner
import com.optima.optimizer.ui.components.LineChart
import com.optima.optimizer.ui.components.LinearMeter
import com.optima.optimizer.ui.components.ListRow
import com.optima.optimizer.ui.components.LoadingBox
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.SecondaryButton
import com.optima.optimizer.ui.components.SectionTitle
import com.optima.optimizer.ui.components.StatRow
import com.optima.optimizer.ui.components.Tone
import com.optima.optimizer.ui.dashboard.thermalStatusLabel
import com.optima.optimizer.ui.theme.NumberStyle
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LIVE_POINTS = 60

data class LiveHistory(val ram: List<Float> = emptyList(), val cpu: List<Float> = emptyList(), val temp: List<Float> = emptyList())

data class SystemState(
    val snapshot: DeviceSnapshot? = null,
    val live: LiveHistory = LiveHistory(),
    val day: List<MetricSample> = emptyList(),
    val recentApps: List<Pair<String, Long>>? = null,
)

class SystemMonitorViewModel(private val c: AppContainer) : ViewModel() {

    private val live = MutableStateFlow(LiveHistory())
    private val recent = MutableStateFlow<List<Pair<String, Long>>?>(null)

    private val snapshot = c.deviceRepository.observe(2_000)
        .onEach { s ->
            live.update { h ->
                LiveHistory(
                    ram = (h.ram + s.memory.usedFraction * 100f).takeLast(LIVE_POINTS),
                    cpu = s.cpu.frequencyLoad?.let { (h.cpu + it * 100f).takeLast(LIVE_POINTS) } ?: h.cpu,
                    temp = (s.thermal.batteryTempC ?: s.battery.temperatureC)?.let { (h.temp + it).takeLast(LIVE_POINTS) } ?: h.temp,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val day = c.historyRepository.observeSamples(System.currentTimeMillis() - 24 * 3_600_000L)

    val state: StateFlow<SystemState> = combine(snapshot, live, day, recent) { s, l, d, r -> SystemState(s, l, d, r) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SystemState())

    fun refreshRecentApps() {
        viewModelScope.launch {
            recent.value = withContext(Dispatchers.IO) { c.usageReader.recentlyActive() }
        }
    }
}

@Composable
fun SystemContent(vm: SystemMonitorViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshRecentApps() }
    val s = state.snapshot

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (s == null) {
            item { LoadingBox(stringResource(R.string.loading_metrics)) }
            return@LazyColumn
        }
        item(key = "ram") { RamCard(s.memory, state.live.ram) }
        item(key = "cpu") { CpuCard(s.cpu, state.live.cpu) }
        item(key = "thermal") { ThermalCard(s.thermal, state.live.temp) }
        item(key = "booster") { NoBoosterCard(state.recentApps) }
        item(key = "day") { DayHistoryCard(state.day) }
    }
}

@Composable
private fun RamCard(m: MemoryInfo, history: List<Float>) {
    OptimaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularGauge(m.usedFraction, 104.dp, 10.dp, colors = listOf(OptimaColors.forUsage(m.usedFraction), OptimaColors.Accent)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(percent(m.usedFraction), style = MaterialTheme.typography.titleLarge.merge(NumberStyle))
                    Text("RAM", style = MaterialTheme.typography.labelSmall, color = OptimaColors.TextSecondary)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ram_title), style = MaterialTheme.typography.titleMedium)
                StatRow(stringResource(R.string.ram_used), bytes(m.usedBytes))
                StatRow(stringResource(R.string.ram_available), bytes(m.availableBytes), valueColor = OptimaColors.Accent2)
                StatRow(stringResource(R.string.ram_total), bytes(m.totalBytes))
            }
        }
        StatRow(stringResource(R.string.ram_threshold), bytes(m.thresholdBytes))
        val swapTotal = m.swapTotalBytes
        if (swapTotal != null) {
            StatRow(stringResource(R.string.ram_swap), stringResource(R.string.value_of_total, bytes(swapTotal - (m.swapFreeBytes ?: 0)), bytes(swapTotal)))
        }
        if (m.isLowMemory) {
            Text(stringResource(R.string.ram_low_memory), style = MaterialTheme.typography.bodySmall, color = OptimaColors.Danger)
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.live_2min), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
        LineChart(history, height = 100.dp, minY = 0f, maxY = 100f, emptyText = stringResource(R.string.chart_collecting), topLabel = "100%", bottomLabel = "0%")
    }
}

@Composable
private fun CpuCard(cpu: CpuInfo, history: List<Float>) {
    OptimaCard {
        Text(stringResource(R.string.cpu_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        StatRow(stringResource(R.string.cpu_soc), cpu.socName ?: cpu.hardware ?: "—")
        StatRow(stringResource(R.string.cpu_cores), "${cpu.coreCount}")
        if (cpu.clusters.isNotEmpty()) {
            StatRow(stringResource(R.string.cpu_clusters), cpu.clusters.joinToString(" + ") { "${it.coreCount}×${formatFreq(it.maxFreqKhz)}" })
        }
        StatRow(stringResource(R.string.cpu_abi), cpu.abis.firstOrNull() ?: "—")
        cpu.governor?.let { StatRow(stringResource(R.string.cpu_governor), it) }

        val load = cpu.frequencyLoad
        if (load != null) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.cpu_freq_load), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary, modifier = Modifier.weight(1f))
                Text(percent(load), style = MaterialTheme.typography.titleSmall.merge(NumberStyle))
            }
            Spacer(Modifier.height(6.dp))
            LinearMeter(load, color = OptimaColors.forUsage(load))
            Spacer(Modifier.height(12.dp))
            BarChart(
                values = cpu.cores.map { it.frequencyLoad },
                labels = cpu.cores.map { core -> core.curFreqKhz?.let { "${it / 1000}" } ?: "off" },
            )
            Text(stringResource(R.string.cpu_bars_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(10.dp))
            LineChart(history, height = 90.dp, minY = 0f, maxY = 100f, emptyText = stringResource(R.string.chart_collecting), color = OptimaColors.Accent2)
        } else {
            Spacer(Modifier.height(10.dp))
            InfoBanner(
                title = stringResource(R.string.cpu_freq_unavailable_title),
                text = stringResource(R.string.cpu_freq_unavailable_text),
                tone = Tone.INFO,
            )
        }
        Text(stringResource(R.string.cpu_load_note), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun ThermalCard(t: ThermalInfo, history: List<Float>) {
    OptimaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.thermal_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                thermalStatusLabel(t.status),
                style = MaterialTheme.typography.labelLarge,
                color = when {
                    t.status == ThermalStatus.UNSUPPORTED -> OptimaColors.TextSecondary
                    t.status.level >= ThermalStatus.MODERATE.level -> OptimaColors.Danger
                    t.status.level >= ThermalStatus.LIGHT.level -> OptimaColors.Warning
                    else -> OptimaColors.Accent2
                },
            )
        }
        StatRow(stringResource(R.string.thermal_battery), formatTemp(t.batteryTempC), valueColor = OptimaColors.forTemperature(t.batteryTempC))
        val headroom = t.headroom
        if (headroom != null) {
            StatRow(stringResource(R.string.thermal_headroom), percent(headroom.coerceIn(0f, 1f)))
            LinearMeter(headroom.coerceIn(0f, 1f), color = if (headroom > 0.8f) OptimaColors.Danger else OptimaColors.Accent2)
            Text(stringResource(R.string.thermal_headroom_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }
        if (t.sensors.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.thermal_sensors), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
            t.sensors.forEach { StatRow(it.name, formatTemp(it.temperatureC), valueColor = OptimaColors.forTemperature(it.temperatureC)) }
        } else {
            Text(stringResource(R.string.thermal_sensors_unavailable), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(8.dp))
        LineChart(history, height = 90.dp, emptyText = stringResource(R.string.chart_collecting), color = OptimaColors.Warning)
    }
}

@Composable
private fun NoBoosterCard(recent: List<Pair<String, Long>>?) {
    val context = LocalContext.current
    OptimaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.booster_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.booster_text), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        when {
            recent == null -> SecondaryButton(
                stringResource(R.string.cache_grant_usage),
                { SystemIntents.open(context, SystemIntents.usageAccess()) },
                small = true,
            )
            recent.isEmpty() -> Text(stringResource(R.string.booster_no_recent), style = MaterialTheme.typography.bodySmall)
            else -> {
                Text(stringResource(R.string.booster_recent), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
                recent.forEach { (pkg, time) ->
                    ListRow(
                        title = rememberAppLabel(pkg),
                        subtitle = stringResource(R.string.booster_last_used, formatTime(time)),
                        leading = { AppIcon(pkg, 36.dp) },
                        trailing = {
                            Text(stringResource(R.string.action_stop), style = MaterialTheme.typography.labelLarge, color = OptimaColors.Accent)
                        },
                        onClick = { SystemIntents.open(context, SystemIntents.appDetails(pkg)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DayHistoryCard(samples: List<MetricSample>) {
    OptimaCard {
        Text(stringResource(R.string.history_24h), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.metric_ram), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
        LineChart(
            samples.map { it.ramUsedFraction * 100f }, height = 90.dp, minY = 0f, maxY = 100f,
            emptyText = stringResource(R.string.chart_need_history),
            startLabel = samples.firstOrNull()?.let { formatTime(it.timestamp) },
            endLabel = samples.lastOrNull()?.let { formatTime(it.timestamp) },
        )
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.metric_temperature), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
        val temps = samples.mapNotNull { it.batteryTempC }
        LineChart(
            temps, height = 90.dp, color = OptimaColors.Warning,
            emptyText = stringResource(R.string.chart_need_history),
            topLabel = temps.maxOrNull()?.let { formatTemp(it) },
            bottomLabel = temps.minOrNull()?.let { formatTemp(it) },
        )
    }
}
