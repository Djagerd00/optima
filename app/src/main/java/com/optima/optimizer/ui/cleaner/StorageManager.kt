package com.optima.optimizer.ui.cleaner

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.optima.optimizer.R
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.CategoryUsage
import com.optima.optimizer.domain.model.FileIndex
import com.optima.optimizer.domain.model.FolderUsage
import com.optima.optimizer.domain.model.ScanProgress
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.model.StorageInfo
import com.optima.optimizer.domain.usecase.JunkAnalyzer
import com.optima.optimizer.ui.common.bytes
import com.optima.optimizer.ui.common.formatDateTime
import com.optima.optimizer.ui.common.percent
import com.optima.optimizer.ui.components.CircularGauge
import com.optima.optimizer.ui.components.Dot
import com.optima.optimizer.ui.components.ListRow
import com.optima.optimizer.ui.components.LoadingBox
import com.optima.optimizer.ui.components.OptimaCard
import com.optima.optimizer.ui.components.OptimaChip
import com.optima.optimizer.ui.components.PrimaryButton
import com.optima.optimizer.ui.components.SecondaryButton
import com.optima.optimizer.ui.components.SectionTitle
import com.optima.optimizer.ui.components.SegmentedBar
import com.optima.optimizer.ui.navigation.LocalNavigator
import com.optima.optimizer.ui.navigation.Routes
import com.optima.optimizer.ui.theme.NumberStyle
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StorageState(
    val access: StorageAccessLevel = StorageAccessLevel.NONE,
    val storage: StorageInfo? = null,
    val indexing: Boolean = false,
    val progress: ScanProgress? = null,
    val index: FileIndex? = null,
    val categories: List<CategoryUsage> = emptyList(),
    val folders: List<FolderUsage> = emptyList(),
    val downloads: FolderUsage? = null,
    val sortFoldersBySize: Boolean = true,
)

class StorageViewModel(private val c: AppContainer) : ViewModel() {
    private val analyzer = JunkAnalyzer()
    private val _state = MutableStateFlow(StorageState())
    val state: StateFlow<StorageState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        refreshAccess()
        viewModelScope.launch {
            c.storageRepository.index.collect { idx ->
                if (idx == null) return@collect
                val (cats, folders) = withContext(Dispatchers.Default) {
                    analyzer.categoryUsage(idx.files) to analyzer.folderUsage(idx.files)
                }
                val downloads = folders.firstOrNull { it.relativePath.equals("Download", true) || it.relativePath.equals("Downloads", true) }
                _state.update { it.copy(index = idx, categories = cats, folders = folders, downloads = downloads) }
            }
        }
    }

    fun refreshAccess() {
        _state.update { it.copy(access = c.storageRepository.accessLevel()) }
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { c.storageReader.read(maxAgeMs = 0) }
            _state.update { it.copy(storage = info) }
        }
    }

    fun analyze() {
        if (_state.value.indexing || _state.value.access == StorageAccessLevel.NONE) return
        _state.update { it.copy(indexing = true, progress = null) }
        job = viewModelScope.launch {
            try {
                c.storageRepository.buildIndex().collect { p -> _state.update { it.copy(progress = p) } }
            } finally {
                _state.update { it.copy(indexing = false) }
            }
        }
    }

    fun toggleFolderSort() = _state.update { it.copy(sortFoldersBySize = !it.sortFoldersBySize) }
}

@Composable
fun StorageContent(vm: StorageViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current

    LaunchedEffect(state.access) {
        if (state.index == null && state.access != StorageAccessLevel.NONE) vm.analyze()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.access != StorageAccessLevel.FULL) {
            item(key = "access") { StorageAccessSection(state.access, vm::refreshAccess) }
        }
        state.storage?.let { storage -> item(key = "overview") { OverviewCard(storage, state) } }

        val index = state.index
        when {
            state.indexing -> item(key = "loading") {
                LoadingBox(stringResource(R.string.storage_analyzing, state.progress?.filesIndexed ?: 0))
            }
            index == null -> item(key = "start") {
                PrimaryButton(
                    stringResource(R.string.storage_analyze), vm::analyze, Modifier.fillMaxWidth(),
                    enabled = state.access != StorageAccessLevel.NONE, icon = OptimaIcons.Search,
                )
            }
            else -> {
                item(key = "cat_title") { SectionTitle(stringResource(R.string.storage_categories)) }
                item(key = "categories") {
                    OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        state.categories.forEach { cat ->
                            ListRow(
                                title = stringResource(categoryName(cat.category)),
                                subtitle = stringResource(R.string.files_count, cat.count),
                                icon = categoryIcon(cat.category),
                                iconTint = categoryColor(cat.category),
                                trailing = { Text(bytes(cat.bytes), style = MaterialTheme.typography.titleSmall.merge(NumberStyle)) },
                                onClick = { navigator.open(Routes.files(category = cat.category.name)) },
                            )
                        }
                        val dl = state.downloads
                        if (dl != null) {
                            ListRow(
                                title = stringResource(R.string.cat_downloads),
                                subtitle = stringResource(R.string.files_count, dl.count),
                                icon = OptimaIcons.Download,
                                iconTint = OptimaColors.Accent,
                                trailing = { Text(bytes(dl.bytes), style = MaterialTheme.typography.titleSmall.merge(NumberStyle)) },
                                onClick = { navigator.open(Routes.files(folder = dl.relativePath)) },
                            )
                        }
                    }
                }
                item(key = "folders_title") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(stringResource(R.string.storage_folders), Modifier.weight(1f))
                        OptimaChip(
                            stringResource(if (state.sortFoldersBySize) R.string.sort_by_size else R.string.sort_by_name),
                            selected = true, onClick = vm::toggleFolderSort, icon = OptimaIcons.Sort,
                        )
                    }
                }
                val folders = if (state.sortFoldersBySize) state.folders else state.folders.sortedBy { it.relativePath.lowercase() }
                item(key = "folders") {
                    OptimaCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        if (folders.isEmpty()) {
                            Text(stringResource(R.string.storage_no_folders), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                        }
                        folders.take(30).forEach { f ->
                            ListRow(
                                title = f.relativePath,
                                subtitle = stringResource(R.string.files_count, f.count),
                                icon = OptimaIcons.Folder,
                                iconTint = OptimaColors.TextSecondary,
                                trailing = { Text(bytes(f.bytes), style = MaterialTheme.typography.titleSmall.merge(NumberStyle)) },
                                onClick = { navigator.open(Routes.files(folder = f.relativePath, title = f.relativePath)) },
                            )
                        }
                    }
                }
                item(key = "meta") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(R.string.storage_indexed_at, formatDateTime(index.timestamp), index.files.size),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (index.truncated) Text(stringResource(R.string.storage_truncated), style = MaterialTheme.typography.bodySmall, color = OptimaColors.Warning)
                        Spacer(Modifier.height(8.dp))
                        SecondaryButton(stringResource(R.string.storage_reanalyze), vm::analyze, icon = OptimaIcons.Refresh, small = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewCard(storage: StorageInfo, state: StorageState) {
    OptimaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularGauge(storage.usedFraction, 96.dp, 9.dp, colors = listOf(OptimaColors.forUsage(storage.usedFraction), OptimaColors.Accent2)) {
                Text(percent(storage.usedFraction), style = MaterialTheme.typography.titleLarge.merge(NumberStyle))
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(stringResource(R.string.storage_used_of, bytes(storage.usedBytes), bytes(storage.totalBytes)), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.value_free, bytes(storage.freeBytes)), style = MaterialTheme.typography.bodyMedium, color = OptimaColors.Accent2)
            }
        }
        if (state.categories.isNotEmpty() && storage.totalBytes > 0) {
            Spacer(Modifier.height(16.dp))
            val total = storage.totalBytes.toFloat()
            val indexed = state.categories.sumOf { it.bytes }
            val system = (storage.usedBytes - indexed).coerceAtLeast(0)
            SegmentedBar(
                state.categories.map { it.bytes / total to categoryColor(it.category) } + ((system / total) to OptimaColors.Stroke),
            )
            Spacer(Modifier.height(10.dp))
            state.categories.take(4).forEach { cat ->
                LegendRow(stringResource(categoryName(cat.category)), bytes(cat.bytes)) { Dot(categoryColor(cat.category)) }
            }
            LegendRow(stringResource(R.string.storage_system_apps), bytes(system)) { Dot(OptimaColors.Stroke) }
        }
    }
}

@Composable
private fun LegendRow(label: String, value: String, dot: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        dot()
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = OptimaColors.TextSecondary)
    }
}
