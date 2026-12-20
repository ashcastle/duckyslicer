package com.ashcastle.duckyslicer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun PreviewLayerPicker(
    preview: GcodeLayerPreview,
    loading: Boolean,
    imported: Boolean,
    onSelect: (Int, Int) -> Unit,
    visibleRoles: Set<Int>? = null,
    visibleTool: Int? = null,
    onInteract: () -> Unit = {},
) {
    val last = preview.layerCount - 1
    if (last < 0) return
    val single = preview.startLayer == preview.endLayer
    val all = preview.isWholePrint
    val through = !all && !single && preview.startLayer == 0
    var section by rememberSaveable(preview.navigation, last) {
        mutableIntStateOf(if (single && !all) preview.endLayer else maxOf(1, last / 2).coerceAtMost(last))
    }
    var layer by remember(preview, loading) {
        mutableIntStateOf(if (all) section.coerceIn(0, last) else preview.endLayer)
    }
    var jumping by rememberSaveable(preview.navigation, last) { mutableStateOf(false) }

    fun select(start: Int, end: Int) {
        if (loading || start !in 0..last || end !in start..last) return
        if (start == preview.startLayer && end == preview.endLayer) return
        if (end > 0 && (start == end || end < last)) section = end
        else if (preview.endLayer > 0 && !all) section = preview.endLayer
        onSelect(start, end)
    }
    fun inspect(index: Int) = select(if (through) 0 else index, index)

    val height = if (single || through) preview.navigationHeight(layer) else null
    val label = when {
        last == 0 -> stringResource(R.string.preview_inspection_one)
        all && preview.sequentialOrder -> stringResource(R.string.preview_inspection_sequence, preview.layerCount)
        all -> stringResource(R.string.preview_layer_count, preview.layerCount)
        single -> stringResource(R.string.preview_layer_number, layer + 1, preview.layerCount)
        through -> stringResource(R.string.preview_inspection_through, layer + 1)
        else -> stringResource(R.string.layer_range, preview.startLayer + 1, preview.endLayer + 1, preview.layerCount)
    }
    val inspectable = last > 0 || preview.motionSource != null
    val jumpLabel = stringResource(if (last == 0) R.string.motion_trace_open else R.string.preview_inspection_jump)
    val summary: @Composable (Modifier) -> Unit = { modifier ->
        Row(
            modifier = modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                .clickable(
                    role = Role.Button, enabled = !loading && inspectable,
                    onClickLabel = jumpLabel, onClick = { onInteract(); jumping = true },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f, fill = false)) {
                if (all && !imported && !loading) {
                    Text(
                        stringResource(R.string.preview_slice_done),
                        color = DuckyPalette.success,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = label,
                    color = DuckyPalette.text,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (height != null) {
                    Text(
                        stringResource(R.string.preview_inspection_height, height),
                        color = DuckyPalette.textMuted,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (inspectable) {
                Icon(Icons.Default.KeyboardArrowDown, jumpLabel, modifier = Modifier.size(19.dp), tint = DuckyPalette.accent)
            }
        }
    }
    val modes: @Composable () -> Unit = {
        if (last > 0) Surface(shape = CircleShape, color = DuckyPalette.raised) {
            Row(Modifier.padding(3.dp).selectableGroup()) {
                for (mode in 0..2) {
                    val selected = when (mode) {
                        0 -> all
                        1 -> single && preview.startLayer == 0
                        else -> single && preview.startLayer != 0
                    }
                    Surface(
                        modifier = Modifier.clip(CircleShape).selectable(
                            selected = selected,
                            enabled = !loading,
                            role = Role.Tab,
                            onClick = {
                                when (mode) {
                                    0 -> select(0, last)
                                    1 -> select(0, 0)
                                    else -> {
                                        val target = if (all || layer == 0) section.coerceIn(1, last) else layer
                                        select(target, target)
                                    }
                                }
                            },
                        ),
                        color = if (selected) DuckyPalette.accent else Color.Transparent,
                        contentColor = if (selected) DuckyPalette.onAccent else DuckyPalette.text,
                        shape = CircleShape,
                    ) {
                        Text(
                            stringResource(
                                when (mode) {
                                    0 -> R.string.preview_whole
                                    1 -> R.string.preview_first
                                    else -> R.string.preview_cross_section
                                },
                            ),
                            modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 42.dp)
                                .padding(horizontal = 11.dp, vertical = 11.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
    Column {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 274.dp * LocalDensity.current.fontScale.coerceAtLeast(1f) && last > 0) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    summary(Modifier.fillMaxWidth())
                    modes()
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    summary(Modifier.weight(1f))
                    modes()
                }
            }
        }
        if ((single || through) && last > 0) {
            val description = stringResource(R.string.layer_position, layer + 1, preview.layerCount)
            val z = height?.let { stringResource(R.string.preview_inspection_height, it) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { inspect(layer - 1) }, enabled = !loading && layer > 0) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.preview_previous))
                }
                DuckySlider(
                    value = layer.toFloat(),
                    onValueChange = { onInteract(); layer = it.roundToInt().coerceIn(0, last) },
                    onValueChangeFinished = { inspect(layer) },
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = description
                        stateDescription = z ?: label
                    },
                    valueRange = 0f..last.toFloat(),
                    enabled = !loading,
                )
                IconButton(onClick = { inspect(layer + 1) }, enabled = !loading && layer < last) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.preview_next))
                }
            }
        }
    }

    if (jumping && !loading && last == 0) {
        preview.motionSource?.let { source ->
            MotionSheet(source, 0, onBack = { jumping = false }, onDismiss = { jumping = false })
        }
    } else if (jumping && !loading && last > 0) {
        PreviewLayerJump(
            preview = preview, initial = layer, through = through,
            visibleRoles = visibleRoles, visibleTool = visibleTool,
            onDismiss = { jumping = false },
            onSelect = { start, end ->
                jumping = false
                select(start, end)
            },
        )
    }
}
