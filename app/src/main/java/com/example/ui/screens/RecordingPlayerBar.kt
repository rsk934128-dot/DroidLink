package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.model.CallRecordingEntity
import java.io.File
import java.util.Locale
import kotlin.math.abs

object RecordingShareHelper {
    fun shareRecording(
        context: Context,
        recording: CallRecordingEntity,
        lanOrTailscaleBaseUrl: String? = null
    ) {
        val file = File(recording.filePath)
        if (file.exists() && file.canRead()) {
            val authority = "${context.packageName}.fileprovider"
            val shared = runCatching {
                val uri = FileProvider.getUriForFile(context, authority, file)
                val mime = when (file.extension.lowercase(Locale.US)) {
                    "m4a", "aac", "mp4" -> "audio/mp4"
                    "mp3" -> "audio/mpeg"
                    "wav" -> "audio/wav"
                    "ogg", "opus" -> "audio/ogg"
                    "3gp" -> "audio/3gpp"
                    else -> "audio/*"
                }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, recording.title)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val chooser = Intent.createChooser(intent, "Share recording").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            }.isSuccess
            if (shared) return
        }

        // Fallback: share/copy direct Tailscale/LAN download URL if portal is live
        val base = lanOrTailscaleBaseUrl?.trimEnd('/').orEmpty()
        if (base.isNotBlank()) {
            val url = "$base/api/recordings/file?id=${recording.id}"
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Recording Link", url))
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, recording.title)
                putExtra(Intent.EXTRA_TEXT, "DroidLink recording: $url")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(Intent.createChooser(sendIntent, "Share recording link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            Toast.makeText(context, "Copied LAN/Tailscale recording link", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Recording file not found on device.", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun WaveformPlayerBar(
    recordingId: Long,
    positionMs: Long,
    durationMs: Long,
    playbackSpeed: Float,
    onSeekFraction: (Float) -> Unit,
    onChangeSpeed: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    val progress = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val bars = remember(recordingId) {
        val seed = abs(recordingId.hashCode())
        List(36) { idx ->
            val wave = ((seed + idx * 37) % 100) / 100f
            0.22f + wave * 0.78f
        }
    }
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.outlineVariant

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("waveform_player_$recordingId")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.GraphicEq,
                        contentDescription = "Playing audio",
                        tint = activeColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = formatElapsedMs(positionMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.SemiBold,
                        color = activeColor
                    )
                }
                Text(
                    text = formatElapsedMs(durationMs),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .pointerInput(recordingId) {
                        detectTapGestures { offset ->
                            if (size.width > 0) {
                                onSeekFraction((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                    .testTag("waveform_seek_canvas_$recordingId")
            ) {
                val count = bars.size
                val slotWidth = size.width / count.toFloat()
                val barWidth = (slotWidth * 0.56f).coerceAtLeast(3f)
                val maxBarH = size.height * 0.9f
                bars.forEachIndexed { idx, amp ->
                    val frac = idx.toFloat() / (count - 1).coerceAtLeast(1)
                    val barH = maxBarH * amp
                    val left = idx * slotWidth + (slotWidth - barWidth) / 2f
                    val top = (size.height - barH) / 2f
                    drawRoundRect(
                        color = if (frac <= progress) activeColor else inactiveColor,
                        topLeft = Offset(left, top),
                        size = Size(barWidth, barH),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { speed ->
                    val label = if (speed == 1.0f) "1x" else "${speed}x"
                    FilterChip(
                        selected = abs(playbackSpeed - speed) < 0.05f,
                        onClick = { onChangeSpeed(speed) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("playback_speed_${label}")
                    )
                }
            }
        }
    }
}

@Composable
fun AutoDeleteRetentionCard(
    retentionDays: Int,
    useBengali: Boolean,
    onSelectRetentionDays: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("recording_retention_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoDelete,
                    contentDescription = "Auto-delete old recordings",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = if (useBengali) {
                        "পুরোনো রেকর্ডিং অটো-ডিলিট (স্টার করা গুলো সুরক্ষিত)"
                    } else {
                        "Auto-delete old recordings (starred kept safe)"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0 to "Off", 7 to "7d", 30 to "30d", 90 to "90d").forEach { (days, lbl) ->
                    FilterChip(
                        selected = retentionDays == days,
                        onClick = { onSelectRetentionDays(days) },
                        label = { Text(lbl) },
                        modifier = Modifier.testTag("retention_days_$days")
                    )
                }
            }
        }
    }
}

private fun formatElapsedMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}
