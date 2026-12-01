package com.optima.optimizer.data.files

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import com.optima.optimizer.core.Permissions
import java.io.File

/**
 * Cache sizes. OPTIMA can clear only its own cache; Android (API 23+) does not allow
 * third-party apps to delete other apps' caches. Other caches are measured (with Usage
 * Access) and the user is offered the system cleanup dialog or the app's settings page.
 */
class CacheInspector(private val context: Context) {

    fun ownCacheBytes(): Long = dirSize(context.cacheDir) + (context.externalCacheDir?.let { dirSize(it) } ?: 0L)

    /** Clears OPTIMA's own cache directories. Returns freed bytes. */
    fun clearOwnCache(): Long {
        val before = ownCacheBytes()
        listOfNotNull(context.cacheDir, context.externalCacheDir).forEach { dir ->
            dir.listFiles()?.forEach { it.deleteRecursively() }
        }
        return (before - ownCacheBytes()).coerceAtLeast(0)
    }

    /** Sum of other apps' cache sizes. Null without Usage Access. */
    fun otherAppsCacheBytes(): Long? {
        if (!Permissions.hasUsageAccess(context)) return null
        val ssm = context.getSystemService(StorageStatsManager::class.java) ?: return null
        val user = Process.myUserHandle()
        return installedApps().filter { it.packageName != context.packageName }.sumOf { app ->
            try {
                ssm.queryStatsForPackage(app.storageUuid, app.packageName, user).cacheBytes
            } catch (e: Exception) {
                0L
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun installedApps(): List<ApplicationInfo> = try {
        if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        } else {
            context.packageManager.getInstalledApplications(0)
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun dirSize(dir: File): Long = try {
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    } catch (e: Exception) {
        0L
    }
}
