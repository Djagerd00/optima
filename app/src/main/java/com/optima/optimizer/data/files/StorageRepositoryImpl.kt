package com.optima.optimizer.data.files

import android.content.Context
import com.optima.optimizer.core.Permissions
import com.optima.optimizer.data.system.StorageReader
import com.optima.optimizer.domain.model.AppSettings
import com.optima.optimizer.domain.model.FileIndex
import com.optima.optimizer.domain.model.ScanProgress
import com.optima.optimizer.domain.model.ScanReport
import com.optima.optimizer.domain.model.ScanStage
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.repository.ScanEvent
import com.optima.optimizer.domain.repository.StorageRepository
import com.optima.optimizer.domain.usecase.DuplicateDetector
import com.optima.optimizer.domain.usecase.JunkAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlin.math.exp

class StorageRepositoryImpl(
    private val context: Context,
    private val indexer: FileIndexer,
    private val fingerprints: FingerprintReader,
    private val caches: CacheInspector,
    private val storageReader: StorageReader,
    private val analyzer: JunkAnalyzer = JunkAnalyzer(),
) : StorageRepository {

    private val _index = MutableStateFlow<FileIndex?>(null)
    override val index: StateFlow<FileIndex?> = _index.asStateFlow()

    private val _report = MutableStateFlow<ScanReport?>(null)
    override val lastReport: StateFlow<ScanReport?> = _report.asStateFlow()

    override fun accessLevel(): StorageAccessLevel = Permissions.storageAccessLevel(context)

    /** Number of files is unknown up front, so indexing progress approaches its share asymptotically. */
    private fun indexingFraction(files: Int, share: Float) = share * (1f - exp(-files / 15_000f))

    override fun buildIndex(): Flow<ScanProgress> = channelFlow {
        val level = accessLevel()
        send(ScanProgress(ScanStage.INDEXING, 0f, 0))
        val idx = indexer.index(level) { n -> trySend(ScanProgress(ScanStage.INDEXING, indexingFraction(n, 0.95f), n)) }
        _index.value = idx
        send(ScanProgress(ScanStage.DONE, 1f, idx.files.size))
    }.flowOn(Dispatchers.IO)

    override fun scan(settings: AppSettings): Flow<ScanEvent> = channelFlow {
        val started = System.currentTimeMillis()
        val level = accessLevel()
        storageReader.invalidate()
        send(ScanEvent.Progress(ScanProgress(ScanStage.INDEXING, 0f, 0)))

        val idx = indexer.index(level) { n ->
            trySend(ScanEvent.Progress(ScanProgress(ScanStage.INDEXING, indexingFraction(n, 0.55f), n)))
        }
        _index.value = idx
        val count = idx.files.size

        send(ScanEvent.Progress(ScanProgress(ScanStage.ANALYZING, 0.6f, count)))
        val now = System.currentTimeMillis()
        val sections = analyzer.analyze(
            idx,
            JunkAnalyzer.Params(
                largeFileThresholdBytes = settings.largeFileThresholdMb.toLong() * 1024 * 1024,
                oldDownloadsAgeMs = settings.oldDownloadsDays.toLong() * 24 * 3_600_000,
                now = now,
            ),
        )

        send(ScanEvent.Progress(ScanProgress(ScanStage.DUPLICATES, 0.62f, count)))
        val duplicates = DuplicateDetector(fingerprints).find(
            files = idx.files,
            isCancelled = { !isActive },
            onProgress = { p -> trySend(ScanEvent.Progress(ScanProgress(ScanStage.DUPLICATES, 0.62f + 0.3f * p, count))) },
        )

        send(ScanEvent.Progress(ScanProgress(ScanStage.CACHE, 0.94f, count)))
        val ownCache = caches.ownCacheBytes()
        val otherCache = caches.otherAppsCacheBytes()

        val report = ScanReport(
            timestamp = now,
            durationMs = System.currentTimeMillis() - started,
            accessLevel = level,
            storage = storageReader.read(maxAgeMs = 0),
            filesIndexed = count,
            sections = sections,
            duplicates = duplicates,
            emptyFolders = idx.emptyFolders,
            ownCacheBytes = ownCache,
            otherAppsCacheBytes = otherCache,
        )
        _report.value = report
        send(ScanEvent.Progress(ScanProgress(ScanStage.DONE, 1f, count)))
        send(ScanEvent.Completed(report))
    }.flowOn(Dispatchers.IO)

    override fun forget(ids: Set<String>) {
        if (ids.isEmpty()) return
        storageReader.invalidate()
        _index.update { idx -> idx?.copy(files = idx.files.filterNot { it.id in ids }) }
        _report.update { r ->
            r?.copy(
                sections = r.sections.map { s -> s.copy(items = s.items.filterNot { it.id in ids }) },
                duplicates = r.duplicates
                    .map { g -> g.copy(files = g.files.filterNot { it.id in ids }) }
                    .filter { it.files.size > 1 },
            )
        }
    }

    fun forgetEmptyFolders(paths: Set<String>) {
        _index.update { idx -> idx?.copy(emptyFolders = idx.emptyFolders.filterNot { it in paths }) }
        _report.update { r -> r?.copy(emptyFolders = r.emptyFolders.filterNot { it in paths }) }
    }

    fun markOwnCacheCleared() {
        _report.update { r -> r?.copy(ownCacheBytes = caches.ownCacheBytes()) }
    }

    fun clearOwnCache(): Long = caches.clearOwnCache().also { markOwnCacheCleared() }
}
