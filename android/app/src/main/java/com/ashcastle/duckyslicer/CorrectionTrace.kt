package com.ashcastle.duckyslicer

import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/** Measurements read from the committed output. Points are retained only for the
 * deepest stroke per layer. Never infer corrections from arbitrary imported Z moves. */
internal data class DropSample(val distance: Float, val dropUm: Float)
internal data class CorrectedLayer(
    val index: Int,
    val z: Float,
    val strokes: Int,
    val distance: Float,
    val peakUm: Float,
    val profile: List<DropSample>,
)

private fun String.axis(letter: Char): Double? {
    val start = indexOf(" $letter")
    if (start < 0) return null
    val from = start + 2
    val end = indexOf(' ', from).takeIf { it >= 0 } ?: length
    return substring(from, end).substringBefore(';').toDoubleOrNull()?.takeIf { it.isFinite() }
}

internal fun readCorrectionTrace(
    file: File,
    expected: TopCorrection,
    checkCanceled: () -> Unit,
): List<CorrectedLayer>? {
    if (!file.isFile || file.length() !in 1L..128L * 1024 * 1024) return null
    val layers = ArrayList<CorrectedLayer>()
    var layer = -1
    var xLine = ""
    var yLine = ""
    var zLine = ""
    var strokes = 0
    var points = 0
    var lines = 0
    file.bufferedReader(bufferSize = 64 * 1024).use { input ->
        while (true) {
            if (++lines % 2048 == 0) checkCanceled()
            val line = input.readLine() ?: break
            if (line == ";LAYER_CHANGE" || line == "; CHANGE_LAYER") {
                layer++
                continue
            }
            if (line.startsWith("G1 ") || line.startsWith("G0 ")) {
                // On the common path retain the last source line without parsing each axis.
                if (" X" in line) xLine = line
                if (" Y" in line) yLine = line
                if (" Z" in line) zLine = line
                continue
            }
            if (line != ";DUCKY_NONPLANAR_BEGIN") continue
            if (layer <= 0 || ++strokes > expected.strokes) return null
            var x = xLine.axis('X') ?: return null
            var y = yLine.axis('Y') ?: return null
            val z = zLine.axis('Z') ?: return null
            var distance = 0.0
            var peak = 0f
            val profile = arrayListOf(DropSample(0f, 0f))
            while (true) {
                val move = input.readLine() ?: return null
                if (move == ";DUCKY_NONPLANAR_END") break
                if (move.startsWith("G1 F")) continue
                if (!move.startsWith("G1 X") || ++points > 500_000 || profile.size > 2_000) return null
                val nx = move.axis('X') ?: return null
                val ny = move.axis('Y') ?: return null
                val nz = move.axis('Z') ?: return null
                val dz = ((z - nz) * 1000).toFloat()
                if (dz !in -0.002f..80.002f) return null
                distance += hypot(nx - x, ny - y)
                peak = maxOf(peak, dz)
                profile.add(DropSample(distance.toFloat(), dz.coerceAtLeast(0f)))
                x = nx
                y = ny
                xLine = move
                yLine = move
                zLine = move
            }
            if (profile.last().dropUm > 0.002f || distance !in 0.75..500.01 || peak <= 0) return null
            val previous = layers.lastOrNull()?.takeIf { it.index == layer }
            if (previous == null) {
                if (layers.size >= 5_000) return null
                layers.add(CorrectedLayer(layer, z.toFloat(), 1, distance.toFloat(), peak, profile))
            } else {
                layers[layers.lastIndex] = previous.copy(
                    strokes = previous.strokes + 1,
                    distance = previous.distance + distance.toFloat(),
                    peakUm = maxOf(previous.peakUm, peak),
                    profile = if (peak >= previous.peakUm) profile else previous.profile,
                )
            }
        }
    }
    checkCanceled()
    val deepest = layers.firstOrNull { it.index == expected.layerIndex } ?: return null
    return layers.takeIf {
        strokes == expected.strokes && abs(deepest.peakUm - expected.maxDropMicrons) <= 0.502f &&
            layers.all { l -> l.peakUm <= deepest.peakUm + 0.002f }
    }
}
