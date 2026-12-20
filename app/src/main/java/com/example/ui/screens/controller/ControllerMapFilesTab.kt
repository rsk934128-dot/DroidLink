package com.example.ui.screens.controller

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.ControllerMapFilesSubTab
import com.example.data.remote.RemoteControllerUiState
import com.example.ui.screens.ConsoleCard
import com.example.ui.screens.StatusPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControllerMapFilesTab(
    state: RemoteControllerUiState,
    useBengali: Boolean,
    onSelectSubTab: (ControllerMapFilesSubTab) -> Unit,
    onRefreshTelemetry: () -> Unit,
    onClearGeoAlerts: () -> Unit,
    onLoadRoots: () -> Unit,
    onOpenFolder: (String, String, String) -> Unit,
    onNavigateUp: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onDeleteFile: (String) -> Unit,
    onRequestGrant: () -> Unit
) {
    val context = LocalContext.current
    val dev = state.activeDevice
    var showMkdirDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }

    if (showMkdirDialog) {
        AlertDialog(
            onDismissRequest = { showMkdirDialog = false },
            title = { Text(if (useBengali) "নতুন ফোল্ডার তৈরি" else "New Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text(if (useBengali) "ফোল্ডারের নাম" else "Folder Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = {
                TextButton(onClick = { showMkdirDialog = false }) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            },
            confirmButton = {
                Button(onClick = {
                    val clean = newFolderName.trim()
                    if (clean.isNotBlank()) onCreateFolder(clean)
                    newFolderName = ""
                    showMkdirDialog = false
                }) { Text(if (useBengali) "তৈরি" else "Create") }
            }
        )
    }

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
                    label = if (useBengali) "ম্যাপ, IP ও সিম" else "Map, IP & SIM",
                    selected = state.mapFilesSubTab == ControllerMapFilesSubTab.MAP_SIM,
                    onClick = { onSelectSubTab(ControllerMapFilesSubTab.MAP_SIM) },
                    modifier = Modifier.weight(1f).testTag("ctrl_map_sub_map")
                )
                SubTabPill(
                    label = if (useBengali) "ফাইল ম্যানেজার" else "File Manager",
                    selected = state.mapFilesSubTab == ControllerMapFilesSubTab.FILES,
                    onClick = { onSelectSubTab(ControllerMapFilesSubTab.FILES) },
                    modifier = Modifier.weight(1f).testTag("ctrl_map_sub_files")
                )
            }
        }

        when (state.mapFilesSubTab) {
            ControllerMapFilesSubTab.MAP_SIM -> {
                item {
                    ConsoleCard(isActive = dev?.gpsLat != null, accentColor = MaterialTheme.colorScheme.secondary) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (useBengali) "GPS ও IP লোকেশন" else "GPS & IP Location",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            StatusPill(
                                text = if (dev?.gpsLat != null) "GPS LOCK" else "NO GPS",
                                active = dev?.gpsLat != null,
                                accentColor = MaterialTheme.colorScheme.secondary
                            )
                        }

                        Text(
                            text = if (dev?.gpsLat != null && dev.gpsLon != null) {
                                "GPS: %.5f, %.5f".format(dev.gpsLat, dev.gpsLon)
                            } else {
                                if (useBengali) "GPS তথ্য এখনো পাওয়া যায়নি" else "No GPS coordinates reported yet"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Public IP: ${dev?.publicIp?.ifBlank { "-" } ?: "-"}\n" +
                                "City/Country: ${dev?.ipCity?.ifBlank { "-" } ?: "-"}, ${dev?.ipCountry?.ifBlank { "-" } ?: "-"}\n" +
                                "ISP: ${dev?.ipIsp?.ifBlank { "-" } ?: "-"} • LAN: ${dev?.localIp?.ifBlank { "-" } ?: "-"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(onClick = onRefreshTelemetry) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (useBengali) "লোকেশন রিফ্রেশ" else "Refresh Loc")
                            }
                            if (dev?.gpsLat != null && dev.gpsLon != null) {
                                FilledTonalButton(onClick = {
                                    val uri = Uri.parse("geo:${dev.gpsLat},${dev.gpsLon}?q=${dev.gpsLat},${dev.gpsLon}")
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                }) {
                                    Icon(Icons.Filled.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (useBengali) "Google Maps" else "Open Maps")
                                }
                            }
                            if (dev?.geofenceBreached == true) {
                                OutlinedButton(onClick = onClearGeoAlerts) {
                                    Text(if (useBengali) "জিওফেন্স অ্যালার্ট মুছুন" else "Clear Geo Alert")
                                }
                            }
                        }
                    }
                }

                item {
                    ConsoleCard(
                        isActive = dev?.simChangeAlertActive == true,
                        accentColor = if (dev?.simChangeAlertActive == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (useBengali) "সক্রিয় সিম কার্ড (${dev?.simCards?.size ?: 0})" else "Active SIM Cards (${dev?.simCards?.size ?: 0})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            if (dev?.simChangeAlertActive == true) {
                                StatusPill(text = "SIM CHANGED", active = true, accentColor = MaterialTheme.colorScheme.error)
                            }
                        }
                        if (dev?.simCards.isNullOrEmpty()) {
                            Text(
                                text = if (useBengali) "কোনো সিম তথ্য পাওয়া যায়নি" else "No SIM details reported",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            dev?.simCards?.forEach { sim ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(Icons.Filled.SimCard, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Column {
                                            Text(
                                                text = "SIM ${sim.slotIndex + 1}: ${sim.carrierName.ifBlank { "Carrier" }}",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "${sim.number.ifBlank { "Hidden" }} • ${sim.networkType.ifBlank { sim.countryIso }}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (!dev?.trustedSimSummary.isNullOrBlank()) {
                            Text(
                                text = if (useBengali) "ট্রাস্টেড সিম: ${dev?.trustedSimSummary}" else "Trusted SIM: ${dev?.trustedSimSummary}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            ControllerMapFilesSubTab.FILES -> {
                item {
                    ConsoleCard(accentColor = MaterialTheme.colorScheme.secondary) {
                        Text(
                            text = if (useBengali) "রিমোট ফাইল ম্যানেজার" else "Remote File Manager",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(onClick = onLoadRoots) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (useBengali) "ফোল্ডার লোড" else "Load Roots")
                            }
                            if (state.currentTreeUri.isNotBlank()) {
                                FilledTonalButton(onClick = onNavigateUp) {
                                    Icon(Icons.Filled.ArrowUpward, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (useBengali) "উপরে যান" else "Up")
                                }
                                FilledTonalButton(onClick = { showMkdirDialog = true }) {
                                    Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (useBengali) "নতুন ফোল্ডার" else "Mkdir")
                                }
                            }
                            OutlinedButton(onClick = onRequestGrant) {
                                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (useBengali) "ফোনে ফোল্ডার চান" else "Request Grant")
                            }
                        }
                        if (!state.fileError.isNullOrBlank()) {
                            Text(
                                text = state.fileError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                if (state.currentTreeUri.isBlank()) {
                    if (state.fileRoots.isEmpty()) {
                        item {
                            ConsoleCard {
                                Text(
                                    text = if (useBengali) {
                                        "রিমোট ফোনের অনুমোদিত ফোল্ডার দেখতে \"ফোল্ডার লোড\" চাপুন।"
                                    } else {
                                        "Tap Load Roots to browse granted folders on the remote phone."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(state.fileRoots, key = { it.treeUri }) { root ->
                            Surface(
                                onClick = { onOpenFolder(root.treeUri, "", root.label) },
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                    Text(root.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                } else {
                    items(state.fileEntries, key = { it.docId }) { entry ->
                        Surface(
                            onClick = {
                                if (entry.isDir) onOpenFolder(state.currentTreeUri, entry.docId, entry.name)
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (entry.isDir) Icons.Filled.Folder else Icons.Filled.InsertDriveFile,
                                    contentDescription = null,
                                    tint = if (entry.isDir) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (entry.isDir) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!entry.isDir && entry.sizeBytes > 0) {
                                        Text(
                                            text = "${entry.sizeBytes / 1024} KB",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(onClick = { onDeleteFile(entry.docId) }) {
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
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}
