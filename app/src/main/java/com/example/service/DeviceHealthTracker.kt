package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.telephony.TelephonyManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class DeviceHealthSample(
    val ts: Long,
    val batteryPct: Int,
    val charging: Boolean,
    val tempCelsius: Float,
    val signalPct: Int,
    val networkLabel: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("ts", ts)
        put("bat", batteryPct)
        put("chg", charging)
        put("tmp", tempCelsius.toDouble())
        put("sig", signalPct)
        put("net", networkLabel)
    }
}

data class SmartHealthAlert(
    val id: String,
    val severity: String, // "critical" | "warning" | "info"
    val titleBn: String,
    val titleEn: String,
    val messageBn: String,
    val messageEn: String
)

/**
 * Tracks real device battery level, battery temperature (°C), and network signal strength (%)
 * over a rolling 24-hour window so charts and smart alerts reflect genuine hardware telemetry.
 */
object DeviceHealthTracker {
    private const val FILE_NAME = "device_health_history_24h.json"
    private const val WINDOW_MS = 24L * 60L * 60L * 1000L
    private const val MIN_SAMPLE_INTERVAL_MS = 60_000L
    private const val MAX_SAMPLES = 180

    private val lock = Any()
    private var loadedDir = ""
    private val samples = mutableListOf<DeviceHealthSample>()

    fun readBatteryTempCelsius(context: Context): Float {
        return runCatching {
            val intent = context.applicationContext.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
            if (tenths > 0) tenths / 10f else 0f
        }.getOrDefault(0f)
    }

    @SuppressLint("MissingPermission")
    fun readSignalStrengthPercent(context: Context): Pair<Int, String> {
        val appCtx = context.applicationContext
        val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return 0 to "Offline"
        val active = cm.activeNetwork ?: return 0 to "Offline"
        val caps = cm.getNetworkCapabilities(active) ?: return 0 to "Offline"

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            val pct = runCatching {
                val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val rssi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val info = caps.transportInfo as? android.net.wifi.WifiInfo
                    info?.rssi ?: @Suppress("DEPRECATION") (wm?.connectionInfo?.rssi ?: -100)
                } else {
                    @Suppress("DEPRECATION")
                    wm?.connectionInfo?.rssi ?: -100
                }
                if (rssi <= -120 || rssi >= 0) {
                    70
                } else {
                    ((rssi + 100) * 100 / 50).coerceIn(5, 100)
                }
            }.getOrDefault(0)
            return pct to "Wi-Fi"
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            val pct = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val tm = appCtx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                    val level = tm?.signalStrength?.level ?: -1
                    if (level in 0..4) (level * 25).coerceIn(5, 100) else 50
                } else {
                    50
                }
            }.getOrDefault(0)
            return pct to "Cellular"
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            return 100 to "Ethernet"
        }
        return if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) 65 to "Online" else 0 to "Offline"
    }

    fun captureAndRecord(
        context: Context,
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): List<DeviceHealthSample> {
        val (batPct, charging) = BatteryHistoryTracker.readCurrentBattery(context)
        val tempC = readBatteryTempCelsius(context)
        val (sigPct, netLabel) = readSignalStrengthPercent(context)
        BatteryHistoryTracker.recordSample(context, batPct, charging, nowMs)

        synchronized(lock) {
            ensureLoadedLocked(context, nowMs)
            val cutoff = nowMs - WINDOW_MS
            samples.removeAll { it.ts < cutoff || it.ts > nowMs + 60_000L }

            val last = samples.lastOrNull()
            val significantChange = last == null ||
                last.batteryPct != batPct ||
                last.charging != charging ||
                kotlin.math.abs(last.tempCelsius - tempC) >= 0.8f ||
                kotlin.math.abs(last.signalPct - sigPct) >= 10
            val enoughTimePassed = last == null || (nowMs - last.ts) >= MIN_SAMPLE_INTERVAL_MS

            if (force || (significantChange && (last == null || nowMs - last.ts >= 15_000L)) || enoughTimePassed) {
                samples.add(
                    DeviceHealthSample(
                        ts = nowMs,
                        batteryPct = batPct,
                        charging = charging,
                        tempCelsius = tempC,
                        signalPct = sigPct,
                        networkLabel = netLabel
                    )
                )
                while (samples.size > MAX_SAMPLES) {
                    samples.removeAt(0)
                }
                persistLocked(context)
            }
            return samples.toList()
        }
    }

    fun getHistory(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): List<DeviceHealthSample> {
        synchronized(lock) {
            ensureLoadedLocked(context, nowMs)
            val cutoff = nowMs - WINDOW_MS
            if (samples.removeAll { it.ts < cutoff || it.ts > nowMs + 60_000L }) {
                persistLocked(context)
            }
            return samples.toList()
        }
    }

    fun evaluateSmartAlerts(
        latest: DeviceHealthSample?,
        lowBatteryThreshold: Int = 20,
        offlineDeviceNames: List<String> = emptyList()
    ): List<SmartHealthAlert> {
        val alerts = mutableListOf<SmartHealthAlert>()
        if (latest != null) {
            if (!latest.charging && latest.batteryPct in 1..lowBatteryThreshold) {
                alerts.add(
                    SmartHealthAlert(
                        id = "low_battery",
                        severity = if (latest.batteryPct <= 10) "critical" else "warning",
                        titleBn = "লো ব্যাটারি সতর্কতা (${latest.batteryPct}%)",
                        titleEn = "Low Battery Warning (${latest.batteryPct}%)",
                        messageBn = "চাজিং বন্ধ আছে — ইকো মোড চালু করুন বা চার্জ দিন।",
                        messageEn = "Unplugged — enable Eco Mode or connect a charger soon."
                    )
                )
            }
            if (latest.tempCelsius >= 40f) {
                val hot = latest.tempCelsius >= 43f
                val tempStr = String.format("%.1f°C", latest.tempCelsius)
                alerts.add(
                    SmartHealthAlert(
                        id = "overheat",
                        severity = if (hot) "critical" else "warning",
                        titleBn = if (hot) "অতিরিক্ত তাপমাত্রা ($tempStr)" else "ফোন গরম হচ্ছে ($tempStr)",
                        titleEn = if (hot) "Overheat Alert ($tempStr)" else "Battery Warm ($tempStr)",
                        messageBn = "অপ্রয়োজনীয় ক্যামেরা/স্ক্রিন স্ট্রিম বন্ধ করলে তাপমাত্রা দ্রুত কমবে।",
                        messageEn = "Stop active camera or screen streams to help the phone cool down."
                    )
                )
            }
            if (latest.networkLabel == "Offline" || latest.signalPct in 1..20) {
                alerts.add(
                    SmartHealthAlert(
                        id = "weak_signal",
                        severity = if (latest.networkLabel == "Offline") "critical" else "warning",
                        titleBn = if (latest.networkLabel == "Offline") "ইন্টারনেট বিচ্ছিন্ন" else "দুর্বল সিগন্যাল (${latest.signalPct}%)",
                        titleEn = if (latest.networkLabel == "Offline") "Network Offline" else "Weak Signal (${latest.signalPct}%)",
                        messageBn = if (latest.networkLabel == "Offline") "Wi-Fi বা মোবাইল ডাটা চালু করুন।" else "রিমোট কন্ট্রোল ও ফাইল ডাউনলোড ধীর হতে পারে।",
                        messageEn = if (latest.networkLabel == "Offline") "Reconnect Wi-Fi or mobile data." else "Remote live view and downloads may be slower."
                    )
                )
            }
        }
        if (offlineDeviceNames.isNotEmpty()) {
            val preview = offlineDeviceNames.take(2).joinToString(", ")
            val more = if (offlineDeviceNames.size > 2) " +${offlineDeviceNames.size - 2}" else ""
            alerts.add(
                SmartHealthAlert(
                    id = "fleet_offline",
                    severity = "warning",
                    titleBn = "${offlineDeviceNames.size}টি পেয়ার্ড ফোন অফলাইন",
                    titleEn = "${offlineDeviceNames.size} Paired Phone(s) Offline",
                    messageBn = "$preview$more এখন সংযুক্ত নয়।",
                    messageEn = "$preview$more currently unreachable."
                )
            )
        }
        return alerts
    }

    private fun ensureLoadedLocked(context: Context, nowMs: Long) {
        val dirPath = context.filesDir.absolutePath
        if (loadedDir == dirPath) return
        loadedDir = dirPath
        samples.clear()
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return
        runCatching {
            val arr = JSONArray(file.readText())
            val cutoff = nowMs - WINDOW_MS
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val ts = o.optLong("ts", 0L)
                if (ts < cutoff || ts > nowMs + 60_000L) continue
                samples.add(
                    DeviceHealthSample(
                        ts = ts,
                        batteryPct = o.optInt("bat", 0).coerceIn(0, 100),
                        charging = o.optBoolean("chg", false),
                        tempCelsius = o.optDouble("tmp", 0.0).toFloat(),
                        signalPct = o.optInt("sig", 0).coerceIn(0, 100),
                        networkLabel = o.optString("net", "")
                    )
                )
            }
            samples.sortBy { it.ts }
            while (samples.size > MAX_SAMPLES) samples.removeAt(0)
        }
    }

    private fun persistLocked(context: Context) {
        runCatching {
            val arr = JSONArray()
            samples.forEach { arr.put(it.toJson()) }
            val target = File(context.filesDir, FILE_NAME)
            val tmp = File(context.filesDir, "$FILE_NAME.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(target)) {
                target.writeText(arr.toString())
                tmp.delete()
            }
        }
    }
}
