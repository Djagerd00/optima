package com.optima.optimizer.ui.cleaner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.optima.optimizer.R
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.FileCategory
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.ui.common.DeletionCoordinator
import com.optima.optimizer.ui.common.DeletionHost
import com.optima.optimizer.ui.common.bytes
import com.optima.optimizer.ui.common.optimaViewModel
import com.optima.optimizer.ui.components.DetailScaffold
import com.optima.optimizer.ui.components.EmptyState
import com.optima.optimizer.ui.components.LoadingBox
import com.optima.optimizer.ui.components.OptimaChip
import com.optima.optimizer.ui.components.rememberSnackbarHost
import com.optima.optimizer.ui.navigation.LocalNavigator
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FileSort { SIZE_DESC, SIZE_ASC, NEWEST, OLDEST, NAME }

data class FilesState(
    val loading: Boolean = true,
    val files: List<FileItem> = emptyList(),
    val totalBytes: Long = 0,
    val sort: FileSort = FileSort.SIZE_DESC,
    val selected: Set<String> = emptySet(),
)

class FilesViewModel(private val c: AppContainer, private val category: String, private val folder: String) : ViewModel() {

    private val sort = MutableStateFlow(FileSort.SIZE_DESC)
    private val selected = MutableStateFlow<Set<String>>(emptySet())

    val deletion = DeletionCoordinator(viewModelScope, c, "files") { result ->
        val ids = result.deleted.map { it.id }.toSet()
        selected.update { it - ids }
    }

    private val filtered = combine(c.storageRepository.index, sort) { idx, s ->
        if (idx == null) return@combine null
        val cat = FileCategory.entries.firstOrNull { it.name == category }
        val list = idx.files.filter { f ->
            (cat == null || f.category == cat) &&
                (folder.isEmpty() || f.relativeFolder == folder || f.relativeFolder.startsWith("$folder/"))
        }
        when (s) {
            FileSort.SIZE_DESC -> list.sortedByDescending { it.sizeBytes }
            FileSort.SIZE_ASC -> list.sortedBy { it.sizeBytes }
            FileSort.NEWEST -> list.sortedByDescending { it.lastModified }
            FileSort.OLDEST -> list.sortedBy { it.lastModified }
            FileSort.NAME -> list.sortedBy { it.name.lowercase() }
        }
    }.flowOn(Dispatchers.Default)

    val state: StateFlow<FilesState> = combine(filtered, sort, selected) { files, s, sel ->
        FilesState(
            loading = files == null,
            files = files.orEmpty(),
            totalBytes = files?.sumOf { it.sizeBytes } ?: 0L,
            sort = s,
            selected = sel,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FilesState())

    init {
        if (c.storageRepository.index.value == null && c.storageRepository.accessLevel() != StorageAccessLevel.NONE) {
            viewModelScope.launch { c.storageRepository.buildIndex().collect { } }
        }
    }

    fun setSort(s: FileSort) {
        sort.value = s
    }

    fun toggle(id: String) = selected.update { if (id in it) it - id else it + id }

    fun selectAll() = selected.update { current ->
        val all = state.value.files.map { it.id }.toSet()
        if (current.containsAll(all)) emptySet() else all
    }

    fun deleteSelected() {
        val sel = selected.value
        deletion.request(state.value.files.filter { it.id in sel })
    }

    fun clearSelection() = selected.update { emptySet() }
}

@Composable
fun FilesScreen(category: String, folder: String, title: String) {
    val vm = optimaViewModel(key = "files_${category}_$folder") { FilesViewModel(it, category, folder) }
    val state by vm.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val snackbar = rememberSnackbarHost()
    val screenTitle = when {
        title.isNotEmpty() -> title
        category.isNotEmpty() -> FileCategory.entries.firstOrNull { it.name == category }?.let { stringResource(categoryName(it)) } ?: category
        folder.isNotEmpty() -> folder
        else -> stringResource(R.string.files_title)
    }

    DetailScaffold(
        title = screenTitle,
        onBack = navigator::back,
        snackbarHostState = snackbar,
        actions = {
            IconButton(onClick = vm::selectAll, enabled = state.files.isNotEmpty()) {
                Icon(OptimaIcons.Check, stringResource(R.string.action_select_all))
            }
        },
    ) { padding ->
        DeletionHost(vm.deletion, snackbar)
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading -> LoadingBox(stringResource(R.string.loading_files))
                state.files.isEmpty() -> EmptyState(OptimaIcons.Folder, stringResource(R.string.files_empty_title), stringResource(R.string.files_empty_text))
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = if (state.selected.isNotEmpty()) 110.dp else 24.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    item(key = "header") {
                        Text(
                            stringResource(R.string.count_and_size, state.files.size, bytes(state.totalBytes)),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                    item(key = "sort") {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            items(FileSort.entries.toList()) { s ->
                                OptimaChip(
                                    text = stringResource(
                                        when (s) {
                                            FileSort.SIZE_DESC -> R.string.sort_largest
                                            FileSort.SIZE_ASC -> R.string.sort_smallest
                                            FileSort.NEWEST -> R.string.sort_newest
                                            FileSort.OLDEST -> R.string.sort_oldest
                                            FileSort.NAME -> R.string.sort_by_name
                                        }
                                    ),
                                    selected = state.sort == s,
                                    onClick = { vm.setSort(s) },
                                )
                            }
                        }
                    }
                    items(state.files, key = { it.id }) { file ->
                        FileRow(file, file.id in state.selected, { vm.toggle(file.id) }, { openFile(context, file) })
                    }
                }
            }
            if (state.selected.isNotEmpty()) {
                val selectedBytes = state.files.filter { it.id in state.selected }.sumOf { it.sizeBytes }
                SelectionBar(
                    count = state.selected.size,
                    selectedBytes = selectedBytes,
                    onClear = vm::clearSelection,
                    onDelete = vm::deleteSelected,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}
