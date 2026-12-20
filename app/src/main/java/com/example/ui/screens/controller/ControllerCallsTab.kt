package com.example.ui.screens.controller

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.RemoteControllerUiState
import com.example.data.remote.RemoteRecordingItem
import com.example.ui.screens.ConsoleCard
import com.example.ui.screens.StatusPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControllerCallsTab(
    state: RemoteControllerUiState,
    useBengali: Boolean,
    onRefresh: () -> Unit,
    onSearchChange: (String) -> Unit,
    onTogglePlay: (String) -> Unit,
    onDelete: (String) -> Unit,
    onSaveNotes: (String, String) -> Unit,
    onCommand: (String, Map<String, Any?>) -> Unit
) {
    var editingNotesTarget by remember { mutableStateOf<RemoteRecordingItem?>(null) }
    var notesDraft by remember { mutableStateOf("") }
    var deletingTarget by remember { mutableStateOf<RemoteRecordingItem?>(null) }

    val filtered = remember(state.recordings, state.recordingSearch) {
        val q = state.recordingSearch.trim().lowercase()
        if (q.isBlank()) state.recordings
        else state.recordings.filter {
            it.title.lowercase().contains(q) ||
                it.phoneNumber.lowercase().contains(q) ||
                it.notes.lowercase().contains(q) ||
                it.tags.any { t -> t.lowercase().contains(q) }
        }
    }
    val totalDurSec = remember(filtered) { filtered.sumOf { it.durationMs } / 1000L }
    val dateFmt = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.US) }

    editingNotesTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { editingNotesTarget = null },
            title = { Text(if (useBengali) "কল নোট" else "Call Notes") },
            text = {
                OutlinedTextField(
                    value = notesDraft,
                    onValueChange = { notesDraft = it },
                    label = { Text(target.phoneNumber.ifBlank { target.title }) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = {
                TextButton(onClick = { editingNotesTarget = null }) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveNotes(target.id, notesDraft)
                    editingNotesTarget = null
                }) { Text(if (useBengali) "সেভ" else "Save") }
            }
        )
    }

    deletingTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingTarget = null },
            title = { Text(if (useBengali) "রেকর্ডিং মুছবেন?" else "Delete Recording?") },
            text = { Text(target.title) },
            dismissButton = {
                TextButton(onClick = { deletingTarget = null }) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            },
            confirmButton = {
                Button(onClick = {
                    onDelete(target.id)
                    deletingTarget = null
                }) { Text(if (useBengali) "মুছুন" else "Delete") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            val isRec = state.activeDevice?.callRecording == true
            ConsoleCard(isActive = isRec, accentColor = MaterialTheme.colorScheme.error) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (useBengali) "রিমোট কল রেকর্ডিং" else "Remote Call Recordings",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    StatusPill(
                        text = if (isRec) "REC" else "${filtered.size}",
                        active = isRec,
                        accentColor = MaterialTheme.colorScheme.error
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onCommand("rec_start", mapOf("mode" to "OFFLINE_GSM")) },
                        modifier = Modifier.testTag("ctrl_rec_start_btn")
                    ) {
                        Icon(Icons.Filled.FiberManualRecord, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "রেকর্ড শুরু" else "Record")
                    }
                    OutlinedButton(onClick = { onCommand("rec_stop", emptyMap()) }) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "বন্ধ" else "Stop")
                    }
                    FilledTonalButton(onClick = { onCommand("admin_sync_now", emptyMap()) }) {
                        Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "সিঙ্ক" else "Sync")
                    }
                    FilledTonalButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (useBengali) "রিফ্রেশ" else "Refresh")
                    }
                }

                Text(
                    text = if (useBengali) {
                        "মোট কল: ${filtered.size} • সময়: ${totalDurSec / 60}m ${totalDurSec % 60}s"
                    } else {
                        "Total: ${filtered.size} calls • Talk time: ${totalDurSec / 60}m ${totalDurSec % 60}s"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = state.recordingSearch,
                    onValueChange = onSearchChange,
                    placeholder = { Text(if (useBengali) "নাম্বার, শিরোনাম বা নোট খুঁজুন..." else "Search number, title, notes...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ctrl_rec_search_input")
                )
            }
        }

        if (filtered.isEmpty()) {
            item {
                ConsoleCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
                        Text(
                            text = if (useBengali) "কোনো কল রেকর্ডিং পাওয়া যায়নি" else "No recordings found",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { rec ->
                val isPlaying = state.playingRecordingId == rec.id
                ConsoleCard(isActive = isPlaying, accentColor = MaterialTheme.colorScheme.secondary) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rec.phoneNumber.ifBlank { rec.title },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${rec.callMode} • ${rec.durationMs / 1000}s • ${if (rec.createdAt > 0) dateFmt.format(Date(rec.createdAt)) else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (rec.notes.isNotBlank()) {
                                Text(
                                    text = rec.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(onClick = { onTogglePlay(rec.id) }) {
                            Icon(
                                if (isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "Stop" else "Play",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                        IconButton(onClick = {
                            notesDraft = rec.notes
                            editingNotesTarget = rec
                        }) {
                            Icon(Icons.Filled.EditNote, contentDescription = "Notes")
                        }
                        IconButton(onClick = { deletingTarget = rec }) {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = "Delete",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}
