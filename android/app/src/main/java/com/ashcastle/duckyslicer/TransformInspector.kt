package com.ashcastle.duckyslicer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
private fun ExactEntry(entry: PlacementEntry, onApply: (ModelTransform) -> Unit, onDismiss: () -> Unit) {
    val initial = entry.value.shortMm()
    val focus = remember { FocusRequester() }
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
    }
    val next = input.text.decimalInput()?.let(entry::resolve)
    val range = if (entry.mode == PlacementMode.ROTATION) {
        -ProjectStore.MAX_ROTATION_DEG..ProjectStore.MAX_ROTATION_DEG
    } else entry.range
    fun apply() {
        if (next != null) {
            if (input.text != initial) onApply(next)
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(entry.mode.label) + " · " + entry.axis.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = input, onValueChange = { if (it.text.length <= 16) input = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    singleLine = true,
                    isError = next == null,
                    label = { Text(stringResource(R.string.place_type, entry.axis.name)) },
                    suffix = { Text(entry.unit) },
                    trailingIcon = if (range.start >= 0f) null else ({
                        TextButton(onClick = {
                            val s = if (input.text.startsWith("-")) input.text.drop(1) else "-" + input.text.removePrefix("+")
                            input = TextFieldValue(s, TextRange(s.length))
                        }) { val label = stringResource(R.string.place_negative)
                            Text("±", Modifier.semantics { contentDescription = label }, style = MaterialTheme.typography.titleLarge) }
                    }),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { apply() }),
                    shape = RoundedCornerShape(16.dp),
                )
                if (next == null) AssistNote(
                    stringResource(R.string.place_between, range.start.shortMm(), range.endInclusive.shortMm(), entry.unit),
                    DuckyPalette.error,
                )
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(onClick = ::apply, enabled = next != null) { Text(stringResource(R.string.done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        containerColor = DuckyPalette.surface,
    )
}

@Composable
private fun RowScope.AxisChip(entry: PlacementEntry, active: Boolean, enabled: Boolean, onPick: () -> Unit) {
    val value = if (entry.valid) entry.value.shortMm() else "—"
    val label = stringResource(R.string.place_active, entry.axis.name, value + " " + entry.unit)
    val action = stringResource(if (active) R.string.place_set_value else entry.mode.label)
    val color = when (entry.axis) {
        ModelScaleAxis.X -> Color(0xFFCB393F)
        ModelScaleAxis.Y -> Color(0xFF087549)
        ModelScaleAxis.Z -> DuckyPalette.accent
    }
    Row(
        Modifier.weight(1f).heightIn(min = 50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) DuckyPalette.accent else DuckyPalette.raised)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = action, onClick = onPick)
            .semantics { contentDescription = label; selected = active }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            entry.axis.name, color = if (active) Color.White else color,
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
        )
        Text(
            value, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold, color = if (active) Color.White else DuckyPalette.text,
        )
    }
}

@Composable
private fun NudgeSelector(
    entry: PlacementEntry, enabled: Boolean,
    onChange: (ModelTransform) -> Unit,
    onPreview: (ModelTransform) -> Unit,
    onFinished: () -> Unit,
    onType: () -> Unit,
) {
    var stepsOpen by remember { mutableStateOf(false) }
    val steps = if (entry.mode == PlacementMode.ROTATION) listOf(0.1f, 1f, 5f, 15f, 45f, 90f)
        else listOf(0.01f, 0.1f, 0.5f, 1f, 5f, 10f)
    var step by rememberSaveable(entry.mode, entry.unit) { mutableFloatStateOf(1f) }
    val text = entry.value.shortMm() + " " + entry.unit
    val stepText = step.shortMm() + " " + entry.unit
    val axis = stringResource(entry.mode.label) + " " + entry.axis.name
    val down = entry.resolve(entry.value - step)
    val up = entry.resolve(entry.value + step)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { down?.let(onChange) }, enabled = enabled && down != null) {
            Icon(Icons.Default.Remove, stringResource(R.string.place_less, entry.axis.name, stepText))
        }
        DuckySlider(
            value = entry.value.coerceIn(entry.range), enabled = enabled && entry.range.start < entry.range.endInclusive,
            valueRange = entry.range,
            modifier = Modifier.weight(1f).semantics { contentDescription = axis; stateDescription = text },
            onValueChange = { value -> entry.resolve(value)?.let(onPreview) },
            onValueChangeFinished = onFinished,
        )
        IconButton(onClick = { up?.let(onChange) }, enabled = enabled && up != null) {
            Icon(Icons.Default.Add, stringResource(R.string.place_more, entry.axis.name, stepText))
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onType, enabled = enabled, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.Edit, stringResource(R.string.place_type, entry.axis.name), Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.weight(1f)) {
            TextButton(onClick = { stepsOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Text("± $stepText", maxLines = 1)
                Icon(Icons.Default.ExpandMore, stringResource(R.string.place_step), Modifier.size(18.dp))
            }
            DropdownMenu(expanded = stepsOpen, onDismissRequest = { stepsOpen = false }) {
                steps.forEach { amount ->
                    DropdownMenuItem(
                        text = { Text(amount.shortMm() + " " + entry.unit) },
                        onClick = { step = amount; stepsOpen = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.ModelShortcut(
    label: String, icon: ImageVector? = null,
    enabled: Boolean = true, active: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.weight(1f),
        onClick = onClick, enabled = enabled,
        shape = RoundedCornerShape(17.dp),
        color = if (active) DuckyPalette.accent else DuckyPalette.raised,
        contentColor = if (active) DuckyPalette.onAccent else DuckyPalette.text,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 9.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(17.dp), tint = if (active) Color.White else DuckyPalette.accent)
            Text(
                label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, color = when {
                    !enabled -> DuckyPalette.textMuted.copy(alpha = 0.55f)
                    active -> DuckyPalette.onAccent
                    else -> DuckyPalette.text
                },
            )
        }
    }
}

@Composable
private fun ShortcutRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), content = content)
}

@Composable
private fun PlacementControls(
    obj: ProjectObject, transform: ModelTransform, options: SliceOptions, mode: PlacementMode,
    single: Boolean, enabled: Boolean, onAutoLay: () -> Unit, onLayOnFace: () -> Unit,
    onChange: (ModelTransform) -> Unit, onPreview: (ModelTransform) -> Unit, onFinished: () -> Unit,
) {
    var axis by rememberSaveable(mode) {
        mutableStateOf(if (mode == PlacementMode.ROTATION) ModelScaleAxis.Z else ModelScaleAxis.X)
    }
    var locked by rememberSaveable { mutableStateOf(true) }
    var millimeters by rememberSaveable { mutableStateOf(true) }
    var machine by rememberSaveable { mutableStateOf(false) }
    var exact by rememberSaveable(mode, axis) { mutableStateOf(false) }
    val geometry = remember(obj.volumes) { obj.geometry() }
    val entries = ModelScaleAxis.entries.map { PlacementEntry(it, mode, options, transform, geometry, locked, machine, millimeters) }
    val current = entries[axis.ordinal]
    val shape = transform.copy(offsetXmm = 0f, offsetYmm = 0f, offsetZmm = 0f)
    val extents = remember(obj.volumes, shape) { obj.printExtents() }
    val bounds = extents.placed(transform, options)
    val warning = when {
        !bounds.fitsBed(options) || extents.height + transform.offsetZmm > options.maxPrintHeight + 0.001f -> R.string.place_off_bed
        transform.offsetZmm < -0.001f -> R.string.place_z_below
        else -> null
    }
    if (exact) ExactEntry(current, onChange, onDismiss = { exact = false })
    if (warning != null) AssistNote(stringResource(warning), DuckyPalette.warning)
    ShortcutRow {
        entries.forEach { entry ->
            AxisChip(entry, entry.axis == axis, enabled) {
                if (axis == entry.axis && entry.valid) exact = true else axis = entry.axis
            }
        }
    }
    if (current.valid) NudgeSelector(
        current, enabled, onChange, onPreview, onFinished, onType = { exact = true },
    ) else AssistNote(stringResource(R.string.place_no_dimension))
    when (mode) {
        PlacementMode.POSITION -> {
            if (axis != ModelScaleAxis.Z) {
                val labels = if (axis == ModelScaleAxis.X) listOf(R.string.place_left, R.string.place_mid, R.string.place_right)
                    else listOf(R.string.place_front, R.string.place_mid, R.string.place_back)
                ShortcutRow {
                    for ((index, label) in labels.withIndex()) {
                        val next = transform.alignedToEdge(axis, index - 1, extents, options)
                        ModelShortcut(stringResource(label), enabled = enabled && next != null) { next?.let(onChange) }
                    }
                }
            } else {
                ShortcutRow {
                    val less = current.resolve(current.value - options.layerHeight)
                    val more = current.resolve(current.value + options.layerHeight)
                    ModelShortcut(stringResource(R.string.place_lower), enabled = enabled && less != null) { less?.let(onChange) }
                    ModelShortcut(stringResource(R.string.place_lift), enabled = enabled && more != null) { more?.let(onChange) }
                }
            }
            ShortcutRow {
                ModelShortcut(stringResource(R.string.place_reset_move), Icons.Default.CenterFocusStrong, enabled) {
                    onChange(transform.centerOnBed(extents))
                }
                ModelShortcut(stringResource(R.string.place_to_bed), Icons.Default.VerticalAlignBottom, enabled) {
                    onChange(transform.copy(offsetZmm = 0f))
                }
            }
            AssistChoices(
                listOf(stringResource(R.string.place_offsets), stringResource(R.string.place_machine)),
                if (machine) 1 else 0, enabled = enabled,
            ) { machine = it == 1 }
            AssistNote(stringResource(R.string.place_machine_hint))
        }
        PlacementMode.ROTATION -> {
            ShortcutRow {
                ModelShortcut("−90°", Icons.AutoMirrored.Filled.RotateLeft, enabled) {
                    current.resolve(current.value - 90f)?.let(onChange)
                }
                ModelShortcut("+90°", Icons.AutoMirrored.Filled.RotateRight, enabled) {
                    current.resolve(current.value + 90f)?.let(onChange)
                }
                ModelShortcut(stringResource(R.string.reset), enabled = enabled) {
                    onChange(transform.copy(rotationXdeg = 0f, rotationYdeg = 0f, rotationZdeg = 0f))
                }
            }
            ShortcutRow {
                ModelShortcut(stringResource(R.string.auto_lay), Icons.Default.AutoFixHigh, enabled, onClick = onAutoLay)
                ModelShortcut(stringResource(R.string.lay_on_face), Icons.Default.VerticalAlignBottom, enabled, onClick = onLayOnFace)
            }
            ShortcutRow {
                ModelShortcut(stringResource(R.string.mirror_x), enabled = enabled, active = transform.mirrorX) {
                    onChange(transform.copy(mirrorX = !transform.mirrorX))
                }
                ModelShortcut(stringResource(R.string.mirror_y), enabled = enabled, active = transform.mirrorY) {
                    onChange(transform.copy(mirrorY = !transform.mirrorY))
                }
                ModelShortcut(stringResource(R.string.mirror_z), enabled = enabled, active = transform.mirrorZ) {
                    onChange(transform.copy(mirrorZ = !transform.mirrorZ))
                }
            }
        }
        PlacementMode.SIZE -> {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AssistChoices(listOf("mm", "%"), if (millimeters) 0 else 1, Modifier.weight(1f), enabled) {
                    millimeters = it == 0
                }
                Spacer(Modifier.width(9.dp))
                Row(
                    Modifier.weight(1.35f).heightIn(min = 48.dp)
                        .toggleable(locked, enabled, Role.Switch) { locked = it },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                ) {
                    Text(
                        stringResource(R.string.place_size_locked), Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    )
                    Switch(checked = locked, onCheckedChange = null, enabled = enabled)
                }
            }
            val shrink = warning != null && warning != R.string.place_z_below
            val fit = remember(shape, options, shrink, single, obj.volumes) {
                if (single || shrink) obj.fitToBed(options, options.edgeReserve(), grow = !shrink) else null
            }
            ShortcutRow {
                ModelShortcut(stringResource(R.string.place_reset_size), enabled = enabled) {
                    onChange(transform.copy(scale = 1f, scaleY = 1f, scaleZ = 1f))
                }
                ModelShortcut(
                    stringResource(if (shrink) R.string.place_fit else R.string.place_largest),
                    Icons.Default.FitScreen, enabled && fit != null,
                ) { fit?.let(onChange) }
            }
            if (fit == null) AssistNote(stringResource(if (single) R.string.place_no_fit else R.string.place_fit_only_one))
            if (transform.rotationXdeg != 0f || transform.rotationYdeg != 0f || transform.rotationZdeg != 0f) {
                AssistNote(stringResource(R.string.place_source_axes))
            }
        }
        PlacementMode.TOOLS -> Unit
    }
    if (extents.conservative) AssistNote(stringResource(R.string.place_approx))
}

@Composable
internal fun ModelTransformSheet(
    transform: ModelTransform,
    filamentSlot: Int,
    filamentColor: Int,
    filamentProfile: FilamentProfile,
    obj: ProjectObject,
    options: SliceOptions,
    single: Boolean,
    mode: PlacementMode,
    onMode: (PlacementMode) -> Unit,
    canDuplicate: Boolean,
    onDuplicate: () -> Unit,
    modifier: Modifier = Modifier,
    autoLaying: Boolean,
    splitting: Boolean,
    cutting: Boolean,
    simplifying: Boolean,
    triangleCount: Int,
    canAutoLay: Boolean,
    canEditSingleVolumeModel: Boolean,
    onAutoLay: () -> Unit,
    onLayOnFace: () -> Unit,
    onMeasure: () -> Unit,
    onSplit: () -> Unit,
    onSplitParts: () -> Unit,
    onCut: () -> Unit,
    onSimplify: () -> Unit,
    onSeamPaint: () -> Unit,
    onBrimEars: () -> Unit,
    onVariableLayerHeight: () -> Unit,
    onHeightRangeModifiers: () -> Unit,
    onObjectSettings: () -> Unit,
    auxiliaryVolumeCount: Int,
    canAddAuxiliaryVolume: Boolean,
    onManageAuxiliaryVolumes: () -> Unit,
    onChooseFilament: () -> Unit,
    onTransformChanged: (ModelTransform) -> Unit,
    onTransformPreview: (ModelTransform) -> Unit,
    onTransformCommitted: (ModelTransform) -> Unit,
    onRemoveModel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val enabled = !autoLaying && !splitting && !cutting && !simplifying
    var gestureStart by remember(obj.id) { mutableStateOf<ModelTransform?>(null) }
    fun commit() {
        gestureStart?.let(onTransformCommitted)
        gestureStart = null
    }
    fun dismiss() {
        commit()
        onDismiss()
    }
    BackHandler(onBack = ::dismiss)
    Column(
        modifier.padding(horizontal = 12.dp, vertical = 9.dp).widthIn(max = 550.dp).fillMaxWidth()
            .glassPanel().padding(horizontal = 13.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AssistChoices(PlacementMode.entries.map { stringResource(it.label) }, mode.ordinal, Modifier.weight(1f)) {
                commit()
                onMode(PlacementMode.entries[it])
            }
            IconButton(onClick = ::dismiss, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Default.Close, stringResource(R.string.close), Modifier.size(20.dp))
            }
        }
        key(obj.id, mode) {
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()).padding(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (mode != PlacementMode.TOOLS) {
                    PlacementControls(
                        obj = obj, transform = transform, options = options, mode = mode, single = single,
                        enabled = enabled, onAutoLay = onAutoLay, onLayOnFace = onLayOnFace,
                        onChange = { if (it != transform) onTransformChanged(it) },
                        onPreview = { next ->
                            if (gestureStart == null) gestureStart = transform
                            onTransformPreview(next)
                        },
                        onFinished = ::commit,
                    )
                } else {
                    Surface(
                        onClick = onChooseFilament, enabled = enabled, shape = RoundedCornerShape(16.dp),
                        color = DuckyPalette.raised, contentColor = DuckyPalette.text,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 15.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(17.dp)
                                    .background(filamentSlotColor(0, listOf(filamentColor)), CircleShape),
                            )
                            Text(
                                stringResource(R.string.filament_tool_summary, filamentSlot + 1, profileLabel(filamentProfile)),
                                Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            Icon(Icons.Default.ExpandMore, null, Modifier.size(18.dp))
                        }
                    }
                    ShortcutRow {
                        ModelShortcut(stringResource(R.string.duplicate_object), Icons.Default.ContentCopy, enabled && canDuplicate, onClick = onDuplicate)
                        ModelShortcut(stringResource(R.string.measure_model), Icons.Default.Straighten, enabled, onClick = onMeasure)
                    }
                    ShortcutRow {
                        ModelShortcut(stringResource(R.string.auto_lay), Icons.Default.AutoFixHigh, enabled && canAutoLay, onClick = onAutoLay)
                        ModelShortcut(stringResource(R.string.lay_on_face), Icons.Default.VerticalAlignBottom, enabled, onClick = onLayOnFace)
                    }
                    ShortcutRow {
                        ModelShortcut(stringResource(R.string.cut_model), Icons.Default.ContentCut, enabled && canEditSingleVolumeModel, onClick = onCut)
                        ModelShortcut(stringResource(R.string.simplify_model), Icons.Default.GridView,
                            enabled && canEditSingleVolumeModel && triangleCount >= MINIMUM_SIMPLIFIABLE_TRIANGLES, onClick = onSimplify)
                    }
                    ShortcutRow {
                        ModelShortcut(stringResource(R.string.split_to_objects), Icons.Default.Layers, enabled && canEditSingleVolumeModel, onClick = onSplit)
                        ModelShortcut(stringResource(R.string.split_to_parts), Icons.Default.Layers, enabled, onClick = onSplitParts)
                    }
                    Spacer(Modifier.height(4.dp))
                    AssistTitle(stringResource(R.string.place_brush))
                    ShortcutRow {
                        ModelShortcut(stringResource(R.string.variable_layer_height), WorkspaceIcons.layers, enabled, onClick = onVariableLayerHeight)
                        ModelShortcut(stringResource(R.string.height_range_modifiers), Icons.Default.Height, enabled, onClick = onHeightRangeModifiers)
                    }
                    ShortcutRow {
                        ModelShortcut(stringResource(R.string.paint_seam), Icons.Default.Brush, enabled, onClick = onSeamPaint)
                        ModelShortcut(stringResource(R.string.manual_brim_ears), Icons.Default.AddBox, enabled, onClick = onBrimEars)
                    }
                    ShortcutRow {
                        ModelShortcut(stringResource(R.string.object_process_settings), WorkspaceIcons.adjust, enabled, onClick = onObjectSettings)
                        ModelShortcut(stringResource(R.string.parts_and_regions_count, auxiliaryVolumeCount),
                            Icons.Default.Layers, enabled && (canAddAuxiliaryVolume || auxiliaryVolumeCount > 0), onClick = onManageAuxiliaryVolumes)
                    }
                    ShortcutRow {
                        TextButton(onClick = { onTransformChanged(ModelTransform()) }, enabled = enabled, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.place_reset_all))
                        }
                        TextButton(onClick = onRemoveModel, enabled = enabled, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.remove_model), color = DuckyPalette.error)
                        }
                    }
                }
            }
        }
    }
}
