package com.ashcastle.duckyslicer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivityChart(activity: LayerActivity, selected: Int, onPick: (Int) -> Unit) {
    val last = activity.size - 1
    if (last < 1) return
    val bars = remember(activity) { activity.peaks(116) }
    val accent = DuckyPalette.accent
    val warning = DuckyPalette.warning
    val gaps = remember(activity) {
        BooleanArray(bars.size).also { columns ->
            activity.gaps.forEach { columns[it * bars.size / activity.size] = true }
        }
    }
    val label = stringResource(R.string.activity_title)
    val description = stringResource(R.string.activity_count, selected + 1, activity.count(selected))
    val value = stringResource(R.string.activity_moves, activity.count(selected))
    Column(
        Modifier.fillMaxWidth().background(DuckyPalette.raised, RoundedCornerShape(18.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AssistTitle(label, value)
        Slider(
            value = selected.toFloat(), valueRange = 0f..last.toFloat(),
            onValueChange = { onPick(it.roundToInt().coerceIn(0, last)) },
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = label
                stateDescription = description
            },
            thumb = {
                Box(Modifier.size(12.dp, 72.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(3.dp, 69.dp).background(accent, CircleShape))
                    Box(Modifier.align(Alignment.TopCenter).size(10.dp).background(accent, CircleShape))
                }
            },
            track = {
                Canvas(Modifier.fillMaxWidth().height(66.dp)) {
                    val step = size.width / bars.size
                    val scale = (size.height - 10.dp.toPx()) / activity.count(activity.peak).coerceAtLeast(1)
                    val width = (step * 0.78f).coerceIn(1f, 12.dp.toPx())
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    for ((i, n) in bars.withIndex()) {
                        val pos = if (rtl) bars.lastIndex - i else i
                        val x = if (bars.size == activity.size) size.width * pos / last else (pos + 0.5f) * step
                        if (gaps[i]) drawCircle(warning, 2.5.dp.toPx(), Offset(x, size.height))
                        if (n == 0) continue
                        val h = (n * scale).coerceAtLeast(2.dp.toPx())
                        val before = i <= selected * bars.size / activity.size
                        drawRoundRect(
                            accent.copy(alpha = if (before) 0.61f else 0.23f),
                            Offset(x - width / 2f, size.height - h), Size(width, h),
                            CornerRadius(width * 0.35f),
                        )
                    }
                }
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            AssistNote("1")
            AssistNote(stringResource(R.string.preview_inspection_sample_number, selected + 1), accent)
            AssistNote(activity.size.toString())
        }
    }
}

@Composable
private fun LayerShortcut(label: String, layer: Int, onSelect: (Int) -> Unit, warning: Boolean = false) {
    Surface(
        onClick = { onSelect(layer) }, shape = RoundedCornerShape(16.dp), color = DuckyPalette.raised,
        contentColor = if (warning) DuckyPalette.warning else DuckyPalette.text,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.preview_inspection_sample_number, layer + 1),
                style = MaterialTheme.typography.labelLarge, color = if (warning) DuckyPalette.warning else DuckyPalette.accent)
        }
    }
}

/** Chart scrubbing updates the target only. A single confirmed jump loads the section. */
@Composable
internal fun PreviewLayerJump(
    preview: GcodeLayerPreview,
    initial: Int,
    through: Boolean,
    visibleRoles: Set<Int>?,
    visibleTool: Int?,
    onDismiss: () -> Unit,
    onSelect: (Int, Int) -> Unit,
) {
    val last = preview.layerCount - 1
    val navigation = preview.navigation
    val activity = navigation?.activity
    val heights = navigation?.takeUnless { it.sequentialOrder }?.heights
    var byHeight by rememberSaveable { mutableStateOf(false) }
    val usingHeight = byHeight && heights != null
    var includePrevious by rememberSaveable { mutableStateOf(through) }
    var picked by rememberSaveable(initial) { mutableIntStateOf(initial.coerceIn(0, last)) }
    fun asInput(index: Int): TextFieldValue {
        val text = if (usingHeight) heights[index].toString() else (index + 1).toString()
        return TextFieldValue(text, selection = TextRange(0, text.length))
    }
    var input by rememberSaveable(initial, usingHeight, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(asInput(picked))
    }
    val normalized = input.text.trim().replace(',', '.').replace('٫', '.')
    val target = if (usingHeight) normalized.toFloatOrNull()?.let { navigation.nearestLayer(it) }
        else normalized.toIntOrNull()?.takeIf { it in 1..preview.layerCount }?.minus(1)

    fun jump(index: Int?) {
        if (index != null && index in 0..last) onSelect(if (includePrevious) 0 else index, index)
    }
    val featureTargets = remember(navigation, visibleRoles, visibleTool) {
        if (navigation == null) emptyList() else listOf(
            PreviewNavigation.BRIDGE to R.string.toolpath_bridge,
            PreviewNavigation.SUPPORT to R.string.toolpath_support,
            PreviewNavigation.INFILL to R.string.toolpath_infill,
            3 to R.string.toolpath_top_surface,
        ).mapNotNull { (role, label) ->
            if (visibleRoles != null && role !in visibleRoles) return@mapNotNull null
            navigation.guideLayer(role, visibleTool)?.let { label to it }
        }
    }
    val source = preview.motionSource
    var showTrace by rememberSaveable(initial) { mutableStateOf(false) }
    if (showTrace && source != null && target != null) {
        MotionSheet(source, target, onBack = { showTrace = false }, onDismiss = onDismiss)
        return
    }
    AssistSheet(
        title = stringResource(R.string.preview_inspection_jump),
        onDismiss = onDismiss,
        actions = {
            val focus = LocalFocusManager.current
            if (source != null) AssistButton(
                label = stringResource(R.string.motion_trace_open),
                modifier = Modifier.weight(1f), enabled = target != null, primary = false,
            ) {
                focus.clearFocus()
                showTrace = true
            }
            AssistButton(
                label = if (target == null) stringResource(R.string.preview_inspection_show) else stringResource(
                    if (includePrevious) R.string.activity_open_until else R.string.activity_open, target + 1,
                ), modifier = Modifier.weight(1f), enabled = target != null,
            ) { jump(target) }
        },
    ) {
        val focus = LocalFocusManager.current
        if (activity != null && activity.total > 0) {
            ActivityChart(activity, target ?: picked) { index ->
                if (target != index) {
                    focus.clearFocus()
                    picked = index
                    input = asInput(index)
                }
            }
        }
        if (preview.sequentialOrder) AssistNote(stringResource(R.string.preview_inspection_object_order))
        if (heights != null) {
            AssistChoices(
                listOf(stringResource(R.string.preview_inspection_number), stringResource(R.string.preview_inspection_z_label)),
                if (usingHeight) 1 else 0,
            ) {
                target?.let { layer -> picked = layer }
                byHeight = it == 1
            }
        }
        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(), singleLine = true, value = input,
            onValueChange = { value ->
                if (value.text.length <= 16 && value.text.all { c ->
                        c.isDigit() || (usingHeight && c in ".,٫-")
                    }
                ) input = value
            },
            label = { Text(if (usingHeight) stringResource(R.string.preview_inspection_z_range, heights.first(), heights.last())
                else stringResource(R.string.preview_inspection_numbers, preview.layerCount)) },
            isError = input.text.isNotEmpty() && target == null,
            supportingText = {
                val z = target?.let(preview::navigationHeight)
                if (target != null && z != null) {
                    Text(stringResource(R.string.preview_inspection_exact, target + 1, z))
                } else if (target == null) Text(stringResource(R.string.preview_inspection_invalid))
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = if (usingHeight) KeyboardType.Decimal else KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { jump(target) }),
        )
        if (target != null && activity != null && !includePrevious) {
            when {
                activity.count(target) == 0 -> AssistNote(stringResource(R.string.preview_empty_layer), DuckyPalette.warning)
                visibleTool != null && activity.toolMask(target) and (1 shl visibleTool) == 0 ||
                    visibleRoles?.none { activity.contains(target, it) } == true ->
                    AssistNote(stringResource(R.string.activity_hidden), DuckyPalette.warning)
                activity.changed(target) -> AssistNote(stringResource(R.string.activity_switched), DuckyPalette.accent)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(
                value = includePrevious, role = Role.Checkbox, onValueChange = { includePrevious = it },
            ).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(checked = includePrevious, onCheckedChange = null)
            Text(stringResource(R.string.preview_inspection_previous_layers))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { jump(0) }) { Text(stringResource(R.string.preview_first)) }
            if (last > 1) TextButton(onClick = { jump(last / 2) }) {
                Text(stringResource(R.string.preview_inspection_middle))
            }
            TextButton(onClick = { jump(last) }) { Text(stringResource(R.string.preview_inspection_last)) }
        }
        if (activity != null && activity.total > 0) {
            AssistTitle(stringResource(R.string.activity_milestones))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                activity.nextGap(target ?: initial)?.takeIf { it != target }?.let {
                    LayerShortcut(stringResource(R.string.activity_next_gap), it, ::jump, true)
                }
                LayerShortcut(stringResource(R.string.activity_peak), activity.peak, ::jump)
                activity.firstChange?.let { LayerShortcut(stringResource(R.string.activity_switch), it, ::jump) }
            }
            if (activity.gaps.isNotEmpty() && (target == null || activity.count(target) > 0)) {
                AssistNote(stringResource(R.string.activity_gap_hint), DuckyPalette.warning)
            }
        }
        if (featureTargets.isNotEmpty()) {
            AssistTitle(stringResource(if (activity != null) R.string.activity_first else R.string.preview_inspection_samples))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((name, layer) in featureTargets) LayerShortcut(stringResource(name), layer, ::jump)
            }
        }
        if (activity != null) AssistNote(stringResource(R.string.activity_legend))
    }
}
