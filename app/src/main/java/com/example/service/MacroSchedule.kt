package com.example.service

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class MacroSchedule(
    val id: String,
    val macroId: String,
    val macroName: String,
    val mode: String, // "daily" or "interval"
    val dailyTime: String = "09:00", // HH:mm local time
    val intervalMinutes: Int = 60,
    val enabled: Boolean = true,
    val lastRunAt: Long = 0L,
    val lastRunStatus: String = "", // "", "OK", "ERR", "SKIP"
    val updatedAt: Long = System.currentTimeMillis()
)

object MacroScheduleStore {
    const val MAX_SCHEDULES = 15
    const val MIN_INTERVAL_MIN = 15
    const val MAX_INTERVAL_MIN = 1440
    const val DAILY_GRACE_MINUTES = 10
    val INTERVAL_PRESETS = listOf(15, 30, 60, 180, 360, 720, 1440)
    private val DAILY_TIME_RE = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$")

    fun isValidDailyTime(hhmm: String): Boolean = DAILY_TIME_RE.matches(hhmm.trim())

    fun sanitizeSchedule(
        id: String?,
        macroId: String,
        macroName: String,
        mode: String,
        dailyTime: String = "09:00",
        intervalMinutes: Int = 60,
        enabled: Boolean = true,
        lastRunAt: Long = 0L,
        lastRunStatus: String = "",
        updatedAt: Long = System.currentTimeMillis()
    ): MacroSchedule? {
        val cleanMacroId = macroId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "").take(36)
        if (cleanMacroId.isEmpty()) return null
        val cleanName = macroName.trim().replace(Regex("\\s+"), " ").take(AdminMacroStore.MAX_NAME_LEN)
            .ifBlank { "Macro" }
        val cleanMode = if (mode.trim().lowercase(Locale.US) == "interval") "interval" else "daily"
        val cleanDaily = dailyTime.trim().let { if (isValidDailyTime(it)) it else "09:00" }
        val cleanInterval = intervalMinutes.coerceIn(MIN_INTERVAL_MIN, MAX_INTERVAL_MIN)
        val cleanId = id?.trim()
            ?.replace(Regex("[^a-zA-Z0-9_-]"), "")
            ?.take(36)
            ?.takeIf { it.isNotEmpty() }
            ?: "sch_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val cleanStatus = when (lastRunStatus.trim().uppercase(Locale.US)) {
            "OK", "ERR", "SKIP" -> lastRunStatus.trim().uppercase(Locale.US)
            else -> ""
        }
        return MacroSchedule(
            id = cleanId,
            macroId = cleanMacroId,
            macroName = cleanName,
            mode = cleanMode,
            dailyTime = cleanDaily,
            intervalMinutes = cleanInterval,
            enabled = enabled,
            lastRunAt = lastRunAt.coerceAtLeast(0L),
            lastRunStatus = cleanStatus,
            updatedAt = if (updatedAt > 0L) updatedAt else System.currentTimeMillis()
        )
    }

    fun parseFromJson(rawJson: String?): List<MacroSchedule> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            val out = mutableListOf<MacroSchedule>()
            for (i in 0 until arr.length()) {
                if (out.size >= MAX_SCHEDULES) break
                val obj = arr.optJSONObject(i) ?: continue
                sanitizeSchedule(
                    id = obj.optString("id"),
                    macroId = obj.optString("macroId"),
                    macroName = obj.optString("macroName"),
                    mode = obj.optString("mode", "daily"),
                    dailyTime = obj.optString("dailyTime", "09:00"),
                    intervalMinutes = obj.optInt("intervalMinutes", 60),
                    enabled = obj.optBoolean("enabled", true),
                    lastRunAt = obj.optLong("lastRunAt", 0L),
                    lastRunStatus = obj.optString("lastRunStatus", ""),
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                )?.let { out.add(it) }
            }
            out
        }.getOrDefault(emptyList())
    }

    fun toJsonArray(items: List<MacroSchedule>): JSONArray {
        val arr = JSONArray()
        items.take(MAX_SCHEDULES).forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("macroId", s.macroId)
                    put("macroName", s.macroName)
                    put("mode", s.mode)
                    put("dailyTime", s.dailyTime)
                    put("intervalMinutes", s.intervalMinutes)
                    put("enabled", s.enabled)
                    put("lastRunAt", s.lastRunAt)
                    put("lastRunStatus", s.lastRunStatus)
                    put("updatedAt", s.updatedAt)
                }
            )
        }
        return arr
    }

    fun toJsonString(items: List<MacroSchedule>): String = toJsonArray(items).toString()

    fun upsert(existing: List<MacroSchedule>, incoming: MacroSchedule): List<MacroSchedule> {
        val filtered = existing.filterNot { it.id == incoming.id }
        return (listOf(incoming) + filtered).take(MAX_SCHEDULES)
    }

    fun remove(existing: List<MacroSchedule>, id: String): List<MacroSchedule> =
        existing.filterNot { it.id == id }

    fun toggleEnabled(existing: List<MacroSchedule>, id: String, enabled: Boolean, nowMs: Long = System.currentTimeMillis()): List<MacroSchedule> =
        existing.map {
            if (it.id == id) it.copy(
                enabled = enabled,
                lastRunAt = if (enabled && it.mode == "interval") nowMs else it.lastRunAt,
                updatedAt = nowMs
            ) else it
        }

    fun markRunResult(
        existing: List<MacroSchedule>,
        id: String,
        status: String,
        ranAtMs: Long = System.currentTimeMillis()
    ): List<MacroSchedule> = existing.map {
        if (it.id == id) it.copy(
            lastRunAt = ranAtMs,
            lastRunStatus = status,
            updatedAt = ranAtMs
        ) else it
    }

    fun isDueNow(
        schedule: MacroSchedule,
        nowMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        if (!schedule.enabled) return false
        if (schedule.mode == "interval") {
            val intervalMs = schedule.intervalMinutes.coerceIn(MIN_INTERVAL_MIN, MAX_INTERVAL_MIN) * 60_000L
            return schedule.lastRunAt <= 0L || (nowMs - schedule.lastRunAt) >= intervalMs
        }
        // Daily schedule in local timezone with grace window
        if (!isValidDailyTime(schedule.dailyTime)) return false
        val parts = schedule.dailyTime.split(":")
        val targetMin = parts[0].toInt() * 60 + parts[1].toInt()

        val nowCal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
        val nowMin = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
        if (nowMin < targetMin || nowMin > targetMin + DAILY_GRACE_MINUTES) return false

        if (schedule.lastRunAt > 0L) {
            val lastCal = Calendar.getInstance(timeZone).apply { timeInMillis = schedule.lastRunAt }
            val sameDay = lastCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
                lastCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
            if (sameDay) return false
        }
        return true
    }

    fun formatScheduleLabel(schedule: MacroSchedule, useBengali: Boolean): String {
        return if (schedule.mode == "interval") {
            val mins = schedule.intervalMinutes
            when {
                mins % 60 == 0 && mins >= 60 -> {
                    val hrs = mins / 60
                    if (useBengali) "প্রতি $hrs ঘন্টা পর" else "Every ${hrs}h"
                }
                else -> if (useBengali) "প্রতি $mins মিনিট পর" else "Every ${mins}m"
            }
        } else {
            if (useBengali) "প্রতিদিন ${schedule.dailyTime}" else "Daily at ${schedule.dailyTime}"
        }
    }

    fun formatLastRunLabel(schedule: MacroSchedule, useBengali: Boolean): String {
        if (schedule.lastRunAt <= 0L) {
            return if (useBengali) "এখনও চলেনি" else "Not run yet"
        }
        val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.US)
        val ts = fmt.format(Date(schedule.lastRunAt))
        val st = schedule.lastRunStatus.ifBlank { "RUN" }
        return if (useBengali) "শেষ: $ts ($st)" else "Last: $ts ($st)"
    }
}
