package com.optima.optimizer.core

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log

/**
 * Builders for the system screens OPTIMA hands the user over to. Android does not let
 * third-party apps perform these actions directly, so we open the official page instead.
 */
object SystemIntents {

    private const val TAG = "SystemIntents"
    private const val ACTION_CLEAR_APP_CACHE = "android.os.storage.action.CLEAR_APP_CACHE"
    private const val ACTION_MANAGE_STORAGE = "android.os.storage.action.MANAGE_STORAGE"

    private fun packageUri(pkg: String): Uri = Uri.fromParts("package", pkg, null)

    fun appDetails(pkg: String) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(pkg))

    fun uninstall(pkg: String) = Intent(Intent.ACTION_DELETE, packageUri(pkg))

    fun launchApp(context: Context, pkg: String): Intent? = context.packageManager.getLaunchIntentForPackage(pkg)

    fun usageAccess() = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)

    fun allFilesAccess(context: Context): List<Intent> = if (Build.VERSION.SDK_INT >= 30) {
        listOf(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
        )
    } else listOf(appDetails(context.packageName))

    fun appNotificationSettings(context: Context) = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    fun dndAccess() = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

    fun writeSettings(context: Context) = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))

    fun batterySaver() = Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)

    fun batteryUsage() = Intent(Intent.ACTION_POWER_USAGE_SUMMARY)

    fun securitySettings() = Intent(Settings.ACTION_SECURITY_SETTINGS)

    fun privacySettings() = Intent(Settings.ACTION_PRIVACY_SETTINGS)

    fun developerSettings() = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)

    fun displaySettings() = Intent(Settings.ACTION_DISPLAY_SETTINGS)

    fun soundSettings() = Intent(Settings.ACTION_SOUND_SETTINGS)

    fun zenSettings() = Intent("android.settings.ZEN_MODE_SETTINGS")

    fun accessibilitySettings() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)

    fun deviceInfo() = Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)

    fun storageSettings() = Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)

    /** System "free up space" screen (Android 7.1+, handled by the device's storage manager). */
    fun manageStorage() = Intent(ACTION_MANAGE_STORAGE)

    /** System dialog that clears the cache of all apps (Android 11+, requires All files access). */
    fun clearAllAppsCache() = Intent(ACTION_CLEAR_APP_CACHE)

    fun overlaySettings(pkg: String) = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg"))

    fun unknownSources(pkg: String) = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$pkg"))

    fun allSettings() = Intent(Settings.ACTION_SETTINGS)

    /**
     * Starts the first intent that resolves. Returns false if none could be opened,
     * so the UI can show an honest "not available on this device" message.
     */
    fun open(context: Context, vararg intents: Intent): Boolean {
        for (intent in intents) {
            try {
                if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return true
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "No activity for ${intent.action}")
            } catch (e: SecurityException) {
                Log.w(TAG, "Not allowed to open ${intent.action}", e)
            }
        }
        return false
    }

    fun open(context: Context, intents: List<Intent>): Boolean = open(context, *intents.toTypedArray())
}
