package com.example.data.prefs

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.UUID
import kotlin.random.Random

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "droidlink_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

data class AppSettings(
    val websiteUploadUrl: String = "",
    val pairingPin: String = "",
    val portalPort: Int = 8080,
    val autoRecordPhoneCalls: Boolean = false,
    val autoUploadAfterCall: Boolean = true,
    val useBengaliUi: Boolean = true,
    val useDarkTheme: Boolean = true,
    val requirePinForWebControl: Boolean = true,
    val keepAlwaysOn: Boolean = true,
    val pairedAccountEmail: String = "",
    val vercelRelayUrl: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val loggedInAccountEmail: String = "",
    val loggedInAccountName: String = "",
    val adminLockPin: String = "",
    val emiEnabled: Boolean = false,
    val emiCustomerName: String = "",
    val emiImei: String = "",
    val emiDueDate: String = "",
    val emiDueAmount: String = "",
    val emiPaymentDetails: String = "",
    val emiSupportPhone: String = "",
    val emiStatus: String = "ACTIVE",
    val emiLocked: Boolean = false,
    val emiLastPaymentAt: Long = 0L,
    val geofenceEnabled: Boolean = false,
    val geofenceConfigured: Boolean = false,
    val geofenceName: String = "Safe Zone",
    val geofenceLat: Double = 0.0,
    val geofenceLon: Double = 0.0,
    val geofenceRadiusMeters: Int = 500,
    val simWatchEnabled: Boolean = true,
    val trustedSimSignature: String = "",
    val trustedSimSummary: String = "",
    val hideMobileNotifications: Boolean = true,
    val permissionsGrantedOnce: Boolean = false,
    val lowBatteryAlertEnabled: Boolean = true,
    val lowBatteryThresholdPercent: Int = 20,
    val audioAlertsMuted: Boolean = false,
    val ecoBatteryOptimizationEnabled: Boolean = false,
    val remoteControlEnabled: Boolean = true,
    val cloudAccountProof: String = "",
    val customTurnUrls: String = "",
    val customTurnUsername: String = "",
    val customTurnCredential: String = "",
    val forceTurnRelay: Boolean = false,
    val adminMacrosJson: String = "",
    val macroSchedulesJson: String = "",
    val activeAppPartition: String = "HOST",
    val controllerVercelUrl: String = "",
    val controllerLastEmail: String = "",
    val controllerDataSaverEnabled: Boolean = false,
    val controllerLockEnabled: Boolean = false,
    val controllerPinHash: String = "",
    val controllerPinSalt: String = "",
    val controllerBiometricEnabled: Boolean = false,
    val controllerAutoLockOnBg: Boolean = true,
    val calculatorLockEnabled: Boolean = false,
    val calculatorPinHash: String = "",
    val calculatorPinSalt: String = "",
    val calculatorAutoLockOnBg: Boolean = true,
    val allowPairedScreen: Boolean = true,
    val allowPairedCamera: Boolean = true,
    val allowPairedMic: Boolean = true,
    val allowPairedFiles: Boolean = true,
    val allowPairedAdmin: Boolean = true,
    val controllerInactivityLockMinutes: Int = 5,
    val recordingAutoDeleteDays: Int = 0,
    val starredRecordingIds: String = "",
    val customQuickActions: String = "screen,camera,mic,portal,recordings,export"
)

class SettingsPreferences(private val context: Context) {
    private object Keys {
        val WEBSITE_UPLOAD_URL = stringPreferencesKey("website_upload_url")
        val PAIRING_PIN = stringPreferencesKey("pairing_pin")
        val PORTAL_PORT = intPreferencesKey("portal_port")
        val AUTO_RECORD_PHONE_CALLS = booleanPreferencesKey("auto_record_phone_calls")
        val AUTO_UPLOAD_AFTER_CALL = booleanPreferencesKey("auto_upload_after_call")
        val USE_BENGALI_UI = booleanPreferencesKey("use_bengali_ui")
        val USE_DARK_THEME = booleanPreferencesKey("use_dark_theme")
        val REQUIRE_PIN_WEB_CONTROL = booleanPreferencesKey("require_pin_web_control")
        val KEEP_ALWAYS_ON = booleanPreferencesKey("keep_always_on")
        val PAIRED_ACCOUNT_EMAIL = stringPreferencesKey("paired_account_email")
        val VERCEL_RELAY_URL = stringPreferencesKey("vercel_relay_url")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val LOGGED_IN_ACCOUNT_EMAIL = stringPreferencesKey("logged_in_account_email")
        val LOGGED_IN_ACCOUNT_NAME = stringPreferencesKey("logged_in_account_name")
        val ADMIN_LOCK_PIN = stringPreferencesKey("admin_lock_pin")
        val EMI_ENABLED = booleanPreferencesKey("emi_enabled")
        val EMI_CUSTOMER_NAME = stringPreferencesKey("emi_customer_name")
        val EMI_IMEI = stringPreferencesKey("emi_imei")
        val EMI_DUE_DATE = stringPreferencesKey("emi_due_date")
        val EMI_DUE_AMOUNT = stringPreferencesKey("emi_due_amount")
        val EMI_PAYMENT_DETAILS = stringPreferencesKey("emi_payment_details")
        val EMI_SUPPORT_PHONE = stringPreferencesKey("emi_support_phone")
        val EMI_STATUS = stringPreferencesKey("emi_status")
        val EMI_LOCKED = booleanPreferencesKey("emi_locked")
        val EMI_LAST_PAYMENT_AT = longPreferencesKey("emi_last_payment_at")
        val GEOFENCE_ENABLED = booleanPreferencesKey("geofence_enabled")
        val GEOFENCE_CONFIGURED = booleanPreferencesKey("geofence_configured")
        val GEOFENCE_NAME = stringPreferencesKey("geofence_name")
        val GEOFENCE_LAT = doublePreferencesKey("geofence_lat")
        val GEOFENCE_LON = doublePreferencesKey("geofence_lon")
        val GEOFENCE_RADIUS_METERS = intPreferencesKey("geofence_radius_meters")
        val SIM_WATCH_ENABLED = booleanPreferencesKey("sim_watch_enabled")
        val TRUSTED_SIM_SIGNATURE = stringPreferencesKey("trusted_sim_signature")
        val TRUSTED_SIM_SUMMARY = stringPreferencesKey("trusted_sim_summary")
        val HIDE_MOBILE_NOTIFICATIONS = booleanPreferencesKey("hide_mobile_notifications")
        val PERMISSIONS_GRANTED_ONCE = booleanPreferencesKey("permissions_granted_once")
        val LOW_BATTERY_ALERT_ENABLED = booleanPreferencesKey("low_battery_alert_enabled")
        val LOW_BATTERY_THRESHOLD_PERCENT = intPreferencesKey("low_battery_threshold_percent")
        val AUDIO_ALERTS_MUTED = booleanPreferencesKey("audio_alerts_muted")
        val ECO_BATTERY_OPTIMIZATION_ENABLED = booleanPreferencesKey("eco_battery_optimization_enabled")
        val REMOTE_CONTROL_ENABLED = booleanPreferencesKey("remote_control_enabled")
        val CLOUD_ACCOUNT_PROOF = stringPreferencesKey("cloud_account_proof")
        val CUSTOM_TURN_URLS = stringPreferencesKey("custom_turn_urls")
        val CUSTOM_TURN_USERNAME = stringPreferencesKey("custom_turn_username")
        val CUSTOM_TURN_CREDENTIAL = stringPreferencesKey("custom_turn_credential")
        val FORCE_TURN_RELAY = booleanPreferencesKey("force_turn_relay")
        val ADMIN_MACROS_JSON = stringPreferencesKey("admin_macros_json")
        val MACRO_SCHEDULES_JSON = stringPreferencesKey("macro_schedules_json")
        val ACTIVE_APP_PARTITION = stringPreferencesKey("active_app_partition")
        val CONTROLLER_VERCEL_URL = stringPreferencesKey("controller_vercel_url")
        val CONTROLLER_LAST_EMAIL = stringPreferencesKey("controller_last_email")
        val CONTROLLER_DATA_SAVER_ENABLED = booleanPreferencesKey("controller_data_saver_enabled")
        val CONTROLLER_LOCK_ENABLED = booleanPreferencesKey("controller_lock_enabled")
        val CONTROLLER_PIN_HASH = stringPreferencesKey("controller_pin_hash")
        val CONTROLLER_PIN_SALT = stringPreferencesKey("controller_pin_salt")
        val CONTROLLER_BIOMETRIC_ENABLED = booleanPreferencesKey("controller_biometric_enabled")
        val CONTROLLER_AUTO_LOCK_ON_BG = booleanPreferencesKey("controller_auto_lock_on_bg")
        val CALCULATOR_LOCK_ENABLED = booleanPreferencesKey("calculator_lock_enabled")
        val CALCULATOR_PIN_HASH = stringPreferencesKey("calculator_pin_hash")
        val CALCULATOR_PIN_SALT = stringPreferencesKey("calculator_pin_salt")
        val CALCULATOR_AUTO_LOCK_ON_BG = booleanPreferencesKey("calculator_auto_lock_on_bg")
        val ALLOW_PAIRED_SCREEN = booleanPreferencesKey("allow_paired_screen")
        val ALLOW_PAIRED_CAMERA = booleanPreferencesKey("allow_paired_camera")
        val ALLOW_PAIRED_MIC = booleanPreferencesKey("allow_paired_mic")
        val ALLOW_PAIRED_FILES = booleanPreferencesKey("allow_paired_files")
        val ALLOW_PAIRED_ADMIN = booleanPreferencesKey("allow_paired_admin")
        val CONTROLLER_INACTIVITY_LOCK_MINUTES = intPreferencesKey("controller_inactivity_lock_minutes")
        val RECORDING_AUTO_DELETE_DAYS = intPreferencesKey("recording_auto_delete_days")
        val STARRED_RECORDING_IDS = stringPreferencesKey("starred_recording_ids")
        val CUSTOM_QUICK_ACTIONS = stringPreferencesKey("custom_quick_actions")
    }

    private fun defaultDeviceName(): String =
        "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android Device" }

    @SuppressLint("HardwareIds")
    private fun fallbackDeviceId(): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        return if (androidId.isNotBlank() && androidId != "9774d56d682e549c") {
            "dl_${androidId.take(12)}"
        } else {
            "dl_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        }
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data
        .catch { err ->
            if (err is IOException) {
                emit(emptyPreferences())
            } else {
                throw err
            }
        }
        .map { prefs ->
        AppSettings(
            websiteUploadUrl = prefs[Keys.WEBSITE_UPLOAD_URL] ?: "",
            pairingPin = prefs[Keys.PAIRING_PIN] ?: "",
            portalPort = prefs[Keys.PORTAL_PORT] ?: 8080,
            autoRecordPhoneCalls = prefs[Keys.AUTO_RECORD_PHONE_CALLS] ?: false,
            autoUploadAfterCall = prefs[Keys.AUTO_UPLOAD_AFTER_CALL] ?: true,
            useBengaliUi = prefs[Keys.USE_BENGALI_UI] ?: true,
            useDarkTheme = prefs[Keys.USE_DARK_THEME] ?: true,
            requirePinForWebControl = prefs[Keys.REQUIRE_PIN_WEB_CONTROL] ?: true,
            keepAlwaysOn = prefs[Keys.KEEP_ALWAYS_ON] ?: true,
            pairedAccountEmail = prefs[Keys.PAIRED_ACCOUNT_EMAIL] ?: "",
            vercelRelayUrl = prefs[Keys.VERCEL_RELAY_URL] ?: "",
            deviceId = prefs[Keys.DEVICE_ID] ?: "",
            deviceName = (prefs[Keys.DEVICE_NAME] ?: "").ifBlank { defaultDeviceName() },
            loggedInAccountEmail = prefs[Keys.LOGGED_IN_ACCOUNT_EMAIL] ?: "",
            loggedInAccountName = prefs[Keys.LOGGED_IN_ACCOUNT_NAME] ?: "",
            adminLockPin = prefs[Keys.ADMIN_LOCK_PIN] ?: "",
            emiEnabled = prefs[Keys.EMI_ENABLED] ?: false,
            emiCustomerName = prefs[Keys.EMI_CUSTOMER_NAME] ?: "",
            emiImei = prefs[Keys.EMI_IMEI] ?: "",
            emiDueDate = prefs[Keys.EMI_DUE_DATE] ?: "",
            emiDueAmount = prefs[Keys.EMI_DUE_AMOUNT] ?: "",
            emiPaymentDetails = prefs[Keys.EMI_PAYMENT_DETAILS] ?: "",
            emiSupportPhone = prefs[Keys.EMI_SUPPORT_PHONE] ?: "",
            emiStatus = prefs[Keys.EMI_STATUS] ?: "ACTIVE",
            emiLocked = prefs[Keys.EMI_LOCKED] ?: false,
            emiLastPaymentAt = prefs[Keys.EMI_LAST_PAYMENT_AT] ?: 0L,
            geofenceEnabled = prefs[Keys.GEOFENCE_ENABLED] ?: false,
            geofenceConfigured = prefs[Keys.GEOFENCE_CONFIGURED] ?: false,
            geofenceName = (prefs[Keys.GEOFENCE_NAME] ?: "").ifBlank { "Safe Zone" },
            geofenceLat = prefs[Keys.GEOFENCE_LAT] ?: 0.0,
            geofenceLon = prefs[Keys.GEOFENCE_LON] ?: 0.0,
            geofenceRadiusMeters = (prefs[Keys.GEOFENCE_RADIUS_METERS] ?: 500).coerceIn(50, 100000),
            simWatchEnabled = prefs[Keys.SIM_WATCH_ENABLED] ?: true,
            trustedSimSignature = prefs[Keys.TRUSTED_SIM_SIGNATURE] ?: "",
            trustedSimSummary = prefs[Keys.TRUSTED_SIM_SUMMARY] ?: "",
            hideMobileNotifications = prefs[Keys.HIDE_MOBILE_NOTIFICATIONS] ?: true,
            permissionsGrantedOnce = prefs[Keys.PERMISSIONS_GRANTED_ONCE] ?: false,
            lowBatteryAlertEnabled = prefs[Keys.LOW_BATTERY_ALERT_ENABLED] ?: true,
            lowBatteryThresholdPercent = (prefs[Keys.LOW_BATTERY_THRESHOLD_PERCENT] ?: 20).coerceIn(5, 95),
            audioAlertsMuted = prefs[Keys.AUDIO_ALERTS_MUTED] ?: false,
            ecoBatteryOptimizationEnabled = prefs[Keys.ECO_BATTERY_OPTIMIZATION_ENABLED] ?: false,
            remoteControlEnabled = prefs[Keys.REMOTE_CONTROL_ENABLED] ?: true,
            cloudAccountProof = prefs[Keys.CLOUD_ACCOUNT_PROOF] ?: "",
            customTurnUrls = prefs[Keys.CUSTOM_TURN_URLS] ?: "",
            customTurnUsername = prefs[Keys.CUSTOM_TURN_USERNAME] ?: "",
            customTurnCredential = prefs[Keys.CUSTOM_TURN_CREDENTIAL] ?: "",
            forceTurnRelay = prefs[Keys.FORCE_TURN_RELAY] ?: false,
            adminMacrosJson = prefs[Keys.ADMIN_MACROS_JSON] ?: "",
            macroSchedulesJson = prefs[Keys.MACRO_SCHEDULES_JSON] ?: "",
            activeAppPartition = if (prefs[Keys.ACTIVE_APP_PARTITION] == "CONTROLLER") "CONTROLLER" else "HOST",
            controllerVercelUrl = prefs[Keys.CONTROLLER_VERCEL_URL] ?: "",
            controllerLastEmail = prefs[Keys.CONTROLLER_LAST_EMAIL] ?: "",
            controllerDataSaverEnabled = prefs[Keys.CONTROLLER_DATA_SAVER_ENABLED] ?: false,
            controllerLockEnabled = prefs[Keys.CONTROLLER_LOCK_ENABLED] ?: false,
            controllerPinHash = prefs[Keys.CONTROLLER_PIN_HASH] ?: "",
            controllerPinSalt = prefs[Keys.CONTROLLER_PIN_SALT] ?: "",
            controllerBiometricEnabled = prefs[Keys.CONTROLLER_BIOMETRIC_ENABLED] ?: false,
            controllerAutoLockOnBg = prefs[Keys.CONTROLLER_AUTO_LOCK_ON_BG] ?: true,
            calculatorLockEnabled = prefs[Keys.CALCULATOR_LOCK_ENABLED] ?: false,
            calculatorPinHash = prefs[Keys.CALCULATOR_PIN_HASH] ?: "",
            calculatorPinSalt = prefs[Keys.CALCULATOR_PIN_SALT] ?: "",
            calculatorAutoLockOnBg = prefs[Keys.CALCULATOR_AUTO_LOCK_ON_BG] ?: true,
            allowPairedScreen = prefs[Keys.ALLOW_PAIRED_SCREEN] ?: true,
            allowPairedCamera = prefs[Keys.ALLOW_PAIRED_CAMERA] ?: true,
            allowPairedMic = prefs[Keys.ALLOW_PAIRED_MIC] ?: true,
            allowPairedFiles = prefs[Keys.ALLOW_PAIRED_FILES] ?: true,
            allowPairedAdmin = prefs[Keys.ALLOW_PAIRED_ADMIN] ?: true,
            controllerInactivityLockMinutes = (prefs[Keys.CONTROLLER_INACTIVITY_LOCK_MINUTES] ?: 5).coerceIn(0, 60),
            recordingAutoDeleteDays = (prefs[Keys.RECORDING_AUTO_DELETE_DAYS] ?: 0).coerceIn(0, 365),
            starredRecordingIds = prefs[Keys.STARRED_RECORDING_IDS] ?: "",
            customQuickActions = prefs[Keys.CUSTOM_QUICK_ACTIONS] ?: "screen,camera,mic,portal,recordings,export"
        )
    }

    private fun generateRandomPairingPin(): String =
        Random.nextInt(100000, 999999).toString()

    suspend fun ensureDeviceIdentity() {
        context.dataStore.edit { prefs ->
            if (prefs[Keys.DEVICE_ID].isNullOrBlank()) {
                prefs[Keys.DEVICE_ID] = fallbackDeviceId()
            }
            if (prefs[Keys.DEVICE_NAME].isNullOrBlank()) {
                prefs[Keys.DEVICE_NAME] = defaultDeviceName()
            }
            if (prefs[Keys.PAIRING_PIN].isNullOrBlank()) {
                prefs[Keys.PAIRING_PIN] = generateRandomPairingPin()
            }
        }
    }

    suspend fun setDeviceName(name: String) {
        val cleaned = name.trim().take(48).ifBlank { defaultDeviceName() }
        context.dataStore.edit { it[Keys.DEVICE_NAME] = cleaned }
    }

    suspend fun setWebsiteUploadUrl(url: String) {
        context.dataStore.edit { it[Keys.WEBSITE_UPLOAD_URL] = url.trim() }
    }

    suspend fun regeneratePairingPin(): String {
        val newPin = generateRandomPairingPin()
        context.dataStore.edit { it[Keys.PAIRING_PIN] = newPin }
        return newPin
    }

    suspend fun setPairingPin(pin: String) {
        val cleaned = pin.filter { it.isDigit() }.take(8).ifEmpty { generateRandomPairingPin() }
        context.dataStore.edit { it[Keys.PAIRING_PIN] = cleaned }
    }

    suspend fun setPortalPort(port: Int) {
        val valid = port.coerceIn(1024, 65535)
        context.dataStore.edit { it[Keys.PORTAL_PORT] = valid }
    }

    suspend fun setAutoRecordPhoneCalls(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_RECORD_PHONE_CALLS] = enabled }
    }

    suspend fun setAutoUploadAfterCall(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_UPLOAD_AFTER_CALL] = enabled }
    }

    suspend fun setUseBengaliUi(useBengali: Boolean) {
        context.dataStore.edit { it[Keys.USE_BENGALI_UI] = useBengali }
    }

    suspend fun setUseDarkTheme(darkTheme: Boolean) {
        context.dataStore.edit { it[Keys.USE_DARK_THEME] = darkTheme }
    }

    suspend fun setRequirePinForWebControl(required: Boolean) {
        context.dataStore.edit { it[Keys.REQUIRE_PIN_WEB_CONTROL] = required }
    }

    suspend fun setKeepAlwaysOn(enabled: Boolean) {
        context.dataStore.edit { it[Keys.KEEP_ALWAYS_ON] = enabled }
    }

    suspend fun setPairedAccountEmail(email: String) {
        context.dataStore.edit { it[Keys.PAIRED_ACCOUNT_EMAIL] = email.trim().lowercase() }
    }

    suspend fun setVercelRelayUrl(url: String) {
        val cleaned = url.trim().trimEnd('/')
        context.dataStore.edit { it[Keys.VERCEL_RELAY_URL] = cleaned }
    }

    suspend fun setLoggedInAccount(email: String, displayName: String) {
        context.dataStore.edit {
            it[Keys.LOGGED_IN_ACCOUNT_EMAIL] = email.trim().lowercase()
            it[Keys.LOGGED_IN_ACCOUNT_NAME] = displayName.trim()
        }
    }

    suspend fun setCloudAccountProof(proof: String) {
        val cleaned = proof.trim().take(2048)
        context.dataStore.edit { it[Keys.CLOUD_ACCOUNT_PROOF] = cleaned }
    }

    suspend fun clearLoggedInAccount() {
        context.dataStore.edit {
            it[Keys.LOGGED_IN_ACCOUNT_EMAIL] = ""
            it[Keys.LOGGED_IN_ACCOUNT_NAME] = ""
            it[Keys.CLOUD_ACCOUNT_PROOF] = ""
        }
    }

    suspend fun setAdminLockPin(pin: String) {
        val cleaned = pin.filter { it.isDigit() }.take(6)
        context.dataStore.edit { it[Keys.ADMIN_LOCK_PIN] = cleaned }
    }

    suspend fun saveEmiConfig(
        enabled: Boolean,
        customerName: String,
        imei: String,
        dueDate: String,
        dueAmount: String,
        paymentDetails: String,
        supportPhone: String,
        status: String? = null,
        locked: Boolean? = null
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.EMI_ENABLED] = enabled
            prefs[Keys.EMI_CUSTOMER_NAME] = customerName.trim().take(80)
            prefs[Keys.EMI_IMEI] = imei.trim().take(32)
            prefs[Keys.EMI_DUE_DATE] = dueDate.trim().take(20)
            prefs[Keys.EMI_DUE_AMOUNT] = dueAmount.trim().take(48)
            prefs[Keys.EMI_PAYMENT_DETAILS] = paymentDetails.trim().take(240)
            prefs[Keys.EMI_SUPPORT_PHONE] = supportPhone.trim().take(32)
            if (status != null) {
                prefs[Keys.EMI_STATUS] = status
            } else {
                prefs[Keys.EMI_STATUS] = if (enabled) "ACTIVE" else "INACTIVE"
            }
            if (locked != null) {
                prefs[Keys.EMI_LOCKED] = locked
            } else if (!enabled) {
                prefs[Keys.EMI_LOCKED] = false
            }
        }
    }

    suspend fun setEmiLockState(locked: Boolean, status: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.EMI_LOCKED] = locked
            prefs[Keys.EMI_STATUS] = status
        }
    }

    suspend fun markEmiPaidAndUnlock(nextDueDate: String? = null, paymentAt: Long = System.currentTimeMillis()) {
        context.dataStore.edit { prefs ->
            prefs[Keys.EMI_LOCKED] = false
            prefs[Keys.EMI_LAST_PAYMENT_AT] = paymentAt
            val next = nextDueDate?.trim().orEmpty()
            if (next.isNotBlank()) {
                prefs[Keys.EMI_DUE_DATE] = next.take(20)
                prefs[Keys.EMI_STATUS] = "ACTIVE"
            } else {
                prefs[Keys.EMI_STATUS] = "PAID"
            }
        }
    }

    suspend fun saveGeofenceConfig(
        enabled: Boolean,
        name: String,
        lat: Double,
        lon: Double,
        radiusMeters: Int
    ) {
        context.dataStore.edit { prefs ->
            val hasCenter = lat.isFinite() && lon.isFinite() && (lat != 0.0 || lon != 0.0)
            prefs[Keys.GEOFENCE_ENABLED] = enabled && hasCenter
            prefs[Keys.GEOFENCE_CONFIGURED] = hasCenter
            prefs[Keys.GEOFENCE_NAME] = name.trim().take(48).ifBlank { "Safe Zone" }
            prefs[Keys.GEOFENCE_LAT] = if (hasCenter) lat else 0.0
            prefs[Keys.GEOFENCE_LON] = if (hasCenter) lon else 0.0
            prefs[Keys.GEOFENCE_RADIUS_METERS] = radiusMeters.coerceIn(50, 100000)
        }
    }

    suspend fun setSimWatchEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SIM_WATCH_ENABLED] = enabled
        }
    }

    suspend fun setTrustedSimBaseline(signature: String, summary: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.TRUSTED_SIM_SIGNATURE] = signature.take(400)
            prefs[Keys.TRUSTED_SIM_SUMMARY] = summary.take(240)
        }
    }

    suspend fun setHideMobileNotifications(hidden: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.HIDE_MOBILE_NOTIFICATIONS] = hidden
        }
    }

    suspend fun setPermissionsGrantedOnce(granted: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.PERMISSIONS_GRANTED_ONCE] = granted
        }
    }

    suspend fun setLowBatteryAlertConfig(enabled: Boolean, thresholdPercent: Int) {
        val clamped = thresholdPercent.coerceIn(5, 95)
        context.dataStore.edit { prefs ->
            prefs[Keys.LOW_BATTERY_ALERT_ENABLED] = enabled
            prefs[Keys.LOW_BATTERY_THRESHOLD_PERCENT] = clamped
        }
    }

    suspend fun setAudioAlertsMuted(muted: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AUDIO_ALERTS_MUTED] = muted
        }
    }

    suspend fun setEcoBatteryOptimizationEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ECO_BATTERY_OPTIMIZATION_ENABLED] = enabled
        }
    }

    suspend fun setRemoteControlEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.REMOTE_CONTROL_ENABLED] = enabled
        }
    }

    suspend fun saveTurnConfig(
        urls: String,
        username: String,
        credential: String,
        forceRelay: Boolean
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CUSTOM_TURN_URLS] = urls.trim().take(1024)
            prefs[Keys.CUSTOM_TURN_USERNAME] = username.trim().take(256)
            prefs[Keys.CUSTOM_TURN_CREDENTIAL] = credential.trim().take(512)
            prefs[Keys.FORCE_TURN_RELAY] = forceRelay
        }
    }

    suspend fun saveAdminMacrosJson(json: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ADMIN_MACROS_JSON] = json.take(16_000)
        }
    }

    suspend fun saveMacroSchedulesJson(json: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.MACRO_SCHEDULES_JSON] = json.take(16_000)
        }
    }

    suspend fun setActiveAppPartition(partition: String) {
        val clean = if (partition.equals("CONTROLLER", ignoreCase = true)) "CONTROLLER" else "HOST"
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_APP_PARTITION] = clean
        }
    }

    suspend fun saveControllerDefaults(vercelUrl: String, email: String) {
        context.dataStore.edit { prefs ->
            if (vercelUrl.isNotBlank()) prefs[Keys.CONTROLLER_VERCEL_URL] = vercelUrl.trim().trimEnd('/')
            if (email.isNotBlank()) prefs[Keys.CONTROLLER_LAST_EMAIL] = email.trim().lowercase()
        }
    }

    suspend fun setControllerDataSaverEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CONTROLLER_DATA_SAVER_ENABLED] = enabled
        }
    }

    suspend fun saveControllerLockConfig(
        enabled: Boolean? = null,
        pinSalt: String? = null,
        pinHash: String? = null,
        biometricEnabled: Boolean? = null,
        autoLockOnBg: Boolean? = null
    ) {
        context.dataStore.edit { prefs ->
            if (enabled != null) prefs[Keys.CONTROLLER_LOCK_ENABLED] = enabled
            if (pinSalt != null) prefs[Keys.CONTROLLER_PIN_SALT] = pinSalt.trim()
            if (pinHash != null) prefs[Keys.CONTROLLER_PIN_HASH] = pinHash.trim()
            if (biometricEnabled != null) prefs[Keys.CONTROLLER_BIOMETRIC_ENABLED] = biometricEnabled
            if (autoLockOnBg != null) prefs[Keys.CONTROLLER_AUTO_LOCK_ON_BG] = autoLockOnBg
        }
    }

    suspend fun saveCalculatorLockConfig(
        enabled: Boolean? = null,
        pinSalt: String? = null,
        pinHash: String? = null,
        autoLockOnBg: Boolean? = null
    ) {
        context.dataStore.edit { prefs ->
            if (enabled != null) prefs[Keys.CALCULATOR_LOCK_ENABLED] = enabled
            if (pinSalt != null) prefs[Keys.CALCULATOR_PIN_SALT] = pinSalt.trim()
            if (pinHash != null) prefs[Keys.CALCULATOR_PIN_HASH] = pinHash.trim()
            if (autoLockOnBg != null) prefs[Keys.CALCULATOR_AUTO_LOCK_ON_BG] = autoLockOnBg
        }
    }

    suspend fun setPairedPermission(feature: String, allowed: Boolean) {
        context.dataStore.edit { prefs ->
            when (feature.lowercase()) {
                "screen" -> prefs[Keys.ALLOW_PAIRED_SCREEN] = allowed
                "camera" -> prefs[Keys.ALLOW_PAIRED_CAMERA] = allowed
                "mic" -> prefs[Keys.ALLOW_PAIRED_MIC] = allowed
                "files" -> prefs[Keys.ALLOW_PAIRED_FILES] = allowed
                "admin" -> prefs[Keys.ALLOW_PAIRED_ADMIN] = allowed
            }
        }
    }

    suspend fun setControllerInactivityLockMinutes(minutes: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CONTROLLER_INACTIVITY_LOCK_MINUTES] = minutes.coerceIn(0, 60)
        }
    }

    suspend fun setRecordingAutoDeleteDays(days: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.RECORDING_AUTO_DELETE_DAYS] = days.coerceIn(0, 365)
        }
    }

    suspend fun toggleStarredRecording(recordingId: Long): Set<Long> {
        var result = emptySet<Long>()
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.STARRED_RECORDING_IDS] ?: "")
                .split(",")
                .mapNotNull { it.trim().toLongOrNull() }
                .toMutableSet()
            if (!current.add(recordingId)) {
                current.remove(recordingId)
            }
            result = current.toSet()
            prefs[Keys.STARRED_RECORDING_IDS] = current.sorted().joinToString(",")
        }
        return result
    }

    suspend fun setCustomQuickActions(actionCsv: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CUSTOM_QUICK_ACTIONS] = actionCsv.trim()
        }
    }
}
