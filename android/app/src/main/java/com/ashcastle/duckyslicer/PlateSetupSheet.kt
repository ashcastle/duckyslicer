package com.ashcastle.duckyslicer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

private fun SliceOptions.quickSupports(index: Int): SliceOptions {
    if (index == 0) return copy(supportEnabled = false)
    val type = if (index == 2) "tree(auto)" else "normal(auto)"
    return copy(supportEnabled = true, supportType = type, supportStyle = normalizedSupportStyle(type, supportStyle))
}

private fun SliceOptions.quickBrim(mm: Float) = if (mm == 0f) copy(brimType = "no_brim", brimWidth = 0f)
    else copy(brimType = if (brimType == "no_brim") "outer_only" else brimType, brimWidth = mm)

private fun SliceOptions.commonLayers(): List<Float> {
    val range = nozzleLayerRange()
    if (range.isEmpty()) return emptyList()
    return listOf(0.3f, 0.4f, 0.5f, 0.7f).map {
        ((nozzleDiameter * it * 100f).roundToInt() / 100f).coerceIn(range)
    }.distinct()
}

/** These are start values, not printer presets. Never replace motion limits, temperatures or scripts. */
internal fun SliceOptions.withQuickIntent(index: Int): SliceOptions {
    val heights = commonLayers()
    if (heights.isEmpty() || spiralMode) return this
    val normal = heights.minBy { abs(it - nozzleDiameter * 0.5f) }
    return when (index) {
        0 -> copy(layerHeight = heights.first(), perimeters = 2, fillDensity = 0.15f)
        1 -> copy(layerHeight = normal, perimeters = 2, fillDensity = 0.15f)
        2 -> copy(layerHeight = heights.last(), perimeters = 2, fillDensity = 0.10f)
        3 -> copy(layerHeight = normal, perimeters = 4, fillDensity = 0.30f)
        else -> this
    }
}

@Composable
private fun QuickNumber(
    label: String,
    value: Float,
    before: Float,
    unit: String,
    limits: ClosedFloatingPointRange<Float>,
    step: Float,
    scale: Float = 1f,
    whole: Boolean = false,
    suggestions: List<Float> = emptyList(),
    hint: String? = null,
    onChange: (Float) -> Unit,
) {
    var editing by rememberSaveable(label) { mutableStateOf(false) }
    val enabled = limits.start < limits.endInclusive
    val name = stringResource(R.string.value_type_named, label)
    fun display(v: Float) = exactSettingInput(v, scale) + when (unit) {
        "", "%" -> unit
        else -> " $unit"
    }
    fun nudge(direction: Int) {
        val next = value.toBigDecimal().add(step.toBigDecimal().multiply(direction.toBigDecimal()))
        onChange(next.toFloat().coerceIn(limits))
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stack = maxWidth < 320.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f
        val title: @Composable (Modifier) -> Unit = { modifier ->
            Column(
                modifier.clickable(enabled, onClickLabel = name, role = Role.Button) { editing = true }
                    .padding(vertical = 7.dp),
            ) {
                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (value != before) Text(
                    stringResource(R.string.value_before, display(before)),
                    style = MaterialTheme.typography.bodySmall, color = DuckyPalette.textMuted,
                )
            }
        }
        val controls: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = enabled && value > limits.start, onClick = { nudge(-1) }) {
                    Icon(Icons.Default.Remove, stringResource(R.string.profile_decrement, label), Modifier.size(20.dp))
                }
                EditableNumber(label, display(value), enabled,
                    Modifier.width(if (stack) 155.dp else 122.dp)) { editing = true }
                IconButton(enabled = enabled && value < limits.endInclusive, onClick = { nudge(1) }) {
                    Icon(Icons.Default.Add, stringResource(R.string.profile_increment, label), Modifier.size(20.dp))
                }
            }
        }
        if (stack) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                title(Modifier.fillMaxWidth())
                controls()
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                title(Modifier.weight(1f))
                controls()
            }
        }
    }
    if (!enabled) SettingGateHint(SettingGate(
        if (limits.isEmpty()) R.string.profile_bad_range else R.string.value_single_limit,
    ))
    if (editing && enabled) {
        NumberEditor(label, value, limits, unit, scale, whole, suggestions, hint = hint,
            onDismiss = { editing = false }, onApply = onChange)
    }
}

@Composable
private fun QuickProcess(
    original: SliceOptions,
    current: SliceOptions,
    hasOverrides: Boolean,
    onLimits: () -> Unit,
    change: (SliceOptions) -> Unit,
) {
    val levels = current.commonLayers()
    if (current.spiralMode) {
        AssistNote(stringResource(R.string.value_vase))
        AssistButton(stringResource(R.string.prep_turn_off_vase), Modifier.fillMaxWidth(), primary = false) {
            change(current.copy(spiralMode = false))
        }
    } else {
        val intent = (0..3).firstOrNull { current.withQuickIntent(it) == current } ?: -1
        AssistTitle(stringResource(R.string.prep_target), if (intent < 0) stringResource(R.string.value_not_default) else null)
        AssistChoices(
            listOf(R.string.prep_detail, R.string.prep_regular, R.string.prep_fast, R.string.prep_strong)
                .map { stringResource(it) }, intent, enabled = levels.isNotEmpty(),
        ) { change(current.withQuickIntent(it)) }
        AssistNote(stringResource(R.string.prep_suggested))
    }
    if (hasOverrides) AssistNote(stringResource(R.string.prep_overrides), DuckyPalette.warning)
    HorizontalDivider(color = DuckyPalette.raised)
    AssistTitle(stringResource(R.string.value_entries))
    AssistNote(stringResource(R.string.value_help))
    val printerHint = stringResource(R.string.value_printer_limits)
    QuickNumber(stringResource(R.string.layer_height), current.layerHeight, original.layerHeight,
        "mm", current.profileLayerRange, 0.01f, suggestions = levels, hint = printerHint) {
        change(current.copy(layerHeight = it))
    }
    QuickNumber(stringResource(R.string.first_layer_height), current.firstLayerHeight, original.firstLayerHeight,
        "mm", current.profileFirstLayerRange, 0.01f, suggestions = levels, hint = printerHint) {
        change(current.copy(firstLayerHeight = it))
    }
    if (current == original) {
        TextButton(onClick = onLimits) { Text(stringResource(R.string.value_limits)) }
    }
    if (!current.spiralMode) {
        QuickNumber(stringResource(R.string.walls), current.perimeters.toFloat(), original.perimeters.toFloat(),
            "", 0f..20f, 1f, whole = true, suggestions = listOf(2f, 3f, 4f)) {
            change(current.copy(perimeters = it.toInt()))
        }
        QuickNumber(stringResource(R.string.infill), current.fillDensity, original.fillDensity,
            "%", 0f..1f, 0.01f, scale = 100f, suggestions = listOf(0f, 0.15f, 0.30f, 1f)) {
            change(current.copy(fillDensity = it))
        }
    }
    HorizontalDivider(color = DuckyPalette.raised)
    AssistTitle(stringResource(R.string.value_shells))
    if (!current.spiralMode) {
        QuickNumber(stringResource(R.string.top_shell_layers), current.topSolidLayers.toFloat(),
            original.topSolidLayers.toFloat(), "", 0f..100f, 1f, whole = true) {
            change(current.copy(topSolidLayers = it.toInt()))
        }
    }
    QuickNumber(stringResource(R.string.bottom_shell_layers), current.bottomSolidLayers.toFloat(),
        original.bottomSolidLayers.toFloat(), "", 0f..100f, 1f, whole = true) {
        change(current.copy(bottomSolidLayers = it.toInt()))
    }
    HorizontalDivider(color = DuckyPalette.raised)
    AssistTitle(stringResource(R.string.value_motion))
    QuickNumber(stringResource(R.string.print_speed), current.printSpeed, original.printSpeed,
        "mm/s", 1f..2_000f, 5f) { change(current.copy(printSpeed = it)) }
    QuickNumber(stringResource(R.string.first_layer_speed), current.firstLayerSpeed, original.firstLayerSpeed,
        "mm/s", 1f..2_000f, 5f) { change(current.copy(firstLayerSpeed = it)) }
    HorizontalDivider(color = DuckyPalette.raised)
    AssistTitle(stringResource(R.string.value_contact))
    if (!current.spiralMode) {
        val currentSupport = when {
            !current.supportEnabled -> 0
            !current.supportType.isAutomaticSupportType() -> -1
            current.supportType.isTreeSupportType() -> 2
            else -> 1
        }
        AssistTitle(
            stringResource(R.string.supports),
            if (currentSupport == -1) stringResource(R.string.prep_manual) else null,
        )
        AssistChoices(listOf(R.string.prep_off, R.string.prep_normal, R.string.prep_tree)
            .map { stringResource(it) }, currentSupport) { change(current.quickSupports(it)) }
        if (currentSupport > 0) {
            QuickNumber(stringResource(R.string.support_threshold_angle), current.supportAngle, original.supportAngle,
                "°", 0f..90f, 1f, whole = true, suggestions = listOf(0f, 30f, 45f, 60f)) {
                change(current.copy(supportAngle = it))
            }
        }
    }
    QuickNumber(
        stringResource(R.string.brim_width),
        if (current.brimType == "no_brim") 0f else current.brimWidth,
        if (original.brimType == "no_brim") 0f else original.brimWidth,
        "mm", 0f..100f, 0.5f, suggestions = listOf(0f, 3f, 5f, 8f),
        hint = stringResource(R.string.value_brim_help),
    ) { change(current.quickBrim(it)) }
}

private fun PrintFix.label() = when (this) {
    PrintFix.PLACE -> R.string.prep_placement
    PrintFix.DROP -> R.string.prep_drop
    PrintFix.FIT -> R.string.prep_fit
    PrintFix.ARRANGE -> R.string.arrange_objects
    PrintFix.LAYER -> R.string.prep_adjust_height
    PrintFix.THIN_LAYER -> R.string.prep_layer_fine
    PrintFix.EVENTS -> R.string.prep_review_events
    PrintFix.VARIABLE -> R.string.variable_layer_height
    PrintFix.OBJECT -> R.string.object_process_settings
    PrintFix.HEIGHT_RANGE -> R.string.height_range_modifiers
    PrintFix.SUPPORT -> R.string.prep_support_auto
    PrintFix.BRIM -> R.string.prep_brim_on
    PrintFix.VASE -> R.string.prep_turn_off_vase
    PrintFix.BY_LAYER -> R.string.prep_by_layer
}

@Composable
internal fun PlateSetupSheet(
    plate: ProjectPlate,
    options: SliceOptions,
    liveReview: PlateReview?,
    actions: PlateActions,
    onEvents: () -> Unit,
    onDetails: (ProfileSettingsKind) -> Unit,
    canCopy: Boolean,
    startOnChecks: Boolean,
    onApply: (SliceOptions) -> Unit,
    onSelect: (String) -> Unit,
    onArrange: () -> Unit,
    onTool: (PrintFix, ProjectObject) -> Unit,
    onCopies: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var section by rememberSaveable(plate.id) { mutableIntStateOf(if (startOnChecks) 0 else 1) }
    var draft by remember(plate.id, options) { mutableStateOf(options) }
    val edited = draft != options
    var confirmDiscard by rememberSaveable(plate.id) { mutableStateOf(false) }
    val review = if (edited && section == 0) rememberPlateReview(plate, draft) else liveReview
    var selectedId by rememberSaveable(plate.id) { mutableStateOf(plate.selectedObjectId) }
    val items = plate.objects
    val selected = items.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    var page by rememberSaveable(plate.id) { mutableIntStateOf(0) }
    var showMesh by rememberSaveable(plate.id) { mutableStateOf(false) }
    if (showMesh && !edited && items.isNotEmpty()) {
        MeshSheet(items[selected], canCopy, actions.cleanOnCopy) { showMesh = false }
        return
    }
    var moving by remember { mutableStateOf<ProjectObject?>(null) }
    var resize by remember { mutableStateOf<Pair<ProjectObject, ModelTransform>?>(null) }
    var error by remember { mutableIntStateOf(0) }
    val changes = listOf(
        draft.layerHeight != options.layerHeight,
        draft.firstLayerHeight != options.firstLayerHeight,
        draft.perimeters != options.perimeters,
        draft.topSolidLayers != options.topSolidLayers,
        draft.bottomSolidLayers != options.bottomSolidLayers,
        draft.firstLayerSpeed != options.firstLayerSpeed,
        draft.printSpeed != options.printSpeed,
        draft.supportAngle != options.supportAngle,
        draft.fillDensity != options.fillDensity,
        draft.supportEnabled != options.supportEnabled || draft.supportType != options.supportType ||
            draft.supportStyle != options.supportStyle,
        draft.brimType != options.brimType || draft.brimWidth != options.brimWidth,
        draft.spiralMode != options.spiralMode,
        draft.printSequence != options.printSequence,
    ).count { it }
    fun update(candidate: SliceOptions) {
        draft = candidate
        page = 0
        error = 0
        section = 1
    }
    fun apply(copyPlate: Boolean, details: Boolean = false) {
        if (runCatching { draft.toProjectJson() }.isFailure) {
            error = R.string.prep_invalid
            return
        }
        if (copyPlate) {
            if (!actions.tryOnCopy(draft)) {
                error = R.string.prep_copy_failed
                return
            }
        } else onApply(draft)
        if (details) onDetails(ProfileSettingsKind.SLICING) else onDismiss()
    }
    fun move(obj: ProjectObject, transform: ModelTransform) {
        if (actions.moveObject(obj.id, transform)) onDismiss() else error = R.string.prep_copy_failed
    }
    fun fix(issue: PrintIssue) {
        val obj = items.getOrNull(issue.index)
        val fix = issue.fix ?: return
        when (fix) {
            PrintFix.EVENTS -> onEvents()
            PrintFix.PLACE -> if (obj != null) onTool(fix, obj)
            PrintFix.FIT -> if (obj != null) {
                val fit = obj.fitToBed(options, options.edgeReserve(), grow = false)
                when {
                    fit == null -> error = R.string.prep_fit_failed
                    fit == obj.transform -> onTool(PrintFix.PLACE, obj)
                    else -> resize = obj to fit
                }
            }
            PrintFix.ARRANGE -> { onDismiss(); onArrange() }
            PrintFix.DROP -> if (obj != null) move(obj, obj.transform.copy(offsetZmm = 0f))
            PrintFix.LAYER -> {
                val adjusted = draft.matchLayerRange()
                if (adjusted == null) error = R.string.prep_invalid else update(adjusted)
            }
            PrintFix.THIN_LAYER -> if (obj != null) {
                val height = obj.printExtents().height
                val minimum = maxOf(0.02f, draft.printerProfile.minLayerHeight)
                val adjusted = maxOf(minimum, minOf(height, draft.printerProfile.maxLayerHeight))
                if (adjusted >= draft.firstLayerHeight) onTool(PrintFix.PLACE, obj)
                else update(draft.copy(firstLayerHeight = adjusted))
            }
            PrintFix.BY_LAYER -> update(draft.copy(printSequence = "by layer"))
            PrintFix.VASE -> update(draft.copy(spiralMode = false))
            PrintFix.SUPPORT -> update(draft.quickSupports(1))
            PrintFix.BRIM -> update(draft.quickBrim(5f))
            else -> if (obj != null) onTool(fix, obj)
        }
    }
    val selectedObj = items.getOrNull(selected)
    if (confirmDiscard && edited) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.value_confirm_loss)) },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.value_discard), color = DuckyPalette.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.value_keep)) }
            },
        )
    }
    AssistSheet(
        stringResource(R.string.prep_title), { if (edited) confirmDiscard = true else onDismiss() },
        headingAction = {
            if (edited) TextButton(onClick = { update(options) }) {
                Text(stringResource(R.string.prep_revert))
            }
        },
        actions = {
            if (edited) {
                if (canCopy) AssistButton(stringResource(R.string.prep_try_copy), Modifier.weight(1f), primary = false) {
                    apply(true)
                }
                AssistButton(stringResource(R.string.prep_apply_here), Modifier.weight(1f)) { apply(false) }
            } else if (section == 0 && selectedObj != null) {
                AssistButton(stringResource(R.string.prep_view), Modifier.weight(1f), primary = false) {
                    onSelect(selectedObj.id)
                    onDismiss()
                }
                AssistButton(stringResource(R.string.prep_layout), Modifier.weight(1f)) {
                    onCopies(selectedObj.id)
                }
            } else {
                AssistButton(stringResource(R.string.value_more), Modifier.weight(1f), primary = false) {
                    onDetails(ProfileSettingsKind.SLICING)
                }
            }
        },
    ) {
        val count = review?.issues?.size ?: 0
        AssistChoices(
            listOf(
                if (count == 0) stringResource(R.string.prep_checks) else stringResource(R.string.prep_checks_count, count),
                if (edited) stringResource(R.string.prep_count_delta, changes) else stringResource(R.string.prep_changes),
            ), section,
        ) { section = it }
        if (error != 0) AssistNote(stringResource(error), DuckyPalette.error)
        if (section == 1) {
            QuickProcess(
                options, draft,
                items.any { !it.processOverrides.isEmpty || it.heightRangeModifiers.ranges.isNotEmpty() ||
                    it.variableLayerHeights.isConfigured || it.volumes.any { volume -> !volume.config.isEmpty } },
                onLimits = { onDetails(ProfileSettingsKind.PRINTER) },
                change = ::update,
            )
            if (edited) TextButton(onClick = { apply(false, details = true) }) {
                Text(stringResource(R.string.value_after_apply))
            }
            AssistNote(stringResource(if (canCopy) R.string.prep_try_note else R.string.prep_profile_note))
        } else if (review == null) {
            AssistNote(stringResource(R.string.prep_review_pending))
        } else {
            AssistTitle(
                if (count == 0) stringResource(R.string.prep_no_issues)
                else stringResource(R.string.prep_review_count, count),
            )
            if (edited) AssistNote(stringResource(R.string.prep_review_draft))
            PlateMap(
                draft, review.bounds, stringResource(R.string.prep_map, items.size), selected,
                warnings = review.affected,
                onPick = { selectedId = items.getOrNull(it)?.id },
            )
            if (selectedObj != null) {
                val extents = remember(selectedObj) { selectedObj.printExtents() }
                Text(
                    stringResource(R.string.prep_obj_label, selected + 1, selectedObj.primaryModelPart.model.fileName),
                    fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium,
                )
                AssistNote(stringResource(R.string.prep_map_size, extents.xy.width.shortMm(),
                    extents.xy.depth.shortMm(), extents.height.shortMm()))
                if (!edited) AssistButton(stringResource(R.string.mesh_open), Modifier.fillMaxWidth(), primary = false) {
                    showMesh = true
                }
            }
            AssistNote(stringResource(if (review.conservative) R.string.prep_conservative else R.string.prep_footprint))
            if (items.size > 1 && !edited) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistButton(stringResource(R.string.arrange_objects), Modifier.weight(1f), primary = false) {
                        onDismiss()
                        onArrange()
                    }
                    if (selectedObj != null && actions.moveToNewPlate != null) {
                        AssistButton(stringResource(R.string.prep_new_for_object), Modifier.weight(1f), primary = false) {
                            moving = selectedObj
                        }
                    }
                }
            }
            if (!edited && plate.layerEventCount > 0) {
                AssistButton(
                    stringResource(R.string.prep_review_events) + " · " + plate.layerEventCount,
                    Modifier.fillMaxWidth(), primary = false, onClick = onEvents,
                )
            }
            val start = (page * 5).coerceAtMost(((count - 1).coerceAtLeast(0) / 5) * 5)
            val visible = review.issues.subList(start, minOf(start + 5, count))
            if (count > 5) AssistTitle(stringResource(R.string.prep_page, start + 1, start + visible.size, count))
            for (issue in visible) {
                val obj = items.getOrNull(issue.index)
                val tint = if (issue.blocking) DuckyPalette.error else DuckyPalette.warning
                Column(
                    Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.82f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val name = when {
                        issue.other >= 0 -> stringResource(R.string.prep_objects_pair, issue.other + 1, issue.index + 1)
                        obj != null -> stringResource(R.string.prep_obj_label, issue.index + 1, obj.primaryModelPart.model.fileName)
                        else -> stringResource(R.string.prep_current_plate)
                    }
                    Text(name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                    if (issue.blocking) AssistNote(stringResource(R.string.prep_blocking), tint)
                    Text(stringResource(issue.message), color = tint, style = MaterialTheme.typography.bodyMedium)
                    if (!edited) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            if (obj != null) TextButton(onClick = { onSelect(obj.id); onDismiss() }) {
                                Text(stringResource(R.string.prep_select))
                            }
                            if (issue.fix != null) TextButton(
                                onClick = { fix(issue) }, modifier = Modifier.weight(1f, fill = false),
                            ) { Text(stringResource(issue.fix.label())) }
                        }
                    }
                }
            }
            if (count > 5) Row(Modifier.fillMaxWidth()) {
                if (start > 0) TextButton(onClick = { page = start / 5 - 1 }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.prep_prev_issues))
                }
                if (start + visible.size < count) TextButton(
                    onClick = { page = start / 5 + 1 }, modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.prep_more_issues, minOf(5, count - start - visible.size))) }
            }
            if (review.blockers > 0) AssistNote(stringResource(R.string.prep_required), DuckyPalette.error)
            HorizontalDivider(color = DuckyPalette.hairline)
        }
    }
    moving?.let { obj ->
        AlertDialog(
            onDismissRequest = { moving = null },
            title = { Text(stringResource(R.string.prep_move_title, obj.primaryModelPart.model.fileName)) },
            text = { Text(stringResource(if (plate.layerEventCount > 0) R.string.prep_move_view else R.string.prep_move_placement)) },
            confirmButton = {
                TextButton(onClick = {
                    moving = null
                    val transform = obj.transform.centerOnBed(obj.printExtents())
                    if (actions.moveToNewPlate?.invoke(obj.id, transform) == true) onDismiss()
                    else error = R.string.prep_copy_failed
                }) { Text(stringResource(R.string.prep_new_for_object)) }
            },
            dismissButton = { TextButton(onClick = { moving = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    resize?.let { (obj, t) ->
        FitConfirmation(obj, t, onDismiss = { resize = null }) { resize = null; move(obj, t) }
    }
}

@Composable
internal fun FitConfirmation(
    obj: ProjectObject,
    transform: ModelTransform,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val ext = remember(obj, transform) { obj.printExtents(transform) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.prep_fit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(obj.primaryModelPart.model.fileName)
                Text(stringResource(R.string.prep_fit_message))
                if (ext.conservative) AssistNote(stringResource(R.string.prep_conservative))
                Text(stringResource(R.string.prep_map_size, ext.xy.width.shortMm(),
                    ext.xy.depth.shortMm(), ext.height.shortMm()), fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.prep_apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
