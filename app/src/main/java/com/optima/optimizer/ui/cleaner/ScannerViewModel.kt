package com.optima.optimizer.ui.cleaner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.optima.optimizer.R
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.CleanupMethod
import com.optima.optimizer.domain.model.CleanupRecord
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.model.JunkType
import com.optima.optimizer.domain.model.ScanProgress
import com.optima.optimizer.domain.model.ScanRecord
import com.optima.optimizer.domain.model.ScanReport
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.model.StorageInfo
import com.optima.optimizer.domain.model.toSummary
import com.optima.optimizer.domain.repository.ScanEvent
import com.optima.optimizer.ui.common.BytesArg
import com.optima.optimizer.ui.common.DeletionCoordinator
import com.optima.optimizer.ui.common.UiMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ScannerState(
    val access: StorageAccessLevel = StorageAccessLevel.NONE,
    val storage: StorageInfo? = null,
    val scanning: Boolean = false,
    val progress: ScanProgress? = null,
    val report: ScanReport? = null,
    val selected: Set<String> = emptySet(),
    val selectedFolders: Set<String> = emptySet(),
    val expanded: Set<String> = emptySet(),
    val hasUsageAccess: Boolean = false,
    val message: UiMessage? = null,
) {
    /** All files in the report, by id, for quick lookup of the selection. */
    val itemsById: Map<String, FileItem>
        get() {
            val r = report ?: return emptyMap()
            val map = HashMap<String, FileItem>()
            r.sections.forEach { s -> s.items.forEach { map[it.id] = it } }
            r.duplicates.forEach { g -> g.files.forEach { map[it.id] = it } }
            return map
        }

    val selectedBytes: Long get() = itemsById.let { m -> selected.sumOf { m[it]?.sizeBytes ?: 0L } }
    val selectionCount: Int get() = selected.size + selectedFolders.size
}

class ScannerViewModel(private val c: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(ScannerState(report = c.storageRepository.lastReport.value))
    val state: StateFlow<ScannerState> = _state.asStateFlow()

    val deletion = DeletionCoordinator(viewModelScope, c, SOURCE) { result ->
        val ids = result.deleted.map { it.id }.toSet()
        _state.update { it.copy(selected = it.selected - ids, selectedFolders = emptySet()) }
        refreshStorage()
    }

    private var scanJob: Job? = null
    private var cacheFreeBefore: Long = -1

    init {
        refreshAccess()
        viewModelScope.launch {
            c.storageRepository.lastReport.collect { r -> _state.update { it.copy(report = r) } }
        }
    }

    fun refreshAccess() {
        _state.update { it.copy(access = c.storageRepository.accessLevel(), hasUsageAccess = c.hasUsageAccess()) }
        refreshStorage()
    }

    private fun refreshStorage() {
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { c.storageReader.read(maxAgeMs = 0) }
            _state.update { it.copy(storage = info) }
        }
    }

    fun startScan() {
        if (_state.value.scanning || _state.value.access == StorageAccessLevel.NONE) return
        _state.update { it.copy(scanning = true, progress = null, selected = emptySet(), selectedFolders = emptySet()) }
        scanJob = viewModelScope.launch {
            try {
                val settings = c.settingsRepository.current()
                c.storageRepository.scan(settings).collect { event ->
                    when (event) {
                        is ScanEvent.Progress -> _state.update { it.copy(progress = event.progress) }
                        is ScanEvent.Completed -> onCompleted(event.report)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(message = UiMessage(R.string.msg_scan_failed)) }
            } finally {
                _state.update { it.copy(scanning = false) }
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        _state.update { it.copy(scanning = false, progress = null) }
    }

    private suspend fun onCompleted(report: ScanReport) {
        // Pre-select only data that apps regenerate automatically.
        val autoTypes = setOf(JunkType.TEMP_FILES, JunkType.THUMBNAILS, JunkType.LOG_FILES)
        val preselected = report.sections.filter { it.type in autoTypes }.flatMap { s -> s.items.map { it.id } }.toSet()
        _state.update { it.copy(report = report, selected = preselected, storage = report.storage) }
        val health = runCatching { c.healthCalculator.calculate(c.deviceRepository.snapshot()).total }.getOrNull()
        val summary = report.toSummary()
        c.historyRepository.addScan(
            ScanRecord(
                id = 0,
                timestamp = report.timestamp,
                durationMs = report.durationMs,
                filesIndexed = report.filesIndexed,
                reclaimableBytes = report.reclaimableBytes,
                largeFilesBytes = summary.largeFilesBytes,
                duplicatesBytes = summary.duplicatesBytes,
                oldDownloadsBytes = summary.oldDownloadsBytes,
                tempBytes = summary.tempBytes,
                healthScore = health,
                accessLevel = report.accessLevel,
            )
        )
    }

    fun toggle(id: String) = _state.update {
        it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id)
    }

    fun toggleSection(type: JunkType) = _state.update { s ->
        val ids = s.report?.section(type)?.items?.map { it.id }?.toSet().orEmpty()
        val allSelected = ids.isNotEmpty() && s.selected.containsAll(ids)
        s.copy(selected = if (allSelected) s.selected - ids else s.selected + ids)
    }

    /** Selects every copy except the suggested original in each duplicate group. */
    fun toggleDuplicates() = _state.update { s ->
        val ids = s.report?.duplicates?.flatMap { g -> g.files.filter { it.id != g.suggestedKeep.id }.map { it.id } }?.toSet().orEmpty()
        val allSelected = ids.isNotEmpty() && s.selected.containsAll(ids)
        s.copy(selected = if (allSelected) s.selected - ids else s.selected + ids)
    }

    fun toggleFolder(path: String) = _state.update {
        it.copy(selectedFolders = if (path in it.selectedFolders) it.selectedFolders - path else it.selectedFolders + path)
    }

    fun toggleAllFolders() = _state.update { s ->
        val all = s.report?.emptyFolders?.toSet().orEmpty()
        s.copy(selectedFolders = if (s.selectedFolders.containsAll(all) && all.isNotEmpty()) emptySet() else all)
    }

    fun toggleExpanded(key: String) = _state.update {
        it.copy(expanded = if (key in it.expanded) it.expanded - key else it.expanded + key)
    }

    fun clearSelection() = _state.update { it.copy(selected = emptySet(), selectedFolders = emptySet()) }

    fun deleteSelected() {
        val s = _state.value
        val byId = s.itemsById
        deletion.request(s.selected.mapNotNull { byId[it] }, s.selectedFolders.toList())
    }

    fun clearOwnCache() {
        viewModelScope.launch {
            val freed = withContext(Dispatchers.IO) { c.storageRepository.clearOwnCache() }
            if (freed > 0) {
                c.historyRepository.addCleanup(CleanupRecord(0, System.currentTimeMillis(), 1, freed, CleanupMethod.APP_CACHE, SOURCE))
            }
            _state.update { it.copy(message = UiMessage(R.string.msg_own_cache_cleared, listOf(BytesArg(freed)))) }
            refreshStorage()
        }
    }

    /** Called right before the system "clear all caches" dialog opens: remember free space. */
    fun beginSystemCacheClear() {
        cacheFreeBefore = c.storageReader.read(maxAgeMs = 0).freeBytes
    }

    /** Measures the real effect of the system dialog instead of assuming it. */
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
                    storage = c.storageReader.read(),
                    message = if (approved) UiMessage(R.string.msg_system_cache_cleared, listOf(BytesArg(freed))) else UiMessage(R.string.msg_delete_cancelled),
                )
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    companion object {
        const val SOURCE = "scanner"
    }
}
