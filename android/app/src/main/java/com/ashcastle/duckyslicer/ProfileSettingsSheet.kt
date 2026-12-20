package com.ashcastle.duckyslicer

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class ProfileSettingsKind {
    PRINTER,
    FILAMENT,
    SLICING,
}

internal val LocalSettingsQuery = compositionLocalOf { "" }
internal val LocalDockedProfileEditor = compositionLocalOf { false }
private val LocalBasicSettings = compositionLocalOf<Set<String>?> { null }
internal val FloatListEditorSaver = androidx.compose.runtime.saveable.listSaver<List<Float>, Float>(
    save = { it.toList() }, restore = { it.toList() },
)
internal val CoordinatePairEditorSaver = androidx.compose.runtime.saveable.listSaver<Pair<Float, Float>, Float>(
    save = { listOf(it.first, it.second) },
    restore = { if (it.size == 2) it[0] to it[1] else null },
)
internal const val MAX_GCODE_TEMPLATE_BYTES = 262_144

internal enum class MotionLimitUnit {
    SPEED,
    ACCELERATION,
    JERK,
}

internal data class MotionLimitControl(
    val labelResource: Int,
    val unit: MotionLimitUnit,
    val minimum: Float,
    val defaultMaximum: Float,
    val increment: Float,
    val value: (MachineMotionLimits) -> Float,
    val update: (MachineMotionLimits, Float) -> MachineMotionLimits,
)

internal val SILENT_MOTION_LIMIT_CONTROLS = listOf(
    MotionLimitControl(
        R.string.maximum_x_speed, MotionLimitUnit.SPEED, 1f, 700f, 1f,
        MachineMotionLimits::maxSpeedX,
        { limits, value -> limits.copy(maxSpeedX = value) },
    ),
    MotionLimitControl(
        R.string.maximum_y_speed, MotionLimitUnit.SPEED, 1f, 700f, 1f,
        MachineMotionLimits::maxSpeedY,
        { limits, value -> limits.copy(maxSpeedY = value) },
    ),
    MotionLimitControl(
        R.string.maximum_z_speed, MotionLimitUnit.SPEED, 0.1f, 100f, 0.1f,
        MachineMotionLimits::maxSpeedZ,
        { limits, value -> limits.copy(maxSpeedZ = value) },
    ),
    MotionLimitControl(
        R.string.maximum_e_speed, MotionLimitUnit.SPEED, 1f, 500f, 1f,
        MachineMotionLimits::maxSpeedE,
        { limits, value -> limits.copy(maxSpeedE = value) },
    ),
    MotionLimitControl(
        R.string.maximum_x_acceleration, MotionLimitUnit.ACCELERATION, 1f, 50_000f, 100f,
        MachineMotionLimits::maxAccelerationX,
        { limits, value -> limits.copy(maxAccelerationX = value) },
    ),
    MotionLimitControl(
        R.string.maximum_y_acceleration, MotionLimitUnit.ACCELERATION, 1f, 50_000f, 100f,
        MachineMotionLimits::maxAccelerationY,
        { limits, value -> limits.copy(maxAccelerationY = value) },
    ),
    MotionLimitControl(
        R.string.maximum_z_acceleration, MotionLimitUnit.ACCELERATION, 1f, 50_000f, 50f,
        MachineMotionLimits::maxAccelerationZ,
        { limits, value -> limits.copy(maxAccelerationZ = value) },
    ),
    MotionLimitControl(
        R.string.maximum_e_acceleration, MotionLimitUnit.ACCELERATION, 1f, 50_000f, 50f,
        MachineMotionLimits::maxAccelerationE,
        { limits, value -> limits.copy(maxAccelerationE = value) },
    ),
    MotionLimitControl(
        R.string.maximum_print_acceleration, MotionLimitUnit.ACCELERATION, 1f, 50_000f, 100f,
        MachineMotionLimits::maxAccelerationExtruding,
        { limits, value ->
            limits.copy(
                maxAccelerationExtruding = value,
                maxAccelerationX = max(limits.maxAccelerationX, value),
                maxAccelerationY = max(limits.maxAccelerationY, value),
            )
        },
    ),
    MotionLimitControl(
        R.string.maximum_retracting_acceleration,
        MotionLimitUnit.ACCELERATION,
        1f,
        50_000f,
        100f,
        MachineMotionLimits::maxAccelerationRetracting,
        { limits, value -> limits.copy(maxAccelerationRetracting = value) },
    ),
    MotionLimitControl(
        R.string.maximum_travel_acceleration, MotionLimitUnit.ACCELERATION, 1f, 50_000f, 100f,
        MachineMotionLimits::maxAccelerationTravel,
        { limits, value ->
            limits.copy(
                maxAccelerationTravel = value,
                maxAccelerationX = max(limits.maxAccelerationX, value),
                maxAccelerationY = max(limits.maxAccelerationY, value),
            )
        },
    ),
    MotionLimitControl(
        R.string.maximum_x_jerk, MotionLimitUnit.JERK, 0f, 100f, 0.1f,
        MachineMotionLimits::maxJerkX,
        { limits, value -> limits.copy(maxJerkX = value) },
    ),
    MotionLimitControl(
        R.string.maximum_y_jerk, MotionLimitUnit.JERK, 0f, 100f, 0.1f,
        MachineMotionLimits::maxJerkY,
        { limits, value -> limits.copy(maxJerkY = value) },
    ),
    MotionLimitControl(
        R.string.maximum_z_jerk, MotionLimitUnit.JERK, 0f, 20f, 0.1f,
        MachineMotionLimits::maxJerkZ,
        { limits, value -> limits.copy(maxJerkZ = value) },
    ),
    MotionLimitControl(
        R.string.maximum_e_jerk, MotionLimitUnit.JERK, 0f, 100f, 0.1f,
        MachineMotionLimits::maxJerkE,
        { limits, value -> limits.copy(maxJerkE = value) },
    ),
)

@Composable
internal fun settingMatchesQuery(label: String): Boolean {
    val query = LocalSettingsQuery.current
    if (query.isNotBlank()) LocalSettingSearch.current?.let { return it.matches(label) }
    return settingVisible(query, label, LocalBasicSettings.current)
}

internal fun settingVisible(query: String, label: String, basicLabels: Set<String>?): Boolean =
    (query.isNotBlank() || basicLabels == null || label in basicLabels) && settingQueryMatches(query, label)

internal fun settingQueryMatches(query: String, label: String): Boolean {
    return query.isBlank() || ProfileSearchTerms(query).matches(label)
}

internal fun SliceOptions.withPrintSequenceSelection(sequence: String): SliceOptions = copy(
    printSequence = sequence,
    gcodeSettings = if (sequence == "by object" && gcodeSettings.timelapseType == "smooth") {
        gcodeSettings.copy(timelapseType = "traditional")
    } else {
        gcodeSettings
    },
)

internal fun SliceOptions.withTimelapseSelection(type: String): SliceOptions = copy(
    printSequence = if (type == "smooth") "by layer" else printSequence,
    wipeTowerEnabled = wipeTowerEnabled || type == "smooth",
    gcodeSettings = gcodeSettings.copy(timelapseType = type),
)

internal fun BuildPlateType.labelResource(): Int = when (this) {
    BuildPlateType.TEXTURED_PEI -> R.string.textured_pei_plate
    BuildPlateType.HIGH_TEMP -> R.string.high_temp_plate
    BuildPlateType.ENGINEERING -> R.string.engineering_plate
    BuildPlateType.COOL -> R.string.cool_plate
    BuildPlateType.TEXTURED_COOL -> R.string.textured_cool_plate
    BuildPlateType.SUPER_TACK -> R.string.super_tack_plate
    BuildPlateType.GRAPHIC_EFFECT -> R.string.graphic_effect_plate
}

internal data class ProfileEditSession(
    val opening: SliceOptions,
    val working: SliceOptions = opening,
) {
    val isDirty: Boolean get() = working != opening

    fun update(options: SliceOptions): ProfileEditSession = copy(working = options)

    fun revert(): ProfileEditSession = copy(working = opening)

    fun applied(): ProfileEditSession = copy(opening = working)

    fun saved(result: ProfileEditorSaveApplied): ProfileEditSession = when {
        working == result.source -> ProfileEditSession(result.saved)
        opening == result.previous -> copy(opening = result.saved)
        else -> this
    }
}

internal data class ProfileEditorSaveApplied(
    val id: Long,
    val scope: String,
    val previous: SliceOptions,
    val source: SliceOptions,
    val saved: SliceOptions,
)

internal data class ProfileEditorState(
    val kind: ProfileSettingsKind,
    val session: ProfileEditSession,
)

internal class ProfileEditorDraft {
    var editor by mutableStateOf<ProfileEditorState?>(null)
    var visible by mutableStateOf(false)

    fun open(kind: ProfileSettingsKind, options: SliceOptions) {
        val retained = editor?.session?.takeIf { it.isDirty }
        editor = ProfileEditorState(kind, retained ?: ProfileEditSession(options))
        visible = true
    }

    fun dismiss() { visible = false }
}

internal enum class SlicingSettingsSection(val titleResource: Int) {
    QUALITY(R.string.quality),
    STRENGTH(R.string.strength),
    SPEED(R.string.speed),
    SUPPORT(R.string.supports),
    OTHERS(R.string.others),
}

@Composable
internal fun ProfileSettings(
    draftScope: String = "",
    compact: Boolean = false,
    floating: Boolean = false,
    shortcut: ProfileShortcut? = null,
    onAdvisor: (() -> Unit)? = null,
    advisorEnabled: Boolean = false,
    options: SliceOptions,
    catalog: ProfileCatalog,
    bundledCatalogUnavailable: Boolean,
    recents: ProfileRecents,
    enabled: Boolean,
    completedSave: ProfileEditorSaveApplied? = null,
    onEditorVisibilityChanged: (Boolean) -> Unit = {},
    onOptionsChanged: (SliceOptions) -> Unit,
    onSavePrinter: (String, SliceOptions) -> Unit,
    onSaveFilament: (String, SliceOptions, Int) -> Unit,
    onSaveSlicing: (String, SliceOptions) -> Unit,
    onUpdatePrinter: (String, SliceOptions) -> Unit,
    onUpdateFilament: (String, SliceOptions, Int) -> Unit,
    onUpdateSlicing: (String, SliceOptions) -> Unit,
    onRenamePrinter: (String, String, SliceOptions) -> Unit,
    onRenameFilament: (String, String, SliceOptions) -> Unit,
    onRenameSlicing: (String, String, SliceOptions) -> Unit,
    onDeletePrinter: (String) -> Unit,
    onDeleteFilament: (String) -> Unit,
    onDeleteSlicing: (String) -> Unit,
) {
    val context = LocalContext.current
    val draftPreferences = remember(context) { context.getSharedPreferences("profile-editor-draft", 0) }
    val editorModel = remember(draftScope) { ProfileEditorDraft() }
    var openEditorScope by rememberSaveable { mutableStateOf<String?>(null) }
    var openEditorKind by rememberSaveable { mutableStateOf<String?>(null) }
    val draftKey = "draft:$draftScope"
    LaunchedEffect(draftScope, options, openEditorScope, openEditorKind) {
        if (editorModel.editor == null) {
            editorModel.editor = restoreProfileDraft(draftPreferences.getString(draftKey, null), options)
        }
        if (openEditorScope == draftScope && !editorModel.visible) {
            ProfileSettingsKind.entries.firstOrNull { it.name == openEditorKind }?.let {
                editorModel.open(it, options)
            }
        }
    }
    var editor by editorModel::editor
    val history = remember(editorModel) { ProfileEditHistory() }
    val form = remember(editorModel) { ProfileFormState() }
    val editorQuery = rememberSaveable(draftScope) { mutableStateOf("") }
    val editorFocus = rememberSaveable(draftScope) { mutableStateOf<String?>(null) }
    val editorSlot = rememberSaveable(draftScope) { mutableStateOf(0) }
    val validation = rememberProfileDraftCheck(draftPreferences, draftScope, editorModel)
    LaunchedEffect(editorModel.visible) { onEditorVisibilityChanged(editorModel.visible) }
    LaunchedEffect(completedSave?.id) {
        completedSave?.takeIf { it.scope == draftScope }?.let { result ->
            editor = editor?.let {
                val saved = it.session.saved(result)
                if (saved != it.session) history.clear()
                it.copy(session = saved)
            }
        }
    }
    LaunchedEffect(options, editorModel) {
        val state = editor
        if (state != null && !state.session.isDirty && state.session.opening != options) {
            editor = state.copy(session = ProfileEditSession(options))
            history.clear()
        }
    }
    var expansionChoice by rememberSaveable(compact) { mutableStateOf<Boolean?>(null) }
    val expanded = expansionChoice ?: !compact

    fun open(kind: ProfileSettingsKind) {
        openEditorScope = draftScope
        openEditorKind = kind.name
        editorModel.open(kind, options)
    }

    val requested = shortcut?.requested
    LaunchedEffect(requested, enabled) {
        if (enabled && requested != null) {
            editorQuery.value = shortcut.setting.takeIf { it != 0 }?.let(context::getString).orEmpty()
            editorFocus.value = editorQuery.value.takeIf { it.isNotBlank() }
            shortcut.setting = 0
            shortcut.requested = null
            open(requested)
        }
    }

    fun dismissEditor() {
        editorQuery.value = ""
        editorFocus.value = null
        editorSlot.value = 0
        openEditorScope = null
        openEditorKind = null
        editorModel.dismiss()
    }

    fun updateEditor(next: SliceOptions) {
        val active = editor ?: return
        if (active.session.working == next) return
        history.record(active.session.working)
        editor = active.copy(session = active.session.update(next))
    }

    fun stepHistory(undo: Boolean) {
        val active = editor ?: return
        val current = active.session.working
        val next = if (undo) history.undo(current) else history.redo(current)
        form.resetInputs()
        editor = active.copy(session = active.session.update(next))
    }

    fun revertEditor() {
        form.resetInputs()
        editor?.let { updateEditor(it.session.opening) }
    }

    fun applyEditor() {
        if (!enabled || form.invalidLabel != null || validation?.valid != true) return
        editor = editor?.let {
            onOptionsChanged(it.session.working)
            history.clear()
            it.copy(session = it.session.applied())
        }
    }


    if (!LocalDockedProfileEditor.current || !editorModel.visible) {
        val profileState = stringResource(
            if (expanded) R.string.expanded_state else R.string.collapsed_state,
        )
        val summaryOnly = compact && !expanded
        val panel = if (floating && expanded) {
            Modifier.glassPanel().padding(horizontal = 18.dp, vertical = 8.dp)
        } else Modifier
        Column(Modifier.fillMaxWidth().animateContentSize().then(panel)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = { expansionChoice = !expanded },
                    modifier = Modifier.weight(1f).semantics { stateDescription = profileState },
                    color = if (summaryOnly) DuckyPalette.glassPanel else Color.Transparent,
                    shape = RoundedCornerShape(24.dp),
                    contentColor = DuckyPalette.text,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .padding(horizontal = if (summaryOnly) 14.dp else 0.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (summaryOnly) {
                            val slots = options.resolvedFilamentSlots()
                            val filament = if (slots.size == 1) {
                                profileLabel(options.filamentProfile)
                            } else {
                                stringResource(R.string.filament_slots_summary, slots.size, options.printerProfile.extruderCount)
                            }
                            val largeText = LocalDensity.current.fontScale > 1.3f
                            Icon(Icons.Default.Edit, null, Modifier.size(16.dp), tint = DuckyPalette.accent)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.value_open_profiles), color = DuckyPalette.accent,
                                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                if (largeText) "" else listOf(
                                    profileLabel(options.printerProfile),
                                    filament,
                                    stringResource(R.string.millimeters_value_precise, options.layerHeight),
                                ).joinToString(" · "),
                                modifier = Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(6.dp))
                        } else {
                            Text(
                                stringResource(R.string.profiles),
                                modifier = Modifier.weight(1f).semantics { heading() },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (editor?.session?.isDirty == true && !editorModel.visible) {
                            Text(
                                stringResource(R.string.profile_unapplied),
                                modifier = Modifier.padding(horizontal = 6.dp),
                                color = DuckyPalette.accent,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Icon(
                            if (expanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = DuckyPalette.textMuted,
                        )
                    }
                }
                if (onAdvisor != null) AdvisorButton(enabled && advisorEnabled, onAdvisor)
            }
            if (bundledCatalogUnavailable) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = DuckyPalette.accent.copy(alpha = 0.14f),
                    contentColor = DuckyPalette.warning,
                ) {
                    Text(
                        stringResource(R.string.profile_catalog_unavailable),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (expanded) {
                // The bundled names already include their nozzle or layer height.
                val printer = options.printerProfile
                val quality = options.quality
                ProfileRow(
                    icon = Icons.Outlined.Print,
                    title = stringResource(R.string.printer_profile),
                    summary = if (printer.nozzleDiameter == options.nozzleDiameter &&
                        PrinterProfile.builtIns.any { it.id == printer.id }
                    ) {
                        stringResource(
                            R.string.printer_bed_summary,
                            profileLabel(printer),
                            options.bedSizeX.roundToInt(),
                            options.bedSizeY.roundToInt(),
                        )
                    } else {
                        stringResource(
                            R.string.printer_profile_summary,
                            profileLabel(printer),
                            options.bedSizeX.roundToInt(),
                            options.bedSizeY.roundToInt(),
                            options.nozzleDiameter,
                        )
                    },
                    enabled = enabled,
                    onClick = { open(ProfileSettingsKind.PRINTER) },
                )
                HorizontalDivider(Modifier.padding(start = 36.dp), color = DuckyPalette.hairline)
                ProfileRow(
                    icon = Icons.Outlined.ColorLens,
                    title = stringResource(R.string.filament_profile),
                    summary = if (options.resolvedFilamentSlots().size == 1) {
                        stringResource(
                            R.string.filament_profile_summary,
                            profileLabel(options.filamentProfile),
                            options.nozzleTemp,
                            options.bedTemp,
                        )
                    } else {
                        stringResource(
                            R.string.filament_slots_summary,
                            options.resolvedFilamentSlots().size,
                            options.printerProfile.extruderCount,
                        )
                    },
                    enabled = enabled,
                    onClick = { open(ProfileSettingsKind.FILAMENT) },
                )
                HorizontalDivider(Modifier.padding(start = 36.dp), color = DuckyPalette.hairline)
                ProfileRow(
                    icon = Icons.Outlined.Layers,
                    title = stringResource(R.string.slicing_profile),
                    summary = run {
                        val builtInHeight = quality.layerHeightMm == options.layerHeight &&
                            QualityProfile.builtIns.any { it.id == quality.id }
                        val percent = options.fillDensity * 100f
                        val rounded = percent.roundToInt()
                        val precise = kotlin.math.abs(percent - rounded) > 0.0001f ||
                            kotlin.math.abs(options.layerHeight * 100 - (options.layerHeight * 100).roundToInt()) > 0.0001f
                        if (precise) {
                            val fmt = java.text.NumberFormat.getNumberInstance(LocalConfiguration.current.locales[0])
                            val height = if (builtInHeight) "" else " · " + fmt.format(options.layerHeight) + " mm"
                            profileLabel(quality) + height + " · " + stringResource(R.string.infill) + " " + fmt.format(percent) + "%"
                        } else if (builtInHeight) {
                            stringResource(R.string.quality_infill_summary, profileLabel(quality), rounded)
                        } else {
                            stringResource(R.string.slicing_profile_summary, profileLabel(quality), options.layerHeight, rounded)
                        }
                    },
                    enabled = enabled,
                    onClick = { open(ProfileSettingsKind.SLICING) },
                )
            }
        }
    }
    val activeEditor = editor.takeIf { editorModel.visible } ?: return
    val working = activeEditor.session.working
    val namesInUse = remember(catalog, activeEditor.kind) {
        val names = when (activeEditor.kind) {
            ProfileSettingsKind.PRINTER -> catalog.printers.filterNot { it.builtIn }.map { it.name }
            ProfileSettingsKind.FILAMENT -> catalog.filaments.filterNot { it.builtIn }.map { it.name }
            ProfileSettingsKind.SLICING -> catalog.slicing.filterNot { it.builtIn }.map { it.name }
        }
        names.mapTo(HashSet()) { it.trim().lowercase(Locale.ROOT) }
    }
    val externalChange = activeEditor.session.isDirty && activeEditor.session.opening != options
    if (externalChange) {
        AlertDialog(
            onDismissRequest = ::dismissEditor,
            title = { Text(stringResource(R.string.profile_project_changed)) },
            text = { Text(stringResource(R.string.profile_project_changed_detail)) },
            confirmButton = {
                TextButton(onClick = {
                    history.clear()
                    form.resetInputs()
                    editor = activeEditor.copy(session = ProfileEditSession(options, working))
                }) { Text(stringResource(R.string.profile_compare_draft)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    history.clear()
                    form.resetInputs()
                    editor = activeEditor.copy(session = ProfileEditSession(options))
                }) { Text(stringResource(R.string.profile_use_project)) }
            },
        )
        return
    }
    val tools = ProfileEditorTools(
        activeEditor, history, form, validation, namesInUse, enabled,
        query = editorQuery,
        focusedLabel = editorFocus,
        filamentSlot = editorSlot,
        switchEditor = { kind ->
            editorFocus.value = null
            open(kind)
        },
        undo = { stepHistory(true) },
        redo = { stepHistory(false) },
        edit = ::updateEditor,
    )
    CompositionLocalProvider(LocalProfileEditorTools provides tools) {
        when (activeEditor.kind) {
            ProfileSettingsKind.PRINTER -> PrinterSettingsSheet(
                options = activeEditor.session.working,
                profiles = catalog.printers,
                recentIds = recents.printerIds,
                onProfileSelected = { printer ->
                    updateEditor(activeEditor.session.working.selectPrinter(printer, catalog))
                },
                onOptionsChanged = ::updateEditor,
                onSave = { name, staged ->
                    onSavePrinter(name, staged)
                },
                onUpdate = { staged ->
                    onUpdatePrinter(staged.printerProfile.id, staged)
                },
                onRename = { profile, name ->
                    onRenamePrinter(profile.id, name, activeEditor.session.working)
                },
                onDelete = onDeletePrinter,
                dirty = activeEditor.session.isDirty,
                onRevert = ::revertEditor,
                onApply = ::applyEditor,
                onDismiss = ::dismissEditor,
            )

            ProfileSettingsKind.FILAMENT -> FilamentSettingsSheet(
                options = activeEditor.session.working,
                recentIds = recents.filamentIds,
                profiles = remember(
                    catalog.filaments, working.filamentProfile.id, working.printerProfile.name, working.quality.name,
                ) {
                    catalog.filaments.filter {
                        it.id == working.filamentProfile.id ||
                            (it.compatiblePrinters.matchesPrinter(working.printerProfile) &&
                                it.compatiblePrints.matchesQuality(working.quality))
                    }
                },
                onOptionsChanged = ::updateEditor,
                onSave = { name, staged, slot ->
                    onSaveFilament(name, staged, slot)
                },
                onUpdate = { staged, slot ->
                    onUpdateFilament(
                        staged.resolvedFilamentSlots()[slot].id,
                        staged,
                        slot,
                    )
                },
                onRename = { profile, name ->
                    onRenameFilament(profile.id, name, activeEditor.session.working)
                },
                onDelete = onDeleteFilament,
                dirty = activeEditor.session.isDirty,
                onRevert = ::revertEditor,
                onApply = ::applyEditor,
                onDismiss = ::dismissEditor,
            )

            ProfileSettingsKind.SLICING -> SlicingSettingsSheet(
                options = activeEditor.session.working,
                catalog = catalog,
                recentIds = recents.slicingIds,
                profiles = remember(
                    catalog.slicing, working.quality.id, working.nozzleDiameter, working.printerProfile.name,
                ) {
                    catalog.slicing.filter {
                        it.id == working.quality.id ||
                            (abs(it.nozzleDiameter - working.nozzleDiameter) < 0.05f &&
                                it.compatiblePrinters.matchesPrinter(working.printerProfile))
                    }
                },
                onOptionsChanged = ::updateEditor,
                onSave = { name, staged ->
                    onSaveSlicing(name, staged)
                },
                onUpdate = { staged ->
                    onUpdateSlicing(staged.quality.id, staged)
                },
                onRename = { profile, name ->
                    onRenameSlicing(profile.id, name, activeEditor.session.working)
                },
                onDelete = onDeleteSlicing,
                dirty = activeEditor.session.isDirty,
                onRevert = ::revertEditor,
                onApply = ::applyEditor,
                onDismiss = ::dismissEditor,
            )

        }
    }
}

@Composable
private fun ProfileRow(
    icon: ImageVector,
    title: String,
    summary: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val editDetailsLabel = stringResource(R.string.edit_details)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(
                enabled = enabled,
                onClickLabel = editDetailsLabel,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = DuckyPalette.textMuted)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(summary, color = DuckyPalette.textMuted, style = MaterialTheme.typography.bodySmall)
        }
        val tint = if (enabled) DuckyPalette.accent else DuckyPalette.textMuted
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.value_edit), color = tint, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.width(5.dp))
        Icon(Icons.Default.Edit, null, Modifier.size(16.dp), tint = tint)
    }
}

@Composable
private fun SlicingSettingsSheet(
    options: SliceOptions,
    catalog: ProfileCatalog,
    profiles: List<QualityProfile>,
    recentIds: List<String>,
    onOptionsChanged: (SliceOptions) -> Unit,
    onSave: (String, SliceOptions) -> Unit,
    onUpdate: (SliceOptions) -> Unit,
    onRename: (QualityProfile, String) -> Unit,
    onDelete: (String) -> Unit,
    dirty: Boolean,
    onRevert: () -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedSection by rememberSaveable { mutableStateOf(SlicingSettingsSection.QUALITY) }
    var profilesOpen by rememberSaveable { mutableStateOf(false) }
    var settingsQuery by rememberProfileQuery()
    SettingsSheet(
        title = stringResource(R.string.slicing_profile),
        onDismiss = onDismiss,
        scrollKey = selectedSection,
        dirty = dirty,
        onRevert = onRevert,
        onApply = onApply,
        settingQuery = settingsQuery,
        onSettingQueryChanged = { settingsQuery = it },
        header = {
            CurrentProfileButton(
                profile = profileLabel(options.quality),
                onClick = { profilesOpen = true },
                onSave = { name -> onSave(name, options) },
            )
            UpdateProfileButton(
                visible = !options.quality.builtIn,
                onUpdate = { onUpdate(options) },
                onDismiss = onDismiss,
            )
        },
        tabs = {
            if (settingsQuery.isBlank()) {
                SlicingSettingsTabs(
                    selected = selectedSection,
                    onSelected = { selectedSection = it },
                )
            }
        },
    ) {
        val layerRange = options.profileLayerRange
        val firstLayerRange = options.profileFirstLayerRange
        val minimumLineWidth = 0f
        val maximumLineWidth = listOf(
            options.nozzleDiameter * 2f,
            options.outerWallLineWidth,
            options.innerWallLineWidth,
            options.topSurfaceLineWidth,
            options.sparseInfillLineWidth,
            options.internalSolidInfillLineWidth,
            options.supportLineWidth,
            options.initialLayerLineWidth,
        ).maxOrNull() ?: options.nozzleDiameter * 2f
        val lineWidthSteps = ((maximumLineWidth - minimumLineWidth) / 0.01f).roundToInt().coerceAtLeast(2) - 1
        val maximumFeatureSpeed = listOf(
            500f,
            options.printSpeed,
            options.innerWallSpeed,
            options.sparseInfillSpeed,
            options.internalSolidInfillSpeed,
            options.topSurfaceSpeed,
            options.supportSpeed,
            options.bridgeSpeed,
            options.gapInfillSpeed,
            options.firstLayerInfillSpeed,
            options.supportInterfaceSpeed,
        ).maxOrNull() ?: 500f
        val featureSpeedSteps = maximumFeatureSpeed.roundToInt().coerceAtLeast(2) - 2
        val maximumFlowRatio = listOf(
            1.5f,
            options.bridgeFlowRatio,
            options.internalBridgeFlowRatio,
            options.topSurfaceFlowRatio,
            options.bottomSurfaceFlowRatio,
        ).maxOrNull() ?: 1.5f
        val flowRatioSteps = ((maximumFlowRatio - 0.5f) / 0.01f).roundToInt().coerceAtLeast(2) - 1
        val minimumPrintFlowRatio = minOf(0.8f, options.printFlowRatio)
        val maximumPrintFlowRatio = maxOf(1.2f, options.printFlowRatio)
        val printFlowRatioSteps = (
            (maximumPrintFlowRatio - minimumPrintFlowRatio) / 0.01f
        ).roundToInt().coerceAtLeast(2) - 1
        val maximumFeatureAcceleration = listOf(
            20_000f,
            options.defaultAcceleration,
            options.outerWallAcceleration,
            options.innerWallAcceleration,
            options.topSurfaceAcceleration,
            options.travelAcceleration,
            options.firstLayerAcceleration,
            options.firstLayerTravelAcceleration.takeUnless { options.firstLayerTravelAccelerationPercent } ?: 0f,
        ).maxOrNull() ?: 20_000f
        val featureAccelerationSteps = (maximumFeatureAcceleration / 100f).roundToInt().coerceAtLeast(2) - 1
        val maximumFeatureJerk = listOf(
            30f,
            options.defaultJerk,
            options.outerWallJerk,
            options.innerWallJerk,
            options.topSurfaceJerk,
            options.infillJerk,
            options.firstLayerJerk,
            options.travelJerk,
        ).maxOrNull() ?: 30f
        val featureJerkSteps = (maximumFeatureJerk / 0.5f).roundToInt().coerceAtLeast(2) - 1
        val maximumFilamentSlot = options.resolvedFilamentSlots().size.coerceIn(1, MAX_FILAMENT_SLOTS)
        val supportAvailability = options.supportSettingsAvailability()
        val isSearchingSettings = settingsQuery.isNotBlank()
        val supportWidthForLimits = options.supportLineWidth.takeIf { it > 0f } ?: options.nozzleDiameter
        val minimumOrganicTipDiameter = minimumOrganicTreeTipDiameter(supportWidthForLimits)
        val minimumOrganicBranchDiameter = minimumOrganicTreeBranchDiameter(
            supportWidthForLimits,
            options.treeSupportTipDiameter,
        )
        val maximumOrganicTipDiameter = max(
            10f,
            max(options.treeSupportTipDiameter, minimumOrganicTipDiameter),
        )
        val maximumOrganicBranchDiameter = max(
            10f,
            max(options.treeSupportOrganicBranchDiameter, minimumOrganicBranchDiameter),
        )
        val renderedSections = if (settingsQuery.isBlank()) {
            listOf(selectedSection)
        } else {
            SlicingSettingsSection.entries
        }
        renderedSections.forEach { renderedSection ->
            when (renderedSection) {
            SlicingSettingsSection.QUALITY -> SlicingPage(renderedSection) {
                SettingsGroupTitle(stringResource(R.string.quality))
                BundledHeightNotice(options)
                SettingSlider(
                    label = stringResource(R.string.layer_height),
                    valueText = stringResource(R.string.millimeters_value_precise, options.layerHeight),
                    value = options.layerHeight,
                    range = layerRange,
                    steps = layerRange.heightSteps(),
                    onValueChange = { onOptionsChanged(options.copy(layerHeight = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.first_layer_height),
                    valueText = stringResource(R.string.millimeters_value_precise, options.firstLayerHeight),
                    value = options.firstLayerHeight,
                    range = firstLayerRange,
                    steps = firstLayerRange.heightSteps(),
                    onValueChange = { onOptionsChanged(options.copy(firstLayerHeight = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.initial_layer_line_width),
                    valueText = if (options.initialLayerLineWidth == 0f) stringResource(R.string.automatic_layer_height)
                        else stringResource(R.string.millimeters_value_precise, options.initialLayerLineWidth),
                    value = options.initialLayerLineWidth,
                    range = minimumLineWidth..maximumLineWidth,
                    steps = lineWidthSteps,
                    onValueChange = { onOptionsChanged(options.copy(initialLayerLineWidth = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.walls),
                    valueText = options.perimeters.toString(),
                    value = options.perimeters.toFloat(),
                    range = 0f..20f,
                    steps = 19,
                    whole = true,
                    onValueChange = { onOptionsChanged(options.copy(perimeters = it.roundToInt())) },
                )
                SettingSlider(
                    label = stringResource(R.string.outer_wall_width),
                    valueText = if (options.outerWallLineWidth == 0f) stringResource(R.string.automatic_layer_height)
                        else stringResource(R.string.millimeters_value_precise, options.outerWallLineWidth),
                    value = options.outerWallLineWidth,
                    range = minimumLineWidth..maximumLineWidth,
                    steps = lineWidthSteps,
                    onValueChange = { onOptionsChanged(options.copy(outerWallLineWidth = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.inner_wall_width),
                    valueText = if (options.innerWallLineWidth == 0f) stringResource(R.string.automatic_layer_height)
                        else stringResource(R.string.millimeters_value_precise, options.innerWallLineWidth),
                    value = options.innerWallLineWidth,
                    range = minimumLineWidth..maximumLineWidth,
                    steps = lineWidthSteps,
                    onValueChange = { onOptionsChanged(options.copy(innerWallLineWidth = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.top_surface_width),
                    valueText = if (options.topSurfaceLineWidth == 0f) stringResource(R.string.automatic_layer_height)
                        else stringResource(R.string.millimeters_value_precise, options.topSurfaceLineWidth),
                    value = options.topSurfaceLineWidth,
                    range = minimumLineWidth..maximumLineWidth,
                    steps = lineWidthSteps,
                    onValueChange = { onOptionsChanged(options.copy(topSurfaceLineWidth = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.internal_solid_infill_width),
                    valueText = if (options.internalSolidInfillLineWidth == 0f) stringResource(R.string.automatic_layer_height)
                        else stringResource(R.string.millimeters_value_precise, options.internalSolidInfillLineWidth),
                    value = options.internalSolidInfillLineWidth,
                    range = minimumLineWidth..maximumLineWidth,
                    steps = lineWidthSteps,
                    onValueChange = { onOptionsChanged(options.copy(internalSolidInfillLineWidth = it)) },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.wall_generator),
                    entries = listOf("arachne", "classic"),
                    selected = options.wallGenerator,
                    optionLabel = {
                        stringResource(
                            if (it == "classic") R.string.wall_generator_classic
                            else R.string.wall_generator_arachne,
                        )
                    },
                    onSelected = { onOptionsChanged(options.copy(wallGenerator = it)) },
                )
                if (options.wallGenerator == "arachne" || settingsQuery.isNotBlank()) {
                    SettingSlider(
                        label = stringResource(R.string.wall_transition_length),
                        valueText = stringResource(R.string.percent_value, options.wallTransitionLength.roundToInt()),
                        value = options.wallTransitionLength,
                        range = 0f..200f,
                        steps = 39,
                        onValueChange = { onOptionsChanged(options.copy(wallTransitionLength = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.wall_transition_filter),
                        valueText = stringResource(R.string.percent_value, options.wallTransitionFilterDeviation.roundToInt()),
                        value = options.wallTransitionFilterDeviation,
                        range = 0f..100f,
                        steps = 19,
                        onValueChange = { onOptionsChanged(options.copy(wallTransitionFilterDeviation = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.wall_transition_angle),
                        valueText = stringResource(R.string.degrees_value, options.wallTransitionAngle),
                        value = options.wallTransitionAngle,
                        range = 1f..59f,
                        steps = 57,
                        onValueChange = { onOptionsChanged(options.copy(wallTransitionAngle = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.wall_distribution_count),
                        valueText = options.wallDistributionCount.toString(),
                        value = options.wallDistributionCount.toFloat(),
                        range = 1f..10f,
                        steps = 8,
                        whole = true,
                        onValueChange = { onOptionsChanged(options.copy(wallDistributionCount = it.roundToInt())) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.minimum_feature_size),
                        valueText = stringResource(R.string.percent_value, options.minimumFeatureSize.roundToInt()),
                        value = options.minimumFeatureSize,
                        range = 0f..100f,
                        steps = 19,
                        onValueChange = { onOptionsChanged(options.copy(minimumFeatureSize = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.minimum_wall_width),
                        valueText = stringResource(
                            R.string.percent_value,
                            options.precision.minimumWallWidth.roundToInt(),
                        ),
                        value = options.precision.minimumWallWidth,
                        range = 0f..200f,
                        steps = 199,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    precision = options.precision.copy(
                                        minimumWallWidth = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.first_layer_minimum_wall_width),
                        valueText = stringResource(
                            R.string.percent_value,
                            options.precision.firstLayerMinimumWallWidth.roundToInt(),
                        ),
                        value = options.precision.firstLayerMinimumWallWidth,
                        range = 0f..200f,
                        steps = 199,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    precision = options.precision.copy(
                                        firstLayerMinimumWallWidth = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.minimum_wall_length),
                        valueText = stringResource(R.string.flow_ratio_value, options.minimumWallLengthFactor),
                        value = options.minimumWallLengthFactor,
                        range = 0f..2f,
                        steps = 39,
                        onValueChange = {
                            onOptionsChanged(options.copy(minimumWallLengthFactor = it))
                        },
                    )
                }
                SettingChoices(
                    settingLabel = stringResource(R.string.wall_order),
                    entries = listOf("inner-outer", "outer-inner", "inner-outer-inner"),
                    selected = options.wallSequence,
                    optionLabel = {
                        stringResource(
                            when (it) {
                                "outer-inner" -> R.string.wall_order_outer_inner
                                "inner-outer-inner" -> R.string.wall_order_inner_outer_inner
                                else -> R.string.wall_order_inner_outer
                            },
                        )
                    },
                    onSelected = { onOptionsChanged(options.copy(wallSequence = it)) },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.wall_direction),
                    entries = listOf("auto", "ccw", "cw"),
                    selected = options.wallDirection,
                    optionLabel = {
                        stringResource(
                            when (it) {
                                "ccw" -> R.string.wall_direction_counter_clockwise
                                "cw" -> R.string.wall_direction_clockwise
                                else -> R.string.wall_direction_auto
                            },
                        )
                    },
                    onSelected = { onOptionsChanged(options.copy(wallDirection = it)) },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.seam_position),
                    entries = listOf("aligned", "nearest", "back", "random"),
                    selected = options.seamPosition,
                    optionLabel = { enumLabel(it) },
                    onSelected = { onOptionsChanged(options.copy(seamPosition = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.staggered_inner_seams),
                    checked = options.staggeredInnerSeams,
                    onCheckedChange = { onOptionsChanged(options.copy(staggeredInnerSeams = it)) },
                )
                LengthOrPercentSetting(
                    label = stringResource(R.string.seam_gap),
                    value = options.seamGap,
                    percent = options.seamGapPercent,
                    maximumAbsolute = 10f,
                    maximumPercent = 100f,
                    onValueChange = { onOptionsChanged(options.copy(seamGap = it)) },
                    onPercentChange = { selectedPercent, adjustedValue ->
                        onOptionsChanged(options.copy(seamGap = adjustedValue, seamGapPercent = selectedPercent))
                    },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.scarf_joint_seam),
                    entries = listOf("none", "external", "all"),
                    selected = options.scarfSeam.type,
                    optionLabel = {
                        stringResource(
                            when (it) {
                                "external" -> R.string.scarf_contour
                                "all" -> R.string.scarf_contour_and_hole
                                else -> R.string.scarf_none
                            },
                        )
                    },
                    onSelected = {
                        onOptionsChanged(options.copy(scarfSeam = options.scarfSeam.copy(type = it)))
                    },
                )
                if (options.scarfSeam.type != "none" || settingsQuery.isNotBlank()) {
                    SettingsSwitch(
                        label = stringResource(R.string.conditional_scarf_joint),
                        checked = options.scarfSeam.conditional,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(scarfSeam = options.scarfSeam.copy(conditional = it)),
                            )
                        },
                    )
                    if (options.scarfSeam.conditional || settingsQuery.isNotBlank()) {
                        SettingSlider(
                            label = stringResource(R.string.scarf_angle_threshold),
                            valueText = stringResource(
                                R.string.degrees_value,
                                options.scarfSeam.angleThreshold.toFloat(),
                            ),
                            value = options.scarfSeam.angleThreshold.toFloat(),
                            range = 0f..180f,
                            steps = 179,
                            enabled = options.scarfSeam.type != "none" && options.scarfSeam.conditional,
                            gate = if (options.scarfSeam.type == "none") {
                                SettingGate(R.string.value_locked_scarf_mode, R.string.scarf_joint_seam)
                            } else SettingGate(R.string.value_locked_scarf, R.string.conditional_scarf_joint),
                            whole = true,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        scarfSeam = options.scarfSeam.copy(
                                            angleThreshold = it.roundToInt(),
                                        ),
                                    ),
                                )
                            },
                        )
                        SettingSlider(
                            label = stringResource(R.string.scarf_overhang_threshold),
                            valueText = stringResource(
                                R.string.percent_value,
                                options.scarfSeam.overhangThreshold.roundToInt(),
                            ),
                            value = options.scarfSeam.overhangThreshold,
                            range = 0f..100f,
                            steps = 99,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        scarfSeam = options.scarfSeam.copy(
                                            overhangThreshold = it,
                                        ),
                                    ),
                                )
                            },
                        )
                    }
                    OverhangSpeedSetting(
                        label = stringResource(R.string.scarf_joint_speed),
                        value = options.scarfSeam.speed,
                        percent = options.scarfSeam.speedPercent,
                        maximumAbsolute = 700f,
                        maximumPercent = 300f,
                        onValueChange = {
                            onOptionsChanged(options.copy(scarfSeam = options.scarfSeam.copy(speed = it)))
                        },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(
                                options.copy(
                                    scarfSeam = options.scarfSeam.copy(
                                        speed = adjustedValue,
                                        speedPercent = selectedPercent,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.scarf_joint_flow_ratio),
                        valueText = String.format(Locale.ROOT, "%.2f", options.scarfSeam.flowRatio),
                        value = options.scarfSeam.flowRatio,
                        range = 0f..2f,
                        steps = 199,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    scarfSeam = options.scarfSeam.copy(
                                        flowRatio = it,
                                    ),
                                ),
                            )
                        },
                    )
                    LengthOrPercentSetting(
                        label = stringResource(R.string.scarf_start_height),
                        value = options.scarfSeam.startHeight,
                        percent = options.scarfSeam.startHeightPercent,
                        maximumAbsolute = 10f,
                        maximumPercent = 100f,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(scarfSeam = options.scarfSeam.copy(startHeight = it)),
                            )
                        },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(
                                options.copy(
                                    scarfSeam = options.scarfSeam.copy(
                                        startHeight = adjustedValue,
                                        startHeightPercent = selectedPercent,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingsSwitch(
                        label = stringResource(R.string.scarf_entire_wall),
                        checked = options.scarfSeam.entireLoop,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(scarfSeam = options.scarfSeam.copy(entireLoop = it)),
                            )
                        },
                    )
                    if (!options.scarfSeam.entireLoop || settingsQuery.isNotBlank()) {
                        SettingSlider(
                            label = stringResource(R.string.scarf_length),
                            valueText = stringResource(
                                R.string.millimeters_value_precise,
                                options.scarfSeam.length,
                            ),
                            value = options.scarfSeam.length,
                            range = 0f..max(100f, options.scarfSeam.length),
                            steps = (max(100f, options.scarfSeam.length) * 2f)
                                .roundToInt().coerceAtLeast(2) - 1,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        scarfSeam = options.scarfSeam.copy(
                                            length = it,
                                        ),
                                    ),
                                )
                            },
                        )
                    }
                    SettingSlider(
                        label = stringResource(R.string.scarf_steps),
                        valueText = options.scarfSeam.steps.toString(),
                        value = options.scarfSeam.steps.toFloat(),
                        range = 1f..max(100f, options.scarfSeam.steps.toFloat()),
                        steps = max(100, options.scarfSeam.steps) - 2,
                        whole = true,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    scarfSeam = options.scarfSeam.copy(steps = it.roundToInt()),
                                ),
                            )
                        },
                    )
                    SettingsSwitch(
                        label = stringResource(R.string.scarf_inner_walls),
                        checked = options.scarfSeam.innerWalls,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(scarfSeam = options.scarfSeam.copy(innerWalls = it)),
                            )
                        },
                    )
                }
                SettingsSwitch(
                    label = stringResource(R.string.wipe_before_external_loop),
                    checked = options.wipeBeforeExternalLoop,
                    onCheckedChange = { onOptionsChanged(options.copy(wipeBeforeExternalLoop = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.wipe_on_loops),
                    checked = options.wipeOnLoops,
                    onCheckedChange = { onOptionsChanged(options.copy(wipeOnLoops = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.role_based_wipe_speed),
                    checked = options.roleBasedWipeSpeed,
                    onCheckedChange = { onOptionsChanged(options.copy(roleBasedWipeSpeed = it)) },
                )
                if (!options.roleBasedWipeSpeed || settingsQuery.isNotBlank()) {
                    OverhangSpeedSetting(
                        label = stringResource(R.string.wipe_speed),
                        value = options.wipeSpeed,
                        percent = options.wipeSpeedPercent,
                        maximumAbsolute = 700f,
                        maximumPercent = 300f,
                        onValueChange = { onOptionsChanged(options.copy(wipeSpeed = it)) },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(options.copy(wipeSpeed = adjustedValue, wipeSpeedPercent = selectedPercent))
                        },
                    )
                }
                SettingsSwitch(
                    label = stringResource(R.string.detect_thin_walls),
                    checked = options.detectThinWalls,
                    onCheckedChange = { onOptionsChanged(options.copy(detectThinWalls = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.detect_overhang_walls),
                    checked = options.detectOverhangWalls,
                    onCheckedChange = { onOptionsChanged(options.copy(detectOverhangWalls = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.make_overhangs_printable),
                    checked = options.printableOverhangs.enabled,
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                precision = options.precision.copy(
                                    printableOverhangs = options.printableOverhangs.copy(enabled = it),
                                ),
                            ),
                        )
                    },
                )
                if (options.printableOverhangs.enabled || settingsQuery.isNotBlank()) {
                    SettingSlider(
                        label = stringResource(R.string.maximum_overhang_angle),
                        valueText = stringResource(
                            R.string.degrees_value,
                            options.printableOverhangs.maximumAngle,
                        ),
                        value = options.printableOverhangs.maximumAngle,
                        range = 0f..90f,
                        steps = 89,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    precision = options.precision.copy(
                                        printableOverhangs = options.printableOverhangs.copy(
                                            maximumAngle = it,
                                        ),
                                    ),
                                ),
                            )
                        },
                    )
                    val maximumHoleArea = max(1_000f, options.printableOverhangs.holeArea)
                    SettingSlider(
                        label = stringResource(R.string.overhang_base_hole_area),
                        valueText = stringResource(
                            R.string.square_millimeters_value,
                            options.printableOverhangs.holeArea,
                        ),
                        value = options.printableOverhangs.holeArea,
                        range = 0f..maximumHoleArea,
                        steps = 999,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    precision = options.precision.copy(
                                        printableOverhangs = options.printableOverhangs.copy(
                                            holeArea = it,
                                        ),
                                    ),
                                ),
                            )
                        },
                    )
                }
                SettingsSwitch(
                    label = stringResource(R.string.one_wall_on_top),
                    checked = options.onlyOneWallOnTop,
                    onCheckedChange = { onOptionsChanged(options.copy(onlyOneWallOnTop = it)) },
                )
                if (options.onlyOneWallOnTop || settingsQuery.isNotBlank()) {
                    LengthOrPercentSetting(
                        label = stringResource(R.string.one_wall_threshold),
                        value = options.minWidthTopSurface,
                        percent = options.minWidthTopSurfacePercent,
                        maximumAbsolute = if (options.minWidthTopSurfacePercent) {
                            15f
                        } else {
                            max(15f, options.minWidthTopSurface)
                        },
                        maximumPercent = if (options.minWidthTopSurfacePercent) {
                            max(1_500f, options.minWidthTopSurface)
                        } else {
                            1_500f
                        },
                        onValueChange = { onOptionsChanged(options.copy(minWidthTopSurface = it)) },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(
                                options.copy(
                                    minWidthTopSurface = adjustedValue,
                                    minWidthTopSurfacePercent = selectedPercent,
                                ),
                            )
                        },
                    )
                }
                SettingsSwitch(
                    label = stringResource(R.string.one_wall_on_first_layer),
                    checked = options.onlyOneWallFirstLayer,
                    onCheckedChange = { onOptionsChanged(options.copy(onlyOneWallFirstLayer = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.extra_perimeters_on_overhangs),
                    checked = options.extraPerimetersOnOverhangs,
                    onCheckedChange = { onOptionsChanged(options.copy(extraPerimetersOnOverhangs = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.overhang_reversal),
                    checked = options.overhangReverse,
                    onCheckedChange = { onOptionsChanged(options.copy(overhangReverse = it)) },
                )
                if (options.overhangReverse || settingsQuery.isNotBlank()) {
                    SettingsSwitch(
                        label = stringResource(R.string.reverse_internal_only),
                        checked = options.overhangReverseInternalOnly,
                        onCheckedChange = { onOptionsChanged(options.copy(overhangReverseInternalOnly = it)) },
                    )
                    LengthOrPercentSetting(
                        label = stringResource(R.string.reverse_threshold),
                        value = options.overhangReverseThreshold,
                        percent = options.overhangReverseThresholdPercent,
                        maximumAbsolute = if (options.overhangReverseThresholdPercent) {
                            20f
                        } else {
                            max(20f, options.overhangReverseThreshold)
                        },
                        maximumPercent = if (options.overhangReverseThresholdPercent) {
                            max(2_000f, options.overhangReverseThreshold)
                        } else {
                            2_000f
                        },
                        onValueChange = { onOptionsChanged(options.copy(overhangReverseThreshold = it)) },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(
                                options.copy(
                                    overhangReverseThreshold = adjustedValue,
                                    overhangReverseThresholdPercent = selectedPercent,
                                ),
                            )
                        },
                    )
                }
                SettingsSwitch(
                    label = stringResource(R.string.alternate_extra_wall),
                    checked = options.alternateExtraWall,
                    onCheckedChange = { onOptionsChanged(options.copy(alternateExtraWall = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.precise_outer_walls),
                    checked = options.preciseOuterWalls,
                    onCheckedChange = { onOptionsChanged(options.copy(preciseOuterWalls = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.path_resolution),
                    valueText = stringResource(R.string.millimeters_value_fine, options.resolution),
                    value = options.resolution,
                    range = 0.001f..max(0.1f, options.resolution),
                    steps = ((max(0.1f, options.resolution) - 0.001f) / 0.001f).roundToInt().coerceAtLeast(2) - 1,
                    onValueChange = { onOptionsChanged(options.copy(resolution = it)) },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.slicing_mode),
                    entries = listOf("regular", "even_odd", "close_holes"),
                    selected = options.precision.mode,
                    optionLabel = {
                        stringResource(
                            when (it) {
                                "even_odd" -> R.string.slicing_mode_even_odd
                                "close_holes" -> R.string.slicing_mode_close_holes
                                else -> R.string.slicing_mode_regular
                            },
                        )
                    },
                    onSelected = {
                        onOptionsChanged(
                            options.copy(precision = options.precision.copy(mode = it)),
                        )
                    },
                )
                SettingSlider(
                    label = stringResource(R.string.slice_gap_closing_radius),
                    valueText = stringResource(
                        R.string.millimeters_value_fine,
                        options.precision.closingRadius,
                    ),
                    value = options.precision.closingRadius,
                    range = 0f..max(1f, options.precision.closingRadius),
                    steps = 999,
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(
                                precision = options.precision.copy(
                                    closingRadius = it,
                                ),
                            ),
                        )
                    },
                )
                SettingsSwitch(
                    label = stringResource(R.string.precise_z_height),
                    checked = options.precision.preciseZHeight,
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                precision = options.precision.copy(preciseZHeight = it),
                            ),
                        )
                    },
                )
                SettingsSwitch(
                    label = stringResource(R.string.arc_fitting),
                    checked = options.gcodeSettings.arcFitting &&
                        options.quality.extrusionRateSmoothing.maximumSlope <= 0f,
                    enabled = options.quality.extrusionRateSmoothing.maximumSlope <= 0f,
                    gate = SettingGate(R.string.value_locked_arc, R.string.extrusion_rate_smoothing),
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                gcodeSettings = options.gcodeSettings.copy(arcFitting = it),
                            ),
                        )
                    },
                )
                SettingsSwitch(
                    label = stringResource(R.string.hole_to_polyhole),
                    checked = options.precision.polyholes.enabled,
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                precision = options.precision.copy(
                                    polyholes = options.precision.polyholes.copy(enabled = it),
                                ),
                            ),
                        )
                    },
                )
                if (options.precision.polyholes.enabled || settingsQuery.isNotBlank()) {
                    LengthOrPercentSetting(
                        label = stringResource(R.string.hole_to_polyhole_threshold),
                        value = options.precision.polyholes.detectionMargin,
                        percent = options.precision.polyholes.detectionMarginPercent,
                        maximumAbsolute = 10f,
                        maximumPercent = 10f,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    precision = options.precision.copy(
                                        polyholes = options.precision.polyholes.copy(detectionMargin = it),
                                    ),
                                ),
                            )
                        },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(
                                options.copy(
                                    precision = options.precision.copy(
                                        polyholes = options.precision.polyholes.copy(
                                            detectionMargin = adjustedValue,
                                            detectionMarginPercent = selectedPercent,
                                        ),
                                    ),
                                ),
                            )
                        },
                    )
                    SettingsSwitch(
                        label = stringResource(R.string.hole_to_polyhole_twisted),
                        checked = options.precision.polyholes.twist,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    precision = options.precision.copy(
                                        polyholes = options.precision.polyholes.copy(twist = it),
                                    ),
                                ),
                            )
                        },
                    )
                }
                SettingChoices(
                    settingLabel = stringResource(R.string.ensure_vertical_shell_thickness),
                    entries = listOf("none", "ensure_critical_only", "ensure_moderate", "ensure_all"),
                    selected = options.ensureVerticalShellThickness,
                    optionLabel = {
                        stringResource(
                            when (it) {
                                "none" -> R.string.vertical_shell_none
                                "ensure_critical_only" -> R.string.vertical_shell_critical
                                "ensure_moderate" -> R.string.vertical_shell_moderate
                                else -> R.string.vertical_shell_all
                            },
                        )
                    },
                    onSelected = { onOptionsChanged(options.copy(ensureVerticalShellThickness = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.detect_narrow_internal_solid_infill),
                    checked = options.detectNarrowInternalSolidInfill,
                    onCheckedChange = { onOptionsChanged(options.copy(detectNarrowInternalSolidInfill = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.top_shell_layers),
                    valueText = options.topSolidLayers.toString(),
                    value = options.topSolidLayers.toFloat(),
                    range = 0f..12f,
                    steps = 11,
                    whole = true,
                    entryRange = 0f..100f,
                    onValueChange = { onOptionsChanged(options.copy(topSolidLayers = it.roundToInt())) },
                )
                SettingSlider(
                    label = stringResource(R.string.bottom_shell_layers),
                    valueText = options.bottomSolidLayers.toString(),
                    value = options.bottomSolidLayers.toFloat(),
                    range = 0f..12f,
                    steps = 11,
                    whole = true,
                    entryRange = 0f..100f,
                    onValueChange = { onOptionsChanged(options.copy(bottomSolidLayers = it.roundToInt())) },
                )
                SettingSlider(
                    label = stringResource(R.string.top_shell_thickness),
                    valueText = stringResource(R.string.millimeters_value_precise, options.topShellThickness),
                    value = options.topShellThickness,
                    range = 0f..max(5f, options.topShellThickness),
                    steps = (max(5f, options.topShellThickness) / 0.05f).roundToInt().coerceAtLeast(2) - 1,
                    entryRange = 0f..100f,
                    onValueChange = { onOptionsChanged(options.copy(topShellThickness = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.bottom_shell_thickness),
                    valueText = stringResource(R.string.millimeters_value_precise, options.bottomShellThickness),
                    value = options.bottomShellThickness,
                    range = 0f..max(5f, options.bottomShellThickness),
                    steps = (max(5f, options.bottomShellThickness) / 0.05f).roundToInt().coerceAtLeast(2) - 1,
                    entryRange = 0f..100f,
                    onValueChange = { onOptionsChanged(options.copy(bottomShellThickness = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.top_surface_density),
                    valueText = stringResource(R.string.percent_value, options.quality.surfaceDensity.topPercent.roundToInt()),
                    value = options.quality.surfaceDensity.topPercent,
                    range = 0f..100f,
                    steps = 99,
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(
                                quality = options.quality.copy(
                                    surfaceDensity = options.quality.surfaceDensity.copy(
                                        topPercent = it,
                                    ),
                                ),
                            ),
                        )
                    },
                )
                SettingSlider(
                    label = stringResource(R.string.bottom_surface_density),
                    valueText = stringResource(R.string.percent_value, options.quality.surfaceDensity.bottomPercent.roundToInt()),
                    value = options.quality.surfaceDensity.bottomPercent,
                    range = 10f..100f,
                    steps = 89,
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(
                                quality = options.quality.copy(
                                    surfaceDensity = options.quality.surfaceDensity.copy(
                                        bottomPercent = it,
                                    ),
                                ),
                            ),
                        )
                    },
                )
                SmallAreaFlowCompensationSettings(options, settingsQuery, onOptionsChanged)
                SettingsGroupTitle(stringResource(R.string.dimensional_accuracy))
                SettingSlider(
                    label = stringResource(R.string.xy_hole_compensation),
                    valueText = stringResource(R.string.millimeters_value_precise, options.xyHoleCompensation),
                    value = options.xyHoleCompensation,
                    range = -2f..2f,
                    steps = 399,
                    onValueChange = { onOptionsChanged(options.copy(xyHoleCompensation = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.xy_contour_compensation),
                    valueText = stringResource(R.string.millimeters_value_precise, options.xyContourCompensation),
                    value = options.xyContourCompensation,
                    range = -2f..2f,
                    steps = 399,
                    onValueChange = { onOptionsChanged(options.copy(xyContourCompensation = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.elephant_foot_compensation),
                    valueText = stringResource(R.string.millimeters_value_precise, options.elephantFootCompensation),
                    value = options.elephantFootCompensation,
                    range = 0f..max(1f, options.elephantFootCompensation),
                    steps = (max(1f, options.elephantFootCompensation) * 100f).roundToInt().coerceAtLeast(2) - 1,
                    onValueChange = { onOptionsChanged(options.copy(elephantFootCompensation = it)) },
                )
                if (options.elephantFootCompensation > 0f || settingsQuery.isNotBlank()) {
                    SettingSlider(
                        label = stringResource(R.string.elephant_foot_layers),
                        valueText = options.elephantFootCompensationLayers.toString(),
                        value = options.elephantFootCompensationLayers.toFloat(),
                        range = 1f..max(10f, options.elephantFootCompensationLayers.toFloat()),
                        steps = max(10, options.elephantFootCompensationLayers) - 2,
                        whole = true,
                        onValueChange = { onOptionsChanged(options.copy(elephantFootCompensationLayers = it.roundToInt())) },
                    )
                }
            }

            SlicingSettingsSection.STRENGTH -> SlicingPage(renderedSection) {
                SettingsGroupTitle(stringResource(R.string.infill))
                if (maximumFilamentSlot > 1) {
                    SettingsSwitch(
                        label = stringResource(R.string.override_infill_filament),
                        checked = options.featureFilaments.infillOverrideEnabled,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    featureFilaments = options.featureFilaments.copy(
                                        infillOverrideEnabled = it,
                                    ),
                                ),
                            )
                        },
                    )
                    if (options.featureFilaments.infillOverrideEnabled || settingsQuery.isNotBlank()) {
                        FilamentSlotSetting(
                            label = stringResource(R.string.sparse_infill_filament),
                            filaments = options.resolvedFilamentSlots(),
                            filamentColors = options.previewFilamentColors(),
                            selectedSlot = options.featureFilaments.sparseInfillFilament,
                            onSelected = {
                                onOptionsChanged(
                                    options.copy(
                                        featureFilaments = options.featureFilaments.copy(
                                            sparseInfillFilament = it,
                                        ),
                                    ),
                                )
                            },
                        )
                        SettingSlider(
                            label = stringResource(R.string.base_infill_first_layers),
                            valueText = options.featureFilaments.baseFirstLayers.toString(),
                            value = options.featureFilaments.baseFirstLayers.toFloat(),
                            range = 0f..max(100f, options.featureFilaments.baseFirstLayers.toFloat()),
                            steps = max(100, options.featureFilaments.baseFirstLayers) - 1,
                            whole = true,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        featureFilaments = options.featureFilaments.copy(
                                            baseFirstLayers = it.roundToInt(),
                                        ),
                                    ),
                                )
                            },
                        )
                        SettingSlider(
                            label = stringResource(R.string.base_infill_last_layers),
                            valueText = options.featureFilaments.baseLastLayers.toString(),
                            value = options.featureFilaments.baseLastLayers.toFloat(),
                            range = 0f..max(100f, options.featureFilaments.baseLastLayers.toFloat()),
                            steps = max(100, options.featureFilaments.baseLastLayers) - 1,
                            whole = true,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        featureFilaments = options.featureFilaments.copy(
                                            baseLastLayers = it.roundToInt(),
                                        ),
                                    ),
                                )
                            },
                        )
                    }
                }
                SettingChoices(
                    settingLabel = stringResource(R.string.sparse_infill_pattern),
                    entries = SPARSE_INFILL_PATTERNS,
                    selected = options.fillPattern,
                    optionLabel = { fillPatternLabel(it) },
                    onSelected = { pattern ->
                        onOptionsChanged(
                            options.copy(
                                fillPattern = pattern,
                                quality = options.quality.copy(
                                    fillMultiline = fillMultilineForPattern(
                                        pattern,
                                        options.quality.fillMultiline,
                                    ),
                                ),
                            ),
                        )
                    },
                )
                if (
                    options.fillPattern in MULTILINE_INFILL_PATTERNS ||
                    settingsQuery.isNotBlank()
                ) {
                    SettingSlider(
                        label = stringResource(R.string.fill_multiline),
                        valueText = stringResource(
                            R.string.fill_multiline_value,
                            options.quality.fillMultiline,
                        ),
                        value = options.quality.fillMultiline.toFloat(),
                        range = 1f..5f,
                        steps = 3,
                        enabled = options.fillPattern in MULTILINE_INFILL_PATTERNS,
                        gate = SettingGate(R.string.value_locked_multiline, R.string.sparse_infill_pattern),
                        whole = true,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    quality = options.quality.copy(
                                        fillMultiline = it.roundToInt(),
                                    ),
                                ),
                            )
                        },
                    )
                }
                if (
                    options.fillPattern in setOf("lateral-honeycomb", "lateral-lattice") ||
                    settingsQuery.isNotBlank()
                ) {
                    LateralInfillGeometrySettings(
                        settings = options.quality.lateralInfill,
                        onSettingsChanged = {
                            onOptionsChanged(
                                options.copy(
                                    quality = options.quality.copy(lateralInfill = it),
                                ),
                            )
                        },
                    )
                }
                if (options.fillPattern == "lockedzag" || settingsQuery.isNotBlank()) {
                    LockedZagInfillSettings(
                        quality = options.quality,
                        onQualityChanged = { onOptionsChanged(options.copy(quality = it)) },
                    )
                }
                if (options.fillPattern in setOf("crosszag", "lockedzag") || settingsQuery.isNotBlank()) {
                    SettingSlider(
                        label = stringResource(R.string.infill_shift_step),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            options.quality.infillShiftStep,
                        ),
                        value = options.quality.infillShiftStep,
                        range = 0f..10f,
                        steps = 99,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    quality = options.quality.copy(
                                        infillShiftStep = it,
                                    ),
                                ),
                            )
                        },
                    )
                }
                if (
                    options.fillPattern in setOf("zigzag", "crosszag", "lockedzag") ||
                    settingsQuery.isNotBlank()
                ) {
                    SettingsSwitch(
                        label = stringResource(R.string.symmetric_infill_y_axis),
                        checked = options.quality.symmetricInfillYAxis,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    quality = options.quality.copy(symmetricInfillYAxis = it),
                                ),
                            )
                        },
                    )
                }
                SettingChoices(
                    settingLabel = stringResource(R.string.top_surface_pattern),
                    entries = listOf("monotonicline", "monotonic", "rectilinear", "concentric"),
                    selected = options.topSurfacePattern,
                    optionLabel = { fillPatternLabel(it) },
                    onSelected = { onOptionsChanged(options.copy(topSurfacePattern = it)) },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.bottom_surface_pattern),
                    entries = listOf("monotonic", "monotonicline", "rectilinear", "concentric"),
                    selected = options.bottomSurfacePattern,
                    optionLabel = { fillPatternLabel(it) },
                    onSelected = { onOptionsChanged(options.copy(bottomSurfacePattern = it)) },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.internal_solid_pattern),
                    entries = listOf("monotonic", "monotonicline", "rectilinear", "grid"),
                    selected = options.internalSolidInfillPattern,
                    optionLabel = { fillPatternLabel(it) },
                    onSelected = { onOptionsChanged(options.copy(internalSolidInfillPattern = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.infill_first),
                    checked = options.infillFirst,
                    onCheckedChange = { onOptionsChanged(options.copy(infillFirst = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.infill_wall_overlap),
                    valueText = stringResource(R.string.percent_value, options.infillWallOverlap.roundToInt()),
                    value = options.infillWallOverlap,
                    range = 0f..100f,
                    steps = 99,
                    onValueChange = { onOptionsChanged(options.copy(infillWallOverlap = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.solid_infill_wall_overlap),
                    valueText = stringResource(R.string.percent_value, options.topBottomInfillWallOverlap.roundToInt()),
                    value = options.topBottomInfillWallOverlap,
                    range = 0f..100f,
                    steps = 99,
                    onValueChange = { onOptionsChanged(options.copy(topBottomInfillWallOverlap = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.combine_infill_layers),
                    checked = options.infillCombination,
                    onCheckedChange = { onOptionsChanged(options.copy(infillCombination = it)) },
                )
                if (options.infillCombination || settingsQuery.isNotBlank()) {
                    LengthOrPercentSetting(
                        label = stringResource(R.string.combined_infill_max_height),
                        value = options.infillCombinationMaxLayerHeight,
                        percent = options.infillCombinationMaxLayerHeightPercent,
                        onValueChange = { onOptionsChanged(options.copy(infillCombinationMaxLayerHeight = it)) },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(
                                options.copy(
                                    infillCombinationMaxLayerHeight = adjustedValue,
                                    infillCombinationMaxLayerHeightPercent = selectedPercent,
                                ),
                            )
                        },
                    )
                }
                RotationTemplateSetting(
                    label = stringResource(R.string.sparse_infill_rotation_template),
                    value = options.quality.sparseInfillRotationTemplate,
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(quality = options.quality.copy(sparseInfillRotationTemplate = it)),
                        )
                    },
                )
                if (options.quality.sparseInfillRotationTemplate.isBlank() || settingsQuery.isNotBlank()) {
                    SettingSlider(
                        label = stringResource(R.string.sparse_infill_direction),
                        valueText = stringResource(R.string.degrees_value, options.infillDirection),
                        value = options.infillDirection,
                        range = 0f..360f,
                        steps = 359,
                        onValueChange = { onOptionsChanged(options.copy(infillDirection = it)) },
                    )
                }
                RotationTemplateSetting(
                    label = stringResource(R.string.solid_infill_rotation_template),
                    value = options.quality.solidInfillRotationTemplate,
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(quality = options.quality.copy(solidInfillRotationTemplate = it)),
                        )
                    },
                )
                ExtraSolidInfillsSetting(
                    value = options.quality.extraSolidInfills,
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(quality = options.quality.copy(extraSolidInfills = it)),
                        )
                    },
                )
                if (options.quality.solidInfillRotationTemplate.isBlank() || settingsQuery.isNotBlank()) {
                    SettingSlider(
                        label = stringResource(R.string.solid_infill_direction),
                        valueText = stringResource(R.string.degrees_value, options.solidInfillDirection),
                        value = options.solidInfillDirection,
                        range = 0f..360f,
                        steps = 359,
                        onValueChange = { onOptionsChanged(options.copy(solidInfillDirection = it)) },
                    )
                }
                SettingsSwitch(
                    label = stringResource(R.string.align_infill_to_model),
                    checked = options.alignInfillDirectionToModel,
                    onCheckedChange = { onOptionsChanged(options.copy(alignInfillDirectionToModel = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.minimum_sparse_infill_area),
                    valueText = stringResource(R.string.square_millimeters_value, options.minimumSparseInfillArea),
                    value = options.minimumSparseInfillArea,
                    range = 0f..max(100f, options.minimumSparseInfillArea),
                    steps = max(100f, options.minimumSparseInfillArea).roundToInt().coerceAtLeast(2) - 1,
                    onValueChange = { onOptionsChanged(options.copy(minimumSparseInfillArea = it)) },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.gap_fill_target),
                    entries = listOf("everywhere", "topbottom", "nowhere"),
                    selected = options.gapFillTarget,
                    optionLabel = {
                        stringResource(
                            when (it) {
                                "everywhere" -> R.string.gap_fill_everywhere
                                "topbottom" -> R.string.gap_fill_top_bottom
                                else -> R.string.gap_fill_nowhere
                            },
                        )
                    },
                    onSelected = { onOptionsChanged(options.copy(gapFillTarget = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.filter_tiny_gaps),
                    valueText = stringResource(R.string.millimeters_value_precise, options.filterOutGapFill),
                    value = options.filterOutGapFill,
                    range = 0f..max(10f, options.filterOutGapFill),
                    steps = (max(10f, options.filterOutGapFill) * 10f).roundToInt().coerceIn(2, 10_000) - 1,
                    onValueChange = { onOptionsChanged(options.copy(filterOutGapFill = it)) },
                )
                LengthOrPercentSetting(
                    label = stringResource(R.string.infill_anchor),
                    value = options.infillAnchor,
                    percent = options.infillAnchorPercent,
                    maximumAbsolute = 1_000f,
                    maximumPercent = 1_000f,
                    onValueChange = { onOptionsChanged(options.copy(infillAnchor = it)) },
                    onPercentChange = { selectedPercent, adjustedValue ->
                        onOptionsChanged(options.copy(infillAnchor = adjustedValue, infillAnchorPercent = selectedPercent))
                    },
                )
                LengthOrPercentSetting(
                    label = stringResource(R.string.infill_anchor_max),
                    value = options.infillAnchorMax,
                    percent = options.infillAnchorMaxPercent,
                    maximumAbsolute = 1_000f,
                    maximumPercent = 1_000f,
                    onValueChange = { onOptionsChanged(options.copy(infillAnchorMax = it)) },
                    onPercentChange = { selectedPercent, adjustedValue ->
                        onOptionsChanged(options.copy(infillAnchorMax = adjustedValue, infillAnchorMaxPercent = selectedPercent))
                    },
                )
                SettingSlider(
                    label = stringResource(R.string.sparse_infill_width),
                    valueText = if (options.sparseInfillLineWidth == 0f) stringResource(R.string.automatic_layer_height)
                        else stringResource(R.string.millimeters_value_precise, options.sparseInfillLineWidth),
                    value = options.sparseInfillLineWidth,
                    range = minimumLineWidth..maximumLineWidth,
                    steps = lineWidthSteps,
                    onValueChange = { onOptionsChanged(options.copy(sparseInfillLineWidth = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.infill),
                    valueText = stringResource(R.string.percent_value, (options.fillDensity * 100f).roundToInt()),
                    value = options.fillDensity,
                    range = 0f..1f,
                    steps = 19,
                    onValueChange = { onOptionsChanged(options.copy(fillDensity = it)) },
                )
            }

            SlicingSettingsSection.SPEED -> SlicingPage(renderedSection) {
                SettingsGroupTitle(stringResource(R.string.speed))
                SettingSlider(
                    label = stringResource(R.string.print_speed),
                    valueText = stringResource(R.string.print_speed_value, options.printSpeed),
                    value = options.printSpeed,
                    range = 1f..maximumFeatureSpeed,
                    steps = featureSpeedSteps,
                    entryRange = 1f..2_000f,
                    onValueChange = { onOptionsChanged(options.copy(printSpeed = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.inner_wall_speed),
                    valueText = stringResource(R.string.print_speed_value, options.innerWallSpeed),
                    value = options.innerWallSpeed,
                    range = 1f..maximumFeatureSpeed,
                    steps = featureSpeedSteps,
                    entryRange = 1f..2_000f,
                    onValueChange = { onOptionsChanged(options.copy(innerWallSpeed = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.sparse_infill_speed),
                    valueText = stringResource(R.string.print_speed_value, options.sparseInfillSpeed),
                    value = options.sparseInfillSpeed,
                    range = 1f..maximumFeatureSpeed,
                    steps = featureSpeedSteps,
                    entryRange = 1f..2_000f,
                    onValueChange = { onOptionsChanged(options.copy(sparseInfillSpeed = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.internal_solid_infill_speed),
                    valueText = stringResource(R.string.print_speed_value, options.internalSolidInfillSpeed),
                    value = options.internalSolidInfillSpeed,
                    range = 1f..maximumFeatureSpeed,
                    steps = featureSpeedSteps,
                    entryRange = 1f..2_000f,
                    onValueChange = { onOptionsChanged(options.copy(internalSolidInfillSpeed = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.top_surface_speed),
                    valueText = stringResource(R.string.print_speed_value, options.topSurfaceSpeed),
                    value = options.topSurfaceSpeed,
                    range = 1f..maximumFeatureSpeed,
                    steps = featureSpeedSteps,
                    entryRange = 1f..2_000f,
                    onValueChange = { onOptionsChanged(options.copy(topSurfaceSpeed = it)) },
                )
                OverhangSpeedSetting(
                    label = stringResource(R.string.small_perimeter_speed),
                    value = options.smallPerimeterSpeed,
                    percent = options.smallPerimeterSpeedPercent,
                    maximumAbsolute = maximumFeatureSpeed,
                    maximumPercent = 300f,
                    onValueChange = { onOptionsChanged(options.copy(smallPerimeterSpeed = it)) },
                    onPercentChange = { selectedPercent, adjustedValue ->
                        onOptionsChanged(
                            options.copy(
                                smallPerimeterSpeed = adjustedValue,
                                smallPerimeterSpeedPercent = selectedPercent,
                            ),
                        )
                    },
                )
                SettingSlider(
                    label = stringResource(R.string.small_perimeter_threshold),
                    valueText = stringResource(R.string.millimeters_value_precise, options.smallPerimeterThreshold),
                    value = options.smallPerimeterThreshold,
                    range = 0f..max(20f, options.smallPerimeterThreshold),
                    steps = (max(20f, options.smallPerimeterThreshold) * 2f).roundToInt().coerceAtLeast(2) - 1,
                    onValueChange = { onOptionsChanged(options.copy(smallPerimeterThreshold = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.travel_speed),
                    valueText = stringResource(R.string.print_speed_value, options.travelSpeed),
                    value = options.travelSpeed,
                    range = 1f..max(700f, options.travelSpeed),
                    steps = max(700f, options.travelSpeed).roundToInt() - 2,
                    entryRange = 1f..2_000f,
                    onValueChange = { onOptionsChanged(options.copy(travelSpeed = it)) },
                )
                val maximumVerticalTravelSpeed = max(500f, options.travelSpeedZ)
                SettingSlider(
                    label = stringResource(R.string.vertical_travel_speed),
                    valueText = if (options.travelSpeedZ == 0f) {
                        stringResource(R.string.use_travel_speed)
                    } else {
                        stringResource(R.string.print_speed_value, options.travelSpeedZ)
                    },
                    value = options.travelSpeedZ,
                    range = 0f..maximumVerticalTravelSpeed,
                    steps = maximumVerticalTravelSpeed.roundToInt().coerceAtLeast(2) - 1,
                    entryRange = 0f..2_000f,
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(
                                quality = options.quality.copy(
                                    travelSpeedZ = it,
                                ),
                            ),
                        )
                    },
                )
                OverhangSpeedSetting(
                    label = stringResource(R.string.initial_layer_travel_speed),
                    value = options.gcodeSettings.initialLayerTravelSpeed,
                    percent = options.gcodeSettings.initialLayerTravelSpeedPercent,
                    maximumAbsolute = max(700f, options.gcodeSettings.initialLayerTravelSpeed),
                    maximumPercent = max(300f, options.gcodeSettings.initialLayerTravelSpeed),
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(
                                gcodeSettings = options.gcodeSettings.copy(initialLayerTravelSpeed = it),
                            ),
                        )
                    },
                    onPercentChange = { selectedPercent, adjustedValue ->
                        onOptionsChanged(
                            options.copy(
                                gcodeSettings = options.gcodeSettings.copy(
                                    initialLayerTravelSpeed = adjustedValue,
                                    initialLayerTravelSpeedPercent = selectedPercent,
                                ),
                            ),
                        )
                    },
                )
                val maximumSlowLayers = max(20, options.gcodeSettings.slowDownLayers)
                SettingSlider(
                    label = stringResource(R.string.number_of_slow_layers),
                    valueText = options.gcodeSettings.slowDownLayers.toString(),
                    value = options.gcodeSettings.slowDownLayers.toFloat(),
                    range = 0f..maximumSlowLayers.toFloat(),
                    steps = (maximumSlowLayers - 1).coerceAtLeast(0),
                    whole = true,
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(
                                gcodeSettings = options.gcodeSettings.copy(
                                    slowDownLayers = it.roundToInt(),
                                ),
                            ),
                        )
                    },
                )
                SettingsSwitch(
                    label = stringResource(R.string.acceleration_smoothing),
                    checked = options.gcodeSettings.accelToDecelEnabled,
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                gcodeSettings = options.gcodeSettings.copy(accelToDecelEnabled = it),
                            ),
                        )
                    },
                )
                if (options.gcodeSettings.accelToDecelEnabled || settingsQuery.isNotBlank()) {
                    SettingSlider(
                        label = stringResource(R.string.acceleration_smoothing_ratio),
                        valueText = stringResource(
                            R.string.percent_value,
                            options.gcodeSettings.accelToDecelFactor.roundToInt(),
                        ),
                        value = options.gcodeSettings.accelToDecelFactor,
                        range = 1f..100f,
                        steps = 98,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    gcodeSettings = options.gcodeSettings.copy(
                                        accelToDecelFactor = it,
                                    ),
                                ),
                            )
                        },
                    )
                }
                SettingsGroupTitle(stringResource(R.string.extrusion_rate_smoothing))
                val extrusionRateSmoothing = options.quality.extrusionRateSmoothing
                val maximumExtrusionSlope = max(100f, extrusionRateSmoothing.maximumSlope)
                SettingSlider(
                    label = stringResource(R.string.extrusion_rate_smoothing),
                    valueText = stringResource(
                        R.string.volumetric_slope_value,
                        extrusionRateSmoothing.maximumSlope,
                    ),
                    value = extrusionRateSmoothing.maximumSlope,
                    range = 0f..maximumExtrusionSlope,
                    steps = maximumExtrusionSlope.roundToInt().coerceAtLeast(2) - 1,
                    onValueChange = {
                        val slope = it
                        onOptionsChanged(
                            options.copy(
                                quality = options.quality.copy(
                                    extrusionRateSmoothing = extrusionRateSmoothing.copy(
                                        maximumSlope = slope,
                                    ),
                                ),
                                gcodeSettings = if (slope > 0f) {
                                    options.gcodeSettings.copy(arcFitting = false)
                                } else {
                                    options.gcodeSettings
                                },
                            ),
                        )
                    },
                )
                if (extrusionRateSmoothing.maximumSlope > 0f || settingsQuery.isNotBlank()) {
                    SettingSlider(
                        label = stringResource(R.string.smoothing_segment_length),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            extrusionRateSmoothing.segmentLength,
                        ),
                        value = extrusionRateSmoothing.segmentLength,
                        range = 0.5f..5f,
                        steps = 44,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    quality = options.quality.copy(
                                        extrusionRateSmoothing = extrusionRateSmoothing.copy(
                                            segmentLength = it,
                                        ),
                                    ),
                                ),
                            )
                        },
                    )
                    SettingsSwitch(
                        label = stringResource(R.string.smoothing_external_only),
                        checked = extrusionRateSmoothing.externalOnly,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    quality = options.quality.copy(
                                        extrusionRateSmoothing = extrusionRateSmoothing.copy(
                                            externalOnly = it,
                                        ),
                                    ),
                                ),
                            )
                        },
                    )
                }
                SettingsSwitch(
                    label = stringResource(R.string.avoid_crossing_walls),
                    checked = options.reduceCrossingWall,
                    onCheckedChange = { onOptionsChanged(options.copy(reduceCrossingWall = it)) },
                )
                if (options.reduceCrossingWall || settingsQuery.isNotBlank()) {
                    LengthOrPercentSetting(
                        label = stringResource(R.string.maximum_travel_detour),
                        value = options.maxTravelDetourDistance,
                        percent = options.maxTravelDetourDistancePercent,
                        maximumAbsolute = 1_000f,
                        maximumPercent = 1_000f,
                        onValueChange = { onOptionsChanged(options.copy(maxTravelDetourDistance = it)) },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(
                                options.copy(
                                    maxTravelDetourDistance = adjustedValue,
                                    maxTravelDetourDistancePercent = selectedPercent,
                                ),
                            )
                        },
                    )
                }
                SettingsSwitch(
                    label = stringResource(R.string.reduce_infill_retraction),
                    checked = options.reduceInfillRetraction,
                    onCheckedChange = { onOptionsChanged(options.copy(reduceInfillRetraction = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.first_layer_speed),
                    valueText = stringResource(R.string.print_speed_value, options.firstLayerSpeed),
                    value = options.firstLayerSpeed,
                    range = 1f..max(150f, options.firstLayerSpeed),
                    steps = max(150f, options.firstLayerSpeed).roundToInt() - 2,
                    entryRange = 1f..2_000f,
                    onValueChange = { onOptionsChanged(options.copy(firstLayerSpeed = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.first_layer_infill_speed),
                    valueText = stringResource(R.string.print_speed_value, options.firstLayerInfillSpeed),
                    value = options.firstLayerInfillSpeed,
                    range = 1f..maximumFeatureSpeed,
                    steps = featureSpeedSteps,
                    entryRange = 1f..2_000f,
                    onValueChange = { onOptionsChanged(options.copy(firstLayerInfillSpeed = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.bridge_speed),
                    valueText = stringResource(R.string.print_speed_value, options.bridgeSpeed),
                    value = options.bridgeSpeed,
                    range = 1f..maximumFeatureSpeed,
                    steps = featureSpeedSteps,
                    entryRange = 1f..2_000f,
                    onValueChange = { onOptionsChanged(options.copy(bridgeSpeed = it)) },
                )
                OverhangSpeedSetting(
                    label = stringResource(R.string.internal_bridge_speed),
                    value = options.internalBridgeSpeed,
                    percent = options.internalBridgeSpeedPercent,
                    maximumAbsolute = maximumFeatureSpeed,
                    maximumPercent = 300f,
                    onValueChange = { onOptionsChanged(options.copy(internalBridgeSpeed = it)) },
                    onPercentChange = { selectedPercent, adjustedValue ->
                        onOptionsChanged(
                            options.copy(
                                internalBridgeSpeed = adjustedValue,
                                internalBridgeSpeedPercent = selectedPercent,
                            ),
                        )
                    },
                )
                SettingSlider(
                    label = stringResource(R.string.gap_infill_speed),
                    valueText = stringResource(R.string.print_speed_value, options.gapInfillSpeed),
                    value = options.gapInfillSpeed,
                    range = 1f..maximumFeatureSpeed,
                    steps = featureSpeedSteps,
                    entryRange = 1f..2_000f,
                    onValueChange = { onOptionsChanged(options.copy(gapInfillSpeed = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.overhang_speed),
                    checked = options.overhangSpeedEnabled,
                    onCheckedChange = { onOptionsChanged(options.copy(overhangSpeedEnabled = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.slowdown_for_curled_perimeters),
                    checked = options.slowdownForCurledPerimeters,
                    onCheckedChange = { onOptionsChanged(options.copy(slowdownForCurledPerimeters = it)) },
                )
                if (options.overhangSpeedEnabled || settingsQuery.isNotBlank()) {
                    OverhangSpeedSetting(
                        label = stringResource(R.string.overhang_speed_1),
                        value = options.overhangSpeed1,
                        percent = options.overhangSpeed1Percent,
                        maximumAbsolute = maximumFeatureSpeed,
                        onValueChange = { onOptionsChanged(options.copy(overhangSpeed1 = it)) },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(options.copy(overhangSpeed1 = adjustedValue, overhangSpeed1Percent = selectedPercent))
                        },
                    )
                    OverhangSpeedSetting(
                        label = stringResource(R.string.overhang_speed_2),
                        value = options.overhangSpeed2,
                        percent = options.overhangSpeed2Percent,
                        maximumAbsolute = maximumFeatureSpeed,
                        onValueChange = { onOptionsChanged(options.copy(overhangSpeed2 = it)) },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(options.copy(overhangSpeed2 = adjustedValue, overhangSpeed2Percent = selectedPercent))
                        },
                    )
                    OverhangSpeedSetting(
                        label = stringResource(R.string.overhang_speed_3),
                        value = options.overhangSpeed3,
                        percent = options.overhangSpeed3Percent,
                        maximumAbsolute = maximumFeatureSpeed,
                        onValueChange = { onOptionsChanged(options.copy(overhangSpeed3 = it)) },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(options.copy(overhangSpeed3 = adjustedValue, overhangSpeed3Percent = selectedPercent))
                        },
                    )
                    OverhangSpeedSetting(
                        label = stringResource(R.string.overhang_speed_4),
                        value = options.overhangSpeed4,
                        percent = options.overhangSpeed4Percent,
                        maximumAbsolute = maximumFeatureSpeed,
                        onValueChange = { onOptionsChanged(options.copy(overhangSpeed4 = it)) },
                        onPercentChange = { selectedPercent, adjustedValue ->
                            onOptionsChanged(options.copy(overhangSpeed4 = adjustedValue, overhangSpeed4Percent = selectedPercent))
                        },
                    )
                }
                SettingsGroupTitle(stringResource(R.string.bridges))
                if (supportAvailability.treeKind == TreeSupportSettingsKind.BRANCHED || isSearchingSettings) {
                    SettingSlider(
                        label = stringResource(R.string.maximum_unsupported_bridge_length),
                        valueText = stringResource(R.string.millimeters_value, options.maxBridgeLength),
                        value = options.maxBridgeLength,
                        range = 0f..max(100f, options.maxBridgeLength),
                        steps = max(100f, options.maxBridgeLength).roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = { onOptionsChanged(options.copy(maxBridgeLength = it)) },
                    )
                }
                SettingSlider(
                    label = stringResource(R.string.external_bridge_density),
                    valueText = stringResource(R.string.percent_value, options.bridgeDensity.roundToInt()),
                    value = options.bridgeDensity,
                    range = 10f..100f,
                    steps = 89,
                    onValueChange = { onOptionsChanged(options.copy(bridgeDensity = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.internal_bridge_density),
                    valueText = stringResource(R.string.percent_value, options.internalBridgeDensity.roundToInt()),
                    value = options.internalBridgeDensity,
                    range = 10f..100f,
                    steps = 89,
                    onValueChange = { onOptionsChanged(options.copy(internalBridgeDensity = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.external_bridge_angle),
                    valueText = stringResource(R.string.angle_value, options.bridgeAngle),
                    value = options.bridgeAngle,
                    range = 0f..360f,
                    steps = 359,
                    onValueChange = { onOptionsChanged(options.copy(bridgeAngle = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.internal_bridge_angle),
                    valueText = stringResource(R.string.angle_value, options.internalBridgeAngle),
                    value = options.internalBridgeAngle,
                    range = 0f..360f,
                    steps = 359,
                    onValueChange = { onOptionsChanged(options.copy(internalBridgeAngle = it)) },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.extra_bridge_layers),
                    entries = listOf("disabled", "external_bridge_only", "internal_bridge_only", "apply_to_all"),
                    selected = options.extraBridgeLayer,
                    optionLabel = {
                        stringResource(
                            when (it) {
                                "external_bridge_only" -> R.string.extra_bridge_external
                                "internal_bridge_only" -> R.string.extra_bridge_internal
                                "apply_to_all" -> R.string.extra_bridge_all
                                else -> R.string.extra_bridge_disabled
                            },
                        )
                    },
                    onSelected = { onOptionsChanged(options.copy(extraBridgeLayer = it)) },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.internal_bridge_filter),
                    entries = listOf("disabled", "limited", "nofilter"),
                    selected = options.internalBridgeFilter,
                    optionLabel = {
                        stringResource(
                            when (it) {
                                "limited" -> R.string.bridge_filter_limited
                                "nofilter" -> R.string.bridge_filter_none
                                else -> R.string.bridge_filter_default
                            },
                        )
                    },
                    onSelected = { onOptionsChanged(options.copy(internalBridgeFilter = it)) },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.counterbore_bridging),
                    entries = listOf("none", "partiallybridge", "sacrificiallayer"),
                    selected = options.counterboreHoleBridging,
                    optionLabel = {
                        stringResource(
                            when (it) {
                                "partiallybridge" -> R.string.counterbore_partial
                                "sacrificiallayer" -> R.string.counterbore_sacrificial
                                else -> R.string.counterbore_none
                            },
                        )
                    },
                    onSelected = { onOptionsChanged(options.copy(counterboreHoleBridging = it)) },
                )
                if (supportAvailability.treeKind != TreeSupportSettingsKind.BRANCHED || isSearchingSettings) {
                    SettingsSwitch(
                        label = stringResource(R.string.do_not_support_bridges),
                        checked = options.bridgeNoSupport,
                        onCheckedChange = { onOptionsChanged(options.copy(bridgeNoSupport = it)) },
                    )
                }
                SettingsSwitch(
                    label = stringResource(R.string.thick_external_bridges),
                    checked = options.thickBridges,
                    onCheckedChange = { onOptionsChanged(options.copy(thickBridges = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.thick_internal_bridges),
                    checked = options.thickInternalBridges,
                    onCheckedChange = { onOptionsChanged(options.copy(thickInternalBridges = it)) },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.ironing),
                    entries = listOf("no ironing", "top", "topmost", "solid"),
                    selected = options.ironing.type,
                    optionLabel = { enumLabel(it) },
                    onSelected = { onOptionsChanged(options.copy(ironing = options.ironing.copy(type = it))) },
                )
                if (options.ironing.type != "no ironing" || settingsQuery.isNotBlank()) {
                    SettingChoices(
                        settingLabel = stringResource(R.string.ironing_pattern),
                        entries = listOf("rectilinear", "concentric"),
                        selected = options.ironing.pattern,
                        optionLabel = { fillPatternLabel(it) },
                        onSelected = { onOptionsChanged(options.copy(ironing = options.ironing.copy(pattern = it))) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.ironing_flow),
                        valueText = stringResource(R.string.percent_value, options.ironing.flow.roundToInt()),
                        value = options.ironing.flow,
                        range = 0f..100f,
                        steps = 99,
                        onValueChange = { onOptionsChanged(options.copy(ironing = options.ironing.copy(flow = it))) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.ironing_spacing),
                        valueText = stringResource(R.string.millimeters_value_precise, options.ironing.spacing),
                        value = options.ironing.spacing,
                        range = 0.05f..0.5f,
                        steps = 44,
                        onValueChange = { onOptionsChanged(options.copy(ironing = options.ironing.copy(spacing = it))) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.ironing_inset),
                        valueText = stringResource(R.string.millimeters_value_precise, options.ironing.inset),
                        value = options.ironing.inset,
                        range = 0f..100f,
                        steps = 9_999,
                        onValueChange = { onOptionsChanged(options.copy(ironing = options.ironing.copy(inset = it))) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.ironing_speed),
                        valueText = stringResource(R.string.print_speed_value, options.ironing.speed),
                        value = options.ironing.speed,
                        range = 1f..maximumFeatureSpeed,
                        steps = maximumFeatureSpeed.roundToInt().coerceAtLeast(2) - 2,
                        entryRange = 1f..2_000f,
                        onValueChange = { onOptionsChanged(options.copy(ironing = options.ironing.copy(speed = it))) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.ironing_angle),
                        valueText = if (options.ironing.angle < 0f) {
                            stringResource(R.string.order_default)
                        } else {
                            stringResource(R.string.angle_value, options.ironing.angle)
                        },
                        value = options.ironing.angle,
                        range = -1f..359f,
                        steps = 359,
                        onValueChange = { onOptionsChanged(options.copy(ironing = options.ironing.copy(angle = it))) },
                    )
                }
                SettingsGroupTitle(stringResource(R.string.feature_flow_ratio))
                SettingSlider(
                    label = stringResource(R.string.flow_ratio),
                    valueText = stringResource(R.string.flow_ratio_value, options.printFlowRatio),
                    value = options.printFlowRatio,
                    range = minimumPrintFlowRatio..maximumPrintFlowRatio,
                    steps = printFlowRatioSteps,
                    entryRange = 0.01f..2f,
                    onValueChange = {
                        onOptionsChanged(options.copy(printFlowRatio = it))
                    },
                )
                SettingSlider(
                    label = stringResource(R.string.bridge_flow_ratio),
                    valueText = String.format(Locale.ROOT, "%.2f", options.bridgeFlowRatio),
                    value = options.bridgeFlowRatio,
                    range = 0.5f..maximumFlowRatio,
                    steps = flowRatioSteps,
                    entryRange = 0.1f..2f,
                    onValueChange = { onOptionsChanged(options.copy(bridgeFlowRatio = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.internal_bridge_flow_ratio),
                    valueText = String.format(Locale.ROOT, "%.2f", options.internalBridgeFlowRatio),
                    value = options.internalBridgeFlowRatio,
                    range = 0.5f..maximumFlowRatio,
                    steps = flowRatioSteps,
                    entryRange = 0.1f..2f,
                    onValueChange = { onOptionsChanged(options.copy(internalBridgeFlowRatio = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.top_surface_flow_ratio),
                    valueText = String.format(Locale.ROOT, "%.2f", options.topSurfaceFlowRatio),
                    value = options.topSurfaceFlowRatio,
                    range = 0.5f..maximumFlowRatio,
                    steps = flowRatioSteps,
                    entryRange = 0.1f..2f,
                    onValueChange = { onOptionsChanged(options.copy(topSurfaceFlowRatio = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.bottom_surface_flow_ratio),
                    valueText = String.format(Locale.ROOT, "%.2f", options.bottomSurfaceFlowRatio),
                    value = options.bottomSurfaceFlowRatio,
                    range = 0.5f..maximumFlowRatio,
                    steps = flowRatioSteps,
                    entryRange = 0.1f..2f,
                    onValueChange = { onOptionsChanged(options.copy(bottomSurfaceFlowRatio = it)) },
                )
                AccelerationSettings(
                    options = options,
                    maximumFeatureAcceleration = maximumFeatureAcceleration,
                    featureAccelerationSteps = featureAccelerationSteps,
                    onOptionsChanged = onOptionsChanged,
                )
                SettingsGroupTitle(stringResource(R.string.feature_jerk))
                SettingSlider(
                    label = stringResource(R.string.profile_normal_jerk),
                    valueText = stringResource(R.string.jerk_value, options.defaultJerk),
                    value = options.defaultJerk,
                    range = 0f..maximumFeatureJerk,
                    steps = featureJerkSteps,
                    entryRange = 0f..2_000f,
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(jerk = options.jerk.copy(defaultJerk = it)),
                        )
                    },
                )
                if (options.defaultJerk > 0f || settingsQuery.isNotBlank()) {
                    SettingSlider(
                        label = stringResource(R.string.profile_outer_jerk),
                        valueText = stringResource(R.string.jerk_value, options.outerWallJerk),
                        value = options.outerWallJerk,
                        range = 0f..maximumFeatureJerk,
                        steps = featureJerkSteps,
                        entryRange = 0f..2_000f,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(jerk = options.jerk.copy(outerWallJerk = it)),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.profile_inner_jerk),
                        valueText = stringResource(R.string.jerk_value, options.innerWallJerk),
                        value = options.innerWallJerk,
                        range = 0f..maximumFeatureJerk,
                        steps = featureJerkSteps,
                        entryRange = 0f..2_000f,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(jerk = options.jerk.copy(innerWallJerk = it)),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.profile_top_jerk),
                        valueText = stringResource(R.string.jerk_value, options.topSurfaceJerk),
                        value = options.topSurfaceJerk,
                        range = 0f..maximumFeatureJerk,
                        steps = featureJerkSteps,
                        entryRange = 0f..2_000f,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(jerk = options.jerk.copy(topSurfaceJerk = it)),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.profile_infill_jerk),
                        valueText = stringResource(R.string.jerk_value, options.infillJerk),
                        value = options.infillJerk,
                        range = 0f..maximumFeatureJerk,
                        steps = featureJerkSteps,
                        entryRange = 0f..2_000f,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(jerk = options.jerk.copy(infillJerk = it)),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.profile_initial_jerk),
                        valueText = stringResource(R.string.jerk_value, options.firstLayerJerk),
                        value = options.firstLayerJerk,
                        range = 0f..maximumFeatureJerk,
                        steps = featureJerkSteps,
                        entryRange = 0f..2_000f,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(jerk = options.jerk.copy(firstLayerJerk = it)),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.profile_travel_jerk),
                        valueText = stringResource(R.string.jerk_value, options.travelJerk),
                        value = options.travelJerk,
                        range = 0f..maximumFeatureJerk,
                        steps = featureJerkSteps,
                        entryRange = 0f..2_000f,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(jerk = options.jerk.copy(travelJerk = it)),
                            )
                        },
                    )
                }
            }

            SlicingSettingsSection.SUPPORT -> SlicingPage(renderedSection) {
                SettingsGroupTitle(stringResource(R.string.supports))
                SettingsSwitch(
                    label = stringResource(R.string.enable_supports),
                    checked = options.supportEnabled,
                    onCheckedChange = { onOptionsChanged(options.copy(supportEnabled = it)) },
                )
                IntegerSettingField(
                    label = stringResource(R.string.enforce_support_layers),
                    value = options.supportCoverage.enforcedLayers,
                    maximum = 5_000,
                    suffix = stringResource(R.string.layers),
                    supportingText = stringResource(R.string.enforce_support_layers_hint),
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(
                                supportCoverage = options.supportCoverage.copy(enforcedLayers = it),
                            ),
                        )
                    },
                )
                if (supportAvailability.haveSupportMaterial || isSearchingSettings) {
                    SettingSlider(
                        label = stringResource(R.string.support_speed),
                        valueText = stringResource(R.string.print_speed_value, options.supportSpeed),
                        value = options.supportSpeed,
                        range = 1f..maximumFeatureSpeed,
                        steps = featureSpeedSteps,
                        entryRange = 1f..2_000f,
                        onValueChange = { onOptionsChanged(options.copy(supportSpeed = it)) },
                    )
                    if (
                        (supportAvailability.haveSupportMaterial && supportAvailability.haveInterface) ||
                        isSearchingSettings
                    ) {
                        SettingSlider(
                            label = stringResource(R.string.support_interface_speed),
                            valueText = stringResource(R.string.print_speed_value, options.supportInterfaceSpeed),
                            value = options.supportInterfaceSpeed,
                            range = 1f..maximumFeatureSpeed,
                            steps = featureSpeedSteps,
                            entryRange = 1f..2_000f,
                            onValueChange = {
                                onOptionsChanged(options.copy(supportInterfaceSpeed = it))
                            },
                        )
                    }
                    SettingSlider(
                        label = stringResource(R.string.support_line_width),
                        valueText = if (options.supportLineWidth == 0f) stringResource(R.string.automatic_layer_height)
                            else stringResource(R.string.millimeters_value_precise, options.supportLineWidth),
                        value = options.supportLineWidth,
                        range = minimumLineWidth..maximumLineWidth,
                        steps = lineWidthSteps,
                        onValueChange = { lineWidth ->
                            if (supportAvailability.treeKind == TreeSupportSettingsKind.ORGANIC) {
                                val tipDiameter = max(options.treeSupportTipDiameter, lineWidth)
                                onOptionsChanged(
                                    options.copy(
                                        supportLineWidth = lineWidth,
                                        treeSupportTipDiameter = tipDiameter,
                                        treeSupportOrganicBranchDiameter = max(
                                            options.treeSupportOrganicBranchDiameter,
                                            minimumOrganicTreeBranchDiameter(lineWidth, tipDiameter),
                                        ),
                                    ),
                                )
                            } else {
                                onOptionsChanged(options.copy(supportLineWidth = lineWidth))
                            }
                        },
                    )
                    SettingChoices(
                        settingLabel = stringResource(R.string.support_type),
                        entries = listOf("normal(auto)", "tree(auto)", "normal(manual)", "tree(manual)"),
                        selected = normalizedSupportType(options.supportType),
                        optionLabel = {
                            when (it) {
                                "tree(auto)" -> stringResource(R.string.tree_support_auto)
                                "normal(manual)" -> stringResource(R.string.normal_support_manual)
                                "tree(manual)" -> stringResource(R.string.tree_support_manual)
                                else -> stringResource(R.string.normal_support_auto)
                            }
                        },
                        onSelected = {
                            onOptionsChanged(
                                options.copy(
                                    supportType = it,
                                    supportStyle = normalizedSupportStyle(it, options.supportStyle),
                                ),
                            )
                        },
                    )
                    SettingChoices(
                        settingLabel = stringResource(R.string.support_style),
                        entries = compatibleSupportStyles(options.supportType),
                        selected = normalizedSupportStyle(options.supportType, options.supportStyle),
                        optionLabel = { enumLabel(it) },
                        onSelected = {
                            onOptionsChanged(
                                options.copy(
                                    supportStyle = normalizedSupportStyle(options.supportType, it),
                                ),
                            )
                        },
                    )
                    if (supportAvailability.treeKind != TreeSupportSettingsKind.NONE || isSearchingSettings) {
                        SettingsGroupTitle(stringResource(R.string.tree_support))
                        if (supportAvailability.treeKind == TreeSupportSettingsKind.BRANCHED || isSearchingSettings) {
                            SettingSlider(
                                label = stringResource(R.string.tree_support_branch_angle),
                                valueText = stringResource(R.string.degrees_value, options.treeSupportBranchAngle),
                                value = options.treeSupportBranchAngle,
                                range = 0f..60f,
                                steps = 59,
                                onValueChange = {
                                    onOptionsChanged(options.copy(treeSupportBranchAngle = it))
                                },
                            )
                            SettingSlider(
                                label = stringResource(R.string.tree_support_branch_distance),
                                valueText = stringResource(
                                    R.string.millimeters_value_precise,
                                    options.treeSupportBranchDistance,
                                ),
                                value = options.treeSupportBranchDistance,
                                range = 1f..10f,
                                steps = 89,
                                onValueChange = {
                                    onOptionsChanged(
                                        options.copy(treeSupportBranchDistance = it),
                                    )
                                },
                            )
                            SettingSlider(
                                label = stringResource(R.string.tree_support_branch_diameter),
                                valueText = stringResource(
                                    R.string.millimeters_value_precise,
                                    options.treeSupportBranchDiameter,
                                ),
                                value = options.treeSupportBranchDiameter,
                                range = 1f..10f,
                                steps = 89,
                                onValueChange = {
                                    onOptionsChanged(
                                        options.copy(treeSupportBranchDiameter = it),
                                    )
                                },
                            )
                        }
                        SettingSlider(
                            label = stringResource(R.string.tree_support_wall_count),
                            valueText = options.treeSupportWallCount.toString(),
                            value = options.treeSupportWallCount.toFloat(),
                            range = 0f..2f,
                            steps = 1,
                            whole = true,
                            onValueChange = {
                                onOptionsChanged(options.copy(treeSupportWallCount = it.roundToInt()))
                            },
                        )
                        if (supportAvailability.treeKind == TreeSupportSettingsKind.ORGANIC || isSearchingSettings) {
                            SettingSlider(
                                label = stringResource(R.string.tree_support_tip_diameter),
                                valueText = stringResource(
                                    R.string.millimeters_value_precise,
                                    options.treeSupportTipDiameter,
                                ),
                                value = options.treeSupportTipDiameter.coerceAtLeast(minimumOrganicTipDiameter),
                                range = minimumOrganicTipDiameter..maximumOrganicTipDiameter,
                                steps = ((maximumOrganicTipDiameter - minimumOrganicTipDiameter) * 10f)
                                    .roundToInt().coerceAtLeast(2) - 1,
                                onValueChange = {
                                    val tipDiameter = it
                                    onOptionsChanged(
                                        options.copy(
                                            treeSupportTipDiameter = tipDiameter,
                                            treeSupportOrganicBranchDiameter = max(
                                                options.treeSupportOrganicBranchDiameter,
                                                minimumOrganicTreeBranchDiameter(
                                                    options.supportLineWidth,
                                                    tipDiameter,
                                                ),
                                            ),
                                        ),
                                    )
                                },
                            )
                            SettingSlider(
                                label = stringResource(R.string.tree_support_organic_branch_angle),
                                valueText = stringResource(
                                    R.string.degrees_value,
                                    options.treeSupportOrganicBranchAngle,
                                ),
                                value = options.treeSupportOrganicBranchAngle,
                                range = 0f..60f,
                                steps = 59,
                                onValueChange = {
                                    onOptionsChanged(
                                        options.copy(treeSupportOrganicBranchAngle = it),
                                    )
                                },
                            )
                            SettingSlider(
                                label = stringResource(R.string.tree_support_organic_branch_distance),
                                valueText = stringResource(
                                    R.string.millimeters_value_precise,
                                    options.treeSupportOrganicBranchDistance,
                                ),
                                value = options.treeSupportOrganicBranchDistance,
                                range = 1f..10f,
                                steps = 89,
                                onValueChange = {
                                    onOptionsChanged(
                                        options.copy(
                                            treeSupportOrganicBranchDistance = it,
                                        ),
                                    )
                                },
                            )
                            SettingSlider(
                                label = stringResource(R.string.tree_support_organic_branch_diameter),
                                valueText = stringResource(
                                    R.string.millimeters_value_precise,
                                    options.treeSupportOrganicBranchDiameter,
                                ),
                                value = options.treeSupportOrganicBranchDiameter.coerceAtLeast(
                                    minimumOrganicBranchDiameter,
                                ),
                                range = minimumOrganicBranchDiameter..maximumOrganicBranchDiameter,
                                steps = ((maximumOrganicBranchDiameter - minimumOrganicBranchDiameter) * 10f)
                                    .roundToInt().coerceAtLeast(1) - 1,
                                onValueChange = {
                                    onOptionsChanged(
                                        options.copy(
                                            treeSupportOrganicBranchDiameter = it,
                                        ),
                                    )
                                },
                            )
                            SettingSlider(
                                label = stringResource(R.string.tree_support_branch_diameter_angle),
                                valueText = stringResource(
                                    R.string.degrees_value,
                                    options.treeSupportBranchDiameterAngle,
                                ),
                                value = options.treeSupportBranchDiameterAngle,
                                range = 0f..15f,
                                steps = 14,
                                onValueChange = {
                                    onOptionsChanged(
                                        options.copy(treeSupportBranchDiameterAngle = it),
                                    )
                                },
                            )
                            SettingSlider(
                                label = stringResource(R.string.tree_support_preferred_branch_angle),
                                valueText = stringResource(
                                    R.string.degrees_value,
                                    options.treeSupportPreferredBranchAngle,
                                ),
                                value = options.treeSupportPreferredBranchAngle,
                                range = 10f..85f,
                                steps = 74,
                                onValueChange = {
                                    onOptionsChanged(
                                        options.copy(treeSupportPreferredBranchAngle = it),
                                    )
                                },
                            )
                            SettingSlider(
                                label = stringResource(R.string.tree_support_branch_density),
                                valueText = stringResource(
                                    R.string.percent_value,
                                    options.treeSupportBranchDensity.roundToInt(),
                                ),
                                value = options.treeSupportBranchDensity,
                                range = 5f..max(35f, options.treeSupportBranchDensity),
                                steps = (max(35f, options.treeSupportBranchDensity) - 5f).roundToInt() - 1,
                                onValueChange = {
                                    onOptionsChanged(options.copy(treeSupportBranchDensity = it))
                                },
                            )
                        }
                        if (supportAvailability.treeKind == TreeSupportSettingsKind.BRANCHED || isSearchingSettings) {
                            SettingsSwitch(
                                label = stringResource(R.string.tree_support_adaptive_layer_height),
                                checked = options.treeSupportAdaptiveLayerHeight,
                                onCheckedChange = {
                                    onOptionsChanged(options.copy(treeSupportAdaptiveLayerHeight = it))
                                },
                            )
                            SettingsSwitch(
                                label = stringResource(R.string.tree_support_auto_brim),
                                checked = options.treeSupportAutoBrim,
                                onCheckedChange = {
                                    onOptionsChanged(options.copy(treeSupportAutoBrim = it))
                                },
                            )
                        }
                        if (
                            (
                                supportAvailability.treeKind == TreeSupportSettingsKind.BRANCHED &&
                                    !options.treeSupportAutoBrim
                                ) ||
                            isSearchingSettings
                        ) {
                            SettingSlider(
                                label = stringResource(R.string.tree_support_brim_width),
                                valueText = stringResource(
                                    R.string.millimeters_value_precise,
                                    options.treeSupportBrimWidth,
                                ),
                                value = options.treeSupportBrimWidth,
                                range = 0f..max(20f, options.treeSupportBrimWidth),
                                steps = (max(20f, options.treeSupportBrimWidth) * 10f).roundToInt() - 1,
                                onValueChange = {
                                    onOptionsChanged(
                                        options.copy(treeSupportBrimWidth = it),
                                    )
                                },
                            )
                        }
                    }
                    SettingsSwitch(
                        label = stringResource(R.string.support_on_build_plate_only),
                        checked = options.supportCoverage.onBuildPlateOnly,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    supportCoverage = options.supportCoverage.copy(onBuildPlateOnly = it),
                                ),
                            )
                        },
                    )
                    if (
                        (
                            supportAvailability.automatic &&
                                supportAvailability.treeKind != TreeSupportSettingsKind.NONE
                            ) ||
                        isSearchingSettings
                    ) {
                        SettingsSwitch(
                            label = stringResource(R.string.support_critical_regions_only),
                            checked = options.supportCoverage.criticalRegionsOnly,
                            onCheckedChange = {
                                onOptionsChanged(
                                    options.copy(
                                        supportCoverage = options.supportCoverage.copy(criticalRegionsOnly = it),
                                    ),
                                )
                            },
                        )
                    }
                    SettingsSwitch(
                        label = stringResource(R.string.support_remove_small_overhangs),
                        checked = options.supportCoverage.removeSmallOverhangs,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    supportCoverage = options.supportCoverage.copy(removeSmallOverhangs = it),
                                ),
                            )
                        },
                    )
                    SettingsSwitch(
                        label = stringResource(R.string.independent_support_layer_height),
                        checked = options.independentSupportLayerHeight,
                        onCheckedChange = {
                            onOptionsChanged(options.copy(independentSupportLayerHeight = it))
                        },
                    )
                    SettingChoices(
                        settingLabel = stringResource(R.string.support_base_pattern),
                        entries = listOf("default", "rectilinear", "rectilinear-grid", "lightning", "hollow"),
                        selected = options.supportBasePattern,
                        optionLabel = { enumLabel(it) },
                        onSelected = { onOptionsChanged(options.copy(supportBasePattern = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.support_pattern_angle),
                        valueText = stringResource(R.string.degrees_value, options.supportAdvanced.patternAngle),
                        value = options.supportAdvanced.patternAngle,
                        range = 0f..359f,
                        steps = 358,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    supportAdvanced = options.supportAdvanced.copy(patternAngle = it),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.support_base_pattern_spacing),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            options.supportBasePatternSpacing,
                        ),
                        value = options.supportBasePatternSpacing,
                        range = 0f..max(20f, options.supportBasePatternSpacing),
                        steps = (max(20f, options.supportBasePatternSpacing) / 0.1f)
                            .roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(supportBasePatternSpacing = it),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.support_expansion),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            options.supportExpansion,
                        ),
                        value = options.supportExpansion,
                        range = min(-10f, options.supportExpansion)..max(10f, options.supportExpansion),
                        steps = (
                            (max(10f, options.supportExpansion) - min(-10f, options.supportExpansion)) * 10f
                        ).roundToInt() - 1,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(supportExpansion = it),
                            )
                        },
                    )
                    SettingChoices(
                        settingLabel = stringResource(R.string.support_interface_pattern),
                        entries = listOf("auto", "rectilinear", "rectilinear_interlaced", "concentric", "grid"),
                        selected = options.supportInterfacePattern,
                        optionLabel = { enumLabel(it) },
                        onSelected = { onOptionsChanged(options.copy(supportInterfacePattern = it)) },
                    )
                    if (
                        (supportAvailability.haveSupportMaterial && supportAvailability.haveInterface) ||
                        isSearchingSettings
                    ) {
                        SettingsSwitch(
                            label = stringResource(R.string.support_interface_loop_pattern),
                            checked = options.supportInterfaceLoopPattern,
                            onCheckedChange = {
                                onOptionsChanged(options.copy(supportInterfaceLoopPattern = it))
                            },
                        )
                    }
                    SupportFlowSettings(
                        options = options,
                        showInterface = supportAvailability.haveSupportMaterial &&
                            supportAvailability.haveInterface || isSearchingSettings,
                        onOptionsChanged = onOptionsChanged,
                    )
                    SettingsGroupTitle(stringResource(R.string.support_filament_routing))
                    FilamentSlotSetting(
                        label = stringResource(R.string.support_filament),
                        filaments = options.resolvedFilamentSlots(),
                        filamentColors = options.previewFilamentColors(),
                        selectedSlot = options.supportFilament,
                        defaultLabel = stringResource(R.string.filament_default),
                        onSelected = {
                            onOptionsChanged(options.copy(supportFilament = it))
                        },
                    )
                    if (
                        (supportAvailability.haveSupportMaterial && supportAvailability.haveInterface) ||
                        isSearchingSettings
                    ) {
                        FilamentSlotSetting(
                            label = stringResource(R.string.support_interface_filament),
                            filaments = options.resolvedFilamentSlots(),
                            filamentColors = options.previewFilamentColors(),
                            selectedSlot = options.supportInterfaceFilament,
                            defaultLabel = stringResource(R.string.filament_default),
                            onSelected = {
                                onOptionsChanged(options.copy(supportInterfaceFilament = it))
                            },
                        )
                    }
                    SettingsSwitch(
                        label = stringResource(R.string.avoid_interface_filament_for_base),
                        checked = options.supportAdvanced.avoidInterfaceFilamentForBase,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    supportAdvanced = options.supportAdvanced.copy(avoidInterfaceFilamentForBase = it),
                                ),
                            )
                        },
                    )
                    if (supportAvailability.automatic || isSearchingSettings) {
                        SettingSlider(
                            label = stringResource(R.string.support_threshold_angle),
                            valueText = stringResource(R.string.degrees_value, options.supportAngle),
                            value = options.supportAngle,
                            range = 0f..90f,
                            steps = 89,
                            whole = true,
                            onValueChange = {
                                onOptionsChanged(options.copy(supportAngle = it))
                            },
                        )
                    }
                    if (
                        (supportAvailability.automatic && options.supportAngle.roundToInt() == 0) ||
                        isSearchingSettings
                    ) {
                        SettingChoices(
                            settingLabel = stringResource(R.string.support_threshold_overlap_unit),
                            entries = listOf("percent", "millimeters"),
                            selected = if (options.supportAdvanced.thresholdOverlapPercent) {
                                "percent"
                            } else {
                                "millimeters"
                            },
                            optionLabel = {
                                stringResource(if (it == "percent") R.string.percent_unit else R.string.millimeters_unit)
                            },
                            onSelected = {
                                val asPercent = it == "percent"
                                onOptionsChanged(
                                    options.copy(
                                        supportAdvanced = options.supportAdvanced.copy(
                                            thresholdOverlap = if (asPercent) 50f else 0.2f,
                                            thresholdOverlapPercent = asPercent,
                                        ),
                                    ),
                                )
                            },
                        )
                        SettingSlider(
                            label = stringResource(R.string.support_threshold_overlap),
                            valueText = if (options.supportAdvanced.thresholdOverlapPercent) {
                                stringResource(
                                    R.string.percent_value,
                                    options.supportAdvanced.thresholdOverlap.roundToInt(),
                                )
                            } else {
                                stringResource(
                                    R.string.millimeters_value_precise,
                                    options.supportAdvanced.thresholdOverlap,
                                )
                            },
                            value = options.supportAdvanced.thresholdOverlap,
                            range = if (options.supportAdvanced.thresholdOverlapPercent) 0f..100f else 0f..0.5f,
                            steps = if (options.supportAdvanced.thresholdOverlapPercent) 99 else 49,
                            onValueChange = {
                                val value = if (options.supportAdvanced.thresholdOverlapPercent) {
                                    it
                                } else {
                                    it
                                }
                                onOptionsChanged(
                                    options.copy(
                                        supportAdvanced = options.supportAdvanced.copy(thresholdOverlap = value),
                                    ),
                                )
                            },
                        )
                    }
                    SettingSlider(
                        label = stringResource(R.string.support_top_interface_layers),
                        valueText = options.supportInterfaceTopLayers.toString(),
                        value = options.supportInterfaceTopLayers.toFloat(),
                        range = 0f..20f,
                        steps = 19,
                        whole = true,
                        onValueChange = { onOptionsChanged(options.copy(supportInterfaceTopLayers = it.roundToInt())) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.support_bottom_interface_layers),
                        valueText = if (options.supportInterfaceBottomLayers < 0) {
                            stringResource(R.string.same_as_top)
                        } else {
                            options.supportInterfaceBottomLayers.toString()
                        },
                        value = options.supportInterfaceBottomLayers.toFloat(),
                        range = -1f..20f,
                        steps = 20,
                        whole = true,
                        onValueChange = { onOptionsChanged(options.copy(supportInterfaceBottomLayers = it.roundToInt())) },
                    )
                    if (
                        (
                            supportAvailability.haveSupportMaterial &&
                                supportAvailability.haveInterface &&
                                !supportAvailability.ironingActive
                            ) ||
                        isSearchingSettings
                    ) {
                        SettingSlider(
                            label = stringResource(R.string.support_interface_spacing),
                            valueText = stringResource(
                                R.string.millimeters_value_precise,
                                options.supportInterfaceSpacing,
                            ),
                            value = options.supportInterfaceSpacing,
                            range = 0f..max(2f, options.supportInterfaceSpacing),
                            steps = (max(2f, options.supportInterfaceSpacing) / 0.05f)
                                .roundToInt().coerceAtLeast(2) - 1,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        supportInterfaceSpacing = it,
                                    ),
                                )
                            },
                        )
                    }
                    if (
                        (supportAvailability.haveSupportMaterial && supportAvailability.haveInterface) ||
                        isSearchingSettings
                    ) {
                        SettingSlider(
                            label = stringResource(R.string.support_bottom_interface_spacing),
                            valueText = stringResource(
                                R.string.millimeters_value_precise,
                                options.supportBottomInterfaceSpacing,
                            ),
                            value = options.supportBottomInterfaceSpacing,
                            range = 0f..max(2f, options.supportBottomInterfaceSpacing),
                            steps = (max(2f, options.supportBottomInterfaceSpacing) / 0.05f)
                                .roundToInt().coerceAtLeast(2) - 1,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        supportBottomInterfaceSpacing = it,
                                    ),
                                )
                            },
                        )
                    }
                    SettingSlider(
                        label = stringResource(R.string.support_top_z_distance),
                        valueText = stringResource(R.string.millimeters_value_precise, options.supportTopZDistance),
                        value = options.supportTopZDistance,
                        range = 0f..max(2f, options.supportTopZDistance),
                        steps = (max(2f, options.supportTopZDistance) / 0.02f).roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = { onOptionsChanged(options.copy(supportTopZDistance = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.support_bottom_z_distance),
                        valueText = stringResource(R.string.millimeters_value_precise, options.supportBottomZDistance),
                        value = options.supportBottomZDistance,
                        range = 0f..max(2f, options.supportBottomZDistance),
                        steps = (max(2f, options.supportBottomZDistance) / 0.02f).roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = { onOptionsChanged(options.copy(supportBottomZDistance = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.support_object_xy_distance),
                        valueText = stringResource(R.string.millimeters_value_precise, options.supportObjectXYDistance),
                        value = options.supportObjectXYDistance,
                        range = 0f..max(5f, options.supportObjectXYDistance),
                        steps = (max(5f, options.supportObjectXYDistance) / 0.05f).roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = { onOptionsChanged(options.copy(supportObjectXYDistance = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.support_object_first_layer_gap),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            options.supportAdvanced.objectFirstLayerGap,
                        ),
                        value = options.supportAdvanced.objectFirstLayerGap,
                        range = 0f..max(2f, options.supportAdvanced.objectFirstLayerGap),
                        steps = (max(2f, options.supportAdvanced.objectFirstLayerGap) / 0.02f)
                            .roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    supportAdvanced = options.supportAdvanced.copy(
                                        objectFirstLayerGap = it,
                                    ),
                                ),
                            )
                        },
                    )
                    if (supportAvailability.canIron || isSearchingSettings) {
                        SettingsGroupTitle(stringResource(R.string.support_ironing))
                        SettingsSwitch(
                            label = stringResource(R.string.support_ironing),
                            checked = options.supportAdvanced.ironingEnabled,
                            onCheckedChange = {
                                onOptionsChanged(
                                    options.copy(supportAdvanced = options.supportAdvanced.copy(ironingEnabled = it)),
                                )
                            },
                        )
                    }
                    if (supportAvailability.ironingActive || isSearchingSettings) {
                        SettingChoices(
                            settingLabel = stringResource(R.string.support_ironing_pattern),
                            entries = listOf("rectilinear", "concentric"),
                            selected = options.supportAdvanced.ironingPattern,
                            optionLabel = { enumLabel(it) },
                            onSelected = {
                                onOptionsChanged(
                                    options.copy(supportAdvanced = options.supportAdvanced.copy(ironingPattern = it)),
                                )
                            },
                        )
                        SettingSlider(
                            label = stringResource(R.string.support_ironing_flow),
                            valueText = stringResource(
                                R.string.percent_value,
                                options.supportAdvanced.ironingFlow.roundToInt(),
                            ),
                            value = options.supportAdvanced.ironingFlow,
                            range = 0f..100f,
                            steps = 99,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        supportAdvanced = options.supportAdvanced.copy(
                                            ironingFlow = it,
                                        ),
                                    ),
                                )
                            },
                        )
                        SettingSlider(
                            label = stringResource(R.string.support_ironing_spacing),
                            valueText = stringResource(
                                R.string.millimeters_value_precise,
                                options.supportAdvanced.ironingSpacing,
                            ),
                            value = options.supportAdvanced.ironingSpacing,
                            range = 0f..1f,
                            steps = 99,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        supportAdvanced = options.supportAdvanced.copy(
                                            ironingSpacing = it,
                                        ),
                                    ),
                                )
                            },
                        )
                    }
                }
            }

            SlicingSettingsSection.OTHERS -> SlicingPage(renderedSection) {
                val notesLabel = stringResource(R.string.configuration_notes)
                if (settingMatchesQuery(notesLabel)) {
                    OutlinedTextField(
                        value = options.quality.notes,
                        onValueChange = { candidate ->
                            if (candidate.toByteArray(Charsets.UTF_8).size <= MAX_PROFILE_NOTES_BYTES) {
                                onOptionsChanged(
                                    options.copy(quality = options.quality.copy(notes = candidate)),
                                )
                            }
                        },
                        label = { Text(notesLabel) },
                        minLines = 3,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SettingsGroupTitle(stringResource(R.string.fuzzy_skin))
                SettingChoices(
                    settingLabel = stringResource(R.string.fuzzy_skin_type),
                    entries = listOf("none", "external", "all", "allwalls"),
                    selected = options.fuzzySkin.type,
                    optionLabel = {
                        stringResource(
                            when (it) {
                                "external" -> R.string.fuzzy_skin_external
                                "all" -> R.string.fuzzy_skin_all
                                "allwalls" -> R.string.fuzzy_skin_all_walls
                                else -> R.string.fuzzy_skin_none
                            },
                        )
                    },
                    onSelected = {
                        onOptionsChanged(options.copy(fuzzySkin = options.fuzzySkin.copy(type = it)))
                    },
                )
                if (options.fuzzySkin.type != "none" || settingsQuery.isNotBlank()) {
                    SettingsSwitch(
                        label = stringResource(R.string.fuzzy_skin_first_layer),
                        checked = options.fuzzySkin.firstLayer,
                        onCheckedChange = {
                            onOptionsChanged(options.copy(fuzzySkin = options.fuzzySkin.copy(firstLayer = it)))
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.fuzzy_skin_point_distance),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            options.fuzzySkin.pointDistance,
                        ),
                        value = options.fuzzySkin.pointDistance,
                        range = 0f..5f,
                        steps = 499,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    fuzzySkin = options.fuzzySkin.copy(
                                        pointDistance = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.fuzzy_skin_thickness),
                        valueText = stringResource(R.string.millimeters_value_precise, options.fuzzySkin.thickness),
                        value = options.fuzzySkin.thickness,
                        range = 0f..1f,
                        steps = 99,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    fuzzySkin = options.fuzzySkin.copy(
                                        thickness = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingChoices(
                        settingLabel = stringResource(R.string.fuzzy_skin_mode),
                        entries = if (options.wallGenerator == "arachne") {
                            listOf("displacement", "extrusion", "combined")
                        } else {
                            listOf("displacement")
                        },
                        selected = if (options.wallGenerator == "arachne") {
                            options.fuzzySkin.mode
                        } else {
                            "displacement"
                        },
                        optionLabel = { enumLabel(it) },
                        onSelected = {
                            onOptionsChanged(options.copy(fuzzySkin = options.fuzzySkin.copy(mode = it)))
                        },
                    )
                    SettingChoices(
                        settingLabel = stringResource(R.string.fuzzy_skin_noise),
                        entries = listOf("classic", "perlin", "billow", "ridgedmulti", "voronoi"),
                        selected = options.fuzzySkin.noiseType,
                        optionLabel = { enumLabel(it) },
                        onSelected = {
                            onOptionsChanged(options.copy(fuzzySkin = options.fuzzySkin.copy(noiseType = it)))
                        },
                    )
                    if (options.fuzzySkin.noiseType != "classic" || settingsQuery.isNotBlank()) {
                        SettingSlider(
                            label = stringResource(R.string.fuzzy_skin_scale),
                            valueText = String.format(Locale.US, "%.1f", options.fuzzySkin.scale),
                            value = options.fuzzySkin.scale,
                            range = 0.1f..max(20f, options.fuzzySkin.scale),
                            steps = ((max(20f, options.fuzzySkin.scale) - 0.1f) * 10f).roundToInt() - 1,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        fuzzySkin = options.fuzzySkin.copy(
                                            scale = it,
                                        ),
                                    ),
                                )
                            },
                        )
                    }
                    if (options.fuzzySkin.noiseType !in setOf("classic", "voronoi") || settingsQuery.isNotBlank()) {
                        SettingSlider(
                            label = stringResource(R.string.fuzzy_skin_octaves),
                            valueText = options.fuzzySkin.octaves.toString(),
                            value = options.fuzzySkin.octaves.toFloat(),
                            range = 1f..10f,
                            steps = 8,
                            whole = true,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(fuzzySkin = options.fuzzySkin.copy(octaves = it.roundToInt())),
                                )
                            },
                        )
                    }
                    if (options.fuzzySkin.noiseType in setOf("perlin", "billow") || settingsQuery.isNotBlank()) {
                        SettingSlider(
                            label = stringResource(R.string.fuzzy_skin_persistence),
                            valueText = String.format(Locale.US, "%.2f", options.fuzzySkin.persistence),
                            value = options.fuzzySkin.persistence,
                            range = 0.01f..1f,
                            steps = 98,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        fuzzySkin = options.fuzzySkin.copy(
                                            persistence = it,
                                        ),
                                    ),
                                )
                            },
                        )
                    }
                }
                SettingsGroupTitle(stringResource(R.string.print_sequence))
                SettingChoices(
                    settingLabel = stringResource(R.string.print_sequence),
                    entries = listOf("by layer", "by object"),
                    selected = options.printSequence,
                    optionLabel = {
                        stringResource(
                            if (it == "by object") R.string.print_by_object else R.string.print_by_layer,
                        )
                    },
                    onSelected = { sequence ->
                        onOptionsChanged(options.withPrintSequenceSelection(sequence))
                    },
                )
                if (options.printSequence == "by layer" || settingsQuery.isNotBlank()) {
                    SettingChoices(
                        settingLabel = stringResource(R.string.intra_layer_order),
                        entries = listOf("default", "as_obj_list"),
                        selected = options.printOrder,
                        optionLabel = {
                            stringResource(
                                if (it == "as_obj_list") {
                                    R.string.order_as_object_list
                                } else {
                                    R.string.order_default
                                },
                            )
                        },
                        onSelected = { onOptionsChanged(options.copy(printOrder = it)) },
                    )
                }
                SettingsGroupTitle(stringResource(R.string.gcode_output))
                SettingsSwitch(
                    label = stringResource(R.string.label_objects),
                    checked = options.gcodeSettings.labelObjects,
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                gcodeSettings = options.gcodeSettings.copy(labelObjects = it),
                            ),
                        )
                    },
                )
                SettingsSwitch(
                    label = stringResource(R.string.exclude_objects),
                    checked = options.gcodeSettings.excludeObjects,
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                gcodeSettings = options.gcodeSettings.copy(excludeObjects = it),
                            ),
                        )
                    },
                )
                SettingsSwitch(
                    label = stringResource(R.string.verbose_gcode),
                    checked = options.gcodeSettings.verboseComments,
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                gcodeSettings = options.gcodeSettings.copy(verboseComments = it),
                            ),
                        )
                    },
                )
                SettingsSwitch(
                    label = stringResource(R.string.gcode_line_numbers),
                    checked = options.gcodeSettings.addLineNumbers,
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                gcodeSettings = options.gcodeSettings.copy(addLineNumbers = it),
                            ),
                        )
                    },
                )
                SettingChoices(
                    settingLabel = stringResource(R.string.timelapse),
                    entries = listOf("traditional", "smooth"),
                    selected = options.gcodeSettings.timelapseType,
                    optionLabel = {
                        stringResource(
                            if (it == "smooth") {
                                R.string.timelapse_smooth
                            } else {
                                R.string.timelapse_traditional
                            },
                        )
                    },
                    onSelected = { type ->
                        onOptionsChanged(options.withTimelapseSelection(type))
                    },
                )
                FilenameFormatSetting(
                    value = options.gcodeSettings.filenameFormat,
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(
                                gcodeSettings = options.gcodeSettings.copy(filenameFormat = it),
                            ),
                        )
                    },
                )
                SpiralVaseSettings(
                    options = options,
                    showInactive = settingsQuery.isNotBlank(),
                    onOptionsChanged = onOptionsChanged,
                )
                SettingsGroupTitle(stringResource(R.string.prime_tower))
                SettingsSwitch(
                    label = stringResource(R.string.enable_prime_tower),
                    checked = options.wipeTowerEnabled,
                    onCheckedChange = { onOptionsChanged(options.copy(wipeTowerEnabled = it)) },
                )
                if (options.wipeTowerEnabled || settingsQuery.isNotBlank()) {
                    SettingSlider(
                        label = stringResource(R.string.prime_tower_width),
                        valueText = stringResource(R.string.millimeters_value_precise, options.wipeTowerWidth),
                        value = options.wipeTowerWidth,
                        range = 10f..max(100f, options.wipeTowerWidth),
                        steps = (max(100f, options.wipeTowerWidth) - 10f).roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = {
                            onOptionsChanged(options.copy(wipeTowerWidth = it))
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.prime_volume),
                        valueText = stringResource(
                            R.string.cubic_millimeters_value,
                            options.multiMaterial.primeVolume,
                        ),
                        value = options.multiMaterial.primeVolume,
                        range = 1f..max(200f, options.multiMaterial.primeVolume),
                        steps = (max(200f, options.multiMaterial.primeVolume) - 1f).roundToInt() - 1,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        primeVolume = it,
                                    ),
                                ),
                            )
                        },
                    )
                    val minimumTowerX = options.bedOriginX
                    val maximumTowerX = (options.bedOriginX + options.bedSizeX)
                        .coerceAtLeast(minimumTowerX + 1f)
                    val minimumTowerY = options.bedOriginY
                    val maximumTowerY = (options.bedOriginY + options.bedSizeY)
                        .coerceAtLeast(minimumTowerY + 1f)
                    SettingsGroupTitle(stringResource(R.string.prime_tower_position))
                    SettingSlider(
                        label = stringResource(R.string.prime_tower_position_x),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            options.multiMaterial.primeTowerPositionX,
                        ),
                        value = options.multiMaterial.primeTowerPositionX.coerceIn(
                            minimumTowerX,
                            maximumTowerX,
                        ),
                        range = minimumTowerX..maximumTowerX,
                        steps = ((maximumTowerX - minimumTowerX) * 2f)
                            .roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        primeTowerPositionX = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.prime_tower_position_y),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            options.multiMaterial.primeTowerPositionY,
                        ),
                        value = options.multiMaterial.primeTowerPositionY.coerceIn(
                            minimumTowerY,
                            maximumTowerY,
                        ),
                        range = minimumTowerY..maximumTowerY,
                        steps = ((maximumTowerY - minimumTowerY) * 2f)
                            .roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        primeTowerPositionY = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.prime_tower_brim_width),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            options.multiMaterial.primeTowerBrimWidth,
                        ),
                        value = options.multiMaterial.primeTowerBrimWidth,
                        range = 0f..max(20f, options.multiMaterial.primeTowerBrimWidth),
                        steps = (max(20f, options.multiMaterial.primeTowerBrimWidth) * 2f)
                            .roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        primeTowerBrimWidth = it,
                                    ),
                                ),
                            )
                        },
                    )
                    PrimeTowerBrimChamferSettings(
                        settings = options.multiMaterial,
                        showInactive = settingsQuery.isNotBlank(),
                        onChanged = {
                            onOptionsChanged(options.copy(multiMaterial = it))
                        },
                    )
                    PurgeMultiplierSettings(
                        settings = options.multiMaterial,
                        showInactive = settingsQuery.isNotBlank(),
                        onChanged = {
                            onOptionsChanged(options.copy(multiMaterial = it))
                        },
                    )
                    PrimeTowerStructureSettings(
                        settings = options.multiMaterial,
                        showInactive = settingsQuery.isNotBlank(),
                        onChanged = {
                            onOptionsChanged(options.copy(multiMaterial = it))
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.wipe_tower_rotation_angle),
                        valueText = stringResource(
                            R.string.degrees_value,
                            options.multiMaterial.wipeTowerRotationAngle,
                        ),
                        value = options.multiMaterial.wipeTowerRotationAngle.coerceIn(0f, 359f),
                        range = 0f..359f,
                        steps = 358,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        wipeTowerRotationAngle = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.wipe_tower_bridging),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            options.multiMaterial.wipeTowerBridging,
                        ),
                        value = options.multiMaterial.wipeTowerBridging,
                        range = 0f..max(100f, options.multiMaterial.wipeTowerBridging),
                        steps = (max(100f, options.multiMaterial.wipeTowerBridging) * 2f)
                            .roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        wipeTowerBridging = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.wipe_tower_extra_spacing),
                        valueText = stringResource(
                            R.string.percent_value,
                            options.multiMaterial.wipeTowerExtraSpacing.roundToInt(),
                        ),
                        value = options.multiMaterial.wipeTowerExtraSpacing.coerceIn(100f, 300f),
                        range = 100f..300f,
                        steps = 199,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        wipeTowerExtraSpacing = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.wipe_tower_extra_flow),
                        valueText = stringResource(
                            R.string.percent_value,
                            options.multiMaterial.wipeTowerExtraFlow.roundToInt(),
                        ),
                        value = options.multiMaterial.wipeTowerExtraFlow.coerceIn(100f, 300f),
                        range = 100f..300f,
                        steps = 199,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        wipeTowerExtraFlow = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.wipe_tower_max_purge_speed),
                        valueText = stringResource(
                            R.string.print_speed_value,
                            options.multiMaterial.wipeTowerMaxPurgeSpeed,
                        ),
                        value = options.multiMaterial.wipeTowerMaxPurgeSpeed,
                        range = 10f..max(300f, options.multiMaterial.wipeTowerMaxPurgeSpeed),
                        steps = (max(300f, options.multiMaterial.wipeTowerMaxPurgeSpeed) - 10f)
                            .roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        wipeTowerMaxPurgeSpeed = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingChoices(
                        settingLabel = stringResource(R.string.wipe_tower_wall_type),
                        entries = listOf("rectangle", "cone", "rib"),
                        selected = options.multiMaterial.wipeTowerWallType,
                        optionLabel = {
                            when (it) {
                                "cone" -> stringResource(R.string.wipe_tower_wall_cone)
                                "rib" -> stringResource(R.string.wipe_tower_wall_rib)
                                else -> stringResource(R.string.wipe_tower_wall_rectangle)
                            }
                        },
                        onSelected = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(wipeTowerWallType = it),
                                ),
                            )
                        },
                    )
                    if (options.multiMaterial.wipeTowerWallType == "cone" || settingsQuery.isNotBlank()) {
                        SettingSlider(
                            label = stringResource(R.string.wipe_tower_cone_angle),
                            valueText = stringResource(
                                R.string.degrees_value,
                                options.multiMaterial.wipeTowerConeAngle,
                            ),
                            value = options.multiMaterial.wipeTowerConeAngle.coerceIn(0f, 90f),
                            range = 0f..90f,
                            steps = 89,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        multiMaterial = options.multiMaterial.copy(
                                            wipeTowerConeAngle = it,
                                        ),
                                    ),
                                )
                            },
                        )
                    }
                    if (options.multiMaterial.wipeTowerWallType == "rib" || settingsQuery.isNotBlank()) {
                        SettingSlider(
                            label = stringResource(R.string.wipe_tower_extra_rib_length),
                            valueText = stringResource(
                                R.string.millimeters_value_precise,
                                options.multiMaterial.wipeTowerExtraRibLength,
                            ),
                            value = options.multiMaterial.wipeTowerExtraRibLength,
                            range = min(-300f, options.multiMaterial.wipeTowerExtraRibLength)..
                                max(300f, options.multiMaterial.wipeTowerExtraRibLength),
                            steps = (
                                (max(300f, options.multiMaterial.wipeTowerExtraRibLength) -
                                    min(-300f, options.multiMaterial.wipeTowerExtraRibLength)) * 2f
                            ).roundToInt().coerceAtLeast(2) - 1,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        multiMaterial = options.multiMaterial.copy(
                                            wipeTowerExtraRibLength = it,
                                        ),
                                    ),
                                )
                            },
                        )
                        SettingSlider(
                            label = stringResource(R.string.wipe_tower_rib_width),
                            valueText = stringResource(
                                R.string.millimeters_value_precise,
                                options.multiMaterial.wipeTowerRibWidth,
                            ),
                            value = options.multiMaterial.wipeTowerRibWidth,
                            range = 0f..max(50f, options.multiMaterial.wipeTowerRibWidth),
                            steps = (max(50f, options.multiMaterial.wipeTowerRibWidth) * 2f)
                                .roundToInt().coerceAtLeast(2) - 1,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        multiMaterial = options.multiMaterial.copy(
                                            wipeTowerRibWidth = it,
                                        ),
                                    ),
                                )
                            },
                        )
                        SettingsSwitch(
                            label = stringResource(R.string.wipe_tower_fillet_wall),
                            checked = options.multiMaterial.wipeTowerFilletWall,
                            onCheckedChange = {
                                onOptionsChanged(
                                    options.copy(
                                        multiMaterial = options.multiMaterial.copy(wipeTowerFilletWall = it),
                                    ),
                                )
                            },
                        )
                    }
                    SettingsSwitch(
                        label = stringResource(R.string.wipe_tower_no_sparse_layers),
                        checked = options.multiMaterial.wipeTowerNoSparseLayers,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        wipeTowerNoSparseLayers = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingsSwitch(
                        label = stringResource(R.string.single_extruder_multi_material_priming),
                        checked = options.multiMaterial.singleExtruderMultiMaterialPriming,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        singleExtruderMultiMaterialPriming = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingsGroupTitle(stringResource(R.string.flush_options))
                    SettingsSwitch(
                        label = stringResource(R.string.flush_into_infill),
                        checked = options.multiMaterial.flushIntoInfill,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(flushIntoInfill = it),
                                ),
                            )
                        },
                    )
                    SettingsSwitch(
                        label = stringResource(R.string.flush_into_support),
                        checked = options.multiMaterial.flushIntoSupport,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(flushIntoSupport = it),
                                ),
                            )
                        },
                    )
                    SettingsSwitch(
                        label = stringResource(R.string.flush_into_objects),
                        checked = options.multiMaterial.flushIntoObjects,
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(flushIntoObjects = it),
                                ),
                            )
                        },
                    )
                }
                if (maximumFilamentSlot > 1) {
                    if (options.printerProfile.singleExtruderMultiMaterial) {
                        SettingsGroupTitle(stringResource(R.string.filament_changes))
                        DirectionalPurgeSetting(
                            options = options,
                            onChanged = {
                                onOptionsChanged(options.copy(multiMaterial = it))
                            },
                        )
                    }
                    SettingsGroupTitle(stringResource(R.string.filament_for_features))
                    FilamentSlotSetting(
                        label = stringResource(R.string.wall_filament),
                        filaments = options.resolvedFilamentSlots(),
                        filamentColors = options.previewFilamentColors(),
                        selectedSlot = options.featureFilaments.wallFilament,
                        onSelected = {
                            onOptionsChanged(
                                options.copy(
                                    featureFilaments = options.featureFilaments.copy(
                                        wallFilament = it,
                                    ),
                                ),
                            )
                        },
                    )
                    FilamentSlotSetting(
                        label = stringResource(R.string.solid_infill_filament),
                        filaments = options.resolvedFilamentSlots(),
                        filamentColors = options.previewFilamentColors(),
                        selectedSlot = options.featureFilaments.solidInfillFilament,
                        onSelected = {
                            onOptionsChanged(
                                options.copy(
                                    featureFilaments = options.featureFilaments.copy(
                                        solidInfillFilament = it,
                                    ),
                                ),
                            )
                        },
                    )
                    FilamentSlotSetting(
                        label = stringResource(R.string.wipe_tower_filament),
                        filaments = options.resolvedFilamentSlots(),
                        filamentColors = options.previewFilamentColors(),
                        selectedSlot = options.featureFilaments.wipeTowerFilament,
                        defaultLabel = stringResource(R.string.filament_automatic),
                        onSelected = {
                            onOptionsChanged(
                                options.copy(
                                    featureFilaments = options.featureFilaments.copy(
                                        wipeTowerFilament = it,
                                    ),
                                ),
                            )
                        },
                    )
                }
                SettingsGroupTitle(stringResource(R.string.ooze_prevention))
                SettingsSwitch(
                    label = stringResource(R.string.ooze_prevention),
                    checked = options.multiMaterial.oozePrevention,
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                multiMaterial = options.multiMaterial.copy(oozePrevention = it),
                            ),
                        )
                    },
                )
                if (options.multiMaterial.oozePrevention || settingsQuery.isNotBlank()) {
                    val temperatureDeltaLimit = max(100, kotlin.math.abs(options.multiMaterial.standbyTemperatureDelta))
                    SettingSlider(
                        label = stringResource(R.string.standby_temperature_delta),
                        valueText = stringResource(
                            R.string.celsius_value,
                            options.multiMaterial.standbyTemperatureDelta,
                        ),
                        value = options.multiMaterial.standbyTemperatureDelta.toFloat(),
                        range = -temperatureDeltaLimit.toFloat()..temperatureDeltaLimit.toFloat(),
                        steps = temperatureDeltaLimit * 2 - 1,
                        whole = true,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        standbyTemperatureDelta = it.roundToInt(),
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.preheat_time),
                        valueText = stringResource(
                            R.string.seconds_value,
                            options.multiMaterial.preheatTime,
                        ),
                        value = options.multiMaterial.preheatTime.coerceIn(0f, 120f),
                        range = 0f..120f,
                        steps = 119,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        preheatTime = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.preheat_delta_temperature),
                        valueText = stringResource(
                            R.string.celsius_value,
                            options.multiMaterial.preheatDeltaTemperature,
                        ),
                        value = options.multiMaterial.preheatDeltaTemperature.toFloat(),
                        range = -50f..50f,
                        steps = 99,
                        whole = true,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        preheatDeltaTemperature = it.roundToInt(),
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.preheat_steps),
                        valueText = options.multiMaterial.preheatSteps.toString(),
                        value = options.multiMaterial.preheatSteps.toFloat(),
                        range = 1f..10f,
                        steps = 8,
                        whole = true,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        preheatSteps = it.roundToInt(),
                                    ),
                                ),
                            )
                        },
                    )
                }
                SettingsSwitch(
                    label = stringResource(R.string.interface_shells),
                    checked = options.multiMaterial.interfaceShells,
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                multiMaterial = options.multiMaterial.copy(interfaceShells = it),
                            ),
                        )
                    },
                )
                SettingsGroupTitle(stringResource(R.string.material_interlocking))
                SettingsSwitch(
                    label = stringResource(R.string.interlocking_beam),
                    checked = options.multiMaterial.interlockingBeam,
                    onCheckedChange = {
                        onOptionsChanged(
                            options.copy(
                                multiMaterial = options.multiMaterial.copy(
                                    interlockingBeam = it,
                                    segmentedRegionInterlockingDepth = if (it) {
                                        0f
                                    } else {
                                        options.multiMaterial.segmentedRegionInterlockingDepth
                                    },
                                ),
                            ),
                        )
                    },
                )
                if (!options.multiMaterial.interlockingBeam || settingsQuery.isNotBlank()) {
                    val segmentedWidthMaximum = max(
                        20f,
                        options.multiMaterial.segmentedRegionMaxWidth,
                    )
                    SettingSlider(
                        label = stringResource(R.string.segmented_region_max_width),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            options.multiMaterial.segmentedRegionMaxWidth,
                        ),
                        value = options.multiMaterial.segmentedRegionMaxWidth,
                        range = 0f..segmentedWidthMaximum,
                        steps = (segmentedWidthMaximum * 10f).roundToInt().coerceAtLeast(2) - 1,
                        enabled = !options.multiMaterial.interlockingBeam,
                        gate = SettingGate(R.string.value_locked_beam, R.string.interlocking_beam),
                        onValueChange = { rawValue ->
                            val width = rawValue
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        segmentedRegionMaxWidth = width,
                                        segmentedRegionInterlockingDepth = if (width == 0f) {
                                            0f
                                        } else {
                                            options.multiMaterial.segmentedRegionInterlockingDepth
                                                .coerceAtMost(width)
                                        },
                                    ),
                                ),
                            )
                        },
                    )
                    if (
                        options.multiMaterial.segmentedRegionMaxWidth > 0f ||
                        settingsQuery.isNotBlank()
                    ) {
                        val depthMaximum = options.multiMaterial.segmentedRegionMaxWidth
                            .coerceAtLeast(0.1f)
                        SettingSlider(
                            label = stringResource(R.string.segmented_region_interlocking_depth),
                            valueText = stringResource(
                                R.string.millimeters_value_precise,
                                options.multiMaterial.segmentedRegionInterlockingDepth,
                            ),
                            value = options.multiMaterial.segmentedRegionInterlockingDepth,
                            range = 0f..depthMaximum,
                            steps = (depthMaximum * 10f).roundToInt().coerceAtLeast(2) - 1,
                            enabled = !options.multiMaterial.interlockingBeam &&
                                options.multiMaterial.segmentedRegionMaxWidth > 0f,
                            gate = if (options.multiMaterial.interlockingBeam) {
                                SettingGate(R.string.value_locked_beam, R.string.interlocking_beam)
                            } else SettingGate(R.string.value_locked_depth, R.string.segmented_region_max_width),
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        multiMaterial = options.multiMaterial.copy(
                                            segmentedRegionInterlockingDepth =
                                                it,
                                        ),
                                    ),
                                )
                            },
                        )
                    }
                }
                if (options.multiMaterial.interlockingBeam || settingsQuery.isNotBlank()) {
                    val beamWidthMaximum = max(10f, options.multiMaterial.interlockingBeamWidth)
                    SettingSlider(
                        label = stringResource(R.string.interlocking_beam_width),
                        valueText = stringResource(
                            R.string.millimeters_value_precise,
                            options.multiMaterial.interlockingBeamWidth,
                        ),
                        value = options.multiMaterial.interlockingBeamWidth,
                        range = 0.01f..beamWidthMaximum,
                        steps = ((beamWidthMaximum - 0.01f) / 0.01f).roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        interlockingBeamWidth = it,
                                    ),
                                ),
                            )
                        },
                    )
                    SettingSlider(
                        label = stringResource(R.string.interlocking_orientation),
                        valueText = stringResource(
                            R.string.degrees_value,
                            options.multiMaterial.interlockingOrientation,
                        ),
                        value = options.multiMaterial.interlockingOrientation.coerceIn(0f, 360f),
                        range = 0f..360f,
                        steps = 719,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        interlockingOrientation = it,
                                    ),
                                ),
                            )
                        },
                    )
                    val layerMaximum = max(20, options.multiMaterial.interlockingBeamLayerCount)
                    SettingSlider(
                        label = stringResource(R.string.interlocking_beam_layer_count),
                        valueText = options.multiMaterial.interlockingBeamLayerCount.toString(),
                        value = options.multiMaterial.interlockingBeamLayerCount.toFloat(),
                        range = 1f..layerMaximum.toFloat(),
                        steps = (layerMaximum - 2).coerceAtLeast(0),
                        whole = true,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        interlockingBeamLayerCount = it.roundToInt(),
                                    ),
                                ),
                            )
                        },
                    )
                    val depthMaximum = max(20, options.multiMaterial.interlockingDepth)
                    SettingSlider(
                        label = stringResource(R.string.interlocking_depth),
                        valueText = options.multiMaterial.interlockingDepth.toString(),
                        value = options.multiMaterial.interlockingDepth.toFloat(),
                        range = 1f..depthMaximum.toFloat(),
                        steps = (depthMaximum - 2).coerceAtLeast(0),
                        whole = true,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        interlockingDepth = it.roundToInt(),
                                    ),
                                ),
                            )
                        },
                    )
                    val avoidanceMaximum = max(20, options.multiMaterial.interlockingBoundaryAvoidance)
                    SettingSlider(
                        label = stringResource(R.string.interlocking_boundary_avoidance),
                        valueText = options.multiMaterial.interlockingBoundaryAvoidance.toString(),
                        value = options.multiMaterial.interlockingBoundaryAvoidance.toFloat(),
                        range = 0f..avoidanceMaximum.toFloat(),
                        steps = (avoidanceMaximum - 1).coerceAtLeast(0),
                        whole = true,
                        onValueChange = {
                            onOptionsChanged(
                                options.copy(
                                    multiMaterial = options.multiMaterial.copy(
                                        interlockingBoundaryAvoidance = it.roundToInt(),
                                    ),
                                ),
                            )
                        },
                    )
                }
                SettingsGroupTitle(stringResource(R.string.bed_adhesion))
                SettingSlider(
                    label = stringResource(R.string.skirt_loops),
                    valueText = options.skirtLoops.toString(),
                    value = options.skirtLoops.toFloat(),
                    range = 0f..10f,
                    steps = 9,
                    whole = true,
                    onValueChange = { onOptionsChanged(options.copy(skirtLoops = it.roundToInt())) },
                )
                if (options.skirtLoops > 0 || settingsQuery.isNotBlank()) {
                    SettingChoices(
                        settingLabel = stringResource(R.string.skirt_type),
                        entries = listOf("combined", "perobject"),
                        selected = options.quality.skirtType,
                        optionLabel = {
                            stringResource(
                                if (it == "perobject") R.string.skirt_per_object else R.string.skirt_combined,
                            )
                        },
                        enabled = options.skirtLoops > 0,
                        gate = SettingGate(R.string.value_locked_skirt, R.string.skirt_loops),
                        onSelected = {
                            onOptionsChanged(
                                options.copy(quality = options.quality.copy(skirtType = it)),
                            )
                        },
                    )
                }
                SettingSlider(
                    label = stringResource(R.string.skirt_distance),
                    valueText = stringResource(R.string.millimeters_value_precise, options.skirtDistance),
                    value = options.skirtDistance,
                    range = 0f..max(60f, options.skirtDistance),
                    steps = (max(60f, options.skirtDistance) / 0.5f).roundToInt().coerceAtLeast(2) - 1,
                    onValueChange = { onOptionsChanged(options.copy(skirtDistance = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.skirt_start_point),
                    valueText = stringResource(R.string.degrees_value, options.quality.skirtStartAngle),
                    value = options.quality.skirtStartAngle,
                    range = -180f..180f,
                    steps = 359,
                    onValueChange = {
                        onOptionsChanged(
                            options.copy(
                                quality = options.quality.copy(skirtStartAngle = it),
                            ),
                        )
                    },
                )
                SettingSlider(
                    label = stringResource(R.string.skirt_height),
                    valueText = options.skirtHeight.toString(),
                    value = options.skirtHeight.toFloat().coerceAtMost(max(10, options.skirtHeight).toFloat()),
                    range = 0f..max(10, options.skirtHeight).toFloat(),
                    steps = max(10, options.skirtHeight).coerceAtLeast(2) - 1,
                    whole = true,
                    onValueChange = { onOptionsChanged(options.copy(skirtHeight = it.roundToInt())) },
                )
                SettingSlider(
                    label = stringResource(R.string.skirt_speed),
                    valueText = stringResource(R.string.print_speed_value, options.skirtSpeed),
                    value = options.skirtSpeed,
                    range = 0f..max(300f, options.skirtSpeed),
                    steps = max(300f, options.skirtSpeed).roundToInt().coerceAtLeast(2) - 1,
                    onValueChange = { onOptionsChanged(options.copy(skirtSpeed = it)) },
                )
                SettingSlider(
                    label = stringResource(R.string.minimum_skirt_length),
                    valueText = stringResource(R.string.millimeters_value, options.minimumSkirtLength),
                    value = options.minimumSkirtLength,
                    range = 0f..max(100f, options.minimumSkirtLength),
                    steps = max(100f, options.minimumSkirtLength).roundToInt().coerceAtLeast(2) - 1,
                    onValueChange = { onOptionsChanged(options.copy(minimumSkirtLength = it)) },
                )
                SettingsSwitch(
                    label = stringResource(R.string.draft_shield),
                    checked = options.draftShield == "enabled",
                    onCheckedChange = {
                        onOptionsChanged(options.copy(draftShield = if (it) "enabled" else "disabled"))
                    },
                )
                if (options.skirtLoops > 0 || settingsQuery.isNotBlank()) {
                    SettingsSwitch(
                        label = stringResource(R.string.single_loop_after_first_layer),
                        checked = options.quality.singleLoopDraftShield,
                        enabled = options.skirtLoops > 0,
                        gate = SettingGate(R.string.value_locked_skirt, R.string.skirt_loops),
                        onCheckedChange = {
                            onOptionsChanged(
                                options.copy(
                                    quality = options.quality.copy(singleLoopDraftShield = it),
                                ),
                            )
                        },
                    )
                }
                SettingChoices(
                    settingLabel = stringResource(R.string.brim_type),
                    entries = listOf("auto_brim", "brim_ears", "outer_only", "inner_only", "outer_and_inner", "no_brim"),
                    selected = options.brimType,
                    optionLabel = {
                        stringResource(
                            when (it) {
                                "auto_brim" -> R.string.brim_auto
                                "brim_ears" -> R.string.brim_ears
                                "outer_only" -> R.string.brim_outer
                                "inner_only" -> R.string.brim_inner
                                "outer_and_inner" -> R.string.brim_both
                                else -> R.string.brim_none
                            },
                        )
                    },
                    onSelected = { onOptionsChanged(options.copy(brimType = it)) },
                )
                if (options.brimType != "no_brim" || settingsQuery.isNotBlank()) {
                    if (options.brimType == "no_brim" && settingMatchesQuery(stringResource(R.string.brim_width))) {
                        AssistNote(stringResource(R.string.value_inactive_brim))
                    }
                    SettingSlider(
                        label = stringResource(R.string.brim_width),
                        valueText = stringResource(R.string.millimeters_value_precise, options.brimWidth),
                        value = options.brimWidth,
                        range = 0f..100f,
                        steps = 199,
                        onValueChange = { onOptionsChanged(options.copy(brimWidth = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.brim_object_gap),
                        valueText = stringResource(R.string.millimeters_value_precise, options.brimObjectGap),
                        value = options.brimObjectGap,
                        range = 0f..2f,
                        steps = 39,
                        onValueChange = { onOptionsChanged(options.copy(brimObjectGap = it)) },
                    )
                    if (options.brimType == "brim_ears" || settingsQuery.isNotBlank()) {
                        SettingSlider(
                            label = stringResource(R.string.brim_ear_maximum_angle),
                            valueText = stringResource(
                                R.string.degrees_value,
                                options.precision.brimEars.maximumAngle,
                            ),
                            value = options.precision.brimEars.maximumAngle,
                            range = 0f..180f,
                            steps = 179,
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        precision = options.precision.copy(
                                            brimEars = options.precision.brimEars.copy(
                                                maximumAngle = it,
                                            ),
                                        ),
                                    ),
                                )
                            },
                        )
                        SettingSlider(
                            label = stringResource(R.string.brim_ear_detection_radius),
                            valueText = stringResource(
                                R.string.millimeters_value_precise,
                                options.precision.brimEars.detectionRadius,
                            ),
                            value = options.precision.brimEars.detectionRadius,
                            range = 0f..max(20f, options.precision.brimEars.detectionRadius),
                            steps = (max(20f, options.precision.brimEars.detectionRadius) * 10f)
                                .roundToInt().coerceAtLeast(2) - 1,
                            enabled = options.brimWidth > 0f,
                            gate = SettingGate(R.string.value_locked_brim, R.string.brim_width),
                            onValueChange = {
                                onOptionsChanged(
                                    options.copy(
                                        precision = options.precision.copy(
                                            brimEars = options.precision.brimEars.copy(
                                                detectionRadius = it,
                                            ),
                                        ),
                                    ),
                                )
                            },
                        )
                    }
                }
                SettingsGroupTitle(stringResource(R.string.raft))
                SettingSlider(
                    label = stringResource(R.string.raft_layers),
                    valueText = options.raftLayers.toString(),
                    value = options.raftLayers.toFloat(),
                    range = 0f..max(20, options.raftLayers).toFloat(),
                    steps = max(20, options.raftLayers).coerceAtLeast(2) - 1,
                    whole = true,
                    onValueChange = { onOptionsChanged(options.copy(raftLayers = it.roundToInt())) },
                )
                if (options.raftLayers > 0 || settingsQuery.isNotBlank()) {
                    SettingSlider(
                        label = stringResource(R.string.raft_contact_distance),
                        valueText = stringResource(R.string.millimeters_value_precise, options.raftContactDistance),
                        value = options.raftContactDistance,
                        range = 0f..max(2f, options.raftContactDistance),
                        steps = (max(2f, options.raftContactDistance) / 0.02f).roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = { onOptionsChanged(options.copy(raftContactDistance = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.raft_expansion),
                        valueText = stringResource(R.string.millimeters_value_precise, options.raftExpansion),
                        value = options.raftExpansion,
                        range = 0f..max(20f, options.raftExpansion),
                        steps = (max(20f, options.raftExpansion) / 0.5f).roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = { onOptionsChanged(options.copy(raftExpansion = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.raft_first_layer_density),
                        valueText = stringResource(R.string.percent_value, options.raftFirstLayerDensity.roundToInt()),
                        value = options.raftFirstLayerDensity,
                        range = 10f..100f,
                        steps = 89,
                        onValueChange = { onOptionsChanged(options.copy(raftFirstLayerDensity = it)) },
                    )
                    SettingSlider(
                        label = stringResource(R.string.raft_first_layer_expansion),
                        valueText = stringResource(R.string.millimeters_value_precise, options.raftFirstLayerExpansion),
                        value = options.raftFirstLayerExpansion,
                        range = 0f..max(20f, options.raftFirstLayerExpansion),
                        steps = (max(20f, options.raftFirstLayerExpansion) / 0.5f).roundToInt().coerceAtLeast(2) - 1,
                        onValueChange = {
                            onOptionsChanged(options.copy(raftFirstLayerExpansion = it))
                        },
                    )
                }
            }
            }
        }
    }
    if (profilesOpen) {
        ProfileChooserSheet(
            entries = profiles,
            selected = options.quality,
            recentIds = recentIds,
            id = { it.id },
            name = { it.name },
            label = { profileLabel(it) },
            brand = { it.brand },
            builtIn = { it.builtIn },
            searchTerms = {
                listOf(
                    it.name, it.brand.orEmpty(), it.layerHeightMm.toString(), it.nozzleDiameter.toString(),
                    it.fillPattern, it.printSpeed.toString(), "${(it.fillDensity * 100).shortMm()}%",
                )
            },
            onSelected = {
                onOptionsChanged(options.selectQuality(it, catalog))
                profilesOpen = false
            },
            onDelete = { onDelete(it.id) },
            onRename = onRename,
            onDismiss = { profilesOpen = false },
        )
    }
}

// Each tab owns its state during search. A separate composition scope also keeps
// the generated bytecode for hundreds of independent controls below the JVM limit.
@Composable
private fun SlicingPage(section: SlicingSettingsSection, content: @Composable () -> Unit) {
    androidx.compose.runtime.key(section) { content() }
}

@Composable
private fun BundledHeightNotice(options: SliceOptions) {
    val profile = options.quality
    if (!profile.builtIn) return
    @Composable
    fun notice(name: Int, original: Float, applied: Float, range: ClosedFloatingPointRange<Float>) {
        if (range.isEmpty() || original in range || applied != original.coerceIn(range)) return
        val label = stringResource(name)
        if (!settingMatchesQuery(label)) return
        AssistNote(stringResource(R.string.value_preset_height_fitted, label, original.shortMm(), applied.shortMm()))
    }
    notice(R.string.layer_height, profile.layerHeightMm, options.layerHeight, options.profileLayerRange)
    notice(R.string.first_layer_height, profile.firstLayerHeightMm, options.firstLayerHeight, options.profileFirstLayerRange)
}

@Composable
private fun SupportFlowSettings(
    options: SliceOptions,
    showInterface: Boolean,
    onOptionsChanged: (SliceOptions) -> Unit,
) {
    SettingsGroupTitle(stringResource(R.string.feature_flow_ratio))
    SettingSlider(
        label = stringResource(R.string.support_flow_ratio),
        valueText = stringResource(R.string.flow_ratio_value, options.supportFlowRatio),
        value = options.supportFlowRatio,
        range = 0f..2f,
        steps = 199,
        onValueChange = {
            onOptionsChanged(options.copy(supportFlowRatio = it))
        },
    )
    if (showInterface) {
        SettingSlider(
            label = stringResource(R.string.support_interface_flow_ratio),
            valueText = stringResource(R.string.flow_ratio_value, options.supportInterfaceFlowRatio),
            value = options.supportInterfaceFlowRatio,
            range = 0f..2f,
            steps = 199,
            onValueChange = {
                onOptionsChanged(
                    options.copy(supportInterfaceFlowRatio = it),
                )
            },
        )
    }
}

@Composable
private fun SlicingSettingsTabs(
    selected: SlicingSettingsSection,
    onSelected: (SlicingSettingsSection) -> Unit,
) {
    SecondaryScrollableTabRow(
        selectedTabIndex = SlicingSettingsSection.entries.indexOf(selected),
        edgePadding = 0.dp,
        containerColor = Color.Transparent,
        contentColor = DuckyPalette.accent,
        divider = { HorizontalDivider(color = DuckyPalette.hairline) },
    ) {
        SlicingSettingsSection.entries.forEach { section ->
            Tab(
                selected = selected == section,
                onClick = { onSelected(section) },
                text = { Text(stringResource(section.titleResource)) },
                selectedContentColor = DuckyPalette.accent,
                unselectedContentColor = DuckyPalette.textMuted,
            )
        }
    }
}

@Composable
internal fun SettingsGroupTitle(title: String) {
    if (LocalSettingsQuery.current.isNotBlank() || !settingMatchesQuery(title)) return
    Text(
        title,
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
    )
    HorizontalDivider(color = DuckyPalette.hairline)
}

@Composable
internal fun SettingsSwitch(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    gate: SettingGate? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    if (!settingMatchesQuery(label)) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = label
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            modifier = Modifier.weight(1f).padding(end = 10.dp),
            fontWeight = FontWeight.SemiBold,
        )
        Switch(checked = checked, enabled = enabled, onCheckedChange = null)
    }
    if (!enabled && gate != null) SettingGateHint(gate)
}

@Composable
internal fun <T> SettingChoices(
    settingLabel: String,
    entries: List<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    enabled: Boolean = true,
    gate: SettingGate? = null,
    onSelected: (T) -> Unit,
) {
    if (!settingMatchesQuery(settingLabel)) return
    if (!enabled && gate != null) SettingGateHint(gate)
    if (entries.size > 4 && LocalProfileEditorTools.current != null) {
        ProfileChoicePicker(settingLabel, entries, selected, optionLabel, enabled, onSelected)
        return
    }
    Text(settingLabel, fontWeight = FontWeight.SemiBold)
    CompactChoices(
        entries = entries,
        selected = selected,
        label = optionLabel,
        enabled = enabled,
        onSelected = onSelected,
    )
}

@Composable
internal fun CurrentProfileButton(
    profile: String,
    onClick: () -> Unit,
    onSave: ((String) -> Unit)? = null,
) {
    var saving by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(onClick = onClick, modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(stringResource(R.string.profile_list), fontWeight = FontWeight.SemiBold)
                Text(
                    profile,
                    color = DuckyPalette.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null)
        }
        if (onSave != null) {
            TextButton(onClick = { saving = true }, enabled = LocalProfileEditorTools.current?.allowCommit != false) {
                Text(stringResource(R.string.profile_save_short))
            }
            if (saving) SaveProfileField(onSave = onSave, onDismiss = { saving = false })
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun <T> ProfileChooserSheet(
    entries: List<T>,
    selected: T,
    recentIds: List<String>,
    id: (T) -> String,
    name: (T) -> String,
    label: @Composable (T) -> String,
    brand: (T) -> String?,
    builtIn: (T) -> Boolean,
    searchTerms: (T) -> List<String>,
    onSelected: (T) -> Unit,
    onDelete: (T) -> Unit,
    onRename: (T, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val docked = LocalDockedProfileEditor.current
    val sheetHeight = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp()
    } * 0.88f
    var pendingDeletion by remember { mutableStateOf<T?>(null) }
    var pendingRename by remember { mutableStateOf<T?>(null) }
    var renameValue by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DuckyPalette.glassSheet,
        contentColor = DuckyPalette.text,
        dragHandle = { GlassSheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (docked) Modifier.fillMaxHeight() else Modifier.height(sheetHeight))
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.profile_list),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            val state = LocalProfileEditorTools.current?.state
            val notice = when {
                state?.kind == ProfileSettingsKind.PRINTER -> R.string.profile_linked_settings
                state?.session?.isDirty == true -> R.string.profile_selection_warning
                else -> null
            }
            if (notice != null) {
                Text(stringResource(notice), style = MaterialTheme.typography.bodySmall, color = DuckyPalette.textMuted)
            }
            SearchableGroupedProfileChoices(
                modifier = Modifier.weight(1f),
                entries = entries,
                selected = selected,
                recentIds = recentIds,
                id = id,
                name = name,
                label = label,
                brand = brand,
                builtIn = builtIn,
                searchTerms = searchTerms,
                onSelected = onSelected,
                onDelete = { pendingDeletion = it },
                onRename = {
                    pendingRename = it
                    renameValue = name(it)
                },
            )
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.done))
            }
        }
    }
    pendingDeletion?.let { profile ->
        val profileName = label(profile)
        AlertDialog(
            onDismissRequest = { pendingDeletion = null },
            title = { Text(stringResource(R.string.delete_profile)) },
            text = { Text(stringResource(R.string.confirm_delete_profile, profileName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (id(profile) == id(selected)) {
                            profileDeletionFallback(entries, profile, builtIn)?.let(onSelected)
                        }
                        onDelete(profile)
                        pendingDeletion = null
                    },
                ) {
                    Text(stringResource(R.string.delete_profile))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletion = null }) {
                    Text(stringResource(R.string.keep_profile))
                }
            },
        )
    }
    pendingRename?.let { profile ->
        val currentName = name(profile)
        val normalizedName = renameValue.trim()
        val problem = profileNameProblem(normalizedName, currentName)
        AlertDialog(
            onDismissRequest = { pendingRename = null },
            title = { Text(stringResource(R.string.rename_profile)) },
            text = {
                OutlinedTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it },
                    label = { Text(stringResource(R.string.profile_name)) },
                    singleLine = true,
                    isError = problem != null,
                    supportingText = if (problem != null) { { Text(stringResource(problem)) } } else null,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRename(profile, normalizedName)
                        pendingRename = null
                    },
                    enabled = normalizedName.isNotEmpty() && normalizedName != currentName && problem == null,
                ) {
                    Text(stringResource(R.string.rename_profile))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRename = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

internal fun <T> profileDeletionFallback(
    entries: List<T>,
    deleted: T,
    builtIn: (T) -> Boolean,
): T? = entries.firstOrNull { it != deleted && builtIn(it) }
    ?: entries.firstOrNull { it != deleted }

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun SettingsSheet(
    title: String,
    onDismiss: () -> Unit,
    scrollKey: Any? = null,
    dirty: Boolean,
    onRevert: () -> Unit,
    onApply: () -> Unit,
    settingQuery: String,
    onSettingQueryChanged: (String) -> Unit,
    header: @Composable () -> Unit,
    tabs: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("profile-editor-ui", 0) }
    var expert by remember { mutableStateOf(preferences.getBoolean("expert", false)) }
    val configuration = LocalConfiguration.current
    val resources = LocalResources.current
    val tools = LocalProfileEditorTools.current
    val matches = rememberSettingSearch(settingQuery)
    val kind = tools?.state?.kind
    // A shortcut targets a real field. Keep its enabling controls in view, and
    // let the user opt back into a broader search without retyping the label.
    val choices = remember(matches, resources, configuration, kind, settingQuery) {
        if (matches?.hasSeveral == true) (listOf(settingQuery) + primarySettingLabels(kind).map(resources::getString))
            .filter(matches::includes).distinct().take(8)
        else emptyList()
    }
    var focused by (tools?.focusedLabel ?: rememberSaveable(settingQuery, kind) { mutableStateOf<String?>(null) })
    val search = remember(matches, focused) { matches?.focus(focused) }
    val basicLabels = remember(resources, configuration) { listOf(
        R.string.layer_height, R.string.first_layer_height, R.string.nozzle_temperature,
        R.string.bed_temperature, R.string.first_layer_nozzle_temperature,
        R.string.first_layer_bed_temperature, R.string.print_speed,
        R.string.walls, R.string.nozzle_diameter, R.string.filament_diameter,
        R.string.filament_color, R.string.multi_extruder_enabled,
        R.string.quality, R.string.strength, R.string.supports,
        R.string.speed, R.string.others,
        R.string.bed_width, R.string.bed_depth, R.string.build_height,
        R.string.build_plate, R.string.flow_ratio, R.string.max_volumetric_speed,
        R.string.cooling, R.string.minimum_fan_speed, R.string.maximum_fan_speed,
        R.string.retraction, R.string.retraction_length, R.string.retraction_speed,
        R.string.use_printer_retraction_defaults,
        R.string.infill, R.string.top_shell_layers, R.string.bottom_shell_layers,
        R.string.outer_wall_speed, R.string.inner_wall_speed,
        R.string.first_layer_speed, R.string.travel_speed, R.string.seam_position,
        R.string.support_type, R.string.support_style, R.string.support_threshold_angle,
        R.string.support_top_z_distance, R.string.support_bottom_z_distance,
        R.string.support_filament, R.string.support_interface_filament,
        R.string.brim_type, R.string.brim_width, R.string.enable_supports,
        R.string.support_on_build_plate_only, R.string.sparse_infill_pattern,
        R.string.spiral_vase, R.string.ironing, R.string.raft_layers, R.string.skirt_loops,
        R.string.printer_firmware, R.string.build_volume, R.string.bed_adhesion,
    ).mapTo(HashSet()) { resources.getString(it) } }
    val scrollState = rememberScrollState()
    val sheetHeight = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp()
    } * 0.92f
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(scrollKey, settingQuery, focused) { scrollState.scrollTo(0) }
    val sheetContent: @Composable () -> Unit = {
        var noResults by remember { mutableStateOf(false) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(sheetHeight)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                ProfileEditorHeading(title, onDismiss)
                ProfileSearchField(
                    query = settingQuery,
                    label = stringResource(R.string.search_settings),
                    onChange = {
                        focused = null
                        onSettingQueryChanged(it)
                    },
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                tabs()
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (search == null) {
                    Text(stringResource(R.string.value_guide), style = MaterialTheme.typography.bodySmall,
                        color = DuckyPalette.textMuted)
                }
                if (choices.isNotEmpty()) {
                    val focus = LocalFocusManager.current
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (name in listOf<String?>(null) + choices) {
                            androidx.compose.material3.FilterChip(
                                selected = name == focused,
                                onClick = { focus.clearFocus(); focused = name.takeUnless { it == focused } },
                                label = { Text(name ?: stringResource(R.string.profile_show_matches)) },
                                shape = androidx.compose.foundation.shape.CircleShape,
                            )
                        }
                    }
                }
                if (search == null) {
                    header()
                    SettingsSwitch(
                        label = stringResource(R.string.expert_mode),
                        checked = expert,
                        onCheckedChange = {
                            expert = it
                            preferences.edit().putBoolean("expert", it).apply()
                        },
                    )
                }
                CompositionLocalProvider(
                    LocalSettingsQuery provides settingQuery.trim().lowercase(Locale.ROOT),
                    LocalSettingSearch provides search,
                    LocalBasicSettings provides if (expert || search != null) null else basicLabels,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().onSizeChanged { noResults = it.height == 0 },
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        key(tools?.form?.resetGeneration, scrollKey) { content() }
                    }
                }
                if (search != null && noResults) {
                    Text(stringResource(R.string.profile_no_settings), color = DuckyPalette.textMuted)
                    if (tools != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ProfileSettingsKind.entries.filterNot { it == tools.state.kind }.forEach { kind ->
                                OutlinedButton(modifier = Modifier.weight(1f), onClick = { tools.switchEditor(kind) }) {
                                    Text(stringResource(kind.titleId))
                                }
                            }
                        }
                    }
                    TextButton(onClick = { onSettingQueryChanged("") }) {
                        Text(stringResource(R.string.profile_clear_search))
                    }
                }
            }
            if (dirty || tools?.form?.invalidLabel != null) {
                ProfileDirtyActionBar(onRevert = onRevert, onApply = onApply)
            }
        }
    }
    if (LocalDockedProfileEditor.current) {
        Surface { sheetContent() }
    } else {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = DuckyPalette.glassSheet,
            contentColor = DuckyPalette.text,
            dragHandle = { GlassSheetHandle() },
        ) { sheetContent() }
    }
}

@Composable
private fun ProfileDirtyActionBar(
    onRevert: () -> Unit,
    onApply: () -> Unit,
) {
    Surface(
        color = DuckyPalette.surface,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        val tools = LocalProfileEditorTools.current
        Column {
            if (tools != null) ProfileDraftMessage(tools)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onRevert,
                    modifier = Modifier.weight(3f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(R.string.revert_changes), maxLines = 1)
                }
                Button(
                    onClick = onApply,
                    enabled = tools?.allowCommit != false,
                    modifier = Modifier.weight(7f),
                ) {
                    Text(stringResource(R.string.apply_to_project))
                }
            }
        }
    }
}

private data class ProfileChoiceGroup<T>(
    val key: String,
    val title: String,
    val entries: List<T>,
)

internal fun List<String>.matchesPrinter(printer: PrinterProfile): Boolean =
    isEmpty() || printer.name in this

internal fun List<String>.matchesQuality(quality: QualityProfile): Boolean =
    isEmpty() || quality.name in this

internal fun <T> deduplicateProfileChoices(
    entries: List<T>,
    selected: T,
    id: (T) -> String,
    name: (T) -> String,
    brand: (T) -> String?,
    builtIn: (T) -> Boolean,
): List<T> {
    val choices = LinkedHashMap<String, T>(entries.size)
    entries.forEach { entry ->
        val key = if (builtIn(entry)) {
            "built-in:${brand(entry).orEmpty().trim().lowercase(Locale.ROOT)}:" +
                name(entry).trim().lowercase(Locale.ROOT)
        } else {
            "user:${id(entry)}"
        }
        val existing = choices[key]
        choices[key] = when {
            existing == null -> entry
            id(existing) == id(selected) -> existing
            id(entry) == id(selected) -> entry
            else -> entry // Generated catalog entries follow the small fallback catalog.
        }
    }
    return choices.values.toList()
}

@Composable
internal fun <T> SearchableGroupedProfileChoices(
    entries: List<T>,
    selected: T,
    recentIds: List<String>,
    id: (T) -> String,
    name: (T) -> String,
    label: @Composable (T) -> String,
    brand: (T) -> String?,
    builtIn: (T) -> Boolean,
    searchTerms: (T) -> List<String>,
    onSelected: (T) -> Unit,
    onDelete: ((T) -> Unit)? = null,
    onRename: ((T) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val myProfiles = stringResource(R.string.my_profiles)
    val otherProfiles = stringResource(R.string.other_profiles)
    val recentProfiles = stringResource(R.string.recent_profiles)
    val myProfilesKey = "user-profiles"
    val recentProfilesKey = "recent-profiles"
    val uniqueEntries = remember(entries, selected) {
        deduplicateProfileChoices(entries, selected, id, name, brand, builtIn)
    }
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("profile-editor-ui", 0) }
    val favoriteKey = when (selected) {
        is PrinterProfile -> "favorite-printers"
        is FilamentProfile -> "favorite-filaments"
        is QualityProfile -> "favorite-processes"
        else -> "favorite-profiles"
    }
    val favoritesLabel = stringResource(R.string.profile_favorites)
    var favorites by remember(preferences, favoriteKey) {
        mutableStateOf(preferences.getStringSet(favoriteKey, emptySet())?.toSet().orEmpty())
    }
    var query by rememberSaveable { mutableStateOf("") }
    val selectedGroupKey = if (builtIn(selected)) {
        "brand:${brand(selected).orEmpty()}"
    } else {
        myProfilesKey
    }
    var expandedGroups by remember(recentIds, selectedGroupKey) {
        mutableStateOf(setOf(favoriteKey, recentProfilesKey, selectedGroupKey))
    }
    val normalizedQuery = query.trim().lowercase(Locale.ROOT)
    val searchIndex by rememberCatalogSearch(uniqueEntries, searchTerms)
    val matchingEntries = if (normalizedQuery.isEmpty()) uniqueEntries else remember(searchIndex, normalizedQuery) {
        searchIndex?.matching(normalizedQuery).orEmpty()
    }
    val groupedProfiles = remember(matchingEntries, myProfiles, otherProfiles) {
        matchingEntries
            .groupBy { entry ->
                if (builtIn(entry)) "brand:${brand(entry).orEmpty()}" else myProfilesKey
            }
            .map { (key, groupEntries) ->
                val title = if (key == myProfilesKey) {
                    myProfiles
                } else {
                    brand(groupEntries.first()).orEmpty().ifBlank { otherProfiles }
                }
                ProfileChoiceGroup(key, title, groupEntries)
            }
            .sortedWith(compareBy({ it.key != myProfilesKey }, { it.title.lowercase(Locale.ROOT) }))
    }
    // Keep search hits unique. Favorites from other printers stay saved until compatible again.
    val groups = remember(groupedProfiles, normalizedQuery, favorites, recentIds, recentProfiles, favoritesLabel) {
        buildList {
            if (normalizedQuery.isEmpty()) {
                val favoriteEntries = matchingEntries.filter { id(it) in favorites }
                if (favoriteEntries.isNotEmpty()) {
                    add(ProfileChoiceGroup(favoriteKey, favoritesLabel, favoriteEntries))
                }
                val recentEntries = recentIds.filterNot { it in favorites }.mapNotNull { recentId ->
                    matchingEntries.firstOrNull { id(it) == recentId }
                }
                if (recentEntries.isNotEmpty()) {
                    add(ProfileChoiceGroup(recentProfilesKey, recentProfiles, recentEntries))
                }
            }
            addAll(groupedProfiles)
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(normalizedQuery) { listState.scrollToItem(0) }
    ProfileSearchField(query, stringResource(R.string.search_profiles), onChange = { query = it })

    LazyColumn(modifier = modifier.fillMaxWidth(), state = listState) {
        if (normalizedQuery.isNotEmpty() && searchIndex == null) {
            item(contentType = "loading") {
                androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        } else if (groups.isEmpty()) {
            item(contentType = "empty") {
                Text(
                    stringResource(R.string.no_profiles_found),
                    color = DuckyPalette.textMuted,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        } else {
            groups.forEach { group ->
                val expanded = normalizedQuery.isNotBlank() || group.key in expandedGroups
                item(key = "header:${group.key}", contentType = "header") {
                    val groupState = stringResource(
                        if (expanded) R.string.expanded_state else R.string.collapsed_state,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(
                                enabled = normalizedQuery.isBlank(),
                                role = Role.Button,
                            ) {
                                expandedGroups = if (expanded) {
                                    expandedGroups - group.key
                                } else {
                                    expandedGroups + group.key
                                }
                            }
                            .semantics { stateDescription = groupState }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (expanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                            contentDescription = null,
                        )
                        Text(
                            "${group.title} · ${group.entries.size}",
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
                if (expanded) {
                    items(
                        items = group.entries,
                        key = { entry -> "profile:${group.key}:${id(entry)}" },
                        contentType = { "profile" },
                    ) { entry ->
                        val entryId = id(entry)
                        val selectedEntry = entryId == id(selected)
                        val favorite = entryId in favorites
                        val nameLabel = label(entry)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .selectable(
                                        selected = selectedEntry,
                                        role = Role.RadioButton,
                                        onClick = { onSelected(entry) },
                                    )
                                    .padding(start = 18.dp, top = 1.dp, bottom = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = selectedEntry,
                                    onClick = null,
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = DuckyPalette.accent,
                                    ),
                                )
                                Text(
                                    nameLabel,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                            IconButton(onClick = {
                                favorites = if (favorite) favorites - entryId else favorites + entryId
                                preferences.edit().putStringSet(favoriteKey, favorites).apply()
                            }) {
                                Icon(
                                    if (favorite) Icons.Default.Star else Icons.Outlined.StarBorder,
                                    contentDescription = stringResource(
                                        if (favorite) R.string.profile_remove_favorite else R.string.profile_add_favorite,
                                        nameLabel,
                                    ),
                                    tint = if (favorite) DuckyPalette.accent else DuckyPalette.textMuted,
                                )
                            }
                            if (group.key == myProfilesKey && onRename != null) {
                                IconButton(onClick = { onRename(entry) }) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = stringResource(
                                            R.string.rename_profile_named,
                                            label(entry),
                                        ),
                                    )
                                }
                            }
                            if (group.key == myProfilesKey && onDelete != null) {
                                IconButton(onClick = { onDelete(entry) }) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = stringResource(
                                            R.string.delete_profile_named,
                                            label(entry),
                                        ),
                                        tint = DuckyPalette.error,
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "divider:${group.key}", contentType = "divider") {
                    HorizontalDivider(color = DuckyPalette.hairline)
                }
            }
        }
    }
}

@Composable
private fun profileNameProblem(name: String, currentName: String? = null): Int? {
    val normalized = name.trim().lowercase(Locale.ROOT)
    val used = LocalProfileEditorTools.current?.namesInUse.orEmpty()
    return when {
        name.trim().length > 512 || name.any(Char::isISOControl) -> R.string.profile_name_problem
        normalized != currentName?.trim()?.lowercase(Locale.ROOT) && normalized in used -> R.string.profile_name_collision
        else -> null
    }
}

@Composable
internal fun SaveProfileField(onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val problem = profileNameProblem(name)
    val canSave = LocalProfileEditorTools.current?.allowCommit != false && name.isNotBlank() && problem == null
    val focus = remember { FocusRequester() }
    fun save() {
        if (canSave) {
            onSave(name.trim())
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_as_new_profile)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.profile_name)) },
                singleLine = true,
                isError = problem != null,
                supportingText = if (problem != null) { { Text(stringResource(problem)) } } else null,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(onClick = ::save, enabled = canSave) { Text(stringResource(R.string.profile_save_short)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun UpdateProfileButton(
    visible: Boolean,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible || LocalSettingsQuery.current.isNotBlank()) return
    Button(
        onClick = {
            onUpdate()
        },
        enabled = LocalProfileEditorTools.current?.allowCommit != false,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.save_profile_changes))
    }
}

@Composable
internal fun QuantizedSettingSlider(
    label: String,
    valueText: String,
    value: Float,
    minimum: Float,
    defaultMaximum: Float,
    increment: Float,
    onValueChange: (Float) -> Unit,
) {
    val maximum = max(defaultMaximum, value).coerceAtLeast(minimum)
    val steps = (((maximum - minimum) / increment).roundToInt() - 1).coerceAtLeast(0)
    SettingSlider(
        label = label,
        valueText = valueText,
        value = value,
        range = minimum..maximum,
        steps = steps,
        increment = increment,
        onValueChange = onValueChange,
    )
}

@Composable
internal fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    enabled: Boolean = true,
    increment: Float? = null,
    whole: Boolean = false,
    entryRange: ClosedFloatingPointRange<Float> = range,
    gate: SettingGate? = null,
) {
    if (!settingMatchesQuery(label)) return
    if (range.isEmpty() || !range.start.isFinite() || !range.endInclusive.isFinite() || !value.isFinite()) {
        Text("$label · " + stringResource(R.string.profile_bad_range), color = DuckyPalette.error)
        return
    }
    var editing by rememberSaveable(label) { mutableStateOf(false) }
    var showSlider by rememberSaveable(label) { mutableStateOf(false) }
    // A drag should edit the profile once, regardless of display refresh rate or duration.
    var dragging by remember(label, value, range, enabled) { mutableStateOf<Float?>(null) }
    val visible = dragging ?: value
    val scale = if (valueText.any { it == '%' || it == '٪' } && range.endInclusive <= 1f) 100f else 1f
    val displayLocale = LocalConfiguration.current.locales[0]
    val exactValueText = remember(valueText, visible, scale, displayLocale) {
        val text = exactSettingDisplay(valueText, visible, scale, displayLocale)
        if (visible != value && text == valueText && text.none(Char::isDigit)) {
            exactSettingInput(visible, scale)
        } else text
    }
    val adjustable = range.start < range.endInclusive
    val editable = enabled && entryRange.start < entryRange.endInclusive
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                modifier = Modifier.weight(1f).clickable(
                    enabled = editable, onClickLabel = stringResource(R.string.value_type_named, label),
                    role = Role.Button, onClick = { editing = true },
                ).padding(end = 8.dp, top = 9.dp, bottom = 9.dp),
                fontWeight = FontWeight.SemiBold,
            )
            EditableNumber(label, exactValueText, editable, Modifier.widthIn(min = 82.dp, max = 155.dp)) {
                editing = true
            }
            if (adjustable && enabled) {
                val state = stringResource(if (showSlider) R.string.expanded_state else R.string.collapsed_state)
                IconButton(
                    modifier = Modifier.semantics { stateDescription = state },
                    onClick = { showSlider = !showSlider },
                ) {
                    Icon(if (showSlider) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = stringResource(
                            if (showSlider) R.string.value_slider_hide else R.string.value_slider_open, label,
                        ))
                }
            }
        }
        if (!editable) {
            val layer = label == stringResource(R.string.layer_height) || label == stringResource(R.string.first_layer_height)
            SettingGateHint(gate ?: when {
                !enabled -> SettingGate(R.string.value_disabled)
                layer -> SettingGate(R.string.value_single_limit, R.string.minimum_layer_height, ProfileSettingsKind.PRINTER)
                else -> SettingGate(R.string.value_single_limit)
            })
        }
        if (showSlider && adjustable && enabled) {
            val delta = increment?.toDouble() ?:
                (range.endInclusive.toDouble() - range.start) / (steps.coerceAtLeast(0) + 1.0)
            fun clamp(raw: Double): Float =
                (kotlin.math.round(raw * 1_000_000.0) / 1_000_000.0).toFloat().coerceIn(entryRange)
            fun snap(raw: Float): Float {
                if (raw <= range.start || raw >= range.endInclusive) return raw.coerceIn(range)
                // E.g. a 1–50,000 mm/s² limit still snaps to multiples of 100.
                val origin = if (increment != null) 0f else range.start
                val ticks = kotlin.math.round((raw.toDouble() - origin) / delta)
                return clamp(origin + ticks * delta)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    enabled = enabled && visible > entryRange.start,
                    onClick = { onValueChange(clamp(visible - delta)) },
                ) {
                    Icon(Icons.Default.Remove, stringResource(R.string.profile_decrement, label))
                }
                Box(Modifier.weight(1f)) {
                    DuckySlider(
                        value = visible.coerceIn(range),
                        onValueChange = { dragging = snap(it) },
                        onValueChangeFinished = {
                            val result = dragging
                            dragging = null
                            if (result != null && result != value) onValueChange(result)
                        },
                        enabled = enabled,
                        modifier = Modifier.semantics {
                            contentDescription = label
                            stateDescription = exactValueText
                        },
                        valueRange = range,
                        // Large discrete sliders otherwise allocate and scan thousands of ticks per drag.
                        steps = if (steps in 1..100) steps else 0,
                    )
                }
                IconButton(
                    enabled = enabled && visible < entryRange.endInclusive,
                    onClick = { onValueChange(clamp(visible + delta)) },
                ) {
                    Icon(Icons.Default.Add, stringResource(R.string.profile_increment, label))
                }
            }
        }
    }
    if (editing && editable) {
        NumberEditor(
            label, value, entryRange, numericUnit(exactValueText), scale, whole,
            extendedRange = range != entryRange,
            onDismiss = { editing = false }, onApply = onValueChange,
        )
    }
}

@Composable
internal fun ExtruderCountSetting(options: SliceOptions, onOptionsChanged: (SliceOptions) -> Unit) {
    val count = options.printerProfile.extruderCount
    val label = stringResource(R.string.multi_extruder_enabled)
    if (!settingMatchesQuery(label)) return
    var pendingCount by rememberSaveable(options.printerProfile.id, count) { mutableStateOf<Int?>(null) }
    fun update(value: Int) = onOptionsChanged(options.updatePrinterRetraction(
        options.printerProfile.copy(extruderCount = value),
    ))
    SettingsSwitch(label = label, checked = count > 1, onCheckedChange = {
        if (it) update(2) else pendingCount = 1
    })
    if (count > 1) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.extruder_count) + ": $count", modifier = Modifier.weight(1f))
            TextButton(onClick = { pendingCount = count - 1 }) {
                Text(stringResource(R.string.remove_last_extruder))
            }
            TextButton(onClick = { update(count + 1) }, enabled = count < MAX_FILAMENT_SLOTS) {
                Text(stringResource(R.string.add_extruder))
            }
        }
    }
    pendingCount?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingCount = null },
            title = { Text(stringResource(R.string.remove_last_extruder)) },
            text = { Text(stringResource(R.string.remove_extruder_warning)) },
            confirmButton = { TextButton(onClick = { pendingCount = null; update(target) }) {
                Text(stringResource(R.string.apply_changes))
            } },
            dismissButton = { TextButton(onClick = { pendingCount = null }) {
                Text(stringResource(R.string.cancel))
            } },
        )
    }
}

@Composable
internal fun profileLabel(profile: PrinterProfile) = when (profile.id) {
    PrinterProfile.U1_04.id -> stringResource(R.string.printer_u1_04)
    PrinterProfile.U1_06.id -> stringResource(R.string.printer_u1_06)
    else -> profile.name
}

@Composable
internal fun profileLabel(profile: FilamentProfile) = when (profile.id) {
    FilamentProfile.PLA.id -> stringResource(R.string.filament_snapmaker_pla)
    FilamentProfile.PETG.id -> stringResource(R.string.filament_snapmaker_petg)
    FilamentProfile.ABS.id -> stringResource(R.string.filament_snapmaker_abs)
    else -> profile.name
}

@Composable
internal fun profileLabel(profile: QualityProfile) = when (profile.id) {
    QualityProfile.DRAFT.id -> stringResource(R.string.quality_draft)
    QualityProfile.STANDARD.id -> stringResource(R.string.quality_standard)
    QualityProfile.FINE.id -> stringResource(R.string.quality_fine)
    QualityProfile.DRAFT_06.id -> stringResource(R.string.quality_draft_06)
    QualityProfile.STANDARD_06.id -> stringResource(R.string.quality_standard_06)
    QualityProfile.FINE_06.id -> stringResource(R.string.quality_fine_06)
    else -> profile.name
}
