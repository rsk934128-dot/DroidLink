package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MicNone
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CallMode
import com.example.data.model.CallRecordingEntity
import com.example.data.model.SyncStatus
import com.example.ui.LocalizedText
import com.example.ui.MinDurationFilter
import com.example.ui.RecordingFilter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RecordingsScreen(
    strings: LocalizedText,
    recordings: List<CallRecordingEntity>,
    selectedFilter: RecordingFilter,
    playingId: Long?,
    onSelectFilter: (RecordingFilter) -> Unit,
    onTogglePlay: (CallRecordingEntity) -> Unit,
    onUploadNow: (Long) -> Unit,
    onSyncAll: () -> Unit,
    onDelete: (CallRecordingEntity) -> Unit,
    modifier: Modifier = Modifier,
    selectedMinDuration: MinDurationFilter = MinDurationFilter.ALL,
    onSelectMinDuration: (MinDurationFilter) -> Unit = {},
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    onAddTag: (Long, String) -> Unit = { _, _ -> },
    onRemoveTag: (Long, String) -> Unit = { _, _ -> }
) {
    var localSearchQuery by remember(searchQuery) { mutableStateOf(searchQuery) }
    var tagTargetRecording by remember { mutableStateOf<CallRecordingEntity?>(null) }
    var mapTargetRecording by remember { mutableStateOf<CallRecordingEntity?>(null) }
    var newTagInput by remember { mutableStateOf("") }

    val activeQuery = localSearchQuery.trim().lowercase()
    val activeQueryDigits = remember(activeQuery) { activeQuery.filter { it.isDigit() } }

    val filtered = remember(recordings, selectedFilter, selectedMinDuration, activeQuery, activeQueryDigits) {
        val byMode = when (selectedFilter) {
            RecordingFilter.ALL -> recordings
            RecordingFilter.OFFLINE_GSM -> recordings.filter { it.callMode == CallMode.OFFLINE_GSM.name }
            RecordingFilter.ONLINE_VOIP -> recordings.filter { it.callMode == CallMode.ONLINE_VOIP.name }
            RecordingFilter.PENDING -> recordings.filter {
                it.syncStatus == SyncStatus.PENDING.name || it.syncStatus == SyncStatus.FAILED.name
            }
            RecordingFilter.SYNCED -> recordings.filter { it.syncStatus == SyncStatus.SYNCED.name }
        }
        val minMs = selectedMinDuration.minDurationMs
        val byDuration = if (minMs > 0L) byMode.filter { it.durationMs > minMs } else byMode
        if (activeQuery.isEmpty()) {
            byDuration
        } else {
            byDuration.filter { rec ->
                val titleMatch = rec.title.lowercase().contains(activeQuery)
                val modeMatch = rec.callMode.lowercase().contains(activeQuery)
                val phoneMatch = rec.phoneNumber.lowercase().contains(activeQuery) ||
                    (activeQueryDigits.isNotEmpty() && rec.phoneNumber.filter { it.isDigit() }.contains(activeQueryDigits))
                val localSimMatch = rec.localPhoneNumber.lowercase().contains(activeQuery) ||
                    (activeQueryDigits.isNotEmpty() && rec.localPhoneNumber.filter { it.isDigit() }.contains(activeQueryDigits))
                val locMatch = rec.locationLabel.lowercase().contains(activeQuery)
                val tagMatch = rec.tagList().any { it.lowercase().contains(activeQuery) }
                titleMatch || modeMatch || phoneMatch || localSimMatch || locMatch || tagMatch
            }
        }
    }

    val pendingCount = recordings.count {
        it.syncStatus == SyncStatus.PENDING.name || it.syncStatus == SyncStatus.FAILED.name
    }
    val hasActiveFilter = activeQuery.isNotEmpty() ||
        selectedFilter != RecordingFilter.ALL ||
        selectedMinDuration != MinDurationFilter.ALL

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.recordingsTitle,
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "${filtered.size} of ${recordings.size} total • $pendingCount pending upload",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = onSyncAll,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("sync_all_recordings_button")
                ) {
                    Icon(Icons.Filled.Sync, contentDescription = strings.syncAllWebsite, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.syncAllWebsite)
                }
            }

            OutlinedTextField(
                value = localSearchQuery,
                onValueChange = { next ->
                    localSearchQuery = next
                    onSearchQueryChange(next)
                },
                placeholder = {
                    Text(
                        text = strings.recSearchPlaceholder,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = strings.recSearchPlaceholder
                    )
                },
                trailingIcon = {
                    if (localSearchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                localSearchQuery = ""
                                onSearchQueryChange("")
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("recordings_search_clear_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = strings.recClearFiltersBtn
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("recordings_search_input")
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RecordingFilter.entries.forEach { filter ->
                    val label = when (filter) {
                        RecordingFilter.ALL -> "All"
                        RecordingFilter.OFFLINE_GSM -> "Phone / Offline"
                        RecordingFilter.ONLINE_VOIP -> "Online / VoIP"
                        RecordingFilter.PENDING -> "Pending"
                        RecordingFilter.SYNCED -> "Synced"
                    }
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { onSelectFilter(filter) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("filter_${filter.name.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MinDurationFilter.entries.forEach { minDur ->
                    val durLabel = when (minDur) {
                        MinDurationFilter.ALL -> "All durations"
                        MinDurationFilter.OVER_30S -> "> 30 sec"
                        MinDurationFilter.OVER_1M -> "> 1 min"
                        MinDurationFilter.OVER_3M -> "> 3 min"
                        MinDurationFilter.OVER_5M -> "> 5 min"
                        MinDurationFilter.OVER_10M -> "> 10 min"
                    }
                    FilterChip(
                        selected = selectedMinDuration == minDur,
                        onClick = { onSelectMinDuration(minDur) },
                        label = { Text(durLabel) },
                        modifier = Modifier.testTag("duration_filter_${minDur.name.lowercase()}")
                    )
                }
            }

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (hasActiveFilter && recordings.isNotEmpty()) Icons.Filled.Search else Icons.Filled.MicNone,
                            contentDescription = strings.noRecordingsYet,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = if (hasActiveFilter && recordings.isNotEmpty()) strings.recNoMatchSearch else strings.noRecordingsYet,
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (hasActiveFilter && recordings.isNotEmpty()) {
                            FilledTonalButton(
                                onClick = {
                                    localSearchQuery = ""
                                    onSearchQueryChange("")
                                    onSelectFilter(RecordingFilter.ALL)
                                    onSelectMinDuration(MinDurationFilter.ALL)
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("recordings_clear_filters_button")
                            ) {
                                Text(strings.recClearFiltersBtn)
                            }
                        } else {
                            Text(
                                text = strings.noRecordingsTip,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        RecordingItemCard(
                            item = item,
                            strings = strings,
                            isPlaying = playingId == item.id,
                            onTogglePlay = { onTogglePlay(item) },
                            onUploadNow = { onUploadNow(item.id) },
                            onDelete = { onDelete(item) },
                            onOpenAddTag = {
                                tagTargetRecording = item
                                newTagInput = ""
                            },
                            onOpenMap = { mapTargetRecording = item },
                            onRemoveTag = { tag -> onRemoveTag(item.id, tag) },
                            onTagClick = { tag ->
                                localSearchQuery = tag
                                onSearchQueryChange(tag)
                            }
                        )
                    }
                }
            }
        }
    }

    val target = tagTargetRecording
    if (target != null) {
        AlertDialog(
            onDismissRequest = { tagTargetRecording = null },
            title = { Text(strings.recAddTagBtn) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = target.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    OutlinedTextField(
                        value = newTagInput,
                        onValueChange = { if (it.length <= 32) newTagInput = it },
                        placeholder = { Text(strings.recTagInputHint) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("recording_add_tag_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Important", "Work", "Family").forEach { preset ->
                            AssistChip(
                                onClick = {
                                    onAddTag(target.id, preset)
                                    tagTargetRecording = null
                                },
                                label = { Text(preset) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = newTagInput.trim()
                        if (clean.isNotEmpty()) {
                            onAddTag(target.id, clean)
                            tagTargetRecording = null
                        }
                    },
                    modifier = Modifier.testTag("recording_add_tag_confirm")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { tagTargetRecording = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    val mapTarget = mapTargetRecording
    if (mapTarget != null) {
        SavedRecordingMapDialog(
            item = mapTarget,
            strings = strings,
            onDismiss = { mapTargetRecording = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordingItemCard(
    item: CallRecordingEntity,
    strings: LocalizedText,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onUploadNow: () -> Unit,
    onDelete: () -> Unit,
    onOpenAddTag: () -> Unit,
    onOpenMap: () -> Unit,
    onRemoveTag: (String) -> Unit,
    onTagClick: (String) -> Unit
) {
    val isSynced = item.syncStatus == SyncStatus.SYNCED.name
    val isFailed = item.syncStatus == SyncStatus.FAILED.name
    val accent = when {
        isSynced -> MaterialTheme.colorScheme.primary
        isFailed -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }
    val dateText = remember(item.createdAt) {
        SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(item.createdAt))
    }
    val kbText = String.format(Locale.US, "%.1f KB", item.fileSizeBytes / 1024f)
    val tags = remember(item.tags) { item.tagList() }

    ConsoleCard(
        isActive = isPlaying || isSynced,
        accentColor = accent
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val phonePrefix = item.phoneNumber.trim().takeIf { it.isNotEmpty() && !item.title.contains(it) }
                    ?.let { "$it • " } ?: ""
                Text(
                    text = "${phonePrefix}${item.callMode} • ${formatDuration(item.durationMs)} • $kbText • $dateText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(
                text = item.syncStatus,
                active = isSynced || isPlaying,
                accentColor = accent
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tags.forEach { tag ->
                InputChip(
                    selected = false,
                    onClick = { onTagClick(tag) },
                    label = { Text("#$tag") },
                    trailingIcon = {
                        IconButton(
                            onClick = { onRemoveTag(tag) },
                            modifier = Modifier.size(20.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Remove tag $tag",
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                )
            }
            AssistChip(
                onClick = onOpenAddTag,
                label = { Text(strings.recAddTagBtn) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = strings.recAddTagBtn,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier.testTag("add_tag_recording_${item.id}")
            )
        }

        val otherNumDisplay = item.phoneNumber.trim().ifEmpty { strings.recUnknownNumber }
        val localSimDisplay = item.localPhoneNumber.trim().ifEmpty { "Active SIM" }
        val hasGps = item.hasSavedLocation()

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Filled.Call, contentDescription = strings.recOtherNumberLabel, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(strings.recOtherNumberLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            text = otherNumDisplay,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Filled.SimCard, contentDescription = strings.recDeviceSimLabel, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.secondary)
                            Text(strings.recDeviceSimLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            text = localSimDisplay,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.LocationOn,
                        contentDescription = strings.recSavedMapBtn,
                        tint = if (hasGps) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                    if (hasGps) {
                        val lat = item.gpsLat!!
                        val lon = item.gpsLon!!
                        val coordStr = String.format(Locale.US, "%.5f, %.5f", lat, lon)
                        val accStr = item.gpsAccuracyMeters?.let { " ±${it.toInt()}m" } ?: ""
                        val provStr = item.gpsProvider.takeIf { it.isNotBlank() }?.let { " • ${it.uppercase(Locale.US)}" } ?: ""
                        val placePrefix = item.locationLabel.takeIf { it.isNotBlank() }?.let { "$it • " } ?: ""
                        Text(
                            text = "$placePrefix$coordStr$accStr$provStr",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = strings.recNoGpsSaved,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (!item.errorMessage.isNullOrBlank()) {
            Text(
                text = item.errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("play_recording_${item.id}")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play"
                    )
                }
                if (!isSynced) {
                    FilledTonalIconButton(
                        onClick = onUploadNow,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("upload_recording_${item.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudUpload,
                            contentDescription = "Upload to Website"
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Filled.CloudDone,
                        contentDescription = "Synced",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(12.dp)
                            .size(24.dp)
                    )
                }
                if (hasGps || item.localPhoneNumber.isNotBlank() || item.phoneNumber.isNotBlank()) {
                    FilledTonalButton(
                        onClick = onOpenMap,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("view_recording_map_${item.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Map,
                            contentDescription = strings.recSavedMapBtn,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.recSavedMapBtn, maxLines = 1)
                    }
                }
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("delete_recording_${item.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Delete recording",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun SavedRecordingMapDialog(
    item: CallRecordingEntity,
    strings: LocalizedText,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val hasGps = item.hasSavedLocation()
    val lat = item.gpsLat
    val lon = item.gpsLon
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val otherNumDisplay = item.phoneNumber.trim().ifEmpty { strings.recUnknownNumber }
    val localSimDisplay = item.localPhoneNumber.trim().ifEmpty { "Active SIM" }
    val timeText = remember(item.capturedAtLocationMs, item.createdAt) {
        val ts = if (item.capturedAtLocationMs > 0L) item.capturedAtLocationMs else item.createdAt
        SimpleDateFormat("dd MMM yyyy, hh:mm:ss a", Locale.getDefault()).format(Date(ts))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = strings.recMapDialogTitle,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${strings.recOtherNumberLabel}: $otherNumDisplay",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "${strings.recDeviceSimLabel}: $localSimDisplay",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (hasGps && lat != null && lon != null) {
                    val coordString = String.format(Locale.US, "%.6f, %.6f", lat, lon)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF0A1220))
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val maxR = minOf(size.width, size.height) * 0.42f
                            val gridColor = Color(0xFF1F304D)
                            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)

                            // Subtle map grid lines
                            for (i in 1..4) {
                                val x = size.width * (i / 5f)
                                drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                            }
                            for (i in 1..3) {
                                val y = size.height * (i / 4f)
                                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                            }

                            // Concentric radar rings & accuracy ring
                            drawCircle(
                                color = primaryColor.copy(alpha = 0.22f),
                                radius = maxR,
                                center = Offset(cx, cy),
                                style = Stroke(width = 1.5f, pathEffect = dashEffect)
                            )
                            drawCircle(
                                color = tertiaryColor.copy(alpha = 0.16f),
                                radius = maxR * 0.62f,
                                center = Offset(cx, cy)
                            )
                            drawCircle(
                                color = tertiaryColor.copy(alpha = 0.65f),
                                radius = maxR * 0.62f,
                                center = Offset(cx, cy),
                                style = Stroke(width = 2f)
                            )

                            // Crosshair
                            drawLine(primaryColor.copy(alpha = 0.3f), Offset(cx - maxR, cy), Offset(cx + maxR, cy), strokeWidth = 1.5f)
                            drawLine(primaryColor.copy(alpha = 0.3f), Offset(cx, cy - maxR), Offset(cx, cy + maxR), strokeWidth = 1.5f)

                            // Center GPS Pin glow + marker
                            drawCircle(primaryColor.copy(alpha = 0.32f), radius = 22f, center = Offset(cx, cy))
                            drawCircle(primaryColor, radius = 10f, center = Offset(cx, cy))
                            drawCircle(Color.White, radius = 4f, center = Offset(cx, cy))
                        }

                        Column(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                        ) {
                            if (item.locationLabel.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xCC0D1729)
                                ) {
                                    Text(
                                        text = "📍 ${item.locationLabel}",
                                        color = Color(0xFFE2E8F0),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xCC0D1729),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 8.dp)
                        ) {
                            val accText = item.gpsAccuracyMeters?.let { " • ±${it.toInt()}m" } ?: ""
                            val provText = item.gpsProvider.takeIf { it.isNotBlank() }?.let { " • ${it.uppercase(Locale.US)}" } ?: ""
                            Text(
                                text = "$coordString$accText$provText",
                                color = Color(0xFF7DD3FC),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString("$coordString | $otherNumDisplay | $localSimDisplay"))
                                Toast.makeText(context, coordString, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("copy_recording_coords_${item.id}")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = strings.recCopyCoordsBtn, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.recCopyCoordsBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = {
                                val label = Uri.encode("${item.title} ($otherNumDisplay)")
                                val geoUri = Uri.parse("geo:$lat,$lon?q=$lat,$lon($label)")
                                val webUri = Uri.parse("https://maps.google.com/?q=$lat,$lon")
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, geoUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                } catch (_: Exception) {
                                    try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, webUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    } catch (_: Exception) {}
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("open_recording_gmaps_${item.id}")
                        ) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = strings.openGoogleMapsBtn, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.openGoogleMapsBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    Text(
                        text = strings.recNoGpsSaved,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("close_recording_map_${item.id}")
            ) {
                Text("OK")
            }
        }
    )
}

