package com.ashcastle.duckyslicer

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun RowScope.PlateTabs(
    plates: List<ProjectPlate>, selectedId: String, results: PlateSliceResults,
    enabled: Boolean, onSelect: (String) -> Unit, onManage: () -> Unit,
) {
    val scroll = rememberScrollState()
    Row(
        Modifier.weight(1f).horizontalScroll(scroll),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        plates.forEachIndexed { index, plate ->
            key(plate.id) {
                val current = plate.id == selectedId
                val ready = results.resultFor(plate.id) != null
                val fullName = plate.name ?: stringResource(R.string.plate_number, index + 1)
                val title = when {
                    current || plates.size <= 2 -> fullName
                    else -> (index + 1).toString()
                }
                val status = stringResource(when {
                    plate.objects.isEmpty() -> R.string.plates_empty
                    ready -> R.string.plates_sliced
                    else -> R.string.plates_pending
                })
                val requester = remember { BringIntoViewRequester() }
                LaunchedEffect(current, index, plates.size, fullName, scroll.maxValue) {
                    if (current) requester.bringIntoView()
                }
                Surface(
                    onClick = { if (current) onManage() else onSelect(plate.id) },
                    enabled = enabled, shape = CircleShape,
                    color = if (current) DuckyPalette.accent.copy(alpha = 0.13f) else Color.Transparent,
                    contentColor = if (current) DuckyPalette.accent else DuckyPalette.text,
                    modifier = Modifier.bringIntoViewRequester(requester).semantics {
                        selected = current
                        contentDescription = fullName
                        stateDescription = "${index + 1}/${plates.size}, $status"
                    },
                ) {
                    Row(
                        Modifier.widthIn(min = 48.dp, max = if (plates.size > 3) 102.dp else 128.dp)
                            .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(title, Modifier.weight(1f, fill = false), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium)
                        if (ready) {
                            Spacer(Modifier.width(4.dp))
                            Box(Modifier.size(6.dp).background(DuckyPalette.success, CircleShape))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlateBrowser(
    plates: List<ProjectPlate>,
    selectedIndex: Int,
    actions: PlateActions?,
    activeOptions: SliceOptions,
    canDuplicate: Boolean,
    onSelect: (String) -> Unit,
    onDuplicate: () -> Unit,
    onRename: () -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val results = actions?.results ?: PlateSliceResults()
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val mass = remember(locale) { java.text.NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 } }
    val ready = plates.count { results.resultFor(it.id) != null && it.objects.isNotEmpty() }
    val pending = plates.count { it.objects.isNotEmpty() } - ready
    val active = plates[selectedIndex]
    val selectedName = active.name ?: stringResource(R.string.plate_number, selectedIndex + 1)
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val shown = plates.withIndex().filter { (_, plate) ->
        when (filter) {
            1 -> plate.objects.isNotEmpty() && results.resultFor(plate.id) == null
            2 -> results.resultFor(plate.id) != null
            else -> true
        }
    }
    AssistSheet(
        title = stringResource(R.string.plates_nav), onDismiss = onDismiss,
        headingAction = {
            IconButton(onClick = { onDismiss(); onDuplicate() }, enabled = canDuplicate) {
                Icon(Icons.Default.ContentCopy, stringResource(R.string.duplicate_plate))
            }
        },
    ) {
        Column(
            Modifier.fillMaxWidth().background(DuckyPalette.raised, RoundedCornerShape(19.dp))
                .padding(horizontal = 13.dp, vertical = 8.dp),
        ) {
            Text(stringResource(R.string.plates_active_actions, selectedName),
                style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = { onDismiss(); onRename() }) {
                    Icon(Icons.Default.Edit, stringResource(R.string.rename_plate))
                }
                IconButton(onClick = { onDismiss(); onMove(selectedIndex - 1) }, enabled = selectedIndex > 0) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.move_plate_previous))
                }
                IconButton(onClick = { onDismiss(); onMove(selectedIndex + 1) }, enabled = selectedIndex < plates.lastIndex) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.move_plate_next))
                }
                IconButton(onClick = { onDismiss(); onRemove() }, enabled = plates.size > 1) {
                    Icon(Icons.Default.DeleteOutline, stringResource(R.string.remove_plate), tint = DuckyPalette.error)
                }
            }
        }
        AssistChoices(
            listOf(stringResource(R.string.plates_all_short, plates.size),
                stringResource(R.string.plates_pending_short, pending), stringResource(R.string.plates_done_short, ready)),
            filter,
        ) { filter = it }
        if (shown.isEmpty()) AssistNote(stringResource(R.string.plates_filters))
        shown.forEach { (index, plate) ->
            key(plate.id) {
                val current = index == selectedIndex
                val options = if (current) activeOptions else actions?.plateOptions?.get(plate.id) ?: activeOptions
                val name = plate.name ?: stringResource(R.string.plate_number, index + 1)
                val output = results.outcomeFor(plate.id)
                var rectangles by remember(plate.objects, options) { mutableStateOf<List<PrintRect>>(emptyList()) }
                LaunchedEffect(plate.objects, options) {
                    rectangles = withContext(Dispatchers.Default) {
                        plate.objects.map { obj ->
                            ensureActive()
                            obj.printExtents().placed(obj.transform, options)
                        }
                    }
                }
                Surface(
                    onClick = { onDismiss(); if (!current) onSelect(plate.id) },
                    shape = RoundedCornerShape(18.dp),
                    color = if (current) DuckyPalette.accent.copy(alpha = 0.10f) else DuckyPalette.raised,
                    modifier = Modifier.semantics { selected = current },
                ) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        PlateMap(options, rectangles, name, modifier = Modifier.size(63.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, color = DuckyPalette.text)
                            if (plate.objects.isNotEmpty()) {
                                AssistNote(stringResource(R.string.plates_details, plate.objects.size,
                                    options.layerHeight.shortMm(), mass.format(options.fillDensity * 100f)))
                            }
                            if (output != null) {
                                AssistNote(durationLabel(output.estimatedSeconds.toDouble()) + " · " +
                                    mass.format(output.filamentGrams) + " g", DuckyPalette.success)
                            } else AssistNote(stringResource(
                                if (plate.objects.isEmpty()) R.string.plates_empty else R.string.plates_pending,
                            ))
                        }
                        if (current) Icon(Icons.Default.Check, null, Modifier.size(20.dp), tint = DuckyPalette.accent)
                    }
                }
            }
        }
        if (ready > 0 && pending > 0) AssistNote(stringResource(R.string.plates_not_current))
    }
}
