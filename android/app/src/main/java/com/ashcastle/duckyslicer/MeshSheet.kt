package com.ashcastle.duckyslicer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val issueLabels = listOf(
    R.string.mesh_boundary, R.string.mesh_shared, R.string.mesh_orientation, R.string.mesh_copies, R.string.mesh_flat,
)

@Composable
private fun MeshMap(model: ModelInfo, audit: MeshAudit) {
    val kinds = remember(audit) { audit.marks.indices.filter { audit.marks[it].isNotEmpty() } }
    var group by rememberSaveable(model.localPath) { mutableIntStateOf(0) }
    val kind = kinds.getOrNull(group)
    val marks = kind?.let { audit.marks[it] }
    var plane by rememberSaveable { mutableIntStateOf(0) }
    var spot by rememberSaveable(group, model.localPath) { mutableIntStateOf(0) }
    val selected = (marks?.let { spot.coerceIn(0, it.size / 6 - 1) } ?: 0) * 6
    val u = if (plane == 2) 1 else 0
    val v = if (plane == 0) 1 else 2
    val label = stringResource(R.string.mesh_canvas)
    if (kinds.size > 1) AssistChoices(kinds.map { stringResource(issueLabels[it]) }, group) { group = it }
    Canvas(
        Modifier.fillMaxWidth().height(204.dp).background(Color.White, RoundedCornerShape(20.dp))
            .semantics { contentDescription = label },
    ) {
        val width = (model.maxMm[u] - model.minMm[u]).toFloat().coerceAtLeast(0.001f)
        val height = (model.maxMm[v] - model.minMm[v]).toFloat().coerceAtLeast(0.001f)
        val scale = min((size.width - 40.dp.toPx()) / width, (size.height - 40.dp.toPx()) / height)
        val x0 = (model.minMm[u] + model.maxMm[u]).toFloat() * 0.5f
        val y0 = (model.minMm[v] + model.maxMm[v]).toFloat() * 0.5f
        fun at(values: FloatArray, i: Int) = Offset(
            center.x + (values[i + u] - x0) * scale, center.y - (values[i + v] - y0) * scale,
        )
        val outline = model.coarsePreviewTriangles
        val stride = 9 * ((outline.size / 9 + 1_199) / 1_200).coerceAtLeast(1)
        val tint = DuckyPalette.textMuted.copy(alpha = 0.23f)
        for (i in 0 until outline.size step stride) {
            val a = at(outline, i)
            val b = at(outline, i + 3)
            val c = at(outline, i + 6)
            val line = 0.9.dp.toPx()
            drawLine(tint, a, b, line)
            drawLine(tint, b, c, line)
            drawLine(tint, c, a, line)
        }
        if (marks != null) {
            for (i in marks.indices step 6) {
                val a = at(marks, i)
                val b = at(marks, i + 3)
                drawLine(DuckyPalette.error.copy(alpha = 0.6f), a, b, 2.dp.toPx(), StrokeCap.Round)
                if (a == b) drawCircle(DuckyPalette.error, 3.dp.toPx(), a)
            }
            val a = at(marks, selected)
            val b = at(marks, selected + 3)
            drawLine(Color.White, a, b, 6.dp.toPx(), StrokeCap.Round)
            drawLine(DuckyPalette.error, a, b, 3.dp.toPx(), StrokeCap.Round)
            drawCircle(DuckyPalette.error, 7.dp.toPx(), (a + b) / 2f, style = Stroke(2.dp.toPx()))
        }
    }
    AssistChoices(listOf("XY", "XZ", "YZ"), plane) { plane = it }
    if (marks != null) {
        val count = marks.size / 6
        val index = selected / 6
        val caption = stringResource(R.string.mesh_single, index + 1, count)
        AssistTitle(stringResource(issueLabels[kind]), caption)
        if (count > 1) DuckySlider(
            value = index.toFloat(), onValueChange = { spot = it.roundToInt() },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = caption },
            valueRange = 0f..(count - 1).toFloat(),
        )
        fun xyz(start: Int) = "X ${marks[start].shortMm()}    Y ${marks[start + 1].shortMm()}    Z ${marks[start + 2].shortMm()}"
        AssistNote(xyz(selected) + "\n" + xyz(selected + 3))
        AssistNote(stringResource(R.string.mesh_bounds, count))
    }
}

@Composable
private fun MeshStats(model: ModelInfo, info: MeshAudit) {
    val ambiguous = info.open + info.crowded + info.opposed > 0 || info.inconsistent
    val empty = !ambiguous && info.components == 1 && info.volume == null
    val clear = info.clear && !empty
    Text(
        stringResource(if (clear) R.string.mesh_simple else R.string.mesh_errors),
        color = if (clear) DuckyPalette.success else DuckyPalette.warning, fontWeight = FontWeight.SemiBold,
    )
    MeshMap(model, info)
    if (info.open > 0) AssistNote(stringResource(R.string.mesh_open_note), DuckyPalette.warning)
    if (info.crowded > 0 || info.opposed > 0) AssistNote(stringResource(R.string.mesh_shared_note), DuckyPalette.warning)
    if (info.inconsistent) AssistNote(stringResource(R.string.mesh_conflict), DuckyPalette.warning)
    if (empty) AssistNote(stringResource(R.string.mesh_empty_volume), DuckyPalette.warning)
    val counts = listOf(info.open, info.crowded, info.reversed, info.repeated, info.flat)
    @Composable fun Stat(name: Int, value: String, issue: Boolean = false) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(name), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.labelLarge,
                color = if (issue) DuckyPalette.error else DuckyPalette.text)
        }
    }
    Column(Modifier.fillMaxWidth().background(DuckyPalette.raised, RoundedCornerShape(20.dp)).padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        for ((i, number) in counts.withIndex()) Stat(issueLabels[i], number.toString(), number > 0)
        if (info.opposed > 0) Stat(R.string.mesh_opposed, info.opposed.toString(), true)
        if (info.flip > 0) Stat(R.string.mesh_changes, info.flip.toString(), true)
        HorizontalDivider(color = DuckyPalette.hairline)
        AssistTitle(stringResource(R.string.mesh_shape))
        Stat(R.string.mesh_faces, info.faces.toString())
        if (info.crowded == 0) Stat(R.string.mesh_shells, info.components.toString())
        val locale = LocalConfiguration.current.locales[0]
        Stat(R.string.mesh_area, String.format(locale, "%,.2f mm²", info.area))
        if (info.volume != null) Stat(R.string.mesh_volume, String.format(locale, "%,.2f mm³", info.volume))
    }
    if (ambiguous || info.components != 1) AssistNote(stringResource(R.string.mesh_multiple))
    AssistNote(stringResource(R.string.mesh_scope))
}

@Composable
internal fun MeshSheet(
    source: ProjectObject,
    canCopy: Boolean,
    onApply: (ProjectObject, ModelInfo) -> Boolean,
    onDismiss: () -> Unit,
) {
    val parts = source.modelPartVolumes
    var index by rememberSaveable(source.id) { mutableIntStateOf(0) }
    val model = (parts.getOrNull(index) ?: parts.first()).model
    val allowed = model.triangles in 1..MESH_CHECK_LIMIT
    var report by remember(model) { mutableStateOf<MeshAudit?>(null) }
    var failed by remember(model) { mutableStateOf(false) }
    var confirming by remember(model) { mutableStateOf(false) }
    var saving by remember(model) { mutableStateOf(false) }
    var unchanged by remember(model) { mutableStateOf(false) }
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    LaunchedEffect(model) {
        if (!allowed) return@LaunchedEffect
        try {
            report = readMeshAudit(model)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val info = report
    val canFix = source.canCleanMesh && canCopy && info?.canFix == true
    AssistSheet(
        title = stringResource(R.string.mesh_title), onDismiss = onDismiss,
        actions = {
            AssistButton(stringResource(R.string.close), Modifier.weight(1f), primary = false, onClick = onDismiss)
            if (canFix) AssistButton(
                stringResource(if (saving) R.string.mesh_fix_work else R.string.mesh_fix),
                Modifier.weight(1f), enabled = !saving,
            ) { confirming = true }
        },
    ) {
        if (parts.size > 1) AssistChoices(parts.indices.map { stringResource(R.string.mesh_part, it + 1) }, index) { index = it }
        AssistTitle(model.fileName)
        if (unchanged) AssistNote(stringResource(R.string.mesh_fix_failed), DuckyPalette.error)
        when {
            !allowed -> AssistNote(stringResource(R.string.mesh_limit, MESH_CHECK_LIMIT))
            failed -> AssistNote(stringResource(R.string.mesh_failed), DuckyPalette.warning)
            info == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CircularProgressIndicator(Modifier.size(23.dp))
                AssistNote(stringResource(R.string.mesh_use_source))
            }
            else -> {
                if (info.canFix && !canFix) AssistNote(stringResource(R.string.mesh_fix_block))
                MeshStats(model, info)
            }
        }
    }
    if (confirming && canFix) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(stringResource(R.string.mesh_fix_title)) },
        text = { Text(stringResource(R.string.mesh_fix_note, info.repeated + info.flat, info.flip)) },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            TextButton(onClick = {
                confirming = false
                saving = true
                unchanged = false
                scope.launch {
                    val applied = try {
                        cleanMeshOnCopy(context, source, info, onApply)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    saving = false
                    if (applied) onDismiss() else unchanged = true
                }
            }) { Text(stringResource(R.string.mesh_fix)) }
        },
    )
}
