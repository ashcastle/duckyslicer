package com.ashcastle.duckyslicer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val ContactColor = Color(0xFF0873DB)
private val OverhangColor = Color(0xFFF08C35)

@Composable
private fun Footprint(option: BedFaceOption, modifier: Modifier) {
    val map = option.projection
    val neutral = DuckyPalette.textMuted.copy(alpha = 0.30f)
    val shape = option.extents.xy
    Canvas(modifier) {
        val unit = min(size.width / shape.width, size.height / shape.depth)
        if (!unit.isFinite() || unit <= 0f) return@Canvas
        val width = shape.width * unit
        val height = shape.depth * unit
        val x = (size.width - width) / 2f
        val y = (size.height - height) / 2f
        if (map == null) {
            drawRect(neutral, Offset(x, y), Size(width, height))
            return@Canvas
        }
        val dx = width / map.columns
        val dy = height / map.rows
        for (row in 0 until map.rows) {
            val offset = row * map.columns
            var i = 0
            while (i < map.columns) {
                val kind = map.pixels[offset + i]
                var end = i + 1
                while (end < map.columns && map.pixels[offset + end] == kind) end++
                if (kind != 0.toByte()) {
                    val color = when (kind) {
                        BedProjection.BASE -> ContactColor
                        BedProjection.OVERHANG -> OverhangColor
                        else -> neutral
                    }
                    drawRect(color, Offset(x + dx * i, y + dy * row), Size(dx * (end - i) + 0.2f, dy + 0.2f))
                }
                i = end
            }
        }
    }
}

@Composable
private fun SummaryMetric(label: Int, value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = DuckyPalette.textMuted)
        Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

private fun Float.areaLabel() = when {
    this <= 0f -> "0 mm²"
    this < 1f -> "<1 mm²"
    else -> "≈${roundToInt()} mm²"
}

@Composable
internal fun BedFaceSheet(
    obj: ProjectObject,
    objects: List<ProjectObject>,
    options: SliceOptions,
    onAuto: () -> Unit,
    onApply: (ModelTransform) -> Unit,
    onDismiss: () -> Unit,
) {
    var candidates by remember(obj, objects, options) { mutableStateOf<List<BedFaceOption>?>(null) }
    var goal by rememberSaveable(obj.id) { mutableStateOf(FaceGoal.OVERHANG) }
    var picked by rememberSaveable(obj.id) { mutableStateOf<BedFace?>(null) }
    LaunchedEffect(obj, objects, options) {
        candidates = withContext(Dispatchers.Default) {
            compareBedFaces(obj, objects, options) { ensureActive() }
        }
    }
    val choices = candidates.orEmpty()
    val goals = if (choices.any { it.projection != null && it.fits }) FaceGoal.entries else listOf(FaceGoal.HEIGHT)
    val effective = goal.takeIf { it in goals } ?: FaceGoal.HEIGHT
    val suggested = choices.suggestFace(effective)
    val selected = choices.firstOrNull { it.face == picked } ?: suggested ?: choices.firstOrNull()
    val same = selected?.pose == obj.transform
    AssistSheet(
        title = stringResource(R.string.face_title), onDismiss = onDismiss,
        actions = {
            AssistButton(
                stringResource(if (same) R.string.face_unchanged else R.string.face_apply),
                Modifier.fillMaxWidth(), enabled = selected?.fits == true,
            ) {
                if (same) onDismiss() else selected?.let { onApply(it.pose) }
            }
        },
    ) {
        if (candidates == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            AssistNote(stringResource(R.string.face_wait))
        } else if (selected != null) {
            if (goals.size > 1) {
                AssistChoices(goals.map { stringResource(it.label) }, goals.indexOf(effective)) {
                    picked = null
                    goal = goals[it]
                }
            }
            val pose = selected.pose
            val map = selected.projection
            val dimensions = selected.extents
            Column(
                Modifier.fillMaxWidth().background(DuckyPalette.raised, RoundedCornerShape(19.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistTitle(
                    stringResource(selected.face.label),
                    when {
                        !selected.fits -> stringResource(R.string.face_none)
                        selected == suggested -> stringResource(R.string.face_best)
                        else -> null
                    },
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Footprint(selected, Modifier.weight(0.85f).height(110.dp))
                    Column(Modifier.weight(1.35f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        SummaryMetric(R.string.face_base_area, map?.base?.areaLabel() ?: "—", ContactColor)
                        SummaryMetric(R.string.face_risk, map?.overhang?.areaLabel() ?: "—", OverhangColor)
                        SummaryMetric(R.string.face_height, dimensions.height.shortMm() + " mm", DuckyPalette.textMuted)
                    }
                }
                AssistNote(stringResource(R.string.face_degrees,
                    pose.rotationXdeg.shortMm(), pose.rotationYdeg.shortMm(), pose.rotationZdeg.shortMm()))
                if (selected.fits) {
                    val dx = pose.offsetXmm - obj.transform.offsetXmm
                    val dy = pose.offsetYmm - obj.transform.offsetYmm
                    if (abs(dx) > 0.0001f || abs(dy) > 0.0001f) {
                        AssistNote(stringResource(R.string.face_move, dx.shortMm(), dy.shortMm()), DuckyPalette.accent)
                    }
                    if (obj.transform.offsetZmm != 0f) AssistNote(stringResource(R.string.face_drop), DuckyPalette.accent)
                }
                if (map != null && map.base < maxOf(3f, map.overhang * 0.02f)) {
                    AssistNote(stringResource(R.string.face_weak), DuckyPalette.warning)
                }
            }
            if (choices.none { it.fits }) AssistNote(stringResource(R.string.face_no_space), DuckyPalette.warning)
            AssistTitle(stringResource(R.string.face_any))
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                choices.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (option in row) {
                            val active = option == selected
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).selectable(
                                    active, role = Role.RadioButton, onClick = { picked = option.face },
                                ).background(if (active) DuckyPalette.accent.copy(alpha = 0.11f) else DuckyPalette.raised)
                                    .padding(horizontal = 4.dp, vertical = 9.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Footprint(option, Modifier.size(44.dp, 35.dp))
                                Text(stringResource(option.face.label), style = MaterialTheme.typography.labelMedium,
                                    color = if (active) DuckyPalette.accent else DuckyPalette.text)
                                val key = when (effective) {
                                    FaceGoal.HEIGHT -> option.extents.height.shortMm() + " mm"
                                    FaceGoal.OVERHANG -> option.projection?.overhang?.areaLabel()
                                    FaceGoal.CONTACT -> option.projection?.base?.areaLabel()
                                }
                                AssistNote(if (!option.fits) stringResource(R.string.face_none) else key ?: "—",
                                    if (!option.fits) DuckyPalette.warning else DuckyPalette.textMuted)
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (map == null) AssistNote(stringResource(R.string.face_missing))
            else {
                AssistNote(stringResource(R.string.face_explain, (options.supportAngle.takeIf { it in 1f..89f } ?: 45f).shortMm()))
                if (map.approximate) AssistNote(stringResource(R.string.face_approx))
            }
            if (obj.brimPoints.points.isNotEmpty() || obj.variableLayerHeights.isConfigured ||
                obj.heightRangeModifiers.ranges.isNotEmpty()
            ) AssistNote(stringResource(R.string.face_check_edits), DuckyPalette.warning)
        }
        OutlinedButton(onClick = onAuto, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Default.AutoFixHigh, null, Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
            Text(stringResource(R.string.face_manual))
        }
    }
}
