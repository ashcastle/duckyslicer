package com.ashcastle.duckyslicer

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * The Canvas fallback has no depth test. Resolve visibility once per settled orientation
 * on a worker. Panning and zooming only move the resulting small transparent bitmap.
 */
internal suspend fun PreviewSurface.renderOverview(
    frame: PreviewFrame,
    yaw: Float,
    pitchDegrees: Float,
    visibleRoles: Set<Int>,
    colors: List<Int>,
    byTool: Boolean,
    contrast: Float,
): ImageBitmap {
    val size = 384
    val depth = FloatArray(size * size) { Float.NEGATIVE_INFINITY }
    val pixels = IntArray(size * size)
    val scale = size / frame.span
    val radius = (pitch * scale * 1.04f).coerceIn(1.25f, 15f)
    val sy = sin(yaw * PI / 180).toFloat()
    val cy = cos(yaw * PI / 180).toFloat()
    val sp = sin(pitchDegrees * PI / 180).toFloat()
    val cp = cos(pitchDegrees * PI / 180).toFloat()
    val context = currentCoroutineContext()
    var minZ = Float.POSITIVE_INFINITY
    var maxZ = Float.NEGATIVE_INFINITY
    for (i in points.indices step PreviewSurface.STRIDE) {
        minZ = minOf(minZ, points[i + 2])
        maxZ = maxOf(maxZ, points[i + 2])
    }
    val zSpan = (maxZ - minZ).coerceAtLeast(0.001f)
    for (i in points.indices step PreviewSurface.STRIDE) {
        if (i % 1536 == 0) context.ensureActive()
        val role = points[i + 3].toInt()
        if (role !in visibleRoles) continue
        val x = points[i] - frame.x
        val y = points[i + 1] - frame.y
        val z = points[i + 2] - frame.z
        val rotated = x * sy + y * cy
        val u = size / 2 + (x * cy - y * sy) * scale
        val v = size / 2 + (rotated * sp - z * cp) * scale
        val facing = rotated * cp + z * sp
        val rgb = colors[if (byTool) points[i + 4].toInt() else role]
        val light = points[i + 5] * (1f - contrast * (maxZ - points[i + 2]) / zSpan * 0.32f)
        fun channel(shift: Int) = (((rgb shr shift) and 255) * light).roundToInt().coerceIn(0, 255)
        val color = (255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        for (row in (v - radius).toInt().coerceAtLeast(0)..(v + radius).toInt().coerceAtMost(size - 1)) {
            val dy = row - v
            for (col in (u - radius).toInt().coerceAtLeast(0)..(u + radius).toInt().coerceAtMost(size - 1)) {
                val dx = col - u
                val index = row * size + col
                if (dx * dx + dy * dy <= radius * radius && facing > depth[index]) {
                    depth[index] = facing
                    pixels[index] = color
                }
            }
        }
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}
