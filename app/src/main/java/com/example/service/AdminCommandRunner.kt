package com.example.service

import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import com.example.shizuku.ShizukuManager
import java.util.Locale
import java.util.UUID

/**
 * Strictly allowlisted Admin Command Runner.
 * Never passes user input to `sh -c`; every command maps to a safe native Android API
 * or an explicit allowlisted ShizukuUserService operation.
 */
object AdminCommandRunner {

    data class CommandPreset(
        val id: String,
        val command: String,
        val labelEn: String,
        val labelBn: String,
        val sensitive: Boolean = false
    )

    val PRESETS: List<CommandPreset> = listOf(
        CommandPreset("status", "status", "Status", "স্ট্যাটাস"),
        CommandPreset("device", "device", "Device Info", "ডিভাইস তথ্য"),
        CommandPreset("battery", "battery", "Battery", "ব্যাটারি"),
        CommandPreset("network", "network", "Network", "নেটওয়ার্ক"),
        CommandPreset("dpm", "dpm", "Admin / DPM", "অ্যাডমিন স্ট্যাটাস"),
        CommandPreset("apps", "apps", "User Apps", "অ্যাপ লিস্ট"),
        CommandPreset("top", "top", "Top Activity", "রানিং অ্যাপ"),
        CommandPreset("boost", "boost", "Boost", "বুস্ট"),
        CommandPreset("grant_all", "grant all", "Grant All", "সব পারমিশন", sensitive = true),
        CommandPreset("wake", "wake", "Wake", "স্ক্রিন অন"),
        CommandPreset("sleep", "sleep", "Sleep", "স্ক্রিন অফ"),
        CommandPreset("lock", "lock", "Lock", "ফোন লক", sensitive = true),
        CommandPreset("sync", "sync", "Sync", "সিঙ্ক"),
        CommandPreset("restart", "restart", "Restart Host", "হোস্ট রিস্টার্ট"),
        CommandPreset("help", "help", "Help", "সাহায্য")
    )

    private val SAFE_PKG_RE = Regex("^[a-zA-Z0-9._]{3,120}$")

    internal data class ParsedCommand(
        val key: String,
        val arg: String = "",
        val displayCommand: String
    )

    internal fun parseCommand(raw: String): ParsedCommand? {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty() || cleaned.length > 260) return null
        val parts = cleaned.split(" ", limit = 2)
        val head = parts[0].lowercase(Locale.US)
        val rest = parts.getOrNull(1)?.trim().orEmpty()
        val fullLower = cleaned.lowercase(Locale.US)

        return when {
            head == "help" || head == "?" || head == "ls" || head == "commands" ->
                ParsedCommand("help", "", "help")
            head == "status" || head == "ping" || head == "health" ->
                ParsedCommand("status", "", "status")
            head == "device" || head == "info" || head == "sysinfo" ->
                ParsedCommand("device", "", "device")
            head == "battery" || head == "bat" ->
                ParsedCommand("battery", "", "battery")
            head == "network" || head == "net" || head == "ip" ->
                ParsedCommand("network", "", "network")
            head == "dpm" || head == "admin" || head == "policy" ->
                ParsedCommand("dpm", "", "dpm")
            head == "apps" || head == "packages" || head == "pkg" ->
                ParsedCommand("apps", "", "apps")
            head == "top" || head == "activity" ->
                ParsedCommand("top", "", "top")
            head == "boost" || fullLower == "shizuku boost" ->
                ParsedCommand("boost", "", "boost")
            fullLower == "grant all" || fullLower == "grant_all" || fullLower == "shizuku grant all" ->
                ParsedCommand("grant_all", "", "grant all")
            head == "wake" || head == "wakeup" ->
                ParsedCommand("wake", "", "wake")
            head == "sleep" || head == "screenoff" ->
                ParsedCommand("sleep", "", "sleep")
            head == "lock" || fullLower == "lock screen" ->
                ParsedCommand("lock", "", "lock")
            head == "sync" || fullLower == "sync now" ->
                ParsedCommand("sync", "", "sync")
            head == "restart" || fullLower == "restart host" ->
                ParsedCommand("restart", "", "restart")
            fullLower == "siren on" || fullLower == "siren start" ->
                ParsedCommand("siren_on", "", "siren on")
            fullLower == "siren off" || fullLower == "siren stop" ->
                ParsedCommand("siren_off", "", "siren off")
            head == "brightness" || head == "bright" ->
                ParsedCommand("brightness", rest, "brightness $rest".trim())
            head == "launch" || head == "start" ->
                ParsedCommand("launch", rest, "launch $rest".trim())
            head == "type" || head == "text" ->
                ParsedCommand("type", rest, "type $rest".trim())
            head == "open" ->
                ParsedCommand("open", rest.lowercase(Locale.US), "open ${rest.lowercase(Locale.US)}".trim())
            else -> ParsedCommand("unknown", cleaned, cleaned)
        }
    }

    fun isSensitive(raw: String): Boolean {
        val parsed = parseCommand(raw) ?: return false
        return parsed.key in setOf("grant_all", "lock", "siren_on", "launch")
    }

    fun execute(
        context: Context,
        rawCommand: String,
        origin: String = "Local",
        onSyncNow: (() -> Unit)? = null,
        onRestartHost: (() -> Unit)? = null,
        onSirenControl: ((Boolean) -> Unit)? = null
    ): AdminCommandResult {
        val now = System.currentTimeMillis()
        val cmdId = UUID.randomUUID().toString().take(8)
        val parsed = parseCommand(rawCommand)
            ?: return AdminCommandResult(
                id = cmdId,
                command = rawCommand.trim().take(60),
                ok = false,
                source = origin,
                output = "Empty or overly long command. Type 'help' to see available commands.",
                timestampMs = now
            ).also { ServiceStateBus.recordAdminCmdResult(it) }

        val (ok, source, output) = when (parsed.key) {
            "help" -> Triple(true, "System", buildHelpText())
            "status" -> Triple(true, "Android API", buildStatusOutput(context))
            "device" -> buildDeviceInfoOutput(context)
            "battery" -> buildBatteryOutput(context)
            "network" -> buildNetworkOutput(context)
            "dpm" -> buildDpmOutput(context)
            "apps" -> buildAppsOutput(context)
            "top" -> buildTopActivityOutput(context)
            "boost" -> {
                val res = ShizukuManager.applyKeepAliveBoost(context)
                res.fold(
                    onSuccess = { Triple(true, "Shizuku", "Keep-alive boost applied:\n$it") },
                    onFailure = { Triple(false, "Shizuku", "Shizuku inactive: ${it.message ?: "start & authorize Shizuku first"}") }
                )
            }
            "grant_all" -> {
                val res = ShizukuManager.applyMaxPerformanceAndPermissions(context)
                res.fold(
                    onSuccess = { Triple(true, "Shizuku", "Max permissions & performance applied:\n$it") },
                    onFailure = { Triple(false, "Shizuku", "Shizuku inactive: ${it.message ?: "start & authorize Shizuku first"}") }
                )
            }
            "wake" -> {
                val okWake = ShizukuManager.injectNav("WAKE")
                if (okWake) Triple(true, "Shizuku", "Screen wake event sent.")
                else Triple(false, "Shizuku", "Shizuku service is not active.")
            }
            "sleep" -> {
                val okSleep = ShizukuManager.injectNav("LOCK")
                if (okSleep) Triple(true, "Shizuku", "Screen sleep event sent.")
                else Triple(false, "Shizuku", "Shizuku service is not active.")
            }
            "lock" -> {
                val locked = DroidLinkDeviceAdminReceiver.lockDeviceNow(context)
                if (locked) Triple(true, "DeviceAdmin", "Device screen locked successfully.")
                else if (ShizukuManager.injectNav("LOCK")) Triple(true, "Shizuku", "Device screen locked via Shizuku.")
                else Triple(false, "DeviceAdmin", "Activate Device Admin or Shizuku to lock remotely.")
            }
            "sync" -> {
                if (onSyncNow != null) {
                    onSyncNow()
                    Triple(true, "DroidLink", "Recording & telemetry sync triggered.")
                } else {
                    Triple(false, "DroidLink", "Sync handler unavailable in this context.")
                }
            }
            "restart" -> {
                if (onRestartHost != null) {
                    onRestartHost()
                } else {
                    runCatching { WebPortalService.start(context) }
                }
                Triple(true, "DroidLink", "Web portal host refresh triggered.")
            }
            "siren_on" -> {
                if (onSirenControl != null) {
                    onSirenControl(true)
                } else {
                    AntiTheftSirenManager.startSiren(context, reason = "AdminCmd", durationSec = 120)
                }
                Triple(true, "DroidLink", "Anti-theft siren started (120s).")
            }
            "siren_off" -> {
                if (onSirenControl != null) {
                    onSirenControl(false)
                } else {
                    AntiTheftSirenManager.stopSiren(context, reason = "AdminCmd")
                }
                Triple(true, "DroidLink", "Anti-theft siren stopped.")
            }
            "brightness" -> {
                val pct = parsed.arg.toIntOrNull()
                if (pct == null || pct !in 0..100) {
                    Triple(false, "Validator", "Usage: brightness <0-100> (example: brightness 65)")
                } else if (ShizukuManager.setScreenBrightnessPercent(context, pct)) {
                    Triple(true, "Shizuku", "Screen brightness set to $pct%.")
                } else {
                    Triple(false, "Shizuku", "Shizuku service is not active.")
                }
            }
            "launch" -> {
                val pkg = parsed.arg.trim()
                if (!SAFE_PKG_RE.matches(pkg)) {
                    Triple(false, "Validator", "Usage: launch <package.name> (example: launch com.android.settings)")
                } else if (ShizukuManager.launchApp(context, pkg)) {
                    Triple(true, "Shizuku", "Launched $pkg via Shizuku.")
                } else {
                    val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        val started = runCatching { context.startActivity(launchIntent) }.isSuccess
                        if (started) Triple(true, "Android API", "Launched $pkg.")
                        else Triple(false, "Android API", "Failed to start $pkg.")
                    } else {
                        Triple(false, "Android API", "Package not found or not launchable: $pkg")
                    }
                }
            }
            "type" -> {
                val text = parsed.arg
                if (text.isBlank()) {
                    Triple(false, "Validator", "Usage: type <printable ASCII text>")
                } else if (ShizukuManager.injectText(context, text)) {
                    Triple(true, "Shizuku", "Typed ${text.length} character(s) on device.")
                } else {
                    Triple(false, "Shizuku", "Shizuku inactive or text contains non-ASCII characters (max 240).")
                }
            }
            "open" -> openSettingsTarget(context, parsed.arg)
            else -> Triple(
                false,
                "Allowlist",
                "Unsupported command: '${parsed.displayCommand}'.\nType 'help' to see safe allowlisted admin commands."
            )
        }

        val result = AdminCommandResult(
            id = cmdId,
            command = parsed.displayCommand.take(120),
            ok = ok,
            source = source,
            output = output.trim().take(3600),
            timestampMs = now
        )
        ServiceStateBus.recordAdminCmdResult(result)
        ServiceStateBus.addAdminAudit(
            "[$origin] cmd '${result.command}' -> ${if (ok) "OK" else "ERR"} ($source)"
        )
        return result
    }

    fun runSequence(
        context: Context,
        name: String,
        commands: List<String>,
        origin: String = "Local",
        onSyncNow: (() -> Unit)? = null,
        onRestartHost: (() -> Unit)? = null,
        onSirenControl: ((Boolean) -> Unit)? = null
    ): AdminCommandResult {
        val now = System.currentTimeMillis()
        val cmdId = UUID.randomUUID().toString().take(8)
        val cleanName = name.trim().replace(Regex("\\s+"), " ").take(AdminMacroStore.MAX_NAME_LEN).ifBlank { "Macro" }
        val steps = commands
            .mapNotNull { AdminMacroStore.sanitizeCommand(it) }
            .take(AdminMacroStore.MAX_COMMANDS_PER_MACRO)

        if (steps.isEmpty()) {
            return AdminCommandResult(
                id = cmdId,
                command = "macro:$cleanName",
                ok = false,
                source = origin,
                output = "Macro '$cleanName' has no valid commands to execute.",
                timestampMs = now
            ).also { ServiceStateBus.recordAdminCmdResult(it) }
        }

        val sb = StringBuilder()
        var passed = 0
        steps.forEachIndexed { idx, stepCmd ->
            val stepRes = execute(
                context = context,
                rawCommand = stepCmd,
                origin = "$origin/Macro",
                onSyncNow = onSyncNow,
                onRestartHost = onRestartHost,
                onSirenControl = onSirenControl
            )
            if (stepRes.ok) passed++
            val tag = if (stepRes.ok) "OK" else "ERR"
            sb.appendLine("[${idx + 1}/${steps.size}] $ $stepCmd -> $tag (${stepRes.source})")
            val firstLines = stepRes.output.lines().take(6).joinToString("\n")
            if (firstLines.isNotBlank()) {
                sb.appendLine(firstLines)
            }
            if (idx < steps.lastIndex) sb.appendLine()
        }

        val allOk = passed == steps.size
        val summary = AdminCommandResult(
            id = cmdId,
            command = "macro:$cleanName ($passed/${steps.size})",
            ok = allOk,
            source = "Macro",
            output = sb.toString().trim().take(3600),
            timestampMs = System.currentTimeMillis()
        )
        ServiceStateBus.recordAdminCmdResult(summary)
        ServiceStateBus.addAdminAudit(
            "[$origin] macro '$cleanName' -> $passed/${steps.size} OK"
        )
        return summary
    }

    private fun buildHelpText(): String = """
        Allowlisted DroidLink Admin Commands:
        - status               Full service, WebRTC & connectivity summary
        - device               Model, Android version, uptime, RAM & storage
        - battery              Battery level, health, temp & charging state
        - network              Active transport, local/public IP & interfaces
        - dpm                  Device Admin & Device Owner policy summary
        - apps                 Installed user applications list
        - top                  Foreground activity dump (Shizuku)
        - boost                Apply Shizuku keep-alive & Doze whitelist
        - grant all            Grant runtime perms + AppOps + Accessibility
        - wake / sleep / lock  Display power & remote lock controls
        - brightness <0-100>   Set screen brightness via Shizuku
        - launch <pkg>         Launch app (e.g. launch com.android.settings)
        - type <ascii text>    Inject printable ASCII text via Shizuku
        - siren on / off       Start or stop anti-theft siren
        - open <target>        settings | security | wireless | shizuku
        - sync / restart       Trigger cloud sync or restart local host
    """.trimIndent()

    private fun buildStatusOutput(context: Context): String {
        val st = ServiceStateBus.state.value
        val shz = ShizukuManager.refreshStatus(context)
        val batteryPct = readBatteryPercent(context)
        return buildString {
            appendLine("Online: ${st.isOnline} (${st.networkTransport})")
            appendLine("Local IP: ${st.localIpAddress} | Portal: ${if (st.isPortalRunning) "LIVE" else "OFF"}")
            appendLine("Cloud Relay: ${if (st.vercelConnected) "CONNECTED" else "STANDBY"}")
            appendLine("WebRTC: ctrl=${st.webrtcControlConnected} scr=${st.webrtcScreenConnected} cam=${st.webrtcCameraConnected} mic=${st.webrtcMicConnected} path=${st.webrtcIcePath}")
            appendLine("Device Admin: ${st.isDeviceAdminActive} | Owner: ${st.isDeviceOwner}")
            appendLine("Shizuku: ${shz.modeLabel} (running=${shz.running}, granted=${shz.granted}, bound=${shz.serviceBound})")
            appendLine("Battery: ${batteryPct?.let { "$it%" } ?: "n/a"} | Accessibility: ${st.isAccessibilityEnabled}")
            append("Active: cam=${st.isCameraStreaming} scr=${st.isScreenMonitoring} mic=${st.isMicExchangeActive} rec=${st.isCallRecording}")
        }.trim()
    }

    private fun buildDeviceInfoOutput(context: Context): Triple<Boolean, String, String> {
        val shz = ShizukuManager.runSafeDiagnostic(context, "device_props")
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val hasMem = runCatching { am?.getMemoryInfo(memInfo); true }.getOrDefault(false)
        val stat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val freeGb = stat?.let { (it.availableBytes / (1024.0 * 1024.0 * 1024.0)) }
        val totalGb = stat?.let { (it.totalBytes / (1024.0 * 1024.0 * 1024.0)) }
        val uptimeMin = SystemClock.elapsedRealtime() / 60_000L

        val base = buildString {
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}, Patch ${Build.VERSION.SECURITY_PATCH})")
            appendLine("Uptime: ${uptimeMin / 60}h ${uptimeMin % 60}m")
            if (hasMem && memInfo.totalMem > 0) {
                val availMb = memInfo.availMem / (1024 * 1024)
                val totalMb = memInfo.totalMem / (1024 * 1024)
                appendLine("RAM: ${availMb} MB free / ${totalMb} MB total")
            }
            if (freeGb != null && totalGb != null) {
                appendLine(String.format(Locale.US, "Storage: %.1f GB free / %.1f GB total", freeGb, totalGb))
            }
            shz.getOrNull()?.takeIf { it.isNotBlank() && !it.startsWith("ERROR:") }?.let {
                appendLine("--- Shizuku props ---")
                append(it)
            }
        }
        return Triple(true, if (shz.isSuccess) "Shizuku+API" else "Android API", base.trim())
    }

    private fun buildBatteryOutput(context: Context): Triple<Boolean, String, String> {
        val shz = ShizukuManager.runSafeDiagnostic(context, "battery")
        val shzOut = shz.getOrNull()
        if (!shzOut.isNullOrBlank() && !shzOut.startsWith("ERROR:")) {
            return Triple(true, "Shizuku", shzOut)
        }
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (intent == null) return Triple(false, "Android API", "Battery info unavailable.")
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) (level * 100) / scale else -1
        val tempC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        val voltMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val statusCode = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val statusText = when (statusCode) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
            else -> "Unknown"
        }
        val out = buildString {
            appendLine("Level: ${if (pct >= 0) "$pct%" else "n/a"}")
            appendLine("Status: $statusText")
            appendLine("Temperature: ${tempC} C")
            append("Voltage: ${voltMv} mV")
        }
        return Triple(true, "Android API", out)
    }

    private fun buildNetworkOutput(context: Context): Triple<Boolean, String, String> {
        val st = ServiceStateBus.state.value
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val shz = ShizukuManager.runSafeDiagnostic(context, "network")
        val shzOut = shz.getOrNull()?.takeIf { it.isNotBlank() && !it.startsWith("ERROR:") }
        val out = buildString {
            appendLine("Transport: ${st.networkTransport} | Internet: $hasInternet")
            appendLine("Local IP: ${st.localIpAddress}")
            if (st.publicIp.isNotBlank()) {
                appendLine("Public IP: ${st.publicIp} (${st.publicIpCity} ${st.publicIpCountry})".trim())
            }
            if (st.publicIpIsp.isNotBlank()) {
                appendLine("ISP: ${st.publicIpIsp}")
            }
            if (shzOut != null) {
                appendLine("--- Interfaces ---")
                append(shzOut)
            }
        }
        return Triple(true, if (shzOut != null) "Shizuku+API" else "Android API", out.trim())
    }

    private fun buildDpmOutput(context: Context): Triple<Boolean, String, String> {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val st = ServiceStateBus.state.value
        val shz = ShizukuManager.runSafeDiagnostic(context, "dpm")
        val shzOut = shz.getOrNull()?.takeIf { it.isNotBlank() && !it.startsWith("ERROR:") }
        val out = buildString {
            appendLine("Device Admin Active: ${st.isDeviceAdminActive}")
            appendLine("Device Owner: ${st.isDeviceOwner}")
            appendLine("Uninstall Blocked: ${st.isUninstallBlocked}")
            appendLine("Factory Reset Blocked: ${st.isFactoryResetBlocked}")
            appendLine("Anti-Bypass Lock: ${st.isAntiBypassLocked}")
            if (dpm != null) {
                val activeAdmins = runCatching { dpm.activeAdmins?.size ?: 0 }.getOrDefault(0)
                appendLine("Active Admins Count: $activeAdmins")
            }
            if (shzOut != null) {
                appendLine("--- dumpsys device_policy ---")
                append(shzOut)
            }
        }
        return Triple(true, if (shzOut != null) "Shizuku+API" else "Android API", out.trim())
    }

    private fun buildAppsOutput(context: Context): Triple<Boolean, String, String> {
        val shz = ShizukuManager.runSafeDiagnostic(context, "apps")
        val shzOut = shz.getOrNull()
        if (!shzOut.isNullOrBlank() && !shzOut.startsWith("ERROR:")) {
            return Triple(true, "Shizuku", shzOut)
        }
        val pkgs = runCatching {
            context.packageManager.getInstalledApplications(0)
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                .map { it.packageName }
                .sorted()
        }.getOrDefault(emptyList())
        val shown = pkgs.take(60)
        val out = buildString {
            appendLine("User apps (${pkgs.size} total, showing ${shown.size}):")
            shown.forEach { appendLine("- $it") }
        }
        return Triple(true, "Android API", out.trim())
    }

    private fun buildTopActivityOutput(context: Context): Triple<Boolean, String, String> {
        val shz = ShizukuManager.runSafeDiagnostic(context, "top_activity")
        return shz.fold(
            onSuccess = { out ->
                if (out.startsWith("ERROR:")) Triple(false, "Shizuku", out)
                else Triple(true, "Shizuku", out)
            },
            onFailure = {
                Triple(false, "Shizuku", "Top activity inspection requires active Shizuku service.")
            }
        )
    }

    private fun openSettingsTarget(context: Context, target: String): Triple<Boolean, String, String> {
        val intent = when (target) {
            "settings", "" -> Intent(Settings.ACTION_SETTINGS)
            "security" -> Intent(Settings.ACTION_SECURITY_SETTINGS)
            "wireless", "debug", "adb" -> NotificationHelper.buildWirelessDebuggingIntent(context)
            "shizuku" -> {
                ShizukuManager.openShizukuApp(context)
                return Triple(true, "Android API", "Opened Shizuku app.")
            }
            else -> return Triple(false, "Validator", "Usage: open settings | security | wireless | shizuku")
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ok = runCatching { context.startActivity(intent) }.isSuccess
        return if (ok) Triple(true, "Android API", "Opened '$target' settings.")
        else Triple(false, "Android API", "Could not open '$target' settings.")
    }

    private fun readBatteryPercent(context: Context): Int? = runCatching {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (pct in 0..100) pct else null
    }.getOrNull()
}
