package com.ashcastle.duckyslicer

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale

/** Keeps catalog normalization outside the per-keystroke filtering path. */
internal class ProfileSearchIndex<T>(
    private val entries: List<T>,
    searchTerms: (T) -> List<String>,
) {
    private val indexed = entries.map { entry ->
        entry to normalizedProfileText(catalogQuery(searchTerms(entry).joinToString(" ")))
    }

    fun matching(query: String): List<T> {
        if (query.isBlank()) return entries
        val terms = ProfileSearchTerms(catalogQuery(query))
        return indexed.mapNotNull { (entry, fields) -> entry.takeIf { terms.containsAll(fields) } }
    }
}

private val printerBrandNames = mapOf(
    "스냅메이커" to "snapmaker", "밤부랩" to "bambu", "뱀부랩" to "bambu",
    "뱀부" to "bambu", "밤부" to "bambu", "프루사" to "prusa", "엔더" to "ender",
    "크리얼리티" to "creality", "보론" to "voron", "애니큐빅" to "anycubic", "엘레구" to "elegoo",
)

private fun catalogQuery(query: String): String {
    if (query.none { it in '가'..'힣' }) return query
    var value = query
    printerBrandNames.forEach { (name, brand) -> value = value.replace(name, brand) }
    return value
}

// Building a translated catalog is work for the worker pool, particularly on entry-level phones.
@Composable
internal fun <T> rememberCatalogSearch(
    entries: List<T>,
    searchTerms: (T) -> List<String>,
): State<ProfileSearchIndex<T>?> {
    val state = remember(entries, searchTerms) { mutableStateOf<ProfileSearchIndex<T>?>(null) }
    LaunchedEffect(state) {
        state.value = withContext(Dispatchers.Default) { ProfileSearchIndex(entries, searchTerms) }
    }
    return state
}

@Composable
internal fun rememberSettingSearch(query: String): ProfileSettingSearch? {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val index = remember(context, configuration) { mutableStateOf<ProfileSettingIndex?>(null) }
    LaunchedEffect(index) {
        index.value = withContext(Dispatchers.Default) { ProfileSettingIndex(context) }
    }
    if (query.isBlank()) return null
    return remember(index.value, query) {
        index.value?.matching(query) ?: ProfileSettingSearch(emptySet(), emptySet(), ProfileSearchTerms(query))
    }
}

private val separators = Regex("""[\s_\-‐‑–/·]+""")
private val decimalComma = Regex("""(?<=\d),(?=\d)""")
private val millimeters = Regex("""(?<=\d)\s*mm\b""")
private val wordBoundary = Regex("""(?<=[a-z])(?=[A-Z])""")

private fun normalizedProfileText(text: String): String {
    val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    return normalized.replace('×', 'x').replace(decimalComma, ".").replace(millimeters, "")
        .replace(separators, " ").trim()
}

internal class ProfileSearchTerms(query: String) {
    private val terms = normalizedProfileText(query)
        .split(' ')
        .filter(String::isNotEmpty)
        .distinct()

    fun containsAll(normalized: String): Boolean =
        terms.isNotEmpty() && terms.all { term -> term in normalized }

    fun matches(text: String): Boolean = containsAll(normalizedProfileText(text))
}

internal val LocalSettingSearch = compositionLocalOf<ProfileSettingSearch?> { null }

/** One small, per-editor index covers translated labels, English names and saved profile keys. */
internal class ProfileSettingIndex(context: Context) {
    private val fields: Map<String, String>
    private val related = mutableMapOf<String, MutableSet<String>>()

    init {
        val english = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) },
        )
        val index = mutableMapOf<String, StringBuilder>()
        profileFieldLabels.forEach { (key, id) ->
            val label = context.getString(id)
            val line = index.getOrPut(label) {
                StringBuilder(label).append(' ').append(english.getString(id))
                    .append(' ').append(synonyms[id].orEmpty())
            }
            line.append(' ').append(key).append(' ').append(key.replace(wordBoundary, " "))
            for (parent in enablingControls(key)) {
                val control = context.getString(parent)
                if (control != label) related.getOrPut(label) { mutableSetOf() }.add(control)
            }
        }
        SILENT_MOTION_LIMIT_CONTROLS.forEach { control ->
            val label = context.getString(R.string.silent_setting_label, context.getString(control.labelResource))
            val englishLabel = english.getString(R.string.silent_setting_label, english.getString(control.labelResource))
            index[label] = StringBuilder(label).append(' ').append(englishLabel).append(" quiet mode 저소음")
            related[label] = mutableSetOf(context.getString(R.string.silent_mode))
        }
        fields = index.mapValues { (_, value) ->
            val text = normalizedProfileText(value.toString())
            text + " " + text.replace(" ", "")
        }
    }

    fun matching(query: String): ProfileSettingSearch {
        val terms = ProfileSearchTerms(query)
        val hits = mutableSetOf<String>()
        fields.forEach { (label, words) ->
            if (terms.containsAll(words)) {
                hits.add(label)
                related[label]?.let { hits.addAll(it) }
            }
        }
        return ProfileSettingSearch(hits, fields.keys, terms, related)
    }
}

internal class ProfileSettingSearch(
    private val hits: Set<String>,
    private val indexed: Set<String>,
    private val terms: ProfileSearchTerms,
    private val related: Map<String, Set<String>> = emptyMap(),
    private val focused: String? = null,
) {
    val hasSeveral get() = hits.size > 1
    fun includes(label: String) = label in hits
    fun focus(label: String?) = if (label.isNullOrBlank() || (indexed.isNotEmpty() && label !in hits)) this
        else ProfileSettingSearch(hits, indexed, terms, related, label)

    fun matches(label: String): Boolean {
        if (focused != null) return label == focused || label in related[focused].orEmpty()
        return label in hits || (label !in indexed && terms.matches(label))
    }
}

internal fun primarySettingLabels(kind: ProfileSettingsKind?): List<Int> = when (kind) {
    ProfileSettingsKind.SLICING -> listOf(
        R.string.infill, R.string.sparse_infill_pattern, R.string.walls, R.string.layer_height,
        R.string.first_layer_height, R.string.top_shell_layers, R.string.bottom_shell_layers,
        R.string.enable_supports, R.string.support_type, R.string.support_style, R.string.support_threshold_angle,
        R.string.support_top_z_distance, R.string.support_bottom_z_distance,
        R.string.brim_type, R.string.brim_width, R.string.raft_layers, R.string.skirt_loops,
        R.string.print_speed, R.string.outer_wall_speed, R.string.inner_wall_speed,
        R.string.first_layer_speed, R.string.travel_speed, R.string.seam_position, R.string.ironing,
        R.string.spiral_vase, R.string.elephant_foot_compensation,
    )
    ProfileSettingsKind.FILAMENT -> listOf(
        R.string.nozzle_temperature, R.string.bed_temperature, R.string.first_layer_nozzle_temperature,
        R.string.first_layer_bed_temperature, R.string.flow_ratio, R.string.max_volumetric_speed,
        R.string.pressure_advance, R.string.filament_diameter, R.string.maximum_fan_speed,
        R.string.retraction_length, R.string.retraction_speed,
    )
    ProfileSettingsKind.PRINTER -> listOf(
        R.string.nozzle_diameter, R.string.bed_width, R.string.bed_depth, R.string.build_height,
        R.string.printer_firmware, R.string.multi_extruder_enabled, R.string.retraction_length,
        R.string.retraction_speed, R.string.z_hop_height, R.string.silent_mode,
    )
    null -> emptyList()
}

/** Include switches and modes that make a matched parameter effective. Never change them implicitly. */
private fun enablingControls(key: String): List<Int> = when {
    key == "slowDownLayerTime" || key == "slowDownMinSpeed" -> listOf(R.string.slow_down_for_cooling)
    key == "detectThinWalls" -> listOf(R.string.wall_generator)
    key == "retractLength" || key == "retractSpeed" -> listOf(R.string.use_printer_retraction_defaults)
    key == "elephantFootCompensationLayers" -> listOf(R.string.elephant_foot_compensation)
    key == "scarfAngleThreshold" -> listOf(R.string.scarf_joint_seam, R.string.conditional_scarf_joint)
    key == "fillMultiline" -> listOf(R.string.sparse_infill_pattern)
    key == "arcFitting" -> listOf(R.string.extrusion_rate_smoothing)
    key == "singleLoopDraftShield" -> listOf(R.string.skirt_loops)
    key == "primeTowerInterfaceCooldown" -> listOf(R.string.prime_tower_interface_features)
    key == "flushMultiplier" -> listOf(R.string.custom_purge_multiplier)
    key == "segmentedRegionMaxWidth" -> listOf(R.string.interlocking_beam)
    key == "segmentedRegionInterlockingDepth" ->
        listOf(R.string.interlocking_beam, R.string.segmented_region_max_width)
    key.startsWith("brimEar") -> listOf(R.string.brim_type, R.string.brim_width)
    key.startsWith("treeSupport") -> listOf(R.string.enable_supports, R.string.support_type, R.string.support_style)
    key.startsWith("supportIroning") -> listOf(R.string.enable_supports, R.string.support_ironing)
    key.startsWith("support") -> listOf(R.string.enable_supports)
    key.startsWith("wipeTower") -> listOf(R.string.enable_prime_tower)
    key.startsWith("brim") -> listOf(R.string.brim_type)
    key.startsWith("skirt") -> listOf(R.string.skirt_loops)
    key.startsWith("raft") -> listOf(R.string.raft_layers)
    key.startsWith("spiral") -> listOf(R.string.spiral_vase)
    key.startsWith("fuzzySkin") -> listOf(R.string.fuzzy_skin_type)
    key.startsWith("scarf") -> listOf(R.string.scarf_joint_seam)
    key.startsWith("ironing") -> listOf(R.string.ironing)
    key.startsWith("overhangSpeed") -> listOf(R.string.overhang_speed)
    key.startsWith("wallTransition") || key == "wallDistributionCount" ||
        key == "minimumFeatureSize" || key.contains("minimumWall", ignoreCase = true) -> listOf(R.string.wall_generator)
    key.startsWith("adaptivePressureAdvance") -> listOf(R.string.pressure_advance, R.string.adaptive_pressure_advance)
    key == "pressureAdvance" -> listOf(R.string.pressure_advance)
    key.startsWith("silent") -> listOf(R.string.silent_mode)
    key.endsWith("PlateTemp") -> listOf(
        R.string.build_plate,
        if (key.startsWith("firstLayer")) R.string.first_layer_bed_temperature else R.string.bed_temperature,
    )
    else -> emptyList()
}

// Common desktop names and everyday Korean terminology. No commands are interpreted from a query.
private val synonyms = mapOf(
    R.string.layer_height to "layer thickness resolution 층높이 층두께 적층 두께",
    R.string.first_layer_height to "initial layer height 첫층 높이 첫층두께",
    R.string.walls to "wall loops shell count perimeter 외벽 개수 벽수 벽두께 둘레",
    R.string.infill to "sparse infill density infill percentage 채움률 채우기 내부 밀도 충전율",
    R.string.sparse_infill_pattern to "infill pattern gyroid grid cubic lightning 격자 자이로이드 채움 패턴",
    R.string.top_shell_layers to "top solid layers 상단 상면 윗면 두께",
    R.string.bottom_shell_layers to "bottom solid layers 하단 바닥 두께",
    R.string.outer_wall_speed to "external perimeter speed 외벽 속도",
    R.string.inner_wall_speed to "internal perimeter speed 내벽 속도",
    R.string.print_speed to "feedrate 프린트 속도 출력속도",
    R.string.first_layer_speed to "initial layer speed 첫층 속도",
    R.string.enable_supports to "support enable generate tree organic 지지대 받침 나무 트리",
    R.string.support_type to "normal tree organic automatic manual 지지대 나무 트리 자동 수동",
    R.string.support_style to "organic snug grid tree 지지대 유기적 트리",
    R.string.support_top_z_distance to "support top gap contact air gap 지지대 상단 간격",
    R.string.support_bottom_z_distance to "support bottom gap 지지대 하단 간격",
    R.string.brim_type to "adhesion warp brim ears raft bed 접착 들뜸 귀",
    R.string.brim_width to "adhesion warp bed 접착 들뜸 폭",
    R.string.spiral_vase to "spiralize vase mode 꽃병 화병 나선",
    R.string.ironing to "smooth top 다림질 아이러닝 상면",
    R.string.wall_generator to "arachne classic 아라크네",
    R.string.elephant_foot_compensation to "first layer expansion 코끼리발 첫층 퍼짐",
    R.string.seam_position to "z seam aligned random 재봉선 심 위치 이음매",
    R.string.pressure_advance to "linear advance klipper 압력보정 압출보정",
    R.string.flow_ratio to "flow multiplier extrusion ratio 압출량 유량 배율",
    R.string.max_volumetric_speed to "max flow mvs mm3 체적유량 최대유량",
    R.string.nozzle_temperature to "hotend temp hot end printing temperature 핫엔드 노즐온도",
    R.string.first_layer_nozzle_temperature to "first layer hotend temp 첫층 노즐온도",
    R.string.bed_temperature to "build plate temp heatbed 히트베드 바닥온도",
    R.string.first_layer_bed_temperature to "first layer build plate temp 첫층 베드온도",
    R.string.retraction_length to "retract distance stringing 리트랙션 후퇴 거리 거미줄",
    R.string.retraction_speed to "retract speed stringing 후퇴 속도 거미줄",
    R.string.z_hop_height to "z lift zhop 노즐 들기 이동 높이",
    R.string.bed_width to "x size build volume 가로 크기",
    R.string.bed_depth to "y size build volume 세로 크기",
    R.string.build_height to "z size build volume 출력 높이",
    R.string.printer_firmware to "marlin klipper reprap gcode flavor 클리퍼 펌웨어",
    R.string.multi_extruder_enabled to "extruder count tool head 다색 압출기 수 툴헤드",
    R.string.enable_prime_tower to "purge tower wipe tower 플러시 퍼지 와이프",
    R.string.machine_start_gcode to "start_gcode machine start gcode 시작 코드",
    R.string.machine_end_gcode to "end_gcode machine end gcode 종료 코드",
)
