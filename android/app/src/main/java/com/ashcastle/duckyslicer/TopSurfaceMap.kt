package com.ashcastle.duckyslicer

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Vertical projection of the transformed binary STL in printer coordinates. Keep the highest
 * intersection even for steep or flat triangles so they occlude any printable surface below.
 */
internal class TopSurfaceMap private constructor(
    private val left: Double,
    private val bottom: Double,
    private val width: Int,
    private val height: Int,
) {
    private val z = FloatArray(width * height) { Float.NEGATIVE_INFINITY }
    private val gentle = BooleanArray(z.size)
    private var remainingSamples = 32_000_000L
    // A near-vertical lip can fall entirely between projection samples.
    private val ridge = java.util.BitSet(z.size)

    internal fun hasGentleSurface(): Boolean = gentle.any { it }

    /** Require a continuous patch around the tip, including both sides of a stroke.
     * This rejects holes, vertical walls and abrupt steps. It does not model the hot end. */
    fun surfaceForTip(x: Double, y: Double, nozzle: Double): Double? {
        val center = surfaceAt(x, y) ?: return null
        val margin = max(PITCH, nozzle * 0.75)
        val x0 = floor((x - margin - left) / PITCH).toInt()
        val x1 = ceil((x + margin - left) / PITCH).toInt()
        val y0 = floor((y - margin - bottom) / PITCH).toInt()
        val y1 = ceil((y + margin - bottom) / PITCH).toInt()
        if (x0 < 0 || y0 < 0 || x1 >= width || y1 >= height) return null
        for (row in y0..y1) {
            var i = row * width + x0
            for (col in x0..x1) {
                if (!gentle[i] || ridge[i]) return null
                if (col > x0 && abs(z[i] - z[i - 1]) > MAX_SLOPE * PITCH + 1e-5) return null
                if (row > y0 && abs(z[i] - z[i - width]) > MAX_SLOPE * PITCH + 1e-5) return null
                i++
            }
        }
        return center
    }

    private fun markEdge(t: DoubleArray, start: Int, end: Int): Boolean {
        val x = (t[start] - left) / PITCH
        val y = (t[start + 1] - bottom) / PITCH
        val dx = (t[end] - t[start]) / PITCH
        val dy = (t[end + 1] - t[start + 1]) / PITCH
        val steps = ceil(2 * max(abs(dx), abs(dy))).toInt().coerceAtLeast(1)
        remainingSamples -= steps + 1L
        if (remainingSamples < 0) return false
        for (n in 0..steps) {
            val u = n.toDouble() / steps
            val col = (x + u * dx + 0.5).toInt().coerceIn(0, width - 1)
            val row = (y + u * dy + 0.5).toInt().coerceIn(0, height - 1)
            ridge.set(row * width + col)
        }
        return true
    }

    fun surfaceAt(x: Double, y: Double): Double? {
        val gx = (x - left) / PITCH
        val gy = (y - bottom) / PITCH
        if (gx < 0 || gy < 0 || gx >= width - 1 || gy >= height - 1) return null
        val col = gx.toInt()
        val row = gy.toInt()
        val i = row * width + col
        if (!gentle[i] || !gentle[i + 1] || !gentle[i + width] || !gentle[i + width + 1]) return null
        val a = z[i].toDouble()
        val b = z[i + 1].toDouble()
        val c = z[i + width].toDouble()
        val d = z[i + width + 1].toDouble()
        // Never interpolate across a step, hole or occlusion boundary.
        if (maxOf(abs(a - b), abs(c - d), abs(a - c), abs(b - d)) > MAX_SLOPE * PITCH) return null
        val u = gx - col
        val v = gy - row
        return (a * (1 - u) + b * u) * (1 - v) + (c * (1 - u) + d * u) * v
    }

    private fun project(t: DoubleArray): Boolean {
        val ax = t[0]
        val ay = t[1]
        val bx = t[3] - ax
        val by = t[4] - ay
        val bz = t[5] - t[2]
        val cx = t[6] - ax
        val cy = t[7] - ay
        val cz = t[8] - t[2]
        val det = bx * cy - by * cx
        if (abs(det) < 1e-10) {
            return max(abs(bz), abs(cz)) < 0.005 ||
                (markEdge(t, 0, 3) && markEdge(t, 3, 6) && markEdge(t, 6, 0))
        }
        val dx = (bz * cy - by * cz) / det
        val dy = (bx * cz - bz * cx) / det
        val slopeSquared = dx * dx + dy * dy
        if (slopeSquared > MAX_SLOPE * MAX_SLOPE &&
            (!markEdge(t, 0, 3) || !markEdge(t, 3, 6) || !markEdge(t, 6, 0))
        ) return false
        val eligible = det > 0 && slopeSquared in 0.000001..(MAX_SLOPE * MAX_SLOPE)
        val x0 = ceil((minOf(ax, t[3], t[6]) - left) / PITCH).toInt()
        val x1 = floor((maxOf(ax, t[3], t[6]) - left) / PITCH).toInt()
        val y0 = ceil((minOf(ay, t[4], t[7]) - bottom) / PITCH).toInt()
        val y1 = floor((maxOf(ay, t[4], t[7]) - bottom) / PITCH).toInt()
        remainingSamples -= (x1 - x0 + 1).toLong() * (y1 - y0 + 1)
        if (remainingSamples < 0) return false
        for (row in y0..y1) {
            val y = bottom + row * PITCH - ay
            for (col in x0..x1) {
                val x = left + col * PITCH - ax
                val u = (x * cy - y * cx) / det
                val v = (y * bx - x * by) / det
                if (u < -1e-8 || v < -1e-8 || u + v > 1.00000001) continue
                val elevation = (t[2] + u * bz + v * cz).toFloat()
                val i = row * width + col
                if (elevation > z[i]) {
                    z[i] = elevation
                    gentle[i] = eligible
                }
            }
        }
        return true
    }

    companion object {
        private const val PITCH = 0.2
        private const val MAX_SLOPE = 0.20 // ~11 degrees

        fun read(model: File, checkCanceled: () -> Unit): TopSurfaceMap? =
            RandomAccessFile(model, "r").use { input ->
                if (input.length() < 84) return null
                input.seek(80)
                val count = Integer.reverseBytes(input.readInt())
                if (count !in 1..500_000 || input.length() != 84L + count * 50L) return null
                val record = ByteBuffer.allocate(50 * 1024).order(ByteOrder.LITTLE_ENDIAN)
                val t = DoubleArray(9)
                var left = Double.POSITIVE_INFINITY
                var bottom = Double.POSITIVE_INFINITY
                var right = Double.NEGATIVE_INFINITY
                var top = Double.NEGATIVE_INFINITY
                var grid: TopSurfaceMap? = null
                // Two bounded passes keep peak memory independent of the triangle count.
                for (pass in 0..1) {
                    input.seek(84)
                    for (index in 0 until count) {
                        if (index % 1024 == 0) {
                            checkCanceled()
                            input.readFully(record.array(), 0, min(1024, count - index) * 50)
                        }
                        record.position(index % 1024 * 50 + 12)
                        for (i in t.indices) {
                            t[i] = record.float.toDouble()
                            if (!t[i].isFinite() || abs(t[i]) > 100_000) return null
                        }
                        if (pass == 0) {
                            for (i in 0..6 step 3) {
                                left = min(left, t[i])
                                bottom = min(bottom, t[i + 1])
                                right = max(right, t[i])
                                top = max(top, t[i + 1])
                            }
                        } else if (!checkNotNull(grid).project(t)) return null
                    }
                    if (pass == 0) {
                        val width = ceil((right - left) / PITCH).toInt() + 1
                        val height = ceil((top - bottom) / PITCH).toInt() + 1
                        if (width.toLong() * height > 2_000_000) return null
                        grid = TopSurfaceMap(left, bottom, width, height)
                    }
                }
                grid
            }
    }
}
