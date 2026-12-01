package com.optima.optimizer.ui.common

import android.content.Context
import android.text.format.Formatter
import android.util.LruCache
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.optima.optimizer.OptimaApp
import com.optima.optimizer.R
import com.optima.optimizer.di.AppContainer
import com.optima.optimizer.ui.theme.OptimaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

// ---------- Dependency access ----------

fun Context.container(): AppContainer = (applicationContext as OptimaApp).container

/** Creates a ViewModel with dependencies from the app container. */
@Composable
inline fun <reified VM : ViewModel> optimaViewModel(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val container = LocalContext.current.container()
    return viewModel(key = key, factory = viewModelFactory { initializer { create(container) } })
}

// ---------- One-shot messages ----------

/** Wraps a byte count so the UI formats it with the user's locale. */
data class BytesArg(val bytes: Long)

data class UiMessage(@StringRes val resId: Int, val args: List<Any> = emptyList(), val id: Long = System.nanoTime())

fun Context.resolve(message: UiMessage): String {
    val args = message.args.map { if (it is BytesArg) formatBytes(it.bytes) else it }.toTypedArray()
    return if (args.isEmpty()) getString(message.resId) else getString(message.resId, *args)
}

// ---------- Formatting ----------

fun Context.formatBytes(bytes: Long): String = Formatter.formatShortFileSize(this, bytes.coerceAtLeast(0))

@Composable
fun bytes(value: Long): String = LocalContext.current.formatBytes(value)

@Composable
fun currentLocale(): Locale {
    val locales = LocalConfiguration.current.locales
    return if (locales.isEmpty) Locale.getDefault() else locales[0] ?: Locale.getDefault()
}

@Composable
fun formatDateTime(ms: Long): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(currentLocale())
        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

@Composable
fun formatDate(ms: Long): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(currentLocale())
        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

@Composable
fun formatTime(ms: Long): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(currentLocale())
        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

@Composable
fun formatTemp(c: Float?): String = if (c == null) "—" else String.format(currentLocale(), "%.1f°C", c)

@Composable
fun formatDecimal(value: Float, digits: Int = 1): String = String.format(currentLocale(), "%.${digits}f", value)

fun percent(fraction: Float): String = "${(fraction * 100).roundToInt()}%"

fun Context.formatDuration(ms: Long): String {
    val totalMin = ms / 60_000
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 -> getString(R.string.duration_h_m, h, m)
        m > 0 -> getString(R.string.duration_m, m)
        else -> getString(R.string.duration_s, (ms / 1000).coerceAtLeast(0))
    }
}

@Composable
fun formatDuration(ms: Long): String = LocalContext.current.formatDuration(ms)

fun formatFreq(khz: Long?): String = when {
    khz == null -> "—"
    khz >= 1_000_000 -> String.format(Locale.US, "%.2f GHz", khz / 1_000_000f)
    else -> "${khz / 1000} MHz"
}

// ---------- App icons ----------

object AppIconCache {
    private val cache = LruCache<String, ImageBitmap>(256)

    fun get(pkg: String): ImageBitmap? = cache.get(pkg)

    fun load(context: Context, pkg: String, px: Int): ImageBitmap? = try {
        val drawable = context.packageManager.getApplicationIcon(pkg)
        drawable.toBitmap(px, px).asImageBitmap().also { cache.put(pkg, it) }
    } catch (e: Exception) {
        null
    }
}

@Composable
fun AppIcon(packageName: String, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    val icon by produceState(initialValue = AppIconCache.get(packageName), packageName) {
        if (value == null) value = withContext(Dispatchers.IO) { AppIconCache.load(context, packageName, px) }
    }
    val shape = RoundedCornerShape(size * 0.28f)
    val bitmap = icon
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = modifier.size(size).clip(shape))
    } else {
        Box(modifier.size(size).clip(shape).background(OptimaColors.CardHigh))
    }
}

@Composable
fun rememberAppLabel(packageName: String): String {
    val context = LocalContext.current
    val label by produceState(initialValue = packageName, packageName) {
        value = withContext(Dispatchers.IO) {
            try {
                val pm = context.packageManager
                @Suppress("DEPRECATION")
                pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
            } catch (e: Exception) {
                packageName
            }
        }
    }
    return label
}
