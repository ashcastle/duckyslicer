package com.ashcastle.duckyslicer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun PreviewLayerPicker(
    preview: GcodeLayerPreview,
    loading: Boolean,
    imported: Boolean,
    onSelect: (Int, Int) -> Unit,
) {
    val last = preview.layerCount - 1
    if (last < 0) return
    val single = preview.startLayer == preview.endLayer
    val all = preview.startLayer == 0 && preview.endLayer == last
    var layer by remember(preview.startLayer, preview.endLayer, preview.layerCount, loading) {
        mutableIntStateOf(if (all) last / 2 else preview.endLayer)
    }
    fun select(index: Int) {
        if (index in 0..last && (!single || index != preview.endLayer)) onSelect(index, index)
    }
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (all && !imported && !loading) {
                    Text(
                        stringResource(R.string.preview_slice_done),
                        color = DuckyPalette.accent,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = when {
                        all -> stringResource(R.string.preview_layer_count, preview.layerCount)
                        single -> stringResource(R.string.preview_layer_number, layer + 1, preview.layerCount)
                        else -> stringResource(
                            R.string.layer_range, preview.startLayer + 1, preview.endLayer + 1, preview.layerCount,
                        )
                    },
                    color = DuckyPalette.text,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge,
                )
                if (single && layer == preview.endLayer) {
                    Text(
                        stringResource(R.string.preview_layer_height, preview.maxZMm),
                        color = DuckyPalette.textMuted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            if (last > 0) Surface(shape = CircleShape, color = DuckyPalette.raised) {
                Row(Modifier.padding(3.dp)) {
                    for (mode in 0..2) {
                        val selected = when (mode) {
                            0 -> all
                            1 -> single && preview.startLayer == 0
                            else -> single && preview.startLayer != 0
                        }
                        Surface(
                            modifier = Modifier.selectable(
                                selected = selected,
                                enabled = !loading,
                                role = Role.Tab,
                                onClick = {
                                    when (mode) {
                                        0 -> if (!all) onSelect(0, last)
                                        1 -> select(0)
                                        else -> if (!selected) select(if (all || layer == 0) maxOf(1, last / 2) else layer)
                                    }
                                },
                            ),
                            color = if (selected) DuckyPalette.accent else Color.Transparent,
                            contentColor = if (selected) Color.White else DuckyPalette.text,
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
                                modifier = Modifier.heightIn(min = 36.dp).padding(horizontal = 13.dp, vertical = 9.dp),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
        if (single && last > 0) {
            val description = stringResource(R.string.layer_position, layer + 1, preview.layerCount)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { select(layer - 1) }, enabled = !loading && layer > 0) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.preview_previous))
                }
                DuckySlider(
                    value = layer.toFloat(),
                    onValueChange = { layer = it.roundToInt().coerceIn(0, last) },
                    onValueChangeFinished = { select(layer) },
                    modifier = Modifier.weight(1f).semantics { contentDescription = description },
                    valueRange = 0f..last.toFloat(),
                    enabled = !loading,
                )
                IconButton(onClick = { select(layer + 1) }, enabled = !loading && layer < last) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.preview_next))
                }
            }
        }
    }
}
