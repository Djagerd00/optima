package com.optima.optimizer.ui.cleaner

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.optima.optimizer.domain.model.FileCategory
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.ui.components.IconBadge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private object ThumbCache {
    val cache = LruCache<String, ImageBitmap>(300)

    fun load(context: Context, item: FileItem, px: Int): ImageBitmap? {
        if (Build.VERSION.SDK_INT < 29) return null
        val size = Size(px, px)
        val bitmap: Bitmap? = try {
            val uri = item.uri
            val path = item.path
            when {
                uri != null -> context.contentResolver.loadThumbnail(Uri.parse(uri), size, null)
                path != null && item.category == FileCategory.IMAGES -> ThumbnailUtils.createImageThumbnail(File(path), size, null)
                path != null && item.category == FileCategory.VIDEOS -> ThumbnailUtils.createVideoThumbnail(File(path), size, null)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
        return bitmap?.asImageBitmap()?.also { cache.put(item.id, it) }
    }
}

/** Real preview for photos and videos (Android 10+); category icon for everything else. */
@Composable
fun FileThumbnail(item: FileItem, size: Dp) {
    val visual = item.category == FileCategory.IMAGES || item.category == FileCategory.VIDEOS
    if (!visual || Build.VERSION.SDK_INT < 29) {
        IconBadge(categoryIcon(item.category), categoryColor(item.category), size)
        return
    }
    val context = LocalContext.current
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    val thumb by produceState(initialValue = ThumbCache.cache.get(item.id), item.id) {
        if (value == null) value = withContext(Dispatchers.IO) { ThumbCache.load(context, item, px) }
    }
    val bitmap = thumb
    if (bitmap != null) {
        Image(
            bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)),
        )
    } else {
        IconBadge(categoryIcon(item.category), categoryColor(item.category), size)
    }
}
