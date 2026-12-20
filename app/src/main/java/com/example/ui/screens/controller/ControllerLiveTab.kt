package com.example.ui.screens.controller

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.remote.ControllerLiveSubTab
import com.example.data.remote.RemoteControllerUiState
import com.example.ui.screens.ConsoleCard
import com.example.ui.screens.StatusPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControllerLiveTab(
    state: RemoteControllerUiState,
    useBengali: Boolean,
    onSelectSubTab: (ControllerLiveSubTab) -> Unit,
    onCommand: (String, Map<String, Any?>) -> Unit,
    onTap: (Float, Float) -> Unit,
    onSwipe: (Float, Float, Float, Float) -> Unit,
    onFlipCamera: () -> Unit,
    onToggleTorch: () -> Unit,
    onToggleMicMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleDataSaver: () -> Unit = {},
    onToggleLivePaused: () -> Unit = {}
) {
    val dev = state.activeDevice

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SubTabPill(
                    label = if (useBengali) "স্ক্রিন" else "Screen",
                    selected = state.liveSubTab == ControllerLiveSubTab.SCREEN,
                    onClick = { onSelectSubTab(ControllerLiveSubTab.SCREEN) },
                    modifier = Modifier.weight(1f).testTag("ctrl_live_sub_screen")
                )
                SubTabPill(
                    label = if (useBengali) "ক্যামেরা" else "Camera",
                    selected = state.liveSubTab == ControllerLiveSubTab.CAMERA,
                    onClick = { onSelectSubTab(ControllerLiveSubTab.CAMERA) },
                    modifier = Modifier.weight(1f).testTag("ctrl_live_sub_camera")
                )
                SubTabPill(
                    label = if (useBengali) "মাইক/ভলিউম" else "Mic/Vol",
                    selected = state.liveSubTab == ControllerLiveSubTab.MIC_VOL,
                    onClick = { onSelectSubTab(ControllerLiveSubTab.MIC_VOL) },
                    modifier = Modifier.weight(1f).testTag("ctrl_live_sub_mic")
                )
            }
        }

        when (state.liveSubTab) {
            ControllerLiveSubTab.SCREEN -> item {
                val isScreenOn = dev?.screenMonitoring == true
                ConsoleCard(isActive = isScreenOn, accentColor = MaterialTheme.colorScheme.secondary) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (useBengali) "লাইভ স্ক্রিন ও রিমোট টাচ" else "Live Screen & Remote Touch",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        StatusPill(
                            text = when {
                                state.livePaused -> if (useBengali) "বিরতি" else "PAUSED"
                                isScreenOn && state.dataSaverMode -> "ECO LIVE"
                                isScreenOn -> "LIVE"
                                else -> "IDLE"
                            },
                            active = isScreenOn && !state.livePaused,
                            accentColor = if (state.livePaused) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onCommand("screen_start", emptyMap()) },
                            modifier = Modifier.testTag("ctrl_screen_start_btn")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "স্ক্রিন শুরু" else "Start Screen")
                        }
                        OutlinedButton(
                            onClick = { onCommand("screen_stop", emptyMap()) },
                            modifier = Modifier.testTag("ctrl_screen_stop_btn")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "বন্ধ" else "Stop")
                        }
                        FilledTonalButton(
                            onClick = onToggleLivePaused,
                            modifier = Modifier.testTag("ctrl_live_pause_btn")
                        ) {
                            Icon(
                                if (state.livePaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (state.livePaused) (if (useBengali) "চালু রাখুন" else "Resume")
                                else (if (useBengali) "বিরতি" else "Pause")
                            )
                        }
                        FilledTonalButton(
                            onClick = onToggleDataSaver,
                            modifier = Modifier.testTag("ctrl_live_datasaver_btn")
                        ) {
                            Icon(
                                if (state.dataSaverMode) Icons.Filled.DataSaverOn else Icons.Filled.Speed,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (state.dataSaverMode) (if (useBengali) "ইকো" else "Eco")
                                else (if (useBengali) "ফাস্ট" else "Fast")
                            )
                        }
                    }

                    val frameBitmap = remember(state.screenFrame?.bytes, state.dataSaverMode) {
                        state.screenFrame?.bytes?.let {
                            runCatching {
                                val opts = BitmapFactory.Options().apply {
                                    inSampleSize = if (state.dataSaverMode) 2 else 1
                                }
                                BitmapFactory.decodeByteArray(it, 0, it.size, opts)?.asImageBitmap()
                            }.getOrNull()
                        }
                    }
                    var boxSize by remember { mutableStateOf(IntSize.Zero) }
                    var dragStart by remember { mutableStateOf(Offset.Zero) }
                    var dragEnd by remember { mutableStateOf(Offset.Zero) }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(9f / 16f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .onSizeChanged { boxSize = it }
                            .pointerInput(Unit) {
                                detectTapGestures { pos ->
                                    if (boxSize.width > 0 && boxSize.height > 0) {
                                        onTap(pos.x / boxSize.width, pos.y / boxSize.height)
                                    }
                                }
                            }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { pos -> dragStart = pos; dragEnd = pos },
                                    onDrag = { change, _ -> dragEnd = change.position },
                                    onDragEnd = {
                                        if (boxSize.width > 0 && boxSize.height > 0) {
                                            onSwipe(
                                                dragStart.x / boxSize.width,
                                                dragStart.y / boxSize.height,
                                                dragEnd.x / boxSize.width,
                                                dragEnd.y / boxSize.height
                                            )
                                        }
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (frameBitmap != null) {
                            Image(
                                bitmap = frameBitmap,
                                contentDescription = "Remote Screen",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(20.dp)
                            ) {
                                Icon(
                                    Icons.Filled.ScreenShare,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(42.dp)
                                )
                                Text(
                                    text = if (useBengali) {
                                        "\"স্ক্রিন শুরু\" চাপুন — লাইভ ফ্রেম দেখালে ট্যাপ বা সোয়াইপ করে নিয়ন্ত্রণ করুন"
                                    } else {
                                        "Tap Start Screen — once live frames appear, tap or swipe directly"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(onClick = { onCommand("action", mapOf("action" to "back")) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "ব্যাক" else "Back")
                        }
                        FilledTonalButton(onClick = { onCommand("action", mapOf("action" to "home")) }) {
                            Icon(Icons.Filled.Home, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "হোম" else "Home")
                        }
                        FilledTonalButton(onClick = { onCommand("action", mapOf("action" to "recents")) }) {
                            Icon(Icons.Filled.ViewCarousel, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "রিসেন্টস" else "Recents")
                        }
                        FilledTonalButton(onClick = { onCommand("action", mapOf("action" to "notifications")) }) {
                            Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "নোটিফিকেশন" else "Notif")
                        }
                        FilledTonalButton(onClick = { onCommand("admin_lock", emptyMap()) }) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "লক" else "Lock")
                        }
                    }
                }
            }

            ControllerLiveSubTab.CAMERA -> item {
                val isCamOn = dev?.cameraStreaming == true
                ConsoleCard(isActive = isCamOn, accentColor = MaterialTheme.colorScheme.primary) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (useBengali) "রিমোট ক্যামেরা স্টুডিও" else "Remote Camera Studio",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        StatusPill(
                            text = when {
                                state.livePaused -> if (useBengali) "বিরতি" else "PAUSED"
                                isCamOn && state.dataSaverMode -> "${state.cameraLens} ECO"
                                isCamOn -> state.cameraLens
                                else -> "OFF"
                            },
                            active = isCamOn && !state.livePaused
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onCommand("camera_start", mapOf("lens" to state.cameraLens)) },
                            modifier = Modifier.testTag("ctrl_cam_start_btn")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "ক্যামেরা চালু" else "Start")
                        }
                        OutlinedButton(onClick = { onCommand("camera_stop", emptyMap()) }) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "বন্ধ" else "Stop")
                        }
                        FilledTonalButton(onClick = onFlipCamera) {
                            Icon(Icons.Filled.Cameraswitch, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "ফ্লিপ" else "Flip")
                        }
                        FilledTonalButton(onClick = onToggleTorch) {
                            Icon(
                                if (state.cameraTorchOn) Icons.Filled.FlashlightOff else Icons.Filled.FlashlightOn,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "ফ্ল্যাশ" else "Flash")
                        }
                        FilledTonalButton(onClick = onToggleLivePaused) {
                            Icon(
                                if (state.livePaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (state.livePaused) (if (useBengali) "চালু" else "Resume")
                                else (if (useBengali) "বিরতি" else "Pause")
                            )
                        }
                    }

                    val camBitmap = remember(state.cameraFrame?.bytes, state.dataSaverMode) {
                        state.cameraFrame?.bytes?.let {
                            runCatching {
                                val opts = BitmapFactory.Options().apply {
                                    inSampleSize = if (state.dataSaverMode) 2 else 1
                                }
                                BitmapFactory.decodeByteArray(it, 0, it.size, opts)?.asImageBitmap()
                            }.getOrNull()
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        if (camBitmap != null) {
                            Image(
                                bitmap = camBitmap,
                                contentDescription = "Remote Camera",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Videocam,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(42.dp)
                                )
                                Text(
                                    text = if (useBengali) "ক্যামেরা চালু করতে স্টার্ট চাপুন" else "Tap Start to view remote camera",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            ControllerLiveSubTab.MIC_VOL -> item {
                val isMicOn = dev?.micActive == true
                var mediaVol by remember(dev?.mediaVolumePercent) {
                    mutableFloatStateOf((dev?.mediaVolumePercent ?: 50).toFloat())
                }
                var notifVol by remember(dev?.notificationVolumePercent) {
                    mutableFloatStateOf((dev?.notificationVolumePercent ?: 50).toFloat())
                }

                ConsoleCard(isActive = isMicOn, accentColor = MaterialTheme.colorScheme.primary) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (useBengali) "মাইক্রোফোন ও ভলিউম কন্ট্রোল" else "Mic & Volume Control",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        StatusPill(text = if (isMicOn) "ACTIVE" else "OFF", active = isMicOn)
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(onClick = { onCommand("mic_start", emptyMap()) }) {
                            Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "মাইক চালু" else "Start Mic")
                        }
                        OutlinedButton(onClick = { onCommand("mic_stop", emptyMap()) }) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "বন্ধ" else "Stop")
                        }
                        FilledTonalButton(onClick = onToggleMicMute) {
                            Icon(
                                if (state.micMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (state.micMuted) (if (useBengali) "আনমিউট" else "Unmute") else (if (useBengali) "মিউট" else "Mute"))
                        }
                        FilledTonalButton(onClick = onToggleSpeaker) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (state.speakerOn) "Speaker ON" else "Speaker OFF")
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (useBengali) "মিডিয়া ভলিউম: ${mediaVol.toInt()}%" else "Media Volume: ${mediaVol.toInt()}%",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = mediaVol,
                        onValueChange = { mediaVol = it },
                        onValueChangeFinished = {
                            onCommand("mic_volume", mapOf("stream" to "media", "percent" to mediaVol.toInt()))
                        },
                        valueRange = 0f..100f
                    )

                    Text(
                        text = if (useBengali) "নোটিফিকেশন ভলিউম: ${notifVol.toInt()}%" else "Notification Volume: ${notifVol.toInt()}%",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = notifVol,
                        onValueChange = { notifVol = it },
                        onValueChangeFinished = {
                            onCommand("mic_volume", mapOf("stream" to "notification", "percent" to notifVol.toInt()))
                        },
                        valueRange = 0f..100f
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            mediaVol = 0f; notifVol = 0f
                            onCommand("mic_volume", mapOf("stream" to "master", "percent" to 0))
                        }) { Text(if (useBengali) "মিউট (0%)" else "Mute (0%)") }
                        FilledTonalButton(onClick = {
                            mediaVol = 100f; notifVol = 100f
                            onCommand("mic_volume", mapOf("stream" to "master", "percent" to 100))
                        }) { Text(if (useBengali) "ফুল (100%)" else "Max (100%)") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SubTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.secondary
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
