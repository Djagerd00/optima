@file:OptIn(ExperimentalCoroutinesApi::class)

package com.optima.optimizer.ui.history

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.optima.optimizer.R
import com.optima.optimizer.core.SystemIntents
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.CleanupMethod
import com.optima.optimizer.domain.model.CleanupRecord
import com.optima.optimizer.domain.model.MetricSample
import com.optima.optimizer.domain.model.ScanRecord
import com.optima.optimizer.domain.model.WeeklyReport
import com.optima.optimizer.ui.common.bytes
import com.optima.optimizer.ui.common.formatDate
import com.optima.optimizer.ui.common.formatDateTime
import com.optima.optimizer.ui.common.formatDecimal
import com.optima.optimizer.ui.common.formatDuration
import com.optima.optimizer.ui.common.formatTemp
import com.optima.optimizer.ui.common.optimaViewModel
import com.optima.optimizer.ui.common.percent
import com.optima.optimizer.ui.components.DetailScaffold
import com.optima.optimizer.ui.components.EmptyState
import com.optima.optimizer.ui.components.LineChart
import com.optima.optimizer.ui.components.ListRow
import com.optima.optimizer.ui.components.LoadingBox
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.OptimaChip
import com.optima.optimizer.ui.components.SectionTitle
import com.optima.optimizer.ui.components.SegmentedTabs
import com.optima.optimizer.ui.components.StatRow
import com.optima.optimizer.ui.navigation.LocalNavigator
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistoryState(
    val report: WeeklyReport? = null,
    val scans: List<ScanRecord> = emptyList(),
    val cleanups: List<CleanupRecord> = emptyList(),
    val rangeDays: Int = 7,
    val samples: List<MetricSample> = emptyList(),
)

class HistoryViewModel(private val c: AppContainer) : ViewModel() {
    private val range = MutableStateFlow(7)
    private val report = MutableStateFlow<WeeklyReport?>(null)
    private val samples = range.flatMapLatest { days -> c.historyRepository.observeSamples(System.currentTimeMillis() - days * DAY) }

    val state: StateFlow<HistoryState> = combine(
        report, c.historyRepository.observeScans(50), c.historyRepository.observeCleanups(50), range, samples,
    ) { r, s, cl, d, sm -> HistoryState(r, s, cl, d, sm) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryState())

    init {
        viewModelScope.launch { report.value = c.buildWeeklyReport(System.currentTimeMillis()) }
    }

    fun setRange(days: Int) {
        range.value = days
    }

    private companion object {
        const val DAY = 24 * 3_600_000L
    }
}

@Composable
fun HistoryScreen() {
    val vm = optimaViewModel { HistoryViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }

    DetailScaffold(
        title = stringResource(R.string.history_title),
        onBack = navigator::back,
        actions = {
            state.report?.let { r ->
                IconButton(onClick = { shareReport(context, r) }) { Icon(OptimaIcons.Share, stringResource(R.string.action_share)) }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "tabs") {
                SegmentedTabs(
                    listOf(stringResource(R.string.history_tab_report), stringResource(R.string.history_tab_charts), stringResource(R.string.history_tab_log)),
                    tab, { tab = it },
                )
            }
            when (tab) {
                0 -> item(key = "report") {
                    val r = state.report
                    if (r == null) LoadingBox(stringResource(R.string.history_building)) else WeeklyReportCard(r)
                }
                1 -> {
                    item(key = "range") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1 to R.string.range_24h, 7 to R.string.range_7d, 30 to R.string.range_30d).forEach { (d, label) ->
                                OptimaChip(stringResource(label), state.rangeDays == d, { vm.setRange(d) })
                            }
                        }
                    }
                    item(key = "charts") { ChartsCard(state.samples) }
                }
                else -> {
                    item(key = "scans_title") { SectionTitle(stringResource(R.string.history_scans)) }
                    if (state.scans.isEmpty()) {
                        item(key = "scans_empty") { Text(stringResource(R.string.history_no_scans), style = MaterialTheme.typography.bodySmall) }
                    }
                    items(state.scans, key = { "scan_${it.id}" }) { s ->
                        OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                            ListRow(
                                title = formatDateTime(s.timestamp),
                                subtitle = stringResource(
                                    R.string.history_scan_detail, bytes(s.reclaimableBytes), s.filesIndexed,
                                    s.healthScore?.toString() ?: "—",
                                ),
                                icon = OptimaIcons.Search,
                            )
                        }
                    }
                    item(key = "cleanups_title") { SectionTitle(stringResource(R.string.history_cleanups)) }
                    if (state.cleanups.isEmpty()) {
                        item(key = "cleanups_empty") { Text(stringResource(R.string.history_no_cleanups), style = MaterialTheme.typography.bodySmall) }
                    }
                    items(state.cleanups, key = { "clean_${it.id}" }) { cl ->
                        OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                            ListRow(
                                title = formatDateTime(cl.timestamp),
                                subtitle = stringResource(R.string.history_cleanup_detail, stringResource(methodLabel(cl.method)), cl.itemsCount, bytes(cl.freedBytes)),
                                icon = if (cl.method == CleanupMethod.TRASHED) OptimaIcons.Delete else OptimaIcons.DeleteSweep,
                                iconTint = OptimaColors.Accent2,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun methodLabel(m: CleanupMethod): Int = when (m) {
    CleanupMethod.DELETED -> R.string.method_deleted
    CleanupMethod.TRASHED -> R.string.method_trashed
    CleanupMethod.SYSTEM_DIALOG -> R.string.method_system
    CleanupMethod.APP_CACHE -> R.string.method_app_cache
    CleanupMethod.SYSTEM_CACHE -> R.string.method_system_cache
}

@Composable
private fun WeeklyReportCard(r: WeeklyReport) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OptimaCard {
            Text(stringResource(R.string.report_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.report_period, formatDate(r.periodStart), formatDate(r.periodEnd)), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(12.dp))
            Text(bytes(r.freedBytes), style = MaterialTheme.typography.displayMedium, color = OptimaColors.Accent2)
            Text(stringResource(R.string.report_freed), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
            Spacer(Modifier.height(8.dp))
            StatRow(stringResource(R.string.report_scans), "${r.scans}")
            StatRow(stringResource(R.string.report_cleanups), "${r.cleanups}")
            val delta = r.storageFreeDelta
            if (delta != null) {
                StatRow(
                    stringResource(R.string.report_storage_change),
                    (if (delta >= 0) "+" else "−") + bytes(kotlin.math.abs(delta)),
                    valueColor = if (delta >= 0) OptimaColors.Accent2 else OptimaColors.Warning,
                )
            }
        }
        OptimaCard {
            Text(stringResource(R.string.report_health), style = MaterialTheme.typography.titleMedium)
            StatRow(stringResource(R.string.report_avg_temp), formatTemp(r.avgTempC))
            StatRow(stringResource(R.string.report_max_temp), formatTemp(r.maxTempC), valueColor = OptimaColors.forTemperature(r.maxTempC))
            val prev = r.previousAvgTempC
            val avg = r.avgTempC
            if (prev != null && avg != null) {
                val d = avg - prev
                StatRow(stringResource(R.string.report_temp_vs_prev), (if (d >= 0) "+" else "") + formatDecimal(d) + "°C")
            }
            StatRow(stringResource(R.string.report_avg_ram), r.avgRamUsed?.let { percent(it) } ?: "—")
            StatRow(stringResource(R.string.report_avg_drain), r.avgDischargeRate?.let { stringResource(R.string.value_pct_per_hour, formatDecimal(it)) } ?: "—")
            StatRow(stringResource(R.string.report_charges), "${r.chargeSessions}")
            StatRow(stringResource(R.string.report_games), stringResource(R.string.report_games_value, r.gameSessions, formatDuration(r.gameTimeMs)))
            StatRow(stringResource(R.string.report_samples), "${r.sampleCount}")
            if (r.sampleCount == 0) {
                Text(stringResource(R.string.report_no_samples), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun ChartsCard(samples: List<MetricSample>) {
    if (samples.size < 2) {
        EmptyState(OptimaIcons.Insights, stringResource(R.string.history_no_data_title), stringResource(R.string.chart_need_history))
        return
    }
    val start = formatDateTime(samples.first().timestamp)
    val end = formatDateTime(samples.last().timestamp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OptimaCard {
            Text(stringResource(R.string.metric_temperature), style = MaterialTheme.typography.titleMedium)
            val temps = samples.mapNotNull { it.batteryTempC }
            LineChart(
                temps, color = OptimaColors.Warning, emptyText = stringResource(R.string.chart_need_history),
                topLabel = temps.maxOrNull()?.let { formatTemp(it) }, bottomLabel = temps.minOrNull()?.let { formatTemp(it) },
                startLabel = start, endLabel = end,
            )
        }
        OptimaCard {
            Text(stringResource(R.string.history_free_storage), style = MaterialTheme.typography.titleMedium)
            val free = samples.map { it.storageFreeBytes / 1_000_000_000f }
            LineChart(
                free, color = OptimaColors.Accent2, emptyText = stringResource(R.string.chart_need_history),
                topLabel = bytes(samples.maxOf { it.storageFreeBytes }), bottomLabel = bytes(samples.minOf { it.storageFreeBytes }),
                startLabel = start, endLabel = end,
            )
        }
        OptimaCard {
            Text(stringResource(R.string.battery_level_chart), style = MaterialTheme.typography.titleMedium)
            LineChart(
                samples.map { it.batteryLevel.toFloat() }, minY = 0f, maxY = 100f, emptyText = stringResource(R.string.chart_need_history),
                topLabel = "100%", bottomLabel = "0%", startLabel = start, endLabel = end,
            )
        }
        OptimaCard {
            Text(stringResource(R.string.metric_ram), style = MaterialTheme.typography.titleMedium)
            LineChart(
                samples.map { it.ramUsedFraction * 100f }, minY = 0f, maxY = 100f, color = OptimaColors.Violet,
                emptyText = stringResource(R.string.chart_need_history), topLabel = "100%", bottomLabel = "0%",
                startLabel = start, endLabel = end,
            )
        }
    }
}

private fun shareReport(context: Context, r: WeeklyReport) {
    val fmt = { b: Long -> android.text.format.Formatter.formatShortFileSize(context, b) }
    val temp = { t: Float? -> t?.let { String.format(java.util.Locale.getDefault(), "%.1f°C", it) } ?: "—" }
    val text = context.getString(
        R.string.report_share_text,
        fmt(r.freedBytes), r.scans, r.cleanups, temp(r.avgTempC), temp(r.maxTempC), r.chargeSessions, r.sampleCount,
    )
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    SystemIntents.open(context, Intent.createChooser(send, context.getString(R.string.action_share)))
}
