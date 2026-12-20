package com.ashcastle.duckyslicer

import androidx.annotation.StringRes
import java.text.Normalizer
import java.util.Locale
import kotlin.math.round

internal const val ADVISOR_QUERY_LIMIT = 180

/** Keep in the exact token order recorded in the GGUF. OTHER is an abstention. */
internal enum class AdvisorIssue(
    val token: String,
    @param:StringRes val title: Int,
    @param:StringRes val check: Int,
    @param:StringRes val clue: Int = 0,
) {
    BED("bed", R.string.advisor_bed, R.string.advisor_check_bed, R.string.advisor_hint_bed),
    STRING("string", R.string.advisor_string, R.string.advisor_check_string, R.string.advisor_hint_string),
    FOOT("foot", R.string.advisor_foot, R.string.advisor_check_foot, R.string.advisor_hint_foot),
    WEAK("weak", R.string.advisor_weak, R.string.advisor_check_weak, R.string.advisor_hint_weak),
    GHOST("ghost", R.string.advisor_ghost, R.string.advisor_check_ghost, R.string.advisor_hint_ghost),
    OVER("over", R.string.advisor_over, R.string.advisor_check_over, R.string.advisor_hint_over),
    BRIDGE("bridge", R.string.advisor_bridge, R.string.advisor_check_bridge, R.string.advisor_hint_bridge),
    TOP("top", R.string.advisor_top, R.string.advisor_check_top, R.string.advisor_hint_top),
    SUPPORT("support", R.string.advisor_support, R.string.advisor_check_support, R.string.advisor_hint_support),
    STEP("step", R.string.advisor_step, R.string.advisor_check_step, R.string.advisor_hint_step),
    TIME("time", R.string.advisor_time, R.string.advisor_check_time, R.string.advisor_hint_time),
    MATERIAL("material", R.string.advisor_material, R.string.advisor_check_material, R.string.advisor_hint_material),
    FLOW("flow", R.string.advisor_flow, R.string.advisor_check_flow, R.string.advisor_hint_flow),
    SHIFT("shift", R.string.advisor_shift, R.string.advisor_check_shift, R.string.advisor_hint_shift),
    OTHER("other", R.string.advisor_other, R.string.advisor_check_other),
    EXTRA("extra", R.string.advisor_extra, R.string.advisor_check_extra, R.string.advisor_hint_extra),
    JOIN("join", R.string.advisor_join, R.string.advisor_check_join, R.string.advisor_hint_join),
    SCRATCH("scratch", R.string.advisor_scratch, R.string.advisor_check_scratch, R.string.advisor_hint_scratch),
    SIZE("size", R.string.advisor_size, R.string.advisor_check_size, R.string.advisor_hint_size),
    THIN("thin", R.string.advisor_thin, R.string.advisor_check_thin, R.string.advisor_hint_thin),
    BLOB("blob", R.string.advisor_blob, R.string.advisor_check_blob, R.string.advisor_hint_blob),
    CURL("curl", R.string.advisor_curl, R.string.advisor_check_curl, R.string.advisor_hint_curl),
    HEAT("heat", R.string.advisor_heat, R.string.advisor_check_heat, R.string.advisor_hint_heat),
    FLOOR("floor", R.string.advisor_floor, R.string.advisor_check_floor, R.string.advisor_hint_floor),
}

internal fun normalizeAdvisorQuery(value: String): String =
    // Preserve Korean chat characters such as ㅋㅋ and ㅠㅠ as in the training inputs.
    Normalizer.normalize(value, Normalizer.Form.NFC)
        .replace(Regex("""[\p{C}\s<>|{}]+"""), " ").trim().take(ADVISOR_QUERY_LIMIT)

private fun advisorCompact(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

internal fun advisorHazard(value: String): Boolean {
    val compact = advisorCompact(value)
    return listOf("연기", "타는냄새", "탄냄새", "탄내", "불이났", "불이붙", "불났", "불꽃", "발화", "합선", "감전", "스파크",
        "열폭주", "온도폭주", "온도센서오류", "과열오류", "가열실패", "히터오류", "히터고장", "안전장치해제", "온도제한해제",
        "thermalrunaway", "thermistorerror", "heaterfault", "heaternotheating", "heatingfailed", "smoke", "burningsmell",
        "smellslikeburning", "burntsmell", "electricalshort", "catchingfire", "caughtfire", "sparking").any(compact::contains)
}

/** Explicit stop cases pre-empt classification. Do not infer a corrective offset or temperature. */
@StringRes
internal fun advisorWarning(value: String): Int {
    if (advisorHazard(value)) return R.string.advisor_hazard
    val compact = advisorCompact(value)
    fun has(vararg parts: String) = parts.any(compact::contains)
    if (has("스파게티", "허공에국수", "spaghetti", "blobofdeath", "extruderblob") ||
        (has("핫엔드", "히터블록", "프린터헤드", "노즐", "hotend", "heaterblock") &&
            has("뒤덮", "덮였", "감싸", "파묻", "덩어리로", "큰덩어리", "encased", "coveredinplastic"))) {
        return R.string.advisor_jam
    }
    if (has("베드", "배드", "플레이트", "빌드판", "출력판", "출력물통째", "바닥판", "bed", "plate", "sheet") &&
        !has("서포", "지지대", "받침", "support") &&
        has("안떨어", "안떼", "떼기힘", "안떼어", "못떼", "분리가안", "떼기어려", "안떼지", "착붙어서안",
            "떨어지지않", "뗄수가없", "stuckto", "stuckon", "wontcomeoff", "cantremove", "cantgetitoff")) {
        return R.string.advisor_stuck
    }
    return 0
}

internal data class AdvisorRanking(
    val first: AdvisorIssue,
    val second: AdvisorIssue?,
    val needsConfirmation: Boolean,
)

internal fun rankAdvisorScores(scores: FloatArray): AdvisorRanking? {
    if (scores.size != AdvisorIssue.entries.size || scores.any { !it.isFinite() }) return null
    val ordered = AdvisorIssue.entries.sortedByDescending { scores[it.ordinal] }
    val first = ordered[0]
    val second = ordered[1]
    val gap = scores[first.ordinal] - scores[second.ordinal]
    // Margin after the optional Korean correction, selected on development cases.
    // An ambiguous result always asks the user to choose. The gap is not a probability.
    val uncertain = gap < 2.5f || first == AdvisorIssue.OTHER
    return AdvisorRanking(first, second.takeIf { gap < 3.5f && it != AdvisorIssue.OTHER }, uncertain)
}

/** These are visible, mutually exclusive experiments. No generated settings, scripts or temperatures. */
internal class AdvisorExperiment(
    @param:StringRes val label: Int,
    @param:StringRes val reason: Int,
    val before: Float,
    val recommended: Float,
    val limits: ClosedFloatingPointRange<Float>,
    val unit: String = "",
    val scale: Float = 1f,
    val integer: Boolean = false,
    val switch: Boolean = false,
    val seamFrom: String? = null,
    val update: (Float) -> SliceOptions,
) {
    fun candidate(value: Float): SliceOptions? {
        if (!value.isFinite() || value !in limits || value == before) return null
        if (integer && value != round(value)) return null
        return update(value)
    }
}

private fun Float.advisorRounded(): Float = round(this * 100f) / 100f

internal fun SliceOptions.advisorExperiments(
    issue: AdvisorIssue,
    variableHeight: Boolean = false,
): List<AdvisorExperiment> {
    val base = this
    val list = mutableListOf<AdvisorExperiment>()
    fun number(
        label: Int, reason: Int, from: Float, target: Float,
        lower: Float, upper: Float, unit: String = "mm", scale: Float = 1f, whole: Boolean = false,
        update: (Float) -> SliceOptions,
    ) {
        if (!from.isFinite() || !target.isFinite() || !lower.isFinite() || !upper.isFinite() || lower > upper) return
        val to = target.advisorRounded().coerceIn(lower, upper)
        if (to == from || (to - from) * (target - from) <= 0f || whole && to != round(to)) return
        list += AdvisorExperiment(label, reason, from, to, lower..upper, unit, scale, whole, update = update)
    }
    fun enable(label: Int, reason: Int, updated: SliceOptions) {
        if (updated != base) list += AdvisorExperiment(
            label, reason, 0f, 1f, 1f..1f, switch = true, update = { updated },
        )
    }
    fun reduceSpeed(label: Int, reason: Int, from: Float, target: Float, minimum: Float, update: (Float) -> SliceOptions) {
        if (from >= minimum + 1f) {
            number(label, reason, from, round(target), maxOf(minimum, round(from * .5f)),
                from - 1f, "mm/s", update = update)
        }
    }
    fun slowFirst() = reduceSpeed(
        R.string.first_layer_speed, R.string.advisor_slower_first, firstLayerSpeed, firstLayerSpeed * .7f, 15f,
    ) { copy(firstLayerSpeed = it) }
    fun brim() {
        if (brimType !in setOf("no_brim", "outer_only", "outer_and_inner")) return
        val old = if (brimType == "no_brim") 0f else brimWidth
        if (old >= 10f) return
        number(R.string.brim_width,
            if (brimType == "no_brim") R.string.advisor_new_brim else R.string.advisor_more_brim,
            old, if (old == 0f) 4f else old + 2f, maxOf(1f, old + .1f), 10f,
        ) { copy(brimWidth = it, brimType = if (brimType == "no_brim") "outer_only" else brimType) }
    }
    if (nozzleDiameter !in .1f..2f || profileLayerRange.isEmpty() || layerHeight !in profileLayerRange ||
        firstLayerHeight !in profileFirstLayerRange) return emptyList()
    // Spiral paths have no separate layer starts, infill or supporting roof.
    if (spiralMode && issue !in setOf(AdvisorIssue.BED, AdvisorIssue.CURL, AdvisorIssue.GHOST, AdvisorIssue.FOOT)) {
        return emptyList()
    }
    val single = resolvedFilamentSlots().size == 1
    when (issue) {
        AdvisorIssue.BED -> { slowFirst(); brim() }
        AdvisorIssue.CURL -> { brim(); slowFirst() }
        AdvisorIssue.STRING, AdvisorIssue.SCRATCH -> enable(
            R.string.avoid_crossing_walls, R.string.advisor_route, copy(reduceCrossingWall = true),
        )
        AdvisorIssue.FOOT -> if (elephantFootCompensationLayers > 0) {
            val old = elephantFootCompensation
            number(R.string.elephant_foot_compensation, R.string.advisor_foot_inset, old,
                old + minOf(.05f, nozzleDiameter * .125f), old + .01f, minOf(.3f, nozzleDiameter * .5f),
            ) { copy(elephantFootCompensation = it) }
        }
        AdvisorIssue.WEAK -> {
            if (perimeters in 1..5) number(R.string.walls, R.string.advisor_add_wall, perimeters.toFloat(),
                perimeters + 1f, perimeters + 1f, 6f, "", whole = true) { copy(perimeters = it.toInt()) }
            if (fillDensity in .01f.. .34f) number(R.string.infill, R.string.advisor_add_fill, fillDensity,
                fillDensity + .05f, fillDensity + .01f, .4f, "%", scale = 100f) { copy(fillDensity = it) }
        }
        AdvisorIssue.GHOST -> reduceSpeed(R.string.print_speed, R.string.advisor_outer,
            printSpeed, printSpeed * .8f, 20f) { copy(printSpeed = it) }
        AdvisorIssue.OVER -> {
            if (!overhangSpeedEnabled) {
                enable(R.string.overhang_speed, R.string.advisor_over_enable, copy(overhangSpeedEnabled = true))
            } else if (overhangSpeed3Percent) {
                if (overhangSpeed3 > 20f) number(R.string.overhang_speed_3, R.string.advisor_steep,
                    overhangSpeed3, round(overhangSpeed3 * .8f), 20f, overhangSpeed3 - 1f, "%") {
                    copy(overhangSpeed3 = it)
                }
            } else {
                reduceSpeed(R.string.overhang_speed_3, R.string.advisor_steep, overhangSpeed3,
                    overhangSpeed3 * .8f, 10f) { copy(overhangSpeed3 = it) }
            }
            if (!supportEnabled && supportType.endsWith("(auto)")) {
                enable(R.string.enable_supports, R.string.advisor_auto_support, copy(supportEnabled = true))
            }
        }
        AdvisorIssue.BRIDGE -> reduceSpeed(R.string.bridge_speed, R.string.advisor_bridge_slow,
            bridgeSpeed, bridgeSpeed * .8f, 15f) { copy(bridgeSpeed = it) }
        AdvisorIssue.TOP -> {
            val layers = topSolidLayers.toFloat()
            if (layers in 1f..8f && topShellThickness <= layers * layerHeight) {
                number(R.string.top_shell_layers, R.string.advisor_add_roof, layers, layers + 1f,
                    layers + 1f, 9f, "", whole = true) { copy(topSolidLayers = it.toInt()) }
            }
            if (layers > 0) reduceSpeed(R.string.top_surface_speed, R.string.advisor_slow_roof,
                topSurfaceSpeed, topSurfaceSpeed * .8f, 15f) { copy(topSurfaceSpeed = it) }
        }
        AdvisorIssue.SUPPORT -> if (supportEnabled && single && supportTopZDistance > 0f) {
            val old = supportTopZDistance
            number(R.string.support_top_z_distance, R.string.advisor_gap, old, old + .05f,
                old + .01f, minOf(.4f, layerHeight * 1.5f, nozzleDiameter)) { copy(supportTopZDistance = it) }
        }
        AdvisorIssue.STEP -> if (!variableHeight) {
            number(R.string.layer_height, R.string.advisor_finer, layerHeight, layerHeight * .8f,
                maxOf(profileLayerRange.start, nozzleDiameter * .2f), layerHeight - .01f) { copy(layerHeight = it) }
        }
        AdvisorIssue.TIME -> if (!variableHeight) {
            number(R.string.layer_height, R.string.advisor_taller, layerHeight, layerHeight * 1.2f,
                layerHeight + .01f, minOf(profileLayerRange.endInclusive, nozzleDiameter * .75f)) { copy(layerHeight = it) }
        }
        AdvisorIssue.MATERIAL -> if (fillDensity in .11f.. .99f) {
            number(R.string.infill, R.string.advisor_less_fill, fillDensity, fillDensity - .05f,
                maxOf(.08f, fillDensity - .15f), fillDensity - .01f, "%", scale = 100f) { copy(fillDensity = it) }
        }
        AdvisorIssue.JOIN -> if (seamPosition in setOf("nearest", "aligned", "random")) {
            list += AdvisorExperiment(R.string.seam_position, R.string.advisor_rear, 0f, 1f, 1f..1f,
                seamFrom = seamPosition, update = { copy(seamPosition = "back") })
        }
        AdvisorIssue.THIN -> when (wallGenerator) {
            "classic" -> enable(R.string.detect_thin_walls, R.string.advisor_thin_on, copy(detectThinWalls = true))
            "arachne" -> if (minimumFeatureSize >= 15f && minimumFeatureSize <= 100f) {
                number(R.string.minimum_feature_size, R.string.advisor_feature, minimumFeatureSize,
                    minimumFeatureSize - 5f, maxOf(10f, minimumFeatureSize - 15f), minimumFeatureSize - 1f, "%") {
                    copy(minimumFeatureSize = it)
                }
            }
        }
        AdvisorIssue.HEAT -> if (single && filamentProfile.slowDownForLayerCooling && slowDownLayerTime > 0f) {
            number(R.string.slow_down_layer_time, R.string.advisor_cool, slowDownLayerTime,
                slowDownLayerTime + 2f, slowDownLayerTime + .5f, 20f, "s") { copy(slowDownLayerTime = it) }
        }
        AdvisorIssue.FLOOR -> if (supportEnabled && single) {
            val layers = supportInterfaceTopLayers.toFloat()
            if (layers in 0f..4f) number(R.string.support_top_interface_layers, R.string.advisor_interface,
                layers, maxOf(2f, layers + 1f), layers + 1f, 5f, "", whole = true) {
                copy(supportInterfaceTopLayers = it.toInt())
            }
            val gap = supportInterfaceSpacing
            if (layers > 0f && gap >= .15f) number(R.string.support_interface_spacing,
                R.string.advisor_interface_gap, gap, gap - .05f, maxOf(.1f, gap - .1f), gap - .01f) {
                copy(supportInterfaceSpacing = it)
            }
        }
        // The amount or even the sign of a correction is unknown without a measurement.
        AdvisorIssue.FLOW, AdvisorIssue.SHIFT, AdvisorIssue.EXTRA,
        AdvisorIssue.SIZE, AdvisorIssue.BLOB, AdvisorIssue.OTHER -> Unit
    }
    return list
}

/** Open an existing profile field even when there is no safe numeric adjustment. */
internal fun SliceOptions.advisorSetting(issue: AdvisorIssue, proposed: Int?): Pair<ProfileSettingsKind, Int> {
    val slicing = ProfileSettingsKind.SLICING
    val filament = ProfileSettingsKind.FILAMENT
    if (proposed != null) return (if (issue == AdvisorIssue.HEAT) filament else slicing) to proposed
    return when (issue) {
        AdvisorIssue.BED -> slicing to R.string.first_layer_speed
        AdvisorIssue.CURL -> slicing to R.string.brim_width
        AdvisorIssue.FOOT -> slicing to R.string.elephant_foot_compensation
        AdvisorIssue.TIME, AdvisorIssue.STEP -> slicing to R.string.layer_height
        AdvisorIssue.WEAK -> slicing to R.string.walls
        AdvisorIssue.MATERIAL -> slicing to R.string.infill
        AdvisorIssue.JOIN -> slicing to R.string.seam_position
        AdvisorIssue.THIN -> slicing to R.string.wall_generator
        AdvisorIssue.SCRATCH -> slicing to R.string.avoid_crossing_walls
        AdvisorIssue.OVER -> slicing to R.string.overhang_speed
        AdvisorIssue.BRIDGE -> slicing to R.string.bridge_speed
        AdvisorIssue.TOP -> slicing to R.string.top_shell_layers
        AdvisorIssue.SIZE -> slicing to R.string.xy_contour_compensation
        AdvisorIssue.SUPPORT, AdvisorIssue.FLOOR -> slicing to when {
            !supportEnabled -> R.string.enable_supports
            issue == AdvisorIssue.SUPPORT -> R.string.support_top_z_distance
            else -> R.string.support_top_interface_layers
        }
        AdvisorIssue.GHOST -> slicing to R.string.print_speed
        AdvisorIssue.SHIFT -> slicing to R.string.travel_speed
        AdvisorIssue.STRING, AdvisorIssue.BLOB -> {
            val owner = if (filamentProfile.retractLength != null) filament else ProfileSettingsKind.PRINTER
            owner to R.string.retraction_length
        }
        AdvisorIssue.EXTRA -> filament to R.string.flow_ratio
        AdvisorIssue.FLOW -> filament to R.string.max_volumetric_speed
        AdvisorIssue.HEAT -> filament to R.string.slow_down_layer_time
        AdvisorIssue.OTHER -> slicing to R.string.layer_height
    }
}
