package com.optima.optimizer.ui.cleaner

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.optima.optimizer.R
import com.optima.optimizer.core.Permissions
import com.optima.optimizer.core.SystemIntents
import com.optima.optimizer.domain.model.FileCategory
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.model.JunkType
import com.optima.optimizer.domain.model.StorageAccessLevel
import com.optima.optimizer.domain.usecase.FileClassifier
import com.optima.optimizer.ui.components.InfoBanner
import com.optima.optimizer.ui.components.Tone
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons
import java.io.File

/**
 * Explains and requests storage access in context. Media access is a normal runtime
 * permission; "All files access" is optional and only unlocks the deep scan.
 */
@Composable
fun StorageAccessSection(level: StorageAccessLevel, onChanged: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onChanged() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { onChanged() }

    when (level) {
        StorageAccessLevel.FULL -> Unit
        StorageAccessLevel.NONE -> InfoBanner(
            title = stringResource(R.string.storage_access_title),
            text = stringResource(if (Permissions.supportsAllFilesAccess) R.string.storage_access_text else R.string.storage_access_text_legacy),
            tone = Tone.WARNING,
            icon = OptimaIcons.Folder,
            actionLabel = stringResource(if (Permissions.supportsAllFilesAccess) R.string.storage_grant_media else R.string.storage_grant),
            onAction = { launcher.launch(Permissions.storageRuntimePermissions()) },
            secondaryLabel = if (Permissions.supportsAllFilesAccess) stringResource(R.string.storage_grant_full) else null,
            onSecondary = { SystemIntents.open(context, SystemIntents.allFilesAccess(context)) },
            modifier = modifier,
        )
        StorageAccessLevel.MEDIA_ONLY -> InfoBanner(
            title = stringResource(R.string.storage_limited_title),
            text = stringResource(R.string.storage_limited_text),
            tone = Tone.INFO,
            icon = OptimaIcons.Info,
            actionLabel = stringResource(R.string.storage_grant_full),
            onAction = { SystemIntents.open(context, SystemIntents.allFilesAccess(context)) },
            modifier = modifier,
        )
    }
}

fun categoryIcon(category: FileCategory): ImageVector = when (category) {
    FileCategory.IMAGES -> OptimaIcons.Image
    FileCategory.VIDEOS -> OptimaIcons.Video
    FileCategory.AUDIO -> OptimaIcons.Audio
    FileCategory.DOCUMENTS -> OptimaIcons.Document
    FileCategory.ARCHIVES -> OptimaIcons.Archive
    FileCategory.APKS -> OptimaIcons.Apk
    FileCategory.OTHER -> OptimaIcons.File
}

fun categoryColor(category: FileCategory): Color = when (category) {
    FileCategory.IMAGES -> OptimaColors.Accent
    FileCategory.VIDEOS -> OptimaColors.Violet
    FileCategory.AUDIO -> OptimaColors.Accent2
    FileCategory.DOCUMENTS -> OptimaColors.Warning
    FileCategory.ARCHIVES -> Color(0xFFFF8A5C)
    FileCategory.APKS -> Color(0xFF8BD86B)
    FileCategory.OTHER -> OptimaColors.TextTertiary
}

fun categoryName(category: FileCategory): Int = when (category) {
    FileCategory.IMAGES -> R.string.cat_images
    FileCategory.VIDEOS -> R.string.cat_videos
    FileCategory.AUDIO -> R.string.cat_audio
    FileCategory.DOCUMENTS -> R.string.cat_documents
    FileCategory.ARCHIVES -> R.string.cat_archives
    FileCategory.APKS -> R.string.cat_apks
    FileCategory.OTHER -> R.string.cat_other
}

fun junkTitle(type: JunkType): Int = when (type) {
    JunkType.LARGE_FILES -> R.string.junk_large
    JunkType.DUPLICATES -> R.string.junk_duplicates
    JunkType.OLD_DOWNLOADS -> R.string.junk_old_downloads
    JunkType.APK_FILES -> R.string.junk_apks
    JunkType.TEMP_FILES -> R.string.junk_temp
    JunkType.THUMBNAILS -> R.string.junk_thumbnails
    JunkType.LOG_FILES -> R.string.junk_logs
    JunkType.EMPTY_FOLDERS -> R.string.junk_empty_folders
}

fun junkDescription(type: JunkType): Int = when (type) {
    JunkType.LARGE_FILES -> R.string.junk_large_desc
    JunkType.DUPLICATES -> R.string.junk_duplicates_desc
    JunkType.OLD_DOWNLOADS -> R.string.junk_old_downloads_desc
    JunkType.APK_FILES -> R.string.junk_apks_desc
    JunkType.TEMP_FILES -> R.string.junk_temp_desc
    JunkType.THUMBNAILS -> R.string.junk_thumbnails_desc
    JunkType.LOG_FILES -> R.string.junk_logs_desc
    JunkType.EMPTY_FOLDERS -> R.string.junk_empty_folders_desc
}

fun junkIcon(type: JunkType): ImageVector = when (type) {
    JunkType.LARGE_FILES -> OptimaIcons.Storage
    JunkType.DUPLICATES -> OptimaIcons.Copy
    JunkType.OLD_DOWNLOADS -> OptimaIcons.Download
    JunkType.APK_FILES -> OptimaIcons.Apk
    JunkType.TEMP_FILES -> OptimaIcons.Timer
    JunkType.THUMBNAILS -> OptimaIcons.Image
    JunkType.LOG_FILES -> OptimaIcons.Document
    JunkType.EMPTY_FOLDERS -> OptimaIcons.Folder
}

/** Opens a file in another app via its MediaStore URI or a FileProvider URI. */
fun openFile(context: Context, item: FileItem): Boolean {
    val uri: Uri = try {
        item.uri?.let { Uri.parse(it) }
            ?: item.path?.let { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(it)) }
            ?: return false
    } catch (e: Exception) {
        return false
    }
    val mime = item.mimeType
        ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(FileClassifier.extension(item.name))
        ?: "*/*"
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return SystemIntents.open(context, Intent.createChooser(view, null))
}
