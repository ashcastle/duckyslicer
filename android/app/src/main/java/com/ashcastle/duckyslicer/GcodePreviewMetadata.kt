package com.ashcastle.duckyslicer

import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import kotlin.math.roundToInt

internal data class GcodePreviewMetadata(
    val summary: PreviewSummary,
    val filamentColors: List<Int>,
    val toolGrams: List<Float> = emptyList(),
    val toolMeters: List<Float> = emptyList(),
    val estimatedSeconds: Double? = null,
    val firstLayerSeconds: Double? = null,
)

internal fun readGcodePreviewMetadata(file: File): GcodePreviewMetadata {
    require(file.isFile) { "G-code document is unavailable" }
    RandomAccessFile(file, "r").use { input ->
        val length = input.length()
        val headBytes = minOf(length, METADATA_HEAD_BYTES.toLong()).toInt()
        val head = ByteArray(headBytes)
        input.readFully(head)
        val tailStart = (length - METADATA_TAIL_BYTES).coerceAtLeast(headBytes.toLong())
        val tail = if (tailStart < length) {
            input.seek(tailStart)
            ByteArray((length - tailStart).toInt()).also(input::readFully)
        } else {
            ByteArray(0)
        }
        return parseGcodePreviewMetadata(
            buildString(head.size + tail.size + 1) {
                val start = String(head, StandardCharsets.UTF_8)
                val end = String(tail, StandardCharsets.UTF_8)
                if (tailStart == headBytes.toLong()) {
                    append(start)
                    append(end)
                } else {
                    // Avoid interpreting a statistic truncated at the sample boundary.
                    append(start.substringBeforeLast('\n', ""))
                    append('\n')
                    append(end.substringAfter('\n', ""))
                }
            },
        )
    }
}

internal fun readGcodePreviewSummary(file: File): PreviewSummary {
    return readGcodePreviewMetadata(file).summary
}

internal fun parseGcodePreviewMetadata(metadata: String): GcodePreviewMetadata {
    var normalTime: Double? = null
    var commonTime: Double? = null
    var firstTime: Double? = null
    var totalGrams: Double? = null
    var grams: List<Double>? = null
    var lengths: List<Double>? = null
    var colors: List<Int>? = null
    var extruderColors: List<Int>? = null
    val matterLengths = sortedMapOf<Int, Double>()
    // One pass through bounded comments. Do not scan thumbnail bodies or parse
    // commands, and never infer grams from a length without a density/diameter.
    for (raw in metadata.lineSequence()) {
        if (raw.length !in 4..4096) continue
        val line = raw.trim()
        if (line.firstOrNull() != ';' || ('=' !in line && ':' !in line)) continue
        val comment = line.drop(1).trimStart()
        val split = comment.indexOfAny(charArrayOf('=', ':'))
        if (split <= 0 || split > 90) continue
        val field = comment.substring(0, split).trimEnd().lowercase()
        val value = comment.substring(split + 1).trim()
        when (field) {
            "estimated printing time (normal mode)", "estimated printing time", "total estimated time" ->
                parseDurationSeconds(value)?.let { normalTime = it }
            "model printing time" -> {
                // Bambu reports the model and the total (including preparation)
                // on one line. The total is the useful estimate for a user.
                val total = value.substringAfter(';', "").trim().split(':', limit = 2)
                if (total.size == 2 && total[0].trim().equals("total estimated time", true)) {
                    parseDurationSeconds(total[1].trim())?.let { normalTime = it }
                }
            }
            "estimated first layer printing time (normal mode)", "estimated first layer printing time" ->
                parseDurationSeconds(value)?.let { firstTime = it }
            "time", "total print time (s)" -> value.statistic()?.let { commonTime = it }
            "total filament used [g]" -> value.statistic()?.let { totalGrams = it }
            "total filament weight [g]", "filament used [g]" -> value.statistics()?.let { grams = it }
            "total filament length [mm]", "filament used [mm]" ->
                value.statistics()?.let { mm -> lengths = mm.map { it / 1_000.0 } }
            "filament used" -> if (comment[split] == ':') {
                value.statistics(suffix = "m")?.let { lengths = it }
            }
            "filament_colour", "filament_color" -> value.colors()?.let { colors = it }
            "extruder_colour", "extruder_color" -> value.colors()?.let { extruderColors = it }
            else -> if (field.startsWith("filament used extruder ")) {
                val index = MATTER_EXTRUDER.matchEntire(field)?.groupValues?.get(1)?.toIntOrNull()
                if (index != null && index in 1..MAX_FILAMENT_SLOTS) {
                    value.statistic()?.let { matterLengths[index] = it / 1_000.0 }
                }
            }
        }
    }
    val seconds = normalTime ?: commonTime
    val meters = lengths ?: matterLengths.takeIf {
        it.isNotEmpty() && it.lastKey() == it.size
    }?.values?.toList()
    return GcodePreviewMetadata(
        summary = PreviewSummary(
            duration = seconds?.let(::previewDuration),
            filamentGrams = (totalGrams ?: grams?.sum())?.toFloat(),
            filamentMeters = meters?.sum()?.toFloat(),
        ),
        filamentColors = colors ?: extruderColors.orEmpty(),
        toolGrams = grams.orEmpty().map(Double::toFloat),
        toolMeters = meters.orEmpty().map(Double::toFloat),
        estimatedSeconds = seconds,
        firstLayerSeconds = firstTime?.takeIf { seconds == null || it <= seconds },
    )
}

internal fun parseGcodePreviewSummary(metadata: String): PreviewSummary =
    parseGcodePreviewMetadata(metadata).summary

private fun String.statistic(): Double? =
    takeIf { length in 1..32 && first() in '0'..'9' }?.toDoubleOrNull()?.validStatistic()

private fun String.statistics(suffix: String = ""): List<Double>? {
    if (count { it == ',' } >= GcodeLayerPreview.MAX_TOOL_COUNT) return null
    return split(',').map { token ->
        val item = token.trim()
        if (!item.endsWith(suffix, ignoreCase = true)) return null
        item.dropLast(suffix.length).trimEnd().statistic() ?: return null
    }
}

private fun String.colors(): List<Int>? {
    val values = split(';')
    if (values.size !in 1..MAX_FILAMENT_SLOTS) return null
    return values.map { parseFilamentColor(it.trim()) ?: return null }
}

private fun parseDurationSeconds(value: String): Double? {
    var total = 0.0
    if (value.length !in 2..80) return null
    var end = 0
    val units = mutableSetOf<String>()
    DURATION_TOKEN.findAll(value.lowercase()).forEach { token ->
        if (value.substring(end, token.range.first).isNotBlank() || !units.add(token.groupValues[2])) return null
        val amount = token.groupValues[1].toDoubleOrNull()?.validStatistic() ?: return null
        total += amount * when (token.groupValues[2]) {
            "d" -> 86_400.0
            "h" -> 3_600.0
            "m" -> 60.0
            else -> 1.0
        }
        end = token.range.last + 1
    }
    return total.validStatistic()?.takeIf { end > 0 && value.substring(end).isBlank() }
}

private fun previewDuration(seconds: Double): PreviewDuration {
    val roundedMinutes = (seconds / 60.0).roundToInt().coerceAtLeast(1)
    return PreviewDuration(
        hours = roundedMinutes / 60,
        minutes = roundedMinutes % 60,
        underOneMinute = seconds < 60.0,
    )
}

private fun Double.validStatistic(): Double? = takeIf { it in 0.0..1.0e10 }

private val MATTER_EXTRUDER = Regex("filament used extruder ([0-9]{1,2}) \\(mm\\)")
private val DURATION_TOKEN = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*([dhms])")
private const val METADATA_HEAD_BYTES = 128 * 1_024
private const val METADATA_TAIL_BYTES = 512 * 1_024
