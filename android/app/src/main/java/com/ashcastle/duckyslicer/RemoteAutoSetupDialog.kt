package com.ashcastle.duckyslicer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

internal data class RemoteSetupBinding(
    val setup: RemoteAutoSetup?,
    val current: SliceOptions,
    val enabled: Boolean,
    val onRead: (String) -> Unit,
    val onDismiss: (RemoteAutoSetup) -> Unit,
    val onApply: (RemoteAutoSetup, SliceOptions) -> Unit,
)

@Composable
internal fun RemoteAutoSetupDialog(
    deviceName: String,
    setup: RemoteAutoSetup,
    binding: RemoteSetupBinding,
) {
    val machine = setup.machine
    val current = binding.current
    val klipper = setup.kind == RemoteDeviceKind.KLIPPER
    var width by remember(setup) { mutableStateOf(editableDecimal(machine.bedSizeX)) }
    var depth by remember(setup) { mutableStateOf(editableDecimal(machine.bedSizeY)) }
    var height by remember(setup) { mutableStateOf(editableDecimal(machine.maxPrintHeight)) }
    var firmware by remember(setup) { mutableStateOf(if (klipper) "klipper" else "") }
    var confirmed by remember(setup, current, width, depth, height) { mutableStateOf(false) }
    val proposed = remember(setup, current, width, depth, height, firmware) {
        setup.proposal(current, width.millimeters(), depth.millimeters(), height.millimeters(), firmware)
    }
    val dismiss = { binding.onDismiss(setup) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.remote_setup_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(
                        R.string.remote_setup_current,
                        current.printerProfile.name,
                        editableDecimal(current.bedSizeX),
                        editableDecimal(current.bedSizeY),
                        editableDecimal(current.maxPrintHeight),
                        editableDecimal(current.nozzleDiameter),
                    ),
                    color = DuckyPalette.textMuted,
                )
                Text("$deviceName · ${machine.name}", style = MaterialTheme.typography.titleMedium)
                if (klipper) {
                    Text(
                        stringResource(
                            R.string.remote_setup_axis,
                            editableDecimal(machine.bedSizeX),
                            editableDecimal(machine.bedSizeY),
                            editableDecimal(machine.maxPrintHeight),
                            editableDecimal(requireNotNull(setup.filamentDiameter)),
                        ),
                    )
                    SetupDimension(R.string.bed_width, width, machine.bedSizeX) { width = it }
                    SetupDimension(R.string.bed_depth, depth, machine.bedSizeY) { depth = it }
                    SetupDimension(R.string.max_print_height, height, machine.maxPrintHeight) { height = it }
                    Row(
                        modifier = Modifier.fillMaxWidth().toggleable(
                            value = confirmed,
                            role = Role.Checkbox,
                            onValueChange = { confirmed = it },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = confirmed, onCheckedChange = null)
                        Text(stringResource(R.string.remote_setup_verified))
                    }
                } else {
                    Text(
                        stringResource(
                            R.string.remote_setup_volume,
                            width, depth, height,
                            stringResource(
                                if (machine.bedOriginX == 0f) R.string.remote_setup_corner
                                else R.string.remote_setup_center,
                            ),
                        ),
                    )
                    SettingChoices(
                        settingLabel = stringResource(R.string.printer_firmware),
                        entries = listOf("marlin", "marlin2", "klipper", "reprapfirmware"),
                        selected = firmware,
                        optionLabel = {
                            when (it) {
                                "marlin2" -> "Marlin 2"
                                "klipper" -> "Klipper"
                                "reprapfirmware" -> "RepRapFirmware"
                                else -> "Marlin"
                            }
                        },
                        onSelected = { firmware = it },
                    )
                }
                if (proposed != null) {
                    Text(
                        stringResource(
                            R.string.remote_setup_process,
                            proposed.filamentProfile.name,
                            editableDecimal(proposed.layerHeight),
                            editableDecimal(proposed.printSpeed),
                        ),
                    )
                    if (klipper) {
                        Text(
                            stringResource(
                                R.string.remote_setup_limits,
                                editableDecimal(machine.maxSpeedX),
                                editableDecimal(machine.maxAccelerationX),
                                editableDecimal(machine.maxSpeedZ),
                                editableDecimal(machine.maxAccelerationZ),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else if (firmware.isNotEmpty() && width.millimeters() in 50f..machine.bedSizeX &&
                    depth.millimeters() in 50f..machine.bedSizeY &&
                    height.millimeters() in 50f..machine.maxPrintHeight
                ) {
                    Text(stringResource(R.string.remote_setup_material), color = DuckyPalette.error)
                }
                Text(stringResource(R.string.remote_setup_note), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (proposed != null) binding.onApply(setup, proposed) },
                enabled = binding.enabled && proposed != null && (!klipper || confirmed),
            ) { Text(stringResource(R.string.apply_to_project)) }
        },
        dismissButton = {
            TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

private fun String.millimeters(): Float = replace(',', '.').toFloatOrNull() ?: Float.NaN

@Composable
private fun SetupDimension(label: Int, value: String, maximum: Float, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.matches(DECIMAL_INPUT)) onChange(it) },
        label = { Text(stringResource(label)) },
        suffix = { Text("mm") },
        isError = value.millimeters() !in 50f..maximum,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}
