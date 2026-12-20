package com.ashcastle.duckyslicer

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AdvisorButton(enabled: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.advisor_open)
    Surface(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label },
        shape = CircleShape, color = DuckyPalette.glassPanel,
        border = BorderStroke(1.dp, DuckyPalette.accent.copy(alpha = .17f)),
        contentColor = if (enabled) DuckyPalette.accent else DuckyPalette.textMuted,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.AutoAwesome, null, Modifier.size(17.dp))
            Text(stringResource(R.string.advisor_ai), fontWeight = FontWeight.Bold,
                modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

@Composable
internal fun AdvisorSheet(
    plate: ProjectPlate,
    options: SliceOptions,
    canCopy: Boolean,
    onCopy: (SliceOptions) -> Boolean,
    onApply: (SliceOptions) -> Unit,
    onDetails: (ProfileSettingsKind, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val activity = LocalActivity.current as ComponentActivity
    val model = remember(activity) { ViewModelProvider(activity)[AdvisorViewModel::class.java] }
    DisposableEffect(model, activity) {
        model.open()
        onDispose { if (!activity.isChangingConfigurations) model.close() }
    }
    var credits by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.importModel(uri)
    }
    val scroll = rememberScrollState()
    val task = model.task
    val selected = model.selected
    val status = model.status
    val installed = status.installed && !model.damaged
    val ranking = model.ranking
    val installScreen = !installed && !model.picking && selected == null
    LaunchedEffect(model.managing, installed, model.picking, selected, task, ranking) {
        scroll.scrollTo(0)
    }
    AssistSheet(
        stringResource(if (model.managing) R.string.advisor_manage else R.string.advisor_title),
        onDismiss, scrollState = scroll,
        headingAction = {
            if (task == null && !model.managing && !installScreen && !model.picking) {
                IconButton(onClick = { model.manage(true) }) {
                    Icon(Icons.Default.Settings, stringResource(R.string.advisor_manage),
                        Modifier.size(21.dp), tint = DuckyPalette.textMuted)
                }
            }
        },
    ) {
        if (model.error != 0) AssistNote(stringResource(model.error), DuckyPalette.error)
        when {
            task != null && task != AdvisorTask.DIAGNOSE -> AdvisorProgress(task, model.bytes, model::cancel)
            model.managing || installScreen -> AdvisorInstallation(
                installed = installed, state = status, managing = model.managing,
                onDownload = model::download,
                onImport = { filePicker.launch(arrayOf("*/*")) },
                onManage = { model.manage(false) },
                onRemove = { removing = true },
                onSources = { credits = true },
                onManual = { model.manage(false); model.choose(true) },
            )
            model.picking -> SymptomList({ model.select(it, true) }, { model.choose(false) })
            selected != null -> {
                AdvisorResult(
                    selected, model, plate, options, canCopy,
                    onCopy = onCopy, onApply = onApply, onDismiss = onDismiss, onDetails = onDetails,
                )
            }
            ranking != null -> {
                AssistNote(model.query)
                if (ranking.first == AdvisorIssue.OTHER) {
                    AssistTitle(stringResource(R.string.advisor_other))
                    AssistNote(stringResource(R.string.advisor_check_other))
                } else {
                    AssistTitle(stringResource(
                        if (ranking.second == null) R.string.advisor_confirm else R.string.advisor_selection,
                    ))
                    AssistNote(stringResource(R.string.advisor_unclear))
                    SymptomRow(ranking.first, withClue = true) { model.select(ranking.first, true) }
                }
                ranking.second?.let { item -> SymptomRow(item, withClue = true) { model.select(item, true) } }
                AssistButton(stringResource(R.string.advisor_revise), Modifier.fillMaxWidth()) { model.edit(model.query) }
                CenterLink(R.string.advisor_more) { model.choose(true) }
            }
            else -> AdvisorQuestion(model)
        }
    }
    if (credits) AdvisorCredits { credits = false }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(stringResource(R.string.advisor_uninstall_title)) },
            text = { Text(stringResource(R.string.advisor_uninstall_info)) },
            dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(R.string.cancel)) } },
            confirmButton = {
                TextButton(onClick = { removing = false; model.remove() }) {
                    Text(stringResource(R.string.advisor_uninstall), color = DuckyPalette.error)
                }
            },
        )
    }
}

@Composable
private fun CenterLink(label: Int, onClick: () -> Unit) {
    TextButton(onClick, Modifier.fillMaxWidth()) { Text(stringResource(label)) }
}

@Composable
private fun AdvisorProgress(task: AdvisorTask, bytes: Long, onCancel: () -> Unit) {
    val transfer = task == AdvisorTask.IMPORT || task == AdvisorTask.DOWNLOAD
    val verifying = transfer && bytes == AdvisorPackage.BYTES
    AssistTitle(stringResource(when {
        verifying -> R.string.advisor_verifying
        task == AdvisorTask.DOWNLOAD -> R.string.advisor_downloading
        task == AdvisorTask.IMPORT -> R.string.advisor_installing
        task == AdvisorTask.REMOVE -> R.string.advisor_removing
        else -> R.string.advisor_busy
    }), if (transfer) stringResource(R.string.advisor_progress, (bytes + 500_000) / 1_000_000) else null)
    if (transfer && !verifying) {
        LinearProgressIndicator(
            progress = { (bytes.toFloat() / AdvisorPackage.BYTES).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(), color = DuckyPalette.accent,
        )
    } else LinearProgressIndicator(Modifier.fillMaxWidth(), color = DuckyPalette.accent)
    if (task != AdvisorTask.REMOVE) {
        CenterLink(if (task == AdvisorTask.DOWNLOAD) R.string.advisor_pause else R.string.cancel, onCancel)
    }
}

@Composable
private fun AdvisorInstallation(
    installed: Boolean,
    state: AdvisorInstallState,
    managing: Boolean,
    onDownload: () -> Unit,
    onImport: () -> Unit,
    onManage: () -> Unit,
    onRemove: () -> Unit,
    onSources: () -> Unit,
    onManual: () -> Unit,
) {
    val partial = state.received > 0 && !state.installed
    if (managing) TextButton(onManage) { Text(stringResource(R.string.advisor_back)) }
    Text(
        stringResource(if (installed) R.string.advisor_ready else R.string.advisor_install_title),
        fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium,
    )
    if (!installed) Text(stringResource(R.string.advisor_install_info), style = MaterialTheme.typography.bodyMedium)
    Surface(shape = RoundedCornerShape(20.dp), color = DuckyPalette.glassPanel) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistTitle(stringResource(R.string.advisor_model))
            if (installed) AssistNote(stringResource(R.string.advisor_version))
            AssistNote(stringResource(R.string.advisor_privacy))
            if (!installed) AssistNote(stringResource(R.string.advisor_download_note))
        }
    }
    if (!installed) {
        AssistButton(
            if (partial) stringResource(R.string.advisor_resume) + " · " +
                stringResource(R.string.advisor_progress, (state.received + 500_000) / 1_000_000)
            else stringResource(R.string.advisor_download),
            Modifier.fillMaxWidth(), onClick = onDownload,
        )
        AssistButton(stringResource(R.string.advisor_manual), Modifier.fillMaxWidth(), primary = false, onClick = onManual)
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        if (!installed) TextButton(onImport) { Text(stringResource(R.string.advisor_imported)) }
        TextButton(onSources) { Text(stringResource(R.string.advisor_sources)) }
    }
    if (state.installed || partial || state.damaged) {
        TextButton(onRemove, Modifier.fillMaxWidth()) {
            Text(
                stringResource(if (state.installed) R.string.advisor_uninstall else R.string.advisor_remove_partial),
                color = DuckyPalette.error,
            )
        }
    }
}

@Composable
private fun AdvisorCredits(onClose: () -> Unit) {
    val context = LocalContext.current
    val notices by produceState("", context) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("advisor/SOURCES.txt").bufferedReader().use { it.readText() }
        }
    }
    AlertDialog(
        onDismissRequest = onClose, title = { Text(stringResource(R.string.advisor_credit)) },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.advisor_note))
                    Text(stringResource(R.string.advisor_model_help))
                    Text(notices, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.advisor_done)) } },
    )
}

@Composable
private fun AdvisorQuestion(model: AdvisorViewModel) {
    val focus = LocalFocusManager.current
    val analyzing = model.task == AdvisorTask.DIAGNOSE
    val overLimit = model.query.length > ADVISOR_QUERY_LIMIT
    val ready = !analyzing && !overLimit && normalizeAdvisorQuery(model.query).isNotBlank() && model.warning == 0
    fun submit() {
        if (!ready) return
        focus.clearFocus()
        model.diagnose()
    }
    AssistTitle(stringResource(R.string.advisor_query_title))
    OutlinedTextField(
        value = model.query, onValueChange = model::edit, modifier = Modifier.fillMaxWidth(),
        readOnly = analyzing,
        shape = RoundedCornerShape(20.dp), minLines = 2, maxLines = 5,
        placeholder = { Text(stringResource(R.string.advisor_query_hint)) },
        isError = overLimit,
        trailingIcon = if (!analyzing && model.query.isNotEmpty()) {
            {
                IconButton(onClick = { model.edit("") }) {
                    Icon(Icons.Default.Close, stringResource(R.string.advisor_clear_query), Modifier.size(18.dp))
                }
            }
        } else null,
        supportingText = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    if (overLimit) stringResource(R.string.advisor_over_limit, ADVISOR_QUERY_LIMIT)
                    else stringResource(R.string.advisor_query_sub),
                    Modifier.weight(1f),
                )
                Text("${model.query.length}/$ADVISOR_QUERY_LIMIT")
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit() }),
    )
    if (model.warning != 0) AssistNote(stringResource(model.warning), DuckyPalette.error)
    if (analyzing) {
        AdvisorProgress(AdvisorTask.DIAGNOSE, 0L, model::cancel)
        AssistNote(stringResource(R.string.advisor_note))
        return
    }
    AssistButton(stringResource(R.string.advisor_analyze), Modifier.fillMaxWidth(), enabled = ready) { submit() }
    AssistNote(stringResource(R.string.advisor_example_title))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(R.string.advisor_example_1, R.string.advisor_example_2, R.string.advisor_example_3).forEach { id ->
            val text = stringResource(id)
            SuggestionChip(onClick = { model.edit(text) }, label = { Text(text) }, shape = CircleShape)
        }
    }
    if (model.warning == 0) CenterLink(R.string.advisor_pick) { model.choose(true) }
    AssistNote(stringResource(R.string.advisor_note))
}

@Composable
private fun SymptomRow(item: AdvisorIssue, withClue: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(18.dp), color = DuckyPalette.glassPanel,
        contentColor = DuckyPalette.text,
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(item.title), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (withClue) FontWeight.SemiBold else FontWeight.Normal)
                if (withClue && item.clue != 0) AssistNote(stringResource(item.clue))
            }
            Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = DuckyPalette.textMuted)
        }
    }
}

@Composable
private fun SymptomList(onPick: (AdvisorIssue) -> Unit, onBack: () -> Unit) {
    TextButton(onBack) { Text(stringResource(R.string.advisor_back)) }
    AssistTitle(stringResource(R.string.advisor_manual_title))
    val groups = remember {
        listOf(
            R.string.advisor_group_start to listOf(AdvisorIssue.BED, AdvisorIssue.CURL, AdvisorIssue.FOOT,
                AdvisorIssue.SHIFT, AdvisorIssue.SIZE, AdvisorIssue.THIN),
            R.string.advisor_group_surface to listOf(AdvisorIssue.STRING, AdvisorIssue.FLOW, AdvisorIssue.EXTRA,
                AdvisorIssue.TOP, AdvisorIssue.BLOB, AdvisorIssue.JOIN, AdvisorIssue.STEP, AdvisorIssue.GHOST,
                AdvisorIssue.SCRATCH, AdvisorIssue.HEAT),
            R.string.advisor_group_support to listOf(AdvisorIssue.OVER, AdvisorIssue.BRIDGE, AdvisorIssue.SUPPORT,
                AdvisorIssue.FLOOR),
            R.string.advisor_group_performance to listOf(AdvisorIssue.WEAK, AdvisorIssue.TIME, AdvisorIssue.MATERIAL),
        )
    }
    for ((heading, items) in groups) {
        AssistNote(stringResource(heading))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            items.forEach { SymptomRow(it) { onPick(it) } }
        }
    }
}
