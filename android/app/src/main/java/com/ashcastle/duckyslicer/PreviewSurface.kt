package com.ashcastle.duckyslicer

import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Optional surface samples from the unthinned extrusion stream. Never used for exporting. */
internal class PreviewSurface private constructor(val pitch: Float, val points: FloatArray) {
    val count get() = points.size / STRIDE
    private val toolCounts = IntArray(GcodeLayerPreview.MAX_TOOL_COUNT)
    private var roleMask = 0
    private val rolesByTool = IntArray(GcodeLayerPreview.MAX_TOOL_COUNT)

    init {
        for (i in points.indices step STRIDE) {
            val flag = 1 shl points[i + 3].toInt()
            val tool = points[i + 4].toInt()
            roleMask = roleMask or flag
            rolesByTool[tool] = rolesByTool[tool] or flag
            toolCounts[tool]++
        }
    }

    fun hasRole(role: Int): Boolean = role in 0 until GcodeLayerPreview.ROLE_COUNT &&
        roleMask and (1 shl role) != 0

    fun rolesForTool(tool: Int): Int = rolesByTool[tool]

    fun hasTool(tool: Int): Boolean = tool in toolCounts.indices && toolCounts[tool] > 0

    /** A point carries its actual tool even when its line was removed by the line budget. */
    fun filteredByTool(tool: Int): PreviewSurface? {
        if (!hasTool(tool)) return null
        if (toolCounts[tool] == count) return this
        val selected = FloatArray(toolCounts[tool] * STRIDE)
        var target = 0
        for (i in points.indices step STRIDE) {
            if (points[i + 4].toInt() != tool) continue
            points.copyInto(selected, target, i, i + STRIDE)
            target += STRIDE
        }
        return PreviewSurface(pitch, selected)
    }

    companion object {
        const val STRIDE = 6
        const val MAX_FLOATS = 1 + 40_000 * STRIDE

        fun read(payload: FloatBuffer, offset: Int, size: Int): PreviewSurface? {
            if (size == 0) return null
            check(size in (1 + STRIDE)..MAX_FLOATS && (size - 1) % STRIDE == 0) { "preview_size_invalid" }
            val pitch = payload[offset]
            check(pitch in 0.01f..16f) { "preview_pitch_invalid" }
            val points = FloatArray(size - 1)
            payload.position(offset + 1)
            payload.get(points)
            for (i in points.indices step STRIDE) {
                check(abs(points[i]) <= 1_000_000 && abs(points[i + 1]) <= 1_000_000 &&
                    abs(points[i + 2]) <= 1_000_000 && points[i + 5] in 0f..1.5f
                ) { "preview_surface_invalid" }
                for (axis in 3..4) {
                    val value = points[i + axis]
                    val limit = if (axis == 3) GcodeLayerPreview.ROLE_COUNT else GcodeLayerPreview.MAX_TOOL_COUNT
                    check(value.toInt() in 0 until limit && value.toInt().toFloat() == value) {
                        "preview_surface_attribute_invalid"
                    }
                }
            }
            return PreviewSurface(pitch, points)
        }
    }
}

/** Frame printed material rather than the entire build plate, including off-centre prints. */
internal data class PreviewFrame(
    val x: Float,
    val y: Float,
    val z: Float,
    val span: Float,
    val horizontalSpan: Float = span,
    val width: Float = horizontalSpan,
    val depth: Float = horizontalSpan,
) {
    companion object {
        fun from(preview: GcodeLayerPreview): PreviewFrame? {
            if (preview.segments.isEmpty() && preview.surface == null) return null
            var left = Float.POSITIVE_INFINITY
            var right = Float.NEGATIVE_INFINITY
            var bottom = Float.POSITIVE_INFINITY
            var top = Float.NEGATIVE_INFINITY
            fun include(x: Float, y: Float) {
                left = min(left, x)
                right = max(right, x)
                bottom = min(bottom, y)
                top = max(top, y)
            }
            val segments = preview.segments
            for (i in segments.indices step GcodeLayerPreview.SEGMENT_STRIDE) {
                include(segments[i], segments[i + 1])
                include(segments[i + 2], segments[i + 3])
            }
            preview.surface?.points?.let { points ->
                for (i in points.indices step PreviewSurface.STRIDE) include(points[i], points[i + 1])
            }
            val dx = right - left
            val dy = top - bottom
            val dz = preview.maxZMm - preview.minZMm
            val span = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(12f)
            return PreviewFrame(
                (left + right) / 2f, (bottom + top) / 2f, (preview.minZMm + preview.maxZMm) / 2f, span,
                sqrt(dx * dx + dy * dy).coerceAtLeast(12f), dx, dy,
            )
        }
    }
}
