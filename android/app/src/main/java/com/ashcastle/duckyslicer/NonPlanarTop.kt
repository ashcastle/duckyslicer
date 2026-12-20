package com.ashcastle.duckyslicer

import java.io.BufferedWriter
import java.io.File
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.StringTokenizer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/** The editor and the slicing worker must agree even after a printer change. */
internal fun SliceOptions.topFinishingConflict(
    volumeCount: Int,
    pauses: LayerPauseEvents,
    changes: LayerFilamentChanges,
    custom: LayerCustomGCodeEvents,
): Int? = topFinishingConflictCode(volumeCount, pauses, changes, custom)?.topMessage()

internal fun SliceOptions.topFinishingConflictCode(
    volumeCount: Int,
    pauses: LayerPauseEvents,
    changes: LayerFilamentChanges,
    custom: LayerCustomGCodeEvents,
): SliceWarningCode? = when {
    volumeCount != 1 || resolvedFilamentSlots().size != 1 -> SliceWarningCode.TOP_SINGLE
    !printerProfile.useRelativeEDistances -> SliceWarningCode.TOP_RELATIVE
    spiralMode || raftLayers > 0 || ironing.type != "no ironing" -> SliceWarningCode.TOP_PROCESS
    pauses.values.isNotEmpty() || changes.values.isNotEmpty() || custom.values.isNotEmpty() ->
        SliceWarningCode.TOP_EVENTS
    else -> null
}

private fun SliceWarningCode.topMessage(): Int? = when (this) {
    SliceWarningCode.NONPLANAR_APPLIED -> R.string.nonplanar_applied
    SliceWarningCode.TOP_SINGLE -> R.string.nonplanar_single
    SliceWarningCode.TOP_RELATIVE -> R.string.nonplanar_relative
    SliceWarningCode.TOP_PROCESS -> R.string.nonplanar_process
    SliceWarningCode.TOP_EVENTS -> R.string.nonplanar_events
    SliceWarningCode.TOP_LIMIT -> R.string.top_limit
    SliceWarningCode.TOP_SURFACE -> R.string.top_flat
    SliceWarningCode.TOP_CLEARANCE -> R.string.top_clearance
    SliceWarningCode.TOP_MOTION -> R.string.top_unsupported
    SliceWarningCode.TOP_MIN_HEIGHT -> R.string.top_minimum
    SliceWarningCode.TOP_NO_SKIN -> R.string.top_no_skin
    SliceWarningCode.TOP_WRITE -> R.string.top_write
    else -> null
}

internal fun Set<SliceWarningCode>.topFinishingMessage(): Int? =
    firstNotNullOfOrNull { it.topMessage() } ?: R.string.nonplanar_skipped.takeIf {
        SliceWarningCode.NONPLANAR_SKIPPED in this
    }

/**
 * Z anti-aliasing for Orca's top-surface strokes, never for imported G-code.
 * Only reduce the gap, returning to the original XYZ at each stroke boundary. This keeps
 * subsequent travels, retracts, perimeters, layer events and the next layer unchanged.
 */
internal class NonPlanarTop(
    private val surface: TopSurfaceMap,
    private val minimumHeight: Double,
    private val maxSpeedZ: Double,
    private val nozzle: Double,
) {
    private val decimal = DecimalFormat("0.######", DecimalFormatSymbols(Locale.US))
    private var layer = 0
    private var layerZ = Double.NaN
    private var previousZ = Double.NaN
    private var height = Double.NaN
    private var top = false
    private var finished = false
    private var absolute = false
    private var relativeE = false
    private var x = Double.NaN
    private var y = Double.NaN
    private var z = Double.NaN
    private var feed = Double.NaN
    private var samples = 0
    private var changed = false
    private var maxDrop = 0.0
    private var deepestLayer = 0
    private var strokes = 0
    private var sawTop = false
    private var sawHeightReserve = false
    private var completed = false
    var skipReason = SliceWarningCode.TOP_MOTION
        private set

    private fun exceededLimit(): Boolean {
        skipReason = SliceWarningCode.TOP_LIMIT
        return false
    }
    val correction: TopCorrection?
        get() = if (!completed || strokes == 0) null else
            TopCorrection(deepestLayer, (maxDrop * 1000).roundToInt(), strokes)

    /** False discards the entire candidate, including any earlier changes. */
    fun rewrite(
        source: File,
        destination: File,
        byteLimit: Long,
        checkCanceled: () -> Unit,
        onProgress: (Int) -> Unit = {},
    ): Boolean {
        checkCanceled()
        if (!minimumHeight.isFinite() || minimumHeight < 0 || !nozzle.isFinite() ||
            nozzle !in 0.05..2.0 || !maxSpeedZ.isFinite() || maxSpeedZ <= 0
        ) return false
        if (!surface.hasGentleSurface()) {
            skipReason = SliceWarningCode.TOP_SURFACE
            return false
        }
        val length = source.length().coerceAtLeast(1)
        var progress = 0
        var processed = 0L
        source.bufferedReader().use { input ->
            destination.bufferedWriter().use { out ->
                var lines = 0
                while (true) {
                    if (lines++ % 1024 == 0) {
                        checkCanceled()
                        val step = min(9, (processed * 10 / length).toInt())
                        if (step > progress) {
                            onProgress(step)
                            progress = step
                        }
                        if (destination.length() > byteLimit) return exceededLimit()
                    }
                    val line = input.readLine() ?: break
                    if (line.length > 65_536) return exceededLimit()
                    try {
                        if (!process(line, out)) return false
                    } catch (_: NumberFormatException) {
                        return false
                    }
                    processed += line.length + 1
                    if (samples > 500_000) return exceededLimit()
                }
            }
        }
        checkCanceled()
        if (!changed) {
            skipReason = when {
                !sawTop -> SliceWarningCode.TOP_NO_SKIN
                !sawHeightReserve -> SliceWarningCode.TOP_MIN_HEIGHT
                else -> SliceWarningCode.TOP_CLEARANCE
            }
            return false
        }
        if (destination.length() !in 1..byteLimit) return exceededLimit()
        completed = true
        return true
    }

    private fun process(line: String, out: BufferedWriter): Boolean {
        when {
            line == ";LAYER_CHANGE" || line == "; CHANGE_LAYER" -> {
                if (finished || !absolute || !relativeE) return false
                layer++
                top = false
                previousZ = layerZ
                layerZ = Double.NaN
                height = Double.NaN
            }
            line.startsWith(";Z:") || line.startsWith("; Z_HEIGHT:") ->
                layerZ = line.substringAfter(':').trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return false
            line.startsWith(";HEIGHT:") || line.startsWith("; LAYER_HEIGHT:") ->
                height = line.substringAfter(':').trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return false
            line.startsWith(";TYPE:") || line.startsWith("; FEATURE:") -> {
                val role = line.substringAfter(':').trim()
                top = role == "Top surface"
                if (top && layer > 1) {
                    sawTop = true
                    if (height - minimumHeight >= 0.005) sawHeightReserve = true
                }
                if (layer > 0 && role == "Custom") finished = true
                if (finished && role != "Custom") return false
            }
            line.startsWith(";DUCKY_NONPLANAR_") -> return false
            !finished && line.isNotBlank() && line[0] != ';' -> {
                val tokens = StringTokenizer(line.substringBefore(';'))
                if (tokens.hasMoreTokens()) {
                    when (val command = tokens.nextToken()) {
                        "G90" -> {
                            absolute = true
                            // G90 may also reset the extrusion mode on Marlin.
                            relativeE = false
                        }
                        "G91" -> {
                            absolute = false
                            relativeE = false
                            x = Double.NaN
                            y = Double.NaN
                            z = Double.NaN
                        }
                        "G21" -> Unit
                        "M83" -> relativeE = true
                        "M82" -> relativeE = false
                        "G92" -> if (!tokens.hasMoreTokens() ||
                            !tokens.nextToken().startsWith("E") || tokens.hasMoreTokens()
                        ) return false
                        "G20", "G93", "G95", "M200", "M220" -> return false
                        "G0", "G1" -> if (layer > 0) {
                            if (!absolute || !relativeE) return false
                            if (move(command, tokens, line, out)) {
                                changed = true
                                return true
                            }
                        }
                        "M73", "M104", "M106", "M107", "M109", "M140", "M190",
                        "M204", "M205", "M900", "M400", "M117", "SET_PRESSURE_ADVANCE",
                        "SET_VELOCITY_LIMIT", "EXCLUDE_OBJECT_START", "EXCLUDE_OBJECT_END" -> Unit
                        else -> if (layer > 0 || command.startsWith("T") && command != "T0") return false
                    }
                }
            }
        }
        out.appendLine(line)
        return true
    }

    private fun move(command: String, tokens: StringTokenizer, line: String, out: BufferedWriter): Boolean {
        val startX = x
        val startY = y
        var extrusion = 0.0
        var hasZ = false
        var hasFeed = false
        var seen = 0
        while (tokens.hasMoreTokens()) {
            val token = tokens.nextToken()
            val axis = token[0]
            val mask = 1 shl (axis - 'A')
            if (seen and mask != 0) throw NumberFormatException()
            seen = seen or mask
            // Orca emits plain decimal millimetres. Avoid a regex and multiple allocations per axis.
            val value = axisValue(token)
            when (axis) {
                'X' -> x = value
                'Y' -> y = value
                'Z' -> {
                    z = value
                    hasZ = true
                }
                'F' -> {
                    feed = value
                    hasFeed = true
                }
                'E' -> extrusion = value
                else -> throw NumberFormatException()
            }
        }
        return command == "G1" && top && layer > 1 && !hasZ && extrusion > 0 &&
            abs(z - layerZ) < 0.0006 && height in 0.05..0.6 && abs(layerZ - previousZ - height) < 0.001 &&
            feed > 0 && startX.isFinite() && startY.isFinite() && ';' !in line &&
            writeStroke(out, startX, startY, extrusion, hasFeed)
    }

    private fun axisValue(token: String): Double {
        val negative = token.getOrNull(1) == '-'
        val start = if (negative) 2 else 1
        if (token.length <= start || token.length > 16) throw NumberFormatException()
        var value = 0L
        var scale = 0L
        for (i in start until token.length) {
            val c = token[i]
            if (c == '.' && scale == 0L && i < token.lastIndex) {
                scale = 1
            } else {
                if (c !in '0'..'9') throw NumberFormatException()
                value = value * 10 + (c - '0')
                scale *= 10
            }
        }
        return (if (negative) -value else value).toDouble() / scale.coerceAtLeast(1)
    }

    private fun writeStroke(
        out: BufferedWriter,
        startX: Double,
        startY: Double,
        extrusion: Double,
        hasFeed: Boolean,
    ): Boolean {
        val dx = x - startX
        val dy = y - startY
        val length = hypot(dx, dy)
        // A rounded layer marker may differ slightly from the physical motion. Respect
        // the smaller of the declared layer and the actual nominal gap.
        val gap = min(height, z - previousZ)
        val limit = minOf(0.08, 0.35 * gap, gap - minimumHeight, nozzle * 0.18)
        if (length !in 0.8..500.0 || limit < 0.005) return false
        val count = ceil(length / 0.25).toInt()
        if (extrusion / count < 0.00001) return false
        samples += count
        val drop = DoubleArray(count + 1)
        val step = length / count
        val maxStep = step * 0.12
        for (i in 1 until count) {
            val t = i.toDouble() / count
            val actual = surface.surfaceForTip(startX + dx * t, startY + dy * t, nozzle) ?: continue
            val error = z - actual
            if (error > 0 && error <= 0.5 * height + 0.001) {
                drop[i] = minOf(limit, error, drop[i - 1] + maxStep)
            }
        }
        for (i in count - 1 downTo 1) drop[i] = min(drop[i], drop[i + 1] + maxStep)
        // Restrict isolated dips at triangle seams without increasing the local correction.
        var prior = 0.0
        for (i in 1 until count) {
            val here = drop[i]
            drop[i] = min(here, (prior + 2 * here + drop[i + 1]) * 0.25)
            prior = here
        }
        val strokeDrop = drop.maxOrNull() ?: return false
        if (strokeDrop < 0.005) return false

        // Cap the vertical component with margin and restore the previous modal feed.
        val adjustedFeed = min(feed, floor(maxSpeedZ * 60 * 0.8 / 0.12))
        if (adjustedFeed < 1) return false
        strokes++
        if (strokeDrop >= maxDrop) {
            maxDrop = strokeDrop
            deepestLayer = layer - 1
        }
        out.appendLine(";DUCKY_NONPLANAR_BEGIN")
        var desiredExtrusion = 0.0
        var emittedMicrons = 0L
        for (i in 1..count) {
            val t = i.toDouble() / count
            val gapRatio = 1.0 - (drop[i - 1] + drop[i]) / (2 * gap)
            // Carry sub-micron E rounding into the next segment, not the next stroke.
            desiredExtrusion += extrusion / count * gapRatio
            val targetMicrons = kotlin.math.round(desiredExtrusion * 1_000_000).toLong()
            val delta = (targetMicrons - emittedMicrons) / 1_000_000.0
            emittedMicrons = targetMicrons
            out.append("G1 X").append(decimal.format(if (i == count) x else startX + dx * t))
                .append(" Y").append(decimal.format(if (i == count) y else startY + dy * t))
                .append(" Z").append(decimal.format(z - drop[i]))
                .append(" E").append(decimal.format(delta))
            if (i == 1 && (hasFeed || adjustedFeed < feed)) out.append(" F").append(decimal.format(adjustedFeed))
            out.newLine()
        }
        if (adjustedFeed < feed) out.appendLine("G1 F" + decimal.format(feed))
        out.appendLine(";DUCKY_NONPLANAR_END")
        return true
    }
}
