package com.ashcastle.duckyslicer

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.min

private val travelColor = Color(0xFFB2600A)
private val printColor = Color(0xFF1C68B6)
private val retractColor = Color(0xFF873EB2)
private val speedColors = listOf(Color(0xFF3161D6), Color(0xFF008771), Color(0xFFD04732))

private fun trackColor(group: Int, bySpeed: Boolean): Color = when {
    group == MotionTrack.TRAVEL -> travelColor
    group == MotionTrack.RETRACT -> retractColor
    !bySpeed -> printColor
    group == MotionTrack.UNKNOWN -> DuckyPalette.textMuted
    else -> speedColors[group - MotionTrack.SLOW]
}

@Composable
internal fun MotionLegend(track: MotionTrack, bySpeed: Boolean, showTravel: Boolean) {
    @Composable
    fun Swatch(color: Color, title: String) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Text(title, color = DuckyPalette.textMuted, style = MaterialTheme.typography.labelMedium)
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (bySpeed && track.uniformSpeed) {
            Swatch(speedColors[1], stringResource(R.string.motion_trace_f, track.maxSpeed.shortMm()))
        } else if (bySpeed) {
            for ((n, color) in speedColors.withIndex()) {
                val end = track.minSpeed + (track.maxSpeed - track.minSpeed) * ((n + 1) / 3f)
                Swatch(color, stringResource(R.string.motion_trace_speed_key, end.shortMm()))
            }
        } else if (track.lastDeposit >= 0) {
            Swatch(printColor, stringResource(R.string.motion_trace_print))
        }
        if (showTravel && track.longestTravel >= 0) Swatch(travelColor, stringResource(R.string.motion_trace_travel))
        if (showTravel && track.hasRetraction) Swatch(retractColor, stringResource(R.string.motion_trace_retract))
    }
}

@Composable
internal fun MotionPlot(
    track: MotionTrack,
    selected: Int,
    bySpeed: Boolean,
    showTravel: Boolean,
    fitAll: Boolean,
    onSelect: (Int) -> Unit,
) {
    val label = stringResource(R.string.motion_trace_diagram)
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    val bounds = if (fitAll || !track.inkBounds.valid) track.pageBounds else track.inkBounds
    var zoom by remember(track, bounds) { mutableFloatStateOf(1f) }
    var pan by remember(track, bounds) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val chosen by rememberUpdatedState(selected)
    val onPicked by rememberUpdatedState(onSelect)
    val transform = rememberTransformableState { centroid, scale, shift, _ ->
        val next = (zoom * scale).coerceIn(1f, 60f)
        val limitX = viewport.width * (next - 1f) * 0.5f
        val limitY = viewport.height * (next - 1f) * 0.5f
        val anchor = if (centroid.isSpecified) centroid -
            Offset(viewport.width * 0.5f, viewport.height * 0.5f) else Offset.Zero
        val point = (pan - anchor) * (next / zoom) + anchor + shift
        pan = Offset(point.x.coerceIn(-limitX, limitX), point.y.coerceIn(-limitY, limitY))
        zoom = next
    }
    fun scale(width: Float, height: Float, inset: Float): Float =
        min((width - inset) / bounds.width, (height - inset) / bounds.height).coerceAtLeast(0.00001f) * zoom

    Canvas(
        Modifier.fillMaxWidth().heightIn(min = 184.dp, max = 355.dp).aspectRatio(1.28f)
            .clip(RoundedCornerShape(22.dp)).background(Color.White).onSizeChanged { viewport = it }
            .semantics { contentDescription = label }
            .transformable(state = transform, canPan = { zoom > 1f })
            .pointerInput(track, bounds, showTravel) {
                detectTapGestures(
                    onDoubleTap = { zoom = 1f; pan = Offset.Zero },
                    onTap = { touch ->
                        val ratio = scale(size.width.toFloat(), size.height.toFloat(), 42.dp.toPx())
                        val x = bounds.x + (touch.x - size.width / 2f - pan.x) / ratio
                        val y = bounds.y - (touch.y - size.height / 2f - pan.y) / ratio
                        val hit = track.closest(x, y, 15.dp.toPx() / ratio, chosen, showTravel)
                        if (hit >= 0) onPicked(hit)
                    },
                )
            },
    ) {
        val ratio = scale(size.width, size.height, 42.dp.toPx())
        val unit = 1.dp.toPx() / ratio
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val save = native.save()
            native.translate(center.x + pan.x, center.y + pan.y)
            native.scale(ratio, -ratio)
            native.translate(-bounds.x, -bounds.y)
            fun stroke(bucket: Int, start: Int, end: Int, color: Color, dp: Float) {
                if (end <= start) return
                paint.color = color.toArgb()
                paint.strokeWidth = dp * unit
                native.drawLines(track.lines[bucket], start, end - start, paint)
            }
            // Draw the remaining path faintly, then completed paths. Selected travel
            // always stays visible even when the surrounding travel overlay is off.
            val first = if (showTravel) 0 else MotionTrack.UNKNOWN
            for (b in first until MotionTrack.GROUPS) {
                stroke(b, track.starts[b][selected + 1], track.lines[b].size,
                    if (b < MotionTrack.UNKNOWN) Color(0x28B2600A) else Color(0x38718FAD), 1.1f)
            }
            for (b in first until MotionTrack.GROUPS) {
                val link = b < MotionTrack.UNKNOWN
                val color = trackColor(b, bySpeed)
                stroke(b, 0, track.starts[b][selected], if (link) color.copy(alpha = 0.6f) else color, if (link) 1f else 1.55f)
            }
            val b = track.group(selected)
            val start = track.starts[b][selected]
            val end = track.starts[b][selected + 1]
            val active = if (b < MotionTrack.UNKNOWN || bySpeed) trackColor(b, bySpeed) else Color(0xFF052743)
            stroke(b, start, end, Color.White.copy(alpha = 0.9f), 5.5f)
            stroke(b, start, end, active, 3.4f)
            if (track.endKnown(selected)) {
                val x = track.x(selected)
                val y = track.y(selected)
                paint.color = active.copy(alpha = 0.16f).toArgb()
                native.drawCircle(x, y, unit * 13f, paint)
                paint.color = Color.White.toArgb()
                native.drawCircle(x, y, unit * 7.5f, paint)
                paint.color = active.toArgb()
                native.drawCircle(x, y, unit * 5.2f, paint)
            }
            native.restoreToCount(save)
        }
    }
}
