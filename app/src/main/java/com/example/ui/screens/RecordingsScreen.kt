package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MicNone
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CallMode
import com.example.data.model.CallRecordingEntity
import com.example.data.model.SyncStatus
import com.example.ui.LocalizedText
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
    modifier: Modifier = Modifier
) {
    val filtered = remember(recordings, selectedFilter) {
        when (selectedFilter) {
            RecordingFilter.ALL -> recordings
            RecordingFilter.OFFLINE_GSM -> recordings.filter { it.callMode == CallMode.OFFLINE_GSM.name }
            RecordingFilter.ONLINE_VOIP -> recordings.filter { it.callMode == CallMode.ONLINE_VOIP.name }
            RecordingFilter.PENDING -> recordings.filter {
                it.syncStatus == SyncStatus.PENDING.name || it.syncStatus == SyncStatus.FAILED.name
            }
            RecordingFilter.SYNCED -> recordings.filter { it.syncStatus == SyncStatus.SYNCED.name }
        }
    }

    val pendingCount = recordings.count {
        it.syncStatus == SyncStatus.PENDING.name || it.syncStatus == SyncStatus.FAILED.name
    }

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
                        text = "${recordings.size} total • $pendingCount pending upload",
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
                            imageVector = Icons.Filled.MicNone,
                            contentDescription = strings.noRecordingsYet,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = strings.noRecordingsYet,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = strings.noRecordingsTip,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                            isPlaying = playingId == item.id,
                            onTogglePlay = { onTogglePlay(item) },
                            onUploadNow = { onUploadNow(item.id) },
                            onDelete = { onDelete(item) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingItemCard(
    item: CallRecordingEntity,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onUploadNow: () -> Unit,
    onDelete: () -> Unit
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
                Text(
                    text = "${item.callMode} • ${formatDuration(item.durationMs)} • $kbText • $dateText",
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
