package com.optima.optimizer.data.apps

import android.app.usage.StorageStatsManager
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import androidx.core.content.pm.PackageInfoCompat
import com.optima.optimizer.core.Permissions
import com.optima.optimizer.domain.model.AppInfo
import com.optima.optimizer.domain.model.AppsSummary
import com.optima.optimizer.domain.repository.AppsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal const val DAY_MS = 24 * 3_600_000L

@Suppress("DEPRECATION")
internal fun PackageManager.installedPackagesCompat(flags: Int): List<PackageInfo> = try {
    if (Build.VERSION.SDK_INT >= 33) getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
    else getInstalledPackages(flags)
} catch (e: Exception) {
    emptyList()
}

/** Usage statistics (requires the user to grant Usage Access). */
class UsageStatsReader(private val context: Context) {

    /** Aggregated usage per package for the last [windowMs]. Null without Usage Access. */
    fun usage(windowMs: Long = 365 * DAY_MS): Map<String, UsageStats>? {
        if (!Permissions.hasUsageAccess(context)) return null
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        return try {
            usm.queryAndAggregateUsageStats(now - windowMs, now)
        } catch (e: Exception) {
            null
        }
    }

    /** Apps that were in the foreground recently, most recent first. */
    fun recentlyActive(windowMs: Long = 3 * 3_600_000L, limit: Int = 8): List<Pair<String, Long>>? =
        usage(windowMs)?.values
            ?.filter { it.lastTimeUsed > System.currentTimeMillis() - windowMs && it.packageName != context.packageName }
            ?.sortedByDescending { it.lastTimeUsed }
            ?.take(limit)
            ?.map { it.packageName to it.lastTimeUsed }
}

class AppsRepositoryImpl(
    private val context: Context,
    private val usageReader: UsageStatsReader,
) : AppsRepository {

    override suspend fun loadApps(): List<AppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val usage = usageReader.usage()
        val storageStats = if (usage != null) context.getSystemService(StorageStatsManager::class.java) else null
        val user = Process.myUserHandle()
        val launchable = launchablePackages(pm)

        pm.installedPackagesCompat(0).mapNotNull { pi ->
            val ai: ApplicationInfo = pi.applicationInfo ?: return@mapNotNull null
            val pkg = pi.packageName
            val stats = storageStats?.let {
                try {
                    it.queryStatsForPackage(ai.storageUuid, pkg, user)
                } catch (e: Exception) {
                    null
                }
            }
            val use = usage?.get(pkg)
            AppInfo(
                packageName = pkg,
                label = try { ai.loadLabel(pm).toString() } catch (e: Exception) { pkg },
                versionName = pi.versionName,
                versionCode = PackageInfoCompat.getLongVersionCode(pi),
                isSystem = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                isUpdatedSystem = ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0,
                isGame = isGame(ai),
                isLaunchable = pkg in launchable,
                firstInstallTime = pi.firstInstallTime,
                lastUpdateTime = pi.lastUpdateTime,
                targetSdk = ai.targetSdkVersion,
                apkBytes = apkSize(ai),
                appBytes = stats?.appBytes,
                dataBytes = stats?.dataBytes,
                cacheBytes = stats?.cacheBytes,
                // 0 = Usage Access granted but no use recorded in the query window.
                lastUsedTime = if (usage == null) null else use?.lastTimeUsed?.takeIf { it > 0 } ?: 0L,
                foregroundTimeMs = use?.totalTimeInForeground,
                installerPackage = installer(pm, pkg),
            )
        }.sortedBy { it.label.lowercase() }
    }

    override suspend fun launchableApps(): List<AppInfo> =
        loadApps().filter { it.isLaunchable && it.packageName != context.packageName }

    private fun launchablePackages(pm: PackageManager): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return try {
            @Suppress("DEPRECATION")
            val list = if (Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                pm.queryIntentActivities(intent, 0)
            }
            list.mapNotNull { it.activityInfo?.packageName }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    @Suppress("DEPRECATION")
    private fun isGame(ai: ApplicationInfo): Boolean =
        ai.category == ApplicationInfo.CATEGORY_GAME || ai.flags and ApplicationInfo.FLAG_IS_GAME != 0

    private fun apkSize(ai: ApplicationInfo): Long {
        val main = ai.sourceDir?.let { File(it).length() } ?: 0L
        val splits = ai.splitSourceDirs?.sumOf { File(it).length() } ?: 0L
        return main + splits
    }

    @Suppress("DEPRECATION")
    private fun installer(pm: PackageManager, pkg: String): String? = try {
        if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName
        else pm.getInstallerPackageName(pkg)
    } catch (e: Exception) {
        null
    }

    companion object {
        /** User apps not opened for 30+ days (only meaningful with Usage Access). */
        fun summarize(apps: List<AppInfo>, now: Long): AppsSummary {
            val user = apps.filter { !it.isSystem }
            val hasUsage = apps.any { it.lastUsedTime != null }
            val unused = if (!hasUsage) null else user.filter { isUnused(it, now) }
            return AppsSummary(
                userAppsCount = user.size,
                unusedApps = unused?.size,
                unusedAppsBytes = unused?.sumOf { it.totalBytes },
            )
        }

        fun isUnused(app: AppInfo, now: Long): Boolean {
            val last = app.lastUsedTime ?: return false
            return !app.isSystem && app.isLaunchable && now - app.firstInstallTime > 30 * DAY_MS && now - last > 30 * DAY_MS
        }
    }
}
