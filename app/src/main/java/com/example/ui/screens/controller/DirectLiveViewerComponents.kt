package com.example.ui.screens.controller

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.remote.DirectLiveFrameRecord
import com.example.ui.DirectPairUiState
import kotlinx.coroutines.delay

internal fun decodeLiveImageBitmap(frameBytes: ByteArray?): ImageBitmap? {
    if (frameBytes == null || frameBytes.isEmpty()) return null
    var sample = 1
    repeat(3) {
        try {
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(frameBytes, 0, frameBytes.size, opts)
                ?: return null
            return bmp.asImageBitmap()
        } catch (_: OutOfMemoryError) {
            sample *= 2
        } catch (_: Throwable) {
            return null
        }
    }
    return null
}

private fun formatFrameAge(ts: Long, nowMs: Long, useBengali: Boolean): String {
    if (ts <= 0L) return ""
    val diffSec = ((nowMs - ts) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 3L -> if (useBengali) "এইমাত্র" else "just now"
        diffSec < 60L -> if (useBengali) "${diffSec} সে. আগে" else "${diffSec}s ago"
        diffSec < 3600L -> {
            val m = diffSec / 60L
            if (useBengali) "${m} মি. আগে" else "${m}m ago"
        }
        else -> {
            val h = diffSec / 3600L
            if (useBengali) "${h} ঘ. আগে" else "${h}h ago"
        }
    }
}

@Composable
internal fun DirectLiveViewportCard(
    isScreen: Boolean,
    frame: DirectLiveFrameRecord?,
    frameBytes: ByteArray?,
    streamActive: Boolean,
    paused: Boolean,
    ecoQuality: Boolean,
    useBengali: Boolean,
    onRefreshSnapshot: () -> Unit,
    onSavePng: (ByteArray) -> Unit,
    onTogglePaused: () -> Unit,
    onToggleEcoQuality: () -> Unit,
    onOpenFullscreen: () -> Unit,
    onTapNormalized: ((Float, Float) -> Unit)? = null,
    onSwipeNormalized: ((Float, Float, Float, Float) -> Unit)? = null,
    lanConnected: Boolean = false,
    streamMode: String = if (ecoQuality) "ECO" else "AUTO",
    connectionTransport: String = if (lanConnected) "LAN" else "CLOUD",
    lastCommandChannel: String = "",
    connectionLatencyMs: Long? = null,
    isReconnecting: Boolean = false,
    onSetStreamMode: ((String) -> Unit)? = null,
    onReconnect: (() -> Unit)? = null,
    statusHint: String? = null,
    onRetryStream: (() -> Unit)? = null
) {
    val bitmap = remember(frameBytes) { decodeLiveImageBitmap(frameBytes) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var waitSeconds by remember(streamActive, paused, bitmap != null) { mutableLongStateOf(0L) }
    LaunchedEffect(frame?.ts) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1500L)
        }
    }
    LaunchedEffect(streamActive, paused, bitmap != null) {
        if (streamActive && !paused && bitmap == null) {
            waitSeconds = 0L
            while (waitSeconds < 60L) {
                delay(1000L)
                waitSeconds++
            }
        } else {
            waitSeconds = 0L
        }
    }
    val waitTimedOut = streamActive && !paused && bitmap == null && waitSeconds >= 7L

    val statusText = when {
        paused -> if (useBengali) "বিরতি" else "PAUSED"
        streamActive && bitmap != null -> if (useBengali) "লাইভ" else "LIVE"
        bitmap != null -> if (useBengali) "স্ন্যাপশট" else "SNAP"
        waitTimedOut -> if (useBengali) "ফ্রেম আসেনি" else "NO FRAME"
        streamActive -> if (useBengali) "লোড হচ্ছে..." else "CONNECTING"
        else -> if (useBengali) "অপেক্ষমান" else "STANDBY"
    }

    val ratio = remember(bitmap, isScreen) {
        if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
            (bitmap.width.toFloat() / bitmap.height.toFloat()).coerceIn(0.42f, 1.85f)
        } else {
            if (isScreen) 9f / 16f else 4f / 3f
        }
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (streamActive && !paused) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Top Status Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = when {
                            paused -> MaterialTheme.colorScheme.secondaryContainer
                            streamActive && bitmap != null -> MaterialTheme.colorScheme.primary
                            bitmap != null -> MaterialTheme.colorScheme.tertiaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                paused -> MaterialTheme.colorScheme.onSecondaryContainer
                                streamActive && bitmap != null -> MaterialTheme.colorScheme.onPrimary
                                bitmap != null -> MaterialTheme.colorScheme.onTertiaryContainer
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    if (!isScreen && !frame?.lens.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = frame?.lens?.uppercase().orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = streamMode,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    val transportLabel = when (connectionTransport) {
                        "TAILSCALE" -> "TAILSCALE P2P"
                        "LAN" -> "LAN P2P"
                        else -> if (lanConnected) "LAN P2P" else "CLOUD"
                    }
                    val isDirectTransport = connectionTransport == "TAILSCALE" || connectionTransport == "LAN" || lanConnected
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isDirectTransport) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = transportLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isDirectTransport) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    if (lastCommandChannel.isNotBlank()) {
                        val isP2pCmd = lastCommandChannel == "P2P"
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isP2pCmd) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = if (isP2pCmd) "CMD: P2P FREE" else "CMD: CLOUD",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isP2pCmd) MaterialTheme.colorScheme.onTertiaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (connectionLatencyMs != null && connectionLatencyMs > 0L) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                connectionLatencyMs <= 120L -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                                connectionLatencyMs <= 350L -> MaterialTheme.colorScheme.tertiaryContainer
                                else -> MaterialTheme.colorScheme.errorContainer
                            }
                        ) {
                            Text(
                                text = "${connectionLatencyMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    connectionLatencyMs <= 120L -> MaterialTheme.colorScheme.onPrimaryContainer
                                    connectionLatencyMs <= 350L -> MaterialTheme.colorScheme.onTertiaryContainer
                                    else -> MaterialTheme.colorScheme.onErrorContainer
                                },
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                val metaParts = buildList {
                    if (frame != null && frame.width > 0 && frame.height > 0) {
                        add("${frame.width}×${frame.height}")
                    }
                    val age = formatFrameAge(frame?.ts ?: 0L, nowMs, useBengali)
                    if (age.isNotBlank()) add(age)
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (onSetStreamMode != null || onReconnect != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onSetStreamMode != null) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("AUTO", "ECO", "HD").forEach { mode ->
                                val selected = streamMode.equals(mode, ignoreCase = true)
                                Surface(
                                    onClick = { onSetStreamMode(mode) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag(
                                            (if (isScreen) "direct_screen_mode_" else "direct_camera_mode_") + mode.lowercase()
                                        )
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = mode,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (onReconnect != null) {
                        FilledTonalButton(
                            onClick = onReconnect,
                            enabled = !isReconnecting,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag(if (isScreen) "direct_screen_reconnect_btn" else "direct_camera_reconnect_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = when {
                                    isReconnecting -> if (useBengali) "সংযোগ..." else "Sync..."
                                    else -> if (useBengali) "রিকানেক্ট" else "Heal"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Interactive Media Viewport
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 440.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.scrim),
                contentAlignment = Alignment.Center
            ) {
                val maxW = maxWidth
                val maxH = maxHeight
                if (bitmap != null) {
                    val fitModifier = if (maxH.value.isFinite() && maxW / maxH > ratio) {
                        Modifier.height(maxH).aspectRatio(ratio, matchHeightConstraintsFirst = true)
                    } else {
                        Modifier.fillMaxWidth().aspectRatio(ratio)
                    }
                    InteractiveFrameSurface(
                        bitmap = bitmap,
                        contentDescription = if (isScreen) {
                            if (useBengali) "হোস্ট ফোনের লাইভ স্ক্রিন" else "Host live screen"
                        } else {
                            if (useBengali) "হোস্ট ফোনের লাইভ ক্যামেরা" else "Host live camera"
                        },
                        aspectRatio = ratio,
                        onTapNormalized = onTapNormalized,
                        onSwipeNormalized = onSwipeNormalized,
                        modifier = fitModifier
                            .testTag(if (isScreen) "direct_screen_viewport" else "direct_camera_viewport")
                    )
                    // Fullscreen corner button
                    FilledTonalIconButton(
                        onClick = onOpenFullscreen,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(48.dp)
                            .testTag(if (isScreen) "direct_screen_fullscreen_btn" else "direct_camera_fullscreen_btn")
                    ) {
                        Icon(
                            Icons.Filled.Fullscreen,
                            contentDescription = if (useBengali) "ফুল স্ক্রিন" else "Full Screen"
                        )
                    }
                    if (isScreen && onTapNormalized != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Filled.TouchApp,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = if (useBengali) "ট্যাপ/স্লাইড করুন" else "Tap/Swipe active",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.14f),
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                when {
                                    waitTimedOut -> {
                                        Icon(
                                            imageVector = Icons.Filled.WarningAmber,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.inverseOnSurface,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                    streamActive && !paused -> {
                                        CircularProgressIndicator(
                                            color = MaterialTheme.colorScheme.inverseOnSurface,
                                            strokeWidth = 3.dp,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                    else -> {
                                        Icon(
                                            imageVector = if (isScreen) Icons.Filled.ScreenShare else Icons.Filled.Videocam,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.inverseOnSurface,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            text = when {
                                waitTimedOut -> {
                                    if (useBengali) "এখনো লাইভ ফ্রেম আসেনি — হোস্ট ফোনের পারমিশন/ইন্টারনেট দেখে আবার চেষ্টা করুন"
                                    else "No live frame yet — check host permissions or network and retry"
                                }
                                isScreen -> {
                                    if (streamActive) {
                                        if (useBengali) "প্রথম লাইভ ফ্রেমের জন্য অপেক্ষা করছে..." else "Waiting for first live screen frame..."
                                    } else {
                                        if (useBengali) "নিচের 'স্ক্রিন চালু' বা 'স্ন্যাপশট' চাপুন — এখানেই লাইভ দেখা যাবে"
                                        else "Tap Start Screen or Snapshot below to view live right here"
                                    }
                                }
                                else -> {
                                    if (streamActive) {
                                        if (useBengali) "ক্যামেরা ফ্রেম আসছে..." else "Waiting for camera frame..."
                                    } else {
                                        if (useBengali) "নিচের 'ক্যামেরা চালু' চাপুন — লাইভ ভিডিও এখানেই দেখা যাবে"
                                        else "Tap Start Camera below to preview live feed here"
                                    }
                                }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                            textAlign = TextAlign.Center
                        )
                        val hint = statusHint?.trim().orEmpty()
                        if (hint.isNotEmpty()) {
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.82f),
                                textAlign = TextAlign.Center,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (waitTimedOut) {
                            FilledTonalButton(
                                onClick = {
                                    waitSeconds = 0L
                                    (onRetryStream ?: onRefreshSnapshot)()
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(if (isScreen) "direct_screen_retry_btn" else "direct_camera_retry_btn")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (useBengali) "পুনরায় চেষ্টা করুন" else "Retry")
                            }
                        }
                    }
                }
            }

            // Quick Action Bar (48dp touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onRefreshSnapshot,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(if (isScreen) "direct_screen_snapshot_btn" else "direct_camera_snapshot_btn")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (useBengali) "স্ন্যাপশট" else "Snap",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = { if (frameBytes != null && frameBytes.isNotEmpty()) onSavePng(frameBytes) },
                    enabled = frameBytes != null && frameBytes.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(if (isScreen) "direct_screen_save_btn" else "direct_camera_save_btn")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (useBengali) "সেভ PNG" else "Save",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalIconButton(
                    onClick = onTogglePaused,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag(if (isScreen) "direct_screen_pause_btn" else "direct_camera_pause_btn")
                ) {
                    Icon(
                        if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = if (paused) {
                            if (useBengali) "চালু করুন" else "Resume"
                        } else {
                            if (useBengali) "বিরতি" else "Pause"
                        }
                    )
                }
                FilledTonalIconButton(
                    onClick = onToggleEcoQuality,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag(if (isScreen) "direct_screen_quality_btn" else "direct_camera_quality_btn")
                ) {
                    Icon(
                        Icons.Filled.Speed,
                        contentDescription = if (ecoQuality) "ECO" else "HD",
                        tint = if (ecoQuality) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun InteractiveFrameSurface(
    bitmap: ImageBitmap,
    contentDescription: String,
    aspectRatio: Float,
    onTapNormalized: ((Float, Float) -> Unit)?,
    onSwipeNormalized: ((Float, Float, Float, Float) -> Unit)?,
    modifier: Modifier = Modifier
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var lastTapPoint by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(lastTapPoint) {
        if (lastTapPoint != null) {
            delay(500L)
            lastTapPoint = null
        }
    }

    val gestureModifier = if (onTapNormalized != null || onSwipeNormalized != null) {
        Modifier
            .pointerInput(boxSize, onTapNormalized) {
                if (onTapNormalized == null) return@pointerInput
                detectTapGestures { offset ->
                    if (boxSize.width > 0 && boxSize.height > 0) {
                        val nx = (offset.x / boxSize.width.toFloat()).coerceIn(0f, 1f)
                        val ny = (offset.y / boxSize.height.toFloat()).coerceIn(0f, 1f)
                        lastTapPoint = offset
                        onTapNormalized(nx, ny)
                    }
                }
            }
            .pointerInput(boxSize, onSwipeNormalized) {
                if (onSwipeNormalized == null) return@pointerInput
                var startOffset: Offset? = null
                var endOffset: Offset? = null
                detectDragGestures(
                    onDragStart = { start ->
                        startOffset = start
                        endOffset = start
                    },
                    onDrag = { change, _ ->
                        endOffset = change.position
                    },
                    onDragEnd = {
                        val s = startOffset
                        val e = endOffset
                        if (s != null && e != null && boxSize.width > 0 && boxSize.height > 0) {
                            val dx = e.x - s.x
                            val dy = e.y - s.y
                            if (dx * dx + dy * dy >= 600f) {
                                onSwipeNormalized(
                                    (s.x / boxSize.width.toFloat()).coerceIn(0f, 1f),
                                    (s.y / boxSize.height.toFloat()).coerceIn(0f, 1f),
                                    (e.x / boxSize.width.toFloat()).coerceIn(0f, 1f),
                                    (e.y / boxSize.height.toFloat()).coerceIn(0f, 1f)
                                )
                            }
                        }
                        startOffset = null
                        endOffset = null
                    },
                    onDragCancel = {
                        startOffset = null
                        endOffset = null
                    }
                )
            }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .onSizeChanged { boxSize = it }
            .then(gestureModifier)
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )
        val dot = lastTapPoint
        if (dot != null) {
            val dotColor = MaterialTheme.colorScheme.primary
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(color = dotColor.copy(alpha = 0.35f), radius = 26.dp.toPx(), center = dot)
                drawCircle(color = dotColor, radius = 8.dp.toPx(), center = dot)
            }
        }
    }
}

@Composable
internal fun DirectFullscreenMediaDialog(
    isScreen: Boolean,
    deviceName: String,
    frame: DirectLiveFrameRecord?,
    frameBytes: ByteArray?,
    streamActive: Boolean,
    paused: Boolean,
    useBengali: Boolean,
    onDismiss: () -> Unit,
    onSendCommand: (String, String) -> Unit,
    onRefreshSnapshot: () -> Unit,
    onSavePng: (ByteArray) -> Unit,
    onTogglePaused: () -> Unit,
    onTapNormalized: (Float, Float) -> Unit,
    onSwipeNormalized: (Float, Float, Float, Float) -> Unit
) {
    val bitmap = remember(frameBytes) { decodeLiveImageBitmap(frameBytes) }
    val ratio = remember(bitmap, isScreen) {
        if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
            (bitmap.width.toFloat() / bitmap.height.toFloat()).coerceIn(0.42f, 1.85f)
        } else {
            if (isScreen) 9f / 16f else 4f / 3f
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(onBack = onDismiss)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Centered interactive live frame
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 64.dp, bottom = 84.dp),
                contentAlignment = Alignment.Center
            ) {
                val maxW = maxWidth
                val maxH = maxHeight
                if (bitmap != null) {
                    val fitModifier = if (maxH.value.isFinite() && maxW / maxH > ratio) {
                        Modifier.fillMaxHeight().aspectRatio(ratio, matchHeightConstraintsFirst = true)
                    } else {
                        Modifier.fillMaxWidth().aspectRatio(ratio)
                    }
                    InteractiveFrameSurface(
                        bitmap = bitmap,
                        contentDescription = if (isScreen) "Fullscreen remote screen" else "Fullscreen remote camera",
                        aspectRatio = ratio,
                        onTapNormalized = if (isScreen) onTapNormalized else null,
                        onSwipeNormalized = if (isScreen) onSwipeNormalized else null,
                        modifier = fitModifier
                    )
                } else {
                    Text(
                        text = if (useBengali) "লাইভ ফ্রেম পাওয়া যায়নি — রিফ্রেশ চাপুন"
                        else "No live frame yet — tap Refresh",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.inverseOnSurface
                    )
                }
            }

            // Floating Top Header
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isScreen) {
                                if (useBengali) "ফুল স্ক্রিন রিমোট ভিউ" else "Full Screen Remote View"
                            } else {
                                if (useBengali) "ফুল স্ক্রিন ক্যামেরা" else "Full Screen Camera"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        val info = buildList {
                            if (deviceName.isNotBlank()) add(deviceName)
                            if (streamActive && !paused) add(if (useBengali) "লাইভ" else "LIVE")
                            if (frame != null && frame.width > 0) add("${frame.width}×${frame.height}")
                        }.joinToString(" • ")
                        Text(
                            text = info,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalIconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("direct_media_fullscreen_exit")
                    ) {
                        Icon(
                            Icons.Filled.FullscreenExit,
                            contentDescription = if (useBengali) "বন্ধ করুন" else "Exit full screen"
                        )
                    }
                }
            }

            // Floating Bottom Controls
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 10.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isScreen) {
                        FilledTonalIconButton(onClick = { onSendCommand("back", "") }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        FilledTonalIconButton(onClick = { onSendCommand("home", "") }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Home, contentDescription = "Home")
                        }
                        FilledTonalIconButton(onClick = { onSendCommand("recents", "") }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.ViewCarousel, contentDescription = "Recents")
                        }
                        FilledTonalIconButton(onClick = onRefreshSnapshot, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Snapshot")
                        }
                        FilledTonalIconButton(onClick = onTogglePaused, modifier = Modifier.size(48.dp)) {
                            Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, contentDescription = "Pause/Resume")
                        }
                        FilledTonalIconButton(
                            onClick = { if (frameBytes != null && frameBytes.isNotEmpty()) onSavePng(frameBytes) },
                            enabled = frameBytes != null && frameBytes.isNotEmpty(),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.CameraAlt, contentDescription = "Save PNG")
                        }
                        FilledTonalIconButton(onClick = { onSendCommand("admin_lock", "") }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Lock, contentDescription = "Lock")
                        }
                    } else {
                        FilledTonalIconButton(onClick = { onSendCommand("camera_switch", "") }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Cameraswitch, contentDescription = "Flip Lens")
                        }
                        FilledTonalIconButton(onClick = { onSendCommand("camera_torch", "") }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.FlashlightOn, contentDescription = "Torch")
                        }
                        FilledTonalIconButton(onClick = onRefreshSnapshot, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Snapshot")
                        }
                        FilledTonalIconButton(onClick = onTogglePaused, modifier = Modifier.size(48.dp)) {
                            Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, contentDescription = "Pause/Resume")
                        }
                        FilledTonalIconButton(
                            onClick = { if (frameBytes != null && frameBytes.isNotEmpty()) onSavePng(frameBytes) },
                            enabled = frameBytes != null && frameBytes.isNotEmpty(),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = "Save PNG")
                        }
                        FilledTonalIconButton(onClick = { onSendCommand("camera_stop", "") }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Stop, contentDescription = "Stop")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DirectLiveOverviewStrip(
    state: DirectPairUiState,
    useBengali: Boolean,
    onOpenProgram: (DirectProgram) -> Unit
) {
    val dev = state.activeDevice
    val screenActive = dev?.screenMonitoring == true
    val cameraActive = dev?.cameraStreaming == true
    val screenBmp = remember(state.screenFrameBytes) { decodeLiveImageBitmap(state.screenFrameBytes) }
    val cameraBmp = remember(state.cameraFrameBytes) { decodeLiveImageBitmap(state.cameraFrameBytes) }

    if (screenBmp == null && cameraBmp == null && !screenActive && !cameraActive) return

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (screenBmp != null || screenActive) {
            LivePreviewThumbCard(
                title = if (useBengali) "লাইভ স্ক্রিন" else "Live Screen",
                bitmap = screenBmp,
                isActive = screenActive,
                icon = Icons.Filled.ScreenShare,
                useBengali = useBengali,
                onClick = { onOpenProgram(DirectProgram.SCREEN) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("direct_thumb_screen")
            )
        }
        if (cameraBmp != null || cameraActive) {
            LivePreviewThumbCard(
                title = if (useBengali) "লাইভ ক্যামেরা" else "Live Camera",
                bitmap = cameraBmp,
                isActive = cameraActive,
                icon = Icons.Filled.Videocam,
                useBengali = useBengali,
                onClick = { onOpenProgram(DirectProgram.CAMERA) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("direct_thumb_camera")
            )
        }
    }
}

@Composable
private fun LivePreviewThumbCard(
    title: String,
    bitmap: ImageBitmap?,
    isActive: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    useBengali: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.scrim,
        border = BorderStroke(
            width = 1.5.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        ),
        modifier = modifier.height(140.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.6f),
                    modifier = Modifier
                        .size(36.dp)
                        .align(Alignment.Center)
                )
            }
            Surface(
                shape = RoundedCornerShape(bottomEnd = 10.dp),
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                modifier = Modifier.align(Alignment.TopStart)
            ) {
                Text(
                    text = if (isActive) (if (useBengali) "লাইভ" else "LIVE") else (if (useBengali) "স্ন্যাপ" else "SNAP"),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Surface(
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
internal fun DirectMicWaveformCard(
    active: Boolean,
    useBengali: Boolean,
    rmsLevel: Int = 0,
    micListening: Boolean = false
) {
    val transition = rememberInfiniteTransition(label = "mic_wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mic_phase"
    )
    val levelScale = (rmsLevel / 100f).coerceIn(0f, 1f)
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(56.dp)
            ) {
                val baseHeights = listOf(0.35f, 0.72f, 0.52f, 0.96f, 0.64f, 0.85f, 0.44f, 0.78f, 0.4f)
                baseHeights.forEachIndexed { idx, base ->
                    val factor = if (active) {
                        val wave = ((phase + idx * 0.14f) % 1f)
                        val osc = 0.25f + 0.75f * kotlin.math.sin(wave * kotlin.math.PI).toFloat()
                        if (rmsLevel > 0) (0.18f + levelScale * 0.82f) * osc else 0.3f * osc
                    } else 0.16f
                    Box(
                        modifier = Modifier
                            .width(8.dp)
                            .height((52f * base * factor).coerceAtLeast(8f).dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (active && micListening) MaterialTheme.colorScheme.primary
                                else if (active) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            )
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    Icons.Filled.Mic,
                    contentDescription = null,
                    tint = if (active && micListening) MaterialTheme.colorScheme.primary
                    else if (active) MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = when {
                        active && micListening -> if (useBengali) "লাইভ অডিও শোনা যাচ্ছে (লেভেল $rmsLevel%)" else "Listening live audio (level $rmsLevel%)"
                        active -> if (useBengali) "মাইক চালু — শুনতে নিচের 'শুনুন' বাটন চাপুন" else "Host mic ACTIVE — tap Listen below"
                        else -> if (useBengali) "মাইক্রোফোন বন্ধ আছে — চালু করতে 'মাইক চালু' চাপুন" else "Microphone is idle — tap Start Mic below"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
