package com.optima.optimizer.ui.cleaner

import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.optima.optimizer.R
import com.optima.optimizer.core.SystemIntents
import com.optima.optimizer.domain.model.DuplicateGroup
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.model.JunkType
import com.optima.optimizer.domain.model.ScanProgress
import com.optima.optimizer.domain.model.ScanReport
import com.optima.optimizer.domain.model.ScanStage
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.model.StorageInfo
import com.optima.optimizer.ui.common.DeletionHost
import com.optima.optimizer.ui.common.bytes
import com.optima.optimizer.ui.common.formatDate
import com.optima.optimizer.ui.common.formatDateTime
import com.optima.optimizer.ui.common.formatDuration
import com.optima.optimizer.ui.common.percent
import com.optima.optimizer.ui.common.resolve
import com.optima.optimizer.ui.components.CircularGauge
import com.optima.optimizer.ui.components.IconBadge
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.OptimaCheckbox
import com.optima.optimizer.ui.components.PrimaryButton
import com.optima.optimizer.ui.components.SecondaryButton
import com.optima.optimizer.ui.components.SectionTitle
import com.optima.optimizer.ui.components.StatRow
import com.optima.optimizer.ui.theme.NumberStyle
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons

private const val MAX_ROWS = 200

private val sectionOrder = listOf(
    JunkType.TEMP_FILES, JunkType.THUMBNAILS, JunkType.LOG_FILES, JunkType.APK_FILES,
    JunkType.OLD_DOWNLOADS, JunkType.LARGE_FILES,
)

@Composable
fun ScannerContent(vm: ScannerViewModel, autoScan: Boolean, snackbar: SnackbarHostState) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var autoConsumed by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(autoScan, state.access) {
        if (autoScan && !autoConsumed && state.access != StorageAccessLevel.NONE) {
            autoConsumed = true
            vm.startScan()
        }
    }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        vm.messageShown()
        snackbar.showSnackbar(context.resolve(message))
    }
    DeletionHost(vm.deletion, snackbar)

    val cacheLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        vm.endSystemCacheClear(result.resultCode == Activity.RESULT_OK)
    }

    Box(Modifier.fillMaxSize()) {
        val report = state.report
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (state.selectionCount > 0) 110.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.access != StorageAccessLevel.FULL) {
                item(key = "access") { StorageAccessSection(state.access, vm::refreshAccess) }
            }
            when {
                state.scanning -> item(key = "progress") { ScanProgressCard(state.progress, vm::cancelScan) }
                report == null -> item(key = "prescan") {
                    PreScanCard(state.storage, enabled = state.access != StorageAccessLevel.NONE, onStart = vm::startScan)
                }
                else -> {
                    item(key = "summary") { ReportSummary(report, vm::startScan) }

                    sectionOrder.forEach { type ->
                        val section = report.section(type) ?: return@forEach
                        if (section.items.isEmpty()) return@forEach
                        val key = type.name
                        val ids = section.items.map { it.id }
                        item(key = "h_$key") {
                            SectionHeader(
                                type = type,
                                count = section.items.size,
                                sizeBytes = section.totalBytes,
                                allSelected = state.selected.containsAll(ids),
                                expanded = key in state.expanded,
                                onToggleAll = { vm.toggleSection(type) },
                                onExpand = { vm.toggleExpanded(key) },
                            )
                        }
                        if (key in state.expanded) {
                            items(section.items.take(MAX_ROWS), key = { "${key}_${it.id}" }) { file ->
                                FileRow(file, file.id in state.selected, { vm.toggle(file.id) }, { openFile(context, file) })
                            }
                            if (section.items.size > MAX_ROWS) {
                                item(key = "more_$key") { MoreRow(section.items.size - MAX_ROWS) }
                            }
                        }
                    }

                    if (report.duplicates.isNotEmpty()) {
                        val dupIds = report.duplicates.flatMap { g -> g.files.filter { it.id != g.suggestedKeep.id }.map { it.id } }
                        item(key = "h_dup") {
                            SectionHeader(
                                type = JunkType.DUPLICATES,
                                count = report.duplicates.size,
                                sizeBytes = report.duplicateWastedBytes,
                                allSelected = dupIds.isNotEmpty() && state.selected.containsAll(dupIds),
                                expanded = "DUP" in state.expanded,
                                onToggleAll = vm::toggleDuplicates,
                                onExpand = { vm.toggleExpanded("DUP") },
                            )
                        }
                        if ("DUP" in state.expanded) {
                            itemsIndexed(report.duplicates.take(MAX_ROWS), key = { i, g -> "dup_${i}_${g.fingerprint}" }) { _, group ->
                                DuplicateGroupCard(group, state.selected, vm::toggle) { openFile(context, it) }
                            }
                        }
                    }

                    if (report.emptyFolders.isNotEmpty()) {
                        item(key = "h_empty") {
                            SectionHeader(
                                type = JunkType.EMPTY_FOLDERS,
                                count = report.emptyFolders.size,
                                sizeBytes = null,
                                allSelected = state.selectedFolders.containsAll(report.emptyFolders),
                                expanded = "EMPTY" in state.expanded,
                                onToggleAll = vm::toggleAllFolders,
                                onExpand = { vm.toggleExpanded("EMPTY") },
                            )
                        }
                        if ("EMPTY" in state.expanded) {
                            items(report.emptyFolders.take(MAX_ROWS), key = { "empty_$it" }) { path ->
                                FolderRow(path, path in state.selectedFolders) { vm.toggleFolder(path) }
                            }
                        }
                    }

                    val notFound = (sectionOrder.filter { (report.section(it)?.items?.isEmpty() ?: true) } +
                        listOfNotNull(JunkType.DUPLICATES.takeIf { report.duplicates.isEmpty() }))
                    if (notFound.isNotEmpty()) {
                        item(key = "clean") { NothingFoundRow(notFound, report.accessLevel) }
                    }

                    item(key = "cache") {
                        CacheCard(
                            report = report,
                            hasUsageAccess = state.hasUsageAccess,
                            canSystemClear = Build.VERSION.SDK_INT >= 30 && state.access == StorageAccessLevel.FULL,
                            onClearOwn = vm::clearOwnCache,
                            onSystemClear = {
                                vm.beginSystemCacheClear()
                                try {
                                    cacheLauncher.launch(SystemIntents.clearAllAppsCache())
                                } catch (e: Exception) {
                                    vm.endSystemCacheClear(false)
                                }
                            },
                            onOpenStorage = {
                                SystemIntents.open(context, SystemIntents.manageStorage(), SystemIntents.storageSettings())
                            },
                            onGrantUsage = { SystemIntents.open(context, SystemIntents.usageAccess()) },
                        )
                    }
                }
            }
        }

        if (state.selectionCount > 0 && !state.scanning) {
            SelectionBar(
                count = state.selectionCount,
                selectedBytes = state.selectedBytes,
                onClear = vm::clearSelection,
                onDelete = vm::deleteSelected,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun PreScanCard(storage: StorageInfo?, enabled: Boolean, onStart: () -> Unit) {
    OptimaCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (storage != null) {
                CircularGauge(storage.usedFraction, 170.dp, 14.dp, colors = listOf(OptimaColors.forUsage(storage.usedFraction), OptimaColors.Accent2)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(percent(storage.usedFraction), style = MaterialTheme.typography.displayMedium.merge(NumberStyle))
                        Text(stringResource(R.string.storage_used), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.value_free_of_total, bytes(storage.freeBytes), bytes(storage.totalBytes)),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.scanner_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = OptimaColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            PrimaryButton(stringResource(R.string.scanner_start), onStart, Modifier.fillMaxWidth(), icon = OptimaIcons.Search, enabled = enabled)
        }
    }
}

@Composable
private fun ScanProgressCard(progress: ScanProgress?, onCancel: () -> Unit) {
    val fraction = progress?.fraction ?: 0f
    OptimaCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(8.dp))
            CircularGauge(fraction, 190.dp, 14.dp) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(percent(fraction), style = MaterialTheme.typography.displayMedium.merge(NumberStyle))
                    Text(
                        stringResource(R.string.scanner_files_indexed, progress?.filesIndexed ?: 0),
                        style = MaterialTheme.typography.labelMedium,
                        color = OptimaColors.TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(
                    when (progress?.stage ?: ScanStage.INDEXING) {
                        ScanStage.INDEXING -> R.string.stage_indexing
                        ScanStage.ANALYZING -> R.string.stage_analyzing
                        ScanStage.DUPLICATES -> R.string.stage_duplicates
                        ScanStage.CACHE -> R.string.stage_cache
                        ScanStage.DONE -> R.string.stage_done
                    }
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(16.dp))
            SecondaryButton(stringResource(R.string.action_cancel), onCancel)
        }
    }
}

@Composable
private fun ReportSummary(report: ScanReport, onRescan: () -> Unit) {
    OptimaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.scanner_reclaimable), style = MaterialTheme.typography.labelMedium, color = OptimaColors.TextSecondary)
                Text(bytes(report.reclaimableBytes), style = MaterialTheme.typography.displayMedium.merge(NumberStyle), color = OptimaColors.Accent2)
            }
            IconBadge(OptimaIcons.Clean, OptimaColors.Accent2, 52.dp)
        }
        Spacer(Modifier.height(8.dp))
        StatRow(stringResource(R.string.scanner_files_checked), "${report.filesIndexed}")
        StatRow(stringResource(R.string.scanner_duration), formatDuration(report.durationMs))
        StatRow(stringResource(R.string.scanner_scanned_at), formatDateTime(report.timestamp))
        if (report.accessLevel == StorageAccessLevel.MEDIA_ONLY) {
            Text(stringResource(R.string.scanner_media_only_note), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(10.dp))
        SecondaryButton(stringResource(R.string.scanner_rescan), onRescan, Modifier.fillMaxWidth(), icon = OptimaIcons.Refresh, small = true)
    }
}

@Composable
private fun SectionHeader(
    type: JunkType,
    count: Int,
    sizeBytes: Long?,
    allSelected: Boolean,
    expanded: Boolean,
    onToggleAll: () -> Unit,
    onExpand: () -> Unit,
) {
    OptimaCard(onClick = onExpand, contentPadding = PaddingValues(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(junkIcon(type), if (type == JunkType.LARGE_FILES) OptimaColors.Warning else OptimaColors.Accent, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(junkTitle(type)), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (sizeBytes != null) stringResource(R.string.count_and_size, count, bytes(sizeBytes)) else stringResource(R.string.count_only, count),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (expanded) {
                    Text(stringResource(junkDescription(type)), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                }
            }
            Icon(
                OptimaIcons.Chevron, null, tint = OptimaColors.TextTertiary,
                modifier = Modifier.rotate(if (expanded) 90f else 0f),
            )
            OptimaCheckbox(allSelected, { onToggleAll() })
        }
    }
}

@Composable
fun FileRow(file: FileItem, selected: Boolean, onToggle: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OptimaCheckbox(selected, { onToggle() })
        IconBadge(categoryIcon(file.category), categoryColor(file.category), 34.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(file.relativeFolder.ifEmpty { "/" }, if (file.lastModified > 0) formatDate(file.lastModified) else "")
                    .filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text(bytes(file.sizeBytes), style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = OptimaColors.TextSecondary)
        IconButton(onClick = onOpen) { Icon(OptimaIcons.Open, stringResource(R.string.action_open), tint = OptimaColors.TextTertiary, modifier = Modifier.size(18.dp)) }
    }
}

@Composable
private fun DuplicateGroupCard(group: DuplicateGroup, selected: Set<String>, onToggle: (String) -> Unit, onOpen: (FileItem) -> Unit) {
    OptimaCard(contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp), color = OptimaColors.Background) {
        Text(
            stringResource(
                if (group.confirmed) R.string.dup_group_confirmed else R.string.dup_group_probable,
                group.files.size, bytes(group.sizeBytes),
            ),
            style = MaterialTheme.typography.labelMedium,
            color = if (group.confirmed) OptimaColors.Accent2 else OptimaColors.Warning,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        group.files.forEach { file ->
            Column {
                FileRow(file, file.id in selected, { onToggle(file.id) }, { onOpen(file) })
                if (file.id == group.suggestedKeep.id) {
                    Text(
                        stringResource(R.string.dup_original),
                        style = MaterialTheme.typography.labelSmall,
                        color = OptimaColors.Accent2,
                        modifier = Modifier.padding(start = 96.dp, bottom = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderRow(path: String, selected: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OptimaCheckbox(selected, { onToggle() })
        IconBadge(OptimaIcons.Folder, OptimaColors.TextSecondary, 34.dp)
        Spacer(Modifier.width(10.dp))
        Text(path, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MoreRow(count: Int) {
    Text(
        stringResource(R.string.more_items, count),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.fillMaxWidth().padding(8.dp),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun NothingFoundRow(types: List<JunkType>, access: StorageAccessLevel) {
    val names = types.map { stringResource(junkTitle(it)) }.joinToString(", ")
    Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
        Text(stringResource(R.string.scanner_nothing_found, names), style = MaterialTheme.typography.bodySmall)
        if (access != StorageAccessLevel.FULL) {
            Text(stringResource(R.string.scanner_temp_need_full), style = MaterialTheme.typography.bodySmall, color = OptimaColors.TextTertiary)
        }
    }
}

@Composable
private fun CacheCard(
    report: ScanReport,
    hasUsageAccess: Boolean,
    canSystemClear: Boolean,
    onClearOwn: () -> Unit,
    onSystemClear: () -> Unit,
    onOpenStorage: () -> Unit,
    onGrantUsage: () -> Unit,
) {
    Column {
        SectionTitle(stringResource(R.string.cache_title))
        Spacer(Modifier.height(6.dp))
        OptimaCard {
            StatRow(stringResource(R.string.cache_own), bytes(report.ownCacheBytes))
            SecondaryButton(
                stringResource(R.string.cache_clear_own), onClearOwn, Modifier.fillMaxWidth(),
                small = true, enabled = report.ownCacheBytes > 0,
            )
            Spacer(Modifier.height(12.dp))
            val other = report.otherAppsCacheBytes
            StatRow(stringResource(R.string.cache_other), if (other != null) bytes(other) else "—")
            Text(stringResource(R.string.cache_other_note), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            when {
                !hasUsageAccess -> SecondaryButton(stringResource(R.string.cache_grant_usage), onGrantUsage, Modifier.fillMaxWidth(), small = true)
                canSystemClear -> PrimaryButton(stringResource(R.string.cache_system_clear), onSystemClear, Modifier.fillMaxWidth(), small = true)
                else -> SecondaryButton(stringResource(R.string.cache_open_storage), onOpenStorage, Modifier.fillMaxWidth(), small = true)
            }
        }
    }
}

@Composable
fun SelectionBar(count: Int, selectedBytes: Long, onClear: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(12.dp),
        shape = MaterialTheme.shapes.large,
        color = OptimaColors.CardHigh,
        border = BorderStroke(1.dp, OptimaColors.Stroke),
        shadowElevation = 8.dp,
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.selected_count, count), style = MaterialTheme.typography.titleSmall)
                Text(bytes(selectedBytes), style = MaterialTheme.typography.bodySmall.merge(NumberStyle))
            }
            TextButton(onClick = onClear) { Text(stringResource(R.string.action_clear), color = OptimaColors.TextSecondary) }
            PrimaryButton(stringResource(R.string.action_delete), onDelete, icon = OptimaIcons.Delete, small = true, color = OptimaColors.Danger)
        }
    }
}
