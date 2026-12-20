package com.ashcastle.duckyslicer

import kotlin.math.abs

/**
 * Places a file as one rigid group. Preserve the author's XY when it already
 * fits. Never rotate, rescale, drop in Z or alter any previously loaded object.
 * A bounded set of edge contacts avoids a fine-grained search over a large bed.
 */
internal class IncomingPlacement {
    private val occupied = ArrayList<PrintRect>()
    private var lastPrinter: SliceOptions? = null
    private var placedCount = -1

    fun place(
        group: List<ProjectObject>,
        existing: List<ProjectObject>,
        options: SliceOptions,
        exact: Boolean = true,
        recordPlacement: Boolean = true,
    ): List<ProjectObject>? {
        if (group.isEmpty()) return emptyList()
        if (lastPrinter !== options || existing.size != placedCount) {
            occupied.clear()
            for (obj in existing) occupied += obj.printExtents(useFullPreview = exact).placed(obj.transform, options)
            lastPrinter = options
            placedCount = existing.size
        }
        val pieces = group.map { it.printExtents(useFullPreview = exact).placed(it.transform, options) }
        val whole = PrintRect(
            pieces.minOf { it.left }, pieces.minOf { it.bottom }, pieces.maxOf { it.right }, pieces.maxOf { it.top },
        )
        val margin = options.edgeReserve()
        val width = options.bedSizeX
        val depth = options.bedSizeY
        val extra = maxOf(0.5f, options.modelClearance())
        val gap = maxOf(5f, extra)
        fun tryAt(dx: Float, dy: Float, separation: Float): Boolean {
            val outer = whole.move(dx, dy)
            if (outer.left < margin - 0.001f || outer.right > width - margin + 0.001f ||
                outer.bottom < margin - 0.001f || outer.top > depth - margin + 0.001f) return false
            val space = separation - 0.001f
            if (pieces.size == 1 && occupied.any { it.overlaps(outer, space) }) return false
            for (index in pieces.indices) {
                val t = group[index].transform
                if (abs(t.offsetXmm + dx) > ProjectStore.MAX_OFFSET_MM ||
                    abs(t.offsetYmm + dy) > ProjectStore.MAX_OFFSET_MM) return false
                val candidate = if (pieces.size == 1) outer else pieces[index].move(dx, dy)
                if (pieces.size > 1 && occupied.any { it.overlaps(candidate, space) }) return false
                if (!candidate.grow(margin - 0.0001f).fitsBed(options)) return false
            }
            return true
        }
        fun accept(dx: Float, dy: Float): List<ProjectObject> {
            if (recordPlacement) {
                pieces.forEach { occupied += it.move(dx, dy) }
                placedCount += pieces.size
            }
            if (dx == 0f && dy == 0f) return group
            return group.map { obj ->
                val t = obj.transform
                obj.copy(transform = t.copy(offsetXmm = t.offsetXmm + dx, offsetYmm = t.offsetYmm + dy))
            }
        }
        if (tryAt(0f, 0f, gap)) return accept(0f, 0f)
        val minX = margin - whole.left
        val maxX = width - margin - whole.right
        val minY = margin - whole.bottom
        val maxY = depth - margin - whole.top
        if (minX > maxX || minY > maxY) return null
        val centerX = width / 2f - whole.centerX
        val centerY = depth / 2f - whole.centerY
        for (distance in listOf(gap, extra).distinct()) {
            val deltas = ArrayList<Pair<Float, Float>>()
            fun add(x: Float, y: Float) { deltas += x.coerceIn(minX, maxX) to y.coerceIn(minY, maxY) }
            add(0f, 0f)
            add(centerX, centerY)
            for (rect in occupied) {
                val left = rect.left - whole.right - distance
                val right = rect.right - whole.left + distance
                val below = rect.bottom - whole.top - distance
                val above = rect.top - whole.bottom + distance
                for (dx in floatArrayOf(right, left)) {
                    add(dx, 0f)
                    add(dx, rect.bottom - whole.bottom)
                    add(dx, rect.top - whole.top)
                }
                for (dy in floatArrayOf(above, below)) {
                    add(0f, dy)
                    add(rect.left - whole.left, dy)
                    add(rect.right - whole.right, dy)
                }
            }
            for (x in listOf(minX, centerX, maxX)) for (y in listOf(minY, centerY, maxY)) add(x, y)
            for ((x, y) in deltas.distinct().sortedBy { it.first * it.first + it.second * it.second }) {
                if (tryAt(x, y, distance)) return accept(x, y)
            }
            // Concave and elliptical beds may have no feasible contact anchor.
            for (i in 0..16) for (j in 0..16) {
                val dx = minX + (maxX - minX) * i / 16f
                val dy = minY + (maxY - minY) * j / 16f
                if (tryAt(dx, dy, distance)) return accept(dx, dy)
            }
        }
        // The caller may keep the original position and request review.
        placedCount = -1
        return null
    }
}

internal fun ProjectSnapshot.freeTransform(
    source: ProjectObject, plateId: String, options: SliceOptions,
): ModelTransform? {
    val target = plates.firstOrNull { it.id == plateId } ?: return null
    return IncomingPlacement().place(
        listOf(source), target.objects, options, exact = false,
    )?.singleOrNull()?.transform
}
