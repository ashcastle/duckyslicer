package com.ashcastle.duckyslicer

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class BedFace(val label: Int, val x: Float, val y: Float) {
    CURRENT(R.string.face_current, 0f, 0f),
    BASE(R.string.face_base, 0f, 0f),
    INVERTED(R.string.face_inverted, 180f, 0f),
    FRONT(R.string.face_front, 90f, 0f),
    BACK(R.string.face_back, -90f, 0f),
    LEFT(R.string.face_left, 0f, -90f),
    RIGHT(R.string.face_right, 0f, 90f),
}

internal enum class FaceGoal(val label: Int) {
    OVERHANG(R.string.face_fewer), CONTACT(R.string.face_broader), HEIGHT(R.string.face_lower),
}

/** Sample the first surface seen from the bed, ignoring triangle winding. A cell
 * can contribute at most once even on a multi-part object. Recesses above
 * another solid, bridging, slicing and negative-volume operations are outside
 * this projection. It cannot predict actual support consumption or strength. */
internal class BedProjection(
    val columns: Int,
    val rows: Int,
    val pixels: ByteArray,
    val base: Float,
    val overhang: Float,
    val approximate: Boolean,
) {
    companion object {
        const val SOLID: Byte = 1
        const val BASE: Byte = 2
        const val OVERHANG: Byte = 3
    }
}

internal class BedFaceOption(
    val face: BedFace,
    val pose: ModelTransform,
    val extents: PrintExtents,
    val fits: Boolean,
    val projection: BedProjection?,
)

private const val GRID_LIMIT = 120
private const val MAX_SAMPLES = 2_500_000
private const val MAX_SOURCE_FACETS = 170_000

private fun ProjectObject.projectBed(
    pose: ModelTransform,
    extents: PrintExtents,
    options: SliceOptions,
    checkActive: () -> Unit,
): BedProjection? {
    val parts = modelPartVolumes
    if (parts.sumOf { it.model.previewTriangles.size / 9 } > MAX_SOURCE_FACETS) return null
    val span = extents.xy
    if (span.width <= 0.0001f || span.depth <= 0.0001f) return null
    val resolution = GRID_LIMIT / max(span.width, span.depth)
    val columns = (span.width * resolution).roundToInt().coerceIn(8, GRID_LIMIT)
    val rows = (span.depth * resolution).roundToInt().coerceIn(8, GRID_LIMIT)
    val heights = FloatArray(columns * rows) { Float.POSITIVE_INFINITY }
    val pixels = ByteArray(heights.size)
    val stepX = span.width / columns
    val stepY = span.depth / rows
    val pivot = geometry().center
    val basis = PlacementBasis(pose)
    val cutoff = cos(Math.toRadians((options.supportAngle.takeIf { it in 1f..89f } ?: 45f).toDouble()))
    val cosSquared = (cutoff * cutoff).toFloat()
    var budget = MAX_SAMPLES
    var low = Float.POSITIVE_INFINITY
    val p = FloatArray(9)
    for (volume in parts) {
        val v = volume.model.previewTriangles
        for (i in 0 until v.size - 8 step 9) {
            if (i % (9 * 512) == 0) checkActive()
            for (offset in 0..6 step 3) {
                val x = v[i + offset] - pivot[0]
                val y = v[i + offset + 1] - pivot[1]
                val z = v[i + offset + 2] - pivot[2]
                p[offset] = basis.x(x, y, z) - span.left
                p[offset + 1] = basis.y(x, y, z) - span.bottom
                p[offset + 2] = basis.z(x, y, z)
                low = min(low, p[offset + 2])
            }
            val ax = p[3] - p[0]
            val ay = p[4] - p[1]
            val az = p[5] - p[2]
            val bx = p[6] - p[0]
            val by = p[7] - p[1]
            val bz = p[8] - p[2]
            val nz = ax * by - ay * bx
            if (abs(nz) < 0.0000001f) continue
            val nx = ay * bz - az * by
            val ny = az * bx - ax * bz
            val candidate = if (nz * nz > cosSquared * (nx * nx + ny * ny + nz * nz)) {
                BedProjection.OVERHANG
            } else BedProjection.SOLID
            val left = max(0, ceil(minOf(p[0], p[3], p[6]) / stepX - 0.50001f).toInt())
            val right = min(columns - 1, floor(maxOf(p[0], p[3], p[6]) / stepX - 0.49999f).toInt())
            val bottom = max(0, ceil(minOf(p[1], p[4], p[7]) / stepY - 0.50001f).toInt())
            val top = min(rows - 1, floor(maxOf(p[1], p[4], p[7]) / stepY - 0.49999f).toInt())
            if (left > right || bottom > top) continue
            budget -= (right - left + 1) * (top - bottom + 1)
            if (budget < 0) return null
            val inverse = 1f / nz
            for (row in bottom..top) {
                val y = (row + 0.5f) * stepY - p[1]
                val offset = (rows - 1 - row) * columns
                for (column in left..right) {
                    val x = (column + 0.5f) * stepX - p[0]
                    val u = (x * by - y * bx) * inverse
                    val w = (ax * y - ay * x) * inverse
                    if (u < -0.00001f || w < -0.00001f || u + w > 1.00001f) continue
                    val z = p[2] + u * az + w * bz
                    val index = offset + column
                    if (z < heights[index]) {
                        heights[index] = z
                        pixels[index] = candidate
                    }
                }
            }
        }
    }
    if (!low.isFinite() || pixels.none { it != 0.toByte() }) return null
    val plane = low + options.firstLayerHeight.coerceIn(0.02f, 1f)
    for (index in heights.indices) {
        if (heights[index] <= plane) pixels[index] = BedProjection.BASE
    }
    val area = stepX * stepY
    return BedProjection(
        columns, rows, pixels, pixels.count { it == BedProjection.BASE } * area,
        pixels.count { it == BedProjection.OVERHANG } * area,
        extents.conservative || parts.size != volumes.size ||
            parts.any { it.model.previewTriangles.size / 9 != it.model.triangles },
    )
}

internal fun compareBedFaces(
    obj: ProjectObject,
    objects: List<ProjectObject>,
    options: SliceOptions,
    checkActive: () -> Unit = {},
): List<BedFaceOption> {
    val planner = IncomingPlacement()
    val others = objects.filterNot { it.id == obj.id }
    val seed = obj.transform.copy(offsetZmm = 0f)
    val result = ArrayList<BedFaceOption>(7)
    val directions = HashSet<List<Int>>()
    for (face in BedFace.entries) {
        checkActive()
        val pose = if (face == BedFace.CURRENT) seed else seed.copy(
            rotationXdeg = face.x, rotationYdeg = face.y, rotationZdeg = 0f,
        )
        val unit = PlacementBasis(pose.copy(scale = 1f, scaleY = 1f, scaleZ = 1f))
        val direction = listOf(unit.z(1f, 0f, 0f), unit.z(0f, 1f, 0f), unit.z(0f, 0f, 1f))
            .map { (it * 100_000f).roundToInt() }
        // Keep a separate square-to-bed alternative for a non-square yaw.
        if (!directions.add(direction) && seed.rotationZdeg % 90f == 0f) continue
        var chosen = pose
        var bounds = obj.printExtents(chosen)
        var fits = false
        if (bounds.height > 0f && bounds.height <= options.maxPrintHeight + 0.001f) {
            for (turn in 0..1) {
                val candidate = if (turn == 0) pose else pose.copy(rotationZdeg = pose.rotationZdeg.signedTurn(90f))
                val staged = obj.copy(transform = candidate)
                val placed = planner.place(listOf(staged), others, options, recordPlacement = false)
                    ?.singleOrNull() ?: continue
                chosen = placed.transform
                if (turn != 0) bounds = obj.printExtents(chosen)
                fits = true
                break
            }
        }
        result += BedFaceOption(face, chosen, bounds, fits, obj.projectBed(chosen, bounds, options, checkActive))
    }
    return result
}

internal fun List<BedFaceOption>.suggestFace(goal: FaceGoal): BedFaceOption? {
    val usable = filter { it.fits && (goal == FaceGoal.HEIGHT || it.projection != null) }
    // Treat sub-millimetre differences as ties. Favour keeping the current
    // angle when all metrics agree, especially on symmetric solids.
    return usable.minWithOrNull(compareBy<BedFaceOption> {
        when (goal) {
            FaceGoal.HEIGHT -> (it.extents.height * 100f).roundToInt()
            FaceGoal.CONTACT -> -requireNotNull(it.projection).base.roundToInt()
            FaceGoal.OVERHANG -> requireNotNull(it.projection).overhang.roundToInt()
        }
    }.thenBy { it.projection?.overhang?.roundToInt() ?: Int.MAX_VALUE }
        .thenBy { -(it.projection?.base?.roundToInt() ?: 0) }
        .thenBy { (it.extents.height * 100f).roundToInt() })
}
