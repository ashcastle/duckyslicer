package com.ashcastle.duckyslicer

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
internal fun AdvisorResult(
    issue: AdvisorIssue,
    model: AdvisorViewModel,
    plate: ProjectPlate,
    options: SliceOptions,
    canCopy: Boolean,
    onCopy: (SliceOptions) -> Boolean,
    onApply: (SliceOptions) -> Unit,
    onDismiss: () -> Unit,
    onDetails: (ProfileSettingsKind, Int) -> Unit,
) {
    val context = LocalContext.current
    var showingNote by rememberSaveable(issue) { mutableStateOf(false) }
    if (showingNote) AdvisorNoteDialog(issue) { showingNote = false }
    val variableHeight = plate.objects.any { it.variableLayerHeights.isConfigured ||
        it.heightRangeModifiers.ranges.isNotEmpty() || it.processOverrides.layerHeightMm != null }
    val hasOverrides = variableHeight || plate.objects.any { obj ->
        !obj.processOverrides.isEmpty || obj.volumes.any { !it.config.isEmpty }
    }
    val changes = remember(issue, options, variableHeight) { options.advisorExperiments(issue, variableHeight) }
    var selected by rememberSaveable(issue, plate.id, options) { mutableIntStateOf(0) }
    val change = changes.getOrNull(selected)
    var proposed by rememberSaveable(issue, plate.id, options, selected) { mutableFloatStateOf(change?.recommended ?: 0f) }
    var editing by rememberSaveable(issue, plate.id, options, selected) { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    fun apply(copy: Boolean) {
        val draft = change?.candidate(proposed)
        if (draft == null || draft == options ||
            runCatching { draft.toProjectJson(); draft.toNativeConfig() }.isFailure) {
            error = R.string.prep_invalid
            return
        }
        if (copy) {
            if (!canCopy || !onCopy(draft)) {
                error = R.string.prep_copy_failed
                return
            }
        } else onApply(draft)
        android.widget.Toast.makeText(context,
            if (copy) R.string.advisor_copied else R.string.advisor_applied,
            android.widget.Toast.LENGTH_SHORT).show()
        onDismiss()
    }
    AssistNote(stringResource(if (model.manual) R.string.advisor_chosen else R.string.advisor_ai_result))
    Text(stringResource(issue.title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Text(stringResource(issue.check), style = MaterialTheme.typography.bodyMedium)
    model.ranking?.let { result ->
        val alternative = when {
            result.first == issue -> result.second
            result.second == issue -> result.first.takeUnless { it == AdvisorIssue.OTHER }
            else -> null
        }
        if (alternative != null) {
            TextButton(onClick = { model.select(alternative, true) }) {
                Text(stringResource(R.string.advisor_alternative, stringResource(alternative.title)))
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (model.status.installed && !model.damaged) {
            TextButton(onClick = { model.edit(model.query) }) { Text(stringResource(R.string.advisor_revise)) }
        }
        TextButton(onClick = { model.choose(true) }) { Text(stringResource(R.string.advisor_more)) }
        TextButton(onClick = { showingNote = true }) { Text(stringResource(R.string.advisor_evidence)) }
    }
    HorizontalDivider(color = DuckyPalette.hairline)
    AssistTitle(stringResource(R.string.advisor_current))
    AssistNote(profileLabel(options.printerProfile) + " · " + profileLabel(options.filamentProfile) +
        " · " + stringResource(R.string.layer_height) + " " + options.layerHeight.shortMm() + " mm")
    if (hasOverrides) AssistNote(stringResource(R.string.advisor_variable), DuckyPalette.warning)
    if (change == null) {
        val support = issue == AdvisorIssue.SUPPORT || issue == AdvisorIssue.FLOOR
        val message = when {
            options.spiralMode -> R.string.advisor_vase
            support && !options.supportEnabled -> R.string.advisor_redirect_support
            support && options.resolvedFilamentSlots().size > 1 -> R.string.advisor_mixed
            else -> R.string.advisor_no_experiment
        }
        AssistNote(stringResource(message))
        AdvisorSettingsLink(issue, options, null, onDetails)
        return
    }

    AssistTitle(stringResource(R.string.advisor_suggest))
    changes.forEachIndexed { index, experiment ->
        val active = selected == index
        val value = if (active) proposed else experiment.recommended
        ExperimentCard(
            experiment, value, active,
            onSelect = { selected = index; error = 0 },
            onEdit = { selected = index; editing = true },
        )
    }
    AssistNote(stringResource(R.string.advisor_one_at_time))
    if (error != 0) AssistNote(stringResource(error), DuckyPalette.error)
    val valid = change.candidate(proposed) != null
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (canCopy) {
            AssistButton(stringResource(R.string.advisor_copy), Modifier.weight(1f), enabled = valid) { apply(true) }
        }
        AssistButton(stringResource(R.string.advisor_apply), Modifier.weight(1f), primary = !canCopy, enabled = valid) {
            apply(false)
        }
    }
    AdvisorSettingsLink(issue, options, change, onDetails)
    if (editing && !change.switch && change.seamFrom == null) {
        NumberEditor(
            label = stringResource(change.label), value = proposed, range = change.limits,
            unit = change.unit, scale = change.scale, whole = change.integer,
            suggestions = listOf(change.recommended), hint = stringResource(change.reason),
            onDismiss = { editing = false },
        ) {
            proposed = it
            editing = false
            error = 0
        }
    }
}

@Composable
private fun AdvisorNoteDialog(issue: AdvisorIssue, onClose: () -> Unit) {
    val context = LocalContext.current
    val language = if (LocalConfiguration.current.locales[0].language == "ko") "ko" else "en"
    val note by produceState<JSONObject?>(null, context, issue) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("advisor/notes.json").bufferedReader().use {
                JSONObject(it.readText()).getJSONObject(issue.token)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(issue.title)) },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    note?.let { info ->
                        val setup = info.getString("example")
                        if (setup.isNotEmpty()) AssistTitle(setup)
                        Text(info.getString(language), style = MaterialTheme.typography.bodyMedium)
                        if (setup.isNotEmpty()) AssistNote(stringResource(R.string.advisor_example_limit))
                        HorizontalDivider(color = DuckyPalette.hairline)
                        AssistTitle(info.getString("title"))
                        AssistNote(android.net.Uri.parse(info.getString("url")).host.orEmpty())
                    }
                }
            }
        },
        dismissButton = {
            note?.let { info ->
                var copied by remember(issue) { mutableStateOf(false) }
                TextButton(onClick = {
                    // Copy only the bundled reference. Never place a user's symptom on the clipboard.
                    context.getSystemService(ClipboardManager::class.java)?.let { clipboard ->
                        clipboard.setPrimaryClip(ClipData.newPlainText(info.getString("title"), info.getString("url")))
                        copied = true
                    }
                }) {
                    Text(stringResource(if (copied) R.string.advisor_link_copied else R.string.advisor_copy_link))
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.advisor_done)) } },
    )
}

@Composable
private fun AdvisorSettingsLink(
    issue: AdvisorIssue, options: SliceOptions, choice: AdvisorExperiment?,
    onDetails: (ProfileSettingsKind, Int) -> Unit,
) {
    val (kind, setting) = options.advisorSetting(issue, choice?.label)
    val label = stringResource(R.string.advisor_find_setting, stringResource(setting))
    TextButton(onClick = { onDetails(kind, setting) }, modifier = Modifier.fillMaxWidth()) {
        Text(label, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun ExperimentCard(
    change: AdvisorExperiment,
    value: Float,
    active: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
) {
    val editable = !change.switch && change.seamFrom == null && change.limits.start < change.limits.endInclusive
    val label = stringResource(change.label)
    fun pretty(raw: Float) = (raw * change.scale).shortMm() + if (change.unit == "%") "%" else " " + change.unit
    val before: String
    val after: String
    when {
        change.seamFrom != null -> {
            before = enumLabel(change.seamFrom)
            after = enumLabel("back")
        }
        change.switch -> {
            before = stringResource(R.string.advisor_active_off)
            after = stringResource(R.string.advisor_active_on)
        }
        else -> {
            before = pretty(change.before).trimEnd()
            after = pretty(value).trimEnd()
        }
    }
    Surface(
        onClick = { if (active && editable) onEdit() else onSelect() },
        modifier = Modifier.fillMaxWidth().semantics { role = Role.RadioButton },
        color = if (active) DuckyPalette.glassPanel else DuckyPalette.raised.copy(alpha = .6f),
        contentColor = DuckyPalette.text, shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, if (active) DuckyPalette.accent.copy(alpha = .45f) else DuckyPalette.hairline),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                if (active) Icon(Icons.Default.Check, stringResource(R.string.advisor_chosen),
                    Modifier.size(19.dp), tint = DuckyPalette.accent)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(before, Modifier.align(Alignment.CenterVertically), color = DuckyPalette.textMuted)
                Text("→", Modifier.align(Alignment.CenterVertically), color = DuckyPalette.textMuted)
                if (editable && active) {
                    EditableNumber(label, after, true, onClick = onEdit)
                } else {
                    Text(after, Modifier.align(Alignment.CenterVertically), fontWeight = FontWeight.Bold,
                        color = if (active) DuckyPalette.accent else DuckyPalette.text)
                }
            }
            if (active) AssistNote(stringResource(change.reason))
        }
    }
}
