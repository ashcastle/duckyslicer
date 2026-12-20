package com.ashcastle.duckyslicer

import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

internal fun List<ProjectPlate>.availableCopies(obj: ProjectObject): Int {
    val objectSlots = ProjectStore.MAX_PROJECT_OBJECTS - sumOf { it.objects.size }
    val volumeSlots = ProjectStore.MAX_PROJECT_VOLUMES - sumOf { plate -> plate.objects.sumOf { it.volumes.size } }
    return min(objectSlots, volumeSlots / obj.volumes.size).coerceAtLeast(0)
}

internal fun SliceOptions.brimBorder(): Float = when (brimType) {
    "no_brim", "inner_only" -> 0f
    else -> brimWidth + brimObjectGap
}

internal fun SliceOptions.edgeReserve(): Float = maxOf(
    1f,
    brimBorder() + if (skirtLoops > 0) skirtDistance + nozzleDiameter * skirtLoops else 0f,
    if (raftLayers > 0) raftExpansion + raftFirstLayerExpansion else 0f,
)

internal fun SliceOptions.modelClearance(): Float = maxOf(
    2 * brimBorder(),
    if (raftLayers > 0) 2 * (raftExpansion + raftFirstLayerExpansion) else 0f,
    if (printSequence == "by object") extruderClearanceRadius else 0f,
)

internal data class PlannedCopy(val transform: ModelTransform, val bounds: PrintRect)

internal data class CopyLayout(
    val source: ProjectObject,
    val sourcePlacement: PlannedCopy,
    val copies: List<PlannedCopy>,
    val obstacles: List<PrintRect>,
    val gap: Float,
    val sourceFits: Boolean,
    val turned: Boolean,
)

/**
 * Try independent centered, edge and source-anchored grids. The original and all other
 * objects stay put unless the user elects to re-center a single model. Never infer a
 * safe machine path from these rectangles. The actual print still goes through Orca.
 */
internal fun planCopies(
    items: List<ProjectObject>,
    source: ProjectObject,
    options: SliceOptions,
    capacity: Int,
    requestedGap: Float,
    allowTurn: Boolean,
    centerGroup: Boolean,
    requestedCopies: Int = Int.MAX_VALUE,
): CopyLayout {
    val canCenter = centerGroup && items.size == 1
    val extents = source.printExtents()
    val original = PlannedCopy(source.transform, extents.placed(source.transform, options))
    val obstacles = items.filterNot { it.id == source.id }.map { it.printExtents().placed(it.transform, options) }
    val ear = items.maxOfOrNull { obj -> obj.brimPoints.points.maxOfOrNull { it.radiusMm } ?: 0f } ?: 0f
    val gap = maxOf(requestedGap.coerceIn(0.5f, 100f), options.modelClearance(), 2f * ear)
    val margin = max(options.edgeReserve(), ear)
    val slots = min(capacity, requestedCopies).coerceIn(0, ProjectStore.MAX_PROJECT_OBJECTS)
    val heightFits = source.transform.offsetZmm + extents.height <= options.maxPrintHeight + 0.001f &&
        source.transform.offsetZmm + extents.height > 0f
    val sourceFits = heightFits && original.bounds.fitsBed(options) &&
        obstacles.none { it.overlaps(original.bounds) }
    val unchanged = CopyLayout(source, original, emptyList(), obstacles, gap, sourceFits, false)
    if (slots == 0 || !heightFits || (!canCenter && !sourceFits)) return unchanged
    val usableWidth = options.bedSizeX - margin * 2
    val usableDepth = options.bedSizeY - margin * 2
    val bedX = options.bedSizeX / 2f
    val bedY = options.bedSizeY / 2f
    val anchor = original.bounds
    var best = unchanged

    for (turn in 0..(if (allowTurn) 1 else 0)) {
        val t = if (turn == 0) source.transform else
            source.transform.copy(rotationZdeg = source.transform.rotationZdeg.signedTurn(90f))
        val relative = if (turn == 0) extents.xy else source.printExtents(t).xy
        val w = relative.width
        val h = relative.depth
        if (w <= 0f || h <= 0f || w > usableWidth || h > usableDepth) continue
        val pitchX = w + gap
        val pitchY = h + gap
        val cols = floor((usableWidth + gap) / pitchX).toInt().coerceAtLeast(1)
        val rows = floor((usableDepth + gap) / pitchY).toInt().coerceAtLeast(1)
        val total = slots + if (canCenter) 1 else 0

        fun placement(left: Float, bottom: Float): PlannedCopy? {
            val rect = PrintRect(left, bottom, left + w, bottom + h)
            if (!rect.grow(margin).fitsBed(options)) return null
            if (!canCenter && rect.overlaps(anchor, gap - 0.001f)) return null
            if (obstacles.any { it.overlaps(rect, gap - 0.001f) }) return null
            val dx = left - relative.left - bedX
            val dy = bottom - relative.bottom - bedY
            if (abs(dx) > ProjectStore.MAX_OFFSET_MM || abs(dy) > ProjectStore.MAX_OFFSET_MM) return null
            return PlannedCopy(t.copy(offsetXmm = dx, offsetYmm = dy), rect)
        }

        // Compact the requested quantity into a balanced block, including a centered last row.
        if (canCenter && cols.toLong() * rows >= total) {
            var columns = min(total, cols)
            var bestShape = Float.POSITIVE_INFINITY
            for (n in 1..min(total, cols)) {
                val lineCount = (total + n - 1) / n
                if (lineCount > rows) continue
                val score = max(n * pitchX / usableWidth, lineCount * pitchY / usableDepth) +
                    (n * lineCount - total) * 0.001f
                if (score < bestShape) {
                    columns = n
                    bestShape = score
                }
            }
            val lines = (total + columns - 1) / columns
            val group = ArrayList<PlannedCopy>(total)
            for (index in 0 until total) {
                val row = index / columns
                val count = min(columns, total - row * columns)
                val x = bedX - (count * pitchX - gap) / 2f + index % columns * pitchX
                val y = bedY - (lines * pitchY - gap) / 2f + row * pitchY
                group.add(placement(x, y) ?: break)
            }
            if (group.size == total) return CopyLayout(
                source, group.first(), group.drop(1), obstacles, gap, true, turn != 0,
            )
        }

        // Bound candidate work even for e.g. a 0.1 mm object on a 2 m bed.
        val maxSamples = max(512, total * 6)
        val axisLimit = maxSamples.coerceAtMost(512)
        fun gridAxis(start: Float, step: Float, size: Float, length: Float, focus: Float): List<Float> {
            val first = start - floor((start - margin) / step) * step
            val count = (floor((length - margin - size - first + 0.0001f) / step).toInt() + 1).coerceAtLeast(0)
            val nearest = ((focus - first - size / 2f) / step).toInt()
            val offset = (nearest - axisLimit / 2).coerceIn(0, max(0, count - axisLimit))
            return List(min(axisLimit, count)) { first + (offset + it) * step }
                .sortedBy { abs(it + size / 2f - focus) }
        }
        val focusX = if (canCenter) bedX else anchor.centerX
        val focusY = if (canCenter) bedY else anchor.centerY
        val grids = listOf(
            (if (canCenter) bedX - w / 2f else anchor.right + gap) to
                (if (canCenter) bedY - h / 2f else anchor.bottom),
            bedX - (cols * pitchX - gap) / 2f to bedY - (rows * pitchY - gap) / 2f,
            margin to margin,
            (options.bedSizeX - margin - w) to (options.bedSizeY - margin - h),
            (anchor.left - w - gap) to (anchor.top + gap),
        )
        for ((x, y) in grids.distinct()) {
            val xs = gridAxis(x, pitchX, w, options.bedSizeX, focusX)
            val ys = gridAxis(y, pitchY, h, options.bedSizeY, focusY)
            val placements = ArrayList<PlannedCopy>(total)
            var sampled = 0
            // Diagonals in the sorted grids visit nearby cells before distant ones.
            scan@ for (sum in 0 until xs.size + ys.size - 1) {
                for (i in max(0, sum - ys.lastIndex)..min(sum, xs.lastIndex)) {
                    if (++sampled > maxSamples) break@scan
                    placements.add(placement(xs[i], ys[sum - i]) ?: continue)
                    if (placements.size == total) break@scan
                }
            }
            if (placements.isEmpty()) continue
            val copies = if (canCenter) placements.drop(1) else placements
            if (copies.size > best.copies.size) {
                best = CopyLayout(
                    source, if (canCenter) placements.first() else original,
                    copies, obstacles, gap, true, turn != 0,
                )
            }
            if (best.copies.size == slots) return best
        }
    }
    return best
}

/** One undo entry for the entire operation. Preserve per-volume paint, roles and process overrides. */
internal fun CopyLayout.applyTo(history: ProjectHistoryState): ProjectHistoryState {
    val snapshot = history.current
    if (!sourceFits || copies.isEmpty() || copies.size > snapshot.plates.availableCopies(source) ||
        snapshot.objects.none { it == source }
    ) return history
    val originals = snapshot.objects.map { obj ->
        if (obj.id == source.id) obj.copy(transform = sourcePlacement.transform) else obj
    }
    val added = copies.map { copy ->
        val id = UUID.randomUUID().toString()
        source.copy(id = id, volumes = source.rebaseVolumeIds(id), transform = copy.transform)
    }
    // Keep the selected copy in reach, even on a full bed.
    val nearest = added.minBy { obj ->
        val t = obj.transform
        t.offsetXmm * t.offsetXmm + t.offsetYmm * t.offsetYmm
    }
    return history.replaceActiveObjects(originals + added, nearest.id)
}
