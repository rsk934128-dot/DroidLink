package com.example.data.remote

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import com.example.data.repository.DroidLinkRepository
import com.example.service.AdminCommandRunner
import com.example.service.AdminMacroStore
import com.example.service.AntiTheftSirenManager
import com.example.service.EmiLockManager
import com.example.service.RemoteVolumeManager
import com.example.service.ServiceStateBus
import com.example.service.StorageFileManager
import com.example.service.WebPortalService
import com.example.shizuku.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Modular Direct Mode Host command handlers for Volume, Brightness, App Launcher,
 * File Browser, Call Recordings, Macros, and EMI Kiosk Lock.
 * Output strings stay compact (<= 1450 chars) to satisfy Firestore rule size limits.
 */
internal object DirectHostToolHandlers {

    private val SAFE_PKG_RE = Regex("^[a-zA-Z0-9._]{3,120}$")

    suspend fun handleToolCommand(
        type: String,
        commandText: String,
        appCtx: Context,
        repository: DroidLinkRepository,
        scope: CoroutineScope
    ): Pair<Boolean, String>? {
        return when (type.lowercase()) {
            "get_volume" -> {
                val snap = RemoteVolumeManager.refreshBusVolume(appCtx)
                true to JSONObject()
                    .put("master", snap.masterPercent)
                    .put("media", snap.mediaPercent)
                    .put("notification", snap.notificationPercent)
                    .toString()
            }
            "set_volume" -> {
                val parts = commandText.split("=").map { it.trim() }
                val payload = if (parts.size == 2) {
                    val key = parts[0].lowercase()
                    val value = parts[1].toIntOrNull()?.coerceIn(0, 100) ?: 50
                    JSONObject().put(if (key in setOf("media", "notification", "master")) key else "master", value)
                } else {
                    val value = commandText.toIntOrNull()?.coerceIn(0, 100) ?: 50
                    JSONObject().put("master", value)
                }
                val res = RemoteVolumeManager.applyVolumeCommand(appCtx, payload)
                true to JSONObject()
                    .put("master", res.snapshot.masterPercent)
                    .put("media", res.snapshot.mediaPercent)
                    .put("notification", res.snapshot.notificationPercent)
                    .put("dndBlocked", res.notificationPolicyRestricted)
                    .toString()
            }
            "set_brightness" -> {
                val pct = commandText.trim().toIntOrNull()?.coerceIn(5, 100)
                    ?: return false to "Brightness must be 5..100"
                val shizukuOk = ShizukuManager.setScreenBrightnessPercent(appCtx, pct)
                val sysOk = if (!shizukuOk && Settings.System.canWrite(appCtx)) {
                    runCatching {
                        Settings.System.putInt(
                            appCtx.contentResolver,
                            Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                        )
                        val level = (5 + ((pct / 100f) * 250f)).toInt().coerceIn(5, 255)
                        Settings.System.putInt(
                            appCtx.contentResolver,
                            Settings.System.SCREEN_BRIGHTNESS,
                            level
                        )
                    }.getOrDefault(false)
                } else {
                    false
                }
                val ok = shizukuOk || sysOk
                ok to if (ok) "Brightness set to $pct%" else "Enable Shizuku or Modify System Settings on Host phone."
            }
            "get_brightness" -> {
                val raw = runCatching {
                    Settings.System.getInt(appCtx.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
                }.getOrDefault(160)
                val pct = (((raw - 5).coerceAtLeast(0) / 250f) * 100f).toInt().coerceIn(5, 100)
                true to JSONObject().put("brightness", pct).toString()
            }
            "get_clipboard" -> {
                val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    runCatching {
                        val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        val clip = cm?.primaryClip
                        if (clip != null && clip.itemCount > 0) {
                            clip.getItemAt(0).coerceToText(appCtx)?.toString().orEmpty()
                        } else ""
                    }.getOrDefault("")
                }
                true to JSONObject().put("text", text.take(1200)).toString()
            }
            "set_clipboard", "type_text" -> {
                val payloadText = commandText.take(1200)
                if (payloadText.isEmpty()) {
                    false to "Clipboard text is empty."
                } else {
                    val copied = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        runCatching {
                            val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                ?: return@runCatching false
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("DroidLink Sync", payloadText))
                            true
                        }.getOrDefault(false)
                    }
                    if (type.equals("type_text", ignoreCase = true) && copied) {
                        val pasted = com.example.service.RemoteControlAccessibilityService.instance
                            ?.performGlobalNav("PASTE") == true
                        true to if (pasted) "Pasted ${payloadText.length} chars on Host."
                        else "Copied ${payloadText.length} chars to Host clipboard (focus a text box to paste)."
                    } else {
                        copied to if (copied) "Synced ${payloadText.length} chars to Host clipboard."
                        else "Failed to update Host clipboard."
                    }
                }
            }
            "list_apps" -> {
                val pm = appCtx.packageManager
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val resolved = runCatching {
                    pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                }.getOrDefault(emptyList())
                val arr = JSONArray()
                val seen = HashSet<String>()
                for (ri in resolved.sortedBy { it.loadLabel(pm).toString().lowercase() }) {
                    val pkg = ri.activityInfo?.packageName ?: continue
                    if (!seen.add(pkg) || pkg == appCtx.packageName) continue
                    val label = ri.loadLabel(pm).toString().trim().take(28)
                    val entry = JSONObject().put("l", label).put("p", pkg)
                    if (arr.toString().length + entry.toString().length > 1320) break
                    arr.put(entry)
                }
                true to JSONObject().put("apps", arr).toString()
            }
            "launch_app" -> {
                val pkg = commandText.trim()
                if (!SAFE_PKG_RE.matches(pkg)) return false to "Invalid package name."
                val shizukuOk = ShizukuManager.launchApp(appCtx, pkg)
                val directOk = if (!shizukuOk) {
                    runCatching {
                        val launch = appCtx.packageManager.getLaunchIntentForPackage(pkg) ?: return@runCatching false
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        appCtx.startActivity(launch)
                        true
                    }.getOrDefault(false)
                } else {
                    false
                }
                val ok = shizukuOk || directOk
                ok to if (ok) "Launched $pkg" else "Could not launch $pkg on Host."
            }
            "files_roots" -> {
                val json = StorageFileManager.getRootsJson(appCtx)
                val compactRoots = JSONArray()
                val raw = json.optJSONArray("roots") ?: JSONArray()
                for (i in 0 until raw.length()) {
                    val r = raw.optJSONObject(i) ?: continue
                    val item = JSONObject()
                        .put("t", r.optString("treeUri"))
                        .put("d", r.optString("docId"))
                        .put("n", r.optString("name").take(36))
                        .put("w", r.optBoolean("writable", false))
                    if (compactRoots.toString().length + item.toString().length > 1320) break
                    compactRoots.put(item)
                }
                true to JSONObject().put("roots", compactRoots).toString()
            }
            "files_list" -> {
                val parts = commandText.split("|", limit = 2)
                val treeUri = parts.getOrNull(0).orEmpty().trim()
                val docId = parts.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
                if (treeUri.isBlank()) return false to "Missing folder URI."
                runCatching {
                    val json = StorageFileManager.listChildren(appCtx, treeUri, docId)
                    val items = json.optJSONArray("items") ?: JSONArray()
                    val compact = JSONArray()
                    for (i in 0 until items.length()) {
                        val it = items.optJSONObject(i) ?: continue
                        val row = JSONObject()
                            .put("d", it.optString("docId"))
                            .put("n", it.optString("name").take(40))
                            .put("m", it.optString("mimeType").take(32))
                            .put("dir", it.optBoolean("isDir", false))
                            .put("s", it.optLong("sizeBytes", 0L))
                        if (compact.toString().length + row.toString().length > 1320) break
                        compact.put(row)
                    }
                    true to JSONObject().put("items", compact).toString()
                }.getOrElse { err ->
                    false to (err.localizedMessage ?: "Folder read failed")
                }
            }
            "recordings_list" -> {
                val list = runCatching { repository.recordingsFlow.first() }.getOrDefault(emptyList())
                val arr = JSONArray()
                for (r in list.take(15)) {
                    val item = JSONObject()
                        .put("id", r.id)
                        .put("t", r.title.take(32))
                        .put("m", r.callMode)
                        .put("dur", r.durationMs)
                        .put("s", r.fileSizeBytes)
                    if (arr.toString().length + item.toString().length > 1320) break
                    arr.put(item)
                }
                true to JSONObject().put("recordings", arr).toString()
            }
            "macros_list" -> {
                val settings = repository.getSettings()
                val macros = AdminMacroStore.parseFromJson(settings.adminMacrosJson)
                val arr = JSONArray()
                for (m in macros.take(12)) {
                    val item = JSONObject()
                        .put("id", m.id)
                        .put("n", m.name.take(28))
                        .put("c", JSONArray(m.commands.take(4)))
                    if (arr.toString().length + item.toString().length > 1320) break
                    arr.put(item)
                }
                true to JSONObject().put("macros", arr).toString()
            }
            "run_macro" -> {
                val macroId = commandText.trim()
                val settings = repository.getSettings()
                val macro = AdminMacroStore.parseFromJson(settings.adminMacrosJson)
                    .firstOrNull { it.id == macroId || it.name.equals(macroId, ignoreCase = true) }
                    ?: return false to "Macro not found."
                val results = mutableListOf<String>()
                var allOk = true
                for (cmd in macro.commands) {
                    val res = AdminCommandRunner.execute(
                        context = appCtx,
                        rawCommand = cmd,
                        origin = "DirectMacro:${macro.name}",
                        onSyncNow = { scope.launch { repository.syncAllPending() } },
                        onRestartHost = { WebPortalService.start(appCtx) },
                        onSirenControl = { start ->
                            if (start) AntiTheftSirenManager.startSiren(appCtx, reason = "DirectMacro", durationSec = 120)
                            else AntiTheftSirenManager.stopSiren(appCtx, reason = "DirectMacro")
                        }
                    )
                    if (!res.ok) allOk = false
                    results.add("${if (res.ok) "✓" else "✗"} $cmd: ${res.output.take(120)}")
                }
                allOk to results.joinToString("\n").take(1400)
            }
            "emi_status" -> {
                val st = ServiceStateBus.state.value
                true to JSONObject()
                    .put("enabled", st.emiEnabled)
                    .put("locked", st.isEmiLocked)
                    .put("status", st.emiStatus)
                    .put("customerName", st.emiCustomerName.take(40))
                    .put("dueDate", st.emiDueDate.take(20))
                    .put("dueAmount", st.emiDueAmount.take(24))
                    .toString()
            }
            "emi_lock" -> {
                runCatching {
                    EmiLockManager.triggerManualKioskLock(appCtx)
                    true to "EMI Kiosk Lock activated."
                }.getOrElse { err ->
                    false to (err.localizedMessage ?: "EMI lock failed")
                }
            }
            "emi_unlock", "emi_paid" -> {
                runCatching {
                    EmiLockManager.markPaidAndUnlock(appCtx)
                    true to "EMI unlocked & marked paid."
                }.getOrElse { err ->
                    false to (err.localizedMessage ?: "EMI unlock failed")
                }
            }
            else -> null
        }
    }
}
