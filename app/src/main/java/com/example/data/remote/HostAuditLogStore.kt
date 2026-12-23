package com.example.data.remote

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class HostAuditEntry(
    val id: String,
    val timestampMs: Long,
    val senderUid: String,
    val senderEmail: String,
    val commandType: String,
    val outcome: String, // "OK" | "BLOCKED" | "ERROR"
    val detail: String,
    val isOwner: Boolean
)

/**
 * Lightweight host-local audit log storing the last 100 remote actions.
 * Backed by SharedPreferences so logs survive process restarts without touching Room/Firestore schemas.
 */
object HostAuditLogStore {
    private const val PREFS_NAME = "droidlink_host_audit_log"
    private const val KEY_ENTRIES = "entries_json"
    private const val MAX_ENTRIES = 100

    private val lock = Any()
    private val _entries = MutableStateFlow<List<HostAuditEntry>>(emptyList())
    val entries: StateFlow<List<HostAuditEntry>> = _entries.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_ENTRIES, null)
            val parsed = parseEntries(raw)
            _entries.value = parsed
            loaded = true
        }
    }

    fun record(
        context: Context,
        senderUid: String,
        senderEmail: String?,
        commandType: String,
        outcome: String,
        detail: String,
        isOwner: Boolean
    ) {
        ensureLoaded(context)
        val entry = HostAuditEntry(
            id = "${System.currentTimeMillis()}_${commandType.hashCode()}",
            timestampMs = System.currentTimeMillis(),
            senderUid = senderUid.take(40),
            senderEmail = senderEmail?.trim().orEmpty().take(120),
            commandType = commandType.trim().take(64),
            outcome = outcome.uppercase(Locale.US),
            detail = detail.trim().take(240),
            isOwner = isOwner
        )
        synchronized(lock) {
            val updated = (listOf(entry) + _entries.value).take(MAX_ENTRIES)
            _entries.value = updated
            persist(context, updated)
        }
    }

    fun clear(context: Context) {
        ensureLoaded(context)
        synchronized(lock) {
            _entries.value = emptyList()
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_ENTRIES)
                .apply()
        }
    }

    fun buildTextReport(
        deviceName: String,
        deviceId: String,
        entries: List<HostAuditEntry>,
        alerts: List<DirectAlertRecord> = emptyList(),
        devices: List<DirectDeviceTelemetry> = emptyList(),
        extraSummary: String = ""
    ): String {
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("DroidLink Security & Activity Report")
        sb.appendLine("Generated: ${df.format(Date())}")
        if (deviceName.isNotBlank() || deviceId.isNotBlank()) {
            sb.appendLine("Device: ${deviceName.ifBlank { "Host" }} ($deviceId)")
        }
        if (extraSummary.isNotBlank()) {
            sb.appendLine(extraSummary.trim())
        }
        if (devices.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("== PAIRED FLEET (${devices.size}) ==")
            devices.forEach { d ->
                val stateLabel = if (d.online) "ONLINE" else "OFFLINE"
                val streams = buildList {
                    if (d.screenMonitoring) add("Screen")
                    if (d.cameraStreaming) add("Camera")
                    if (d.micActive) add("Mic")
                    if (d.sirenActive) add("Siren")
                }.joinToString(",").ifBlank { "Idle" }
                sb.appendLine("- ${d.deviceName} [$stateLabel] • Bat ${d.batteryPercent}% • $streams")
            }
        }
        if (alerts.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("== RECENT ALERTS (${alerts.size}) ==")
            alerts.take(30).forEach { a ->
                val ts = if (a.ts > 0L) df.format(Date(a.ts)) else "n/a"
                sb.appendLine("[$ts] [${a.severity.uppercase(Locale.US)}] ${a.title}: ${a.message}")
            }
        }
        sb.appendLine()
        sb.appendLine("== REMOTE ACTION AUDIT LOG (${entries.size}) ==")
        if (entries.isEmpty()) {
            sb.appendLine("(No remote actions recorded yet)")
        } else {
            entries.forEach { e ->
                val actor = when {
                    e.senderEmail.isNotBlank() -> e.senderEmail
                    e.isOwner -> "Owner"
                    e.senderUid.isNotBlank() -> "Paired ${e.senderUid.take(8)}"
                    else -> "Remote"
                }
                sb.appendLine("[${df.format(Date(e.timestampMs))}] [${e.outcome}] ${e.commandType} by $actor — ${e.detail}")
            }
        }
        return sb.toString()
    }

    fun shareTextReport(context: Context, title: String, reportText: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, reportText)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            val chooser = Intent.createChooser(intent, title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    private fun persist(context: Context, list: List<HostAuditEntry>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { e ->
                arr.put(
                    JSONObject().apply {
                        put("id", e.id)
                        put("ts", e.timestampMs)
                        put("uid", e.senderUid)
                        put("email", e.senderEmail)
                        put("cmd", e.commandType)
                        put("out", e.outcome)
                        put("detail", e.detail)
                        put("owner", e.isOwner)
                    }
                )
            }
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ENTRIES, arr.toString())
                .apply()
        }
    }

    private fun parseEntries(raw: String?): List<HostAuditEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        HostAuditEntry(
                            id = obj.optString("id"),
                            timestampMs = obj.optLong("ts"),
                            senderUid = obj.optString("uid"),
                            senderEmail = obj.optString("email"),
                            commandType = obj.optString("cmd"),
                            outcome = obj.optString("out", "OK"),
                            detail = obj.optString("detail"),
                            isOwner = obj.optBoolean("owner", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
