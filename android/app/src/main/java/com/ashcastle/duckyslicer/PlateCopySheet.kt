package com.ashcastle.duckyslicer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AssistToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun PlateCopySheet(
    source: ProjectObject,
    items: List<ProjectObject>,
    options: SliceOptions,
    capacity: Int,
    onApply: (CopyLayout) -> Boolean,
    onDismiss: () -> Unit,
) {
    var gap by rememberSaveable(source.id) { mutableStateOf(5f) }
    var turn by rememberSaveable(source.id) { mutableStateOf(false) }
    var center by rememberSaveable(source.id) { mutableStateOf(items.size == 1) }
    var quantity by rememberSaveable(source.id) { mutableStateOf("1") }
    var changed by remember { mutableStateOf(false) }
    val count = quantity.toIntOrNull() ?: 0
    val settings = Triple(gap, turn, center)
    var layout by remember(source, items, options, capacity, settings) { mutableStateOf<CopyLayout?>(null) }
    LaunchedEffect(source, items, options, capacity, settings) {
        layout = withContext(Dispatchers.Default) {
            planCopies(items, source, options, capacity, gap, turn, center)
        }
    }
    val maxCopies = layout?.copies?.size ?: 0
    val valid = count in 1..maxCopies && !options.spiralMode
    var proposal by remember(layout, count) { mutableStateOf<CopyLayout?>(null) }
    LaunchedEffect(layout, count) {
        val currentLayout = layout ?: return@LaunchedEffect
        if (!valid) return@LaunchedEffect
        proposal = when {
            count == maxCopies -> currentLayout
            !center -> currentLayout.copy(copies = currentLayout.copies.take(count))
            else -> withContext(Dispatchers.Default) {
                planCopies(items, source, options, capacity, gap, turn, center, count)
                    .takeIf { it.copies.size == count } ?: currentLayout.copy(copies = currentLayout.copies.take(count))
            }
        }
    }
    val plan = proposal
    val content = plan ?: layout
    AssistSheet(
        stringResource(R.string.prep_layout), onDismiss,
        actions = {
            AssistButton(
                if (plan != null) stringResource(R.string.prep_apply_copies, count)
                else stringResource(R.string.prep_layout),
                Modifier.weight(1f), enabled = valid && plan != null && !changed,
            ) {
                if (plan != null && onApply(plan)) onDismiss() else changed = true
            }
        },
    ) {
        AssistTitle(source.primaryModelPart.model.fileName)
        if (content != null) {
            val base = content.obstacles + content.sourcePlacement.bounds
            val added = plan?.copies?.map { it.bounds }.orEmpty()
            PlateMap(
                options, base + added, stringResource(R.string.prep_map, base.size + added.size),
                warnings = if (content.sourceFits) emptySet() else setOf(base.lastIndex),
                addedFrom = base.size,
            )
            AssistNote(stringResource(R.string.prep_copy_map))
        } else {
            Box(Modifier.fillMaxWidth().height(166.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        when {
            changed -> AssistNote(stringResource(R.string.prep_copy_failed), DuckyPalette.error)
            capacity <= 0 -> AssistNote(stringResource(R.string.prep_project_full), DuckyPalette.warning)
            options.spiralMode -> AssistNote(stringResource(R.string.prep_copy_spiral), DuckyPalette.warning)
            layout?.sourceFits == false -> AssistNote(stringResource(R.string.prep_copy_stale), DuckyPalette.warning)
            layout != null && maxCopies == 0 -> AssistNote(stringResource(R.string.prep_empty_space), DuckyPalette.warning)
            layout != null && !valid -> AssistNote(stringResource(R.string.prep_count_hint, maxCopies), DuckyPalette.error)
            valid -> AssistTitle(
                stringResource(R.string.prep_layout_limit),
                stringResource(R.string.prep_total_qty, maxCopies, maxCopies + items.size),
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { quantity = (count - 1).coerceIn(1, maxCopies.coerceAtLeast(1)).toString() },
                enabled = count > 1) { Icon(Icons.Default.Remove, stringResource(R.string.prep_decrease)) }
            OutlinedTextField(
                value = quantity,
                onValueChange = { if (it.length <= 3 && it.all(Char::isDigit)) quantity = it },
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.prep_qty)) }, singleLine = true,
                isError = maxCopies > 0 && count !in 1..maxCopies,
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DuckyPalette.accent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            IconButton(onClick = { quantity = (count + 1).toString() }, enabled = count < maxCopies) {
                Icon(Icons.Default.Add, stringResource(R.string.prep_increase))
            }
            TextButton(onClick = { quantity = maxCopies.toString() }, enabled = maxCopies > 0) {
                Text(stringResource(R.string.prep_fill))
            }
        }
        val gaps = listOf(2f, 5f, 8f, 12f)
        AssistTitle(stringResource(R.string.prep_spacing))
        AssistChoices(gaps.map { it.shortMm() + " mm" }, gaps.indexOf(gap)) { gap = gaps[it] }
        if (content != null && content.gap > gap) {
            AssistNote(stringResource(R.string.prep_auto_gap, content.gap.shortMm()))
        }
        if (items.size == 1) AssistToggle(stringResource(R.string.prep_recenter), center) { center = it }
        AssistToggle(stringResource(R.string.prep_turn), turn) { turn = it }
        if (plan?.turned == true) AssistNote(stringResource(R.string.prep_turned))
        if (items.any { it.variableLayerHeights.nonPlanarTop }) {
            AssistNote(stringResource(R.string.prep_copy_np), DuckyPalette.warning)
        }
        if (options.printSequence == "by object" || options.wipeTowerEnabled || options.supportEnabled) {
            AssistNote(stringResource(R.string.prep_seq_caution), DuckyPalette.warning)
        }
    }
}
