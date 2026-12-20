package com.ashcastle.duckyslicer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private data class TimelineRow(
    val z: Float,
    val titleId: Int,
    val slot: Int? = null,
    val code: String? = null,
) {
    @Composable fun label() = if (slot == null) stringResource(titleId) else stringResource(titleId, slot + 1)
}

@Composable
internal fun PlateTimeline(
    plate: ProjectPlate,
    options: SliceOptions,
    preview: GcodeLayerPreview?,
    onInspect: (Int) -> Unit,
    onRemovePause: (Float) -> Unit,
    onRemoveTool: (Float) -> Unit,
    onRemoveCode: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val rows = remember(plate.layerPauseEvents, plate.layerFilamentChanges, plate.layerCustomGCodeEvents) {
        buildList {
            plate.layerPauseEvents.values.forEach { add(TimelineRow(it.printZMm, R.string.timeline_pause)) }
            plate.layerFilamentChanges.values.forEach { add(TimelineRow(it.printZMm, R.string.timeline_color, it.filamentSlot)) }
            plate.layerCustomGCodeEvents.values.forEach {
                val template = it.kind == LayerCustomGCodeKind.PRINTER_TEMPLATE
                add(TimelineRow(it.printZMm, if (template) R.string.timeline_template else R.string.timeline_script, code = it.gcode))
            }
        }.sortedBy { it.z }
    }
    var requested by remember(plate.id) { mutableStateOf<TimelineRow?>(null) }
    var page by rememberSaveable(plate.id) { mutableIntStateOf(0) }
    val last = (rows.size - 1).coerceAtLeast(0) / 6
    val index = page.coerceIn(0, last)
    AssistSheet(
        stringResource(R.string.timeline_title), onDismiss,
        actions = if (last == 0) null else ({
            TextButton(enabled = index > 0, onClick = { page = index - 1 }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.timeline_previous))
            }
            AssistNote(stringResource(R.string.timeline_section, index + 1, last + 1))
            TextButton(enabled = index < last, onClick = { page = index + 1 }, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.timeline_next))
            }
        }),
    ) {
        if (rows.isEmpty()) AssistNote(stringResource(R.string.timeline_empty)) else {
            AssistNote(stringResource(R.string.timeline_explain))
            for (row in rows.drop(index * 6).take(6)) {
                val nav = preview?.navigation?.takeIf { it.heights != null && !it.sequentialOrder }
                val target = nav?.nearestLayer(row.z)?.takeIf {
                    abs((preview.navigationHeight(it) ?: Float.NEGATIVE_INFINITY) - row.z) <= 0.001f
                }
                Column(
                    Modifier.fillMaxWidth().background(DuckyPalette.surface, RoundedCornerShape(18.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.label(), fontWeight = FontWeight.SemiBold)
                            AssistNote(stringResource(R.string.timeline_item, row.z.shortMm()))
                        }
                        IconButton(onClick = { requested = row }) {
                            Icon(Icons.Default.DeleteOutline, stringResource(R.string.timeline_remove), tint = DuckyPalette.error)
                        }
                    }
                    if (row.slot != null && row.slot !in options.resolvedFilamentSlots().indices) {
                        AssistNote(stringResource(R.string.timeline_invalid_tool), DuckyPalette.warning)
                    }
                    row.code?.let { script ->
                        val text = if (row.titleId == R.string.timeline_template)
                            options.printerProfile.templateCustomGcode else script
                        if (text.isBlank()) AssistNote(stringResource(R.string.prep_template_removed), DuckyPalette.warning)
                        else Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    if (target != null) {
                        TextButton(onClick = { onInspect(target) }) { Text(stringResource(R.string.timeline_show, target + 1)) }
                    } else if (nav != null) AssistNote(stringResource(R.string.timeline_missing), DuckyPalette.warning)
                }
            }
        }
    }
    requested?.takeIf { it in rows }?.let { row ->
        AlertDialog(
            onDismissRequest = { requested = null },
            title = { Text(stringResource(R.string.timeline_delete, row.label(), row.z.shortMm())) },
            text = { Text(stringResource(R.string.timeline_deleted)) },
            confirmButton = {
                TextButton(onClick = {
                    requested = null
                    when {
                        row.slot != null -> onRemoveTool(row.z)
                        row.code != null -> onRemoveCode(row.z)
                        else -> onRemovePause(row.z)
                    }
                }) { Text(stringResource(R.string.timeline_confirm), color = DuckyPalette.error) }
            },
            dismissButton = { TextButton(onClick = { requested = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
