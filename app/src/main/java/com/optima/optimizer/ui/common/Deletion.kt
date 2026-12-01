package com.optima.optimizer.ui.common

import android.app.Activity
import android.content.IntentSender
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.optima.optimizer.R
import com.optima.optimizer.data.files.DeletionPlan
import com.optima.optimizer.data.files.DeletionResult
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.domain.model.CleanupMethod
import com.optima.optimizer.domain.model.CleanupRecord
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.ui.components.ConfirmDialog
import com.optima.optimizer.ui.theme.OptimaColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Shared deletion flow used by the Smart Scanner and the file lists:
 *   1. in-app confirmation that states exactly what happens (permanent / trash / system dialog);
 *   2. the deletion itself (direct, or Android's own confirmation dialog for MediaStore items);
 *   3. verification of what is really gone, history record, index update.
 */
class DeletionCoordinator(
    private val scope: CoroutineScope,
    private val container: AppContainer,
    private val source: String,
    private val onFinished: (DeletionResult) -> Unit = {},
) {
    data class Confirm(
        val items: List<FileItem>,
        val emptyFolders: List<String>,
        val bytes: Long,
        val mode: Mode,
    )

    enum class Mode { DIRECT, TRASH, SYSTEM_DIALOG }

    data class State(
        val confirm: Confirm? = null,
        val systemRequest: IntentSender? = null,
        val working: Boolean = false,
        val message: UiMessage? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var pendingPlan: DeletionPlan.SystemRequest? = null
    private var pendingFolders: List<String> = emptyList()

    fun request(items: List<FileItem>, emptyFolders: List<String> = emptyList()) {
        if (items.isEmpty() && emptyFolders.isEmpty()) return
        scope.launch {
            val settings = container.settingsRepository.current()
            val level = container.storageRepository.accessLevel()
            val trash = settings.useTrash && Build.VERSION.SDK_INT >= 30
            val mode = when {
                trash -> Mode.TRASH
                level == StorageAccessLevel.FULL -> Mode.DIRECT
                else -> Mode.SYSTEM_DIALOG
            }
            _state.update { it.copy(confirm = Confirm(items, emptyFolders, items.sumOf { f -> f.sizeBytes }, mode)) }
        }
    }

    fun dismiss() = _state.update { it.copy(confirm = null) }

    fun confirm() {
        val c = _state.value.confirm ?: return
        _state.update { it.copy(confirm = null, working = true) }
        scope.launch {
            try {
                if (c.items.isEmpty()) {
                    finish(DeletionResult(emptyList(), 0, CleanupMethod.DELETED), c.emptyFolders)
                    return@launch
                }
                val settings = container.settingsRepository.current()
                val level = container.storageRepository.accessLevel()
                when (val plan = container.deletionService.plan(c.items, level, settings.useTrash)) {
                    is DeletionPlan.Direct -> finish(container.deletionService.deleteDirect(plan.items), c.emptyFolders)
                    is DeletionPlan.SystemRequest -> {
                        pendingPlan = plan
                        pendingFolders = c.emptyFolders
                        _state.update { it.copy(systemRequest = plan.intentSender) }
                    }
                    DeletionPlan.NotAllowed -> _state.update {
                        it.copy(working = false, message = UiMessage(R.string.msg_delete_not_allowed))
                    }
                }
            } catch (e: Exception) {
                _state.update { it.copy(working = false, message = UiMessage(R.string.msg_delete_failed)) }
            }
        }
    }

    fun onSystemRequestLaunched() = _state.update { it.copy(systemRequest = null) }

    fun onSystemResult(approved: Boolean) {
        val plan = pendingPlan ?: return
        pendingPlan = null
        scope.launch {
            if (!approved) {
                _state.update { it.copy(working = false, message = UiMessage(R.string.msg_delete_cancelled)) }
                return@launch
            }
            val system = container.deletionService.verifyRemoved(plan.systemItems, plan.trash)
            val direct = if (plan.directItems.isNotEmpty()) container.deletionService.deleteDirect(plan.directItems) else null
            val merged = DeletionResult(
                deleted = system.deleted + (direct?.deleted ?: emptyList()),
                failed = system.failed + (direct?.failed ?: 0),
                method = system.method,
            )
            finish(merged, pendingFolders)
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private suspend fun finish(result: DeletionResult, folders: List<String>) {
        val removedFolders = if (folders.isNotEmpty()) container.deletionService.deleteEmptyFolders(folders) else 0
        if (folders.isNotEmpty()) container.storageRepository.forgetEmptyFolders(folders.toSet())
        container.storageRepository.forget(result.deleted.map { it.id }.toSet())
        if (result.deleted.isNotEmpty()) {
            container.historyRepository.addCleanup(
                CleanupRecord(0, System.currentTimeMillis(), result.deleted.size, result.bytes, result.method, source)
            )
        }
        val message = when {
            result.deleted.isEmpty() && removedFolders == 0 -> UiMessage(R.string.msg_delete_nothing)
            result.method == CleanupMethod.TRASHED -> UiMessage(R.string.msg_trashed, listOf(result.deleted.size, BytesArg(result.bytes)))
            result.failed > 0 -> UiMessage(R.string.msg_deleted_partial, listOf(result.deleted.size, BytesArg(result.bytes), result.failed))
            result.deleted.isEmpty() -> UiMessage(R.string.msg_folders_removed, listOf(removedFolders))
            else -> UiMessage(R.string.msg_deleted, listOf(result.deleted.size, BytesArg(result.bytes)))
        }
        _state.update { it.copy(working = false, message = message) }
        onFinished(result)
    }
}

/** Renders dialogs, launches Android's confirmation and shows the result for a [DeletionCoordinator]. */
@Composable
fun DeletionHost(coordinator: DeletionCoordinator, snackbar: SnackbarHostState) {
    val state by coordinator.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        coordinator.onSystemResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(state.systemRequest) {
        val sender = state.systemRequest ?: return@LaunchedEffect
        coordinator.onSystemRequestLaunched()
        try {
            launcher.launch(IntentSenderRequest.Builder(sender).build())
        } catch (e: Exception) {
            coordinator.onSystemResult(false)
        }
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        coordinator.messageShown()
        snackbar.showSnackbar(context.resolve(message))
    }

    state.confirm?.let { c ->
        val size = bytes(c.bytes)
        val count = c.items.size + c.emptyFolders.size
        val body = when (c.mode) {
            DeletionCoordinator.Mode.DIRECT -> stringResource(R.string.confirm_delete_direct, count, size)
            DeletionCoordinator.Mode.TRASH -> stringResource(R.string.confirm_delete_trash, count, size)
            DeletionCoordinator.Mode.SYSTEM_DIALOG -> stringResource(R.string.confirm_delete_system, count, size)
        }
        ConfirmDialog(
            title = stringResource(R.string.confirm_delete_title),
            text = body,
            confirmText = stringResource(if (c.mode == DeletionCoordinator.Mode.TRASH) R.string.action_move_to_trash else R.string.action_delete),
            onConfirm = coordinator::confirm,
            onDismiss = coordinator::dismiss,
            destructive = c.mode != DeletionCoordinator.Mode.TRASH,
        )
    }

    if (state.working) {
        Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
            Surface(shape = MaterialTheme.shapes.large, color = OptimaColors.CardHigh) {
                Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = OptimaColors.Accent, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.deleting), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
