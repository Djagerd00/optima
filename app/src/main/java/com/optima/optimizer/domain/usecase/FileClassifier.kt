package com.optima.optimizer.domain.usecase

import com.optima.optimizer.domain.model.FileCategory

/** Classifies files by MIME type / extension and recognises well-known temporary files. */
object FileClassifier {

    private val documentExt = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "txt",
        "csv", "md", "epub", "fb2", "djvu", "pages", "numbers", "key", "json", "xml", "html", "htm",
    )
    private val archiveExt = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst")
    private val apkExt = setOf("apk", "apks", "xapk", "apkm")
    private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "dng", "raw", "avif")
    private val videoExt = setOf("mp4", "mkv", "mov", "avi", "3gp", "webm", "m4v", "ts", "wmv", "flv")
    private val audioExt = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "amr", "wma", "mid", "midi")

    private val tempExt = setOf("tmp", "temp", "part", "partial", "crdownload", "swp", "dmp")
    private val logExt = setOf("log", "trace")

    /** Top-level folders that ship with Android and must never be reported as "empty junk". */
    val standardFolders = setOf(
        "dcim", "download", "downloads", "pictures", "music", "movies", "documents", "alarms",
        "notifications", "podcasts", "ringtones", "recordings", "audiobooks", "android", "screenshots",
    )

    fun extension(name: String): String = name.substringAfterLast('.', "").lowercase()

    fun categorize(name: String, mimeType: String?): FileCategory {
        val ext = extension(name)
        if (ext in apkExt || mimeType == "application/vnd.android.package-archive") return FileCategory.APKS
        val mime = mimeType?.lowercase().orEmpty()
        return when {
            mime.startsWith("image/") || ext in imageExt -> FileCategory.IMAGES
            mime.startsWith("video/") || ext in videoExt -> FileCategory.VIDEOS
            mime.startsWith("audio/") || ext in audioExt -> FileCategory.AUDIO
            ext in archiveExt || mime.contains("zip") || mime.contains("compressed") -> FileCategory.ARCHIVES
            ext in documentExt || mime.startsWith("text/") || mime == "application/pdf" ||
                mime.contains("document") || mime.contains("spreadsheet") || mime.contains("presentation") -> FileCategory.DOCUMENTS
            else -> FileCategory.OTHER
        }
    }

    fun isTempFile(name: String): Boolean {
        if (name == ".nomedia") return false
        val ext = extension(name)
        return ext in tempExt || name.startsWith("~$") || name.endsWith("~")
    }

    fun isLogFile(name: String): Boolean = extension(name) in logExt

    /** Files inside ".thumbnails" folders are regenerated automatically by gallery apps. */
    fun isThumbnailCache(relativeFolder: String): Boolean =
        relativeFolder.split('/').any { it.equals(".thumbnails", ignoreCase = true) }

    fun isApk(name: String): Boolean = extension(name) in apkExt
}
