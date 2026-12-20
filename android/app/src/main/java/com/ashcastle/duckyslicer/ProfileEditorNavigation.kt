package com.ashcastle.duckyslicer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Difference
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ProfileEditorHeading(title: String, onDismiss: () -> Unit) {
    val tools = LocalProfileEditorTools.current
    var choosing by remember { mutableStateOf(false) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    val dirty = tools?.state?.session?.isDirty == true
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Surface(
                onClick = {
                    focus.clearFocus()
                    choosing = true
                },
                enabled = tools != null,
                color = Color.Transparent,
                contentColor = DuckyPalette.text,
            ) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (tools != null) Icon(Icons.Default.ExpandMore, null, Modifier.size(20.dp))
                }
            }
            if (tools != null) {
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    ProfileSettingsKind.entries.forEach { kind ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(kind.titleId),
                                    color = if (kind == tools.state.kind) DuckyPalette.accent else DuckyPalette.text,
                                )
                            },
                            onClick = {
                                choosing = false
                                if (kind != tools.state.kind) tools.switchEditor(kind)
                            },
                        )
                    }
                }
            }
        }
        if (tools != null) {
            if (tools.history.canUndo || tools.history.canRedo) {
                IconButton(onClick = tools.undo, enabled = tools.history.canUndo) {
                    Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo))
                }
                IconButton(onClick = tools.redo, enabled = tools.history.canRedo) {
                    Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo))
                }
            }
            if (dirty) {
                IconButton(onClick = { focus.clearFocus(); reviewing = true }) {
                    Icon(Icons.Outlined.Difference, stringResource(R.string.profile_review), tint = DuckyPalette.accent)
                }
                if (reviewing) ProfileChangeReview(tools) { reviewing = false }
            }
        }
        IconButton(onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
        }
    }
    LaunchedEffect(dirty) { if (!dirty) reviewing = false }
}

@Composable
internal fun ProfileSearchField(
    query: String,
    label: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = { onChange(it.take(192)) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onChange(""); focus.clearFocus() }) {
                    Icon(Icons.Default.Close, stringResource(R.string.profile_clear_search))
                }
            }
        } else null,
        label = { Text(label) },
        singleLine = true,
        shape = MaterialTheme.shapes.large,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = modifier.fillMaxWidth(),
    )
}

/** Keep long lists such as infill patterns out of the settings scroll path. */
@Composable
internal fun <T> ProfileChoicePicker(
    title: String,
    entries: List<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    enabled: Boolean,
    onSelected: (T) -> Unit,
) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Surface(
        onClick = { open = true },
        enabled = enabled,
        color = Color.Transparent,
        contentColor = if (enabled) DuckyPalette.text else DuckyPalette.textMuted,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Text(
                optionLabel(selected),
                Modifier.weight(1f, fill = false),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (enabled) DuckyPalette.accent else DuckyPalette.textMuted,
            )
            Icon(Icons.Default.ExpandMore, null)
        }
    }
    if (!open || !enabled) return
    var query by rememberSaveable { mutableStateOf("") }
    val labels = entries.map { optionLabel(it) }
    val indices = remember(entries, labels, query) {
        val terms = ProfileSearchTerms(query)
        entries.indices.filter { i ->
            query.isBlank() || terms.matches(labels[i] + " " + entries[i].toString())
        }
    }
    val selectedIndex = entries.indexOf(selected).coerceAtLeast(0)
    val scroll = rememberLazyListState()
    LaunchedEffect(query, selectedIndex) {
        scroll.scrollToItem(if (query.isBlank()) selectedIndex else 0)
    }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (entries.size >= 8) {
                    ProfileSearchField(query, stringResource(R.string.profile_search_choices), { query = it })
                }
                if (indices.isEmpty()) Text(stringResource(R.string.profile_no_choices))
                LazyColumn(Modifier.heightIn(max = 360.dp), state = scroll) {
                    itemsIndexed(indices) { _, index ->
                        val checked = entries[index] == selected
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                                selected = checked,
                                role = Role.RadioButton,
                                onClick = { open = false; onSelected(entries[index]) },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = checked, onClick = null)
                            Text(labels[index])
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun ProfileDraftMessage(tools: ProfileEditorTools) {
    val check = tools.validation
    val invalidLabel = tools.form.invalidLabel
    val issue = check?.issue
    val details = when {
        invalidLabel != null -> stringResource(R.string.profile_input_issue, invalidLabel)
        issue != null -> stringResource(issue)
        check?.exceedsDraftLimit == true -> stringResource(R.string.profile_draft_large)
        else -> return
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            details,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = if (issue != null || invalidLabel != null) DuckyPalette.error else DuckyPalette.warning,
        )
        val working = tools.state.session.working
        if (invalidLabel == null && issue == R.string.profile_height_issue &&
            !working.profileLayerRange.isEmpty() && !working.profileFirstLayerRange.isEmpty()
        ) {
            TextButton(onClick = {
                tools.edit(working.copy(
                    layerHeight = working.layerHeight.coerceIn(working.profileLayerRange),
                    firstLayerHeight = working.firstLayerHeight.coerceIn(working.profileFirstLayerRange),
                ))
            }) { Text(stringResource(R.string.profile_fit_height)) }
        }
    }
}
