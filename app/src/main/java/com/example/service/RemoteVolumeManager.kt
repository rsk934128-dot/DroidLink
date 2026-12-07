package com.example.service

import android.content.Context
import android.media.AudioManager
import android.os.Build
import org.json.JSONObject
import kotlin.math.roundToInt

data class VolumeSnapshot(
    val masterPercent: Int,
    val mediaPercent: Int,
    val notificationPercent: Int,
    val mediaRaw: Int,
    val mediaMax: Int,
    val notificationRaw: Int,
    val notificationMax: Int
)

data class VolumeApplyResult(
    val snapshot: VolumeSnapshot,
    val notificationPolicyRestricted: Boolean = false
)

object RemoteVolumeManager {

    fun readSnapshot(context: Context): VolumeSnapshot {
        val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return VolumeSnapshot(50, 50, 50, 0, 15, 0, 7)

        val mediaMin = streamMin(am, AudioManager.STREAM_MUSIC)
        val mediaMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val mediaRaw = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(mediaMin, mediaMax)
        val mediaPct = toPercent(mediaRaw, mediaMin, mediaMax)

        val notifMin = streamMin(am, AudioManager.STREAM_NOTIFICATION)
        val notifMax = am.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION).coerceAtLeast(1)
        val notifRaw = am.getStreamVolume(AudioManager.STREAM_NOTIFICATION).coerceIn(notifMin, notifMax)
        val notifPct = toPercent(notifRaw, notifMin, notifMax)

        val masterPct = ((mediaPct + notifPct) / 2.0).roundToInt().coerceIn(0, 100)
        return VolumeSnapshot(
            masterPercent = masterPct,
            mediaPercent = mediaPct,
            notificationPercent = notifPct,
            mediaRaw = mediaRaw,
            mediaMax = mediaMax,
            notificationRaw = notifRaw,
            notificationMax = notifMax
        )
    }

    fun refreshBusVolume(context: Context): VolumeSnapshot {
        val snap = readSnapshot(context)
        ServiceStateBus.updateVolumeState(
            masterPercent = snap.masterPercent,
            mediaPercent = snap.mediaPercent,
            notificationPercent = snap.notificationPercent
        )
        return snap
    }

    fun applyVolumeCommand(context: Context, payload: JSONObject): VolumeApplyResult {
        val masterArg = if (payload.has("master") && !payload.isNull("master")) {
            payload.optInt("master", -1).takeIf { it in 0..100 }
        } else {
            null
        }
        val mediaArg = if (payload.has("media") && !payload.isNull("media")) {
            payload.optInt("media", -1).takeIf { it in 0..100 }
        } else {
            null
        }
        val notifArg = if (payload.has("notification") && !payload.isNull("notification")) {
            payload.optInt("notification", -1).takeIf { it in 0..100 }
        } else {
            null
        }

        val targetMediaPct = (mediaArg ?: masterArg)?.coerceIn(0, 100)
        val targetNotifPct = (notifArg ?: masterArg)?.coerceIn(0, 100)

        val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        var notifRestricted = false

        if (am != null) {
            if (targetMediaPct != null) {
                val min = streamMin(am, AudioManager.STREAM_MUSIC)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val raw = fromPercent(targetMediaPct, min, max)
                runCatching {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, raw, 0)
                }
            }

            if (targetNotifPct != null) {
                val min = streamMin(am, AudioManager.STREAM_NOTIFICATION)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION).coerceAtLeast(1)
                val raw = fromPercent(targetNotifPct, min, max)
                val notifRes = runCatching {
                    am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, raw, 0)
                }
                if (notifRes.isFailure) {
                    notifRestricted = true
                    if (raw == 0 && max > min) {
                        runCatching {
                            am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, (min + 1).coerceAtMost(max), 0)
                        }
                    }
                }
            }
        }

        val snap = refreshBusVolume(context)
        val eventMsg = if (notifRestricted) {
            "Volume: Media ${snap.mediaPercent}% (Notification muted/locked by Android DND policy)"
        } else {
            "Volume set: Master ${snap.masterPercent}% (Media ${snap.mediaPercent}%, Notif ${snap.notificationPercent}%)"
        }
        ServiceStateBus.setLastWebEvent(eventMsg)
        return VolumeApplyResult(snapshot = snap, notificationPolicyRestricted = notifRestricted)
    }

    private fun streamMin(am: AudioManager, streamType: Int): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { am.getStreamMinVolume(streamType) }.getOrDefault(0).coerceAtLeast(0)
        } else {
            0
        }
    }

    private fun toPercent(value: Int, min: Int, max: Int): Int {
        if (max <= min) return 0
        return (((value - min).toFloat() / (max - min).toFloat()) * 100f).roundToInt().coerceIn(0, 100)
    }

    private fun fromPercent(percent: Int, min: Int, max: Int): Int {
        if (max <= min) return min
        val span = max - min
        val offset = ((percent.coerceIn(0, 100) / 100f) * span).roundToInt().coerceIn(0, span)
        return min + offset
    }
}
