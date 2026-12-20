package com.ashcastle.duckyslicer

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Small numerical receipt only. Do not keep a discarded G-code file, scene or job alive. */
internal data class PlateEstimate(
    val key: String,
    val seconds: Double,
    val grams: Double,
    val meters: Double,
) {
    constructor(outcome: SliceOutcome) : this(
        outcome.output.absolutePath, outcome.estimatedSeconds.toDouble(),
        outcome.filamentGrams.toDouble(), outcome.filamentMm / 1_000.0,
    )
}

@Composable
internal fun rememberPreviousEstimate(
    draft: String, plateId: String, plateIds: List<String>, results: PlateSliceResults,
): PlateEstimate? {
    val latest = remember(draft) { mutableStateMapOf<String, PlateEstimate>() }
    val previous = remember(draft) { mutableStateMapOf<String, PlateEstimate>() }
    LaunchedEffect(draft, results, plateIds) {
        for (id in latest.keys.toList()) if (id !in plateIds) {
            latest.remove(id)
            previous.remove(id)
        }
        for (item in results.values) {
            val old = latest[item.plateId]
            if (old?.key == item.outcome.output.absolutePath || item.plateId !in plateIds) continue
            if (old != null) previous[item.plateId] = old
            latest[item.plateId] = PlateEstimate(item.outcome)
        }
    }
    return previous[plateId]
}

internal class EstimateInputs {
    val prices = mutableStateMapOf<Int, String>()
    val remaining = mutableStateMapOf<Int, String>()
}

internal data class MaterialUsage(
    val grams: Double?,
    val meters: Double?,
    val slot: Int?,
    val combined: Boolean,
)

/** Some producers omit empty tools. A compacted list is not a slot map. */
internal fun materialUsage(
    grams: Float?,
    meters: Float?,
    meta: GcodePreviewMetadata?,
    slotCount: Int,
    observed: List<Int>,
): List<MaterialUsage> {
    val weights = meta?.toolGrams.orEmpty()
    val lengths = meta?.toolMeters.orEmpty()
    val n = maxOf(weights.size, lengths.size)
    val accurate = (weights.isEmpty() || (weights.size == n &&
        (grams == null || abs(weights.sum() - grams) <= 0.02f * n + 0.01f))) &&
        (lengths.isEmpty() || (lengths.size == n &&
            (meters == null || abs(lengths.sum() - meters) <= 0.001f * n + 0.001f)))
    // Never divide a combined weight between tools or cost it at slot 1's price.
    if (n <= 1 || !accurate || (grams != null && weights.isEmpty())) {
        val slot = when {
            slotCount == 1 && n <= 1 -> 0
            n == 1 && observed.size == 1 && observed.first() in 0 until slotCount -> observed.first()
            else -> null
        }
        return listOf(MaterialUsage(
            grams?.toDouble(), meters?.toDouble(), slot,
            n > 1 || observed.size > 1 || (slotCount > 1 && slot == null),
        ))
    }
    return (0 until n).mapNotNull { index ->
        val weight = weights.getOrNull(index)?.toDouble()
        val length = lengths.getOrNull(index)?.toDouble()
        if ((weight ?: 0.0) <= 0 && (length ?: 0.0) <= 0) null
        else MaterialUsage(weight, length, index.takeIf { n == slotCount }, false)
    }
}

@Composable
internal fun durationLabel(seconds: Double): String {
    val s = seconds.roundToLong().coerceAtLeast(0)
    val mins = (s + 30) / 60
    return when {
        s < 60 -> stringResource(R.string.report_secs, s)
        s < 3600 -> stringResource(R.string.report_mins_secs, s / 60, s % 60)
        else -> stringResource(R.string.report_hours_mins, mins / 60, mins % 60)
    }
}

@Composable
private fun FinishLabel(seconds: Double) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val context = LocalContext.current
    val pattern = stringResource(R.string.report_day_format)
    val locale = LocalConfiguration.current.locales[0]
    val label = remember(context, now, seconds, pattern, locale) {
        val end = Date(now + (seconds * 1000).roundToLong())
        SimpleDateFormat(pattern, locale).format(end) + " " + DateFormat.getTimeFormat(context).format(end)
    }
    AssistNote(stringResource(R.string.report_finish, label), DuckyPalette.accent)
}

private fun NumberFormat.amount(mass: Double?, length: Double?): String =
    listOfNotNull(mass?.let { format(it) + " g" }, length?.let { format(it) + " m" }).joinToString(" · ")

@Composable
private fun ReportDifference(title: String, current: PlateEstimate, other: PlateEstimate, format: NumberFormat) {
    val seconds = current.seconds - other.seconds
    val grams = current.grams - other.grams
    val same = stringResource(R.string.report_unchanged)
    fun sign(v: Double) = if (v > 0) "+" else "−"
    Column(
        Modifier.fillMaxWidth().background(DuckyPalette.raised, RoundedCornerShape(20.dp)).padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        AssistTitle(
            stringResource(R.string.report_time_delta),
            if (abs(seconds) < 0.5) same else sign(seconds) + durationLabel(abs(seconds)),
        )
        AssistTitle(
            stringResource(R.string.report_weight_delta),
            if (abs(grams) < 0.005) same else sign(grams) + format.format(abs(grams)) + " g",
        )
    }
}

private fun String.reportNumber(): Double? = decimalInput()?.takeIf { it in 0f..100_000_000f }?.toDouble()

@Composable
private fun RowScope.ReportInput(label: String, value: String, onValueChange: (String) -> Unit) {
    val invalid = value.isNotBlank() && value.reportNumber() == null
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= 16) onValueChange(it) },
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.weight(1f),
        singleLine = true,
        isError = invalid,
        supportingText = if (invalid) ({ Text(stringResource(R.string.report_bad_number)) }) else null,
        shape = RoundedCornerShape(15.dp),
    )
}

@Composable
private fun MaterialsCost(
    materials: List<MaterialUsage>,
    profiles: List<FilamentProfile>,
    colors: List<Int>,
    inputs: EstimateInputs,
    count: Int,
    format: NumberFormat,
) {
    val positive = materials.filter { (it.grams ?: 0.0) > 0.0 }
    // A length-only export still has useful per-material information.
    if (positive.isEmpty() && materials.none { (it.meters ?: 0.0) > 0.0 }) {
        AssistNote(stringResource(R.string.report_no_mass))
        return
    }
    var total = 0.0
    var known = true
    for ((i, use) in materials.withIndex()) {
        val slot = use.slot
        val profile = slot?.let(profiles::getOrNull)
        val name = when {
            use.combined -> stringResource(R.string.report_combined)
            profile != null -> "T${slot + 1} · ${profile.name}"
            else -> stringResource(R.string.report_per_tool, i + 1)
        }
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (slot != null) Box(Modifier.size(13.dp).background(filamentSlotColor(slot, colors), CircleShape))
            Text(
                name, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(format.amount(use.grams, use.meters), style = MaterialTheme.typography.labelLarge)
        }
        val mass = use.grams
        if (mass == null || mass <= 0.0) {
            if ((use.meters ?: 0.0) > 0.0) known = false
            continue
        }
        if (use.combined) AssistNote(stringResource(R.string.report_uncertain))
        val initial = profile?.costPerKilogram?.takeIf { it > 0f }?.shortMm().orEmpty()
        val price = inputs.prices[i] ?: initial
        val remaining = inputs.remaining[i].orEmpty()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ReportInput(stringResource(R.string.report_rate), price) { inputs.prices[i] = it }
            if (!use.combined) {
                ReportInput(stringResource(R.string.report_available), remaining) { inputs.remaining[i] = it }
            }
        }
        val rate = price.reportNumber()
        if (rate != null) total += rate * mass / 1000.0 else known = false
        if (!use.combined) remaining.reportNumber()?.let {
            val balance = it - mass
            val short = balance < -0.00001
            AssistNote(
                stringResource(
                    if (short) R.string.report_shortage else R.string.report_enough,
                    format.format(abs(balance)),
                ),
                if (short) DuckyPalette.error else DuckyPalette.success,
            )
        }
    }
    if (positive.isEmpty()) {
        AssistNote(stringResource(R.string.report_no_mass))
        return
    }
    if (known) {
        AssistTitle(stringResource(R.string.report_estimate), format.format(total))
        if (count > 1) AssistTitle(stringResource(R.string.report_cost_each), format.format(total / count))
    } else if (positive.size > 1) AssistNote(stringResource(R.string.report_partial))
    AssistNote(stringResource(R.string.report_cost_hint))
}

@Composable
internal fun PrintReportSheet(
    file: File,
    outcome: SliceOutcome?,
    imported: ImportedGcodePreview?,
    preview: GcodeLayerPreview?,
    plateId: String,
    plates: List<ProjectPlate>,
    results: PlateSliceResults,
    previous: PlateEstimate?,
    options: SliceOptions,
    colors: List<Int>,
    inputs: EstimateInputs,
    onSelect: (String) -> Unit,
    onInspect: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val format = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 } }
    var metadata by remember(file) { mutableStateOf(imported?.metadata) }
    var loading by remember(file) { mutableStateOf(metadata == null) }
    LaunchedEffect(file) {
        if (!loading) return@LaunchedEffect
        metadata = withContext(Dispatchers.IO) {
            try { readGcodePreviewMetadata(file) }
            catch (_: IOException) { null }
            catch (_: IllegalArgumentException) { null }
        }
        loading = false
    }
    val profiles = if (imported == null) options.resolvedFilamentSlots() else emptyList()
    val active = plates.firstOrNull { it.id == plateId }
    val current = outcome?.let(::PlateEstimate)
    val seconds = current?.seconds ?: metadata?.estimatedSeconds
    val grams = outcome?.filamentGrams ?: imported?.summary?.filamentGrams
    val meters = outcome?.filamentMm?.div(1000f) ?: imported?.summary?.filamentMeters
    val materials = remember(grams, meters, metadata, profiles.size, preview) {
        val tools = preview?.navigation?.tools ?: (0 until GcodeLayerPreview.MAX_TOOL_COUNT)
            .filter { preview?.isWholePrint == true && preview.hasTool(it) }
        materialUsage(grams, meters, metadata, profiles.size, tools)
    }
    val populated = plates.filter { it.objects.isNotEmpty() }
    val ready = populated.mapNotNull { results.outcomeFor(it.id) }
    var comparison by remember(plateId) { mutableStateOf<String?>(null) }
    @Composable
    fun name(id: String): String {
        val index = plates.indexOfFirst { it.id == id }
        return plates.getOrNull(index)?.name ?: stringResource(R.string.plate_number, index + 1)
    }
    AssistSheet(
        title = stringResource(R.string.report_title),
        onDismiss = onDismiss,
    ) {
        AssistTitle(
            imported?.displayName ?: name(plateId),
            if (imported == null) stringResource(R.string.report_quantity, active?.objects.orEmpty().size) else null,
        )
        if (seconds != null || grams != null || meters != null) {
            Column(
                Modifier.fillMaxWidth().background(DuckyPalette.raised, RoundedCornerShape(20.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (seconds != null) {
                    Text(durationLabel(seconds), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (seconds > 0) FinishLabel(seconds)
                }
                if (grams != null || meters != null) {
                    Text(format.amount(grams?.toDouble(), meters?.toDouble()), fontWeight = FontWeight.SemiBold)
                }
                // Older Orca-derived files label startup time as the first layer.
                // Only the bundled engine has the corrected duration contract.
                metadata?.firstLayerSeconds?.takeIf { imported == null && it > 0.0 }?.let {
                    AssistNote(stringResource(R.string.report_first_layer) + " · " + durationLabel(it))
                }
            }
        } else if (!loading) AssistNote(stringResource(R.string.report_no_stats))
        preview?.navigation?.activity?.let { activity ->
            if (activity.total == 0L) {
                AssistNote(stringResource(R.string.activity_unmarked), DuckyPalette.warning)
            } else if (activity.size > 1) {
                Surface(
                    onClick = { onInspect(null) }, color = DuckyPalette.raised, shape = RoundedCornerShape(18.dp),
                ) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.activity_all, activity.size, format.format(activity.total)),
                                color = DuckyPalette.text, style = MaterialTheme.typography.bodySmall)
                            if (activity.gaps.isNotEmpty()) AssistNote(
                                stringResource(R.string.activity_gap, activity.gaps.size), DuckyPalette.warning,
                            )
                        }
                        Text(stringResource(R.string.activity_inspect), color = DuckyPalette.accent,
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (activity.total > 0) MotionDetails(activity, if (imported == null) options else null, onInspect)
        }
        if (previous != null && current != null && previous.key != current.key) {
            ReportDifference(stringResource(R.string.report_previous), current, previous, format)
        }
        if (imported == null && populated.size > 1 && current != null) {
            AssistTitle(
                stringResource(R.string.report_plates),
                stringResource(R.string.report_ready, ready.size, populated.size),
            )
            for (plate in populated) {
                val other = results.outcomeFor(plate.id)
                val chosen = (comparison == null && plate.id == plateId) || plate.id == comparison
                Surface(
                    onClick = { comparison = plate.id.takeUnless { it == plateId || it == comparison } },
                    enabled = other != null,
                    shape = RoundedCornerShape(16.dp),
                    color = if (chosen) DuckyPalette.accent.copy(alpha = 0.09f) else DuckyPalette.raised,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(name(plate.id), fontWeight = FontWeight.SemiBold, color = DuckyPalette.text)
                            AssistNote(if (other == null) stringResource(R.string.report_waiting) else
                                durationLabel(other.estimatedSeconds.toDouble()) + " · " + format.format(other.filamentGrams) + " g")
                        }
                        if (chosen) Icon(Icons.Default.Check, null, tint = DuckyPalette.accent)
                    }
                }
            }
            comparison?.let { id ->
                val other = results.outcomeFor(id) ?: return@let
                ReportDifference(stringResource(R.string.report_vs, name(id)), current, PlateEstimate(other), format)
                AssistButton(stringResource(R.string.report_select, name(id)), Modifier.fillMaxWidth(), primary = false) {
                    onSelect(id)
                }
            }
            if (ready.isNotEmpty()) {
                AssistTitle(
                    stringResource(R.string.report_sum),
                    durationLabel(ready.sumOf { it.estimatedSeconds.toDouble() }) +
                        " · " + format.format(ready.sumOf { it.filamentGrams.toDouble() }) + " g",
                )
                AssistNote(stringResource(R.string.report_jobs_note))
            }
        }
        HorizontalDivider(color = DuckyPalette.hairline)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else {
            val tools = preview?.navigation?.tools.orEmpty()
            if (imported != null && tools.isNotEmpty()) {
                AssistTitle(stringResource(R.string.report_file_tools), tools.joinToString(" · ") { "T$it" })
                if (materials.size > 1 && tools != materials.indices.toList()) {
                    AssistNote(stringResource(R.string.report_tool_order))
                }
            }
            if (outcome?.topCorrection != null) AssistNote(stringResource(R.string.report_before_correction))
            MaterialsCost(
                materials, profiles, colors, inputs,
                if (imported == null) active?.objects.orEmpty().size else 0, format,
            )
        }
        AssistNote(stringResource(R.string.report_estimated))
    }
}

@Composable
private fun MotionDetails(activity: LayerActivity, options: SliceOptions?, onInspect: (Int?) -> Unit) {
    val beyond = options?.let(activity::exceeds)
    if (activity.limits.all { it.first == null } && activity.fastest == null) return
    var expanded by remember(activity) { mutableStateOf(beyond != null) }
    Column(
        Modifier.fillMaxWidth().background(DuckyPalette.raised, RoundedCornerShape(17.dp))
            .padding(horizontal = 12.dp),
    ) {
        Surface(onClick = { expanded = !expanded }, color = androidx.compose.ui.graphics.Color.Transparent) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.activity_limits), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge, color = DuckyPalette.text)
                Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    stringResource(R.string.activity_detail), Modifier.size(18.dp), tint = DuckyPalette.accent)
            }
        }
        if (beyond != null) {
            AssistNote(stringResource(R.string.activity_bounds_warning, beyond.layer + 1), DuckyPalette.warning)
            TextButton(onClick = { onInspect(beyond.layer) }) {
                Text(stringResource(R.string.activity_open, beyond.layer + 1))
            }
        }
        if (expanded) {
            Column(Modifier.padding(bottom = 13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                activity.limits.forEachIndexed { axis, (low, high) ->
                    if (low != null && high != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("XYZ"[axis].toString(), style = MaterialTheme.typography.labelLarge)
                            Text(stringResource(R.string.activity_range, low.value.shortMm(), high.value.shortMm()),
                                color = if (beyond == low || beyond == high) DuckyPalette.warning else DuckyPalette.text,
                                style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                activity.fastest?.let { peak ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AssistNote(stringResource(R.string.activity_peak_speed))
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { onInspect(peak.layer) }) {
                            Text(stringResource(R.string.activity_speed, peak.value.shortMm(), peak.layer + 1))
                        }
                    }
                }
                activity.firstChange?.let { first ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AssistNote(stringResource(R.string.activity_change_layers, activity.switches))
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { onInspect(first) }) {
                            Text(stringResource(R.string.activity_change_first, first + 1))
                        }
                    }
                }
                AssistNote(stringResource(R.string.activity_explain))
            }
        }
    }
}
