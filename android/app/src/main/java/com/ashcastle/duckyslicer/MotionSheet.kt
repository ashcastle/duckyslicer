package com.ashcastle.duckyslicer

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One page, one layer, no editing or sending. The original file remains authoritative. */
@Composable
internal fun MotionSheet(
    source: MotionSource,
    layer: Int,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
) {
    var from by rememberSaveable(layer) { mutableIntStateOf(0) }
    var requested by rememberSaveable(layer) { mutableIntStateOf(-1) }
    var page by remember(source, layer, from) { mutableStateOf<MotionTrack?>(null) }
    var failed by remember(source, layer, from) { mutableStateOf(false) }
    LaunchedEffect(source, layer, from) {
        val loaded = withContext(Dispatchers.IO) { runCatching { source.page(layer, from) }.getOrNull() }
        if (loaded != null) page = loaded else failed = true
    }
    val track = page
    val selected = if (track == null || track.count == 0) -1 else if (requested < 0) {
        track.lastDeposit.takeIf { it >= 0 } ?: (track.count - 1)
    } else (requested - from).coerceIn(0, track.count - 1)

    fun move(index: Int) {
        val absolute = from + index
        if (track == null || absolute !in 0 until track.total) return
        from = (absolute / MotionTrack.LIMIT) * MotionTrack.LIMIT
        requested = absolute
    }

    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    AssistSheet(
        scrollState = scroll,
        title = stringResource(R.string.motion_trace_layer, layer + 1),
        onDismiss = onDismiss,
        headingAction = {
            TextButton(onClick = onBack) { Text(stringResource(R.string.motion_trace_layers)) }
        },
        actions = {
            if (track != null && selected >= 0) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    val description = stringResource(R.string.motion_trace_count, from + selected + 1, track.total)
                    Text(description, style = MaterialTheme.typography.labelMedium, color = DuckyPalette.textMuted)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { move(selected - 1) }, enabled = from + selected > 0) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.motion_trace_before))
                        }
                        DuckySlider(
                            value = selected.toFloat(), onValueChange = { move(it.roundToInt()) },
                            valueRange = 0f..(track.count - 1).coerceAtLeast(1).toFloat(),
                            enabled = track.count > 1,
                            modifier = Modifier.weight(1f).semantics { contentDescription = description },
                        )
                        IconButton(onClick = { move(selected + 1) }, enabled = from + selected < track.total - 1) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.motion_trace_after))
                        }
                    }
                }
            }
        },
    ) {
        when {
            failed -> AssistNote(stringResource(R.string.motion_trace_unavailable), DuckyPalette.warning)
            track == null -> AssistNote(stringResource(R.string.motion_trace_loading))
            track.count == 0 -> AssistNote(stringResource(R.string.motion_trace_empty))
            else -> {
                MotionPageBody(source, track, selected, ::move) { scope.launch { scroll.scrollTo(0) } }
                if (track.total > track.count) {
                    AssistNote(stringResource(R.string.motion_trace_partial, from + 1, from + track.count, track.total))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { move(-MotionTrack.LIMIT) }, enabled = from > 0) {
                            Text(stringResource(R.string.motion_trace_previous_page))
                        }
                        TextButton(onClick = { move(track.count) }, enabled = from + track.count < track.total) {
                            Text(stringResource(R.string.motion_trace_next_page))
                        }
                    }
                }
                AssistNote(stringResource(R.string.motion_trace_context))
            }
        }
    }
}

@Composable
private fun MotionPageBody(
    source: MotionSource,
    track: MotionTrack,
    selected: Int,
    move: (Int) -> Unit,
    onLocate: () -> Unit,
) {
    var bySpeed by rememberSaveable { mutableStateOf(false) }
    var showTravel by rememberSaveable { mutableStateOf(true) }
    var fitAll by rememberSaveable { mutableStateOf(false) }
    var recenter by remember { mutableIntStateOf(0) }
    val speedGraph = bySpeed && track.maxSpeed > 0
    val canFit = track.inkBounds.valid && track.longestTravel >= 0
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (track.maxSpeed > 0f) {
            AssistChoices(
                listOf(stringResource(R.string.motion_trace_mode), stringResource(R.string.motion_trace_speed)),
                if (speedGraph) 1 else 0, Modifier.weight(1f),
            ) { bySpeed = it == 1 }
        } else Spacer(Modifier.weight(1f))
        if (track.longestTravel >= 0 && track.lastDeposit >= 0) {
            FilterChip(
                selected = showTravel, onClick = { showTravel = !showTravel },
                label = { Text(stringResource(R.string.motion_trace_travel)) },
            )
        }
        if (canFit) TextButton(onClick = { fitAll = !fitAll }) {
            Text(stringResource(if (fitAll) R.string.motion_trace_reset_print else R.string.motion_trace_reset))
        }
    }
    key(recenter) {
        MotionPlot(track, selected, speedGraph, showTravel || track.lastDeposit < 0, fitAll, move)
    }
    MotionLegend(track, speedGraph, showTravel || track.lastDeposit < 0)
    MotionDetails(source, track, selected)
    AssistNote(stringResource(R.string.motion_trace_tip))
    if (track.count <= 1) return
    AssistTitle(stringResource(R.string.motion_trace_jumps))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        @Composable
        fun Jump(label: Int, onClick: () -> Unit) {
            FilledTonalButton(onClick = {
                fitAll = label == R.string.motion_trace_longest || label == R.string.motion_trace_next_tool ||
                    label == R.string.motion_trace_next_retract
                recenter++
                onClick()
                onLocate()
            }) { Text(stringResource(label)) }
        }
        if (track.fastest >= 0) Jump(R.string.motion_trace_fastest) { move(track.fastest) }
        if (track.longestTravel >= 0) Jump(R.string.motion_trace_longest) { move(track.longestTravel) }
        if (track.hasRetraction) Jump(R.string.motion_trace_next_retract) {
            move(track.nextAfter(selected) { track.delta(it) < 0f })
        }
        if (track.hasSwap) Jump(R.string.motion_trace_next_tool) {
            move(track.nextAfter(selected) { it > 0 && track.tool(it) != track.tool(it - 1) })
        }
        if (track.firstDeposit >= 0) Jump(R.string.motion_trace_first) { move(track.firstDeposit) }
        if (track.lastDeposit > track.firstDeposit) Jump(R.string.motion_trace_last) { move(track.lastDeposit) }
    }
}

@Composable
private fun MotionDetails(source: MotionSource, track: MotionTrack, i: Int) {
    var excerpt by remember(source, track, i) { mutableStateOf<String?>(null) }
    LaunchedEffect(source, track, i) {
        delay(90)
        excerpt = withContext(Dispatchers.IO) {
            runCatching { source.excerpt(track.offset(i)) }.getOrDefault("")
        }
    }
    val delta = track.delta(i)
    val role = when {
        track.deposits(i) -> ToolpathStyles.getOrNull(track.role(i))?.label ?: R.string.toolpath_other
        delta < 0f -> R.string.motion_trace_retract
        delta > 0f -> R.string.motion_trace_prime
        track.travelMm(i) == 0f && track.startZ(i) != track.z(i) -> R.string.motion_trace_lift
        else -> R.string.motion_trace_travel
    }
    val tool = track.tool(i)
    val feed = track.speed(i).takeIf { it.isFinite() }?.let { stringResource(R.string.motion_trace_f, it.shortMm()) }
    fun coordinates(known: Boolean, x: Float, y: Float, z: Float): String {
        val xy = if (known) "X ${x.shortMm()}   Y ${y.shortMm()}" else "X —   Y —"
        return xy + "   Z " + if (z.isFinite()) z.shortMm() else "—"
    }
    Column(
        Modifier.fillMaxWidth().background(DuckyPalette.raised, RoundedCornerShape(20.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AssistTitle("T$tool · " + stringResource(role), stringResource(R.string.motion_trace_line, track.line(i)))
        val command = excerpt
        Text(
            when {
                command == null -> "G${track.opcode(i)} …"
                command.isEmpty() -> stringResource(R.string.motion_trace_unavailable)
                else -> command
            },
            fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
            minLines = 2,
            style = MaterialTheme.typography.bodyMedium, color = DuckyPalette.text,
        )
        val length = track.travelMm(i)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (length.isFinite() && length > 0f) AssistNote(
                stringResource(R.string.motion_trace_xy) + " " + length.shortMm() + " mm",
            )
            if (feed != null) AssistNote(feed)
            if (delta.isFinite() && delta != 0f) {
                val e = String.format(Locale.ROOT, "%+.6f", delta).trimEnd('0').trimEnd('.')
                AssistNote("ΔE $e", if (delta < 0f) DuckyPalette.warning else DuckyPalette.accent)
            }
        }
        AssistNote(stringResource(R.string.motion_trace_from) + "   " +
            coordinates(track.startKnown(i), track.startX(i), track.startY(i), track.startZ(i)))
        AssistNote(stringResource(R.string.motion_trace_to) + "   " +
            coordinates(track.endKnown(i), track.x(i), track.y(i), track.z(i)))
        if (!length.isFinite()) AssistNote(stringResource(R.string.motion_trace_unknown), DuckyPalette.warning)
    }
}
