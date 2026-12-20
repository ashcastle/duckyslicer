package com.ashcastle.duckyslicer

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** History shares unchanged immutable subtrees. Never save the stack to a Bundle. */
internal class ProfileEditHistory {
    private val past = mutableStateListOf<SliceOptions>()
    private val future = mutableStateListOf<SliceOptions>()
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun record(previous: SliceOptions) {
        if (past.size == 16) past.removeAt(0)
        past.add(previous)
        future.clear()
    }

    fun undo(working: SliceOptions): SliceOptions {
        if (!canUndo) return working
        future.add(working)
        return past.removeAt(past.lastIndex)
    }

    fun redo(working: SliceOptions): SliceOptions {
        if (!canRedo) return working
        past.add(working)
        return future.removeAt(future.lastIndex)
    }

    fun clear() {
        past.clear()
        future.clear()
    }
}

internal class ProfileFormState {
    private val invalidInputs = mutableStateMapOf<Any, String>()
    val invalidLabel get() = invalidInputs.values.firstOrNull()
    var resetGeneration by mutableStateOf(0)
        private set

    fun setInvalid(key: Any, label: String) { invalidInputs[key] = label }
    fun remove(key: Any) { invalidInputs.remove(key) }
    fun resetInputs() {
        invalidInputs.clear()
        resetGeneration++
    }
}

internal class ProfileEditorTools(
    val state: ProfileEditorState,
    val history: ProfileEditHistory,
    val form: ProfileFormState,
    val validation: ProfileDraftCheck?,
    val namesInUse: Set<String>,
    val enabled: Boolean,
    val query: MutableState<String>,
    val focusedLabel: MutableState<String?>,
    val filamentSlot: MutableState<Int>,
    val switchEditor: (ProfileSettingsKind) -> Unit,
    val undo: () -> Unit,
    val redo: () -> Unit,
    val edit: (SliceOptions) -> Unit,
) {
    fun locate(kind: ProfileSettingsKind, label: String, slot: Int) {
        if (kind == ProfileSettingsKind.FILAMENT && slot >= 0) filamentSlot.value = slot
        query.value = label
        if (state.kind != kind) switchEditor(kind)
        focusedLabel.value = label
    }

    val allowCommit: Boolean
        get() = enabled && form.invalidLabel == null &&
            (!state.session.isDirty || validation?.valid == true)
}

internal val LocalProfileEditorTools = compositionLocalOf<ProfileEditorTools?> { null }

@Composable
internal fun rememberProfileQuery(): MutableState<String> =
    LocalProfileEditorTools.current?.query ?: rememberSaveable { mutableStateOf("") }

/** A malformed partial number must not silently apply the previous valid number. */
@Composable
internal fun TrackProfileInput(label: String, valid: Boolean) {
    val form = LocalProfileEditorTools.current?.form ?: return
    if (!valid) DisposableEffect(form, label) {
        val key = Any()
        form.setInvalid(key, label)
        onDispose { form.remove(key) }
    }
}

/**
 * Project-level T1 overrides are the values emitted by SliceOptions.toProjectJson.
 * Editing a different T1 field must not discard them by reselecting the base profile.
 */
internal fun SliceOptions.editorFilament(slot: Int): FilamentProfile {
    if (slot != 0) return resolvedFilamentSlots()[slot]
    return filamentProfile.withBedTemperature(buildPlate.type, bedTemp, firstLayerBedTemp).copy(
        nozzleTemp = nozzleTemp,
        firstLayerNozzleTemp = firstLayerNozzleTemp,
        flowRatio = flowRatio,
        maxVolumetricSpeed = maxVolumetricSpeed,
        diameter = filamentDiameter,
        fanMinSpeed = fanMinSpeed,
        fanMaxSpeed = fanMaxSpeed,
        overhangFanSpeed = overhangFanSpeed,
        slowDownLayerTime = slowDownLayerTime,
        slowDownMinSpeed = slowDownMinSpeed,
        closeFanFirstLayers = closeFanFirstLayers,
        fullFanSpeedLayer = fullFanSpeedLayer,
        pressureAdvanceEnabled = pressureAdvanceEnabled,
        pressureAdvance = pressureAdvance,
    )
}

internal val SliceOptions.profileLayerRange: ClosedFloatingPointRange<Float>
    get() = maxOf(0.02f, printerProfile.minLayerHeight)..
        minOf(printerProfile.maxLayerHeight, nozzleDiameter * 0.9f)

internal val SliceOptions.profileFirstLayerRange: ClosedFloatingPointRange<Float>
    get() = maxOf(0.02f, printerProfile.minLayerHeight)..minOf(1f, printerProfile.maxLayerHeight)

internal fun ClosedFloatingPointRange<Float>.heightSteps(): Int =
    ((endInclusive - start) * 100f).roundToInt().minus(1).coerceIn(0, 200)

internal data class ProfileDraftCheck(
    val issue: Int? = null,
    val exceedsDraftLimit: Boolean = false,
) {
    val valid get() = issue == null
}

private fun SliceOptions.draftProblem(): Int? = when {
    layerHeight !in profileLayerRange || firstLayerHeight !in profileFirstLayerRange ->
        R.string.profile_height_issue
    !rotationTemplateIsValid(quality.sparseInfillRotationTemplate) ||
        !rotationTemplateIsValid(quality.solidInfillRotationTemplate) ->
        R.string.infill_rotation_template_invalid
    !extraSolidInfillsIsValid(quality.extraSolidInfills) -> R.string.extra_solid_infills_invalid
    !smallAreaFlowCompensationModelIsValid(quality.smallAreaFlowCompensationModel) ->
        R.string.small_area_flow_compensation_model_invalid
    !filenameFormatIsValid(gcodeSettings.filenameFormat) -> R.string.filename_format_invalid
    resolvedFilamentSlots().any {
        it.adaptivePressureAdvance.enabled && !adaptivePressureAdvanceModelIsValid(it.adaptivePressureAdvance.model)
    } -> R.string.adaptive_pressure_advance_model_invalid
    else -> null
}

private data class CheckedDraft(
    val state: ProfileEditorState,
    val check: ProfileDraftCheck,
    val encoded: String?,
)

/** An incomplete template can be temporarily invalid while typing. Keep the last valid backup. */
private fun checkDraft(state: ProfileEditorState): CheckedDraft {
    if (!state.session.isDirty) return CheckedDraft(state, ProfileDraftCheck(), null)
    val issue = runCatching { state.session.working.draftProblem() }.getOrElse { R.string.profile_invalid_draft }
    val encoded = runCatching { state.encodeDraft() }.getOrNull()
    val check = ProfileDraftCheck(
        issue = issue ?: if (encoded == null) R.string.profile_invalid_draft else null,
        exceedsDraftLimit = encoded != null && encoded.length > MAX_PROFILE_DRAFT_LENGTH,
    )
    return CheckedDraft(state, check, encoded.takeUnless { check.exceedsDraftLimit })
}

private fun SharedPreferences.saveCheckedDraft(key: String, draft: CheckedDraft) {
    if (draft.state.session.isDirty && draft.encoded == null && !draft.check.exceedsDraftLimit) return
    if (getString(key, null) != draft.encoded) edit().putString(key, draft.encoded).apply()
}

@Composable
internal fun rememberProfileDraftCheck(
    preferences: SharedPreferences,
    draftScope: String,
    model: ProfileEditorDraft,
): ProfileDraftCheck? {
    val key = "draft:$draftScope"
    val editor = model.editor
    var checked by remember(model) { mutableStateOf<CheckedDraft?>(null) }
    LaunchedEffect(model, editor) {
        if (editor == null) return@LaunchedEffect
        if (editor.session.isDirty) delay(120)
        // Serializing a full printer, process and all slots on every keystroke stalls the UI.
        val result = withContext(Dispatchers.Default) { checkDraft(editor) }
        if (model.editor === editor) {
            if (draftScope.isNotBlank()) preferences.saveCheckedDraft(key, result)
            checked = result
        }
    }
    DisposableEffect(model) {
        onDispose {
            // The editor can leave composition before debounce expiry, e.g. switching plates.
            model.editor?.takeIf { draftScope.isNotBlank() && it !== checked?.state }?.let {
                preferences.saveCheckedDraft(key, checkDraft(it))
            }
        }
    }
    return checked?.takeIf { it.state === editor }?.check
}
