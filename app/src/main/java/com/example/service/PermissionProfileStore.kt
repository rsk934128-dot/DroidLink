package com.example.service

import android.Manifest
import android.content.Context
import android.os.Build
import com.example.ui.PermissionSnapshot

data class SavedPermissionProfile(
    val hadAnyGranted: Boolean = false,
    val camera: Boolean = false,
    val microphone: Boolean = false,
    val phoneState: Boolean = false,
    val location: Boolean = false,
    val notifications: Boolean = false,
    val accessibility: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val autoRevokeExempt: Boolean = false,
    val updatedAtMs: Long = 0L
)

enum class PermissionRestoreStep {
    RUNTIME,
    BATTERY,
    AUTO_REVOKE,
    ACCESSIBILITY
}

data class PermissionRestorePlan(
    val profile: SavedPermissionProfile = SavedPermissionProfile(),
    val missingRuntimePermissions: List<String> = emptyList(),
    val needsBatteryUnrestricted: Boolean = false,
    val needsAutoRevokeExempt: Boolean = false,
    val needsAccessibility: Boolean = false,
    val missingRuntimeLabels: List<String> = emptyList()
) {
    val totalMissingCount: Int
        get() = missingRuntimeLabels.size +
            (if (needsBatteryUnrestricted) 1 else 0) +
            (if (needsAutoRevokeExempt) 1 else 0) +
            (if (needsAccessibility) 1 else 0)

    val hasPendingRestore: Boolean
        get() = profile.hadAnyGranted && totalMissingCount > 0
}

/**
 * Stores non-secret boolean flags of permissions the user has previously granted.
 * Only this SharedPreferences XML file (`droidlink_permission_profile.xml`) is
 * included in Android Auto Backup rules so credentials/tokens are never backed up,
 * while the user's permission setup profile can be detected and guided through
 * fast restoration after uninstall & reinstall.
 */
object PermissionProfileStore {
    const val PREFS_FILE_NAME = "droidlink_permission_profile"
    private const val INSTALL_STATE_PREFS = "droidlink_perm_asked"

    private const val KEY_HAD_ANY = "had_any_granted"
    private const val KEY_CAMERA = "saved_camera"
    private const val KEY_MIC = "saved_microphone"
    private const val KEY_PHONE_STATE = "saved_phone_state"
    private const val KEY_LOCATION = "saved_location"
    private const val KEY_NOTIFICATIONS = "saved_notifications"
    private const val KEY_ACCESSIBILITY = "saved_accessibility"
    private const val KEY_BATTERY = "saved_battery_unrestricted"
    private const val KEY_AUTO_REVOKE = "saved_auto_revoke_exempt"
    private const val KEY_UPDATED_AT = "saved_updated_at_ms"

    private const val KEY_AUTO_PROMPTED_THIS_INSTALL = "restore_auto_prompted"
    private const val KEY_SHIZUKU_AUTO_GRANTED_THIS_INSTALL = "restore_shizuku_auto_granted"

    fun loadProfile(context: Context): SavedPermissionProfile {
        val prefs = context.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)
        return SavedPermissionProfile(
            hadAnyGranted = prefs.getBoolean(KEY_HAD_ANY, false),
            camera = prefs.getBoolean(KEY_CAMERA, false),
            microphone = prefs.getBoolean(KEY_MIC, false),
            phoneState = prefs.getBoolean(KEY_PHONE_STATE, false),
            location = prefs.getBoolean(KEY_LOCATION, false),
            notifications = prefs.getBoolean(KEY_NOTIFICATIONS, false),
            accessibility = prefs.getBoolean(KEY_ACCESSIBILITY, false),
            batteryUnrestricted = prefs.getBoolean(KEY_BATTERY, false),
            autoRevokeExempt = prefs.getBoolean(KEY_AUTO_REVOKE, false),
            updatedAtMs = prefs.getLong(KEY_UPDATED_AT, 0L)
        )
    }

    /**
     * Latches any currently-granted permission to `true` in the backup profile.
     * Previously saved `true` values are never downgraded to `false` automatically,
     * so reinstalling the app (when Android resets OS permissions) still remembers
     * exactly which permissions need to be restored.
     */
    fun recordGranted(
        context: Context,
        snapshot: PermissionSnapshot,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): SavedPermissionProfile {
        val prefs = context.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)
        val existing = loadProfile(context)

        val saveNotif = snapshot.notifications && sdkInt >= Build.VERSION_CODES.TIRAMISU
        val saveAutoRevoke = snapshot.autoRevokeExempt && sdkInt >= Build.VERSION_CODES.R

        val next = SavedPermissionProfile(
            hadAnyGranted = existing.hadAnyGranted ||
                snapshot.camera || snapshot.microphone || snapshot.phoneState ||
                snapshot.location || snapshot.accessibility || snapshot.batteryUnrestricted,
            camera = existing.camera || snapshot.camera,
            microphone = existing.microphone || snapshot.microphone,
            phoneState = existing.phoneState || snapshot.phoneState,
            location = existing.location || snapshot.location,
            notifications = existing.notifications || saveNotif,
            accessibility = existing.accessibility || snapshot.accessibility,
            batteryUnrestricted = existing.batteryUnrestricted || snapshot.batteryUnrestricted,
            autoRevokeExempt = existing.autoRevokeExempt || saveAutoRevoke,
            updatedAtMs = System.currentTimeMillis()
        )

        val changed = next.hadAnyGranted != existing.hadAnyGranted ||
            next.camera != existing.camera ||
            next.microphone != existing.microphone ||
            next.phoneState != existing.phoneState ||
            next.location != existing.location ||
            next.notifications != existing.notifications ||
            next.accessibility != existing.accessibility ||
            next.batteryUnrestricted != existing.batteryUnrestricted ||
            next.autoRevokeExempt != existing.autoRevokeExempt

        if (changed) {
            prefs.edit()
                .putBoolean(KEY_HAD_ANY, next.hadAnyGranted)
                .putBoolean(KEY_CAMERA, next.camera)
                .putBoolean(KEY_MIC, next.microphone)
                .putBoolean(KEY_PHONE_STATE, next.phoneState)
                .putBoolean(KEY_LOCATION, next.location)
                .putBoolean(KEY_NOTIFICATIONS, next.notifications)
                .putBoolean(KEY_ACCESSIBILITY, next.accessibility)
                .putBoolean(KEY_BATTERY, next.batteryUnrestricted)
                .putBoolean(KEY_AUTO_REVOKE, next.autoRevokeExempt)
                .putLong(KEY_UPDATED_AT, next.updatedAtMs)
                .apply()
        }
        return if (changed) next else existing
    }

    fun computeRestorePlan(
        profile: SavedPermissionProfile,
        current: PermissionSnapshot,
        hideMobileNotifications: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): PermissionRestorePlan {
        if (!profile.hadAnyGranted) {
            return PermissionRestorePlan(profile = profile)
        }

        val missingRuntime = mutableListOf<String>()
        val missingLabels = mutableListOf<String>()

        if (profile.camera && !current.camera) {
            missingRuntime += Manifest.permission.CAMERA
            missingLabels += "Camera"
        }
        if (profile.microphone && !current.microphone) {
            missingRuntime += Manifest.permission.RECORD_AUDIO
            missingLabels += "Microphone"
        }
        if (profile.phoneState && !current.phoneState) {
            missingRuntime += Manifest.permission.READ_PHONE_STATE
            if (sdkInt >= Build.VERSION_CODES.O) {
                missingRuntime += Manifest.permission.READ_PHONE_NUMBERS
            }
            missingLabels += "Phone"
        }
        if (profile.location && !current.location) {
            missingRuntime += Manifest.permission.ACCESS_FINE_LOCATION
            missingLabels += "Location"
        }
        if (profile.notifications &&
            !hideMobileNotifications &&
            sdkInt >= Build.VERSION_CODES.TIRAMISU &&
            !current.notifications
        ) {
            missingRuntime += Manifest.permission.POST_NOTIFICATIONS
            missingLabels += "Notifications"
        }

        return PermissionRestorePlan(
            profile = profile,
            missingRuntimePermissions = missingRuntime.distinct(),
            needsBatteryUnrestricted = profile.batteryUnrestricted && !current.batteryUnrestricted,
            needsAutoRevokeExempt = profile.autoRevokeExempt &&
                sdkInt >= Build.VERSION_CODES.R &&
                !current.autoRevokeExempt,
            needsAccessibility = profile.accessibility && !current.accessibility,
            missingRuntimeLabels = missingLabels
        )
    }

    fun hasAutoPromptedThisInstall(context: Context): Boolean {
        return context.getSharedPreferences(INSTALL_STATE_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_PROMPTED_THIS_INSTALL, false)
    }

    fun markAutoPromptedThisInstall(context: Context) {
        context.getSharedPreferences(INSTALL_STATE_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_PROMPTED_THIS_INSTALL, true)
            .apply()
    }

    fun hasShizukuAutoGrantedThisInstall(context: Context): Boolean {
        return context.getSharedPreferences(INSTALL_STATE_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHIZUKU_AUTO_GRANTED_THIS_INSTALL, false)
    }

    fun markShizukuAutoGrantedThisInstall(context: Context) {
        context.getSharedPreferences(INSTALL_STATE_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHIZUKU_AUTO_GRANTED_THIS_INSTALL, true)
            .apply()
    }
}
