package com.ashcastle.duckyslicer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.net.URI

@Composable
private fun PrinterRow(
    profile: RemoteDeviceProfile,
    isSelected: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().background(
            if (isSelected) DuckyPalette.accent.copy(alpha = 0.08f) else DuckyPalette.glassControl,
            RoundedCornerShape(18.dp),
        ).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                .selectable(
                    selected = isSelected,
                    enabled = !busy,
                    role = Role.RadioButton,
                    onClick = onClick,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = isSelected, onClick = null, enabled = !busy)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(profile.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    profile.kind.displayName() + " · " + profile.baseUrl,
                    color = DuckyPalette.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        onEdit?.let {
            IconButton(onClick = it, enabled = !busy) {
                Icon(Icons.Default.Edit, stringResource(R.string.edit_device))
            }
        }
        onDelete?.let {
            IconButton(onClick = it, enabled = !busy) {
                Icon(Icons.Default.DeleteOutline, stringResource(R.string.delete_device), tint = DuckyPalette.error)
            }
        }
    }
}

@Composable
internal fun DeviceSheet(
    profiles: List<RemoteDeviceProfile>,
    selectedProfileId: String?,
    status: RemoteDeviceStatus?,
    upload: RemoteUpload?,
    gcodeAvailable: Boolean,
    busy: Boolean,
    uploadProgress: Int?,
    requestActive: Boolean,
    uploadActive: Boolean,
    requestCancellationRequested: Boolean,
    message: String?,
    isError: Boolean,
    confirmBeforePrint: Boolean,
    onSelect: (String) -> Unit,
    onSave: (RemoteDeviceDraft) -> Unit,
    onDelete: (String) -> Unit,
    onRefresh: () -> Unit,
    onUpload: () -> Unit,
    onCancelRequest: () -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    remoteSetup: RemoteSetupBinding? = null,
    addRequested: Boolean = false,
    onAddedEditorOpened: () -> Unit = {},
) {
    val selected = profiles.firstOrNull { it.id == selectedProfileId }
    val staged = upload?.takeIf { it.profileId == selectedProfileId && gcodeAvailable }
    val slice = remoteSetup?.slice?.takeIf { gcodeAvailable }
    val connected = status?.phase
    val active = connected?.canControl == true
    val stale = printerSampleExpired(status?.sampledAtMillis)
    val canStart = !busy && !stale && staged != null && connected?.canStart == true
    val warnings = remember(selected, slice, remoteSetup?.current, gcodeAvailable) {
        if (gcodeAvailable && selected != null) remoteSetup?.printWarnings(selected).orEmpty() else emptyList()
    }
    var editing by remember { mutableStateOf<RemoteDeviceDraft?>(null) }
    LaunchedEffect(addRequested) {
        if (addRequested) {
            if (!busy && editing == null) editing = RemoteDeviceDraft(baseUrl = "")
            onAddedEditorOpened()
        }
    }
    var picking by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<RemoteDeviceProfile?>(null) }
    var confirmStart by remember(selected, staged, canStart, warnings) { mutableStateOf(false) }
    var cancelTarget by remember(selected, status?.jobPath, status?.jobOrigin, connected, stale) {
        mutableStateOf<RemoteDeviceStatus?>(null)
    }
    val target = cancelTarget
    val restarted = target != null && status?.restartedSince(target) == true
    LaunchedEffect(restarted) { if (restarted) cancelTarget = null }
    val panelScroll = rememberScrollState()
    LaunchedEffect(selectedProfileId, uploadActive) { panelScroll.scrollTo(0) }

    Card(
        modifier = modifier.padding(horizontal = 14.dp, vertical = 12.dp)
            .widthIn(max = 620.dp).fillMaxWidth().glassPanel(),
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent,
            contentColor = DuckyPalette.text,
        ),
        shape = RoundedCornerShape(DuckyRadius.panel),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).verticalScroll(panelScroll),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (profiles.size > 2) {
                    TextButton(onClick = { picking = true }, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.printer_choose, profiles.size))
                        Icon(Icons.Default.KeyboardArrowDown, null)
                    }
                } else {
                    Text(
                        stringResource(R.string.device_profiles),
                        modifier = Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                TextButton(
                    onClick = { editing = RemoteDeviceDraft(baseUrl = "") },
                    enabled = !busy,
                ) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.add_device))
                }
            }
            if (profiles.isEmpty() && !busy && !isError) {
                Text(stringResource(R.string.no_devices), color = DuckyPalette.textMuted)
            }
            val shortcuts = if (profiles.size > 2) listOf(selected ?: profiles.first()) else profiles
            shortcuts.forEach { profile ->
                PrinterRow(
                    profile = profile,
                    isSelected = profile.id == selectedProfileId,
                    busy = busy,
                    onClick = { if (profiles.size > 2) picking = true else onSelect(profile.id) },
                    onEdit = {
                        editing = RemoteDeviceDraft(
                            id = profile.id, name = profile.name, kind = profile.kind,
                            baseUrl = profile.baseUrl, hasSavedCredential = profile.hasCredential,
                        )
                    },
                    onDelete = { pendingDelete = profile },
                )
            }
            if (busy) {
                PrinterRequestProgress(
                    uploadProgress, requestActive, uploadActive, requestCancellationRequested, onCancelRequest,
                )
            }
            if (message != null && status?.awaitingRefresh != true && (isError || staged == null)) {
                Text(
                    message,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isError) DuckyPalette.error else DuckyPalette.success,
                )
            }
            if (selected != null) {
                PrinterStatusPanel(status, stale, busy, onRefresh)
                if (active) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val paused = connected == PrinterPhase.PAUSED
                        Button(
                            onClick = if (paused) onResume else onPause,
                            enabled = !busy && !stale,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(if (paused) R.string.resume_print else R.string.pause_print))
                        }
                        TextButton(
                            onClick = { cancelTarget = status },
                            enabled = !busy && !stale,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.cancel_print), color = DuckyPalette.error)
                        }
                    }
                }
                if (gcodeAvailable) {
                    HorizontalDivider(color = DuckyPalette.hairline)
                    PrinterSliceSummary(slice, staged, remoteSetup?.current)
                    warnings.forEach { warning ->
                        Text(stringResource(warning), style = MaterialTheme.typography.bodySmall, color = DuckyPalette.warning)
                    }
                    if (staged != null) {
                        if (canStart) {
                            Button(
                                onClick = {
                                    if (confirmBeforePrint || warnings.isNotEmpty()) confirmStart = true else onStart()
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.start_print))
                            }
                        } else if (!busy && !isError) {
                            Text(
                                stringResource(
                                    if (active) R.string.printer_queued_locally else R.string.printer_need_ready,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = DuckyPalette.textMuted,
                            )
                        }
                        TextButton(onClick = onUpload, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.printer_resend))
                        }
                    } else if (!uploadActive) {
                        Button(
                            onClick = onUpload,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Default.UploadFile, null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.send_gcode))
                        }
                    }
                } else if (!active && !busy && remoteSetup?.onPrepare != null) {
                    TextButton(onClick = remoteSetup.onPrepare, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.printer_prepare))
                    }
                }
                if (remoteSetup != null) {
                    TextButton(
                        onClick = { remoteSetup.onRead(selected.id) },
                        enabled = !busy && remoteSetup.enabled,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Tune, null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.remote_setup_read))
                    }
                    remoteSetup.setup?.takeIf { it.profileId == selected.id }?.let { setup ->
                        RemoteAutoSetupDialog(selected.name, setup, remoteSetup)
                    }
                }
            }
        }
    }

    if (picking && profiles.size > 2) {
        PrinterChooser(
            profiles, selectedProfileId, busy,
            onSelect = { id ->
                picking = false
                onSelect(id)
            },
            onDismiss = { picking = false },
        )
    }
    editing?.let { draft ->
        DeviceEditorDialog(
            initial = draft,
            profiles = profiles,
            onUseSaved = { id ->
                editing = null
                onSelect(id)
            },
            onDismiss = { editing = null },
            onSave = {
                onSave(it)
                editing = null
            },
        )
    }
    pendingDelete?.takeIf { it in profiles }?.let { profile ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.delete_device)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.confirm_delete_device, profile.name))
                    Text(profile.baseUrl, color = DuckyPalette.textMuted, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        onDelete(profile.id)
                    },
                    enabled = !busy,
                ) {
                    Text(stringResource(R.string.delete_device), color = DuckyPalette.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.keep_device))
                }
            },
        )
    }
    if (confirmStart && canStart && selected != null) {
        AlertDialog(
            onDismissRequest = { confirmStart = false },
            title = { Text(stringResource(R.string.start_print)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrinterConfirmationTarget(selected, staged.remotePath)
                    PrinterPrintEstimate(slice, remoteSetup?.current)
                    warnings.forEach { Text(stringResource(it), color = DuckyPalette.warning) }
                    Text(stringResource(R.string.confirm_start_print))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmStart = false
                    onStart()
                }, enabled = !busy) {
                    Text(stringResource(R.string.start_print))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmStart = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    if (target != null && selected != null && active && !restarted) {
        AlertDialog(
            onDismissRequest = { cancelTarget = null },
            title = { Text(stringResource(R.string.cancel_print)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrinterConfirmationTarget(selected, target.jobPath)
                    Text(stringResource(R.string.confirm_cancel_print))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    cancelTarget = null
                    onCancel()
                }, enabled = !busy && !stale) {
                    Text(stringResource(R.string.cancel_print), color = DuckyPalette.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { cancelTarget = null }) {
                    Text(stringResource(R.string.keep_printing))
                }
            },
        )
    }
}

@Composable
private fun PrinterChooser(
    profiles: List<RemoteDeviceProfile>,
    selectedId: String?,
    busy: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(profiles, query) {
        val term = query.trim()
        profiles.filter {
            it.name.contains(term, ignoreCase = true) || it.baseUrl.contains(term, ignoreCase = true) ||
                it.kind.displayName().contains(term, ignoreCase = true)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.device_profiles)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it.take(200) },
                    label = { Text(stringResource(R.string.printer_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, stringResource(R.string.printer_clear_search))
                            }
                        }
                    },
                )
                if (filtered.isEmpty()) Text(stringResource(R.string.printer_no_match))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered, key = { it.id }) { profile ->
                        PrinterRow(profile, profile.id == selectedId, busy, onClick = { onSelect(profile.id) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PrinterRequestProgress(
    percent: Int?,
    requestActive: Boolean,
    uploadActive: Boolean,
    stopping: Boolean,
    onCancel: () -> Unit,
) {
    if (percent != null) {
        Text(
            if (percent < 100) stringResource(R.string.printer_sending, percent)
            else stringResource(R.string.printer_verifying_file),
            style = MaterialTheme.typography.labelLarge,
        )
    }
    if (percent != null && percent < 100) {
        LinearProgressIndicator(
            progress = { percent / 100f }, modifier = Modifier.fillMaxWidth(), color = DuckyPalette.accent,
        )
    } else {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = DuckyPalette.accent)
    }
    if (requestActive) {
        TextButton(onClick = onCancel, enabled = !stopping, modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(
                    when {
                        uploadActive && stopping -> R.string.canceling_upload
                        uploadActive -> R.string.cancel_upload
                        stopping -> R.string.stopping_remote_request
                        else -> R.string.stop_remote_request
                    },
                ),
                color = if (stopping) DuckyPalette.textMuted else DuckyPalette.error,
            )
        }
    }
}

@Composable
private fun DeviceEditorDialog(
    initial: RemoteDeviceDraft,
    profiles: List<RemoteDeviceProfile>,
    onUseSaved: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (RemoteDeviceDraft) -> Unit,
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    var suggestedPrinter by remember(initial) { mutableStateOf<LocalPrinter?>(null) }
    var validation by remember { mutableStateOf<String?>(null) }
    val connectionChanged = initial.id != null && (
        draft.kind != initial.kind ||
            normalizeRemoteBaseUrl(draft.baseUrl) != normalizeRemoteBaseUrl(initial.baseUrl)
    )
    val normalized = normalizeRemoteBaseUrl(draft.baseUrl)
    val address = remember(normalized) { runCatching { URI(normalized) }.getOrNull() }
    val suggested = address?.host?.let { host ->
        if (address.port == -1) host else host + ":" + address.port
    }.orEmpty().take(200)
    val profile = RemoteDeviceProfile(
        id = draft.id.orEmpty().ifBlank { "new" },
        name = draft.name.trim().ifEmpty { suggested },
        kind = draft.kind,
        baseUrl = normalized,
    )
    val duplicate = profiles.singleOrNull {
        initial.id == null && it.kind == draft.kind && it.baseUrl == normalized
    }
    val localHttp = address?.scheme == "http" && !address.host.isNullOrBlank() &&
        address.userInfo == null && address.query == null && address.fragment == null &&
        isPrivateOrLocalHost(address.host)
    val klipper = draft.kind == RemoteDeviceKind.KLIPPER
    AssistSheet(
        title = stringResource(if (initial.id == null) R.string.lan_add_title else R.string.lan_edit_title),
        onDismiss = onDismiss,
        actions = {
            AssistButton(stringResource(R.string.save), Modifier.fillMaxWidth(), enabled = draft.baseUrl.isNotBlank()) {
                validation = if (draft.baseUrl.length > 2_048 || address?.host.isNullOrBlank()) {
                    "address_invalid"
                } else profile.validate()
                if (validation == null && !draft.credential.validPrinterKey()) validation = "key_invalid"
                if (validation == null) onSave(draft.copy(name = profile.name, baseUrl = normalized))
            }
        },
    ) {
        AssistChoices(RemoteDeviceKind.entries.map { it.displayName() }, draft.kind.ordinal) { index ->
            val kind = RemoteDeviceKind.entries[index]
            if (draft.kind != kind) draft = draft.copy(kind = kind, removeSavedCredential = false)
            validation = null
        }
        if (initial.id == null && draft.credential.isEmpty()) {
            FindLocalPrinter(draft.kind) { candidate ->
                val replaceName = draft.name.isBlank() || draft.name == suggestedPrinter?.name
                draft = draft.copy(baseUrl = candidate.url, name = if (replaceName) candidate.name else draft.name)
                suggestedPrinter = candidate
                validation = null
            }
        }
        OutlinedTextField(
            value = draft.baseUrl,
            onValueChange = {
                draft = draft.copy(baseUrl = it.take(2_049), removeSavedCredential = false)
                validation = null
            },
            label = { Text(stringResource(R.string.device_address)) },
            placeholder = { Text(if (klipper) "printer.local:7125" else "octopi.local") },
            isError = validation == "address_invalid" || validation == "cleartext_not_local",
            supportingText = {
                Text(stringResource(if (klipper) R.string.printer_moonraker_hint else R.string.device_address_hint))
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false,
            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (suggestedPrinter?.url == draft.baseUrl) {
            AssistNote(stringResource(R.string.lan_found_hint), DuckyPalette.warning)
        }
        if (duplicate != null) {
            TextButton(onClick = { onUseSaved(duplicate.id) }) {
                Text(stringResource(R.string.printer_previously_saved, duplicate.name))
            }
        } else if (localHttp && address.port == -1 && address.rawPath.isNullOrEmpty()) {
            val port = if (klipper) 7125 else 5000
            TextButton(onClick = {
                draft = draft.copy(baseUrl = normalized + ":" + port, removeSavedCredential = false)
                validation = null
            }) { Text(stringResource(R.string.printer_use_port, port.toString())) }
        }
        OutlinedTextField(
            value = draft.name,
            onValueChange = {
                if (it.length <= 200) draft = draft.copy(name = it)
                validation = null
            },
            label = { Text(stringResource(R.string.lan_address_optional)) },
            placeholder = { Text(suggested.ifBlank { stringResource(R.string.printer_use_host) }) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.credential,
            onValueChange = {
                draft = draft.copy(
                    credential = it,
                    removeSavedCredential = false,
                )
                validation = null
            },
            label = { Text(stringResource(R.string.lan_key_optional)) },
            supportingText = {
                if (initial.hasSavedCredential) {
                    Text(
                        stringResource(
                            if (draft.removeSavedCredential) {
                                R.string.access_key_remove_pending_hint
                            } else if (connectionChanged) {
                                R.string.access_key_connection_change_hint
                            } else {
                                R.string.access_key_keep_hint
                            },
                        ),
                    )
                } else Text(stringResource(R.string.printer_access_hint))
            },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password, autoCorrectEnabled = false,
            ),
            isError = validation == "key_invalid",
            singleLine = true,
            enabled = !draft.removeSavedCredential,
            modifier = Modifier.fillMaxWidth(),
        )
        if (localHttp && (draft.credential.isNotBlank() ||
                initial.hasSavedCredential && !draft.removeSavedCredential && !connectionChanged)
        ) {
            Text(stringResource(R.string.printer_http_hint), color = DuckyPalette.warning,
                style = MaterialTheme.typography.bodySmall)
        }
        if (
            initial.id != null && initial.hasSavedCredential && !connectionChanged
        ) {
            val removeSavedKey = stringResource(R.string.remove_saved_access_key)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = draft.removeSavedCredential,
                        role = Role.Switch,
                        onValueChange = { remove ->
                            draft = draft.copy(
                                credential = if (remove) "" else draft.credential,
                                removeSavedCredential = remove,
                            )
                        },
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = removeSavedKey
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(removeSavedKey, fontWeight = FontWeight.SemiBold)
                    Text(
                        stringResource(R.string.remove_saved_access_key_summary),
                        color = DuckyPalette.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = draft.removeSavedCredential,
                    onCheckedChange = null,
                )
            }
        }
        if (validation != null) {
            Text(
                when (validation) {
                    "name_required" -> stringResource(R.string.device_name_required)
                    "cleartext_not_local" -> stringResource(R.string.local_http_only)
                    "key_invalid" -> stringResource(R.string.printer_invalid_key)
                    else -> stringResource(R.string.device_address_invalid)
                },
                color = DuckyPalette.error,
            )
        }
    }
}

private fun RemoteDeviceKind.displayName(): String = when (this) {
    RemoteDeviceKind.OCTOPRINT -> "OctoPrint"
    RemoteDeviceKind.KLIPPER -> "Klipper"
}
