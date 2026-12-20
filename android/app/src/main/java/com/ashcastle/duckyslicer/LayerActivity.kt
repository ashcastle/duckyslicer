package com.ashcastle.duckyslicer

/** The optional companion to the geometry buffer in preview_seek.rs.
 * Keep counts for the entire job, including moves omitted from the 3D view.
 * Each pair holds a move count, 10 role bits, one change flag and 16 tool bits.
 * The tail is a table of first occurrences indexed by (role, tool). */
internal class LayerActivity private constructor(
    private val data: IntArray,
    val size: Int,
) {
    // The seven extrema are encoded as (float bits, zero-based layer). No
    // G-code text or per-segment statistics have to cross the JNI boundary.
    internal data class Extreme(val value: Float, val layer: Int)
    private fun extreme(slot: Int): Extreme? {
        val offset = size * 2 + FIRST_USES + 2 * slot
        val layer = data[offset + 1]
        val value = Float.fromBits(data[offset])
        return if (layer in 0 until size && value.isFinite()) Extreme(value, layer) else null
    }

    val limits = List(3) { axis -> extreme(axis * 2) to extreme(axis * 2 + 1) }
    val fastest = extreme(6)

    /** A rectangular, centerline check against the active slicing profile.
     * It does not account for macro expansion, offsets in firmware or head size. */
    fun exceeds(options: SliceOptions): Extreme? {
        val epsilon = 0.005f
        val (left, right) = limits[0]
        val (bottom, top) = limits[1]
        val (low, high) = limits[2]
        return high?.takeIf { it.value > options.maxPrintHeight + epsilon }
            ?: low?.takeIf { it.value < -epsilon }
            ?: left?.takeIf { it.value < options.bedOriginX - epsilon }
            ?: right?.takeIf { it.value > options.bedOriginX + options.bedSizeX + epsilon }
            ?: bottom?.takeIf { it.value < options.bedOriginY - epsilon }
            ?: top?.takeIf { it.value > options.bedOriginY + options.bedSizeY + epsilon }
    }

    val tools: List<Int>
    val peak: Int
    val firstChange: Int?
    val switches: Int
    val gaps: IntArray
    val total: Long

    init {
        var highest = 0
        var first = -1
        var last = -1
        var changes = 0
        var change: Int? = null
        var mask = 0
        var sum = 0L
        var empty = 0
        for (layer in 0 until size) {
            val n = count(layer)
            if (n > count(highest)) highest = layer
            if (n > 0) {
                if (first < 0) first = layer
                if (last >= 0) empty += layer - last - 1
                last = layer
            }
            if (changed(layer)) {
                if (change == null) change = layer
                changes++
            }
            mask = mask or toolMask(layer)
            sum += n
        }
        peak = highest
        total = sum
        firstChange = change
        switches = changes
        tools = (0 until GcodeLayerPreview.MAX_TOOL_COUNT).filter { mask and (1 shl it) != 0 }
        // Ignore header/footer layers that may exclusively contain machine commands.
        gaps = IntArray(empty)
        if (empty > 0) {
            var next = 0
            for (layer in first + 1 until last) if (count(layer) == 0) gaps[next++] = layer
        }
    }

    fun count(layer: Int): Int = data[layer * 2]
    private fun flags(layer: Int) = data[layer * 2 + 1]
    fun changed(layer: Int) = flags(layer) and (1 shl 10) != 0
    fun toolMask(layer: Int) = flags(layer) ushr 16
    fun contains(layer: Int, role: Int) = flags(layer) and (1 shl role) != 0

    fun firstUse(role: Int, tool: Int?): Int? {
        if (role !in 0 until GcodeLayerPreview.ROLE_COUNT) return null
        val base = size * 2 + role * GcodeLayerPreview.MAX_TOOL_COUNT
        fun find(index: Int) = data[base + index].takeIf { it in 0 until size }
        return if (tool == null) tools.minOfOrNull { find(it) ?: size }?.takeIf { it < size }
        else tool.takeIf { it in 0 until GcodeLayerPreview.MAX_TOOL_COUNT }?.let(::find)
    }

    fun nextGap(after: Int): Int? {
        if (gaps.isEmpty()) return null
        val at = gaps.binarySearch(after)
        return gaps.getOrElse(if (at >= 0) at + 1 else -at - 1) { gaps.first() }
    }

    /** Maximum per bin keeps brief peaks visible even on a narrow phone. */
    fun peaks(columns: Int): IntArray {
        val result = IntArray(columns.coerceIn(1, minOf(512, size)))
        for (layer in 0 until size) {
            val column = layer * result.size / size
            result[column] = maxOf(result[column], count(layer))
        }
        return result
    }

    companion object {
        private const val EXTREMA_WORDS = 7 * 2
        private const val FIRST_USES = GcodeLayerPreview.ROLE_COUNT * GcodeLayerPreview.MAX_TOOL_COUNT

        fun decode(raw: IntArray?, size: Int): LayerActivity? {
            if (size !in 1..65_536 || raw == null || raw.size != size * 2 + FIRST_USES + EXTREMA_WORDS) return null
            return LayerActivity(raw, size)
        }
    }
}
