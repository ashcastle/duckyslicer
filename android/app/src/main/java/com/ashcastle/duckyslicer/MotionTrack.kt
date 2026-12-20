package com.ashcastle.duckyslicer

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The viewer only reads the original app-owned document. Never load a raw path
 * from a project, a saved bundle, or user-supplied G-code comments. */
internal class MotionSource(private val path: String, private val stamp: PreviewFileStamp?) {
    private val fallback = if (stamp == null) File(path).run { length() to lastModified() } else null

    private fun unchanged() {
        if (stamp == null) check(fallback == File(path).run { length() to lastModified() })
        else check(PreviewFileStamp.read(path) == stamp)
    }

    fun page(layer: Int, from: Int): MotionTrack {
        unchanged()
        val payload = requireNotNull(NativeEngine.previewLayerMoves(path, layer, from))
        unchanged()
        return MotionTrack(from, payload)
    }

    /** Read a clipped source line only once the scrubber has settled. */
    fun excerpt(offset: Long): String {
        unchanged()
        val text = RandomAccessFile(path, "r").use { input ->
            require(offset in 0 until input.length())
            input.seek(offset)
            val bytes = ByteArray(385)
            val n = input.read(bytes)
            require(n > 0)
            val end = (0 until n).firstOrNull { i ->
                bytes[i] == 10.toByte() || bytes[i] == 13.toByte() || bytes[i] == ';'.code.toByte()
            } ?: n
            String(bytes, 0, minOf(end, 384), Charsets.UTF_8)
                .filter { it == '\t' || it in ' '..'~' }.trim() + if (end > 384) "…" else ""
        }
        unchanged()
        return text
    }
}

/** Native page layout is defined in preview_trace.rs. The input order includes travels,
 * extruder-only moves and Z lifts. Polylines for an arc all share its source command. */
internal class MotionTrack(val from: Int, private val words: IntArray) {
    companion object {
        const val LIMIT = 16_384
        private const val STRIDE = 16
        private const val MAX_LINES = 65_536
        const val TRAVEL = 0
        const val RETRACT = 1
        const val UNKNOWN = 2
        const val SLOW = 3
        const val MEDIUM = 4
        const val FAST = 5
        const val GROUPS = 6
    }

    val total = words.first()
    val count = (words.size - 1) / STRIDE
    init {
        require(from >= 0 && total >= from && (words.size - 1) % STRIDE == 0)
        require(count == minOf(total - from, LIMIT))
    }

    private fun field(i: Int, n: Int) = words[1 + i * STRIDE + n]
    private fun number(i: Int, n: Int) = Float.fromBits(field(i, n))
    fun line(i: Int) = field(i, 0)
    fun offset(i: Int) = (field(i, 1).toLong() and 0xffff_ffffL) or (field(i, 2).toLong() shl 32)
    fun role(i: Int) = field(i, 3) and 15
    fun tool(i: Int) = field(i, 3) ushr 4 and 15
    fun opcode(i: Int) = field(i, 3) ushr 8 and 3
    fun startKnown(i: Int) = field(i, 3) and 1024 != 0
    fun endKnown(i: Int) = field(i, 3) and 2048 != 0
    fun deposits(i: Int) = field(i, 3) and 4096 != 0
    fun startX(i: Int) = number(i, 4)
    fun startY(i: Int) = number(i, 5)
    fun startZ(i: Int) = number(i, 6)
    fun x(i: Int) = number(i, 7)
    fun y(i: Int) = number(i, 8)
    fun z(i: Int) = number(i, 9)
    fun delta(i: Int) = number(i, 10)
    fun speed(i: Int) = number(i, 11)
    private fun radius(i: Int) = number(i, 14)
    private fun sweep(i: Int) = number(i, 15)
    fun travelMm(i: Int): Float = when {
        !startKnown(i) || !endKnown(i) -> Float.NaN
        opcode(i) >= 2 -> radius(i) * abs(sweep(i))
        else -> hypot(x(i) - startX(i), y(i) - startY(i))
    }

    val fastest: Int
    val longestTravel: Int
    val firstDeposit: Int
    val lastDeposit: Int
    val hasRetraction: Boolean
    val hasSwap: Boolean
    val maxSpeed: Float
    val minSpeed: Float
    val uniformSpeed get() = maxSpeed - minSpeed < 0.01f
    val pageBounds = Bounds()
    val inkBounds = Bounds()

    class Bounds {
        private var minX = Float.POSITIVE_INFINITY
        private var maxX = Float.NEGATIVE_INFINITY
        private var minY = Float.POSITIVE_INFINITY
        private var maxY = Float.NEGATIVE_INFINITY
        val valid get() = minX <= maxX && minY <= maxY
        val width get() = if (valid) (maxX - minX).coerceAtLeast(1f) else 10f
        val height get() = if (valid) (maxY - minY).coerceAtLeast(1f) else 10f
        val x get() = if (valid) (maxX + minX) * 0.5f else 0f
        val y get() = if (valid) (maxY + minY) * 0.5f else 0f
        fun include(x: Float, y: Float) {
            minX = minOf(minX, x)
            maxX = maxOf(maxX, x)
            minY = minOf(minY, y)
            maxY = maxOf(maxY, y)
        }
    }

    // Float offsets in one packed buffer per category. A single indexed drawLines call
    // paints the finished prefix of each category, regardless of the number of moves.
    val starts = Array(GROUPS) { IntArray(count + 1) }
    val lines: Array<FloatArray>

    fun group(i: Int): Int = when {
        delta(i) < 0f -> RETRACT
        !deposits(i) -> TRAVEL
        !speed(i).isFinite() -> UNKNOWN
        uniformSpeed -> MEDIUM
        speed(i) <= minSpeed + (maxSpeed - minSpeed) / 3f -> SLOW
        speed(i) <= minSpeed + (maxSpeed - minSpeed) * (2f / 3f) -> MEDIUM
        else -> FAST
    }

    init {
        var peak = -1
        var top = 0f
        var bottom = Float.POSITIVE_INFINITY
        var longest = -1
        var distance = 0f
        var first = -1
        var last = -1
        var arcs = 0
        var retract = false
        var swap = false
        for (i in 0 until count) {
            if (deposits(i)) {
                if (first == -1) first = i
                last = i
                if (speed(i) < bottom) bottom = speed(i)
                if (speed(i) > top) {
                    top = speed(i)
                    peak = i
                }
            } else {
                val length = travelMm(i)
                if (length > distance) {
                    distance = length
                    longest = i
                }
            }
            if (delta(i) < 0f) retract = true
            if (i > 0 && tool(i) != tool(i - 1)) swap = true
            if (opcode(i) >= 2) arcs++
        }
        firstDeposit = first
        lastDeposit = last
        fastest = peak
        maxSpeed = top
        minSpeed = minOf(top, bottom)
        longestTravel = longest
        hasRetraction = retract
        hasSwap = swap
        val arcLimit = ((MAX_LINES - count + arcs) / arcs.coerceAtLeast(1)).coerceIn(4, 256)
        for (i in 0 until count) {
            for (indices in starts) indices[i + 1] = indices[i]
            if (endKnown(i)) pageBounds.include(x(i), y(i))
            if (!startKnown(i) || !endKnown(i)) continue
            val steps = when {
                opcode(i) >= 2 && radius(i).isFinite() -> {
                    val stepAngle = minOf(PI / 8, 2 * acos((1.0 - 0.0125 / radius(i)).coerceIn(-1.0, 1.0)))
                    ceil(abs(sweep(i)) / stepAngle).toInt().coerceIn(2, arcLimit)
                }
                opcode(i) >= 2 || (startX(i) == x(i) && startY(i) == y(i)) -> 0
                else -> 1
            }
            starts[group(i)][i + 1] += steps * 4
        }
        lines = Array(GROUPS) { group -> FloatArray(starts[group].last()) }
        for (i in 0 until count) {
            val bucket = group(i)
            val points = lines[bucket]
            val base = starts[bucket][i]
            val steps = (starts[bucket][i + 1] - base) / 4
            if (steps == 0) continue
            var ax = startX(i)
            var ay = startY(i)
            val cx = number(i, 12)
            val cy = number(i, 13)
            val angle = if (steps == 1) 0f else atan2(ay - cy, ax - cx)
            pageBounds.include(ax, ay)
            if (deposits(i)) inkBounds.include(ax, ay)
            for (j in 1..steps) {
                val at = angle + sweep(i) * j / steps
                val bx = if (j == steps) x(i) else cx + radius(i) * cos(at)
                val by = if (j == steps) y(i) else cy + radius(i) * sin(at)
                val p = base + (j - 1) * 4
                points[p] = ax
                points[p + 1] = ay
                points[p + 2] = bx
                points[p + 3] = by
                pageBounds.include(bx, by)
                if (deposits(i)) inkBounds.include(bx, by)
                ax = bx
                ay = by
            }
        }
    }

    fun nextAfter(selected: Int, predicate: (Int) -> Boolean): Int {
        for (step in 1..count) {
            val i = (selected + step) % count
            if (predicate(i)) return i
        }
        return selected
    }

    /** Search in screen-correct model units. Tapping overlapping paths again cycles them. */
    fun closest(x: Float, y: Float, tolerance: Float, current: Int, includeTravel: Boolean): Int {
        var best = tolerance * tolerance
        var found = -1
        for (step in 1..count) {
            val i = (current + step) % count
            if (!includeTravel && !deposits(i)) continue
            val bucket = group(i)
            val data = lines[bucket]
            val a = starts[bucket][i]
            val b = starts[bucket][i + 1]
            for (p in a until b step 4) {
                val u = data[p + 2] - data[p]
                val v = data[p + 3] - data[p + 1]
                val dx = x - data[p]
                val dy = y - data[p + 1]
                val t = ((dx * u + dy * v) / (u * u + v * v).coerceAtLeast(1e-12f)).coerceIn(0f, 1f)
                val d = (dx - t * u) * (dx - t * u) + (dy - t * v) * (dy - t * v)
                if (d < best) {
                    best = d
                    found = i
                }
            }
        }
        return found
    }
}
