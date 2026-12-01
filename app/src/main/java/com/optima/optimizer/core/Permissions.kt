package com.optima.optimizer.core

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.optima.optimizer.domain.model.StorageAccessLevel

/** Central place for every permission / special-access check used by the app. */
object Permissions {

    fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Runtime permissions that unlock media scanning (and full access on Android 8-10). */
    fun storageRuntimePermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
        )
        Build.VERSION.SDK_INT >= 30 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    fun hasMediaAccess(context: Context): Boolean = when {
        Build.VERSION.SDK_INT >= 33 -> storageRuntimePermissions().any { isGranted(context, it) }
        else -> isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** "All files access" exists only on Android 11+. Below that, legacy storage gives full access. */
    val supportsAllFilesAccess: Boolean get() = Build.VERSION.SDK_INT >= 30

    fun hasAllFilesAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else storageRuntimePermissions().all { isGranted(context, it) }

    fun storageAccessLevel(context: Context): StorageAccessLevel = when {
        hasAllFilesAccess(context) -> StorageAccessLevel.FULL
        Build.VERSION.SDK_INT >= 30 && hasMediaAccess(context) -> StorageAccessLevel.MEDIA_ONLY
        else -> StorageAccessLevel.NONE
    }

    /** Usage Access (PACKAGE_USAGE_STATS app-op) — app sizes, cache sizes and last-used dates. */
    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            context.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    fun hasNotificationPermission(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 33) isGranted(context, Manifest.permission.POST_NOTIFICATIONS) else true

    fun hasDndAccess(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true

    fun canWriteSettings(context: Context): Boolean = Settings.System.canWrite(context)
}
