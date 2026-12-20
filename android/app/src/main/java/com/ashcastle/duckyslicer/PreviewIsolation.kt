package com.ashcastle.duckyslicer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val allPreviewRoles = (0 until GcodeLayerPreview.ROLE_COUNT).toSet()
internal val previewRoleSaver = androidx.compose.runtime.saveable.Saver<Set<Int>, Int>(
    save = { roles -> roles.fold(0) { mask, role -> mask or (1 shl role) } },
    restore = { mask -> allPreviewRoles.filterTo(mutableSetOf()) { mask and (1 shl it) != 0 } },
)

private val groups = listOf(
    R.string.inspect_filter_all to allPreviewRoles,
    R.string.inspect_filter_walls to setOf(0, 1),
    R.string.inspect_filter_fill to setOf(2, 4),
    R.string.inspect_filter_skins to setOf(3, 9),
    R.string.inspect_filter_support to setOf(5),
    R.string.inspect_filter_bridge to setOf(6),
    R.string.inspect_filter_adhesion to setOf(7),
)

@Composable
internal fun rememberToolPreview(source: GcodeLayerPreview?, tool: Int?, fitLayer: Boolean): GcodeLayerPreview? {
    if (source == null || (tool == null && !fitLayer)) return source
    var result by remember(source, tool, fitLayer) { mutableStateOf<GcodeLayerPreview?>(null) }
    LaunchedEffect(source, tool, fitLayer) {
        result = withContext(Dispatchers.Default) {
            val filtered = source.filteredByTool(tool)
            if (fitLayer) filtered.fitToSection() else filtered
        }
    }
    return result
}

@Composable
internal fun PreviewIsolationButton(
    preview: GcodeLayerPreview,
    roles: Set<Int>,
    tool: Int?,
    colors: List<Int>,
    mode: PreviewColorMode,
    importedColors: Int?,
    compact: Boolean = false,
    onOpened: () -> Unit = {},
    onRange: (Int, Int) -> Unit,
    onApply: (Set<Int>, Int?, PreviewColorMode) -> Unit,
) {
    var open by rememberSaveable(preview.navigation) { mutableStateOf(false) }
    val active = tool != null || roles != allPreviewRoles
    // Imported T-codes are literal machine commands. In the project editor the
    // filament slots keep their existing one-based labels.
    fun toolLabel(index: Int) = if (importedColors != null) "T$index" else "T${index + 1}"
    val label = if (tool != null) toolLabel(tool) else stringResource(
        groups.firstOrNull { it.second == roles }?.first ?: R.string.inspect_filter_custom,
    )
    Surface(
        onClick = { onOpened(); open = true },
        shape = CircleShape,
        color = if (active) DuckyPalette.accent.copy(alpha = 0.10f) else Color.Transparent,
        contentColor = if (active) DuckyPalette.accent else DuckyPalette.text,
    ) {
        Row(
            Modifier.heightIn(min = 44.dp).widthIn(min = 44.dp, max = 100.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Default.Tune, stringResource(R.string.inspect_open_filters), Modifier.size(19.dp))
            if (active && (!compact || tool != null)) {
                Spacer(Modifier.width(5.dp))
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    if (!open) return
    var picked by rememberSaveable(roles, stateSaver = previewRoleSaver) { mutableStateOf(roles) }
    var selectedTool by rememberSaveable(tool) { mutableStateOf(tool) }
    var colorMode by rememberSaveable(mode) { mutableStateOf(mode) }
    val activity = preview.navigation?.activity
    val present = remember(preview, activity) {
        ToolpathStyles.filter { style ->
            activity?.firstUse(style.code, null) != null || preview.hasVisiblePaths(setOf(style.code))
        }
    }
    val visibleHere = preview.showsCombination(picked, selectedTool)
    val destination = if (visibleHere || activity == null) null else {
        picked.mapNotNull { activity.firstUse(it, selectedTool) }.minOrNull()
    }
    val jump = destination?.takeUnless { it == preview.startLayer && it == preview.endLayer }
    val tools = remember(preview, tool) {
        (0 until GcodeLayerPreview.MAX_TOOL_COUNT).filter {
            it == tool || it in preview.navigation?.tools.orEmpty() || preview.hasTool(it)
        }
    }
    AssistSheet(
        title = stringResource(R.string.inspect_filter_view),
        onDismiss = { open = false },
        actions = {
            AssistButton(stringResource(R.string.inspect_filter_reset), Modifier.weight(1f), primary = false) {
                onApply(allPreviewRoles, null, colorMode)
                open = false
            }
            AssistButton(
                if (jump != null) stringResource(R.string.activity_open, jump + 1)
                else stringResource(R.string.inspect_filter_apply),
                Modifier.weight(1.4f), enabled = visibleHere || jump != null,
            ) {
                onApply(picked, selectedTool, colorMode)
                if (jump != null) onRange(jump, jump)
                open = false
            }
        },
    ) {
        AssistTitle(stringResource(R.string.preview_color_mode))
        AssistChoices(
            listOf(stringResource(R.string.preview_color_feature), stringResource(R.string.preview_color_filament)),
            if (colorMode == PreviewColorMode.FEATURE) 0 else 1,
        ) { colorMode = if (it == 0) PreviewColorMode.FEATURE else PreviewColorMode.FILAMENT }
        if (tools.size > 1 || tool != null) {
            AssistTitle(stringResource(R.string.inspect_tools))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (index in listOf<Int?>(null) + tools) {
                    PreviewFilterChip(
                        if (index == null) stringResource(R.string.inspect_filter_all) else toolLabel(index),
                        index == selectedTool,
                        color = index?.let { filamentSlotColor(it, colors) },
                    ) {
                        selectedTool = index
                        if (index != null) colorMode = PreviewColorMode.FILAMENT
                    }
                }
            }
        }
        if (importedColors != null && tools.any { it >= importedColors } && colorMode == PreviewColorMode.FILAMENT) {
            AssistNote(stringResource(R.string.report_tool_palette))
        }
        AssistTitle(stringResource(R.string.inspect_quick))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            groups.forEach { (label, group) ->
                if (group == allPreviewRoles || group == picked || present.any { it.code in group }) {
                    PreviewFilterChip(stringResource(label), picked == group) { picked = group }
                }
            }
        }
        HorizontalDivider(color = DuckyPalette.hairline)
        present.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { style ->
                    val checked = style.code in picked
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(15.dp))
                            .toggleable(value = checked, role = Role.Checkbox) {
                                picked = if (it) picked + style.code else picked - style.code
                            }
                            .padding(horizontal = 4.dp).heightIn(min = 44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(Modifier.size(width = 16.dp, height = 6.dp).background(style.color, CircleShape))
                        Text(
                            stringResource(style.label), modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (checked) DuckyPalette.text else DuckyPalette.textMuted,
                        )
                        if (checked) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = DuckyPalette.accent)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (jump != null) {
            AssistNote(stringResource(R.string.activity_elsewhere, jump + 1), DuckyPalette.accent)
        } else if (!visibleHere && picked.isNotEmpty()) {
            AssistNote(stringResource(R.string.activity_missing_combination), DuckyPalette.warning)
        } else AssistNote(stringResource(R.string.inspect_filter_help))
    }
}

@Composable
private fun PreviewFilterChip(
    text: String,
    selected: Boolean,
    color: Color? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.clip(CircleShape).selectable(selected, role = Role.RadioButton, onClick = onClick)
            .background(if (selected) DuckyPalette.accent else DuckyPalette.raised)
            .heightIn(min = 46.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (color != null) Box(Modifier.size(15.dp).background(color, CircleShape))
        Text(
            text, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge,
            color = if (selected) DuckyPalette.onAccent else DuckyPalette.text,
        )
    }
}
