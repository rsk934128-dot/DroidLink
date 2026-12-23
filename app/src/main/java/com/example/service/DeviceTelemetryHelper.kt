package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.data.remote.CloudHttpClient
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class SimCardInfo(
    val slotIndex: Int,
    val subscriptionId: Int,
    val carrierName: String,
    val displayName: String,
    val phoneNumber: String,
    val countryIso: String,
    val mcc: String,
    val mnc: String,
    val networkType: String,
    val isRoaming: Boolean
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("slotIndex", slotIndex)
        put("subscriptionId", subscriptionId)
        put("carrierName", carrierName)
        put("displayName", displayName)
        put("phoneNumber", phoneNumber)
        put("countryIso", countryIso)
        put("mcc", mcc)
        put("mnc", mnc)
        put("networkType", networkType)
        put("isRoaming", isRoaming)
    }
}

data class IpLookupResult(
    val ip: String,
    val success: Boolean,
    val country: String = "",
    val countryCode: String = "",
    val region: String = "",
    val city: String = "",
    val postal: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val isp: String = "",
    val org: String = "",
    val asn: String = "",
    val timezone: String = "",
    val error: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("ip", ip)
        put("success", success)
        put("country", country)
        put("countryCode", countryCode)
        put("region", region)
        put("city", city)
        put("postal", postal)
        if (latitude != null) put("latitude", latitude) else put("latitude", JSONObject.NULL)
        if (longitude != null) put("longitude", longitude) else put("longitude", JSONObject.NULL)
        put("isp", isp)
        put("org", org)
        put("asn", asn)
        put("timezone", timezone)
        if (error.isNotBlank()) put("error", error)
    }
}

data class NumberPrefixInfo(
    val input: String,
    val normalized: String,
    val country: String,
    val carrier: String,
    val networkNote: String
)

data class CallLocationSnapshot(
    val localPhoneNumber: String = "",
    val gpsLat: Double? = null,
    val gpsLon: Double? = null,
    val gpsAccuracyMeters: Float? = null,
    val gpsProvider: String = "",
    val locationLabel: String = "",
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class BatteryOptimizationSnapshot(
    val batteryUnrestricted: Boolean,
    val powerSaveMode: Boolean
)

object DeviceTelemetryHelper {
    @Volatile
    private var lastPublicGeoFetchMs: Long = 0L

    @Volatile
    private var activeLocationListener: LocationListener? = null

    @Volatile
    private var activeLocationMinTimeMs: Long = -1L

    @Volatile
    private var appContextForGps: Context? = null

    @Volatile
    var isEcoBatteryMode: Boolean = false
        private set

    private val geoFetchInFlight = AtomicBoolean(false)
    private val geoScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )

    fun readBatteryOptimizationSnapshot(context: Context): BatteryOptimizationSnapshot {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val unrestricted = runCatching {
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
        }.getOrDefault(true)
        val powerSave = runCatching {
            pm?.isPowerSaveMode ?: false
        }.getOrDefault(false)
        return BatteryOptimizationSnapshot(
            batteryUnrestricted = unrestricted,
            powerSaveMode = powerSave
        )
    }

    fun shouldThrottleForBattery(context: Context, ecoSettingEnabled: Boolean): Boolean {
        return ecoSettingEnabled || readBatteryOptimizationSnapshot(context).powerSaveMode
    }

    fun hasLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun hasPhoneStatePermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun hasPhoneNumberPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_NUMBERS) ==
                PackageManager.PERMISSION_GRANTED || hasPhoneStatePermission(context)
        } else {
            hasPhoneStatePermission(context)
        }
    }

    fun getLocalIpAddress(): String {
        return runCatching {
            var bestIp: String? = null
            var bestScore = Int.MIN_VALUE
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                val ifName = intf.name.orEmpty().lowercase()
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr.isLoopbackAddress || addr !is Inet4Address) continue
                    val ip = addr.hostAddress ?: continue
                    var score = 0
                    if (ifName.startsWith("wlan") || ifName.startsWith("ap") || ifName.startsWith("swlan")) {
                        score += 100
                    } else if (ifName.startsWith("eth")) {
                        score += 80
                    } else if (ifName.startsWith("rmnet") || ifName.startsWith("ccmni") || ifName.startsWith("pdp")) {
                        score -= 40
                    } else if (ifName.startsWith("tun") || ifName.startsWith("ppp")) {
                        score -= 60
                    }
                    if (ip.startsWith("192.168.")) score += 50
                    else if (addr.isSiteLocalAddress) score += 20
                    if (score > bestScore) {
                        bestScore = score
                        bestIp = ip
                    }
                }
            }
            bestIp ?: "127.0.0.1"
        }.getOrDefault("127.0.0.1")
    }

    data class NetworkDiagnosticsSnapshot(
        val lanIp: String? = null,
        val lanInterface: String? = null,
        val tailscaleIp: String? = null,
        val tailscaleInterface: String? = null,
        val hasActiveVpn: Boolean = false
    )

    private fun isTailscaleCgnatIpv4(ip: String): Boolean {
        val parts = ip.split(".")
        if (parts.size != 4) return false
        val oct0 = parts[0].toIntOrNull() ?: return false
        val oct1 = parts[1].toIntOrNull() ?: return false
        return oct0 == 100 && oct1 in 64..127
    }

    fun inspectNetworkDiagnostics(): NetworkDiagnosticsSnapshot {
        return runCatching {
            var bestLanIp: String? = null
            var bestLanIf: String? = null
            var bestLanScore = Int.MIN_VALUE
            var tailscaleIp: String? = null
            var tailscaleIf: String? = null
            var hasActiveVpn = false

            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                val ifName = intf.name.orEmpty().lowercase()
                val isVpnIf = ifName.startsWith("tun") ||
                    ifName.startsWith("wg") ||
                    ifName.startsWith("ppp") ||
                    ifName.contains("tailscale")
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr.isLoopbackAddress || addr !is Inet4Address) continue
                    val ip = addr.hostAddress ?: continue
                    if (isVpnIf) hasActiveVpn = true

                    if (isTailscaleCgnatIpv4(ip) || (ifName.contains("tailscale") && ip != "0.0.0.0")) {
                        if (tailscaleIp == null || ifName.contains("tailscale")) {
                            tailscaleIp = ip
                            tailscaleIf = intf.name
                        }
                        hasActiveVpn = true
                        continue
                    }

                    if (ifName.startsWith("rmnet") || ifName.startsWith("ccmni") || ifName.startsWith("pdp") || isVpnIf) {
                        continue
                    }

                    var score = 0
                    if (ifName.startsWith("wlan") || ifName.startsWith("ap") || ifName.startsWith("swlan")) {
                        score += 100
                    } else if (ifName.startsWith("eth")) {
                        score += 80
                    }
                    if (ip.startsWith("192.168.")) score += 50
                    else if (addr.isSiteLocalAddress) score += 20
                    if (score > bestLanScore) {
                        bestLanScore = score
                        bestLanIp = ip
                        bestLanIf = intf.name
                    }
                }
            }

            NetworkDiagnosticsSnapshot(
                lanIp = bestLanIp,
                lanInterface = bestLanIf,
                tailscaleIp = tailscaleIp,
                tailscaleInterface = tailscaleIf,
                hasActiveVpn = hasActiveVpn
            )
        }.getOrDefault(NetworkDiagnosticsSnapshot())
    }

    @SuppressLint("MissingPermission")
    fun readSimCards(context: Context): List<SimCardInfo> {
        return runCatching {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                ?: return@runCatching emptyList()
            val hasPhone = hasPhoneStatePermission(context)
            val hasNumberPerm = hasPhoneNumberPermission(context)
            val netLabel = resolveNetworkTransportLabel(context, tm)

            if (hasPhone) {
                val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                val subs: List<SubscriptionInfo> = runCatching {
                    sm?.activeSubscriptionInfoList.orEmpty()
                }.getOrDefault(emptyList())

                if (subs.isNotEmpty()) {
                    return@runCatching subs.mapNotNull { info ->
                        runCatching {
                            val rawNumber = if (hasNumberPerm) {
                                readSubscriptionNumber(sm, info, tm)
                            } else {
                                ""
                            }
                            val mccStr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                info.mccString.orEmpty()
                            } else {
                                @Suppress("DEPRECATION")
                                info.mcc.takeIf { it > 0 }?.toString().orEmpty()
                            }
                            val mncStr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                info.mncString.orEmpty()
                            } else {
                                @Suppress("DEPRECATION")
                                info.mnc.takeIf { it > 0 }?.toString().orEmpty()
                            }
                            val subTm = runCatching { tm.createForSubscriptionId(info.subscriptionId) }.getOrNull() ?: tm
                            SimCardInfo(
                                slotIndex = info.simSlotIndex + 1,
                                subscriptionId = info.subscriptionId,
                                carrierName = info.carrierName?.toString().orEmpty()
                                    .ifBlank { runCatching { subTm.networkOperatorName }.getOrNull().orEmpty() }
                                    .ifBlank { "Unknown Carrier" },
                                displayName = info.displayName?.toString().orEmpty(),
                                phoneNumber = rawNumber,
                                countryIso = info.countryIso.orEmpty().uppercase(),
                                mcc = mccStr,
                                mnc = mncStr,
                                networkType = netLabel,
                                isRoaming = runCatching { subTm.isNetworkRoaming }.getOrDefault(false)
                            )
                        }.getOrNull()
                    }
                }
            }

            // Fallback single-SIM summary available without SubscriptionInfo list
            val carrier = runCatching {
                tm.simOperatorName.orEmpty().ifBlank { tm.networkOperatorName.orEmpty() }
            }.getOrDefault("")
            val opCode = runCatching { tm.simOperator.orEmpty() }.getOrDefault("")
            val mcc = if (opCode.length >= 3) opCode.substring(0, 3) else ""
            val mnc = if (opCode.length > 3) opCode.substring(3) else ""
            val number = if (hasNumberPerm) {
                runCatching {
                    @Suppress("DEPRECATION")
                    tm.line1Number.orEmpty()
                }.getOrDefault("")
            } else ""

            if (carrier.isNotBlank() || opCode.isNotBlank() || number.isNotBlank()) {
                listOf(
                    SimCardInfo(
                        slotIndex = 1,
                        subscriptionId = -1,
                        carrierName = carrier.ifBlank { "SIM Slot 1" },
                        displayName = carrier,
                        phoneNumber = number,
                        countryIso = runCatching { tm.simCountryIso.orEmpty().uppercase() }.getOrDefault(""),
                        mcc = mcc,
                        mnc = mnc,
                        networkType = netLabel,
                        isRoaming = runCatching { tm.isNetworkRoaming }.getOrDefault(false)
                    )
                )
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    private fun readSubscriptionNumber(
        sm: SubscriptionManager?,
        info: SubscriptionInfo,
        tm: TelephonyManager
    ): String {
        return runCatching {
            val fromApi33 = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sm != null) {
                sm.getPhoneNumber(info.subscriptionId)
            } else {
                ""
            }
            if (fromApi33.isNotBlank()) return@runCatching fromApi33.trim()

            @Suppress("DEPRECATION")
            val fromInfo = info.number.orEmpty().trim()
            if (fromInfo.isNotBlank()) return@runCatching fromInfo

            @Suppress("DEPRECATION")
            tm.createForSubscriptionId(info.subscriptionId).line1Number.orEmpty().trim()
        }.getOrDefault("")
    }

    @SuppressLint("MissingPermission")
    private fun resolveNetworkTransportLabel(context: Context, tm: TelephonyManager): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val active = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(active)
        val hasVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val transport = when {
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Cellular"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) == true -> "Bluetooth"
            hasVpn -> "VPN"
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true -> "Connected"
            else -> "Offline"
        }
        val dataType = if (hasPhoneStatePermission(context)) {
            runCatching {
                when (tm.dataNetworkType) {
                    TelephonyManager.NETWORK_TYPE_NR -> "5G"
                    TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
                    TelephonyManager.NETWORK_TYPE_HSPAP,
                    TelephonyManager.NETWORK_TYPE_HSPA,
                    TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
                    TelephonyManager.NETWORK_TYPE_EDGE,
                    TelephonyManager.NETWORK_TYPE_GPRS -> "2G"
                    else -> ""
                }
            }.getOrDefault("")
        } else ""
        return listOf(transport, dataType, if (hasVpn && transport != "VPN") "VPN" else "")
            .filter { it.isNotBlank() }
            .joinToString(" • ")
    }

    fun readNetworkTransportName(context: Context): String {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching "Offline"
            val active = cm.activeNetwork ?: return@runCatching "Offline"
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching "Offline"
            val hasVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            val base = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "Bluetooth"
                hasVpn -> "VPN"
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "Connected"
                else -> "Offline"
            }
            if (hasVpn && base != "VPN" && base != "Offline") "$base (VPN)" else base
        }.getOrDefault("Unknown")
    }

    fun isMeteredNetwork(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching false
            cm.isActiveNetworkMetered
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun readBestLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching {
                if (lm.isProviderEnabled(p)) lm.getLastKnownLocation(p) else null
            }.getOrNull() ?: continue
            if (best == null || loc.time > best.time || loc.accuracy < best.accuracy) {
                best = loc
            }
        }
        return best
    }

    fun updateLocationTrackingInterval(context: Context, ecoEnabled: Boolean) {
        isEcoBatteryMode = ecoEnabled
        if (hasLocationPermission(context) && activeLocationListener != null) {
            startLiveLocationTracking(context)
        }
    }

    @SuppressLint("MissingPermission")
    fun startLiveLocationTracking(context: Context) {
        if (!hasLocationPermission(context)) return
        val appCtx = context.applicationContext
        appContextForGps = appCtx
        val lm = appCtx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val throttle = shouldThrottleForBattery(appCtx, isEcoBatteryMode)
        val desiredMinTimeMs = if (throttle) 20_000L else 5_000L
        val desiredMinDistM = if (throttle) 25f else 5f

        if (activeLocationListener == null || activeLocationMinTimeMs != desiredMinTimeMs) {
            activeLocationListener?.let { old ->
                runCatching { lm.removeUpdates(old) }
            }
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    handleIncomingLocation(appCtx, location)
                }

                @Deprecated("Deprecated in Android SDK")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            activeLocationListener = listener
            activeLocationMinTimeMs = desiredMinTimeMs
            android.os.Handler(Looper.getMainLooper()).post {
                val active = activeLocationListener ?: return@post
                listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { prov ->
                    runCatching {
                        if (lm.isProviderEnabled(prov)) {
                            lm.requestLocationUpdates(prov, desiredMinTimeMs, desiredMinDistM, active, Looper.getMainLooper())
                        }
                    }
                }
            }
        }
        requestFreshSingleFix(appCtx)
    }

    fun stopLiveLocationTracking(context: Context) {
        val listener = activeLocationListener ?: return
        activeLocationListener = null
        activeLocationMinTimeMs = -1L
        val lm = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        runCatching { lm.removeUpdates(listener) }
    }

    @SuppressLint("MissingPermission")
    fun requestFreshSingleFix(context: Context) {
        if (!hasLocationPermission(context)) return
        val appCtx = context.applicationContext
        val lm = appCtx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val provider = when {
                runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) -> LocationManager.GPS_PROVIDER
                runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) -> LocationManager.NETWORK_PROVIDER
                else -> return
            }
            runCatching {
                lm.getCurrentLocation(provider, null, ContextCompat.getMainExecutor(appCtx)) { loc ->
                    if (loc != null) {
                        handleIncomingLocation(appCtx, loc)
                    }
                }
            }
        }
    }

    private fun handleIncomingLocation(context: Context, loc: Location) {
        ServiceStateBus.updateSimAndLocation(
            localIp = getLocalIpAddress(),
            simCards = ServiceStateBus.state.value.simCards,
            gpsLat = loc.latitude,
            gpsLon = loc.longitude,
            gpsAccuracyMeters = loc.accuracy,
            gpsProvider = loc.provider,
            gpsUpdatedAt = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
        ServiceStateBus.appendGpsTrailPoint(
            lat = loc.latitude,
            lon = loc.longitude,
            ts = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
        GeofenceMonitor.evaluateAsync(context, loc.latitude, loc.longitude)
    }

    fun refreshDeviceTelemetry(
        context: Context,
        forcePublicIpLookup: Boolean = false,
        allowBlockingNetworkLookup: Boolean = forcePublicIpLookup
    ) {
        val simCards = runCatching { readSimCards(context) }.getOrDefault(emptyList())
        val loc = runCatching { readBestLocation(context) }.getOrNull()
        val localIp = runCatching { getLocalIpAddress() }.getOrDefault("")

        ServiceStateBus.updateSimAndLocation(
            localIp = localIp,
            simCards = simCards,
            gpsLat = loc?.latitude,
            gpsLon = loc?.longitude,
            gpsAccuracyMeters = loc?.accuracy,
            gpsProvider = loc?.provider,
            gpsUpdatedAt = loc?.time
        )
        SimChangeMonitor.evaluateAsync(context, simCards)
        if (loc != null) {
            ServiceStateBus.appendGpsTrailPoint(
                lat = loc.latitude,
                lon = loc.longitude,
                ts = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
            )
            GeofenceMonitor.evaluateAsync(context, loc.latitude, loc.longitude)
        }
        if (forcePublicIpLookup && hasLocationPermission(context)) {
            startLiveLocationTracking(context)
        }

        val now = System.currentTimeMillis()
        val geoRefreshIntervalMs = if (shouldThrottleForBattery(context, isEcoBatteryMode)) 420_000L else 180_000L
        if (forcePublicIpLookup || now - lastPublicGeoFetchMs > geoRefreshIntervalMs || ServiceStateBus.state.value.publicIp.isBlank()) {
            lastPublicGeoFetchMs = now
            if (allowBlockingNetworkLookup) {
                val res = lookupIpInfo("")
                if (res.success) {
                    ServiceStateBus.updatePublicIpGeo(res)
                }
            } else if (geoFetchInFlight.compareAndSet(false, true)) {
                geoScope.launch {
                    try {
                        val res = lookupIpInfo("")
                        if (res.success) {
                            ServiceStateBus.updatePublicIpGeo(res)
                        }
                    } finally {
                        geoFetchInFlight.set(false)
                    }
                }
            }
        }
    }

    fun lookupIpInfo(rawIp: String): IpLookupResult {
        val cleanIp = rawIp.trim().replace(Regex("[^0-9a-fA-F.:]"), "")
        val targetUrl = if (cleanIp.isBlank()) {
            "https://ipwho.is/"
        } else {
            "https://ipwho.is/$cleanIp"
        }
        return runCatching {
            val req = Request.Builder()
                .url(targetUrl)
                .header("Accept", "application/json")
                .build()
            CloudHttpClient.executeWithFallback { client ->
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val json = JSONObject(raw)
                    val ok = json.optBoolean("success", resp.isSuccessful)
                    if (!ok) {
                        return@executeWithFallback IpLookupResult(
                            ip = cleanIp.ifBlank { json.optString("ip", "") },
                            success = false,
                            error = json.optString("message", "IP lookup failed")
                        )
                    }
                    val conn = json.optJSONObject("connection")
                    val tz = json.optJSONObject("timezone")
                    IpLookupResult(
                        ip = json.optString("ip", cleanIp),
                        success = true,
                        country = json.optString("country", ""),
                        countryCode = json.optString("country_code", ""),
                        region = json.optString("region", ""),
                        city = json.optString("city", ""),
                        postal = json.optString("postal", ""),
                        latitude = if (json.has("latitude") && !json.isNull("latitude")) json.optDouble("latitude") else null,
                        longitude = if (json.has("longitude") && !json.isNull("longitude")) json.optDouble("longitude") else null,
                        isp = conn?.optString("isp").orEmpty(),
                        org = conn?.optString("org").orEmpty(),
                        asn = conn?.optLong("asn")?.takeIf { it > 0 }?.let { "AS$it" }.orEmpty(),
                        timezone = tz?.optString("id").orEmpty()
                    )
                }
            }
        }.getOrElse { err ->
            IpLookupResult(
                ip = cleanIp,
                success = false,
                error = err.localizedMessage ?: "Network error during IP lookup"
            )
        }
    }

    fun lookupNumberPrefix(rawInput: String): NumberPrefixInfo {
        val trimmed = rawInput.trim()
        val digits = trimmed.filter { it.isDigit() }
        val normalized = when {
            digits.startsWith("8801") && digits.length >= 13 -> "0" + digits.substring(3)
            digits.startsWith("01") && digits.length == 11 -> digits
            else -> digits
        }

        return when {
            digits.startsWith("880") || (digits.startsWith("01") && digits.length in 3..11) -> {
                val p3 = if (normalized.length >= 3) normalized.substring(0, 3) else ""
                val carrier = when (p3) {
                    "017", "013" -> "Grameenphone (GP)"
                    "018" -> "Robi"
                    "016" -> "Airtel (Robi Axiata)"
                    "019", "014" -> "Banglalink"
                    "015" -> "Teletalk"
                    else -> "Bangladesh Mobile / Telecom"
                }
                NumberPrefixInfo(
                    input = trimmed,
                    normalized = if (digits.startsWith("880")) "+$digits" else if (normalized.startsWith("01")) "+88$normalized" else trimmed,
                    country = "Bangladesh (+880)",
                    carrier = carrier,
                    networkNote = "BTRC MCC 470 • Paired device SIMs are matched by exact number/carrier."
                )
            }
            digits.startsWith("91") -> NumberPrefixInfo(trimmed, "+$digits", "India (+91)", "Indian Mobile Network (MCC 404/405)", "Prefix match only")
            digits.startsWith("92") -> NumberPrefixInfo(trimmed, "+$digits", "Pakistan (+92)", "Pakistan Telecom (MCC 410)", "Prefix match only")
            digits.startsWith("966") -> NumberPrefixInfo(trimmed, "+$digits", "Saudi Arabia (+966)", "Saudi Telecom", "Prefix match only")
            digits.startsWith("971") -> NumberPrefixInfo(trimmed, "+$digits", "UAE (+971)", "Etisalat / du", "Prefix match only")
            digits.startsWith("60") -> NumberPrefixInfo(trimmed, "+$digits", "Malaysia (+60)", "Malaysia Mobile", "Prefix match only")
            digits.startsWith("65") -> NumberPrefixInfo(trimmed, "+$digits", "Singapore (+65)", "Singapore Mobile", "Prefix match only")
            digits.startsWith("44") -> NumberPrefixInfo(trimmed, "+$digits", "United Kingdom (+44)", "UK Mobile", "Prefix match only")
            digits.startsWith("1") && digits.length >= 10 -> NumberPrefixInfo(trimmed, "+$digits", "USA / Canada (+1)", "NANP Carrier", "Prefix match only")
            else -> NumberPrefixInfo(
                input = trimmed,
                normalized = trimmed,
                country = "Unknown / Local",
                carrier = "Enter +CountryCode or 01XXXXXXXXX",
                networkNote = "Matches paired DroidLink device SIM slots, carriers & IP addresses."
            )
        }
    }

    fun simListToJsonArray(list: List<SimCardInfo>): JSONArray {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        return arr
    }

    fun formatSimNumbersSummary(simCards: List<SimCardInfo>): String {
        if (simCards.isEmpty()) return ""
        return simCards.mapNotNull { sim ->
            val num = sim.phoneNumber.trim()
            val carrier = sim.carrierName.trim()
            when {
                num.isNotBlank() && carrier.isNotBlank() -> "SIM${sim.slotIndex}: $num ($carrier)"
                num.isNotBlank() -> "SIM${sim.slotIndex}: $num"
                carrier.isNotBlank() -> "SIM${sim.slotIndex}: $carrier"
                else -> null
            }
        }.joinToString(" • ").take(160)
    }

    fun captureCallLocationSnapshot(context: Context): CallLocationSnapshot {
        val simCards = runCatching { readSimCards(context) }.getOrDefault(emptyList())
        val localPhoneNumber = formatSimNumbersSummary(simCards)

        val loc = runCatching { readBestLocation(context) }.getOrNull()
        if (loc != null) {
            handleIncomingLocation(context.applicationContext, loc)
        } else if (hasLocationPermission(context)) {
            requestFreshSingleFix(context)
        }

        val state = ServiceStateBus.state.value
        val lat = loc?.latitude ?: state.gpsLat ?: state.publicIpLat
        val lon = loc?.longitude ?: state.gpsLon ?: state.publicIpLon
        val acc = loc?.accuracy ?: state.gpsAccuracyMeters
        val provider = when {
            loc != null -> loc.provider ?: "gps"
            state.gpsLat != null && state.gpsLon != null -> state.gpsProvider ?: "gps"
            state.publicIpLat != null && state.publicIpLon != null -> "ip"
            else -> ""
        }
        val ipFallbackLabel = listOf(state.publicIpCity, state.publicIpCountry)
            .filter { it.isNotBlank() }
            .joinToString(", ")

        val label = if (lat != null && lon != null) {
            resolveLocationLabel(context, lat, lon, ipFallbackLabel)
        } else {
            ipFallbackLabel
        }

        return CallLocationSnapshot(
            localPhoneNumber = localPhoneNumber,
            gpsLat = lat,
            gpsLon = lon,
            gpsAccuracyMeters = acc,
            gpsProvider = provider,
            locationLabel = label,
            capturedAtMs = System.currentTimeMillis()
        )
    }

    fun resolveLocationLabel(
        context: Context,
        lat: Double,
        lon: Double,
        fallbackLabel: String = ""
    ): String {
        val geoText = runCatching {
            if (!Geocoder.isPresent()) return@runCatching ""
            val geocoder = Geocoder(context, Locale.getDefault())
            val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                var resolved: android.location.Address? = null
                val latch = CountDownLatch(1)
                geocoder.getFromLocation(lat, lon, 1) { list ->
                    resolved = list.firstOrNull()
                    latch.countDown()
                }
                latch.await(1500, TimeUnit.MILLISECONDS)
                resolved
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
            }
            if (address != null) {
                listOfNotNull(
                    address.subLocality?.takeIf { it.isNotBlank() },
                    address.locality?.takeIf { it.isNotBlank() },
                    address.adminArea?.takeIf { it.isNotBlank() },
                    address.countryName?.takeIf { it.isNotBlank() }
                ).distinct().joinToString(", ").take(140)
            } else {
                ""
            }
        }.getOrDefault("")

        return geoText.ifBlank { fallbackLabel }.ifBlank {
            String.format(Locale.US, "%.4f, %.4f", lat, lon)
        }
    }
}
