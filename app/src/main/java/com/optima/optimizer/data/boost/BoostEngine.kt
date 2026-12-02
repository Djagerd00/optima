package com.optima.optimizer.data.boost

import android.content.Context
import com.optima.optimizer.core.Permissions
import com.optima.optimizer.data.apps.UsageStatsReader
import com.optima.optimizer.data.files.CacheInspector
import com.optima.optimizer.data.files.FileDeletionService
import com.optima.optimizer.data.files.StorageRepositoryImpl
import com.optima.optimizer.domain.model.CleanupMethod
import com.optima.optimizer.domain.model.CleanupRecord
import com.optima.optimizer.domain.model.FileIndex
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.model.JunkType
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.repository.HistoryRepository
import com.optima.optimizer.domain.usecase.JunkAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One-tap "Boost" — only real, safe actions:
 *  - removes data that apps regenerate automatically (temporary files, thumbnail caches, logs, empty folders);
 *  - clears OPTIMA's own cache;
 *  - measures other apps' cache and finds recently active background apps so the user can act on them.
 * It never pretends to "free RAM" or "cool the CPU".
 */
class BoostEngine(
    private val context: Context,
    private val storage: StorageRepositoryImpl,
    private val deletion: FileDeletionService,
    private val caches: CacheInspector,
    private val usage: UsageStatsReader,
    private val history: HistoryRepository,
) {
    data class Plan(
        val access: StorageAccessLevel,
        val tempFiles: List<FileItem>,
        val thumbnails: List<FileItem>,
        val logs: List<FileItem>,
        val emptyFolders: List<String>,
        val ownCacheBytes: Long,
        val otherAppsCacheBytes: Long?,
        val recentApps: List<Pair<String, Long>>?,
    ) {
        val junk: List<FileItem> get() = (tempFiles + thumbnails + logs).distinctBy { it.id }
        val junkBytes: Long get() = junk.sumOf { it.sizeBytes }
        val totalBytes: Long get() = junkBytes + ownCacheBytes
        val isEmpty: Boolean get() = junk.isEmpty() && emptyFolders.isEmpty() && ownCacheBytes == 0L
    }

    data class Result(
        val deletedFiles: Int,
        val deletedBytes: Long,
        val failed: Int,
        val removedFolders: Int,
        val ownCacheFreed: Long,
    ) {
        val totalFreed: Long get() = deletedBytes + ownCacheFreed
    }

    /** Reuses a fresh file index (< [maxIndexAgeMs]) so a boost right after a scan is instant. */
    suspend fun analyze(maxIndexAgeMs: Long = 10 * 60_000L): Plan = withContext(Dispatchers.IO) {
        val level = Permissions.storageAccessLevel(context)
        val index: FileIndex? = if (level == StorageAccessLevel.FULL) {
            val cached = storage.index.value
            if (cached != null && cached.accessLevel == level && System.currentTimeMillis() - cached.timestamp < maxIndexAgeMs) {
                cached
            } else {
                storage.buildIndex().collect { }
                storage.index.value
            }
        } else null

        val sections = if (index != null) {
            JunkAnalyzer().analyze(index, JunkAnalyzer.Params(Long.MAX_VALUE, Long.MAX_VALUE, System.currentTimeMillis()))
        } else emptyList()
        fun items(type: JunkType) = sections.firstOrNull { it.type == type }?.items.orEmpty()

        Plan(
            access = level,
            tempFiles = items(JunkType.TEMP_FILES),
            thumbnails = items(JunkType.THUMBNAILS),
            logs = items(JunkType.LOG_FILES),
            emptyFolders = index?.emptyFolders.orEmpty(),
            ownCacheBytes = caches.ownCacheBytes(),
            otherAppsCacheBytes = caches.otherAppsCacheBytes(),
            recentApps = usage.recentlyActive(windowMs = 3 * 3_600_000L, limit = 6),
        )
    }

    suspend fun clean(plan: Plan, source: String): Result = withContext(Dispatchers.IO) {
        val junk = plan.junk
        val deleted = if (junk.isNotEmpty() && plan.access == StorageAccessLevel.FULL) deletion.deleteDirect(junk) else null
        val folders = if (plan.emptyFolders.isNotEmpty()) deletion.deleteEmptyFolders(plan.emptyFolders) else 0
        deleted?.let { storage.forget(it.deleted.map { f -> f.id }.toSet()) }
        if (plan.emptyFolders.isNotEmpty()) storage.forgetEmptyFolders(plan.emptyFolders.toSet())
        val cacheFreed = storage.clearOwnCache()

        val now = System.currentTimeMillis()
        if (deleted != null && deleted.deleted.isNotEmpty()) {
            history.addCleanup(CleanupRecord(0, now, deleted.deleted.size, deleted.bytes, CleanupMethod.DELETED, source))
        }
        if (cacheFreed > 0) history.addCleanup(CleanupRecord(0, now, 1, cacheFreed, CleanupMethod.APP_CACHE, source))

        Result(
            deletedFiles = deleted?.deleted?.size ?: 0,
            deletedBytes = deleted?.bytes ?: 0L,
            failed = deleted?.failed ?: 0,
            removedFolders = folders,
            ownCacheFreed = cacheFreed,
        )
    }
}
