package com.ashcastle.duckyslicer

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import java.math.BigDecimal

internal class ProfileShortcut {
    var requested by mutableStateOf<ProfileSettingsKind?>(null)
    @get:StringRes var setting: Int = 0
}

internal data class SettingGate(
    @param:StringRes val explanation: Int,
    @param:StringRes val control: Int = 0,
    val kind: ProfileSettingsKind? = null,
)

@Composable
internal fun SettingGateHint(gate: SettingGate) {
    val tools = LocalProfileEditorTools.current
    val explanation = stringResource(gate.explanation)
    val target = if (gate.control != 0) stringResource(gate.control) else null
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Default.Lock, null, tint = DuckyPalette.textMuted, modifier = Modifier.size(14.dp))
        Text(explanation, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = DuckyPalette.textMuted)
        if (tools != null && target != null) {
            TextButton(onClick = { tools.locate(gate.kind ?: tools.state.kind, target, -1) }, modifier = Modifier.widthIn(max = 148.dp)) {
                Text(stringResource(R.string.value_go_to, target))
            }
        }
    }
}

/** A consistent, visible affordance for values. The label area is also a touch target. */
@Composable
internal fun EditableNumber(
    label: String,
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val edit = stringResource(R.string.value_type_named, label)
    val tint = if (enabled) DuckyPalette.accent else DuckyPalette.textMuted
    Surface(
        shape = RoundedCornerShape(15.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = if (enabled) 0.20f else 0.07f)),
        color = if (enabled) DuckyPalette.accent.copy(alpha = 0.055f) else DuckyPalette.raised,
        contentColor = tint,
        modifier = modifier.heightIn(min = 44.dp).clickable(
            enabled = enabled, role = Role.Button, onClickLabel = edit, onClick = onClick,
        ),
    ) {
        Row(
            Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold)
            Icon(if (enabled) Icons.Default.Edit else Icons.Default.Lock,
                if (enabled) edit else stringResource(R.string.value_restricted), Modifier.size(15.dp))
        }
    }
}

internal fun numericUnit(valueText: String): String {
    val n = valueText.indexOfFirst(Char::isDigit)
    if (n < 0) return ""
    return valueText.substring(n).dropWhile {
        it.isDigit() || it == ',' || it == '.' || it == '٫' || it == '٬'
    }.trim().takeIf { it.length <= 16 } ?: ""
}

internal fun parseExactSettingValue(
    input: String,
    scale: Float,
    range: ClosedFloatingPointRange<Float>,
    whole: Boolean = false,
): Float? {
    if (!scale.isFinite() || scale <= 0f || input.length > 48) return null
    val normalized = input.trim().replace(',', '.').replace('٫', '.').replace('−', '-')
    if (!normalized.any(Char::isDigit) || normalized.any { !it.isDigit() && it !in ".+-" }) return null
    val number = normalized.toBigDecimalOrNull() ?: return null
    if (whole && number.stripTrailingZeros().scale() > 0) return null
    val scaled = number.divide(BigDecimal(scale.toString()), java.math.MathContext.DECIMAL64)
    return scaled.toFloat().takeIf { it.isFinite() && it in range && (it != 0f || number.signum() == 0) }
}

@Composable
internal fun NumberEditor(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String = "",
    scale: Float = 1f,
    whole: Boolean = false,
    suggestions: List<Float> = emptyList(),
    extendedRange: Boolean = false,
    hint: String? = null,
    onDismiss: () -> Unit,
    onApply: (Float) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    fun field(number: Float): TextFieldValue {
        val text = exactSettingInput(number, scale)
        return TextFieldValue(text, selection = TextRange(0, text.length))
    }
    var input by rememberSaveable(label, value, scale, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(field(value))
    }
    val parsed = parseExactSettingValue(input.text, scale, range, whole)
    val minimum = exactSettingInput(range.start, scale)
    val maximum = exactSettingInput(range.endInclusive, scale)
    val signLabel = stringResource(R.string.profile_sign)
    fun submit() {
        if (parsed != null) {
            if (parsed != value) onApply(parsed)
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    value = input, onValueChange = { if (it.text.length <= 48) input = it },
                    singleLine = true, isError = parsed == null,
                    label = { Text(stringResource(R.string.value_type)) },
                    suffix = if (unit.isNotBlank()) { { Text(unit) } } else null,
                    trailingIcon = if (range.start < 0f) {
                        {
                            TextButton(onClick = {
                                val text = if (input.text.startsWith("-")) input.text.drop(1) else "-" + input.text
                                input = TextFieldValue(text, selection = TextRange(text.length))
                            }) { Text("±", modifier = Modifier.semantics { contentDescription = signLabel }) }
                        }
                    } else null,
                    supportingText = {
                        Text(stringResource(when {
                            whole -> R.string.value_range_whole
                            parsed == null -> R.string.value_invalid
                            else -> R.string.value_range
                        }, minimum, maximum))
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (whole) KeyboardType.Number else KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
                val choices = (suggestions + value).filter { it in range }.distinct().sorted()
                if (suggestions.isNotEmpty() && choices.size > 1) {
                    Text(stringResource(R.string.value_suggestions), style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        choices.forEach { item ->
                            FilterChip(selected = parsed == item, onClick = { input = field(item) },
                                label = { Text(exactSettingInput(item, scale)) })
                        }
                    }
                }
                if (hint != null) AssistNote(hint)
                if (extendedRange) AssistNote(stringResource(R.string.value_slider_scope))
            }
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
        },
        confirmButton = {
            TextButton(enabled = parsed != null, onClick = ::submit) { Text(stringResource(R.string.apply_changes)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
