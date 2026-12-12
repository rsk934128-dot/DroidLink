package com.example.service

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PersistableBundle
import android.os.UserManager
import android.util.Base64
import android.util.Log
import com.example.DroidLinkApp
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.security.MessageDigest

class DroidLinkDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        refreshBusStatus(context)
        ServiceStateBus.addAdminAudit("Device Admin activated — uninstall protection & remote lock ON")
        ServiceStateBus.setLastWebEvent("Device Admin activated")
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        val extras = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE,
                PersistableBundle::class.java
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE)
        } else {
            null
        }
        applyProvisionedExtras(context, extras)
        setAntiBypassLock(context, true)
        setLockScreenNotice(context, "Managed Device — Protected by DroidLink Admin")
        ServiceStateBus.addAdminAudit("Enterprise Device Owner provisioned — Anti-Bypass Lock enabled")
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "DroidLink Device Admin বন্ধ করলে অ্যাপটি আন-ইনস্টল সুরক্ষা এবং রিমোট লক ক্ষমতা হারাবে।"
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        refreshBusStatus(context)
        ServiceStateBus.addAdminAudit("Device Admin deactivated")
        ServiceStateBus.setLastWebEvent("Device Admin deactivated")
    }

    companion object {
        fun componentName(context: Context): ComponentName =
            ComponentName(context.applicationContext, DroidLinkDeviceAdminReceiver::class.java)

        private fun dpm(context: Context): DevicePolicyManager? =
            context.applicationContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

        fun isAdminActive(context: Context): Boolean = runCatching {
            dpm(context)?.isAdminActive(componentName(context)) == true
        }.getOrDefault(false)

        fun isDeviceOwner(context: Context): Boolean = runCatching {
            dpm(context)?.isDeviceOwnerApp(context.applicationContext.packageName) == true
        }.getOrDefault(false)

        fun isUninstallBlocked(context: Context): Boolean = runCatching {
            val manager = dpm(context) ?: return@runCatching false
            val admin = componentName(context)
            if (manager.isDeviceOwnerApp(context.applicationContext.packageName)) {
                manager.isUninstallBlocked(admin, context.applicationContext.packageName)
            } else {
                manager.isAdminActive(admin)
            }
        }.getOrDefault(false)

        fun isFactoryResetBlocked(context: Context): Boolean = runCatching {
            val manager = dpm(context) ?: return@runCatching false
            val admin = componentName(context)
            if (!manager.isDeviceOwnerApp(context.applicationContext.packageName)) {
                return@runCatching false
            }
            val bundle = manager.getUserRestrictions(admin)
            bundle.getBoolean(UserManager.DISALLOW_FACTORY_RESET, false)
        }.getOrDefault(false)

        fun isAntiBypassLocked(context: Context): Boolean = runCatching {
            val manager = dpm(context) ?: return@runCatching false
            val admin = componentName(context)
            if (!manager.isDeviceOwnerApp(context.applicationContext.packageName)) {
                return@runCatching false
            }
            val bundle = manager.getUserRestrictions(admin)
            bundle.getBoolean(UserManager.DISALLOW_FACTORY_RESET, false) &&
                bundle.getBoolean(UserManager.DISALLOW_SAFE_BOOT, false) &&
                bundle.getBoolean(UserManager.DISALLOW_DEBUGGING_FEATURES, false)
        }.getOrDefault(false)

        fun getLockScreenNotice(context: Context): String = runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return@runCatching ""
            val manager = dpm(context) ?: return@runCatching ""
            if (!manager.isDeviceOwnerApp(context.applicationContext.packageName)) return@runCatching ""
            manager.deviceOwnerLockScreenInfo?.toString().orEmpty()
        }.getOrDefault("")

        fun refreshBusStatus(context: Context) {
            val adminActive = isAdminActive(context)
            val owner = isDeviceOwner(context)
            val uninstallBlocked = isUninstallBlocked(context)
            val resetBlocked = isFactoryResetBlocked(context)
            val antiBypass = isAntiBypassLocked(context)
            val notice = getLockScreenNotice(context)
            ServiceStateBus.updateAdminStatus(
                deviceAdminActive = adminActive,
                deviceOwner = owner,
                uninstallBlocked = uninstallBlocked,
                factoryResetBlocked = resetBlocked,
                antiBypassLocked = antiBypass,
                lockScreenMessage = notice
            )
        }

        fun buildActivateIntent(context: Context): Intent {
            return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName(context))
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "অ্যাপ আন-ইনস্টল সুরক্ষা, রিমোট স্ক্রিন লক ও এডমিন কন্ট্রোল সক্রিয় করতে Device Admin অনুমতি দিন।"
                )
            }
        }

        fun lockDeviceNow(context: Context): Boolean {
            val manager = dpm(context) ?: return false
            val admin = componentName(context)
            if (!manager.isAdminActive(admin)) return false
            return runCatching {
                manager.lockNow()
                ServiceStateBus.addAdminAudit("Screen locked by Admin")
                true
            }.getOrDefault(false)
        }

        fun setUninstallBlocked(context: Context, blocked: Boolean): Result<Boolean> {
            val manager = dpm(context)
                ?: return Result.failure(IllegalStateException("DevicePolicyManager unavailable"))
            val admin = componentName(context)
            if (!manager.isDeviceOwnerApp(context.applicationContext.packageName)) {
                return Result.failure(
                    IllegalStateException(
                        "Full unremovable lock requires Android Enterprise Device Owner mode"
                    )
                )
            }
            return runCatching {
                manager.setUninstallBlocked(admin, context.applicationContext.packageName, blocked)
                refreshBusStatus(context)
                ServiceStateBus.addAdminAudit(
                    if (blocked) "Enterprise Uninstall Lock enabled" else "Enterprise Uninstall Lock disabled"
                )
                true
            }
        }

        fun setFactoryResetBlocked(context: Context, blocked: Boolean): Result<Boolean> {
            val manager = dpm(context)
                ?: return Result.failure(IllegalStateException("DevicePolicyManager unavailable"))
            val admin = componentName(context)
            if (!manager.isDeviceOwnerApp(context.applicationContext.packageName)) {
                return Result.failure(
                    IllegalStateException(
                        "Factory Reset Protection requires Android Enterprise Device Owner mode"
                    )
                )
            }
            return runCatching {
                if (blocked) {
                    manager.addUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET)
                    manager.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
                } else {
                    manager.clearUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET)
                    manager.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
                }
                refreshBusStatus(context)
                ServiceStateBus.addAdminAudit(
                    if (blocked) "Factory Reset & Safe Boot restricted" else "Factory Reset restriction cleared"
                )
                true
            }
        }

        fun setAntiBypassLock(context: Context, enabled: Boolean): Result<Boolean> {
            val manager = dpm(context)
                ?: return Result.failure(IllegalStateException("DevicePolicyManager unavailable"))
            val admin = componentName(context)
            if (!manager.isDeviceOwnerApp(context.applicationContext.packageName)) {
                return Result.failure(
                    IllegalStateException(
                        "EMI / Anti-Bypass Lock requires Enterprise Device Owner mode"
                    )
                )
            }
            return runCatching {
                manager.setUninstallBlocked(admin, context.applicationContext.packageName, enabled)
                val restrictions = listOf(
                    UserManager.DISALLOW_FACTORY_RESET,
                    UserManager.DISALLOW_SAFE_BOOT,
                    UserManager.DISALLOW_DEBUGGING_FEATURES,
                    UserManager.DISALLOW_ADD_USER,
                    UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA
                )
                for (key in restrictions) {
                    if (enabled) {
                        manager.addUserRestriction(admin, key)
                    } else {
                        manager.clearUserRestriction(admin, key)
                    }
                }
                refreshBusStatus(context)
                ServiceStateBus.addAdminAudit(
                    if (enabled) "Full Anti-Bypass EMI Lock enabled (Reset/ADB/SafeBoot/Uninstall blocked)"
                    else "Anti-Bypass EMI Lock cleared"
                )
                true
            }
        }

        fun setLockScreenNotice(context: Context, notice: String): Result<Boolean> {
            val manager = dpm(context)
                ?: return Result.failure(IllegalStateException("DevicePolicyManager unavailable"))
            val admin = componentName(context)
            if (!manager.isDeviceOwnerApp(context.applicationContext.packageName)) {
                return Result.failure(
                    IllegalStateException("Lock screen notice requires Enterprise Device Owner mode")
                )
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                return Result.failure(IllegalStateException("Requires Android 7.0+"))
            }
            return runCatching {
                val cleaned = notice.trim().take(120)
                manager.setDeviceOwnerLockScreenInfo(admin, cleaned.ifBlank { null })
                refreshBusStatus(context)
                ServiceStateBus.addAdminAudit(
                    if (cleaned.isBlank()) "Lock screen notice cleared"
                    else "Lock screen notice updated: $cleaned"
                )
                true
            }
        }

        fun enterpriseProvisionCommand(context: Context): String {
            val comp = componentName(context).flattenToShortString()
            return "adb shell dpm set-device-owner $comp"
        }

        @Suppress("DEPRECATION")
        fun getApkSignatureChecksum(context: Context): String {
            return runCatching {
                val pm = context.packageManager
                val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val info = pm.getPackageInfo(
                        context.packageName,
                        PackageManager.GET_SIGNING_CERTIFICATES
                    )
                    info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
                } else {
                    val info = pm.getPackageInfo(
                        context.packageName,
                        PackageManager.GET_SIGNATURES
                    )
                    info.signatures?.firstOrNull()?.toByteArray()
                }
                if (certBytes == null) return@runCatching ""
                val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
                Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            }.getOrDefault("")
        }

        fun buildEnterpriseProvisionQrJson(
            context: Context,
            apkDownloadUrl: String,
            pairedEmail: String,
            pairingPin: String,
            vercelUrl: String
        ): String {
            val comp = componentName(context).flattenToShortString()
            val checksum = getApkSignatureChecksum(context)
            val extras = JSONObject().apply {
                if (pairedEmail.isNotBlank()) put("email", pairedEmail.trim().lowercase())
                if (pairingPin.isNotBlank()) put("pairCode", pairingPin.trim())
                if (vercelUrl.isNotBlank()) put("vercelUrl", vercelUrl.trim().trimEnd('/'))
            }
            return JSONObject().apply {
                put("android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME", comp)
                if (apkDownloadUrl.isNotBlank()) {
                    put("android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION", apkDownloadUrl.trim())
                }
                if (checksum.isNotBlank()) {
                    put("android.app.extra.PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM", checksum)
                }
                put("android.app.extra.PROVISIONING_SKIP_ENCRYPTION", true)
                put("android.app.extra.PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED", true)
                if (extras.length() > 0) {
                    put("android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE", extras)
                }
            }.toString()
        }

        fun applyProvisionedExtras(context: Context, extras: PersistableBundle?) {
            if (extras == null) return
            val email = extras.getString("email")?.trim()?.lowercase().orEmpty()
            val pin = extras.getString("pairCode")?.trim().orEmpty()
            val vercel = extras.getString("vercelUrl")?.trim()?.trimEnd('/').orEmpty()
            if (email.isBlank() && pin.isBlank() && vercel.isBlank()) return
            val app = context.applicationContext as? DroidLinkApp ?: return
            val handler = CoroutineExceptionHandler { _, err ->
                Log.w("DroidLinkAdmin", "Unhandled provisioning coroutine error", err)
            }
            CoroutineScope(SupervisorJob() + Dispatchers.IO + handler).launch {
                runCatching {
                    app.repository.ensureDeviceIdentity()
                    if (email.isNotBlank()) {
                        app.repository.updatePairedAccountEmail(email)
                        app.repository.updateLoggedInAccount(email, email.substringBefore('@'))
                    }
                    if (pin.isNotBlank()) app.repository.updatePin(pin)
                    if (vercel.startsWith("http")) {
                        app.repository.updateVercelRelayUrl(vercel)
                        app.repository.updateWebsiteUrl("$vercel/api/recordings")
                    }
                    WebPortalService.start(app, fromBackground = true)
                }
            }
        }

        fun enterKioskLockTask(activity: android.app.Activity): Boolean {
            return runCatching {
                val manager = dpm(activity)
                val admin = componentName(activity)
                if (manager != null && manager.isDeviceOwnerApp(activity.packageName)) {
                    val allowed = linkedSetOf(
                        activity.packageName,
                        "com.android.phone",
                        "com.android.server.telecom",
                        "com.android.dialer",
                        "com.google.android.dialer",
                        "com.samsung.android.dialer"
                    )
                    runCatching {
                        val dialIntent = Intent(Intent.ACTION_DIAL)
                        activity.packageManager.queryIntentActivities(dialIntent, 0).forEach { ri ->
                            ri.activityInfo?.packageName?.let { pkg -> allowed.add(pkg) }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        val telecom = activity.getSystemService(Context.TELECOM_SERVICE) as? android.telecom.TelecomManager
                        telecom?.defaultDialerPackage?.let { allowed.add(it) }
                    }
                    manager.setLockTaskPackages(admin, allowed.toTypedArray())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        manager.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        runCatching { manager.setStatusBarDisabled(admin, true) }
                    }
                    activity.startLockTask()
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
        }

        fun exitKioskLockTask(activity: android.app.Activity) {
            runCatching { activity.stopLockTask() }
            runCatching {
                val manager = dpm(activity)
                val admin = componentName(activity)
                if (manager != null && manager.isDeviceOwnerApp(activity.packageName)) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        runCatching { manager.setStatusBarDisabled(admin, false) }
                    }
                }
            }
        }

        @Suppress("DEPRECATION", "MissingPermission")
        fun readDeviceImeiIfPermitted(context: Context): String {
            return runCatching {
                val tm = context.applicationContext.getSystemService(Context.TELEPHONY_SERVICE)
                    as? android.telephony.TelephonyManager ?: return@runCatching ""
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    tm.imei.orEmpty()
                } else {
                    tm.deviceId.orEmpty()
                }
            }.getOrDefault("")
        }
    }
}
