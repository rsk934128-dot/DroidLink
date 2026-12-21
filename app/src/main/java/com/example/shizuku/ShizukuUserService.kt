package com.example.shizuku

import android.os.Build
import android.os.Process
import android.view.KeyEvent
import androidx.annotation.Keep
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Runs inside Shizuku's privileged ADB shell (UID 2000) or root (UID 0) process.
 * All subprocess calls use ProcessBuilder with explicit argument lists (no shell string
 * interpolation) and strict input validation/allowlisting.
 */
@Keep
class ShizukuUserService() : IShizukuShellService.Stub() {

    companion object {
        private val SAFE_PKG_RE = Regex("^[a-zA-Z0-9._]{3,120}$")
        private val SAFE_COMPONENT_RE = Regex("^[a-zA-Z0-9._/]{5,220}$")
        private const val MAX_SCREENSHOT_BYTES = 4 * 1024 * 1024
        private val ALLOWED_KEYCODES = setOf(
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_POWER,
            KeyEvent.KEYCODE_SLEEP,
            KeyEvent.KEYCODE_WAKEUP,
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_NOTIFICATION,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS
        )

        private val RUNTIME_PERMS = listOf(
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.READ_PHONE_STATE",
            "android.permission.READ_PHONE_NUMBERS",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.POST_NOTIFICATIONS"
        )
    }

    override fun destroy() {
        exitProcess(0)
    }

    override fun getUid(): Int = Process.myUid()

    override fun getStatusSummary(): String {
        val uid = Process.myUid()
        val mode = if (uid == 0) "Root" else "ADB Shell"
        return "$mode (UID $uid)"
    }

    override fun applyKeepAliveBoost(packageName: String): String {
        if (!SAFE_PKG_RE.matches(packageName)) {
            return "ERROR: invalid package name"
        }
        val notes = mutableListOf<String>()
        if (runCmd("dumpsys", "deviceidle", "whitelist", "+$packageName").ok) {
            notes += "doze_whitelist"
        }
        if (runCmd("cmd", "appops", "set", packageName, "RUN_IN_BACKGROUND", "allow").ok) {
            notes += "run_in_bg"
        }
        if (runCmd("cmd", "appops", "set", packageName, "RUN_ANY_IN_BACKGROUND", "allow").ok) {
            notes += "run_any_bg"
        }
        if (runCmd("cmd", "appops", "set", packageName, "AUTO_REVOKE_PERMISSIONS_ALLOWED", "ignore").ok) {
            notes += "no_auto_revoke"
        }
        if (runCmd("am", "set-standby-bucket", packageName, "active").ok) {
            notes += "bucket_active"
        }
        return if (notes.isEmpty()) "FAILED" else "OK:${notes.joinToString(",")}"
    }

    override fun applyMaxPerformanceAndPermissions(
        packageName: String,
        accessibilityComponent: String
    ): String {
        if (!SAFE_PKG_RE.matches(packageName)) {
            return "ERROR: invalid package name"
        }
        val granted = mutableListOf<String>()
        for (perm in RUNTIME_PERMS) {
            if (runCmd("pm", "grant", packageName, perm).ok) {
                granted += perm.substringAfterLast('.')
            }
        }
        // Grant appops for smooth background media & screen projection readiness
        val appOps = listOf(
            "SYSTEM_ALERT_WINDOW" to "allow",
            "PROJECT_MEDIA" to "allow",
            "RUN_IN_BACKGROUND" to "allow",
            "RUN_ANY_IN_BACKGROUND" to "allow",
            "AUTO_REVOKE_PERMISSIONS_ALLOWED" to "ignore"
        )
        var opsOk = 0
        for ((op, mode) in appOps) {
            if (runCmd("cmd", "appops", "set", packageName, op, mode).ok) {
                opsOk++
            }
        }
        val dozeOk = runCmd("dumpsys", "deviceidle", "whitelist", "+$packageName").ok
        val bucketOk = runCmd("am", "set-standby-bucket", packageName, "active").ok

        var a11yOk = false
        if (SAFE_COMPONENT_RE.matches(accessibilityComponent) &&
            accessibilityComponent.startsWith("$packageName/")
        ) {
            val existing = runCmd("settings", "get", "secure", "enabled_accessibility_services")
                .stdout
                .trim()
                .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                .orEmpty()
            val items = existing.split(':')
                .map { it.trim() }
                .filter { it.isNotEmpty() && SAFE_COMPONENT_RE.matches(it) }
                .toMutableSet()
            items.add(accessibilityComponent)
            val merged = items.joinToString(":")
            val setSvc = runCmd("settings", "put", "secure", "enabled_accessibility_services", merged).ok
            val enableA11y = runCmd("settings", "put", "secure", "accessibility_enabled", "1").ok
            a11yOk = setSvc && enableA11y
        }

        return buildString {
            append("OK:")
            append("perms=${granted.size}")
            append(",ops=$opsOk")
            append(",doze=${if (dozeOk) 1 else 0}")
            append(",bucket=${if (bucketOk) 1 else 0}")
            append(",a11y=${if (a11yOk) 1 else 0}")
        }
    }

    override fun injectTap(x: Int, y: Int): Boolean {
        val sx = x.coerceIn(0, 10000).toString()
        val sy = y.coerceIn(0, 10000).toString()
        return runCmd("input", "tap", sx, sy, timeoutSec = 2L).ok
    }

    override fun injectSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): Boolean {
        val sx1 = x1.coerceIn(0, 10000).toString()
        val sy1 = y1.coerceIn(0, 10000).toString()
        val sx2 = x2.coerceIn(0, 10000).toString()
        val sy2 = y2.coerceIn(0, 10000).toString()
        val dur = durationMs.coerceIn(50, 5000).toString()
        return runCmd("input", "swipe", sx1, sy1, sx2, sy2, dur, timeoutSec = 6L).ok
    }

    override fun injectKeyEvent(keyCode: Int): Boolean {
        if (keyCode !in ALLOWED_KEYCODES) return false
        return runCmd("input", "keyevent", keyCode.toString(), timeoutSec = 2L).ok
    }

    override fun setScreenPower(wake: Boolean): Boolean {
        val code = if (wake) KeyEvent.KEYCODE_WAKEUP else KeyEvent.KEYCODE_SLEEP
        return runCmd("input", "keyevent", code.toString(), timeoutSec = 2L).ok
    }

    override fun injectText(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 240) return false
        if (trimmed.any { it.code < 0x20 || it.code > 0x7E }) return false
        // Android's `input text` interprets `%s` as a space; strip `%` to prevent format substitution.
        val encoded = trimmed.replace("%", "").replace(" ", "%s")
        if (encoded.isEmpty()) return false
        return runCmd("input", "text", encoded, timeoutSec = 4L).ok
    }

    override fun setScreenBrightness(level: Int): Boolean {
        val clamped = level.coerceIn(5, 255).toString()
        runCmd("settings", "put", "system", "screen_brightness_mode", "0", timeoutSec = 3L)
        return runCmd("settings", "put", "system", "screen_brightness", clamped, timeoutSec = 3L).ok
    }

    override fun launchApp(packageName: String): Boolean {
        val pkg = packageName.trim()
        if (!SAFE_PKG_RE.matches(pkg)) return false
        return runCmd(
            "monkey",
            "-p",
            pkg,
            "-c",
            "android.intent.category.LAUNCHER",
            "1",
            timeoutSec = 5L
        ).ok
    }

    override fun captureScreenshotPng(): ByteArray? {
        return runCatching {
            val proc = ProcessBuilder("screencap", "-p").start()
            val out = ByteArrayOutputStream(256 * 1024)
            val buf = ByteArray(16 * 1024)
            var total = 0
            val stream = proc.inputStream
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_SCREENSHOT_BYTES) {
                    destroyCompat(proc)
                    return null
                }
                out.write(buf, 0, n)
            }
            val finished = waitForCompat(proc, 4L)
            if (!finished) {
                destroyCompat(proc)
                return null
            }
            if (proc.exitValue() == 0 && out.size() > 64) out.toByteArray() else null
        }.getOrNull()
    }

    override fun runSafeDiagnostic(commandKey: String, argument: String): String {
        val key = commandKey.trim().lowercase()
        val cap = 3600
        return when (key) {
            "battery" -> {
                val res = runCmd("dumpsys", "battery", timeoutSec = 4L)
                if (res.ok) res.stdout.trim().take(cap) else "ERROR: dumpsys battery failed"
            }
            "device_props" -> {
                val model = runCmd("getprop", "ro.product.model", timeoutSec = 2L).stdout.trim()
                val release = runCmd("getprop", "ro.build.version.release", timeoutSec = 2L).stdout.trim()
                val patch = runCmd("getprop", "ro.build.version.security_patch", timeoutSec = 2L).stdout.trim()
                val abi = runCmd("getprop", "ro.product.cpu.abi", timeoutSec = 2L).stdout.trim()
                val up = runCmd("uptime", timeoutSec = 2L).stdout.trim()
                buildString {
                    appendLine("Model: ${model.ifBlank { "unknown" }}")
                    appendLine("Android: ${release.ifBlank { "unknown" }} (Patch: ${patch.ifBlank { "unknown" }})")
                    appendLine("ABI: ${abi.ifBlank { "unknown" }}")
                    if (up.isNotBlank()) append("Uptime: $up")
                }.trim().take(cap)
            }
            "dpm" -> {
                val res = runCmd("dumpsys", "device_policy", timeoutSec = 4L)
                if (!res.ok) {
                    "ERROR: dumpsys device_policy failed"
                } else {
                    res.stdout.lineSequence()
                        .map { it.trimEnd() }
                        .filter { it.isNotBlank() }
                        .take(36)
                        .joinToString("\n")
                        .take(cap)
                }
            }
            "apps" -> {
                val res = runCmd("pm", "list", "packages", "-3", timeoutSec = 5L)
                if (!res.ok) {
                    "ERROR: pm list packages failed"
                } else {
                    val pkgs = res.stdout.lineSequence()
                        .map { it.removePrefix("package:").trim() }
                        .filter { it.isNotEmpty() && SAFE_PKG_RE.matches(it) }
                        .sorted()
                        .toList()
                    val shown = pkgs.take(60)
                    buildString {
                        appendLine("User apps (${pkgs.size} total, showing ${shown.size}):")
                        shown.forEach { appendLine("- $it") }
                    }.trim().take(cap)
                }
            }
            "network" -> {
                val res = runCmd("ip", "-brief", "addr", timeoutSec = 3L)
                if (res.ok && res.stdout.isNotBlank()) {
                    res.stdout.trim().take(cap)
                } else {
                    val fallback = runCmd("ip", "addr", timeoutSec = 3L)
                    if (fallback.ok) fallback.stdout.trim().take(cap) else "ERROR: ip addr failed"
                }
            }
            "top_activity" -> {
                val res = runCmd("dumpsys", "activity", "top", timeoutSec = 4L)
                if (!res.ok) {
                    "ERROR: dumpsys activity top failed"
                } else {
                    val lines = res.stdout.lineSequence()
                        .filter { it.contains("ACTIVITY ") || it.contains("TASK ") }
                        .take(12)
                        .map { it.trim() }
                        .toList()
                    if (lines.isEmpty()) "No top activity reported." else lines.joinToString("\n").take(cap)
                }
            }
            else -> "ERROR: disallowed command key '$key'"
        }
    }

    private data class CmdResult(val ok: Boolean, val stdout: String)

    private fun runCmd(vararg args: String, timeoutSec: Long = 5L): CmdResult {
        return runCatching {
            val proc = ProcessBuilder(*args)
                .redirectErrorStream(true)
                .start()
            val stdout = proc.inputStream.bufferedReader().use { it.readText() }
            val finished = waitForCompat(proc, timeoutSec)
            if (!finished) {
                destroyCompat(proc)
                return CmdResult(false, "")
            }
            CmdResult(proc.exitValue() == 0, stdout)
        }.getOrDefault(CmdResult(false, ""))
    }

    private fun waitForCompat(proc: java.lang.Process, timeoutSec: Long): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            proc.waitFor(timeoutSec, TimeUnit.SECONDS)
        } else {
            val deadlineMs = System.currentTimeMillis() + (timeoutSec * 1000L)
            while (System.currentTimeMillis() < deadlineMs) {
                try {
                    proc.exitValue()
                    return true
                } catch (_: IllegalThreadStateException) {
                    Thread.sleep(50L)
                }
            }
            false
        }
    }

    private fun destroyCompat(proc: java.lang.Process) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            proc.destroyForcibly()
        } else {
            proc.destroy()
        }
    }
}
