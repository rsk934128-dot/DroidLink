package com.example.ui.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp

const val MAX_RECORDING_NOTES_CHARS = 4000

enum class RichNoteFormat {
    BOLD,
    ITALIC,
    UNDERLINE,
    STRIKETHROUGH,
    HIGHLIGHT_CODE,
    HEADING,
    BULLET_LIST,
    NUMBERED_LIST,
    CHECKLIST,
    BLOCKQUOTE
}

sealed interface RichNoteBlock {
    val lineIndex: Int

    data class Heading(
        override val lineIndex: Int,
        val level: Int,
        val text: String
    ) : RichNoteBlock

    data class Quote(
        override val lineIndex: Int,
        val text: String
    ) : RichNoteBlock

    data class BulletItem(
        override val lineIndex: Int,
        val text: String
    ) : RichNoteBlock

    data class NumberedItem(
        override val lineIndex: Int,
        val numberLabel: String,
        val text: String
    ) : RichNoteBlock

    data class ChecklistItem(
        override val lineIndex: Int,
        val checked: Boolean,
        val text: String
    ) : RichNoteBlock

    data class Paragraph(
        override val lineIndex: Int,
        val text: String
    ) : RichNoteBlock

    data class SpacerLine(
        override val lineIndex: Int
    ) : RichNoteBlock
}

object RichTextNotesHelper {
    private val headingRegex = Regex("^(#{1,3})\\s+(.*)$")
    private val checklistRegex = Regex("^[-*]\\s+\\[([ xX])]\\s*(.*)$")
    private val bulletRegex = Regex("^[-*•]\\s+(.*)$")
    private val numberedRegex = Regex("^(\\d+\\.)\\s+(.*)$")
    private val quoteRegex = Regex("^>\\s?(.*)$")

    fun buildSummaryTemplate(useBengali: Boolean): String {
        return if (useBengali) {
            """
            ## আলোচনার মূল পয়েন্ট
            - 

            ## সিদ্ধান্ত ও সম্মতি
            - 

            ## করণীয় (Action Items)
            - [ ] 
            """.trimIndent()
        } else {
            """
            ## Key Conversation Points
            - 

            ## Decisions & Agreements
            - 

            ## Action Items
            - [ ] 
            """.trimIndent()
        }
    }

    fun applyFormat(value: TextFieldValue, format: RichNoteFormat): TextFieldValue {
        return when (format) {
            RichNoteFormat.BOLD -> toggleInlineWrapper(value, "**", "bold")
            RichNoteFormat.ITALIC -> toggleInlineWrapper(value, "*", "italic")
            RichNoteFormat.UNDERLINE -> toggleInlineWrapper(value, "__", "underline")
            RichNoteFormat.STRIKETHROUGH -> toggleInlineWrapper(value, "~~", "strikethrough")
            RichNoteFormat.HIGHLIGHT_CODE -> toggleInlineWrapper(value, "`", "key point")
            RichNoteFormat.HEADING -> toggleLinePrefix(value, "## ")
            RichNoteFormat.BULLET_LIST -> toggleLinePrefix(value, "- ")
            RichNoteFormat.NUMBERED_LIST -> toggleNumberedPrefix(value)
            RichNoteFormat.CHECKLIST -> toggleLinePrefix(value, "- [ ] ")
            RichNoteFormat.BLOCKQUOTE -> toggleLinePrefix(value, "> ")
        }
    }

    fun insertSnippet(value: TextFieldValue, snippet: String): TextFieldValue {
        val text = value.text
        val start = value.selection.min.coerceIn(0, text.length)
        val end = value.selection.max.coerceIn(0, text.length)
        val prefixBreak = if (start > 0 && text[start - 1] != '\n') "\n\n" else if (start > 1 && text[start - 2] != '\n') "\n" else ""
        val insertion = prefixBreak + snippet
        val nextText = (text.substring(0, start) + insertion + text.substring(end)).take(MAX_RECORDING_NOTES_CHARS)
        val cursor = (start + insertion.length).coerceAtMost(nextText.length)
        return TextFieldValue(
            text = nextText,
            selection = TextRange(cursor)
        )
    }

    private fun toggleInlineWrapper(
        value: TextFieldValue,
        marker: String,
        placeholder: String
    ): TextFieldValue {
        val text = value.text
        val start = value.selection.min.coerceIn(0, text.length)
        val end = value.selection.max.coerceIn(0, text.length)
        val mLen = marker.length

        if (start == end) {
            // If cursor sits right inside empty or matched wrapper: unwrap if surrounded
            if (start >= mLen && start + mLen <= text.length &&
                text.substring(start - mLen, start) == marker &&
                text.substring(start, start + mLen) == marker
            ) {
                val unwrapped = text.removeRange(start - mLen, start + mLen)
                return TextFieldValue(unwrapped, TextRange(start - mLen))
            }
            val insert = "$marker$placeholder$marker"
            if (text.length + insert.length > MAX_RECORDING_NOTES_CHARS) return value
            val next = text.substring(0, start) + insert + text.substring(end)
            return TextFieldValue(
                text = next,
                selection = TextRange(start + mLen, start + mLen + placeholder.length)
            )
        }

        val selected = text.substring(start, end)
        // Case 1: Selected text itself starts & ends with marker
        if (selected.length >= mLen * 2 && selected.startsWith(marker) && selected.endsWith(marker)) {
            val inner = selected.substring(mLen, selected.length - mLen)
            val next = text.substring(0, start) + inner + text.substring(end)
            return TextFieldValue(next, TextRange(start, start + inner.length))
        }
        // Case 2: Markers surround the selection immediately outside
        if (start >= mLen && end + mLen <= text.length &&
            text.substring(start - mLen, start) == marker &&
            text.substring(end, end + mLen) == marker
        ) {
            val next = text.substring(0, start - mLen) + selected + text.substring(end + mLen)
            return TextFieldValue(next, TextRange(start - mLen, end - mLen))
        }
        // Case 3: Wrap selection
        if (text.length + mLen * 2 > MAX_RECORDING_NOTES_CHARS) return value
        val next = text.substring(0, start) + marker + selected + marker + text.substring(end)
        return TextFieldValue(next, TextRange(start + mLen, end + mLen))
    }

    private fun toggleLinePrefix(value: TextFieldValue, targetPrefix: String): TextFieldValue {
        val text = value.text
        val selStart = value.selection.min.coerceIn(0, text.length)
        val selEnd = value.selection.max.coerceIn(0, text.length)

        val blockStart = text.lastIndexOf('\n', (selStart - 1).coerceAtLeast(0)).let { idx ->
            if (selStart == 0 || idx < 0) 0 else idx + 1
        }
        val blockEnd = text.indexOf('\n', selEnd).let { idx ->
            if (idx < 0) text.length else idx
        }

        val blockText = text.substring(blockStart, blockEnd)
        val lines = blockText.split('\n')
        val nonBlank = lines.filter { it.isNotBlank() }.ifEmpty { lines }
        val allHaveTarget = nonBlank.all { it.startsWith(targetPrefix) }

        val updatedLines = lines.map { line ->
            if (allHaveTarget) {
                if (line.startsWith(targetPrefix)) line.removePrefix(targetPrefix) else line
            } else {
                val stripped = stripKnownLinePrefix(line)
                targetPrefix + stripped
            }
        }
        val replacement = updatedLines.joinToString("\n")
        val nextText = (text.substring(0, blockStart) + replacement + text.substring(blockEnd))
            .take(MAX_RECORDING_NOTES_CHARS)
        val newCursor = (blockStart + replacement.length).coerceAtMost(nextText.length)
        return TextFieldValue(
            text = nextText,
            selection = if (selStart == selEnd) TextRange(newCursor) else TextRange(blockStart, newCursor)
        )
    }

    private fun toggleNumberedPrefix(value: TextFieldValue): TextFieldValue {
        val text = value.text
        val selStart = value.selection.min.coerceIn(0, text.length)
        val selEnd = value.selection.max.coerceIn(0, text.length)

        val blockStart = text.lastIndexOf('\n', (selStart - 1).coerceAtLeast(0)).let { idx ->
            if (selStart == 0 || idx < 0) 0 else idx + 1
        }
        val blockEnd = text.indexOf('\n', selEnd).let { idx ->
            if (idx < 0) text.length else idx
        }

        val blockText = text.substring(blockStart, blockEnd)
        val lines = blockText.split('\n')
        val nonBlank = lines.filter { it.isNotBlank() }.ifEmpty { lines }
        val allNumbered = nonBlank.all { numberedRegex.matches(it) }

        val startNum = if (!allNumbered && blockStart > 0) {
            val prevLineEnd = blockStart - 1
            val prevLineStart = text.lastIndexOf('\n', (prevLineEnd - 1).coerceAtLeast(0)).let {
                if (prevLineEnd == 0 || it < 0) 0 else it + 1
            }
            val prevLine = text.substring(prevLineStart, prevLineEnd)
            val prevMatch = numberedRegex.matchEntire(prevLine)
            prevMatch?.groupValues?.get(1)?.removeSuffix(".")?.toIntOrNull()?.plus(1) ?: 1
        } else {
            1
        }

        var counter = startNum
        val updatedLines = lines.map { line ->
            if (allNumbered) {
                numberedRegex.matchEntire(line)?.groupValues?.get(2) ?: line
            } else {
                val stripped = stripKnownLinePrefix(line)
                "${counter++}. $stripped"
            }
        }
        val replacement = updatedLines.joinToString("\n")
        val nextText = (text.substring(0, blockStart) + replacement + text.substring(blockEnd))
            .take(MAX_RECORDING_NOTES_CHARS)
        val newCursor = (blockStart + replacement.length).coerceAtMost(nextText.length)
        return TextFieldValue(
            text = nextText,
            selection = if (selStart == selEnd) TextRange(newCursor) else TextRange(blockStart, newCursor)
        )
    }

    private fun stripKnownLinePrefix(line: String): String {
        checklistRegex.matchEntire(line)?.let { return it.groupValues[2] }
        headingRegex.matchEntire(line)?.let { return it.groupValues[2] }
        bulletRegex.matchEntire(line)?.let { return it.groupValues[1] }
        numberedRegex.matchEntire(line)?.let { return it.groupValues[2] }
        quoteRegex.matchEntire(line)?.let { return it.groupValues[1] }
        return line
    }

    fun parseBlocks(raw: String): List<RichNoteBlock> {
        if (raw.isBlank()) return emptyList()
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        return lines.mapIndexed { index, line ->
            val trimmed = line.trimStart()
            if (trimmed.isEmpty()) {
                RichNoteBlock.SpacerLine(index)
            } else {
                headingRegex.matchEntire(trimmed)?.let { m ->
                    RichNoteBlock.Heading(index, m.groupValues[1].length, m.groupValues[2])
                } ?: checklistRegex.matchEntire(trimmed)?.let { m ->
                    val checked = m.groupValues[1].equals("x", ignoreCase = true)
                    RichNoteBlock.ChecklistItem(index, checked, m.groupValues[2])
                } ?: bulletRegex.matchEntire(trimmed)?.let { m ->
                    RichNoteBlock.BulletItem(index, m.groupValues[1])
                } ?: numberedRegex.matchEntire(trimmed)?.let { m ->
                    RichNoteBlock.NumberedItem(index, m.groupValues[1], m.groupValues[2])
                } ?: quoteRegex.matchEntire(trimmed)?.let { m ->
                    RichNoteBlock.Quote(index, m.groupValues[1])
                } ?: RichNoteBlock.Paragraph(index, line)
            }
        }
    }

    fun toggleChecklistLine(raw: String, lineIndex: Int): String {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n').toMutableList()
        if (lineIndex !in lines.indices) return raw
        val line = lines[lineIndex]
        val match = checklistRegex.matchEntire(line.trimStart()) ?: return raw
        val indent = line.takeWhile { it == ' ' }
        val wasChecked = match.groupValues[1].equals("x", ignoreCase = true)
        val newMark = if (wasChecked) "[ ]" else "[x]"
        lines[lineIndex] = "$indent- $newMark ${match.groupValues[2]}"
        return lines.joinToString("\n")
    }

    fun countChecklistProgress(raw: String): Pair<Int, Int> {
        var total = 0
        var done = 0
        for (block in parseBlocks(raw)) {
            if (block is RichNoteBlock.ChecklistItem) {
                total++
                if (block.checked) done++
            }
        }
        return done to total
    }

    fun stripFormattingForPreview(raw: String): String {
        if (raw.isBlank()) return ""
        return raw.replace("\r\n", "\n")
            .split('\n')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { line ->
                val cleanedPrefix = when {
                    checklistRegex.matches(line) -> {
                        val m = checklistRegex.matchEntire(line)!!
                        val mark = if (m.groupValues[1].equals("x", ignoreCase = true)) "☑" else "☐"
                        "$mark ${m.groupValues[2]}"
                    }
                    headingRegex.matches(line) -> headingRegex.matchEntire(line)!!.groupValues[2]
                    bulletRegex.matches(line) -> "• " + bulletRegex.matchEntire(line)!!.groupValues[1]
                    quoteRegex.matches(line) -> quoteRegex.matchEntire(line)!!.groupValues[1]
                    else -> line
                }
                cleanedPrefix
                    .replace("**", "")
                    .replace("__", "")
                    .replace("~~", "")
                    .replace("`", "")
                    .replace(Regex("(?<!\\*)\\*(?!\\*)"), "")
            }
            .joinToString(" • ")
    }

    fun parseInlineAnnotated(
        text: String,
        codeBackground: Color,
        codeForeground: Color,
        mutedStrikeColor: Color? = null
    ): AnnotatedString {
        return buildAnnotatedString {
            appendInlineToken(
                input = text,
                start = 0,
                end = text.length,
                codeBackground = codeBackground,
                codeForeground = codeForeground,
                mutedStrikeColor = mutedStrikeColor
            )
        }
    }

    private fun AnnotatedString.Builder.appendInlineToken(
        input: String,
        start: Int,
        end: Int,
        codeBackground: Color,
        codeForeground: Color,
        mutedStrikeColor: Color?
    ) {
        var i = start
        while (i < end) {
            // Bold: **text**
            if (i + 1 < end && input[i] == '*' && input[i + 1] == '*') {
                val close = input.indexOf("**", i + 2)
                if (close in (i + 3)..(end - 2)) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    appendInlineToken(input, i + 2, close, codeBackground, codeForeground, mutedStrikeColor)
                    pop()
                    i = close + 2
                    continue
                }
            }
            // Underline: __text__
            if (i + 1 < end && input[i] == '_' && input[i + 1] == '_') {
                val close = input.indexOf("__", i + 2)
                if (close in (i + 3)..(end - 2)) {
                    pushStyle(SpanStyle(textDecoration = TextDecoration.Underline))
                    appendInlineToken(input, i + 2, close, codeBackground, codeForeground, mutedStrikeColor)
                    pop()
                    i = close + 2
                    continue
                }
            }
            // Strikethrough: ~~text~~
            if (i + 1 < end && input[i] == '~' && input[i + 1] == '~') {
                val close = input.indexOf("~~", i + 2)
                if (close in (i + 3)..(end - 2)) {
                    pushStyle(
                        SpanStyle(
                            textDecoration = TextDecoration.LineThrough,
                            color = mutedStrikeColor ?: Color.Unspecified
                        )
                    )
                    appendInlineToken(input, i + 2, close, codeBackground, codeForeground, mutedStrikeColor)
                    pop()
                    i = close + 2
                    continue
                }
            }
            // Inline highlight/code: `text`
            if (input[i] == '`') {
                val close = input.indexOf('`', i + 1)
                if (close in (i + 2) until end) {
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBackground,
                            color = codeForeground,
                            fontWeight = FontWeight.Medium
                        )
                    )
                    append(input.substring(i + 1, close))
                    pop()
                    i = close + 1
                    continue
                }
            }
            // Italic: *text*
            if (input[i] == '*' && !(i + 1 < end && input[i + 1] == '*')) {
                val close = findSingleAsteriskClose(input, i + 1, end)
                if (close in (i + 2) until end) {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    appendInlineToken(input, i + 1, close, codeBackground, codeForeground, mutedStrikeColor)
                    pop()
                    i = close + 1
                    continue
                }
            }
            append(input[i])
            i++
        }
    }

    private fun findSingleAsteriskClose(input: String, from: Int, end: Int): Int {
        var idx = from
        while (idx < end) {
            if (input[idx] == '*') {
                val nextIsStar = idx + 1 < end && input[idx + 1] == '*'
                val prevIsStar = idx > 0 && input[idx - 1] == '*'
                if (!nextIsStar && !prevIsStar) {
                    return idx
                }
            }
            idx++
        }
        return -1
    }
}

/**
 * 1:1 VisualTransformation that highlights rich-text markdown spans right inside the text field
 * while keeping OffsetMapping.Identity so cursor, IME, and Bengali/Unicode input stay exact.
 */
class RichMarkdownVisualTransformation(
    private val markerColor: Color,
    private val headingColor: Color,
    private val quoteColor: Color,
    private val codeBackground: Color,
    private val codeForeground: Color
) : VisualTransformation {

    private val boldRegex = Regex("\\*\\*(.+?)\\*\\*")
    private val italicRegex = Regex("(?<!\\*)\\*([^*\\n]+?)\\*(?!\\*)")
    private val underlineRegex = Regex("__(.+?)__")
    private val strikeRegex = Regex("~~(.+?)~~")
    private val codeRegex = Regex("`([^`\\n]+?)`")
    private val headingLineRegex = Regex("^(#{1,3}\\s+)(.+)$", RegexOption.MULTILINE)
    private val quoteLineRegex = Regex("^(>\\s?)(.*)$", RegexOption.MULTILINE)
    private val bulletOrCheckPrefixRegex = Regex("^([-*]\\s+(?:\\[[ xX]]\\s)?|\\d+\\.\\s+)", RegexOption.MULTILINE)

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val styled = buildAnnotatedString {
            append(raw)

            headingLineRegex.findAll(raw).forEach { m ->
                val markerRange = m.groups[1]?.range
                val contentRange = m.groups[2]?.range
                if (markerRange != null) {
                    addStyle(SpanStyle(color = markerColor, fontWeight = FontWeight.Bold), markerRange.first, markerRange.last + 1)
                }
                if (contentRange != null) {
                    addStyle(
                        SpanStyle(color = headingColor, fontWeight = FontWeight.Bold, fontSize = 16.sp),
                        contentRange.first,
                        contentRange.last + 1
                    )
                }
            }

            quoteLineRegex.findAll(raw).forEach { m ->
                val markerRange = m.groups[1]?.range
                val contentRange = m.groups[2]?.range
                if (markerRange != null) {
                    addStyle(SpanStyle(color = headingColor, fontWeight = FontWeight.Bold), markerRange.first, markerRange.last + 1)
                }
                if (contentRange != null) {
                    addStyle(SpanStyle(color = quoteColor, fontStyle = FontStyle.Italic), contentRange.first, contentRange.last + 1)
                }
            }

            bulletOrCheckPrefixRegex.findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = headingColor, fontWeight = FontWeight.Bold), m.range.first, m.range.last + 1)
            }

            boldRegex.findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = markerColor), m.range.first, m.range.first + 2)
                addStyle(SpanStyle(color = markerColor), m.range.last - 1, m.range.last + 1)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), m.range.first + 2, m.range.last - 1)
            }

            underlineRegex.findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = markerColor), m.range.first, m.range.first + 2)
                addStyle(SpanStyle(color = markerColor), m.range.last - 1, m.range.last + 1)
                addStyle(SpanStyle(textDecoration = TextDecoration.Underline), m.range.first + 2, m.range.last - 1)
            }

            strikeRegex.findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = markerColor), m.range.first, m.range.first + 2)
                addStyle(SpanStyle(color = markerColor), m.range.last - 1, m.range.last + 1)
                addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), m.range.first + 2, m.range.last - 1)
            }

            italicRegex.findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = markerColor), m.range.first, m.range.first + 1)
                addStyle(SpanStyle(color = markerColor), m.range.last, m.range.last + 1)
                addStyle(SpanStyle(fontStyle = FontStyle.Italic), m.range.first + 1, m.range.last)
            }

            codeRegex.findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = markerColor), m.range.first, m.range.first + 1)
                addStyle(SpanStyle(color = markerColor), m.range.last, m.range.last + 1)
                addStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBackground,
                        color = codeForeground
                    ),
                    m.range.first + 1,
                    m.range.last
                )
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }
}
