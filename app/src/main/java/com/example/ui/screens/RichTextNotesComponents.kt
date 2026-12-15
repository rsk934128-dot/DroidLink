package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.CallRecordingEntity
import com.example.ui.LocalizedText

@Composable
fun RichTextNotesInlineSection(
    item: CallRecordingEntity,
    strings: LocalizedText,
    onSaveNotes: (String) -> Unit,
    onOpenModal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var notesExpanded by rememberSaveable(item.id) { mutableStateOf(false) }
    var isEditingInline by remember(item.id) { mutableStateOf(false) }
    var previewInInlineEdit by remember(item.id) { mutableStateOf(false) }
    var draftValue by remember(item.id, item.notes) {
        mutableStateOf(TextFieldValue(item.notes, TextRange(item.notes.length)))
    }

    val checklistStats = remember(item.notes) {
        RichTextNotesHelper.countChecklistProgress(item.notes)
    }
    val previewSummary = remember(item.notes) {
        RichTextNotesHelper.stripFormattingForPreview(item.notes)
    }
    val isBengali = remember(strings) { strings.recNotesSaveBtn.any { it in '\u0980'..'\u09FF' } }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(
            1.dp,
            if (notesExpanded || item.notes.isNotBlank()) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            }
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { notesExpanded = !notesExpanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("toggle_notes_recording_${item.id}"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Description,
                        contentDescription = strings.recNotesTitle,
                        tint = if (item.notes.isNotBlank()) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.recNotesTitle,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (!notesExpanded && previewSummary.isNotBlank()) {
                            Text(
                                text = previewSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (checklistStats.second > 0) {
                        StatusPill(
                            text = "${checklistStats.first}/${checklistStats.second}",
                            active = checklistStats.first == checklistStats.second,
                            accentColor = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    if (item.notes.isNotBlank()) {
                        StatusPill(
                            text = strings.recNotesSavedBadge,
                            active = true,
                            accentColor = MaterialTheme.colorScheme.primary
                        )
                    }
                    Icon(
                        imageVector = if (notesExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = strings.recNotesTitle,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(
                visible = notesExpanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isEditingInline) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = !previewInInlineEdit,
                                    onClick = { previewInInlineEdit = false },
                                    label = { Text(strings.recNotesWriteBtn) },
                                    modifier = Modifier.testTag("inline_notes_write_tab_${item.id}")
                                )
                                FilterChip(
                                    selected = previewInInlineEdit,
                                    onClick = { previewInInlineEdit = true },
                                    label = { Text(strings.recNotesPreviewBtn) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Visibility,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    modifier = Modifier.testTag("inline_notes_preview_tab_${item.id}")
                                )
                            }
                            FilledTonalIconButton(
                                onClick = {
                                    isEditingInline = false
                                    onOpenModal()
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("inline_expand_notes_modal_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.OpenInFull,
                                    contentDescription = strings.recNotesOpenModalBtn
                                )
                            }
                        }

                        if (!previewInInlineEdit) {
                            RichFormattingToolbar(
                                strings = strings,
                                onFormat = { fmt ->
                                    draftValue = RichTextNotesHelper.applyFormat(draftValue, fmt)
                                },
                                onInsertTemplate = {
                                    val template = RichTextNotesHelper.buildSummaryTemplate(isBengali)
                                    draftValue = if (draftValue.text.isBlank()) {
                                        TextFieldValue(template, TextRange(template.length))
                                    } else {
                                        RichTextNotesHelper.insertSnippet(draftValue, template)
                                    }
                                },
                                tagPrefix = "inline_${item.id}"
                            )

                            val visualTransformation = rememberRichMarkdownVisualTransformation()
                            OutlinedTextField(
                                value = draftValue,
                                onValueChange = { next ->
                                    if (next.text.length <= MAX_RECORDING_NOTES_CHARS) {
                                        draftValue = next
                                    }
                                },
                                placeholder = { Text(strings.recNotesPlaceholder) },
                                visualTransformation = visualTransformation,
                                minLines = 4,
                                maxLines = 10,
                                supportingText = {
                                    Text("${draftValue.text.length} / $MAX_RECORDING_NOTES_CHARS")
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("notes_input_recording_${item.id}")
                            )
                        } else {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("inline_notes_preview_surface_${item.id}")
                            ) {
                                if (draftValue.text.isBlank()) {
                                    Text(
                                        text = strings.recNotesEmptyHint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                } else {
                                    RichTextNotesDisplay(
                                        notes = draftValue.text,
                                        onToggleChecklistLine = { lineIdx ->
                                            val updated = RichTextNotesHelper.toggleChecklistLine(draftValue.text, lineIdx)
                                            draftValue = TextFieldValue(updated, TextRange(updated.length))
                                        },
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    onSaveNotes(draftValue.text)
                                    isEditingInline = false
                                    previewInInlineEdit = false
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("save_notes_recording_${item.id}")
                            ) {
                                Text(
                                    text = strings.recNotesSaveBtn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    draftValue = TextFieldValue(item.notes, TextRange(item.notes.length))
                                    isEditingInline = false
                                    previewInInlineEdit = false
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("cancel_notes_recording_${item.id}")
                            ) {
                                Text(strings.recNotesCancelBtn)
                            }
                        }
                    } else {
                        if (item.notes.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("rich_notes_rendered_${item.id}")
                            ) {
                                RichTextNotesDisplay(
                                    notes = item.notes,
                                    onToggleChecklistLine = { lineIdx ->
                                        val updated = RichTextNotesHelper.toggleChecklistLine(item.notes, lineIdx)
                                        onSaveNotes(updated)
                                    },
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        } else {
                            Text(
                                text = strings.recNotesEmptyHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    draftValue = TextFieldValue(item.notes, TextRange(item.notes.length))
                                    isEditingInline = true
                                    previewInInlineEdit = false
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("edit_notes_recording_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = strings.recNotesEditBtn,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (item.notes.isNotBlank()) strings.recNotesEditBtn else strings.recNotesAddBtn
                                )
                            }
                            FilledTonalButton(
                                onClick = onOpenModal,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("open_notes_modal_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.OpenInFull,
                                    contentDescription = strings.recNotesOpenModalBtn,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.recNotesOpenModalBtn)
                            }
                            if (item.notes.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(item.notes))
                                        Toast.makeText(context, strings.recNotesCopyBtn, Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("copy_notes_recording_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = strings.recNotesCopyBtn,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(strings.recNotesCopyBtn)
                                }
                                TextButton(
                                    onClick = {
                                        draftValue = TextFieldValue("")
                                        onSaveNotes("")
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("clear_notes_recording_${item.id}")
                                ) {
                                    Text(
                                        text = strings.recNotesClearBtn,
                                        color = MaterialTheme.colorScheme.error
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

@Composable
fun RichTextNoteModal(
    recording: CallRecordingEntity,
    strings: LocalizedText,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val isBengali = remember(strings) { strings.recNotesSaveBtn.any { it in '\u0980'..'\u09FF' } }
    var editorValue by remember(recording.id, recording.notes) {
        mutableStateOf(TextFieldValue(recording.notes, TextRange(recording.notes.length)))
    }
    var isPreviewMode by remember(recording.id) { mutableStateOf(false) }

    val quickSnippets = remember(isBengali) {
        if (isBengali) {
            listOf(
                strings.recNotesQuickKeyPoints to "## আলোচনার মূল পয়েন্ট\n- ",
                strings.recNotesQuickDecisions to "## সিদ্ধান্ত\n- ",
                strings.recNotesQuickActionItem to "## করণীয়\n- [ ] ",
                strings.recNotesQuickFollowUp to "> ফলো-আপ: "
            )
        } else {
            listOf(
                strings.recNotesQuickKeyPoints to "## Key Points\n- ",
                strings.recNotesQuickDecisions to "## Decisions\n- ",
                strings.recNotesQuickActionItem to "## Action Items\n- [ ] ",
                strings.recNotesQuickFollowUp to "> Follow-up: "
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .padding(14.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .testTag("rich_text_notes_modal")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.recNotesModalTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            val sub = listOfNotNull(
                                recording.title.takeIf { it.isNotBlank() },
                                recording.phoneNumber.takeIf { it.isNotBlank() }
                            ).joinToString(" • ")
                            if (sub.isNotBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("close_notes_modal_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = strings.recNotesCancelBtn)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !isPreviewMode,
                                onClick = { isPreviewMode = false },
                                label = { Text(strings.recNotesWriteBtn) },
                                modifier = Modifier.testTag("modal_notes_mode_write")
                            )
                            FilterChip(
                                selected = isPreviewMode,
                                onClick = { isPreviewMode = true },
                                label = { Text(strings.recNotesPreviewBtn) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Visibility,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                modifier = Modifier.testTag("modal_notes_mode_preview")
                            )
                        }
                        Text(
                            text = "${editorValue.text.length} / $MAX_RECORDING_NOTES_CHARS",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (!isPreviewMode) {
                        RichFormattingToolbar(
                            strings = strings,
                            onFormat = { fmt ->
                                editorValue = RichTextNotesHelper.applyFormat(editorValue, fmt)
                            },
                            onInsertTemplate = {
                                val template = RichTextNotesHelper.buildSummaryTemplate(isBengali)
                                editorValue = if (editorValue.text.isBlank()) {
                                    TextFieldValue(template, TextRange(template.length))
                                } else {
                                    RichTextNotesHelper.insertSnippet(editorValue, template)
                                }
                            },
                            tagPrefix = "modal"
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            quickSnippets.forEach { (label, snippet) ->
                                AssistChip(
                                    onClick = {
                                        editorValue = RichTextNotesHelper.insertSnippet(editorValue, snippet)
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }

                        val visualTransformation = rememberRichMarkdownVisualTransformation()
                        OutlinedTextField(
                            value = editorValue,
                            onValueChange = { next ->
                                if (next.text.length <= MAX_RECORDING_NOTES_CHARS) {
                                    editorValue = next
                                }
                            },
                            placeholder = { Text(strings.recNotesPlaceholder) },
                            visualTransformation = visualTransformation,
                            minLines = 5,
                            maxLines = 10,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 130.dp, max = 240.dp)
                                .testTag("modal_notes_editor_input")
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 130.dp, max = 260.dp)
                                .verticalScroll(rememberScrollState())
                                .testTag("modal_notes_preview_surface")
                        ) {
                            if (editorValue.text.isBlank()) {
                                Text(
                                    text = strings.recNotesEmptyHint,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp)
                                )
                            } else {
                                RichTextNotesDisplay(
                                    notes = editorValue.text,
                                    onToggleChecklistLine = { lineIdx ->
                                        val updated = RichTextNotesHelper.toggleChecklistLine(editorValue.text, lineIdx)
                                        editorValue = TextFieldValue(updated, TextRange(updated.length))
                                    },
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (editorValue.text.isNotBlank()) {
                            TextButton(
                                onClick = { editorValue = TextFieldValue("") },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("modal_clear_notes_button")
                            ) {
                                Text(strings.recNotesClearBtn, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("modal_cancel_notes_button")
                        ) {
                            Text(strings.recNotesCancelBtn)
                        }
                        Button(
                            onClick = {
                                onSave(editorValue.text)
                                onDismiss()
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("modal_save_notes_button")
                        ) {
                            Text(strings.recNotesSaveBtn)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RichFormattingToolbar(
    strings: LocalizedText,
    onFormat: (RichNoteFormat) -> Unit,
    onInsertTemplate: () -> Unit,
    tagPrefix: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolbarIconAction(
            icon = Icons.Filled.FormatBold,
            contentDescription = "Bold",
            testTag = "${tagPrefix}_fmt_bold",
            onClick = { onFormat(RichNoteFormat.BOLD) }
        )
        ToolbarIconAction(
            icon = Icons.Filled.FormatItalic,
            contentDescription = "Italic",
            testTag = "${tagPrefix}_fmt_italic",
            onClick = { onFormat(RichNoteFormat.ITALIC) }
        )
        ToolbarIconAction(
            icon = Icons.Filled.FormatUnderlined,
            contentDescription = "Underline",
            testTag = "${tagPrefix}_fmt_underline",
            onClick = { onFormat(RichNoteFormat.UNDERLINE) }
        )
        ToolbarIconAction(
            icon = Icons.Filled.FormatStrikethrough,
            contentDescription = "Strikethrough",
            testTag = "${tagPrefix}_fmt_strike",
            onClick = { onFormat(RichNoteFormat.STRIKETHROUGH) }
        )
        ToolbarIconAction(
            icon = Icons.Filled.Code,
            contentDescription = "Highlight",
            testTag = "${tagPrefix}_fmt_code",
            onClick = { onFormat(RichNoteFormat.HIGHLIGHT_CODE) }
        )
        ToolbarIconAction(
            icon = Icons.Filled.Title,
            contentDescription = "Heading",
            testTag = "${tagPrefix}_fmt_heading",
            onClick = { onFormat(RichNoteFormat.HEADING) }
        )
        ToolbarIconAction(
            icon = Icons.AutoMirrored.Filled.FormatListBulleted,
            contentDescription = "Bullet List",
            testTag = "${tagPrefix}_fmt_bullet",
            onClick = { onFormat(RichNoteFormat.BULLET_LIST) }
        )
        ToolbarIconAction(
            icon = Icons.Filled.FormatListNumbered,
            contentDescription = "Numbered List",
            testTag = "${tagPrefix}_fmt_numbered",
            onClick = { onFormat(RichNoteFormat.NUMBERED_LIST) }
        )
        ToolbarIconAction(
            icon = Icons.Filled.CheckBox,
            contentDescription = "Checklist",
            testTag = "${tagPrefix}_fmt_checklist",
            onClick = { onFormat(RichNoteFormat.CHECKLIST) }
        )
        ToolbarIconAction(
            icon = Icons.Filled.FormatQuote,
            contentDescription = "Quote",
            testTag = "${tagPrefix}_fmt_quote",
            onClick = { onFormat(RichNoteFormat.BLOCKQUOTE) }
        )
        FilledTonalButton(
            onClick = onInsertTemplate,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            modifier = Modifier
                .height(48.dp)
                .testTag("${tagPrefix}_fmt_template")
        ) {
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = strings.recNotesTemplateBtn,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(strings.recNotesTemplateBtn, maxLines = 1)
        }
    }
}

@Composable
private fun ToolbarIconAction(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun RichTextNotesDisplay(
    notes: String,
    modifier: Modifier = Modifier,
    onToggleChecklistLine: ((Int) -> Unit)? = null
) {
    val blocks = remember(notes) { RichTextNotesHelper.parseBlocks(notes) }
    val codeBg = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
    val codeFg = MaterialTheme.colorScheme.onSecondaryContainer
    val strikeColor = MaterialTheme.colorScheme.onSurfaceVariant

    SelectionContainer {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            blocks.forEach { block ->
                when (block) {
                    is RichNoteBlock.SpacerLine -> {
                        Spacer(modifier = Modifier.height(3.dp))
                    }
                    is RichNoteBlock.Heading -> {
                        val styled = RichTextNotesHelper.parseInlineAnnotated(
                            block.text,
                            codeBackground = codeBg,
                            codeForeground = codeFg,
                            mutedStrikeColor = strikeColor
                        )
                        Text(
                            text = styled,
                            style = if (block.level <= 1) {
                                MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            } else {
                                MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            },
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    is RichNoteBlock.Quote -> {
                        val styled = RichTextNotesHelper.parseInlineAnnotated(
                            block.text,
                            codeBackground = codeBg,
                            codeForeground = codeFg,
                            mutedStrikeColor = strikeColor
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(18.dp)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = styled,
                                style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    is RichNoteBlock.BulletItem -> {
                        val styled = RichTextNotesHelper.parseInlineAnnotated(
                            block.text,
                            codeBackground = codeBg,
                            codeForeground = codeFg,
                            mutedStrikeColor = strikeColor
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                            Text(
                                text = styled,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    is RichNoteBlock.NumberedItem -> {
                        val styled = RichTextNotesHelper.parseInlineAnnotated(
                            block.text,
                            codeBackground = codeBg,
                            codeForeground = codeFg,
                            mutedStrikeColor = strikeColor
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = block.numberLabel,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                            Text(
                                text = styled,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    is RichNoteBlock.ChecklistItem -> {
                        val styled = RichTextNotesHelper.parseInlineAnnotated(
                            block.text,
                            codeBackground = codeBg,
                            codeForeground = codeFg,
                            mutedStrikeColor = strikeColor
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .then(
                                    if (onToggleChecklistLine != null) {
                                        Modifier
                                            .clickable { onToggleChecklistLine(block.lineIndex) }
                                            .heightIn(min = 48.dp)
                                            .testTag("rich_note_checklist_${block.lineIndex}")
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (block.checked) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                                contentDescription = if (block.checked) "Completed" else "Pending",
                                tint = if (block.checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = styled,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    textDecoration = if (block.checked) TextDecoration.LineThrough else TextDecoration.None
                                ),
                                color = if (block.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    is RichNoteBlock.Paragraph -> {
                        val styled = RichTextNotesHelper.parseInlineAnnotated(
                            block.text,
                            codeBackground = codeBg,
                            codeForeground = codeFg,
                            mutedStrikeColor = strikeColor
                        )
                        Text(
                            text = styled,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberRichMarkdownVisualTransformation(): RichMarkdownVisualTransformation {
    val markerColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val headingColor = MaterialTheme.colorScheme.primary
    val quoteColor = MaterialTheme.colorScheme.onSurfaceVariant
    val codeBg = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
    val codeFg = MaterialTheme.colorScheme.onSecondaryContainer
    return remember(markerColor, headingColor, quoteColor, codeBg, codeFg) {
        RichMarkdownVisualTransformation(
            markerColor = markerColor,
            headingColor = headingColor,
            quoteColor = quoteColor,
            codeBackground = codeBg,
            codeForeground = codeFg
        )
    }
}
