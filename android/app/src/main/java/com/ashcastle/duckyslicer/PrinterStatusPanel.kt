package com.ashcastle.duckyslicer

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay

/** Expire stale controls once, without a permanent timer or recomposition every second. */
@Composable
internal fun printerSampleExpired(sampledAtMillis: Long?): Boolean {
    if (sampledAtMillis == null) return false
    val expires = sampledAtMillis + 2 * IDLE_REMOTE_MONITORING_INTERVAL_MILLIS
    var expired by remember(sampledAtMillis) {
        mutableStateOf(System.currentTimeMillis() !in sampledAtMillis until expires)
    }
    LaunchedEffect(sampledAtMillis) {
        delay((expires - System.currentTimeMillis()).coerceIn(0L, 2 * IDLE_REMOTE_MONITORING_INTERVAL_MILLIS))
        expired = true
    }
    return expired
}

@Composable
internal fun PrinterStatusPanel(
    status: RemoteDeviceStatus?,
    stale: Boolean,
    busy: Boolean,
    onRefresh: () -> Unit,
) {
    val phase = status?.phase
    val showJob = phase?.canControl == true || phase == PrinterPhase.COMPLETE
    val progress = status?.progressPercent?.takeIf { showJob }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val stateText = stringResource(
                when (phase) {
                    PrinterPhase.PRINTING -> R.string.device_state_printing
                    PrinterPhase.PAUSED -> R.string.device_state_paused
                    PrinterPhase.COMPLETE -> R.string.device_state_complete
                    PrinterPhase.CANCELED -> R.string.device_state_canceled
                    PrinterPhase.ERROR -> R.string.device_state_error
                    PrinterPhase.OFFLINE -> R.string.device_state_offline
                    PrinterPhase.READY -> R.string.device_state_ready
                    PrinterPhase.UNKNOWN -> R.string.device_state_unknown
                    PrinterPhase.TRANSITION -> R.string.printer_checking
                    null -> R.string.device_not_checked
                },
            )
            Text(
                if (stale) stringResource(R.string.printer_status_expired) else stateText,
                color = when {
                    stale || phase == PrinterPhase.PAUSED -> DuckyPalette.warning
                    phase == PrinterPhase.ERROR || phase == PrinterPhase.OFFLINE -> DuckyPalette.error
                    phase?.canStart == true -> DuckyPalette.success
                    phase == PrinterPhase.PRINTING -> DuckyPalette.accent
                    else -> DuckyPalette.textMuted
                },
                style = MaterialTheme.typography.titleMedium,
            )
            if (showJob) status.fileName?.let {
                Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            if (status?.awaitingRefresh == false) status.sampledAtMillis?.let {
                SecondaryPrinterText(stringResource(R.string.printer_sample_time, printerClock(it)))
            }
        }
        progress?.let {
            Text(stringResource(R.string.percent_value, it), style = MaterialTheme.typography.titleLarge)
        }
        IconButton(onClick = onRefresh, enabled = !busy) {
            Icon(Icons.Default.Refresh, stringResource(R.string.refresh_device))
        }
    }
    if (status == null || stale || status.awaitingRefresh) return
    if (progress != null) {
        val description = stringResource(R.string.print_progress, progress)
        LinearProgressIndicator(
            progress = { progress / 100f },
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(current = progress / 100f, range = 0f..1f)
            },
            color = DuckyPalette.accent,
            trackColor = DuckyPalette.track,
        )
    }
    if (showJob) {
        val current = status.currentLayer
        val total = status.totalLayers
        val time = listOfNotNull(
            status.elapsedSeconds?.let { stringResource(R.string.remote_elapsed_time, printerDuration(it)) },
            status.remainingSeconds?.takeIf { it > 0 && phase != PrinterPhase.COMPLETE }?.let {
                stringResource(R.string.remote_remaining_time, printerDuration(it))
            },
        )
        val detail = listOfNotNull(
            if (current != null && total != null) stringResource(R.string.printer_layers, current, total) else null,
            status.consumedFilamentMm?.takeIf { it > 0 }?.let { stringResource(R.string.printer_consumed, it / 1_000) },
        )
        Column {
            if (time.isNotEmpty()) SecondaryPrinterText(time.joinToString(" · "))
            if (phase == PrinterPhase.PRINTING && status.sampledAtMillis != null && status.remainingSeconds != null &&
                status.remainingSeconds > 0 && progress != 0
            ) {
                val finish = status.sampledAtMillis + status.remainingSeconds * 1_000
                Text(
                    stringResource(R.string.printer_finish_time, printerClock(finish)),
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (detail.isNotEmpty()) SecondaryPrinterText(detail.joinToString(" · "))
        }
    }
    if (status.nozzleTemperatureC != null || status.bedTemperatureC != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            status.nozzleTemperatureC?.let { temperature ->
                PrinterTemperature(R.string.nozzle_temperature, temperature, status.nozzleTargetC, Modifier.weight(1f))
            }
            status.bedTemperatureC?.let { temperature ->
                PrinterTemperature(R.string.bed_temperature, temperature, status.bedTargetC, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PrinterTemperature(label: Int, current: Double, target: Double?, modifier: Modifier) {
    Column(modifier) {
        SecondaryPrinterText(stringResource(label))
        Text(
            if (target == null) stringResource(R.string.remote_temperature_current, current)
            else stringResource(R.string.remote_temperature_current_target, current, target),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SecondaryPrinterText(value: String) {
    Text(value, style = MaterialTheme.typography.bodySmall, color = DuckyPalette.textMuted)
}

@Composable
private fun printerClock(millis: Long): String {
    val context = LocalContext.current
    val showDate = !DateUtils.isToday(millis)
    return remember(context, millis, showDate) {
        val date = if (showDate) DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH else 0
        DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_TIME or date)
    }
}

@Composable
private fun printerDuration(seconds: Long): String {
    if (seconds < 60L) return stringResource(R.string.duration_under_one_minute)
    val minutes = seconds / 60L
    return if (minutes >= 60L) stringResource(R.string.duration_hours_minutes, minutes / 60L, minutes % 60L)
    else stringResource(R.string.duration_minutes, minutes)
}

@Composable
internal fun PrinterConfirmationTarget(profile: RemoteDeviceProfile, path: String?) {
    Text(profile.name, fontWeight = FontWeight.SemiBold)
    SecondaryPrinterText(profile.baseUrl)
    path?.let { Text(it) }
}

@Composable
internal fun PrinterSliceSummary(slice: SliceOutcome?, staged: RemoteUpload?, options: SliceOptions?) {
    if (slice == null && staged == null) return
    Column {
        Text(
            if (staged != null) stringResource(R.string.sent_file, staged.remotePath)
            else slice?.suggestedName.orEmpty(),
            fontWeight = FontWeight.SemiBold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        PrinterPrintEstimate(slice, options)
        staged?.bytes?.let { SecondaryPrinterText(Formatter.formatShortFileSize(LocalContext.current, it)) }
    }
}

@Composable
internal fun PrinterPrintEstimate(slice: SliceOutcome?, options: SliceOptions?) {
    if (options != null) SecondaryPrinterText(
        stringResource(
            R.string.printer_slice_target,
            options.printerProfile.name,
            editableDecimal(options.nozzleDiameter),
            options.resolvedFilamentSlots().joinToString(" · ") { it.name },
        ),
    )
    if (slice != null) {
        val values = listOfNotNull(
            slice.estimatedSeconds.takeIf { it > 0f }?.let { printerDuration(it.toLong()) },
            slice.filamentGrams.takeIf { it > 0f }?.let { stringResource(R.string.printer_slice_grams, it) },
            stringResource(R.string.preview_layer_count, slice.layers),
        )
        SecondaryPrinterText(values.joinToString(" · "))
    }
}
