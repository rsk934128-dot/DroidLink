package com.example.ui.screens.controller

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SimCardAlert
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.animation.AnimatedVisibility
import com.example.ui.screens.WaveformPlayerBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.DirectAlertRecord
import com.example.data.remote.DirectAppItem
import com.example.data.remote.DirectCommandRecord
import com.example.data.remote.DirectEmiSnapshot
import com.example.data.remote.DirectFileItem
import com.example.data.remote.DirectFileRoot
import com.example.data.remote.DirectMacroItem
import com.example.data.remote.DirectRecordingItem
import com.example.data.remote.DirectVolumeSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}

private fun formatAlertTime(ts: Long): String {
    if (ts <= 0L) return ""
    return runCatching {
        SimpleDateFormat("HH:mm • dd MMM", Locale.getDefault()).format(Date(ts))
    }.getOrDefault("")
}

@Composable
internal fun AlertsProgramBody(
    alerts: List<DirectAlertRecord>,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = { onSendCommand("refresh_location", "") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("direct_alerts_refresh_btn")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "চেক করুন" else "Refresh")
                }
                OutlinedButton(
                    onClick = { onSendCommand("clear_alerts", "") },
                    enabled = alerts.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("direct_alerts_clear_btn")
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "সব মুছুন" else "Clear All")
                }
            }
        }
        if (alerts.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Filled.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = if (useBengali) "কোনো নতুন অ্যালার্ট নেই" else "No alerts yet",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (useBengali) {
                                "SIM পরিবর্তন, জিওফেন্স ব্রেক, লো ব্যাটারি, সাইরেন ও EMI লক ইভেন্ট এখানে রিয়েল-টাইমে দেখা যাবে।"
                            } else {
                                "SIM changes, geofence breaches, low battery, siren, and EMI lock events appear here live."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(alerts, key = { it.id.ifBlank { "${it.category}_${it.ts}" } }) { alert ->
                val isCritical = alert.severity == "critical"
                val isWarning = alert.severity == "warning"
                val containerColor = when {
                    isCritical -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                    isWarning -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                }
                val accentColor = when {
                    isCritical -> MaterialTheme.colorScheme.error
                    isWarning -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.primary
                }
                val icon = when (alert.category) {
                    "sim" -> Icons.Filled.SimCardAlert
                    "geofence" -> Icons.Filled.MyLocation
                    "battery" -> Icons.Filled.BatteryAlert
                    "emi" -> Icons.Filled.Lock
                    "siren" -> Icons.Filled.NotificationsActive
                    else -> Icons.Filled.Warning
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = containerColor,
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = accentColor.copy(alpha = 0.16f),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.padding(9.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = alert.title.ifBlank { alert.category.uppercase(Locale.US) },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = alert.severity.uppercase(Locale.US),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = accentColor
                                )
                            }
                            if (alert.message.isNotBlank()) {
                                Text(
                                    text = alert.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            val timeStr = formatAlertTime(alert.ts)
                            if (timeStr.isNotBlank()) {
                                Text(
                                    text = timeStr,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ToolsProgramBody(
    volume: DirectVolumeSnapshot,
    apps: List<DirectAppItem>,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit
) {
    var masterVal by remember(volume.masterPercent) { mutableFloatStateOf(volume.masterPercent.toFloat()) }
    var mediaVal by remember(volume.mediaPercent) { mutableFloatStateOf(volume.mediaPercent.toFloat()) }
    var notifVal by remember(volume.notificationPercent) { mutableFloatStateOf(volume.notificationPercent.toFloat()) }
    var brightnessVal by remember { mutableFloatStateOf(65f) }
    var appQuery by remember { mutableStateOf("") }
    var quickPasteText by remember { mutableStateOf("") }
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        onSendCommand("get_volume", "")
        onSendCommand("get_brightness", "")
        if (apps.isEmpty()) {
            onSendCommand("list_apps", "")
        }
    }

    val filteredApps = remember(apps, appQuery) {
        val q = appQuery.trim().lowercase(Locale.US)
        if (q.isBlank()) apps
        else apps.filter { it.label.lowercase(Locale.US).contains(q) || it.packageName.lowercase(Locale.US).contains(q) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Volume Control Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = if (useBengali) "ভলিউম কন্ট্রোল" else "Volume Control",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { onSendCommand("get_volume", "") },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = if (useBengali) "রিফ্রেশ" else "Refresh")
                        }
                    }

                    LabeledSliderRow(
                        label = if (useBengali) "মাস্টার / রিং" else "Master / Ring",
                        value = masterVal,
                        onValueChange = { masterVal = it },
                        onValueChangeFinished = { onSendCommand("set_volume", "master=${masterVal.roundToInt()}") }
                    )
                    LabeledSliderRow(
                        label = if (useBengali) "মিডিয়া" else "Media",
                        value = mediaVal,
                        onValueChange = { mediaVal = it },
                        onValueChangeFinished = { onSendCommand("set_volume", "media=${mediaVal.roundToInt()}") }
                    )
                    LabeledSliderRow(
                        label = if (useBengali) "নোটিফিকেশন" else "Notification",
                        value = notifVal,
                        onValueChange = { notifVal = it },
                        onValueChangeFinished = { onSendCommand("set_volume", "notification=${notifVal.roundToInt()}") }
                    )
                }
            }
        }

        // Brightness Control Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.BrightnessHigh, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = if (useBengali) "ব্রাইটনেস কন্ট্রোল" else "Screen Brightness",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    LabeledSliderRow(
                        label = if (useBengali) "উজ্জ্বলতা" else "Brightness",
                        value = brightnessVal,
                        valueRange = 5f..100f,
                        onValueChange = { brightnessVal = it },
                        onValueChangeFinished = { onSendCommand("set_brightness", "${brightnessVal.roundToInt()}") }
                    )
                }
            }
        }

        // Two-Way Clipboard Sync & Quick Text Paste
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("direct_clipboard_card")
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (useBengali) "ক্লিপবোর্ড সিঙ্ক ও কুইক পেস্ট" else "Clipboard Sync & Quick Paste",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = quickPasteText,
                        onValueChange = { quickPasteText = it.take(1200) },
                        label = { Text(if (useBengali) "হোস্ট ফোনে পাঠানোর টেক্সট" else "Text to send or paste on Host") },
                        minLines = 1,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("direct_clipboard_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                val myClip = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                                    ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                val payload = quickPasteText.ifBlank { myClip }
                                if (payload.isNotBlank()) {
                                    onSendCommand("set_clipboard", payload)
                                    Toast.makeText(
                                        context,
                                        if (useBengali) "হোস্ট ক্লিপবোর্ডে পাঠানো হয়েছে" else "Sent to Host clipboard",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    Toast.makeText(
                                        context,
                                        if (useBengali) "আগে টেক্সট লিখুন বা কপি করুন" else "Enter or copy text first",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("direct_clipboard_push_btn")
                        ) {
                            Text(if (useBengali) "হোস্টে পাঠান" else "Push Clip", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                onSendCommand("get_clipboard", "")
                                Toast.makeText(
                                    context,
                                    if (useBengali) "হোস্ট ক্লিপবোর্ড আনা হচ্ছে..." else "Pulling Host clipboard...",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("direct_clipboard_pull_btn")
                        ) {
                            Text(if (useBengali) "হোস্ট থেকে আনুন" else "Pull Clip", maxLines = 1)
                        }
                    }
                    Button(
                        onClick = {
                            if (quickPasteText.isNotBlank()) {
                                onSendCommand("type_text", quickPasteText)
                            }
                        },
                        enabled = quickPasteText.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("direct_clipboard_paste_btn")
                    ) {
                        Text(if (useBengali) "হোস্ট স্ক্রিনে সরাসরি পেস্ট করুন" else "Paste on Host Screen")
                    }
                }
            }
        }

        // Remote App Launcher
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = if (useBengali) "অ্যাপ লঞ্চার (${apps.size})" else "App Launcher (${apps.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        FilledTonalButton(
                            onClick = { onSendCommand("list_apps", "") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("direct_tools_reload_apps")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) "লোড" else "Load")
                        }
                    }
                    OutlinedTextField(
                        value = appQuery,
                        onValueChange = { appQuery = it },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        label = { Text(if (useBengali) "অ্যাপ খুঁজুন" else "Search apps") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("direct_tools_app_search")
                    )
                    if (filteredApps.isEmpty()) {
                        Text(
                            text = if (apps.isEmpty()) {
                                if (useBengali) "অ্যাপ তালিকা আনতে 'লোড' চাপুন।" else "Tap Load to fetch installed apps from Host."
                            } else {
                                if (useBengali) "কোনো মিল পাওয়া যায়নি।" else "No matching apps found."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        filteredApps.take(40).forEach { app ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = app.packageName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = { onSendCommand("launch_app", app.packageName) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Launch, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (useBengali) "খুলুন" else "Open")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabeledSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float> = 0f..100f,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${value.roundToInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange
        )
    }
}

@Composable
internal fun FilesProgramBody(
    roots: List<DirectFileRoot>,
    items: List<DirectFileItem>,
    currentTreeUri: String,
    lanConnected: Boolean,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit,
    onSelectFolder: (treeUri: String, docId: String) -> Unit,
    onDownloadFile: (treeUri: String, docId: String, fileName: String, onDone: (Result<String>) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val directVm: com.example.ui.DirectPairViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val navStack = remember(currentTreeUri) { mutableStateListOf<String>() }
    var activeDownloadName by remember { mutableStateOf("") }
    var activeDownloadFraction by remember { mutableFloatStateOf(0f) }
    var activeDownloadLabel by remember { mutableStateOf("") }
    var activeDownloadRunning by remember { mutableStateOf(false) }
    var previewFileTarget by remember { mutableStateOf<Triple<String, String, File>?>(null) }

    LaunchedEffect(Unit) {
        if (roots.isEmpty()) {
            onSendCommand("files_roots", "")
        }
    }

    previewFileTarget?.let { (pName, pMime, pFile) ->
        com.example.ui.screens.FilePreviewDialog(
            fileName = pName,
            mimeType = pMime,
            localFile = pFile,
            useBengali = useBengali,
            onDismiss = { previewFileTarget = null }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AnimatedVisibility(visible = activeDownloadRunning) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("direct_p2p_download_progress_card")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = activeDownloadLabel.ifBlank { activeDownloadName },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${(activeDownloadFraction * 100f).toInt().coerceIn(0, 100)}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { activeDownloadFraction.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .testTag("direct_p2p_download_progress_bar")
                        )
                    }
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = { onSendCommand("files_roots", "") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("direct_files_reload_roots")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "ফোল্ডার রিফ্রেশ" else "Reload Folders")
                }
                if (navStack.isNotEmpty() && currentTreeUri.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            navStack.removeAt(navStack.lastIndex)
                            val prev = navStack.lastOrNull().orEmpty()
                            onSelectFolder(currentTreeUri, prev)
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "উপরে" else "Up")
                    }
                }
            }
        }

        if (!lanConnected) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (useBengali) {
                            "ফাইল তালিকা ক্লাউডে দেখা যাবে। ফুল ফাইল ডাউনলোড করতে দুটি ফোন একই Wi-Fi বা Hotspot-এ যুক্ত রাখুন।"
                        } else {
                            "Browse folders over Cloud. Connect both phones to the same Wi-Fi/Hotspot for full file downloads."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        if (roots.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    roots.forEach { root ->
                        FilterChip(
                            selected = root.treeUri == currentTreeUri,
                            onClick = {
                                navStack.clear()
                                onSelectFolder(root.treeUri, root.docId)
                            },
                            label = { Text(root.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }

        if (roots.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (useBengali) {
                            "হোস্ট ফোনে এখনো কোনো ফোল্ডার শেয়ার করা হয়নি। হোস্ট ড্যাশবোর্ডে 'Grant Folder' চালু করুন।"
                        } else {
                            "No shared folders yet. Tap Grant Folder on the Host phone dashboard first."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else if (items.isEmpty() && currentTreeUri.isNotBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (useBengali) "এই ফোল্ডারটি খালি বা লোড হচ্ছে..." else "Folder is empty or loading...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(items, key = { it.docId }) { file ->
                Surface(
                    onClick = {
                        if (file.isDir && currentTreeUri.isNotBlank()) {
                            navStack.add(file.docId)
                            onSelectFolder(currentTreeUri, file.docId)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (file.isDir) Icons.Filled.Folder else Icons.Filled.Description,
                            contentDescription = null,
                            tint = if (file.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(26.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (file.isDir) {
                                    if (useBengali) "ফোল্ডার" else "Folder"
                                } else {
                                    formatFileSize(file.sizeBytes)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!file.isDir) {
                            val canPreview = com.example.ui.screens.detectFilePreviewKind(file.name, file.mimeType) !=
                                com.example.ui.screens.FilePreviewKind.OTHER
                            if (canPreview && lanConnected) {
                                FilledTonalIconButton(
                                    onClick = {
                                        activeDownloadRunning = true
                                        activeDownloadName = file.name
                                        activeDownloadFraction = 0.05f
                                        activeDownloadLabel = if (useBengali) "প্রিভিউ: ${file.name}" else "Preview: ${file.name}"
                                        directVm.downloadFileToCacheIfLan(
                                            treeUri = currentTreeUri,
                                            docId = file.docId,
                                            fileName = file.name,
                                            onProgress = { read, total ->
                                                if (total > 0L) {
                                                    activeDownloadFraction = (read.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                                }
                                            },
                                            onDone = { res ->
                                                activeDownloadRunning = false
                                                res.onSuccess { cached ->
                                                    previewFileTarget = Triple(file.name, file.mimeType, cached)
                                                }.onFailure { err ->
                                                    Toast.makeText(
                                                        context,
                                                        err.localizedMessage ?: "Preview failed",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        )
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("direct_file_preview_btn")
                                ) {
                                    Icon(
                                        Icons.Filled.Search,
                                        contentDescription = if (useBengali) "প্রিভিউ" else "Preview"
                                    )
                                }
                            }
                            FilledTonalIconButton(
                                onClick = {
                                    if (!lanConnected) {
                                        onDownloadFile(currentTreeUri, file.docId, file.name) { res ->
                                            res.onFailure {
                                                Toast.makeText(
                                                    context,
                                                    if (useBengali) "ডাউনলোডের জন্য একই Wi-Fi/Hotspot প্রয়োজন"
                                                    else "Same Wi-Fi/Hotspot needed for download",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                        return@FilledTonalIconButton
                                    }
                                    activeDownloadRunning = true
                                    activeDownloadName = file.name
                                    activeDownloadFraction = 0.05f
                                    activeDownloadLabel = if (useBengali) "ডাউনলোড: ${file.name}" else "Downloading: ${file.name}"
                                    directVm.downloadFileIfLan(
                                        treeUri = currentTreeUri,
                                        docId = file.docId,
                                        fileName = file.name,
                                        onProgress = { read, total ->
                                            if (total > 0L) {
                                                activeDownloadFraction = (read.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                                activeDownloadLabel = "${file.name} (${formatFileSize(read)} / ${formatFileSize(total)})"
                                            } else {
                                                activeDownloadLabel = "${file.name} (${formatFileSize(read)})"
                                            }
                                        },
                                        onDone = { res ->
                                            activeDownloadRunning = false
                                            res.onSuccess { path ->
                                                Toast.makeText(
                                                    context,
                                                    if (useBengali) "ডাউনলোড হয়েছে: $path" else "Saved: $path",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }.onFailure { err ->
                                                Toast.makeText(
                                                    context,
                                                    err.localizedMessage ?: "Download failed",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    )
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Download,
                                    contentDescription = if (useBengali) "ডাউনলোড" else "Download"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecordingsProgramBody(
    recordings: List<DirectRecordingItem>,
    lanConnected: Boolean,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit,
    onBuildRecordingUrl: (String) -> String?,
    connectionTransport: String = if (lanConnected) "LAN" else "CLOUD",
    isViewingOwnAccount: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playingId by remember { mutableStateOf<String?>(null) }
    var loadingId by remember { mutableStateOf<String?>(null) }
    var playingSourceLabel by remember { mutableStateOf("") }
    var playingPosMs by remember { mutableLongStateOf(0L) }
    var playingDurMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    fun stopPlayback() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        playingId = null
        loadingId = null
        playingSourceLabel = ""
        playingPosMs = 0L
        playingDurMs = 0L
    }

    LaunchedEffect(playingId) {
        while (playingId != null) {
            val mp = mediaPlayer
            if (mp != null) {
                playingPosMs = runCatching { mp.currentPosition.toLong() }.getOrDefault(playingPosMs)
                val d = runCatching { mp.duration.toLong() }.getOrDefault(playingDurMs)
                if (d > 0L) playingDurMs = d
            }
            delay(250L)
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopPlayback() }
    }

    LaunchedEffect(Unit) {
        if (recordings.isEmpty()) {
            onSendCommand("recordings_list", "")
        }
    }

    fun startMediaPlayer(
        rec: DirectRecordingItem,
        dataSource: String,
        sourceLabel: String
    ) {
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(dataSource)
                setOnPreparedListener {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        runCatching { it.playbackParams = it.playbackParams.setSpeed(playbackSpeed) }
                    }
                    playingDurMs = runCatching { it.duration.toLong() }
                        .getOrDefault(rec.durationMs)
                        .coerceAtLeast(rec.durationMs)
                    it.start()
                    loadingId = null
                    playingId = rec.id
                    playingSourceLabel = sourceLabel
                }
                setOnCompletionListener { stopPlayback() }
                setOnErrorListener { _, _, _ ->
                    stopPlayback()
                    Toast.makeText(
                        context,
                        if (useBengali) "অডিও প্লে ব্যর্থ হয়েছে" else "Audio playback failed",
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
        }.onFailure {
            stopPlayback()
            Toast.makeText(
                context,
                if (useBengali) "প্লে করা যায়নি" else "Unable to play recording",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun togglePlay(rec: DirectRecordingItem) {
        if (playingId == rec.id) {
            stopPlayback()
            return
        }
        stopPlayback()
        loadingId = rec.id

        // 1) Fast P2P path (Tailscale or Local LAN) — zero Firestore quota, HTTP Range seekable
        val url = onBuildRecordingUrl(rec.id)
        if (!url.isNullOrBlank()) {
            val label = if (connectionTransport == "TAILSCALE") "TAILSCALE P2P" else "LAN P2P"
            startMediaPlayer(rec, url, label)
            return
        }

        // 2) Fallback: play privately from user's Google Account cloud backup (hidden cache)
        if (isViewingOwnAccount) {
            scope.launch {
                val hiddenDir = File(context.cacheDir, "cloud_recordings_hidden").apply {
                    mkdirs()
                    runCatching { File(this, ".nomedia").createNewFile() }
                }
                val docId = if (rec.id.startsWith("rec_")) rec.id else "rec_${rec.id}"
                val targetFile = File(hiddenDir, "$docId.m4a")
                if (targetFile.exists() && targetFile.length() > 0L) {
                    startMediaPlayer(rec, targetFile.absolutePath, "ACCOUNT CLOUD")
                    return@launch
                }
                val res = runCatching {
                    com.example.data.remote.FirebaseCloudRepository(context)
                        .downloadRecordingAudioToHiddenFile(docId, targetFile)
                        .getOrThrow()
                }
                res.onSuccess { file ->
                    startMediaPlayer(rec, file.absolutePath, "ACCOUNT CLOUD")
                }.onFailure {
                    stopPlayback()
                    Toast.makeText(
                        context,
                        if (useBengali) {
                            "Tailscale/LAN চালু রাখুন অথবা হোস্ট ফোন থেকে অ্যাকাউন্ট ব্যাকআপ সম্পন্ন করুন।"
                        } else {
                            "Turn on Tailscale/LAN P2P or wait for Host account backup."
                        },
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            return
        }

        stopPlayback()
        Toast.makeText(
            context,
            if (useBengali) "প্লে করতে Tailscale বা একই Wi-Fi/Hotspot কানেক্ট করুন।"
            else "Connect Tailscale or same Wi-Fi/Hotspot to stream recording audio.",
            Toast.LENGTH_SHORT
        ).show()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = "Hidden vault",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (useBengali) {
                            "রেকর্ডিং ফোনে হাইড করে ও অ্যাকাউন্টে সেভ রাখা হয়। Tailscale/LAN-এ ফ্রি বা অ্যাকাউন্ট ক্লাউড থেকে সরাসরি শুনুন।"
                        } else {
                            "Recordings are hidden on phone & saved in your account. Stream free via Tailscale/LAN or play from Account Cloud."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = { onSendCommand("recordings_list", "") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("direct_recordings_refresh_btn")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "তালিকা রিফ্রেশ" else "Refresh List")
                }
                OutlinedButton(
                    onClick = { onSendCommand("sync_now", "") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("direct_recordings_sync_btn")
                ) {
                    Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "ক্লাউড সিঙ্ক" else "Sync Now")
                }
            }
        }
        if (recordings.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(34.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = if (useBengali) "কোনো কল রেকর্ডিং পাওয়া যায়নি" else "No call recordings yet",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        } else {
            items(recordings, key = { it.id }) { rec ->
                val isPlaying = playingId == rec.id
                val isLoading = loadingId == rec.id
                val playbackKey = rec.id.toLongOrNull() ?: rec.id.hashCode().toLong()
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isPlaying) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                if (isPlaying) Icons.Filled.CloudDone else Icons.Filled.GraphicEq,
                                contentDescription = null,
                                tint = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = rec.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append("${rec.callMode} • ${formatDuration(rec.durationMs)} • ${formatFileSize(rec.fileSizeBytes)}")
                                        if (isPlaying && playingSourceLabel.isNotBlank()) {
                                            append(" • $playingSourceLabel")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            FilledTonalIconButton(
                                onClick = { togglePlay(rec) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("direct_play_recording_${rec.id}")
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause" else "Play"
                                    )
                                }
                            }
                        }
                        AnimatedVisibility(visible = isPlaying) {
                            WaveformPlayerBar(
                                recordingId = playbackKey,
                                positionMs = playingPosMs,
                                durationMs = playingDurMs.coerceAtLeast(rec.durationMs),
                                playbackSpeed = playbackSpeed,
                                onSeekFraction = { frac ->
                                    val mp = mediaPlayer ?: return@WaveformPlayerBar
                                    val dur = runCatching { mp.duration }.getOrDefault(0)
                                    if (dur > 0) {
                                        val target = (dur * frac.coerceIn(0f, 1f)).toInt()
                                        runCatching { mp.seekTo(target) }
                                        playingPosMs = target.toLong()
                                    }
                                },
                                onChangeSpeed = { next ->
                                    playbackSpeed = next.coerceIn(0.5f, 2.5f)
                                    val mp = mediaPlayer ?: return@WaveformPlayerBar
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                                        runCatching {
                                            mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MacrosProgramBody(
    macros: List<DirectMacroItem>,
    logs: List<DirectCommandRecord>,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit
) {
    LaunchedEffect(Unit) {
        if (macros.isEmpty()) {
            onSendCommand("macros_list", "")
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            FilledTonalButton(
                onClick = { onSendCommand("macros_list", "") },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("direct_macros_refresh_btn")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (useBengali) "ম্যাক্রো রিফ্রেশ করুন" else "Refresh Macros")
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (useBengali) "ওয়ান-ট্যাপ টেমপ্লেট" else "One-Tap Templates",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    com.example.service.MacroTemplates.ALL.forEach { tpl ->
                        FilledTonalButton(
                            onClick = {
                                onSendCommand("admin_run_cmd", tpl.commands.firstOrNull() ?: "status")
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("direct_macro_tpl_${tpl.id}")
                        ) {
                            Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (useBengali) tpl.nameBn else tpl.nameEn, maxLines = 1)
                        }
                    }
                }
            }
        }
        if (macros.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (useBengali) "কোনো সেভ করা ম্যাক্রো নেই — রিফ্রেশ চাপুন।" else "No saved macros loaded yet — tap Refresh.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(macros, key = { it.id }) { macro ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = macro.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = { onSendCommand("run_macro", macro.id) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (useBengali) "চালান" else "Run")
                            }
                        }
                        if (macro.commands.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                macro.commands.forEach { cmd ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = cmd,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val macroLogs = logs.filter { it.type == "run_macro" }.take(5)
        if (macroLogs.isNotEmpty()) {
            item {
                Text(
                    text = if (useBengali) "সাম্প্রতিক ম্যাক্রো ফলাফল" else "Recent Macro Output",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            items(macroLogs, key = { it.id }) { cmd ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${cmd.commandText ?: cmd.type} (${cmd.status})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (!cmd.result.isNullOrBlank()) {
                            Text(
                                text = cmd.result,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EmiProgramBody(
    emi: DirectEmiSnapshot,
    deviceLocked: Boolean,
    useBengali: Boolean,
    onSendCommand: (String, String) -> Unit
) {
    val locked = emi.locked || deviceLocked

    LaunchedEffect(Unit) {
        onSendCommand("emi_status", "")
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (locked) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f)
                else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(
                    1.dp,
                    if (locked) MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                contentDescription = null,
                                tint = if (locked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = if (locked) {
                                    if (useBengali) "EMI কিয়স্ক লকড" else "EMI Kiosk LOCKED"
                                } else {
                                    if (useBengali) "EMI আনলকড / স্বাভাবিক" else "EMI Unlocked / Normal"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (locked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                text = emi.status.ifBlank { if (locked) "LOCKED" else "ACTIVE" },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (locked) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (emi.customerName.isNotBlank()) {
                        Text(
                            text = "${if (useBengali) "কাস্টমার" else "Customer"}: ${emi.customerName}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (emi.dueDate.isNotBlank() || emi.dueAmount.isNotBlank()) {
                        Text(
                            text = listOfNotNull(
                                emi.dueDate.takeIf { it.isNotBlank() }?.let { "${if (useBengali) "তারিখ" else "Due"}: $it" },
                                emi.dueAmount.takeIf { it.isNotBlank() }?.let { "${if (useBengali) "পরিমাণ" else "Amount"}: $it" }
                            ).joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item {
            FilledTonalButton(
                onClick = { onSendCommand("emi_status", "") },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("direct_emi_refresh_btn")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (useBengali) "EMI স্ট্যাটাস রিফ্রেশ" else "Refresh EMI Status")
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onSendCommand("emi_lock", "") },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 54.dp)
                        .testTag("direct_emi_lock_btn")
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "কিয়স্ক লক" else "Lock Kiosk", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { onSendCommand("emi_paid", "") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 54.dp)
                        .testTag("direct_emi_unlock_btn")
                ) {
                    Icon(Icons.Filled.LockOpen, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (useBengali) "পেইড ও আনলক" else "Mark Paid", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
