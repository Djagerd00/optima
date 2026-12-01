package com.optima.optimizer.data.apps

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import com.optima.optimizer.domain.model.AppPrivacy
import com.optima.optimizer.domain.model.CheckState
import com.optima.optimizer.domain.model.PermissionGroup
import com.optima.optimizer.domain.model.PrivacyReport
import com.optima.optimizer.domain.model.SecurityCheck
import com.optima.optimizer.domain.model.SecurityCheckType
import com.optima.optimizer.domain.model.SpecialAccess
import com.optima.optimizer.domain.repository.PrivacyRepository
import com.optima.optimizer.domain.usecase.PrivacyRiskScorer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Privacy analysis based on public APIs:
 *  - granted runtime permissions (PackageInfo.requestedPermissionsFlags),
 *  - enabled accessibility services, notification listeners and device admins (confirmed active),
 *  - special accesses declared in the manifest (Android does not expose their state for other apps).
 */
class PrivacyRepositoryImpl(
    private val context: Context,
    private val usageReader: UsageStatsReader,
) : PrivacyRepository {

    private val _last = MutableStateFlow<PrivacyReport?>(null)
    override val lastReport: StateFlow<PrivacyReport?> = _last.asStateFlow()

    override suspend fun analyze(): PrivacyReport = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val accessibility = enabledAccessibilityPackages()
        val listeners = try {
            NotificationManagerCompat.getEnabledListenerPackages(context)
        } catch (e: Exception) {
            emptySet()
        }
        val admins = try {
            context.getSystemService(DevicePolicyManager::class.java)?.activeAdmins?.map { it.packageName }?.toSet().orEmpty()
        } catch (e: Exception) {
            emptySet()
        }
        val usage = usageReader.usage()

        val apps = pm.installedPackagesCompat(PackageManager.GET_PERMISSIONS).mapNotNull { pi ->
            val ai = pi.applicationInfo ?: return@mapNotNull null
            val requested = pi.requestedPermissions?.toList().orEmpty()
            val flags = pi.requestedPermissionsFlags ?: IntArray(0)
            val granted = requested.filterIndexed { i, _ ->
                i < flags.size && flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
            }.toSet()
            val groups = granted.mapNotNull { permissionGroups[it] }.toSet()
            val requestedSpecial = requested.mapNotNull { specialPermissions[it] }.toSet()
            val active = buildSet {
                if (pi.packageName in accessibility) add(SpecialAccess.ACCESSIBILITY_SERVICE)
                if (pi.packageName in listeners) add(SpecialAccess.NOTIFICATION_LISTENER)
                if (pi.packageName in admins) add(SpecialAccess.DEVICE_ADMIN)
            }
            if (groups.isEmpty() && active.isEmpty() && requestedSpecial.isEmpty()) return@mapNotNull null
            AppPrivacy(
                packageName = pi.packageName,
                label = try { ai.loadLabel(pm).toString() } catch (e: Exception) { pi.packageName },
                isSystem = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                grantedGroups = groups,
                activeSpecial = active,
                requestedSpecial = requestedSpecial,
                lastUsedTime = if (usage == null) null else usage[pi.packageName]?.lastTimeUsed?.takeIf { it > 0 } ?: 0L,
                riskScore = PrivacyRiskScorer.score(groups, active, requestedSpecial),
            )
        }.sortedByDescending { it.riskScore }

        val report = PrivacyReport(apps, securityChecks(apps), System.currentTimeMillis())
        _last.value = report
        report
    }

    private fun enabledAccessibilityPackages(): Set<String> = try {
        context.getSystemService(AccessibilityManager::class.java)
            ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.mapNotNull { it.resolveInfo?.serviceInfo?.packageName }
            ?.toSet()
            .orEmpty()
    } catch (e: Exception) {
        emptySet()
    }

    private fun securityChecks(apps: List<AppPrivacy>): List<SecurityCheck> {
        val resolver = context.contentResolver
        val checks = mutableListOf<SecurityCheck>()

        val keyguard = context.getSystemService(KeyguardManager::class.java)
        checks += SecurityCheck(
            SecurityCheckType.SCREEN_LOCK,
            when (keyguard?.isDeviceSecure) {
                true -> CheckState.OK
                false -> CheckState.RISK
                null -> CheckState.UNKNOWN
            },
        )

        val patchDays = try {
            ChronoUnit.DAYS.between(LocalDate.parse(Build.VERSION.SECURITY_PATCH), LocalDate.now())
        } catch (e: Exception) {
            null
        }
        checks += SecurityCheck(
            SecurityCheckType.SECURITY_PATCH,
            when {
                patchDays == null -> CheckState.UNKNOWN
                patchDays <= 90 -> CheckState.OK
                patchDays <= 180 -> CheckState.WARNING
                else -> CheckState.RISK
            },
            value = patchDays,
            text = Build.VERSION.SECURITY_PATCH,
        )

        val dev = Settings.Global.getInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        checks += SecurityCheck(SecurityCheckType.DEVELOPER_OPTIONS, if (dev) CheckState.WARNING else CheckState.OK)

        val adb = Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, 0) == 1
        checks += SecurityCheck(SecurityCheckType.USB_DEBUGGING, if (adb) CheckState.WARNING else CheckState.OK)

        val encryption = try {
            context.getSystemService(DevicePolicyManager::class.java)?.storageEncryptionStatus
        } catch (e: Exception) {
            null
        }
        checks += SecurityCheck(
            SecurityCheckType.ENCRYPTION,
            when (encryption) {
                DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE,
                DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER,
                DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_DEFAULT_KEY -> CheckState.OK
                DevicePolicyManager.ENCRYPTION_STATUS_INACTIVE -> CheckState.RISK
                DevicePolicyManager.ENCRYPTION_STATUS_UNSUPPORTED -> CheckState.WARNING
                else -> CheckState.UNKNOWN
            },
        )

        checks += SecurityCheck(
            SecurityCheckType.OS_VERSION,
            when {
                Build.VERSION.SDK_INT >= 33 -> CheckState.OK
                Build.VERSION.SDK_INT >= 30 -> CheckState.WARNING
                else -> CheckState.RISK
            },
            value = Build.VERSION.SDK_INT.toLong(),
            text = Build.VERSION.RELEASE,
        )

        val a11y = apps.count { !it.isSystem && SpecialAccess.ACCESSIBILITY_SERVICE in it.activeSpecial }
        checks += SecurityCheck(SecurityCheckType.ACCESSIBILITY_APPS, if (a11y == 0) CheckState.OK else CheckState.WARNING, a11y.toLong())

        val installers = apps.count { !it.isSystem && SpecialAccess.INSTALL_UNKNOWN_APPS in it.requestedSpecial }
        checks += SecurityCheck(SecurityCheckType.UNKNOWN_SOURCES_APPS, if (installers == 0) CheckState.OK else CheckState.WARNING, installers.toLong())

        return checks
    }

    companion object {
        val permissionGroups: Map<String, PermissionGroup> = buildMap {
            put("android.permission.CAMERA", PermissionGroup.CAMERA)
            put("android.permission.RECORD_AUDIO", PermissionGroup.MICROPHONE)
            put("android.permission.ACCESS_FINE_LOCATION", PermissionGroup.LOCATION)
            put("android.permission.ACCESS_COARSE_LOCATION", PermissionGroup.LOCATION)
            put("android.permission.ACCESS_BACKGROUND_LOCATION", PermissionGroup.BACKGROUND_LOCATION)
            put("android.permission.READ_CONTACTS", PermissionGroup.CONTACTS)
            put("android.permission.WRITE_CONTACTS", PermissionGroup.CONTACTS)
            listOf("READ_SMS", "SEND_SMS", "RECEIVE_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH")
                .forEach { put("android.permission.$it", PermissionGroup.SMS) }
            listOf("READ_CALL_LOG", "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS")
                .forEach { put("android.permission.$it", PermissionGroup.CALL_LOG) }
            listOf("READ_PHONE_STATE", "READ_PHONE_NUMBERS", "CALL_PHONE", "ANSWER_PHONE_CALLS")
                .forEach { put("android.permission.$it", PermissionGroup.PHONE) }
            listOf("BODY_SENSORS", "BODY_SENSORS_BACKGROUND", "ACTIVITY_RECOGNITION")
                .forEach { put("android.permission.$it", PermissionGroup.BODY_SENSORS) }
            listOf("READ_CALENDAR", "WRITE_CALENDAR").forEach { put("android.permission.$it", PermissionGroup.CALENDAR) }
            listOf("BLUETOOTH_SCAN", "BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE", "NEARBY_WIFI_DEVICES", "UWB_RANGING")
                .forEach { put("android.permission.$it", PermissionGroup.NEARBY_DEVICES) }
            listOf("READ_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO", "READ_MEDIA_VISUAL_USER_SELECTED")
                .forEach { put("android.permission.$it", PermissionGroup.MEDIA) }
        }

        val specialPermissions: Map<String, SpecialAccess> = mapOf(
            "android.permission.SYSTEM_ALERT_WINDOW" to SpecialAccess.DISPLAY_OVER_APPS,
            "android.permission.MANAGE_EXTERNAL_STORAGE" to SpecialAccess.ALL_FILES_ACCESS,
            "android.permission.REQUEST_INSTALL_PACKAGES" to SpecialAccess.INSTALL_UNKNOWN_APPS,
            "android.permission.WRITE_SETTINGS" to SpecialAccess.MODIFY_SYSTEM_SETTINGS,
            "android.permission.PACKAGE_USAGE_STATS" to SpecialAccess.USAGE_ACCESS,
        )
    }
}
