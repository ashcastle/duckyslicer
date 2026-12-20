package com.ashcastle.duckyslicer

import kotlin.math.abs

internal enum class PlacementMode(val label: Int) {
    POSITION(R.string.place_move), ROTATION(R.string.place_turn),
    SIZE(R.string.place_size), TOOLS(R.string.place_tools),
}

/** A displayed unit maps to exactly one transform. Machine positions include
 * the configured bed origin. Dimensions are always measured along local axes. */
internal class PlacementEntry(
    val axis: ModelScaleAxis,
    val mode: PlacementMode,
    val options: SliceOptions,
    val transform: ModelTransform,
    geometry: ProjectObjectGeometry,
    val keepProportions: Boolean,
    val machine: Boolean,
    val millimeters: Boolean,
) {
    private val span = when (axis) {
        ModelScaleAxis.X -> options.bedSizeX
        ModelScaleAxis.Y -> options.bedSizeY
        ModelScaleAxis.Z -> options.maxPrintHeight
    }
    private val origin = if (!machine) 0f else when (axis) {
        ModelScaleAxis.X -> options.bedOriginX + options.bedSizeX / 2f
        ModelScaleAxis.Y -> options.bedOriginY + options.bedSizeY / 2f
        ModelScaleAxis.Z -> 0f
    }
    private val source = if (!millimeters) 100f else when (axis) {
        ModelScaleAxis.X -> geometry.maxX - geometry.minX
        ModelScaleAxis.Y -> geometry.maxY - geometry.minY
        ModelScaleAxis.Z -> geometry.maxZ - geometry.minZ
    }
    private val scales = floatArrayOf(transform.scale, transform.scaleY, transform.scaleZ)
    private val limits = ProjectStore.MIN_SCALE..ProjectStore.MAX_SCALE
    private val scale = scales[axis.ordinal]
    val valid = mode != PlacementMode.SIZE || source > 0.00001f
    val value = when (mode) {
        PlacementMode.POSITION -> origin + when (axis) {
            ModelScaleAxis.X -> transform.offsetXmm
            ModelScaleAxis.Y -> transform.offsetYmm
            ModelScaleAxis.Z -> transform.offsetZmm
        }
        PlacementMode.ROTATION -> when (axis) {
            ModelScaleAxis.X -> transform.rotationXdeg
            ModelScaleAxis.Y -> transform.rotationYdeg
            ModelScaleAxis.Z -> transform.rotationZdeg
        }.let { if (it in -180f..180f) it else it.signedTurn(0f) }
        PlacementMode.SIZE -> scale * source
        PlacementMode.TOOLS -> 0f
    }
    val unit = when {
        mode == PlacementMode.ROTATION -> "°"
        mode == PlacementMode.SIZE && !millimeters -> "%"
        else -> "mm"
    }
    val range = when (mode) {
        PlacementMode.POSITION -> if (axis == ModelScaleAxis.Z) -span..span
            else (origin - span / 2f)..(origin + span / 2f)
        PlacementMode.ROTATION -> -180f..180f
        PlacementMode.SIZE -> if (keepProportions) {
            val min = scale * (limits.start / scales.min())
            val max = scale * (limits.endInclusive / scales.max())
            minOf(min, scale) * source..maxOf(max, scale) * source
        } else limits.start * source..limits.endInclusive * source
        PlacementMode.TOOLS -> 0f..0f
    }

    fun resolve(input: Float): ModelTransform? {
        if (!input.isFinite() || !valid) return null
        // Allow the last digit rounded in the displayed lower or upper bound.
        if (mode != PlacementMode.ROTATION && (input < range.start - 0.00051f ||
                input > range.endInclusive + 0.00051f)) return null
        val bounded = input.coerceIn(range)
        return when (mode) {
            PlacementMode.POSITION -> {
                val offset = bounded - origin
                if (abs(offset) > ProjectStore.MAX_OFFSET_MM) return null
                when (axis) {
                    ModelScaleAxis.X -> transform.copy(offsetXmm = offset)
                    ModelScaleAxis.Y -> transform.copy(offsetYmm = offset)
                    ModelScaleAxis.Z -> transform.copy(offsetZmm = offset)
                }
            }
            PlacementMode.ROTATION -> {
                if (abs(input) > ProjectStore.MAX_ROTATION_DEG) return null
                val angle = if (input in range) input else input.signedTurn(0f)
                when (axis) {
                    ModelScaleAxis.X -> transform.copy(rotationXdeg = angle)
                    ModelScaleAxis.Y -> transform.copy(rotationYdeg = angle)
                    ModelScaleAxis.Z -> transform.copy(rotationZdeg = angle)
                }
            }
            PlacementMode.SIZE -> transform.withAxisScale(axis, bounded / source, keepProportions, limits)
            PlacementMode.TOOLS -> null
        }
    }
}

internal fun ModelTransform.alignedToEdge(
    axis: ModelScaleAxis, side: Int, extents: PrintExtents, options: SliceOptions,
): ModelTransform? {
    val margin = options.edgeReserve()
    val xy = extents.xy
    fun target(low: Float, high: Float, span: Float) = when (side) {
        -1 -> -span / 2f - low + margin
        1 -> span / 2f - high - margin
        else -> -(low + high) / 2f
    }
    val moved = when (axis) {
        ModelScaleAxis.X -> copy(offsetXmm = target(xy.left, xy.right, options.bedSizeX))
        ModelScaleAxis.Y -> copy(offsetYmm = target(xy.bottom, xy.top, options.bedSizeY))
        ModelScaleAxis.Z -> copy(offsetZmm = 0f)
    }
    return moved.takeIf { side == 0 || extents.placed(moved, options).grow(margin - 0.0001f).fitsBed(options) }
}
