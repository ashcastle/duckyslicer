package com.ashcastle.duckyslicer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.min

internal fun Float.shortMm(): String = String.format(Locale.ROOT, "%.3f", this)
    .trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it }

internal fun String.decimalInput(): Float? =
    trim().replace(',', '.').takeIf { it.length in 1..16 && it.all { c -> c in "0123456789.-+" } }
        ?.toFloatOrNull()?.takeIf(Float::isFinite)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssistSheet(
    title: String,
    onDismiss: () -> Unit,
    actions: (@Composable RowScope.() -> Unit)? = null,
    headingAction: (@Composable () -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DuckyPalette.glassSheet,
        contentColor = DuckyPalette.text,
        dragHandle = { GlassSheetHandle() },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp)) {
            // In landscape a numeric IME can leave less than 120 dp of content.
            // Keep the same focused text field in the composition as the IME animates.
            val editingCompact = maxHeight < 235.dp && WindowInsets.ime.getBottom(LocalDensity.current) > 0
            Column(Modifier.fillMaxWidth()) {
                if (!editingCompact) Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title, Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    )
                    headingAction?.invoke()
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Box(Modifier.background(DuckyPalette.raised, CircleShape).padding(7.dp)) {
                            Icon(Icons.Default.Close, stringResource(R.string.close), Modifier.size(19.dp))
                        }
                    }
                }
                Column(
                    Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(scrollState)
                        .padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
                if (actions != null && !editingCompact) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        content = actions,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AssistTitle(text: String, value: String? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text, Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, color = DuckyPalette.text,
        )
        if (value != null) Text(
            value, style = MaterialTheme.typography.titleSmall, color = DuckyPalette.accent,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun AssistNote(text: String, color: Color = DuckyPalette.textMuted) {
    Text(text, color = color, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun AssistButton(
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Button(
        modifier = modifier.heightIn(min = 50.dp),
        onClick = onClick, enabled = enabled, shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) DuckyPalette.accent else DuckyPalette.raised,
            contentColor = if (primary) DuckyPalette.onAccent else DuckyPalette.text,
        ),
    ) {
        Text(label, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun AssistChoices(
    labels: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onPick: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    val widest = remember(labels, labelStyle, measurer) {
        labels.maxOf { measurer.measure(it, style = labelStyle, softWrap = false).size.width }
    }
    BoxWithConstraints(modifier.fillMaxWidth().selectableGroup()) {
        // Weighted FlowRow children can squeeze "17.5%" onto two lines. Respect
        // the actual type scale and distribute any spare choices across rows.
        val columns = with(LocalDensity.current) {
            val gap = 5.dp.roundToPx()
            val minimum = maxOf(48.dp.roundToPx(), widest + 2 * 8.dp.roundToPx())
            val fits = ((constraints.maxWidth + gap) / (minimum + gap)).coerceIn(1, labels.size)
            val rows = (labels.size + fits - 1) / fits
            (labels.size + rows - 1) / rows
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            maxItemsInEachRow = columns,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            for ((i, label) in labels.withIndex()) {
                val chosen = i == selected
                Surface(
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .selectable(chosen, role = Role.RadioButton, enabled = enabled, onClick = { onPick(i) }),
                    shape = RoundedCornerShape(19.dp),
                    color = if (chosen) DuckyPalette.accent else DuckyPalette.raised,
                    contentColor = when {
                        chosen -> DuckyPalette.onAccent
                        enabled -> DuckyPalette.text
                        else -> DuckyPalette.textMuted
                    },
                ) {
                    Box(Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                        Text(label, style = labelStyle, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** Top-down print bounds. Render exclusions in the same bed-local frame used by placement. */
@Composable
internal fun PlateMap(
    options: SliceOptions,
    rectangles: List<PrintRect>,
    description: String,
    selected: Int = -1,
    warnings: Set<Int> = emptySet(),
    addedFrom: Int = Int.MAX_VALUE,
    modifier: Modifier = Modifier.fillMaxWidth().height(166.dp),
    onPick: ((Int) -> Unit)? = null,
) {
    val bedWidth = options.bedSizeX
    val bedDepth = options.bedSizeY
    val pick by rememberUpdatedState(onPick)
    val outer = options.bedPolygon.ifEmpty { rectangularBedPolygon(bedWidth, bedDepth) }
    val inset = 8.dp
    Canvas(
        modifier = modifier
            .background(Color.White.copy(alpha = 0.76f), RoundedCornerShape(22.dp))
            .semantics { contentDescription = description }
            .then(
                if (onPick == null) Modifier else Modifier.pointerInput(rectangles, bedWidth, bedDepth, selected) {
                    detectTapGestures { pos ->
                        val scale = min((size.width - 2 * inset.toPx()) / bedWidth, (size.height - 2 * inset.toPx()) / bedDepth)
                        if (scale <= 0f) return@detectTapGestures
                        val x = (pos.x - size.width / 2f) / scale + bedWidth / 2f
                        val y = (size.height / 2f - pos.y) / scale + bedDepth / 2f
                        val hits = rectangles.indices.filter { i ->
                            val r = rectangles[i]
                            x in r.left..r.right && y in r.bottom..r.top
                        }
                        if (hits.isNotEmpty()) pick?.invoke(hits[(hits.indexOf(selected) + 1) % hits.size])
                    }
                },
            ),
    ) {
        val scale = min((size.width - 2 * inset.toPx()) / bedWidth, (size.height - 2 * inset.toPx()) / bedDepth)
        if (scale <= 0f) return@Canvas
        fun x(local: Float) = size.width / 2f + (local - bedWidth / 2f) * scale
        fun y(local: Float) = size.height / 2f - (local - bedDepth / 2f) * scale
        fun polygon(points: List<Float>): Path = Path().apply {
            moveTo(x(points[0]), y(points[1]))
            for (i in 2 until points.size step 2) lineTo(x(points[i]), y(points[i + 1]))
            close()
        }
        val outline = polygon(outer)
        drawPath(outline, DuckyPalette.bed.copy(alpha = 0.55f))
        drawPath(outline, DuckyPalette.rim, style = Stroke(1.dp.toPx()))
        if (options.bedExcludeArea.size >= 6) {
            drawPath(polygon(options.bedExcludeArea), DuckyPalette.error.copy(alpha = 0.40f))
        }
        for ((i, rect) in rectangles.withIndex()) {
            val color = when {
                i in warnings -> DuckyPalette.warning
                i == selected || i >= addedFrom -> DuckyPalette.accent
                else -> DuckyPalette.textMuted
            }
            val origin = Offset(x(rect.left), y(rect.top))
            val extent = Size((rect.width * scale).coerceAtLeast(1f), (rect.depth * scale).coerceAtLeast(1f))
            drawRect(color.copy(alpha = if (i >= addedFrom) 0.6f else 0.2f), origin, extent)
            drawRect(color, origin, extent, style = Stroke(if (selected == i) 2.dp.toPx() else 1.dp.toPx()))
        }
    }
}
