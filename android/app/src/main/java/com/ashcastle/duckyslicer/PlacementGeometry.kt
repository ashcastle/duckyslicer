package com.ashcastle.duckyslicer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Bed-local coordinates (before adding the printer's machine origin). */
internal data class PrintRect(
    val left: Float,
    val bottom: Float,
    val right: Float,
    val top: Float,
) {
    val width get() = right - left
    val depth get() = top - bottom
    val centerX get() = (left + right) * 0.5f
    val centerY get() = (bottom + top) * 0.5f

    fun move(dx: Float, dy: Float) = PrintRect(left + dx, bottom + dy, right + dx, top + dy)
    fun grow(mm: Float) = PrintRect(left - mm, bottom - mm, right + mm, top + mm)
    fun overlaps(other: PrintRect, clearance: Float = 0f): Boolean =
        left < other.right + clearance && right > other.left - clearance &&
            bottom < other.top + clearance && top > other.bottom - clearance
}

/**
 * Linear part of the slicer transform. Multiplying the three unit axes once keeps
 * the order of nonuniform scaling, mirrors and Euler rotations identical to the editor.
 */
internal class PlacementBasis(transform: ModelTransform) {
    private val a = transform.transformLocal(floatArrayOf(1f, 0f, 0f))
    private val b = transform.transformLocal(floatArrayOf(0f, 1f, 0f))
    private val c = transform.transformLocal(floatArrayOf(0f, 0f, 1f))

    fun x(x: Float, y: Float, z: Float) = a[0] * x + b[0] * y + c[0] * z
    fun y(x: Float, y: Float, z: Float) = a[1] * x + b[1] * y + c[1] * z
    fun z(x: Float, y: Float, z: Float) = a[2] * x + b[2] * y + c[2] * z
}

/** Bounds relative to the source pivot, before XY translation and dropping to Z=0. */
internal data class PrintExtents(
    val xy: PrintRect,
    val lowZ: Float,
    val highZ: Float,
    val conservative: Boolean,
) {
    val height get() = highZ - lowZ
    val dimensions get() = listOf(xy.width, xy.depth, height)
    fun placed(transform: ModelTransform, options: SliceOptions) =
        xy.move(options.bedSizeX / 2f + transform.offsetXmm, options.bedSizeY / 2f + transform.offsetYmm)
}

internal fun ProjectObject.printExtents(
    placement: ModelTransform = transform,
    useFullPreview: Boolean = true,
): PrintExtents {
    val center = geometry().center
    val basis = PlacementBasis(placement)
    val orthogonal = placement.rotationXdeg % 90f == 0f &&
        placement.rotationYdeg % 90f == 0f && placement.rotationZdeg % 90f == 0f
    var left = Float.POSITIVE_INFINITY
    var bottom = Float.POSITIVE_INFINITY
    var low = Float.POSITIVE_INFINITY
    var right = Float.NEGATIVE_INFINITY
    var top = Float.NEGATIVE_INFINITY
    var high = Float.NEGATIVE_INFINITY
    var conservative = false

    fun include(sourceX: Float, sourceY: Float, sourceZ: Float) {
        val x = sourceX - center[0]
        val y = sourceY - center[1]
        val z = sourceZ - center[2]
        val px = basis.x(x, y, z)
        val py = basis.y(x, y, z)
        val pz = basis.z(x, y, z)
        left = min(left, px)
        right = max(right, px)
        bottom = min(bottom, py)
        top = max(top, py)
        low = min(low, pz)
        high = max(high, pz)
    }

    for (volume in volumes) {
        if (volume.role != ProjectVolumeRole.MODEL_PART) continue
        val model = volume.model
        val vertices = model.previewTriangles
        if (!orthogonal && useFullPreview && vertices.size == model.triangles * 9 && vertices.isNotEmpty()) {
            var i = 0
            while (i + 2 < vertices.size) {
                include(vertices[i], vertices[i + 1], vertices[i + 2])
                i += 3
            }
        } else {
            // A decimated preview can miss a corner. Use the eight original AABB
            // corners for a conservative fit and label it in the UI when rotated.
            if (!orthogonal) conservative = true
            val lo = model.minMm
            val hi = model.maxMm
            for (corner in 0..7) {
                include(
                    (if (corner and 1 == 0) lo[0] else hi[0]).toFloat(),
                    (if (corner and 2 == 0) lo[1] else hi[1]).toFloat(),
                    (if (corner and 4 == 0) lo[2] else hi[2]).toFloat(),
                )
            }
        }
    }
    return PrintExtents(PrintRect(left, bottom, right, top), low, high, conservative)
}

/** Reject an edge cutting across a rectangle, including a concave notch with all four corners inside. */
private fun PrintRect.crossedBy(points: List<Float>): Boolean {
    if (points.size < 6) return false
    // Shrink slightly to allow edges exactly coincident with the bed outline.
    val x0 = left + 0.0001f
    val x1 = right - 0.0001f
    val y0 = bottom + 0.0001f
    val y1 = top - 0.0001f
    var i = points.size - 2
    for (j in points.indices step 2) {
        val ax = points[i]
        val ay = points[i + 1]
        val bx = points[j]
        val by = points[j + 1]
        i = j
        if (max(ax, bx) < x0 || min(ax, bx) > x1 || max(ay, by) < y0 || min(ay, by) > y1) continue
        if (ax in x0..x1 && ay in y0..y1) return true
        val dx = bx - ax
        val dy = by - ay
        var start = 0f
        var end = 1f
        if (dx != 0f) {
            val t1 = (x0 - ax) / dx
            val t2 = (x1 - ax) / dx
            start = max(start, min(t1, t2))
            end = min(end, max(t1, t2))
        }
        if (dy != 0f) {
            val t1 = (y0 - ay) / dy
            val t2 = (y1 - ay) / dy
            start = max(start, min(t1, t2))
            end = min(end, max(t1, t2))
        }
        if (start <= end) return true
    }
    return false
}

private fun PrintRect.hasCornerInside(points: List<Float>): Boolean =
    pointInsideBedPolygon(left, bottom, points) || pointInsideBedPolygon(left, top, points) ||
        pointInsideBedPolygon(right, bottom, points) || pointInsideBedPolygon(right, top, points)

internal fun PrintRect.isInsideBed(options: SliceOptions): Boolean {
    if (left < -0.001f || bottom < -0.001f ||
        right > options.bedSizeX + 0.001f || top > options.bedSizeY + 0.001f
    ) return false
    val bed = options.bedPolygon
    if (bed.isEmpty()) return true
    return pointInsideBedPolygon(left, bottom, bed) && pointInsideBedPolygon(left, top, bed) &&
        pointInsideBedPolygon(right, bottom, bed) && pointInsideBedPolygon(right, top, bed) &&
        !crossedBy(bed)
}

internal fun PrintRect.hitsExclusion(options: SliceOptions): Boolean {
    val exclude = options.bedExcludeArea
    return exclude.size >= 6 && (hasCornerInside(exclude) || crossedBy(exclude))
}

internal fun PrintRect.fitsBed(options: SliceOptions) = isInsideBed(options) && !hitsExclusion(options)

internal fun ModelTransform.centerOnBed(extents: PrintExtents): ModelTransform = copy(
    offsetXmm = -extents.xy.centerX,
    offsetYmm = -extents.xy.centerY,
    offsetZmm = 0f,
)

/** Uniform adjustment preserves existing X:Y:Z proportions, mirrors and rotations. */
internal fun ModelTransform.resizedBy(factor: Float): ModelTransform? {
    if (!factor.isFinite() || factor <= 0f) return null
    val limits = ProjectStore.MIN_SCALE..ProjectStore.MAX_SCALE
    val result = copy(scale = scale * factor, scaleY = scaleY * factor, scaleZ = scaleZ * factor)
    return result.takeIf { it.scale in limits && it.scaleY in limits && it.scaleZ in limits }
}

/** Factor and pivot for the largest centered fit. No scaling or relocation is performed implicitly. */
internal fun ProjectObject.fitToBed(options: SliceOptions, margin: Float, grow: Boolean): ModelTransform? {
    if (!margin.isFinite() || margin < 0f) return null
    val extents = printExtents()
    val xy = extents.xy
    if (xy.width <= 0f || xy.depth <= 0f || extents.height <= 0f) return null
    val t = transform
    val lower = ProjectStore.MIN_SCALE / minOf(t.scale, t.scaleY, t.scaleZ)
    var upper = minOf(
        (options.bedSizeX - 2 * margin) / xy.width,
        (options.bedSizeY - 2 * margin) / xy.depth,
        (options.maxPrintHeight - margin) / extents.height,
        ProjectStore.MAX_SCALE / maxOf(t.scale, t.scaleY, t.scaleZ),
    )
    if (!grow) upper = min(1f, upper)
    if (upper < lower) return null
    val cx = options.bedSizeX / 2f
    val cy = options.bedSizeY / 2f
    fun fits(factor: Float): Boolean {
        val halfX = xy.width * factor / 2f + margin
        val halfY = xy.depth * factor / 2f + margin
        return PrintRect(cx - halfX, cy - halfY, cx + halfX, cy + halfY).fitsBed(options)
    }
    if (!fits(upper)) {
        if (!fits(lower)) return null
        var low = lower
        repeat(20) {
            val mid = (low + upper) * 0.5f
            if (fits(mid)) low = mid else upper = mid
        }
        upper = low
    }
    val result = t.resizedBy(upper) ?: return null
    return result.copy(offsetXmm = -xy.centerX * upper, offsetYmm = -xy.centerY * upper, offsetZmm = 0f)
}

internal fun Float.signedTurn(delta: Float): Float {
    val result = (((this + delta + 180f) % 360f + 360f) % 360f) - 180f
    return if (abs(result) < 0.0001f) 0f else result
}
