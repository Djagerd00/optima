package com.optima.optimizer.data.files

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.optima.optimizer.domain.model.CleanupMethod
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.model.StorageAccessLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** How a deletion will be carried out. Decided before anything is touched. */
sealed interface DeletionPlan {
    /** OPTIMA deletes the files itself (All files access / legacy storage) after in-app confirmation. */
    data class Direct(val items: List<FileItem>) : DeletionPlan

    /**
     * Android shows its own confirmation dialog ([intentSender]) for [systemItems].
     * [directItems] (not known to MediaStore) are deleted directly afterwards, if allowed.
     */
    data class SystemRequest(
        val intentSender: IntentSender,
        val systemItems: List<FileItem>,
        val directItems: List<FileItem>,
        val trash: Boolean,
    ) : DeletionPlan

    /** Nothing in the selection can be deleted with the current access level. */
    data object NotAllowed : DeletionPlan
}

data class DeletionResult(
    val deleted: List<FileItem>,
    val failed: Int,
    val method: CleanupMethod,
) {
    val bytes: Long get() = deleted.sumOf { it.sizeBytes }
}

/**
 * Safe deletion:
 *  - never touches anything outside shared storage or inside Android/data, Android/obb;
 *  - with media-only access every deletion goes through the system confirmation dialog;
 *  - optional "move to trash" (Android 11+) keeps files recoverable for 30 days.
 */
class FileDeletionService(private val context: Context, private val indexer: FileIndexer) {

    private val resolver: ContentResolver get() = context.contentResolver

    suspend fun plan(items: List<FileItem>, level: StorageAccessLevel, useTrash: Boolean): DeletionPlan =
        withContext(Dispatchers.IO) {
            val safe = items.filter { isSafe(it) }
            when {
                safe.isEmpty() -> DeletionPlan.NotAllowed
                Build.VERSION.SDK_INT >= 30 -> planScoped(safe, level, useTrash)
                level == StorageAccessLevel.FULL -> DeletionPlan.Direct(safe)
                else -> DeletionPlan.NotAllowed
            }
        }

    @RequiresApi(30)
    private fun planScoped(safe: List<FileItem>, level: StorageAccessLevel, useTrash: Boolean): DeletionPlan = when {
        useTrash -> {
            val resolved = resolveUris(safe, level)
            val withUri = safe.filter { resolved[it.id] != null }
            val rest = if (level == StorageAccessLevel.FULL) safe.filter { resolved[it.id] == null } else emptyList()
            if (withUri.isEmpty()) {
                if (rest.isEmpty()) DeletionPlan.NotAllowed else DeletionPlan.Direct(rest)
            } else {
                val uris = withUri.mapNotNull { resolved[it.id] }
                val sender = MediaStore.createTrashRequest(resolver, uris, true).intentSender
                DeletionPlan.SystemRequest(sender, withUri, rest, trash = true)
            }
        }
        level == StorageAccessLevel.FULL -> DeletionPlan.Direct(safe)
        else -> {
            val withUri = safe.filter { it.uri != null }
            if (withUri.isEmpty()) {
                DeletionPlan.NotAllowed
            } else {
                val uris = withUri.mapNotNull { item -> item.uri?.let { Uri.parse(it) } }
                DeletionPlan.SystemRequest(
                    MediaStore.createDeleteRequest(resolver, uris).intentSender,
                    withUri, emptyList(), trash = false,
                )
            }
        }
    }

    /** Deletes files directly. Only used with FULL access after the user confirmed in-app. */
    suspend fun deleteDirect(items: List<FileItem>): DeletionResult = withContext(Dispatchers.IO) {
        val deleted = ArrayList<FileItem>()
        var failed = 0
        items.forEach { item ->
            val ok = try {
                val path = item.path
                val uri = item.uri
                when {
                    path != null && isSafe(item) -> File(path).let { f -> !f.exists() || f.delete() }
                    uri != null -> resolver.delete(Uri.parse(uri), null, null) > 0
                    else -> false
                }
            } catch (e: Exception) {
                false
            }
            if (ok) deleted += item else failed++
        }
        // Let MediaStore drop the rows of files that no longer exist.
        val paths = deleted.mapNotNull { it.path }.toTypedArray()
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(context, paths, null, null)
        DeletionResult(deleted, failed, CleanupMethod.DELETED)
    }

    /** After the system dialog returned OK: check what is really gone. */
    suspend fun verifyRemoved(items: List<FileItem>, trash: Boolean): DeletionResult = withContext(Dispatchers.IO) {
        val gone = items.filter { !stillExists(it) }
        DeletionResult(gone, items.size - gone.size, if (trash) CleanupMethod.TRASHED else CleanupMethod.SYSTEM_DIALOG)
    }

    /** Removes empty folders (FULL access only). A folder is removed only if it is still empty. */
    suspend fun deleteEmptyFolders(relativePaths: List<String>): Int = withContext(Dispatchers.IO) {
        val root = indexer.root
        relativePaths.count { rel ->
            if (rel.isBlank() || FileIndexer.isProtected(rel) || FileIndexer.isStandardTopLevel(rel)) return@count false
            val dir = File(root, rel)
            try {
                dir.isDirectory && dir.list()?.isEmpty() == true && dir.delete()
            } catch (e: Exception) {
                false
            }
        }
    }

    private fun stillExists(item: FileItem): Boolean {
        item.path?.let { return File(it).exists() }
        val uri = item.uri ?: return false
        return try {
            resolver.query(Uri.parse(uri), arrayOf(MediaStore.MediaColumns._ID), null, null, null)
                ?.use { it.count > 0 } ?: false
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Never touch app-private folders. MediaStore items are mediated by Android (and confirmed
     * in its own dialog); direct file deletion is limited to primary shared storage.
     */
    private fun isSafe(item: FileItem): Boolean {
        val path = item.path ?: return item.uri != null
        val lower = path.lowercase()
        if (lower.contains("/android/data/") || lower.contains("/android/obb/")) return false
        if (item.uri != null) return true
        val rootPath = indexer.root.absolutePath
        val canonical = try {
            File(path).canonicalPath
        } catch (e: Exception) {
            return false
        }
        if (!canonical.startsWith("$rootPath/") && !path.startsWith("$rootPath/")) return false
        val rel = path.removePrefix(rootPath).trim('/')
        return !FileIndexer.isProtected(rel.substringBeforeLast('/', ""))
    }

    /** Maps items to MediaStore URIs: existing URI or a lookup by path (FULL access). */
    @Suppress("DEPRECATION")
    private fun resolveUris(items: List<FileItem>, level: StorageAccessLevel): Map<String, Uri?> {
        val result = HashMap<String, Uri?>()
        val needLookup = ArrayList<FileItem>()
        items.forEach { item ->
            val uri = item.uri
            if (uri != null) result[item.id] = Uri.parse(uri) else needLookup += item
        }
        if (needLookup.isEmpty() || level != StorageAccessLevel.FULL || Build.VERSION.SDK_INT < 30) {
            needLookup.forEach { result[it.id] = null }
            return result
        }
        val filesUri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        needLookup.chunked(400).forEach { chunk ->
            val paths = chunk.mapNotNull { it.path }
            if (paths.isEmpty()) return@forEach
            val selection = "${MediaStore.MediaColumns.DATA} IN (${paths.joinToString(",") { "?" }})"
            val found = HashMap<String, Uri>()
            try {
                resolver.query(
                    filesUri,
                    arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATA, MediaStore.Files.FileColumns.MEDIA_TYPE),
                    selection, paths.toTypedArray(), null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val data = c.getString(1) ?: continue
                        val base = when (c.getInt(2)) {
                            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                            MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                            else -> filesUri
                        }
                        found[data] = ContentUris.withAppendedId(base, id)
                    }
                }
            } catch (e: Exception) {
                // Lookup failure only means these files cannot go to the trash.
            }
            chunk.forEach { result[it.id] = it.path?.let { p -> found[p] } }
        }
        return result
    }
}
