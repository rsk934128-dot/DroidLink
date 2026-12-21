package com.example.ui.screens

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.ControllerLockSecurity
import java.math.BigDecimal
import java.math.RoundingMode

private sealed interface CalcKey {
    val label: String
    val tag: String

    data class Digit(override val label: String, override val tag: String) : CalcKey
    data class Operator(override val label: String, override val tag: String) : CalcKey
    data object Clear : CalcKey {
        override val label = "AC"
        override val tag = "calc_btn_ac"
    }
    data object Backspace : CalcKey {
        override val label = "DEL"
        override val tag = "calc_btn_bksp"
    }
    data object Percent : CalcKey {
        override val label = "%"
        override val tag = "calc_btn_pct"
    }
    data object Dot : CalcKey {
        override val label = "."
        override val tag = "calc_btn_dot"
    }
    data object Equals : CalcKey {
        override val label = "="
        override val tag = "calc_btn_eq"
    }
}

private val CALC_ROWS: List<List<CalcKey>> = listOf(
    listOf(
        CalcKey.Clear,
        CalcKey.Backspace,
        CalcKey.Percent,
        CalcKey.Operator("÷", "calc_btn_div")
    ),
    listOf(
        CalcKey.Digit("7", "calc_btn_7"),
        CalcKey.Digit("8", "calc_btn_8"),
        CalcKey.Digit("9", "calc_btn_9"),
        CalcKey.Operator("×", "calc_btn_mul")
    ),
    listOf(
        CalcKey.Digit("4", "calc_btn_4"),
        CalcKey.Digit("5", "calc_btn_5"),
        CalcKey.Digit("6", "calc_btn_6"),
        CalcKey.Operator("−", "calc_btn_sub")
    ),
    listOf(
        CalcKey.Digit("1", "calc_btn_1"),
        CalcKey.Digit("2", "calc_btn_2"),
        CalcKey.Digit("3", "calc_btn_3"),
        CalcKey.Operator("+", "calc_btn_add")
    ),
    listOf(
        CalcKey.Digit("0", "calc_btn_0"),
        CalcKey.Dot,
        CalcKey.Equals
    )
)

private val OPERATORS = setOf('+', '−', '×', '÷', '-', '*', '/')

@Composable
fun CalculatorLockScreen(
    pinSalt: String,
    pinHash: String,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    var expression by remember { mutableStateOf("") }
    var lastEquation by remember { mutableStateOf("") }
    var justEvaluated by remember { mutableStateOf(false) }
    var isError by remember { mutableStateOf(false) }

    BackHandler {
        // Move task to background when back is pressed on the calculator screen
        (context as? Activity)?.moveTaskToBack(true)
    }

    val livePreview = remember(expression, justEvaluated, isError) {
        if (justEvaluated || isError || expression.isBlank()) {
            ""
        } else if (expression.any { it in OPERATORS || it == '%' }) {
            evaluateCalculatorExpression(expression)?.let { formatPreview(it) }.orEmpty()
        } else {
            ""
        }
    }

    fun handleKey(key: CalcKey) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        when (key) {
            CalcKey.Clear -> {
                expression = ""
                lastEquation = ""
                justEvaluated = false
                isError = false
            }

            CalcKey.Backspace -> {
                if (isError || justEvaluated) {
                    expression = ""
                    lastEquation = ""
                    justEvaluated = false
                    isError = false
                } else if (expression.isNotEmpty()) {
                    expression = expression.dropLast(1)
                }
            }

            is CalcKey.Digit -> {
                if (isError || justEvaluated) {
                    expression = key.label
                    if (justEvaluated) lastEquation = ""
                    justEvaluated = false
                    isError = false
                } else if (expression.length < 28) {
                    val lastNumber = currentNumberSegment(expression)
                    if (lastNumber == "0") {
                        expression = expression.dropLast(1) + key.label
                    } else {
                        expression += key.label
                    }
                }
            }

            CalcKey.Dot -> {
                if (isError || justEvaluated) {
                    expression = "0."
                    if (justEvaluated) lastEquation = ""
                    justEvaluated = false
                    isError = false
                } else if (expression.length < 28) {
                    val lastNumber = currentNumberSegment(expression)
                    if (!lastNumber.contains('.')) {
                        expression += if (lastNumber.isEmpty()) "0." else "."
                    }
                }
            }

            is CalcKey.Operator -> {
                if (isError) {
                    expression = ""
                    isError = false
                    return
                }
                justEvaluated = false
                val opChar = key.label.first()
                if (expression.isEmpty()) {
                    if (opChar == '−') expression = "−"
                } else if (expression.last() in OPERATORS) {
                    expression = if (expression.length == 1 && expression.last() == '−' && opChar != '−') {
                        ""
                    } else {
                        expression.dropLast(1) + opChar
                    }
                } else {
                    expression += opChar
                }
            }

            CalcKey.Percent -> {
                if (isError || expression.isEmpty()) return
                if (expression.last().isDigit()) {
                    expression += "%"
                    justEvaluated = false
                }
            }

            CalcKey.Equals -> {
                val raw = expression.trim()
                if (raw.isEmpty() || isError) return

                // Check secret passcode quietly before normal evaluation
                if (ControllerLockSecurity.isValidPinFormat(raw) &&
                    ControllerLockSecurity.verifyPin(raw, pinSalt, pinHash)
                ) {
                    expression = ""
                    lastEquation = ""
                    justEvaluated = false
                    isError = false
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onUnlock()
                    return
                }

                val evaluated = evaluateCalculatorExpression(raw)
                if (evaluated == null) {
                    lastEquation = raw
                    expression = "Error"
                    isError = true
                    justEvaluated = false
                } else {
                    lastEquation = raw
                    expression = evaluated
                    isError = false
                    justEvaluated = true
                }
            }
        }
    }

    val displayText = expression.ifEmpty { "0" }
    val displayFontSize = when {
        displayText.length <= 7 -> 60.sp
        displayText.length <= 10 -> 48.sp
        displayText.length <= 14 -> 38.sp
        displayText.length <= 18 -> 30.sp
        else -> 24.sp
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.Bottom
        ) {
            // Calculator display card
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.End
                ) {
                    if (lastEquation.isNotEmpty()) {
                        Text(
                            text = lastEquation,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.End,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }

                    Text(
                        text = displayText,
                        fontSize = displayFontSize,
                        lineHeight = displayFontSize * 1.15f,
                        fontWeight = FontWeight.Medium,
                        color = if (isError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calc_display")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = livePreview,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 28.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // 5x4 keypad grid
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CALC_ROWS.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        row.forEach { key ->
                            val weight = if (key is CalcKey.Digit && key.label == "0") 2.1f else 1f
                            val isWideZero = key is CalcKey.Digit && key.label == "0"
                            CalculatorButton(
                                key = key,
                                isWide = isWideZero,
                                onClick = { handleKey(key) },
                                modifier = Modifier.weight(weight)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalculatorButton(
    key: CalcKey,
    isWide: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = when (key) {
        CalcKey.Equals -> MaterialTheme.colorScheme.primary
        is CalcKey.Operator -> MaterialTheme.colorScheme.primaryContainer
        CalcKey.Clear -> MaterialTheme.colorScheme.errorContainer
        CalcKey.Backspace, CalcKey.Percent -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when (key) {
        CalcKey.Equals -> MaterialTheme.colorScheme.onPrimary
        is CalcKey.Operator -> MaterialTheme.colorScheme.onPrimaryContainer
        CalcKey.Clear -> MaterialTheme.colorScheme.onErrorContainer
        CalcKey.Backspace, CalcKey.Percent -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    val shape = if (isWide) RoundedCornerShape(percent = 50) else CircleShape
    val ratio = if (isWide) 2.1f else 1f

    Surface(
        onClick = onClick,
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .heightIn(min = 60.dp)
            .aspectRatio(ratio)
            .testTag(key.tag)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = if (isWide) Alignment.CenterStart else Alignment.Center
        ) {
            when (key) {
                CalcKey.Backspace -> {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                        contentDescription = "Backspace",
                        modifier = Modifier.size(26.dp)
                    )
                }

                else -> {
                    Text(
                        text = key.label,
                        fontSize = if (key is CalcKey.Operator || key is CalcKey.Equals) 30.sp else 26.sp,
                        fontWeight = if (key is CalcKey.Digit) FontWeight.Normal else FontWeight.Medium,
                        modifier = if (isWide) Modifier.padding(start = 30.dp) else Modifier
                    )
                }
            }
        }
    }
}

private fun currentNumberSegment(expr: String): String {
    val lastOpIdx = expr.indexOfLast { it in OPERATORS || it == '%' }
    return if (lastOpIdx >= 0) expr.substring(lastOpIdx + 1) else expr
}

private fun formatPreview(value: String): String =
    if (value.isNotEmpty() && value != "Error") "= $value" else ""

/**
 * Recursive-descent arithmetic parser supporting +, -, *, /, %, unary minus,
 * and decimal numbers safely with BigDecimal formatting.
 */
internal fun evaluateCalculatorExpression(raw: String): String? {
    val normalized = raw
        .replace('×', '*')
        .replace('÷', '/')
        .replace('−', '-')
        .replace(" ", "")
        .trimEnd('+', '-', '*', '/')

    if (normalized.isEmpty()) return null

    return try {
        val parser = ExprParser(normalized)
        val result = parser.parseExpression()
        if (!parser.isAtEnd() || result.isNaN() || result.isInfinite()) {
            null
        } else {
            formatNumber(result)
        }
    } catch (_: Exception) {
        null
    }
}

private fun formatNumber(value: Double): String {
    val cleanZero = if (value == -0.0) 0.0 else value
    val bd = BigDecimal.valueOf(cleanZero)
        .setScale(10, RoundingMode.HALF_UP)
        .stripTrailingZeros()
    val absVal = bd.abs()
    return if (absVal > BigDecimal.ZERO && (absVal >= BigDecimal("1E12") || absVal < BigDecimal("1E-6"))) {
        String.format(java.util.Locale.US, "%.6E", cleanZero)
    } else {
        bd.toPlainString()
    }
}

private class ExprParser(private val input: String) {
    private var pos = 0

    fun isAtEnd(): Boolean = pos >= input.length

    private fun peek(): Char? = if (pos < input.length) input[pos] else null

    private fun eat(expected: Char): Boolean {
        if (peek() == expected) {
            pos++
            return true
        }
        return false
    }

    fun parseExpression(): Double {
        var x = parseTerm()
        while (true) {
            when {
                eat('+') -> x += parseTerm()
                eat('-') -> x -= parseTerm()
                else -> return x
            }
        }
    }

    private fun parseTerm(): Double {
        var x = parseFactor()
        while (true) {
            when {
                eat('*') -> x *= parseFactor()
                eat('/') -> {
                    val divisor = parseFactor()
                    if (divisor == 0.0) throw ArithmeticException("Division by zero")
                    x /= divisor
                }
                else -> return x
            }
        }
    }

    private fun parseFactor(): Double {
        if (eat('+')) return parseFactor()
        if (eat('-')) return -parseFactor()

        val startPos = pos
        while (peek()?.let { it.isDigit() || it == '.' } == true) {
            pos++
        }
        if (pos == startPos) {
            throw IllegalArgumentException("Unexpected character")
        }
        var value = input.substring(startPos, pos).toDouble()
        while (eat('%')) {
            value /= 100.0
        }
        return value
    }
}
