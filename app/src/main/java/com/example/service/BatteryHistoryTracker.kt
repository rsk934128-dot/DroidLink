package com.example.service

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class BatteryHistorySample(
    val ts: Long,
    val pct: Int,
    val charging: Boolean
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("ts", ts)
        put("pct", pct)
        put("charging", charging)
    }
}

object BatteryHistoryTracker {
    const val WINDOW_MS: Long = 24L * 60L * 60L * 1000L
    const val STEADY_SAMPLE_INTERVAL_MS: Long = 5L * 60L * 1000L
    const val JITTER_MERGE_WINDOW_MS: Long = 5_000L
    const val MAX_SAMPLES: Int = 360
    private const val FILE_NAME = "battery_history_24h.json"

    private val lock = Any()
    private var loadedDirPath: String = ""
    private var samples: MutableList<BatteryHistorySample> = mutableListOf()

    fun readCurrentBattery(context: Context): Pair<Int, Boolean> {
        val statusIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = statusIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = statusIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = statusIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }

    fun readAndRecordCurrentBattery(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<Int, Boolean> {
        val (pct, charging) = readCurrentBattery(context)
        recordSample(context, pct, charging, nowMs)
        return pct to charging
    }

    fun recordSample(
        context: Context,
        percent: Int,
        charging: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): List<BatteryHistorySample> {
        val clampedPct = percent.coerceIn(0, 100)
        synchronized(lock) {
            ensureLoadedLocked(context, nowMs)
            val cutoff = nowMs - WINDOW_MS
            samples.removeAll { it.ts < cutoff || it.ts > nowMs + 60_000L }

            val last = samples.lastOrNull()
            var changed = false

            when {
                last == null -> {
                    samples.add(BatteryHistorySample(nowMs, clampedPct, charging))
                    changed = true
                }
                last.charging != charging -> {
                    samples.add(BatteryHistorySample(nowMs, clampedPct, charging))
                    changed = true
                }
                last.pct != clampedPct -> {
                    if (nowMs >= last.ts && nowMs - last.ts < JITTER_MERGE_WINDOW_MS) {
                        samples[samples.lastIndex] = BatteryHistorySample(nowMs, clampedPct, charging)
                    } else {
                        samples.add(BatteryHistorySample(nowMs, clampedPct, charging))
                    }
                    changed = true
                }
                nowMs - last.ts >= STEADY_SAMPLE_INTERVAL_MS -> {
                    samples.add(BatteryHistorySample(nowMs, clampedPct, charging))
                    changed = true
                }
            }

            if (samples.size > MAX_SAMPLES) {
                val excess = samples.size - MAX_SAMPLES
                repeat(excess) {
                    if (samples.isNotEmpty()) samples.removeAt(0)
                }
                changed = true
            }

            if (changed) {
                persistLocked(context)
            }
            return samples.toList()
        }
    }

    fun getHistory(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): List<BatteryHistorySample> {
        synchronized(lock) {
            ensureLoadedLocked(context, nowMs)
            val cutoff = nowMs - WINDOW_MS
            val pruned = samples.removeAll { it.ts < cutoff || it.ts > nowMs + 60_000L }
            if (pruned) {
                persistLocked(context)
            }
            return samples.toList()
        }
    }

    fun toJsonArray(
        context: Context,
        maxPoints: Int = 288,
        nowMs: Long = System.currentTimeMillis()
    ): JSONArray {
        val list = getHistory(context, nowMs)
        val slice = if (list.size > maxPoints) list.takeLast(maxPoints) else list
        return JSONArray().apply {
            slice.forEach { put(it.toJson()) }
        }
    }

    fun clearHistory(context: Context) {
        synchronized(lock) {
            samples.clear()
            loadedDirPath = context.filesDir.absolutePath
            runCatching { File(context.filesDir, FILE_NAME).delete() }
        }
    }

    private fun ensureLoadedLocked(context: Context, nowMs: Long) {
        val dirPath = context.filesDir.absolutePath
        if (loadedDirPath == dirPath) return
        loadedDirPath = dirPath
        samples.clear()

        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return

        runCatching {
            val raw = file.readText()
            if (raw.isBlank()) return@runCatching
            val arr = JSONArray(raw)
            val cutoff = nowMs - WINDOW_MS
            val parsed = ArrayList<BatteryHistorySample>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val ts = obj.optLong("ts", 0L)
                if (ts < cutoff || ts > nowMs + 60_000L) continue
                val pct = obj.optInt("pct", -1)
                if (pct !in 0..100) continue
                val chg = obj.optBoolean("charging", false)
                parsed.add(BatteryHistorySample(ts, pct, chg))
            }
            parsed.sortBy { it.ts }
            if (parsed.size > MAX_SAMPLES) {
                samples.addAll(parsed.takeLast(MAX_SAMPLES))
            } else {
                samples.addAll(parsed)
            }
        }
    }

    private fun persistLocked(context: Context) {
        runCatching {
            val dir = context.filesDir
            if (!dir.exists()) dir.mkdirs()
            val arr = JSONArray()
            samples.forEach { arr.put(it.toJson()) }
            val target = File(dir, FILE_NAME)
            val tmp = File(dir, "$FILE_NAME.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(target)) {
                target.writeText(arr.toString())
                tmp.delete()
            }
        }
    }
}
