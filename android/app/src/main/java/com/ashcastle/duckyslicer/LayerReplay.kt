package com.ashcastle.duckyslicer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/** Layer playback only requests a new section after the previous one has returned.
 * No frame queue, bitmap sequence or extra copy of the job is retained. */
@Composable
internal fun BoxScope.LayerReplay(
    preview: GcodeLayerPreview,
    loading: Boolean,
    frameReady: Boolean,
    hasVisiblePaths: Boolean,
    importedColors: Int?,
    roles: Set<Int>,
    tool: Int?,
    colors: List<Int>,
    mode: PreviewColorMode,
    onApply: (Set<Int>, Int?, PreviewColorMode) -> Unit,
    onRange: (Int, Int) -> Unit,
    onClose: () -> Unit,
    camera: @Composable () -> Unit,
) {
    var playing by remember { mutableStateOf(false) }
    var requested by remember { mutableIntStateOf(-1) }
    var step by rememberSaveable { mutableIntStateOf(1) }
    val last = preview.layerCount - 1
    val single = preview.startLayer == preview.endLayer
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val nextRange by rememberUpdatedState(onRange)
    BackHandler { onClose() }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) playing = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(playing, loading, preview, frameReady, step, requested) {
        if (!playing) return@LaunchedEffect
        if (loading || (hasVisiblePaths && !frameReady) ||
            (requested >= 0 && (!single || preview.endLayer != requested))
        ) {
            // Stop if that range could not be loaded. Never queue additional work
            // behind a blocked parser, GPU upload, or rejected layer change.
            delay(6_000)
            playing = false
            return@LaunchedEffect
        }
        if (preview.endLayer == last || !single || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            playing = false
            return@LaunchedEffect
        }
        delay(285)
        val next = (preview.endLayer + step).coerceAtMost(last)
        requested = next
        nextRange(next, next)
    }
    Row(
        modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 620.dp).fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        IconButton(onClick = onClose, modifier = Modifier.glassSurface(24.dp, DuckyPalette.glassControl)) {
            Icon(Icons.Default.Close, stringResource(R.string.replay_exit))
        }
        Spacer(Modifier.weight(1f))
        if (last > 0) {
            Row(
                Modifier.glassSurface(26.dp, DuckyPalette.glassControl),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledIconButton(
                    onClick = {
                        if (playing) playing = false else {
                            requested = if (!single || preview.endLayer == last) 0 else preview.endLayer
                            if (requested == 0 && (!single || preview.endLayer == last)) nextRange(0, 0)
                            playing = true
                        }
                    },
                    enabled = playing || !loading,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = DuckyPalette.accent, contentColor = DuckyPalette.onAccent,
                    ),
                ) {
                    if (playing) Icon(Icons.Default.Pause, stringResource(R.string.replay_pause))
                    else Icon(Icons.Default.PlayArrow, stringResource(R.string.replay_play))
                }
                TextButton(
                    onClick = { step = when (step) { 1 -> 5; 5 -> 10; else -> 1 } },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(stringResource(R.string.replay_step, step), color = DuckyPalette.text)
                }
            }
        }
        Box(Modifier.glassSurface(24.dp, DuckyPalette.glassControl)) {
            PreviewIsolationButton(preview, roles, tool, colors, mode, importedColors,
                compact = true, onOpened = { playing = false }, onRange = onRange, onApply = onApply)
        }
        camera()
    }
    Column(
        modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 510.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth()
            .glassSurface(28.dp, DuckyPalette.glassPanel)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        if (!hasVisiblePaths && !loading && !playing) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.replay_no_path), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, color = DuckyPalette.textMuted)
                TextButton(onClick = { onApply(allPreviewRoles, null, mode) }) {
                    Text(stringResource(R.string.replay_reset))
                }
            }
        }
        PreviewLayerPicker(
            preview, loading, importedColors != null,
            onSelect = { start, end ->
                playing = false
                onRange(start, end)
            },
            visibleRoles = roles, visibleTool = tool,
            onInteract = { playing = false },
        )
    }
}
