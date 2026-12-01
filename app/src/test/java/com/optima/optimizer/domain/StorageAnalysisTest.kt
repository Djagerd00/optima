package com.optima.optimizer.domain

import com.optima.optimizer.domain.TestData.DAY
import com.optima.optimizer.domain.TestData.MB
import com.optima.optimizer.domain.TestData.file
import com.optima.optimizer.domain.model.FileCategory
import com.optima.optimizer.domain.model.FileIndex
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.model.JunkType
import com.optima.optimizer.domain.model.ScanReport
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.model.StorageInfo
import com.optima.optimizer.domain.usecase.DuplicateDetector
import com.optima.optimizer.domain.usecase.FileClassifier
import com.optima.optimizer.domain.usecase.FingerprintSource
import com.optima.optimizer.domain.usecase.JunkAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageAnalysisTest {

    @Test
    fun classifierRecognisesTypes() {
        assertEquals(FileCategory.IMAGES, FileClassifier.categorize("IMG_1.JPG", null))
        assertEquals(FileCategory.VIDEOS, FileClassifier.categorize("clip", "video/mp4"))
        assertEquals(FileCategory.APKS, FileClassifier.categorize("app.apk", null))
        assertEquals(FileCategory.DOCUMENTS, FileClassifier.categorize("report.pdf", null))
        assertEquals(FileCategory.ARCHIVES, FileClassifier.categorize("backup.zip", null))
        assertEquals(FileCategory.OTHER, FileClassifier.categorize("data.bin", null))
        assertTrue(FileClassifier.isTempFile("video.mp4.part"))
        assertTrue(FileClassifier.isTempFile("~\$report.docx"))
        assertFalse(FileClassifier.isTempFile(".nomedia"))
        assertTrue(FileClassifier.isThumbnailCache("DCIM/.thumbnails"))
    }

    @Test
    fun junkAnalyzerFindsSections() {
        val now = 100 * DAY
        val index = FileIndex(
            accessLevel = StorageAccessLevel.FULL,
            files = listOf(
                file("Movies/big.mp4", 900 * MB, now - DAY),
                file("Download/old.zip", 30 * MB, now - 90 * DAY),
                file("Download/new.zip", 30 * MB, now - 5 * DAY),
                file("Download/setup.apk", 60 * MB, now - 2 * DAY),
                file("DCIM/.thumbnails/1.jpg", 2 * MB, now),
                file("Documents/x.tmp", 1 * MB, now),
                file("Android/media/app.log", 3 * MB, now),
            ),
            emptyFolders = emptyList(), timestamp = now, durationMs = 1, truncated = false,
        )
        val sections = JunkAnalyzer().analyze(index, JunkAnalyzer.Params(100 * MB, 60 * DAY, now))
        fun ids(t: JunkType) = sections.first { it.type == t }.items.map { it.name }

        assertEquals(listOf("big.mp4"), ids(JunkType.LARGE_FILES))
        assertEquals(listOf("old.zip"), ids(JunkType.OLD_DOWNLOADS))
        assertEquals(listOf("setup.apk"), ids(JunkType.APK_FILES))
        assertEquals(listOf("1.jpg"), ids(JunkType.THUMBNAILS))
        assertEquals(listOf("x.tmp"), ids(JunkType.TEMP_FILES))
        assertEquals(listOf("app.log"), ids(JunkType.LOG_FILES))
    }

    @Test
    fun mediaOnlyAccessHasNoTempSections() {
        val index = FileIndex(StorageAccessLevel.MEDIA_ONLY, listOf(file("x/a.tmp", MB)), emptyList(), 0, 0, false)
        val sections = JunkAnalyzer().analyze(index, JunkAnalyzer.Params(100 * MB, DAY, 10 * DAY))
        assertTrue(sections.none { it.type == JunkType.TEMP_FILES })
    }

    @Test
    fun folderUsageAggregates() {
        val files = listOf(file("DCIM/Camera/a.jpg", 10), file("DCIM/Camera/b.jpg", 20), file("DCIM/Shots/c.jpg", 5), file("Music/d.mp3", 7))
        val top = JunkAnalyzer().folderUsage(files)
        assertEquals("DCIM", top[0].relativePath)
        assertEquals(35L, top[0].bytes)
        val sub = JunkAnalyzer().folderUsage(files, depth = 2, parent = "DCIM")
        assertEquals(listOf("DCIM/Camera", "DCIM/Shots"), sub.map { it.relativePath })
    }

    /** Fake content store: file id -> bytes. */
    private class FakeSource(val content: Map<String, String>) : FingerprintSource {
        var fullHashes = 0
        override fun partialHash(item: FileItem, chunkBytes: Int): String? =
            content[item.id]?.let { it.take(2) + it.takeLast(2) + item.sizeBytes }
        override fun fullHash(item: FileItem): String? { fullHashes++; return content[item.id] }
    }

    @Test
    fun duplicateDetectorConfirmsByFullHash() {
        val size = 100 * 1024L
        val a = file("A/one.jpg", size, modified = 10)
        val b = file("B/one-copy.jpg", size, modified = 20)
        val c = file("C/same-size-diff-middle.jpg", size, modified = 30)
        val d = file("D/unique.jpg", size + 1)
        val src = FakeSource(mapOf(a.id to "abXXcd", b.id to "abXXcd", c.id to "abYYcd", d.id to "zzzz"))
        val groups = DuplicateDetector(src).find(listOf(a, b, c, d))
        assertEquals(1, groups.size)
        val g = groups.single()
        assertTrue(g.confirmed)
        assertEquals(listOf(a.id, b.id), g.files.map { it.id })
        assertEquals(a.id, g.suggestedKeep.id)
        assertEquals(size, g.wastedBytes)
    }

    @Test
    fun hugeFilesAreOnlyProbableDuplicates() {
        val size = 300 * MB
        val a = file("A/x.mkv", size)
        val b = file("B/x.mkv", size)
        val src = FakeSource(mapOf(a.id to "same", b.id to "same"))
        val groups = DuplicateDetector(src).find(listOf(a, b))
        assertFalse(groups.single().confirmed)
        assertEquals(0, src.fullHashes)
    }

    @Test
    fun reclaimableExcludesLargeFilesAndKeepsOneDuplicate() {
        val big = file("Movies/big.mp4", 900 * MB)
        val apk = file("Download/a.apk", 50 * MB)
        val d1 = file("A/p.jpg", 10 * MB, modified = 1)
        val d2 = file("B/p.jpg", 10 * MB, modified = 2)
        val report = ScanReport(
            timestamp = 0, durationMs = 0, accessLevel = StorageAccessLevel.FULL, storage = StorageInfo(1, 1),
            filesIndexed = 4,
            sections = listOf(
                com.optima.optimizer.domain.model.JunkSection(JunkType.LARGE_FILES, listOf(big)),
                com.optima.optimizer.domain.model.JunkSection(JunkType.APK_FILES, listOf(apk)),
                com.optima.optimizer.domain.model.JunkSection(JunkType.OLD_DOWNLOADS, listOf(apk)),
            ),
            duplicates = listOf(com.optima.optimizer.domain.model.DuplicateGroup("h", 10 * MB, listOf(d1, d2), true)),
            emptyFolders = emptyList(), ownCacheBytes = 1 * MB, otherAppsCacheBytes = null,
        )
        assertEquals(50 * MB + 10 * MB + 1 * MB, report.reclaimableBytes)
    }
}
