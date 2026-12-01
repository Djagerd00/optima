package com.optima.optimizer.domain.usecase

import com.optima.optimizer.domain.model.DuplicateGroup
import com.optima.optimizer.domain.model.FileItem

/** Reads file content for fingerprinting. Implemented in the data layer. */
interface FingerprintSource {
    /** Hash of the first and last [chunkBytes] of the file plus its size, or null if unreadable. */
    fun partialHash(item: FileItem, chunkBytes: Int): String?

    /** Hash of the full content, or null if unreadable. */
    fun fullHash(item: FileItem): String?
}

/**
 * Three-step duplicate search:
 *  1. group by exact size (cheap),
 *  2. confirm with a partial hash of head + tail,
 *  3. confirm with a full-content hash when the file is small enough.
 * Groups that match only at step 2 are reported as "probable" (confirmed = false).
 */
class DuplicateDetector(
    private val source: FingerprintSource,
    private val minSizeBytes: Long = 50 * 1024L,
    private val fullHashLimitBytes: Long = 256L * 1024 * 1024,
    private val fullHashBudgetBytes: Long = 4L * 1024 * 1024 * 1024,
    private val maxCandidates: Int = 6000,
    private val partialChunkBytes: Int = 16 * 1024,
) {

    fun find(
        files: List<FileItem>,
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {},
    ): List<DuplicateGroup> {
        val bySize = files.asSequence()
            .filter { it.sizeBytes >= minSizeBytes }
            .groupBy { it.sizeBytes }
            .filterValues { it.size > 1 }

        // Prefer the biggest sizes: they waste the most space.
        val candidates = bySize.entries
            .sortedByDescending { it.key }
            .flatMap { it.value }
            .take(maxCandidates)
        if (candidates.isEmpty()) return emptyList()

        val bySizeLimited = candidates.groupBy { it.sizeBytes }.filterValues { it.size > 1 }
        val total = bySizeLimited.values.sumOf { it.size }.coerceAtLeast(1)
        var processed = 0
        var budget = fullHashBudgetBytes
        val result = mutableListOf<DuplicateGroup>()

        for ((size, sameSize) in bySizeLimited) {
            if (isCancelled()) break
            val byPartial = sameSize.mapNotNull { item ->
                processed++
                source.partialHash(item, partialChunkBytes)?.let { it to item }
            }.groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
            onProgress(processed.toFloat() / total)

            for ((partial, group) in byPartial) {
                if (isCancelled()) break
                val canFullHash = size <= fullHashLimitBytes && budget >= size * group.size
                if (canFullHash) {
                    budget -= size * group.size
                    group.mapNotNull { item -> source.fullHash(item)?.let { it to item } }
                        .groupBy({ it.first }, { it.second })
                        .filterValues { it.size > 1 }
                        .forEach { (hash, confirmed) ->
                            result += DuplicateGroup(hash, size, confirmed.sortedBy { it.lastModified }, confirmed = true)
                        }
                } else {
                    result += DuplicateGroup(partial, size, group.sortedBy { it.lastModified }, confirmed = false)
                }
            }
        }
        onProgress(1f)
        return result.sortedByDescending { it.wastedBytes }
    }
}
