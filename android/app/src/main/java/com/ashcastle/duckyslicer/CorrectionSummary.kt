package com.ashcastle.duckyslicer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private fun measured(value: Float, digits: Int) =
    String.format(Locale.ROOT, "%.${digits}f", value).trimEnd('0').trimEnd('.')

@Composable
private fun CorrectionGraph(layer: CorrectedLayer) {
    val accent = DuckyPalette.accent
    val muted = DuckyPalette.textMuted
    val width = layer.profile.last().distance.coerceAtLeast(0.001f)
    val peak = layer.peakUm.coerceAtLeast(0.001f)
    Column(
        Modifier.fillMaxWidth().background(DuckyPalette.raised, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AssistTitle(stringResource(R.string.trace_detail))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Z ${measured(layer.z, 4)} mm", style = MaterialTheme.typography.labelLarge, color = muted)
            Text(stringResource(R.string.trace_measure, measured(peak, 2)), color = accent,
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        Canvas(Modifier.fillMaxWidth().height(106.dp).padding(horizontal = 4.dp, vertical = 6.dp)) {
            val curve = Path().apply { moveTo(0f, 0f) }
            var trough = Offset.Zero
            for (sample in layer.profile) {
                val point = Offset(sample.distance / width * size.width, sample.dropUm / peak * size.height)
                if (point.y >= trough.y) trough = point
                curve.lineTo(point.x, point.y)
            }
            for (i in 0..2) {
                val y = size.height * i / 2
                drawLine(muted.copy(if (i == 0) 0.54f else 0.16f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
            drawPath(curve, accent.copy(0.12f))
            drawLine(accent.copy(0.45f), trough.copy(y = 0f), trough, 1.dp.toPx())
            drawPath(curve, accent, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(accent, 4.5.dp.toPx(), trough)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Z ${measured(layer.z - peak / 1000f, 4)} mm", color = muted,
                style = MaterialTheme.typography.labelMedium)
            Text(stringResource(R.string.trace_length, measured(width, 3)), color = muted,
                style = MaterialTheme.typography.labelMedium)
        }
    }
    AssistNote(stringResource(R.string.trace_caption))
}

@Composable
internal fun CorrectionSummary(
    file: File,
    correction: TopCorrection,
    inspecting: Int?,
    enabled: Boolean,
    onInspect: (Int) -> Unit,
    onOverview: () -> Unit,
) {
    var showing by rememberSaveable(file.path) { mutableStateOf(false) }
    Surface(
        onClick = { showing = true }, enabled = enabled,
        shape = RoundedCornerShape(16.dp), color = DuckyPalette.accent.copy(alpha = 0.07f),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.trace_name), style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold, color = DuckyPalette.text)
                AssistNote(stringResource(R.string.trace_card, correction.strokes, correction.maxDropMicrons))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.trace_title),
                tint = DuckyPalette.accent)
        }
    }
    AssistNote(stringResource(R.string.trace_warning), DuckyPalette.warning)
    if (!showing) return
    var selected by rememberSaveable(file.path) { mutableIntStateOf(correction.layerIndex) }
    var layers by remember(file) { mutableStateOf<List<CorrectedLayer>?>(null) }
    LaunchedEffect(file, correction) {
        layers = withContext(Dispatchers.IO) {
            try {
                readCorrectionTrace(file, correction) { ensureActive() }.orEmpty()
            } catch (_: IOException) {
                emptyList()
            }
        }
        if (inspecting != null && layers.orEmpty().any { it.index == inspecting }) selected = inspecting
    }
    val data = layers
    AssistSheet(
        stringResource(R.string.trace_title), onDismiss = { showing = false },
        actions = {
            if (inspecting != null) {
                AssistButton(stringResource(R.string.trace_overview), Modifier.weight(1f), primary = false) {
                    showing = false
                    onOverview()
                }
            }
            AssistButton(stringResource(R.string.trace_show_layer, selected + 1), Modifier.weight(1.4f)) {
                showing = false
                onInspect(selected)
            }
        },
    ) {
        when {
            data == null -> AssistNote(stringResource(R.string.trace_in_progress))
            data.isEmpty() -> AssistNote(stringResource(R.string.trace_unavailable))
            else -> {
                val layer = data.firstOrNull { it.index == selected } ?: data.first()
                if (data.size > 1) {
                    AssistTitle(stringResource(R.string.trace_summary, data.size, correction.strokes))
                    LazyRow(
                        state = rememberLazyListState(data.indexOf(layer).coerceAtLeast(0)),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(data, key = { it.index }) { item ->
                            FilterChip(selected = selected == item.index, onClick = { selected = item.index },
                                label = { Text(stringResource(R.string.trace_current, item.index + 1)) })
                        }
                    }
                }
                AssistTitle(stringResource(R.string.trace_current, layer.index + 1),
                    stringResource(R.string.trace_strokes, layer.strokes, measured(layer.distance, 3)))
                CorrectionGraph(layer)
            }
        }
        AssistNote(stringResource(R.string.nonplanar_applied), DuckyPalette.warning)
    }
}
