package com.optima.optimizer.data.files

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.optima.optimizer.domain.model.FileIndex
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.usecase.FileClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/**
 * Builds an index of shared storage.
 *  - FULL access: walks the file system (skips Android/data and Android/obb, which belong to apps).
 *  - MEDIA_ONLY: queries MediaStore (photos, videos, audio the user allowed).
 */
class FileIndexer(private val context: Context) {

    val root: File get() = Environment.getExternalStorageDirectory()

    suspend fun index(level: StorageAccessLevel, onProgress: (Int) -> Unit): FileIndex = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val result = when (level) {
            StorageAccessLevel.FULL -> walk(onProgress)
            StorageAccessLevel.MEDIA_ONLY -> queryMediaStore(onProgress)
            StorageAccessLevel.NONE -> WalkResult(emptyList(), emptyList(), false)
        }
        val now = System.currentTimeMillis()
        FileIndex(level, result.files, result.emptyFolders, now, now - started, result.truncated)
    }

    private class WalkResult(val files: List<FileItem>, val emptyFolders: List<String>, val truncated: Boolean)

    private suspend fun walk(onProgress: (Int) -> Unit): WalkResult {
        val rootDir = root
        val rootPath = rootDir.absolutePath
        val files = ArrayList<FileItem>(8192)
        val empty = ArrayList<String>()
        val stack = ArrayDeque<Pair<File, Int>>()
        stack.addLast(rootDir to 0)
        var truncated = false
        val ctx = currentCoroutineContext()

        fun relative(f: File): String = f.absolutePath.removePrefix(rootPath).trim('/')

        while (stack.isNotEmpty() && !truncated) {
            ctx.ensureActive()
            val (dir, depth) = stack.removeLast()
            val children = try {
                dir.listFiles()
            } catch (e: SecurityException) {
                null
            } ?: continue
            val rel = relative(dir)
            if (children.isEmpty()) {
                if (depth >= 1 && !isStandardTopLevel(rel)) empty += rel
                continue
            }
            for (child in children) {
                if (isSymlink(child)) continue
                if (child.isDirectory) {
                    if (depth < MAX_DEPTH && !isProtected(relative(child))) stack.addLast(child to depth + 1)
                } else {
                    // Files in the system trash or still being written belong to MediaStore.
                    if (child.name.startsWith(".trashed-") || child.name.startsWith(".pending-")) continue
                    val size = child.length()
                    if (size <= 0) continue
                    files += FileItem(
                        id = child.absolutePath,
                        name = child.name,
                        path = child.absolutePath,
                        uri = null,
                        sizeBytes = size,
                        lastModified = child.lastModified(),
                        mimeType = null,
                        category = FileClassifier.categorize(child.name, null),
                        relativeFolder = rel,
                    )
                    if (files.size % 400 == 0) onProgress(files.size)
                    if (files.size >= MAX_FILES) {
                        truncated = true
                        break
                    }
                }
            }
        }
        onProgress(files.size)
        return WalkResult(files, empty, truncated)
    }

    @Suppress("DEPRECATION")
    private suspend fun queryMediaStore(onProgress: (Int) -> Unit): WalkResult {
        if (Build.VERSION.SDK_INT < 29) return WalkResult(emptyList(), emptyList(), false)
        val ctx = currentCoroutineContext()
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.Files.FileColumns.RELATIVE_PATH,
            MediaStore.Files.FileColumns.DATA,
        )
        val files = ArrayList<FileItem>(4096)
        var truncated = false
        context.contentResolver.query(
            collection, projection, "${MediaStore.Files.FileColumns.SIZE} > 0", null, null
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val dateCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
            val mimeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            val typeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
            val relCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.RELATIVE_PATH)
            val dataCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
            while (c.moveToNext()) {
                if (files.size % 400 == 0) {
                    ctx.ensureActive()
                    onProgress(files.size)
                }
                val id = c.getLong(idCol)
                val name = c.getString(nameCol) ?: continue
                val mime = c.getString(mimeCol)
                val uri = ContentUris.withAppendedId(baseUriFor(c.getInt(typeCol)), id).toString()
                files += FileItem(
                    id = uri,
                    name = name,
                    path = c.getString(dataCol),
                    uri = uri,
                    sizeBytes = c.getLong(sizeCol),
                    lastModified = c.getLong(dateCol) * 1000L,
                    mimeType = mime,
                    category = FileClassifier.categorize(name, mime),
                    relativeFolder = (c.getString(relCol) ?: "").trim('/'),
                )
                if (files.size >= MAX_FILES) {
                    truncated = true
                    break
                }
            }
        }
        onProgress(files.size)
        return WalkResult(files, emptyList(), truncated)
    }

    private fun baseUriFor(mediaType: Int): Uri {
        val volume = MediaStore.VOLUME_EXTERNAL
        return when (mediaType) {
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.getContentUri(volume)
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.getContentUri(volume)
            MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> MediaStore.Audio.Media.getContentUri(volume)
            else -> MediaStore.Files.getContentUri(volume)
        }
    }

    private fun isSymlink(f: File): Boolean = try {
        Files.isSymbolicLink(f.toPath())
    } catch (e: Exception) {
        false
    }

    companion object {
        private const val MAX_DEPTH = 24
        private const val MAX_FILES = 250_000

        /** App-private areas: never indexed, never deleted. */
        fun isProtected(relative: String): Boolean {
            val r = relative.lowercase()
            return r == "android/data" || r.startsWith("android/data/") || r == "android/obb" || r.startsWith("android/obb/")
        }

        fun isStandardTopLevel(relative: String): Boolean =
            !relative.contains('/') && relative.lowercase() in FileClassifier.standardFolders
    }
}
