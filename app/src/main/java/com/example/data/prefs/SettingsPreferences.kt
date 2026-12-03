package com.example.data.prefs

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import kotlin.random.Random

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "droidlink_settings")

data class AppSettings(
    val websiteUploadUrl: String = "",
    val pairingPin: String = "482910",
    val portalPort: Int = 8080,
    val autoRecordPhoneCalls: Boolean = false,
    val autoUploadAfterCall: Boolean = true,
    val useBengaliUi: Boolean = true,
    val requirePinForWebControl: Boolean = true,
    val keepAlwaysOn: Boolean = true,
    val pairedAccountEmail: String = "",
    val vercelRelayUrl: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val loggedInAccountEmail: String = "",
    val loggedInAccountName: String = ""
)

class SettingsPreferences(private val context: Context) {
    private object Keys {
        val WEBSITE_UPLOAD_URL = stringPreferencesKey("website_upload_url")
        val PAIRING_PIN = stringPreferencesKey("pairing_pin")
        val PORTAL_PORT = intPreferencesKey("portal_port")
        val AUTO_RECORD_PHONE_CALLS = booleanPreferencesKey("auto_record_phone_calls")
        val AUTO_UPLOAD_AFTER_CALL = booleanPreferencesKey("auto_upload_after_call")
        val USE_BENGALI_UI = booleanPreferencesKey("use_bengali_ui")
        val REQUIRE_PIN_WEB_CONTROL = booleanPreferencesKey("require_pin_web_control")
        val KEEP_ALWAYS_ON = booleanPreferencesKey("keep_always_on")
        val PAIRED_ACCOUNT_EMAIL = stringPreferencesKey("paired_account_email")
        val VERCEL_RELAY_URL = stringPreferencesKey("vercel_relay_url")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val LOGGED_IN_ACCOUNT_EMAIL = stringPreferencesKey("logged_in_account_email")
        val LOGGED_IN_ACCOUNT_NAME = stringPreferencesKey("logged_in_account_name")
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

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            websiteUploadUrl = prefs[Keys.WEBSITE_UPLOAD_URL] ?: "",
            pairingPin = prefs[Keys.PAIRING_PIN] ?: "482910",
            portalPort = prefs[Keys.PORTAL_PORT] ?: 8080,
            autoRecordPhoneCalls = prefs[Keys.AUTO_RECORD_PHONE_CALLS] ?: false,
            autoUploadAfterCall = prefs[Keys.AUTO_UPLOAD_AFTER_CALL] ?: true,
            useBengaliUi = prefs[Keys.USE_BENGALI_UI] ?: true,
            requirePinForWebControl = prefs[Keys.REQUIRE_PIN_WEB_CONTROL] ?: true,
            keepAlwaysOn = prefs[Keys.KEEP_ALWAYS_ON] ?: true,
            pairedAccountEmail = prefs[Keys.PAIRED_ACCOUNT_EMAIL] ?: "",
            vercelRelayUrl = prefs[Keys.VERCEL_RELAY_URL] ?: "",
            deviceId = prefs[Keys.DEVICE_ID] ?: "",
            deviceName = (prefs[Keys.DEVICE_NAME] ?: "").ifBlank { defaultDeviceName() },
            loggedInAccountEmail = prefs[Keys.LOGGED_IN_ACCOUNT_EMAIL] ?: "",
            loggedInAccountName = prefs[Keys.LOGGED_IN_ACCOUNT_NAME] ?: ""
        )
    }

    suspend fun ensureDeviceIdentity() {
        context.dataStore.edit { prefs ->
            if (prefs[Keys.DEVICE_ID].isNullOrBlank()) {
                prefs[Keys.DEVICE_ID] = fallbackDeviceId()
            }
            if (prefs[Keys.DEVICE_NAME].isNullOrBlank()) {
                prefs[Keys.DEVICE_NAME] = defaultDeviceName()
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
        val newPin = Random.nextInt(100000, 999999).toString()
        context.dataStore.edit { it[Keys.PAIRING_PIN] = newPin }
        return newPin
    }

    suspend fun setPairingPin(pin: String) {
        val cleaned = pin.filter { it.isDigit() }.take(8).ifEmpty { "482910" }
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

    suspend fun clearLoggedInAccount() {
        context.dataStore.edit {
            it[Keys.LOGGED_IN_ACCOUNT_EMAIL] = ""
            it[Keys.LOGGED_IN_ACCOUNT_NAME] = ""
        }
    }
}
