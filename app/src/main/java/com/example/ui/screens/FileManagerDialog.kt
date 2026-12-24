package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.service.StorageFileManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class FmRootInfo(
    val treeUri: String,
    val docId: String,
    val name: String,
    val type: String,
    val writable: Boolean
)

private data class FmEntryInfo(
    val docId: String,
    val name: String,
    val mimeType: String,
    val isDir: Boolean,
    val sizeBytes: Long,
    val lastModified: Long
)

private data class FmCrumb(
    val docId: String,
    val name: String
)

private data class FmTransferUiState(
    val active: Boolean = false,
    val label: String = "",
    val progress: Float? = null
)

@Composable
fun FileManagerDialog(
    useBengali: Boolean,
    refreshNonce: Int,
    onDismiss: () -> Unit,
    onGrantFolder: () -> Unit,
    onGrantFiles: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var localRefresh by remember { mutableIntStateOf(0) }
    var roots by remember { mutableStateOf<List<FmRootInfo>>(emptyList()) }
    var selectedRootUri by remember { mutableStateOf("") }
    var currentDocId by remember { mutableStateOf("") }
    var currentWritable by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<FmEntryInfo>>(emptyList()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    val breadcrumbs = remember { mutableStateListOf<FmCrumb>() }
    var transferState by remember { mutableStateOf(FmTransferUiState()) }

    var showNewFolderPrompt by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<FmEntryInfo?>(null) }
    var previewTarget by remember { mutableStateOf<Triple<FmEntryInfo, java.io.File, String>?>(null) }

    suspend fun loadDirectoryAsync(treeUri: String, docId: String, resetStack: Boolean) {
        transferState = FmTransferUiState(
            active = true,
            label = if (useBengali) "ফোল্ডারের ফাইল লোড হচ্ছে..." else "Loading folder contents...",
            progress = 0.25f
        )
        val result = withContext(Dispatchers.IO) {
            runCatching { StorageFileManager.listChildren(context, treeUri, docId) }
        }
        result.onSuccess { obj ->
            errorMsg = null
            currentDocId = obj.optString("docId", "")
            currentWritable = obj.optBoolean("writable", true)
            val arr = obj.optJSONArray("items")
            val loaded = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(
                            FmEntryInfo(
                                docId = o.optString("docId", ""),
                                name = o.optString("name", "Unnamed"),
                                mimeType = o.optString("mimeType", ""),
                                isDir = o.optBoolean("isDir", false),
                                sizeBytes = o.optLong("sizeBytes", 0L),
                                lastModified = o.optLong("lastModified", 0L)
                            )
                        )
                    }
                }
            }
            entries = loaded
            if (resetStack) {
                breadcrumbs.clear()
                breadcrumbs.add(
                    FmCrumb(
                        docId = currentDocId,
                        name = obj.optString("folderName", "/")
                    )
                )
            }
            transferState = FmTransferUiState(
                active = true,
                label = if (useBengali) "সম্পন্ন (${loaded.size}টি আইটেম)" else "Loaded (${loaded.size} items)",
                progress = 1f
            )
            delay(220)
            transferState = FmTransferUiState(active = false)
        }.onFailure { err ->
            errorMsg = err.localizedMessage ?: "Unable to read folder"
            entries = emptyList()
            transferState = FmTransferUiState(active = false)
        }
    }

    LaunchedEffect(refreshNonce, localRefresh) {
        transferState = FmTransferUiState(
            active = true,
            label = if (useBengali) "স্টোরেজ ফোল্ডার যাচাই হচ্ছে..." else "Refreshing storage roots...",
            progress = null
        )
        val rootsJson = withContext(Dispatchers.IO) {
            StorageFileManager.getRootsJson(context)
        }
        val arr = rootsJson.optJSONArray("roots")
        val parsed = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        FmRootInfo(
                            treeUri = o.optString("treeUri", ""),
                            docId = o.optString("docId", ""),
                            name = o.optString("name", "Storage"),
                            type = o.optString("type", "SAF_TREE"),
                            writable = o.optBoolean("writable", true)
                        )
                    )
                }
            }
        }
        roots = parsed
        val active = parsed.firstOrNull { it.treeUri == selectedRootUri } ?: parsed.firstOrNull()
        if (active != null) {
            val sameRoot = active.treeUri == selectedRootUri && breadcrumbs.isNotEmpty()
            selectedRootUri = active.treeUri
            loadDirectoryAsync(active.treeUri, if (sameRoot) currentDocId else active.docId, !sameRoot)
        } else {
            selectedRootUri = ""
            currentDocId = ""
            currentWritable = false
            entries = emptyList()
            breadcrumbs.clear()
            errorMsg = null
            transferState = FmTransferUiState(active = false)
        }
    }

    val activeRoot = roots.firstOrNull { it.treeUri == selectedRootUri }
    val filteredEntries = remember(entries, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) entries
        else entries.filter { it.name.contains(q, ignoreCase = true) }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.background,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = "File Manager",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = if (useBengali) "অল ফাইল ম্যানেজার" else "All File Manager",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = if (useBengali) {
                                    "অনুমোদিত ফোল্ডার ও শেয়ারকৃত ফাইল (কল রেকর্ডিং হাইড রাখা হয়েছে)"
                                } else {
                                    "Granted folders & shared files (call recordings hidden)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = { localRefresh++ },
                        enabled = !transferState.active,
                        modifier = Modifier.testTag("fm_dialog_refresh_btn")
                    ) {
                        if (transferState.active) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(20.dp)
                                    .testTag("fm_transfer_spinner"),
                                strokeWidth = 2.5.dp
                            )
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("fm_dialog_close_btn")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close")
                    }
                }

                val animatedProgress by animateFloatAsState(
                    targetValue = transferState.progress ?: 0f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "fm_dialog_progress"
                )
                AnimatedVisibility(
                    visible = transferState.active,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("fm_transfer_progress_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = transferState.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                transferState.progress?.let { pct ->
                                    Text(
                                        text = "${(pct * 100).toInt().coerceIn(0, 100)}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (transferState.progress != null) {
                                LinearProgressIndicator(
                                    progress = { animatedProgress.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .testTag("fm_transfer_progress_bar")
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .testTag("fm_transfer_progress_bar")
                                )
                            }
                        }
                    }
                }

                // Grant folder & select files quick bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                transferState = FmTransferUiState(
                                    active = true,
                                    label = if (useBengali) "ফোল্ডার অনুমোদন খোলা হচ্ছে..." else "Opening folder picker...",
                                    progress = null
                                )
                                onGrantFolder()
                                delay(900)
                                transferState = FmTransferUiState(active = false)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("fm_dialog_grant_folder_btn")
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (useBengali) "ফোল্ডার দিন" else "Grant Folder",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                transferState = FmTransferUiState(
                                    active = true,
                                    label = if (useBengali) "ফাইল নির্বাচন খোলা হচ্ছে..." else "Opening file picker...",
                                    progress = null
                                )
                                onGrantFiles()
                                delay(900)
                                transferState = FmTransferUiState(active = false)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("fm_dialog_grant_files_btn")
                    ) {
                        Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (useBengali) "ফাইল যুক্ত করুন" else "Select Files",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Android 11+ Download root hint
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (useBengali) {
                            "টিপস: Android 11+ এ মূল 'Download' ফোল্ডার সরাসরি ব্লক দেখালে ভেতরের সাব-ফোল্ডার / Documents / Pictures বেছে নিন, অথবা 'ফাইল যুক্ত করুন' দিয়ে যেকোনো ফাইল সিলেক্ট করুন।"
                        } else {
                            "Tip: If Android 11+ disables 'Use this folder' on the top Download folder, pick a subfolder (Documents, Pictures, DCIM, SD Card) or tap 'Select Files' to pick any file directly."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                // Root selector chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(roots, key = { it.treeUri }) { root ->
                        val selected = root.treeUri == selectedRootUri
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedRootUri = root.treeUri
                                scope.launch {
                                    loadDirectoryAsync(root.treeUri, root.docId, resetStack = true)
                                }
                            },
                            label = {
                                Text(
                                    text = root.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingIcon = if (root.type == "SAF_TREE" && selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.LinkOff,
                                        contentDescription = "Revoke folder",
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clickable {
                                                if (StorageFileManager.revokeFolderGrant(context, root.treeUri)) {
                                                    onMessage(
                                                        if (useBengali) "ফোল্ডার এক্সেস সরানো হয়েছে" else "Folder access revoked"
                                                    )
                                                    selectedRootUri = ""
                                                    localRefresh++
                                                }
                                            }
                                    )
                                }
                            } else null
                        )
                    }
                }

                // Navigation + search + create folder
                if (roots.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (breadcrumbs.size > 1) {
                            IconButton(
                                onClick = {
                                    breadcrumbs.removeAt(breadcrumbs.lastIndex)
                                    val parent = breadcrumbs.last()
                                    scope.launch {
                                        loadDirectoryAsync(selectedRootUri, parent.docId, resetStack = false)
                                    }
                                },
                                modifier = Modifier.testTag("fm_dialog_up_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Up")
                            }
                        }
                        Text(
                            text = breadcrumbs.joinToString(" / ") { it.name }.ifBlank { "/" },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (currentWritable && activeRoot?.type != "SHARED_DOCS") {
                            OutlinedButton(
                                onClick = {
                                    newFolderName = ""
                                    showNewFolderPrompt = true
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .height(42.dp)
                                    .testTag("fm_dialog_new_folder_btn")
                            ) {
                                Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (useBengali) "ফোল্ডার" else "Folder")
                            }
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(if (useBengali) "ফাইল বা ফোল্ডার খুঁজুন..." else "Search files or folders...")
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("fm_dialog_search_input")
                    )
                }

                // Contents list
                if (errorMsg != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMsg ?: "",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (filteredEntries.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Text(
                                        text = if (roots.isEmpty()) {
                                            if (useBengali) {
                                                "কোনো ফোল্ডার যুক্ত নেই — উপরে 'ফোল্ডার দিন' বা 'ফাইল যুক্ত করুন' চাপুন।\nকল রেকর্ডিং ফাইল ম্যানেজারে হাইড রাখা হয়েছে; ওয়েবসাইটের Call Recordings ট্যাব থেকে দেখা ও শোনা যাবে।"
                                            } else {
                                                "No folders granted yet — tap 'Grant Folder' or 'Select Files' above.\nCall recordings are hidden from File Manager; view and play them on the Website's Call Recordings tab."
                                            }
                                        } else {
                                            if (useBengali) "এই ফোল্ডারটি খালি" else "No items in this folder"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(filteredEntries, key = { it.docId }) { item ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (item.isDir) {
                                            breadcrumbs.add(FmCrumb(item.docId, item.name))
                                            scope.launch {
                                                loadDirectoryAsync(selectedRootUri, item.docId, resetStack = false)
                                            }
                                        } else {
                                            val previewKind = detectFilePreviewKind(item.name, item.mimeType)
                                            if (previewKind != FilePreviewKind.OTHER && item.sizeBytes <= 12L * 1024L * 1024L) {
                                                scope.launch {
                                                    transferState = FmTransferUiState(
                                                        active = true,
                                                        label = if (useBengali) "প্রিভিউ লোড হচ্ছে: ${item.name}" else "Loading preview: ${item.name}...",
                                                        progress = 0.55f
                                                    )
                                                    val res = withContext(Dispatchers.IO) {
                                                        runCatching {
                                                            val bytesRes = StorageFileManager.readFileBytes(context, selectedRootUri, item.docId)
                                                            val cacheDir = java.io.File(context.cacheDir, "host_preview_cache").apply {
                                                                mkdirs()
                                                                val nomedia = java.io.File(this, ".nomedia")
                                                                if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
                                                            }
                                                            val safeName = item.name.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "preview" }
                                                            val out = java.io.File(cacheDir, "${item.docId.hashCode()}_$safeName")
                                                            out.writeBytes(bytesRes.bytes)
                                                            out
                                                        }
                                                    }
                                                    transferState = FmTransferUiState(active = false)
                                                    res.onSuccess { cached ->
                                                        previewTarget = Triple(item, cached, selectedRootUri)
                                                    }.onFailure { err ->
                                                        onMessage(err.localizedMessage ?: "Preview failed")
                                                    }
                                                }
                                            } else {
                                                scope.launch {
                                                    transferState = FmTransferUiState(
                                                        active = true,
                                                        label = if (useBengali) "ফাইল খোলা হচ্ছে: ${item.name}" else "Opening ${item.name}...",
                                                        progress = 0.65f
                                                    )
                                                    val res = withContext(Dispatchers.IO) {
                                                        StorageFileManager.openFileOnDevice(context, selectedRootUri, item.docId)
                                                    }
                                                    res.onFailure { err ->
                                                        onMessage(err.localizedMessage ?: "Cannot open file")
                                                    }
                                                    transferState = FmTransferUiState(active = false)
                                                }
                                            }
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (item.isDir) Icons.Filled.Folder else Icons.Filled.Description,
                                        contentDescription = null,
                                        tint = if (item.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = formatEntryMeta(item),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (currentWritable) {
                                        IconButton(onClick = { pendingDelete = item }) {
                                            Icon(
                                                imageVector = Icons.Filled.Delete,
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
            }
        }
    }

    if (showNewFolderPrompt) {
        AlertDialog(
            onDismissRequest = { showNewFolderPrompt = false },
            title = { Text(if (useBengali) "নতুন ফোল্ডার তৈরি" else "New Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    placeholder = { Text(if (useBengali) "ফোল্ডারের নাম" else "Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            transferState = FmTransferUiState(
                                active = true,
                                label = if (useBengali) "ফোল্ডার তৈরি হচ্ছে..." else "Creating folder...",
                                progress = 0.5f
                            )
                            val res = withContext(Dispatchers.IO) {
                                runCatching {
                                    StorageFileManager.createFolder(context, selectedRootUri, currentDocId, newFolderName)
                                }
                            }
                            res.onSuccess {
                                showNewFolderPrompt = false
                                onMessage(it.optString("message", "Folder created"))
                                loadDirectoryAsync(selectedRootUri, currentDocId, resetStack = false)
                            }.onFailure { err ->
                                transferState = FmTransferUiState(active = false)
                                onMessage(err.localizedMessage ?: "Failed to create folder")
                            }
                        }
                    }
                ) {
                    Text(if (useBengali) "তৈরি করুন" else "Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderPrompt = false }) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = {
                Text(
                    if (activeRoot?.type == "SHARED_DOCS") {
                        if (useBengali) "শেয়ার তালিকা থেকে সরাবেন?" else "Remove Shared File?"
                    } else {
                        if (useBengali) "স্থায়ীভাবে মুছে ফেলবেন?" else "Delete Item?"
                    }
                )
            },
            text = {
                Text(target.name)
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        scope.launch {
                            transferState = FmTransferUiState(
                                active = true,
                                label = if (useBengali) "মুছে ফেলা হচ্ছে: ${target.name}" else "Deleting ${target.name}...",
                                progress = 0.55f
                            )
                            val res = withContext(Dispatchers.IO) {
                                runCatching {
                                    StorageFileManager.deleteDocument(context, selectedRootUri, target.docId)
                                }
                            }
                            res.onSuccess {
                                pendingDelete = null
                                onMessage(it.optString("message", "Deleted"))
                                localRefresh++
                            }.onFailure { err ->
                                pendingDelete = null
                                transferState = FmTransferUiState(active = false)
                                onMessage(err.localizedMessage ?: "Delete failed")
                            }
                        }
                    }
                ) {
                    Text(if (useBengali) "মুছুন" else "Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(if (useBengali) "বাতিল" else "Cancel")
                }
            }
        )
    }

    previewTarget?.let { (entry, cachedFile, rootUri) ->
        FilePreviewDialog(
            fileName = entry.name,
            mimeType = entry.mimeType,
            localFile = cachedFile,
            useBengali = useBengali,
            onDismiss = { previewTarget = null },
            onOpenExternally = {
                previewTarget = null
                scope.launch {
                    val res = withContext(Dispatchers.IO) {
                        StorageFileManager.openFileOnDevice(context, rootUri, entry.docId)
                    }
                    res.onFailure { err ->
                        onMessage(err.localizedMessage ?: "Cannot open file")
                    }
                }
            }
        )
    }
}

private fun formatEntryMeta(item: FmEntryInfo): String {
    val dateStr = if (item.lastModified > 0L) {
        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(item.lastModified))
    } else ""
    if (item.isDir) return if (dateStr.isNotBlank()) "Folder • $dateStr" else "Folder"
    val sizeStr = when {
        item.sizeBytes < 1024L -> "${item.sizeBytes} B"
        item.sizeBytes < 1024L * 1024L -> "${item.sizeBytes / 1024L} KB"
        else -> String.format(Locale.US, "%.2f MB", item.sizeBytes / (1024.0 * 1024.0))
    }
    return listOf(sizeStr, dateStr).filter { it.isNotBlank() }.joinToString(" • ")
}
