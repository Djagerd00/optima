package com.optima.optimizer.domain.usecase

import com.optima.optimizer.domain.model.CategoryUsage
import com.optima.optimizer.domain.model.FileCategory
import com.optima.optimizer.domain.model.FileIndex
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.model.FolderUsage
import com.optima.optimizer.domain.model.JunkSection
import com.optima.optimizer.domain.model.JunkType
import com.optima.optimizer.domain.model.StorageAccessLevel

/** Turns a file index into report sections. Pure logic, no I/O. */
class JunkAnalyzer {

    data class Params(
        val largeFileThresholdBytes: Long,
        val oldDownloadsAgeMs: Long,
        val now: Long,
        val maxItemsPerSection: Int = 500,
    )

    fun analyze(index: FileIndex, params: Params): List<JunkSection> {
        val files = index.files
        val sections = mutableListOf<JunkSection>()

        val large = files.asSequence()
            .filter { it.sizeBytes >= params.largeFileThresholdBytes }
            .sortedByDescending { it.sizeBytes }
            .take(params.maxItemsPerSection)
            .toList()
        sections += JunkSection(JunkType.LARGE_FILES, large)

        val cutoff = params.now - params.oldDownloadsAgeMs
        val oldDownloads = files.asSequence()
            .filter { it.isInDownloads && it.lastModified in 1 until cutoff }
            .sortedByDescending { it.sizeBytes }
            .take(params.maxItemsPerSection)
            .toList()
        sections += JunkSection(JunkType.OLD_DOWNLOADS, oldDownloads)

        val apks = files.asSequence()
            .filter { it.category == FileCategory.APKS }
            .sortedByDescending { it.sizeBytes }
            .take(params.maxItemsPerSection)
            .toList()
        sections += JunkSection(JunkType.APK_FILES, apks)

        // Temporary files, logs and thumbnail caches are only visible with full access.
        if (index.accessLevel == StorageAccessLevel.FULL) {
            val thumbs = files.filter { FileClassifier.isThumbnailCache(it.relativeFolder) }
            val thumbIds = thumbs.mapTo(HashSet()) { it.id }
            val temps = files.filter { it.id !in thumbIds && FileClassifier.isTempFile(it.name) }
            val logs = files.filter { it.id !in thumbIds && FileClassifier.isLogFile(it.name) }
            sections += JunkSection(JunkType.TEMP_FILES, temps.sortedByDescending { it.sizeBytes }.take(params.maxItemsPerSection))
            sections += JunkSection(JunkType.THUMBNAILS, thumbs.sortedByDescending { it.sizeBytes }.take(params.maxItemsPerSection))
            sections += JunkSection(JunkType.LOG_FILES, logs.sortedByDescending { it.sizeBytes }.take(params.maxItemsPerSection))
        }
        return sections
    }

    fun categoryUsage(files: List<FileItem>): List<CategoryUsage> =
        files.groupBy { it.category }
            .map { (cat, list) -> CategoryUsage(cat, list.sumOf { it.sizeBytes }, list.size) }
            .sortedByDescending { it.bytes }

    /** Sizes of folders at the given depth (1 = top-level folders like "DCIM"). */
    fun folderUsage(files: List<FileItem>, depth: Int = 1, parent: String? = null): List<FolderUsage> {
        val prefix = parent?.trimEnd('/')?.let { "$it/" }
        return files.asSequence()
            .filter { prefix == null || it.relativeFolder.startsWith(prefix) || it.relativeFolder == parent }
            .mapNotNull { f ->
                val segments = f.relativeFolder.split('/').filter { it.isNotEmpty() }
                if (segments.size < depth) null else segments.take(depth).joinToString("/") to f
            }
            .groupBy({ it.first }, { it.second })
            .map { (folder, list) -> FolderUsage(folder, list.sumOf { it.sizeBytes }, list.size) }
            .sortedByDescending { it.bytes }
    }
}
