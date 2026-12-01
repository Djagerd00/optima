package com.optima.optimizer.domain.model

/** How much of shared storage the app may read, as granted by the user. */
enum class StorageAccessLevel {
    /** No storage permission at all. */
    NONE,
    /** Photos, videos and audio via MediaStore (Android 11+ without "All files access"). */
    MEDIA_ONLY,
    /** Every file on shared storage (All files access, or legacy storage on Android 8-10). */
    FULL,
}

enum class FileCategory { IMAGES, VIDEOS, AUDIO, DOCUMENTS, ARCHIVES, APKS, OTHER }

data class FileItem(
    /** Stable key: absolute path when known, otherwise the content URI. */
    val id: String,
    val name: String,
    val path: String?,
    val uri: String?,
    val sizeBytes: Long,
    val lastModified: Long,
    val mimeType: String?,
    val category: FileCategory,
    /** Folder relative to the storage root, e.g. "DCIM/Camera". Empty for the root. */
    val relativeFolder: String,
) {
    val topFolder: String get() = relativeFolder.substringBefore('/')
    val isInDownloads: Boolean get() = topFolder.equals("Download", ignoreCase = true) || topFolder.equals("Downloads", ignoreCase = true)
}

data class FileIndex(
    val accessLevel: StorageAccessLevel,
    val files: List<FileItem>,
    /** Relative paths of empty, non-standard folders (only with FULL access). */
    val emptyFolders: List<String>,
    val timestamp: Long,
    val durationMs: Long,
    val truncated: Boolean,
) {
    val totalBytes: Long get() = files.sumOf { it.sizeBytes }
}

data class CategoryUsage(val category: FileCategory, val bytes: Long, val count: Int)

data class FolderUsage(val relativePath: String, val bytes: Long, val count: Int)

enum class JunkType { LARGE_FILES, DUPLICATES, OLD_DOWNLOADS, APK_FILES, TEMP_FILES, THUMBNAILS, LOG_FILES, EMPTY_FOLDERS }

data class DuplicateGroup(
    val fingerprint: String,
    val sizeBytes: Long,
    val files: List<FileItem>,
    /** true = full-content hash matched; false = size + partial hash match ("probable"). */
    val confirmed: Boolean,
) {
    /** Bytes that would be reclaimed by keeping one copy. */
    val wastedBytes: Long get() = sizeBytes * (files.size - 1)

    /** The copy we suggest keeping: the oldest one (most likely the original). */
    val suggestedKeep: FileItem get() = files.minBy { it.lastModified }
}

data class JunkSection(
    val type: JunkType,
    val items: List<FileItem>,
) {
    val totalBytes: Long get() = items.sumOf { it.sizeBytes }
}

enum class ScanStage { INDEXING, ANALYZING, DUPLICATES, CACHE, DONE }

data class ScanProgress(
    val stage: ScanStage,
    val fraction: Float,
    val filesIndexed: Int,
)

data class ScanReport(
    val timestamp: Long,
    val durationMs: Long,
    val accessLevel: StorageAccessLevel,
    val storage: StorageInfo,
    val filesIndexed: Int,
    val sections: List<JunkSection>,
    val duplicates: List<DuplicateGroup>,
    val emptyFolders: List<String>,
    val ownCacheBytes: Long,
    /** Sum of other apps' caches, null without Usage Access. */
    val otherAppsCacheBytes: Long?,
) {
    fun section(type: JunkType): JunkSection? = sections.firstOrNull { it.type == type }

    /**
     * Unique bytes of likely-unneeded data (duplicates keep one copy). Large files are
     * user content, so they are reported separately and NOT counted as reclaimable junk.
     */
    val reclaimableBytes: Long
        get() {
            val seen = HashSet<String>()
            var total = 0L
            sections.filter { it.type != JunkType.LARGE_FILES }
                .forEach { s -> s.items.forEach { if (seen.add(it.id)) total += it.sizeBytes } }
            duplicates.forEach { g ->
                val keep = g.suggestedKeep.id
                g.files.forEach { f -> if (f.id != keep && seen.add(f.id)) total += f.sizeBytes }
            }
            return total + ownCacheBytes
        }

    val duplicateWastedBytes: Long get() = duplicates.sumOf { it.wastedBytes }
}

/** Short summary of the last scan, persisted in history and used by the assistant. */
data class ScanSummary(
    val timestamp: Long,
    val reclaimableBytes: Long,
    val largeFilesBytes: Long,
    val largeFilesCount: Int,
    val duplicatesBytes: Long,
    val duplicateGroups: Int,
    val oldDownloadsBytes: Long,
    val oldDownloadsCount: Int,
    val apkBytes: Long,
    val apkCount: Int,
    val tempBytes: Long,
)

fun ScanReport.toSummary(): ScanSummary = ScanSummary(
    timestamp = timestamp,
    reclaimableBytes = reclaimableBytes,
    largeFilesBytes = section(JunkType.LARGE_FILES)?.totalBytes ?: 0,
    largeFilesCount = section(JunkType.LARGE_FILES)?.items?.size ?: 0,
    duplicatesBytes = duplicateWastedBytes,
    duplicateGroups = duplicates.size,
    oldDownloadsBytes = section(JunkType.OLD_DOWNLOADS)?.totalBytes ?: 0,
    oldDownloadsCount = section(JunkType.OLD_DOWNLOADS)?.items?.size ?: 0,
    apkBytes = section(JunkType.APK_FILES)?.totalBytes ?: 0,
    apkCount = section(JunkType.APK_FILES)?.items?.size ?: 0,
    tempBytes = listOf(JunkType.TEMP_FILES, JunkType.THUMBNAILS, JunkType.LOG_FILES)
        .sumOf { section(it)?.totalBytes ?: 0L },
)
