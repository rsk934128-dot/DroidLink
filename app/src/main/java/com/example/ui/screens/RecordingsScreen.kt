package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MicNone
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CallMode
import com.example.data.model.CallRecordingEntity
import com.example.data.model.SyncStatus
import com.example.ui.LocalizedText
import com.example.ui.MinDurationFilter
import com.example.ui.RecordingDateFilter
import com.example.ui.RecordingFilter
import com.example.ui.RecordingFilterEngine
import com.example.ui.RecordingSortOrder
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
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
    selectedDateFilter: RecordingDateFilter = RecordingDateFilter.ALL,
    onSelectDateFilter: (RecordingDateFilter) -> Unit = {},
    selectedSortOrder: RecordingSortOrder = RecordingSortOrder.DATE_DESC,
    onSelectSortOrder: (RecordingSortOrder) -> Unit = {},
    phoneSearchOnly: Boolean = false,
    onTogglePhoneSearchOnly: (Boolean) -> Unit = {},
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    specificDateFilter: String = "",
    onSpecificDateFilterChange: (String) -> Unit = {},
    phoneNumberFilter: String = "",
    onPhoneNumberFilterChange: (String) -> Unit = {},
    onAddTag: (Long, String) -> Unit = { _, _ -> },
    onRemoveTag: (Long, String) -> Unit = { _, _ -> },
    onSaveNotes: (Long, String) -> Unit = { _, _ -> },
    onBack: (() -> Unit)? = null,
    playingPositionMs: Long = 0L,
    playingDurationMs: Long = 0L,
    playbackSpeed: Float = 1.0f,
    onChangePlaybackSpeed: (Float) -> Unit = {},
    onSeekPlaybackFraction: (Float) -> Unit = {},
    starredIds: Set<Long> = emptySet(),
    onToggleStar: (Long) -> Unit = {},
    retentionDays: Int = 0,
    onSetRetentionDays: (Int) -> Unit = {},
    portalBaseUrl: String? = null,
    cloudRecordings: List<com.example.data.remote.CloudRecordingLog> = emptyList(),
    audioUploadingIds: Set<String> = emptySet(),
    onBackupRecordingToAccount: (CallRecordingEntity) -> Unit = {},
    onPlayCloudRecording: (com.example.data.remote.CloudRecordingLog) -> Unit = {},
    onDeleteCloudRecording: (com.example.data.remote.CloudRecordingLog) -> Unit = {},
    isAccountSignedIn: Boolean = false
) {
    if (onBack != null) {
        BackHandler(onBack = onBack)
    }

    var localSearchQuery by remember(searchQuery) { mutableStateOf(searchQuery) }
    var localPhoneFilter by remember(phoneNumberFilter) { mutableStateOf(phoneNumberFilter) }
    var localDateFilter by remember(specificDateFilter) { mutableStateOf(specificDateFilter) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showAdvancedFilters by rememberSaveable { mutableStateOf(true) }
    var filterHasGpsOnly by rememberSaveable { mutableStateOf(false) }
    var filterHasNotesOnly by rememberSaveable { mutableStateOf(false) }
    var filterHasTagsOnly by rememberSaveable { mutableStateOf(false) }
    var filterStarredOnly by rememberSaveable { mutableStateOf(false) }
    var tagTargetRecording by remember { mutableStateOf<CallRecordingEntity?>(null) }
    var mapTargetRecording by remember { mutableStateOf<CallRecordingEntity?>(null) }
    var notesModalTargetRecording by remember { mutableStateOf<CallRecordingEntity?>(null) }
    var newTagInput by remember { mutableStateOf("") }

    val useBengaliUi = remember(strings) {
        strings.recClearFiltersBtn.any { it in '\u0980'..'\u09FF' }
    }
    val activeQuery = localSearchQuery.trim()
    val activePhoneFilter = localPhoneFilter.trim()
    val activeDateIso = localDateFilter.trim()
    val filtered = remember(
        recordings,
        selectedFilter,
        selectedMinDuration,
        selectedDateFilter,
        selectedSortOrder,
        activeQuery,
        phoneSearchOnly,
        activeDateIso,
        activePhoneFilter,
        filterHasGpsOnly,
        filterHasNotesOnly,
        filterHasTagsOnly,
        filterStarredOnly,
        starredIds
    ) {
        RecordingFilterEngine.filterAndSort(
            recordings = recordings,
            selectedFilter = selectedFilter,
            selectedMinDuration = selectedMinDuration,
            selectedDateFilter = selectedDateFilter,
            sortOrder = selectedSortOrder,
            searchQuery = activeQuery,
            phoneNumberOnly = phoneSearchOnly,
            specificDateIso = activeDateIso,
            phoneNumberFilter = activePhoneFilter
        ).filter { rec ->
            (!filterHasGpsOnly || (rec.gpsLat != null && rec.gpsLon != null)) &&
                (!filterHasNotesOnly || rec.hasNotes()) &&
                (!filterHasTagsOnly || rec.tagList().isNotEmpty()) &&
                (!filterStarredOnly || rec.id in starredIds)
        }
    }

    val analytics = remember(filtered) {
        val totalMs = filtered.sumOf { it.durationMs.coerceAtLeast(0L) }
        val durCount = filtered.count { it.durationMs > 0L }
        val avgMs = if (durCount > 0) totalMs / durCount else 0L
        val gpsCount = filtered.count { it.gpsLat != null && it.gpsLon != null }
        val gpsPct = if (filtered.isNotEmpty()) (gpsCount * 100) / filtered.size else 0
        val topPhoneEntry = filtered
            .map { it.phoneNumber.trim() }
            .filter { it.isNotEmpty() }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
        Triple(
            Pair(totalMs, avgMs),
            Pair(gpsCount, gpsPct),
            topPhoneEntry?.let { it.key to it.value }
        )
    }

    val pendingCount = recordings.count {
        it.syncStatus == SyncStatus.PENDING.name || it.syncStatus == SyncStatus.FAILED.name
    }
    val hasActiveFilter = activeQuery.isNotEmpty() ||
        activePhoneFilter.isNotEmpty() ||
        activeDateIso.isNotEmpty() ||
        selectedFilter != RecordingFilter.ALL ||
        selectedMinDuration != MinDurationFilter.ALL ||
        selectedDateFilter != RecordingDateFilter.ALL ||
        selectedSortOrder != RecordingSortOrder.DATE_DESC ||
        phoneSearchOnly ||
        filterHasGpsOnly ||
        filterHasNotesOnly ||
        filterHasTagsOnly ||
        filterStarredOnly

    val resetAllFilters = {
        localSearchQuery = ""
        onSearchQueryChange("")
        localPhoneFilter = ""
        onPhoneNumberFilterChange("")
        localDateFilter = ""
        onSpecificDateFilterChange("")
        onSelectFilter(RecordingFilter.ALL)
        onSelectMinDuration(MinDurationFilter.ALL)
        onSelectDateFilter(RecordingDateFilter.ALL)
        onSelectSortOrder(RecordingSortOrder.DATE_DESC)
        onTogglePhoneSearchOnly(false)
        filterHasGpsOnly = false
        filterHasNotesOnly = false
        filterHasTagsOnly = false
        filterStarredOnly = false
    }

    val context = LocalContext.current
    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            val wrote = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    OutputStreamWriter(out, StandardCharsets.UTF_8).use { writer ->
                        writer.write("\uFEFF")
                        writer.write(buildFilteredRecordingsCsv(filtered))
                    }
                } ?: error("Null output stream")
            }.isSuccess
            Toast.makeText(
                context,
                if (wrote) "${strings.exportCsvSuccessMsg} (${filtered.size})" else strings.exportCsvFailMsg,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .navigationBarsPadding()
                .testTag("recordings_lazy_column"),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "recordings_header") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (onBack != null) {
                                IconButton(
                                    onClick = onBack,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("recordings_back_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back"
                                    )
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                            }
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
                        }
                        val cloudAudioCount = remember(cloudRecordings) {
                            cloudRecordings.count { it.hasCloudAudio }
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("recordings_hidden_vault_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = "Hidden private vault",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (useBengaliUi) {
                                            "ফোনে হাইড করে সংরক্ষিত • অ্যাকাউন্ট ব্যাকআপ ($cloudAudioCount)"
                                        } else {
                                            "Hidden Vault on Phone • Saved in Account ($cloudAudioCount)"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = if (useBengaliUi) {
                                            "ফাইল ম্যানেজারে হাইড থাকে • লো-সাইজ ভয়েস (~০.১২ MB/মিনিট), শুধু অ্যাপেই প্লে হবে।"
                                        } else {
                                            "Hidden from File Manager • Compact voice (~0.12 MB/min), plays privately in app."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (filtered.isEmpty()) {
                                        Toast.makeText(context, strings.exportCsvEmptyMsg, Toast.LENGTH_SHORT).show()
                                    } else {
                                        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                                        exportCsvLauncher.launch("droidlink-call-recordings-$stamp.csv")
                                    }
                                },
                                enabled = filtered.isNotEmpty(),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("export_csv_recordings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = strings.exportCsvBtn,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = strings.exportCsvBtn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = onSyncAll,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("sync_all_recordings_button")
                            ) {
                                Icon(Icons.Filled.Sync, contentDescription = strings.syncAllWebsite, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = strings.syncAllWebsite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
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
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = localPhoneFilter,
                            onValueChange = { next ->
                                localPhoneFilter = next
                                onPhoneNumberFilterChange(next)
                            },
                            placeholder = {
                                Text(
                                    text = strings.recPhoneFilterPlaceholder,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Phone,
                                    contentDescription = strings.recPhoneFilterPlaceholder,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            trailingIcon = {
                                if (localPhoneFilter.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            localPhoneFilter = ""
                                            onPhoneNumberFilterChange("")
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("recordings_phone_filter_clear_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = strings.recClearPhoneBtn
                                        )
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1.15f)
                                .testTag("recordings_phone_filter_input")
                        )

                        Surface(
                            onClick = { showDatePicker = true },
                            shape = RoundedCornerShape(14.dp),
                            color = if (activeDateIso.isNotEmpty()) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                1.dp,
                                if (activeDateIso.isNotEmpty()) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                }
                            ),
                            modifier = Modifier
                                .weight(0.95f)
                                .height(56.dp)
                                .testTag("recordings_date_filter_input")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(start = 12.dp, end = if (activeDateIso.isNotEmpty()) 0.dp else 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DateRange,
                                    contentDescription = strings.recSpecificDatePlaceholder,
                                    tint = if (activeDateIso.isNotEmpty()) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = activeDateIso.ifEmpty { strings.recSpecificDatePlaceholder },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (activeDateIso.isNotEmpty()) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (activeDateIso.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            localDateFilter = ""
                                            onSpecificDateFilterChange("")
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("recordings_date_filter_clear_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = strings.recClearDateBtn,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = filterStarredOnly,
                            onClick = { filterStarredOnly = !filterStarredOnly },
                            label = {
                                Text(if (useBengaliUi) "স্টার (${starredIds.size})" else "Starred (${starredIds.size})")
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (filterStarredOnly) Icons.Filled.Star else Icons.Filled.StarOutline,
                                    contentDescription = "Starred recordings",
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier.testTag("filter_starred")
                        )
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

                    Spacer(modifier = Modifier.height(8.dp))

                    AutoDeleteRetentionCard(
                        retentionDays = retentionDays,
                        useBengali = useBengaliUi,
                        onSelectRetentionDays = onSetRetentionDays
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = phoneSearchOnly,
                                onClick = { onTogglePhoneSearchOnly(!phoneSearchOnly) },
                                label = { Text(strings.recPhoneOnlyChip) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Call,
                                        contentDescription = strings.recPhoneOnlyChip,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("filter_phone_only_chip")
                            )
                            FilterChip(
                                selected = filterHasGpsOnly,
                                onClick = { filterHasGpsOnly = !filterHasGpsOnly },
                                label = { Text(if (useBengaliUi) "GPS আছে" else "Has GPS") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.LocationOn,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("filter_has_gps_chip")
                            )
                            FilterChip(
                                selected = filterHasNotesOnly,
                                onClick = { filterHasNotesOnly = !filterHasNotesOnly },
                                label = { Text(if (useBengaliUi) "নোট আছে" else "Has Notes") },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("filter_has_notes_chip")
                            )
                            FilterChip(
                                selected = filterHasTagsOnly,
                                onClick = { filterHasTagsOnly = !filterHasTagsOnly },
                                label = { Text(if (useBengaliUi) "ট্যাগ আছে" else "Has Tags") },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("filter_has_tags_chip")
                            )
                            FilterChip(
                                selected = showAdvancedFilters,
                                onClick = { showAdvancedFilters = !showAdvancedFilters },
                                label = { Text(strings.recAdvancedFiltersBtn) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Tune,
                                        contentDescription = strings.recAdvancedFiltersBtn,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                trailingIcon = {
                                    Icon(
                                        imageVector = if (showAdvancedFilters) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("toggle_advanced_filters_button")
                            )
                        }
                        if (hasActiveFilter) {
                            TextButton(
                                onClick = resetAllFilters,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("recordings_header_reset_filters_button")
                            ) {
                                Text(strings.recClearFiltersBtn)
                            }
                        }
                    }

                    if (filtered.isNotEmpty()) {
                        val (durPair, gpsPair, topPhone) = analytics
                        val totalTalkLabel = formatDurationCompactMs(durPair.first)
                        val avgTalkLabel = formatDurationCompactMs(durPair.second)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .testTag("recordings_analytics_strip")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AnalyticsMetricPill(
                                    label = if (useBengaliUi) "মোট সময়" else "Talk Time",
                                    value = totalTalkLabel,
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                AnalyticsMetricPill(
                                    label = if (useBengaliUi) "গড়" else "Avg",
                                    value = avgTalkLabel,
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                AnalyticsMetricPill(
                                    label = "GPS",
                                    value = "${gpsPair.first}/${filtered.size} (${gpsPair.second}%)",
                                    containerColor = if (gpsPair.first > 0) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    contentColor = if (gpsPair.first > 0) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                if (topPhone != null) {
                                    AssistChip(
                                        onClick = {
                                            localPhoneFilter = topPhone.first
                                            onPhoneNumberFilterChange(topPhone.first)
                                        },
                                        label = {
                                            Text(
                                                text = if (useBengaliUi) {
                                                    "সর্বোচ্চ: ${topPhone.first} (${topPhone.second})"
                                                } else {
                                                    "Top: ${topPhone.first} (${topPhone.second})"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("recordings_top_phone_chip")
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = showAdvancedFilters,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                            tonalElevation = 2.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .testTag("recordings_advanced_filters_panel")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Sort,
                                        contentDescription = strings.recSortLabel,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = strings.recSortLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    RecordingSortOrder.entries.forEach { order ->
                                        val sortLabel = when (order) {
                                            RecordingSortOrder.DATE_DESC -> strings.recSortNewest
                                            RecordingSortOrder.DATE_ASC -> strings.recSortOldest
                                            RecordingSortOrder.DURATION_DESC -> strings.recSortLongest
                                            RecordingSortOrder.DURATION_ASC -> strings.recSortShortest
                                            RecordingSortOrder.PHONE_MATCH -> strings.recSortPhoneMatch
                                        }
                                        FilterChip(
                                            selected = selectedSortOrder == order,
                                            onClick = { onSelectSortOrder(order) },
                                            label = { Text(sortLabel) },
                                            modifier = Modifier.testTag("sort_${order.name.lowercase()}")
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DateRange,
                                        contentDescription = strings.recDateLabel,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = strings.recDateLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    RecordingDateFilter.entries.forEach { dateFilter ->
                                        val dateLabel = when (dateFilter) {
                                            RecordingDateFilter.ALL -> strings.recDateAll
                                            RecordingDateFilter.TODAY -> strings.recDateToday
                                            RecordingDateFilter.LAST_7_DAYS -> strings.recDate7Days
                                            RecordingDateFilter.LAST_30_DAYS -> strings.recDate30Days
                                        }
                                        FilterChip(
                                            selected = selectedDateFilter == dateFilter,
                                            onClick = { onSelectDateFilter(dateFilter) },
                                            label = { Text(dateLabel) },
                                            modifier = Modifier.testTag("date_filter_${dateFilter.name.lowercase()}")
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Schedule,
                                        contentDescription = strings.recSortLongest,
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Duration",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp),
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
                            }
                        }
                    }
                }
            }

            if (showDatePicker) {
                item(key = "recordings_date_picker_anchor") {
                    val datePickerState = rememberDatePickerState()
                    DatePickerDialog(
                        onDismissRequest = { showDatePicker = false },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    val selectedMillis = datePickerState.selectedDateMillis
                                    if (selectedMillis != null) {
                                        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                                            timeInMillis = selectedMillis
                                        }
                                        val iso = String.format(
                                            Locale.US,
                                            "%04d-%02d-%02d",
                                            cal.get(Calendar.YEAR),
                                            cal.get(Calendar.MONTH) + 1,
                                            cal.get(Calendar.DAY_OF_MONTH)
                                        )
                                        localDateFilter = iso
                                        onSpecificDateFilterChange(iso)
                                        if (selectedDateFilter != RecordingDateFilter.ALL) {
                                            onSelectDateFilter(RecordingDateFilter.ALL)
                                        }
                                    }
                                    showDatePicker = false
                                },
                                modifier = Modifier.testTag("recordings_date_picker_confirm")
                            ) {
                                Text("OK")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = { showDatePicker = false },
                                modifier = Modifier.testTag("recordings_date_picker_cancel")
                            ) {
                                Text("Cancel")
                            }
                        },
                        modifier = Modifier.testTag("recordings_date_picker_dialog")
                    ) {
                        DatePicker(state = datePickerState)
                    }
                }
            }

            if (filtered.isEmpty()) {
                item(key = "recordings_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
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
                                    onClick = resetAllFilters,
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
                }
            } else {
                val cloudAudioMap = cloudRecordings.associateBy { it.id }
                items(filtered, key = { it.id }) { item ->
                    val docId = "rec_${item.id}"
                    val hasAccountAudio = cloudAudioMap[docId]?.hasCloudAudio == true
                    val isUploadingAudio = docId in audioUploadingIds
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        RecordingItemCard(
                            item = item,
                            strings = strings,
                            isPlaying = playingId == item.id,
                            isStarred = item.id in starredIds,
                            hasAccountAudio = hasAccountAudio,
                            isUploadingAccountAudio = isUploadingAudio,
                            isAccountSignedIn = isAccountSignedIn,
                            playingPositionMs = if (playingId == item.id) playingPositionMs else 0L,
                            playingDurationMs = if (playingId == item.id) playingDurationMs else item.durationMs,
                            playbackSpeed = playbackSpeed,
                            onChangePlaybackSpeed = onChangePlaybackSpeed,
                            onSeekPlaybackFraction = onSeekPlaybackFraction,
                            onToggleStar = { onToggleStar(item.id) },
                            onShare = {
                                RecordingShareHelper.shareRecording(
                                    context = context,
                                    recording = item,
                                    lanOrTailscaleBaseUrl = portalBaseUrl
                                )
                            },
                            onTogglePlay = { onTogglePlay(item) },
                            onUploadNow = {
                                onUploadNow(item.id)
                                if (isAccountSignedIn && !hasAccountAudio) {
                                    onBackupRecordingToAccount(item)
                                }
                            },
                            onBackupToAccount = { onBackupRecordingToAccount(item) },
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
                            },
                            onSaveNotes = { notes -> onSaveNotes(item.id, notes) },
                            onOpenNotesModal = { notesModalTargetRecording = item }
                        )
                    }
                }
            }

            val localDocIds = recordings.map { "rec_${it.id}" }.toSet()
            val remoteAccountRecordings = cloudRecordings.filter {
                it.hasCloudAudio && it.id !in localDocIds
            }
            if (remoteAccountRecordings.isNotEmpty()) {
                item(key = "account_recordings_header") {
                    Text(
                        text = if (useBengaliUi) {
                            "অ্যাকাউন্টে সংরক্ষিত (অন্য ফোন থেকে)"
                        } else {
                            "Saved in Account (Other Phones)"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
                items(remoteAccountRecordings, key = { "cloud_${it.id}" }) { cloudRec ->
                    val cloudKey = -100_000L - kotlin.math.abs(cloudRec.id.hashCode().toLong() % 1_000_000L)
                    val isPlayingCloud = playingId == cloudKey
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        ConsoleCard(
                            isActive = isPlayingCloud,
                            accentColor = MaterialTheme.colorScheme.tertiary
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CloudDone,
                                        contentDescription = "Saved in Google Account",
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = cloudRec.title.ifBlank { "Call Recording" },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${cloudRec.deviceName} • ${cloudRec.durationMs / 1000}s • ${String.format(Locale.US, "%.1f KB", cloudRec.fileSizeBytes / 1024f)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    FilledTonalIconButton(
                                        onClick = { onPlayCloudRecording(cloudRec) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("play_cloud_recording_${cloudRec.id}")
                                    ) {
                                        Icon(
                                            imageVector = if (isPlayingCloud) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                            contentDescription = if (isPlayingCloud) "Pause" else "Play"
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteCloudRecording(cloudRec) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("delete_cloud_recording_${cloudRec.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = "Delete from account",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                AnimatedVisibility(visible = isPlayingCloud) {
                                    WaveformPlayerBar(
                                        recordingId = cloudKey,
                                        positionMs = playingPositionMs,
                                        durationMs = playingDurationMs.coerceAtLeast(cloudRec.durationMs),
                                        playbackSpeed = playbackSpeed,
                                        onSeekFraction = onSeekPlaybackFraction,
                                        onChangeSpeed = onChangePlaybackSpeed
                                    )
                                }
                            }
                        }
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

    val notesModalTarget = notesModalTargetRecording
    if (notesModalTarget != null) {
        RichTextNoteModal(
            recording = notesModalTarget,
            strings = strings,
            onSave = { updatedNotes -> onSaveNotes(notesModalTarget.id, updatedNotes) },
            onDismiss = { notesModalTargetRecording = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordingItemCard(
    item: CallRecordingEntity,
    strings: LocalizedText,
    isPlaying: Boolean,
    isStarred: Boolean,
    hasAccountAudio: Boolean = false,
    isUploadingAccountAudio: Boolean = false,
    isAccountSignedIn: Boolean = false,
    playingPositionMs: Long,
    playingDurationMs: Long,
    playbackSpeed: Float,
    onChangePlaybackSpeed: (Float) -> Unit,
    onSeekPlaybackFraction: (Float) -> Unit,
    onToggleStar: () -> Unit,
    onShare: () -> Unit,
    onTogglePlay: () -> Unit,
    onUploadNow: () -> Unit,
    onBackupToAccount: () -> Unit = {},
    onDelete: () -> Unit,
    onOpenAddTag: () -> Unit,
    onOpenMap: () -> Unit,
    onRemoveTag: (String) -> Unit,
    onTagClick: (String) -> Unit,
    onSaveNotes: (String) -> Unit,
    onOpenNotesModal: () -> Unit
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

        RichTextNotesInlineSection(
            item = item,
            strings = strings,
            onSaveNotes = onSaveNotes,
            onOpenModal = onOpenNotesModal
        )

        AnimatedVisibility(visible = isPlaying) {
            WaveformPlayerBar(
                recordingId = item.id,
                positionMs = playingPositionMs,
                durationMs = playingDurationMs.coerceAtLeast(item.durationMs),
                playbackSpeed = playbackSpeed,
                onSeekFraction = onSeekPlaybackFraction,
                onChangeSpeed = onChangePlaybackSpeed
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                IconButton(
                    onClick = onToggleStar,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("star_recording_${item.id}")
                ) {
                    Icon(
                        imageVector = if (isStarred) Icons.Filled.Star else Icons.Filled.StarOutline,
                        contentDescription = if (isStarred) "Unstar recording" else "Star recording",
                        tint = if (isStarred) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onShare,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("share_recording_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Share recording"
                    )
                }
                if (isUploadingAccountAudio) {
                    Box(
                        modifier = Modifier.size(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    }
                } else if (hasAccountAudio) {
                    Icon(
                        imageVector = Icons.Filled.CloudDone,
                        contentDescription = "Saved in Google Account",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(22.dp)
                    )
                } else if (isAccountSignedIn) {
                    FilledTonalIconButton(
                        onClick = onBackupToAccount,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("backup_account_recording_${item.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudUpload,
                            contentDescription = "Save audio to Google account"
                        )
                    }
                } else if (!isSynced) {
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
                            .padding(8.dp)
                            .size(22.dp)
                    )
                }
                if (hasGps || item.localPhoneNumber.isNotBlank() || item.phoneNumber.isNotBlank()) {
                    IconButton(
                        onClick = onOpenMap,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("view_recording_map_${item.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Map,
                            contentDescription = strings.recSavedMapBtn
                        )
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
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = strings.openGoogleMapsBtn, modifier = Modifier.size(16.dp))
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

private fun escapeCsvField(value: String): String {
    return if (value.any { it == '"' || it == ',' || it == '\r' || it == '\n' }) {
        "\"" + value.replace("\"", "\"\"") + "\""
    } else {
        value
    }
}

private fun buildFilteredRecordingsCsv(recordings: List<CallRecordingEntity>): String {
    val sb = StringBuilder()
    val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    val headers = listOf("Name", "Duration", "Phone Number", "Tags", "Date", "Call Mode", "Device SIM", "Location", "Notes")
    sb.append(headers.joinToString(",") { escapeCsvField(it) }).append("\r\n")
    recordings.forEach { rec ->
        val totalSecs = (rec.durationMs / 1000L).coerceAtLeast(0L)
        val durStr = "%02d:%02d".format(totalSecs / 60L, totalSecs % 60L)
        val ts = if (rec.createdAt > 0L) rec.createdAt else rec.capturedAtLocationMs
        val dateStr = if (ts > 0L) dateFmt.format(Date(ts)) else ""
        val tagsStr = rec.tagList().joinToString("; ")
        val locStr = if (rec.gpsLat != null && rec.gpsLon != null) {
            val coords = "%.5f, %.5f".format(Locale.US, rec.gpsLat, rec.gpsLon)
            if (rec.locationLabel.isNotBlank()) "${rec.locationLabel} ($coords)" else coords
        } else {
            rec.locationLabel
        }
        val cols = listOf(
            rec.title.ifBlank { "Call Recording" },
            durStr,
            rec.phoneNumber,
            tagsStr,
            dateStr,
            rec.callMode,
            rec.localPhoneNumber,
            locStr,
            rec.notes
        )
        sb.append(cols.joinToString(",") { escapeCsvField(it) }).append("\r\n")
    }
    return sb.toString()
}

@Composable
private fun AnalyticsMetricPill(
    label: String,
    value: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor
    ) {
        Text(
            text = "$label: $value",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

private fun formatDurationCompactMs(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    if (totalSec < 60L) return "${totalSec}s"
    val mins = totalSec / 60L
    val remSec = totalSec % 60L
    if (mins < 60L) return if (remSec > 0L) "${mins}m ${remSec}s" else "${mins}m"
    val hrs = mins / 60L
    val remMin = mins % 60L
    return if (remMin > 0L) "${hrs}h ${remMin}m" else "${hrs}h"
}
