@file:OptIn(ExperimentalMaterial3Api::class)

package com.optima.optimizer.ui.apps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.optima.optimizer.R
import com.optima.optimizer.core.SystemIntents
import com.optima.optimizer.data.apps.AppsRepositoryImpl
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.AppFilter
import com.optima.optimizer.domain.model.AppInfo
import com.optima.optimizer.domain.model.AppSort
import com.optima.optimizer.ui.common.AppIcon
import com.optima.optimizer.ui.common.bytes
import com.optima.optimizer.ui.common.formatDate
import com.optima.optimizer.ui.components.InfoBanner
import com.optima.optimizer.ui.components.ListRow
import com.optima.optimizer.ui.components.LoadingBox
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.OptimaChip
import com.optima.optimizer.ui.components.PrimaryButton
import com.optima.optimizer.ui.components.SecondaryButton
import com.optima.optimizer.ui.components.StatRow
import com.optima.optimizer.ui.components.Tone
import com.optima.optimizer.ui.theme.NumberStyle
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppsState(
    val loading: Boolean = true,
    val apps: List<AppInfo> = emptyList(),
    val filter: AppFilter = AppFilter.USER,
    val sort: AppSort = AppSort.NAME,
    val query: String = "",
    val onlyUnused: Boolean = false,
    val hasUsageAccess: Boolean = false,
    val now: Long = System.currentTimeMillis(),
) {
    val visible: List<AppInfo>
        get() {
            val q = query.trim().lowercase()
            val list = apps.filter { a ->
                when (filter) {
                    AppFilter.USER -> !a.isSystem
                    AppFilter.SYSTEM -> a.isSystem
                    AppFilter.ALL -> true
                } && (q.isEmpty() || a.label.lowercase().contains(q) || a.packageName.contains(q)) &&
                    (!onlyUnused || AppsRepositoryImpl.isUnused(a, now))
            }
            return when (sort) {
                AppSort.NAME -> list.sortedBy { it.label.lowercase() }
                AppSort.SIZE -> list.sortedByDescending { it.totalBytes }
                AppSort.INSTALL_DATE -> list.sortedByDescending { it.firstInstallTime }
                AppSort.LAST_USED -> list.sortedBy { it.lastUsedTime ?: Long.MAX_VALUE }
            }
        }
}

class AppsViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(AppsState())
    val state: StateFlow<AppsState> = _state.asStateFlow()
    private var loadedAt = 0L

    fun load(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - loadedAt < 3_000) return
        loadedAt = now
        viewModelScope.launch {
            _state.update { it.copy(loading = it.apps.isEmpty(), hasUsageAccess = c.hasUsageAccess()) }
            val apps = c.appsRepository.loadApps()
            c.updateAppsSummary(AppsRepositoryImpl.summarize(apps, now))
            _state.update { it.copy(loading = false, apps = apps, now = now) }
        }
    }

    fun setFilter(f: AppFilter) = _state.update { it.copy(filter = f) }
    fun setSort(s: AppSort) = _state.update { it.copy(sort = s) }
    fun setQuery(q: String) = _state.update { it.copy(query = q) }
    fun setOnlyUnused(v: Boolean) = _state.update { it.copy(onlyUnused = v, filter = if (v) AppFilter.USER else it.filter) }
}

@Composable
fun AppManagerContent(vm: AppsViewModel, initialFilter: String) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selected by remember { mutableStateOf<AppInfo?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    var filterApplied by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }
    LaunchedEffect(initialFilter) {
        if (!filterApplied && initialFilter == "unused") {
            filterApplied = true
            vm.setOnlyUnused(true)
            vm.setSort(AppSort.LAST_USED)
        }
    }

    val visible = state.visible
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!state.hasUsageAccess) {
            item(key = "usage") {
                InfoBanner(
                    title = stringResource(R.string.usage_banner_title),
                    text = stringResource(R.string.usage_banner_text),
                    tone = Tone.INFO,
                    actionLabel = stringResource(R.string.action_grant),
                    onAction = { SystemIntents.open(context, SystemIntents.usageAccess()) },
                )
            }
        }
        item(key = "search") {
            OutlinedTextField(
                value = state.query,
                onValueChange = vm::setQuery,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.apps_search)) },
                leadingIcon = { Icon(OptimaIcons.Search, null, tint = OptimaColors.TextSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OptimaColors.Accent,
                    unfocusedBorderColor = OptimaColors.Stroke,
                    focusedContainerColor = OptimaColors.Card,
                    unfocusedContainerColor = OptimaColors.Card,
                    cursorColor = OptimaColors.Accent,
                ),
            )
        }
        item(key = "filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { OptimaChip(stringResource(R.string.apps_filter_user), state.filter == AppFilter.USER && !state.onlyUnused, { vm.setOnlyUnused(false); vm.setFilter(AppFilter.USER) }) }
                item { OptimaChip(stringResource(R.string.apps_filter_system), state.filter == AppFilter.SYSTEM, { vm.setOnlyUnused(false); vm.setFilter(AppFilter.SYSTEM) }) }
                item { OptimaChip(stringResource(R.string.apps_filter_all), state.filter == AppFilter.ALL, { vm.setOnlyUnused(false); vm.setFilter(AppFilter.ALL) }) }
                if (state.hasUsageAccess) {
                    item { OptimaChip(stringResource(R.string.apps_filter_unused), state.onlyUnused, { vm.setOnlyUnused(!state.onlyUnused) }) }
                }
                item {
                    Box {
                        OptimaChip(stringResource(sortLabel(state.sort)), true, { sortMenu = true }, icon = OptimaIcons.Sort)
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            AppSort.entries.filter { it != AppSort.LAST_USED || state.hasUsageAccess }.forEach { s ->
                                DropdownMenuItem(text = { Text(stringResource(sortLabel(s))) }, onClick = { vm.setSort(s); sortMenu = false })
                            }
                        }
                    }
                }
            }
        }
        when {
            state.loading -> item(key = "loading") { LoadingBox(stringResource(R.string.apps_loading)) }
            visible.isEmpty() -> item(key = "empty") {
                Text(stringResource(R.string.apps_empty), style = MaterialTheme.typography.bodyMedium, color = OptimaColors.TextSecondary, modifier = Modifier.padding(16.dp))
            }
            else -> {
                item(key = "count") {
                    Text(
                        stringResource(R.string.apps_count, visible.size, bytes(visible.sumOf { it.totalBytes })),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                items(visible, key = { it.packageName }) { app -> AppRow(app, state.now) { selected = app } }
            }
        }
    }

    selected?.let { app -> AppDetailSheet(app, onDismiss = { selected = null }) }
}

private fun sortLabel(s: AppSort): Int = when (s) {
    AppSort.NAME -> R.string.sort_by_name
    AppSort.SIZE -> R.string.sort_by_size
    AppSort.INSTALL_DATE -> R.string.sort_install_date
    AppSort.LAST_USED -> R.string.sort_last_used
}

@Composable
private fun AppRow(app: AppInfo, now: Long, onClick: () -> Unit) {
    val lastUsed = app.lastUsedTime
    val subtitle = buildString {
        append(bytes(app.totalBytes))
        append(" · ")
        when {
            lastUsed == null -> append(stringResource(R.string.apps_installed, formatDate(app.firstInstallTime)))
            lastUsed == 0L -> append(stringResource(R.string.apps_not_used_recently))
            else -> append(stringResource(R.string.apps_last_used, formatDate(lastUsed)))
        }
        if (AppsRepositoryImpl.isUnused(app, now)) {
            append(" · ")
            append(stringResource(R.string.apps_unused_badge))
        }
    }
    OptimaCard(onClick = onClick, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        ListRow(
            title = app.label,
            subtitle = subtitle,
            leading = { AppIcon(app.packageName, 42.dp) },
            trailing = {
                if (app.isGame) Icon(OptimaIcons.Game, null, tint = OptimaColors.Violet, modifier = Modifier.padding(end = 4.dp))
                Icon(OptimaIcons.Chevron, null, tint = OptimaColors.TextTertiary)
            },
        )
    }
}

@Composable
fun AppDetailSheet(app: AppInfo, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = OptimaColors.CardHigh) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.packageName, 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.label, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(app.packageName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.apps_version, app.versionName ?: "—", app.versionCode), style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(14.dp))
            StatRow(stringResource(R.string.apps_total_size), bytes(app.totalBytes))
            if (app.appBytes != null) {
                StatRow(stringResource(R.string.apps_size_app), bytes(app.appBytes))
                StatRow(stringResource(R.string.apps_size_data), bytes(app.dataBytes ?: 0))
                StatRow(stringResource(R.string.apps_size_cache), bytes(app.cacheBytes ?: 0))
            } else {
                StatRow(stringResource(R.string.apps_size_apk), bytes(app.apkBytes))
                Text(stringResource(R.string.apps_size_note), style = MaterialTheme.typography.bodySmall)
            }
            StatRow(stringResource(R.string.apps_install_date), formatDate(app.firstInstallTime))
            StatRow(stringResource(R.string.apps_update_date), formatDate(app.lastUpdateTime))
            app.lastUsedTime?.let { StatRow(stringResource(R.string.apps_last_used_label), if (it > 0) formatDate(it) else stringResource(R.string.apps_not_used_recently)) }
            StatRow(stringResource(R.string.apps_target_sdk), "${app.targetSdk}")
            StatRow(stringResource(R.string.apps_installer), app.installerPackage ?: stringResource(R.string.apps_installer_unknown))
            StatRow(stringResource(R.string.apps_type), stringResource(if (app.isSystem) R.string.apps_type_system else R.string.apps_type_user))
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (app.isLaunchable) {
                    PrimaryButton(stringResource(R.string.action_open), {
                        SystemIntents.launchApp(context, app.packageName)?.let { SystemIntents.open(context, it) }
                    }, Modifier.weight(1f), small = true, icon = OptimaIcons.Play)
                }
                SecondaryButton(stringResource(R.string.action_settings), {
                    SystemIntents.open(context, SystemIntents.appDetails(app.packageName))
                }, Modifier.weight(1f), small = true, icon = OptimaIcons.Settings)
            }
            Spacer(Modifier.height(8.dp))
            if (app.canUninstall) {
                SecondaryButton(
                    stringResource(if (app.isUpdatedSystem) R.string.apps_uninstall_updates else R.string.action_uninstall),
                    {
                        SystemIntents.open(context, SystemIntents.uninstall(app.packageName))
                        onDismiss()
                    },
                    Modifier.fillMaxWidth(), small = true, icon = OptimaIcons.Delete, color = OptimaColors.Danger,
                )
            } else {
                Text(stringResource(R.string.apps_system_cannot_uninstall), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
