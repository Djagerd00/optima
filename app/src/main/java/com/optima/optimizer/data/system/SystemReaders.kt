package com.optima.optimizer.data.system

import android.app.ActivityManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.storage.StorageManager
import com.optima.optimizer.domain.model.CpuCore
import com.optima.optimizer.domain.model.CpuInfo
import com.optima.optimizer.domain.model.MemoryInfo
import com.optima.optimizer.domain.model.StorageInfo
import com.optima.optimizer.domain.model.ThermalInfo
import com.optima.optimizer.domain.model.ThermalSensor
import com.optima.optimizer.domain.model.ThermalStatus
import java.io.File

/** Reads a small sysfs/procfs file; returns null when SELinux or the kernel hides it. */
internal fun readSysFile(path: String): String? = try {
    File(path).takeIf { it.canRead() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
} catch (e: Exception) {
    null
}

class MemoryReader(context: Context) {
    private val activityManager = context.getSystemService(ActivityManager::class.java)

    fun read(): MemoryInfo {
        val mi = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(mi)
        val proc = readProcMeminfo()
        return MemoryInfo(
            totalBytes = mi.totalMem,
            availableBytes = mi.availMem,
            thresholdBytes = mi.threshold,
            isLowMemory = mi.lowMemory,
            cachedBytes = proc["Cached"]?.times(1024),
            swapTotalBytes = proc["SwapTotal"]?.times(1024)?.takeIf { it > 0 },
            swapFreeBytes = proc["SwapFree"]?.times(1024),
        )
    }

    private fun readProcMeminfo(): Map<String, Long> {
        val text = readSysFile("/proc/meminfo") ?: return emptyMap()
        val result = HashMap<String, Long>()
        text.lineSequence().forEach { line ->
            val parts = line.split(Regex("\\s+"))
            if (parts.size >= 2) {
                val value = parts[1].toLongOrNull()
                if (value != null) result[parts[0].trimEnd(':')] = value
            }
        }
        return result
    }
}

/**
 * CPU information from public sysfs nodes. Since Android 8 apps cannot read /proc/stat,
 * so a real system-wide CPU utilisation percentage is not available. We report per-core
 * current frequencies instead (readable on most devices) and say so in the UI.
 */
class CpuReader {

    private val coreCount: Int by lazy { parsePossibleCores() ?: Runtime.getRuntime().availableProcessors() }
    private val maxFreq = HashMap<Int, Long>()
    private val minFreq = HashMap<Int, Long>()

    private val socName: String? by lazy {
        val fromBuild = if (Build.VERSION.SDK_INT >= 31) {
            listOf(Build.SOC_MANUFACTURER, Build.SOC_MODEL)
                .filter { it.isNotBlank() && !it.equals(Build.UNKNOWN, ignoreCase = true) }
                .joinToString(" ")
                .takeIf { it.isNotBlank() }
        } else null
        fromBuild ?: cpuInfoField("Hardware") ?: cpuInfoField("model name")
    }

    fun read(): CpuInfo {
        val cores = (0 until coreCount).map { i ->
            val base = "/sys/devices/system/cpu/cpu$i"
            val online = i == 0 || readSysFile("$base/online") != "0"
            val cur = readSysFile("$base/cpufreq/scaling_cur_freq")?.toLongOrNull()
            val max = maxFreq[i] ?: readSysFile("$base/cpufreq/cpuinfo_max_freq")?.toLongOrNull()?.also { maxFreq[i] = it }
            val min = minFreq[i] ?: readSysFile("$base/cpufreq/cpuinfo_min_freq")?.toLongOrNull()?.also { minFreq[i] = it }
            CpuCore(i, online, if (online) cur else null, min, max)
        }
        return CpuInfo(
            coreCount = coreCount,
            cores = cores,
            socName = socName,
            hardware = Build.HARDWARE.takeIf { it.isNotBlank() },
            abis = Build.SUPPORTED_ABIS.toList(),
            governor = readSysFile("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor"),
        )
    }

    private fun parsePossibleCores(): Int? {
        val text = readSysFile("/sys/devices/system/cpu/possible") ?: return null
        // Format: "0-7" or "0-3,4-7"
        return text.split(',').sumOf { part ->
            val bounds = part.split('-').mapNotNull { it.trim().toIntOrNull() }
            when (bounds.size) {
                1 -> 1
                2 -> bounds[1] - bounds[0] + 1
                else -> 0
            }
        }.takeIf { it > 0 }
    }

    private fun cpuInfoField(name: String): String? =
        readSysFile("/proc/cpuinfo")?.lineSequence()
            ?.firstOrNull { it.startsWith(name, ignoreCase = true) }
            ?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }
}

class ThermalReader(context: Context) {
    private val powerManager = context.getSystemService(PowerManager::class.java)

    /** CPU-related thermal zones that are readable on this device (discovered once). */
    private val zones: List<Pair<String, String>> by lazy { discoverZones() }

    fun read(batteryTempC: Float?): ThermalInfo {
        val status = if (Build.VERSION.SDK_INT >= 29 && powerManager != null) {
            ThermalStatus.fromLevel(powerManager.currentThermalStatus)
        } else ThermalStatus.UNSUPPORTED
        val headroom = if (Build.VERSION.SDK_INT >= 30 && powerManager != null) {
            try {
                powerManager.getThermalHeadroom(0).takeIf { !it.isNaN() && it >= 0f }
            } catch (e: Exception) {
                null
            }
        } else null
        val sensors = zones.mapNotNull { (name, path) -> readTemp(path)?.let { ThermalSensor(name, it) } }
        return ThermalInfo(status, headroom, batteryTempC, sensors)
    }

    private fun discoverZones(): List<Pair<String, String>> {
        val root = File("/sys/class/thermal")
        val dirs = try {
            root.listFiles { f -> f.name.startsWith("thermal_zone") }?.toList().orEmpty()
        } catch (e: Exception) {
            emptyList()
        }
        val keywords = listOf("cpu", "tsens", "soc", "cluster", "mtktscpu")
        return dirs.asSequence()
            .mapNotNull { dir ->
                val type = readSysFile("${dir.path}/type") ?: return@mapNotNull null
                val lower = type.lowercase()
                if (keywords.none { lower.contains(it) }) return@mapNotNull null
                val tempPath = "${dir.path}/temp"
                if (readTemp(tempPath) == null) null else type to tempPath
            }
            .distinctBy { it.first }
            .take(8)
            .toList()
    }

    private fun readTemp(path: String): Float? {
        val raw = readSysFile(path)?.toFloatOrNull() ?: return null
        val c = if (raw > 1000f) raw / 1000f else if (raw > 200f) raw / 10f else raw
        return c.takeIf { it in 1f..150f }
    }
}

class StorageReader(context: Context) {
    private val statsManager = context.getSystemService(StorageStatsManager::class.java)
    @Volatile private var cached: StorageInfo? = null
    @Volatile private var cachedAt = 0L

    fun read(maxAgeMs: Long = 10_000): StorageInfo {
        val now = System.currentTimeMillis()
        cached?.let { if (now - cachedAt < maxAgeMs) return it }
        val info = try {
            // Same source as the system Settings app: advertised total, real free space.
            val sm = statsManager ?: error("StorageStatsManager unavailable")
            StorageInfo(
                sm.getTotalBytes(StorageManager.UUID_DEFAULT),
                sm.getFreeBytes(StorageManager.UUID_DEFAULT),
            )
        } catch (e: Exception) {
            val st = StatFs(Environment.getDataDirectory().path)
            StorageInfo(st.totalBytes, st.availableBytes)
        }
        cached = info
        cachedAt = now
        return info
    }

    fun invalidate() {
        cachedAt = 0L
    }
}
