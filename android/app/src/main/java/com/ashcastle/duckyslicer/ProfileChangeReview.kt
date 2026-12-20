package com.ashcastle.duckyslicer

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal val ProfileSettingsKind.titleId: Int
    get() = when (this) {
        ProfileSettingsKind.PRINTER -> R.string.printer_profile
        ProfileSettingsKind.FILAMENT -> R.string.filament_profile
        ProfileSettingsKind.SLICING -> R.string.slicing_profile
    }

private data class ProfileChange(
    val id: String,
    val section: String,
    val kind: ProfileSettingsKind,
    val slot: Int,
    val query: String?,
    val label: String,
    val before: String,
    val after: String,
    val reset: SliceOptions?,
)

private val reviewOnly = setOf(
    "name", "nativeName", "slotProfile", "bedPolygon", "bedOriginX", "bedOriginY", "headWrapDetectZone",
    "defaultPrintProfile", "defaultFilamentProfiles", "rammingParameters",
)
private val structuralKeys = setOf("id", "brand", "compatiblePrinters", "compatiblePrints", "builtIn")

/** Never apply an arbitrary JSON patch. Individual resets are restricted to independent values. */
private fun ProfileEditSession.resetTarget(key: String, slot: Int): SliceOptions? {
    if (slot >= 0) {
        if (slot !in opening.resolvedFilamentSlots().indices || slot !in working.resolvedFilamentSlots().indices) return null
        val original = opening.editorFilament(slot)
        val profile = working.editorFilament(slot)
        if (key == "slotColor") return working.updateFilamentColor(slot, opening.resolvedFilamentColors()[slot])
        if (profile.id != original.id) return null
        val update = when (key) {
            "nozzleTemp" -> profile.copy(nozzleTemp = original.nozzleTemp)
            "firstLayerNozzleTemp" -> profile.copy(firstLayerNozzleTemp = original.firstLayerNozzleTemp)
            "bedTemp" -> profile.copy(bedTemp = original.bedTemp)
            "firstLayerBedTemp" -> profile.copy(firstLayerBedTemp = original.firstLayerBedTemp)
            "texturedPlateTemp" -> profile.copy(texturedPlateTemp = original.texturedPlateTemp)
            "firstLayerTexturedPlateTemp" -> profile.copy(firstLayerTexturedPlateTemp = original.firstLayerTexturedPlateTemp)
            "engineeringPlateTemp" -> profile.copy(engineeringPlateTemp = original.engineeringPlateTemp)
            "firstLayerEngineeringPlateTemp" -> profile.copy(firstLayerEngineeringPlateTemp = original.firstLayerEngineeringPlateTemp)
            "coolPlateTemp" -> profile.copy(coolPlateTemp = original.coolPlateTemp)
            "firstLayerCoolPlateTemp" -> profile.copy(firstLayerCoolPlateTemp = original.firstLayerCoolPlateTemp)
            "texturedCoolPlateTemp" -> profile.copy(texturedCoolPlateTemp = original.texturedCoolPlateTemp)
            "firstLayerTexturedCoolPlateTemp" -> profile.copy(firstLayerTexturedCoolPlateTemp = original.firstLayerTexturedCoolPlateTemp)
            "superTackPlateTemp" -> profile.copy(superTackPlateTemp = original.superTackPlateTemp)
            "firstLayerSuperTackPlateTemp" -> profile.copy(firstLayerSuperTackPlateTemp = original.firstLayerSuperTackPlateTemp)
            "graphicEffectPlateTemp" -> profile.copy(graphicEffectPlateTemp = original.graphicEffectPlateTemp)
            "firstLayerGraphicEffectPlateTemp" -> profile.copy(firstLayerGraphicEffectPlateTemp = original.firstLayerGraphicEffectPlateTemp)
            "maxVolumetricSpeed" -> profile.copy(maxVolumetricSpeed = original.maxVolumetricSpeed)
            "costPerKilogram" -> profile.copy(costPerKilogram = original.costPerKilogram)
            "density" -> profile.copy(density = original.density)
            "flowRatio" -> profile.copy(flowRatio = original.flowRatio)
            "notes" -> profile.copy(notes = original.notes)
            "retractLength" -> profile.copy(retractLength = original.retractLength)
            "retractSpeed" -> profile.copy(retractSpeed = original.retractSpeed)
            "pressureAdvance" -> profile.copy(pressureAdvance = original.pressureAdvance)
            "filamentStartGcode" -> profile.copy(filamentStartGcode = original.filamentStartGcode)
            "filamentEndGcode" -> profile.copy(filamentEndGcode = original.filamentEndGcode)
            else -> return null
        }
        return working.updateFilamentSlot(slot, update)
    }
    return when (key) {
        "layerHeightMm" -> opening.layerHeight.takeIf { it in working.profileLayerRange }
            ?.let { working.copy(layerHeight = it) }
        "firstLayerHeightMm" -> opening.firstLayerHeight.takeIf { it in working.profileFirstLayerRange }
            ?.let { working.copy(firstLayerHeight = it) }
        "perimeters" -> if (working.spiralMode) null else working.copy(perimeters = opening.perimeters)
        "fillDensity" -> if (working.spiralMode) null else working.copy(fillDensity = opening.fillDensity)
        "topSolidLayers" -> if (working.spiralMode) null else working.copy(topSolidLayers = opening.topSolidLayers)
        "bottomSolidLayers" -> working.copy(bottomSolidLayers = opening.bottomSolidLayers)
        "firstLayerSpeed" -> working.copy(firstLayerSpeed = opening.firstLayerSpeed)
        "printSpeed" -> working.copy(printSpeed = opening.printSpeed)
        "innerWallSpeed" -> working.copy(innerWallSpeed = opening.innerWallSpeed)
        "travelSpeed" -> working.copy(travelSpeed = opening.travelSpeed)
        "sparseInfillSpeed" -> working.copy(sparseInfillSpeed = opening.sparseInfillSpeed)
        "topSurfaceSpeed" -> working.copy(topSurfaceSpeed = opening.topSurfaceSpeed)
        "bridgeSpeed" -> working.copy(bridgeSpeed = opening.bridgeSpeed)
        "supportSpeed" -> working.copy(supportSpeed = opening.supportSpeed)
        "supportTopZDistance" -> working.copy(supportTopZDistance = opening.supportTopZDistance)
        "supportBottomZDistance" -> working.copy(supportBottomZDistance = opening.supportBottomZDistance)
        "supportAngle" -> working.copy(supportAngle = opening.supportAngle)
        "brimWidth" -> working.copy(brimWidth = opening.brimWidth)
        "skirtDistance" -> working.copy(skirtDistance = opening.skirtDistance)
        "seamPosition" -> working.copy(seamPosition = opening.seamPosition)
        "defaultAcceleration" -> working.copy(defaultAcceleration = opening.defaultAcceleration)
        "printFlowRatio" -> working.copy(printFlowRatio = opening.printFlowRatio)
        "maxPrintHeight" -> working.copy(maxPrintHeight = opening.maxPrintHeight)
        "silentMode" -> working.copy(machineMotion = working.machineMotion.copy(silentMode = opening.machineMotion.silentMode))
        "silentMinimumExtrudingRate" -> working.copy(
            machineMotion = working.machineMotion.copy(silentMinimumExtrudingRate = opening.silentMinimumExtrudingRate),
        )
        "silentMinimumTravelRate" -> working.copy(
            machineMotion = working.machineMotion.copy(silentMinimumTravelRate = opening.silentMinimumTravelRate),
        )
        "machineStartGcode" -> working.copy(
            printerProfile = working.printerProfile.copy(machineStartGcode = opening.printerProfile.machineStartGcode),
        )
        "machineEndGcode" -> working.copy(
            printerProfile = working.printerProfile.copy(machineEndGcode = opening.printerProfile.machineEndGcode),
        )
        "notes" -> working.copy(quality = working.quality.copy(notes = opening.quality.notes))
        else -> null
    }
}

private fun Resources.displaySettingValue(key: String, value: Any?, other: Any?): String {
    if (value == null || value == JSONObject.NULL) return getString(R.string.profile_inherited)
    if (value is Boolean) return getString(if (value) R.string.profile_enabled else R.string.profile_disabled)
    if (value is Number) {
        if (key == "slotColor") return String.format(Locale.ROOT, "#%06X", value.toInt() and 0xFFFFFF)
        val suffix = when {
            key == "fillDensity" || key == "fanMinSpeed" || key == "fanMaxSpeed" -> "%"
            key.endsWith("Temp") || key.endsWith("Temperature") -> " °C"
            key == "maxVolumetricSpeed" -> " mm³/s"
            key in setOf("bedSizeX", "bedSizeY", "nozzleDiameter", "diameter", "maxPrintHeight",
                "layerHeightMm", "firstLayerHeightMm", "maxLayerHeight", "minLayerHeight",
                "supportTopZDistance", "supportBottomZDistance", "brimWidth", "retractLength", "zHop") -> " mm"
            key in setOf("printSpeed", "innerWallSpeed", "travelSpeed", "firstLayerSpeed", "topSurfaceSpeed",
                "supportSpeed", "bridgeSpeed", "sparseInfillSpeed", "retractSpeed") -> " mm/s"
            else -> ""
        }
        return exactSettingInput(value.toFloat(), if (key == "fillDensity") 100f else 1f) + suffix
    }
    if (value is JSONArray) {
        var index = 0
        if (other is JSONArray) {
            val end = minOf(value.length(), other.length())
            while (index < end && value.opt(index) == other.opt(index)) index++
        }
        val start = if (value.length() <= 8) 0 else (index - 2).coerceAtLeast(0)
        val end = minOf(value.length(), start + 8)
        val items = (start until end).joinToString(", ") { value.opt(it).toString() }
        val prefix = if (start > 0) "… [$start] " else ""
        return prefix + items.ifBlank { "—" } + if (end < value.length()) " … (+${value.length() - end})" else ""
    }
    if (key == "buildPlateType") {
        BuildPlateType.fromStorage(value.toString())?.let { return getString(it.labelResource()) }
    }
    val text = value.toString()
    if (text.length <= 160 && text.count { it == '\n' } < 4) return text.ifBlank { "—" }
    // A long start/end G-code template often changes only near its last line.
    val against = other.toString()
    var index = 0
    while (index < minOf(text.length, against.length) && text[index] == against[index]) index++
    val start = maxOf(0, index - 32, text.lastIndexOf('\n', index - 1) + 1)
    val end = minOf(text.length, start + 160)
    return (if (start > 0) "…" else "") + text.substring(start, end) + if (end < text.length) "…" else ""
}

private fun ProfileEditSession.changes(resources: Resources): List<ProfileChange> = buildList {
    val a = opening.toProjectJson()
    val b = working.toProjectJson()
    fun addChange(
        kind: ProfileSettingsKind,
        slot: Int,
        key: String,
        previous: Any?,
        current: Any?,
        sameProfile: Boolean = true,
    ) {
        if (previous == current || previous.toString() == current.toString()) return
        val labelKey = if (key == "notes" && kind == ProfileSettingsKind.SLICING) "processNotes" else key
        var label = profileFieldLabels[labelKey]?.let { resources.getString(it) } ?: key
        var query = label.takeIf { labelKey in profileFieldLabels && labelKey !in reviewOnly }
        if (key.endsWith("PlateTemp")) {
            val temp = if (key.startsWith("firstLayer")) R.string.first_layer_bed_temperature else R.string.bed_temperature
            query = resources.getString(temp)
            label += " · " + query
        } else if (key.endsWith("Percent") && (previous is Boolean || current is Boolean)) {
            label += " · %"
        } else if (key.startsWith("bedMesh") || key.startsWith("bestObjectPosition")) {
            if (key.endsWith('X') || key.endsWith('Y')) label += " " + key.last()
        }
        if (kind == ProfileSettingsKind.SLICING && key == "nozzleDiameter") return
        val section = resources.getString(kind.titleId) + if (slot >= 0) " · T${slot + 1}" else ""
        add(ProfileChange(
            "$kind/$slot/$key", section, kind, slot, query, label, resources.displaySettingValue(key, previous, current),
            resources.displaySettingValue(key, current, previous),
            if (sameProfile) resetTarget(key, slot) else null,
        ))
    }
    fun compare(kind: ProfileSettingsKind, slot: Int, left: JSONObject, right: JSONObject) {
        val same = left.optString("id") == right.optString("id")
        left.keys().forEach { key ->
            if (key !in structuralKeys && key != "silentMotionLimits") {
                addChange(kind, slot, key, left.opt(key), right.opt(key), same)
            }
        }
    }
    val printer = ProfileSettingsKind.PRINTER
    compare(printer, -1, a.getJSONObject("printer"), b.getJSONObject("printer"))
    val beforeLimits = opening.machineMotion.silentMotionLimits
    val afterLimits = working.machineMotion.silentMotionLimits
    SILENT_MOTION_LIMIT_CONTROLS.forEach { control ->
        val before = control.value(beforeLimits)
        val after = control.value(afterLimits)
        if (before != after) {
            val label = resources.getString(R.string.silent_setting_label, resources.getString(control.labelResource))
            val units = if (control.unit == MotionLimitUnit.ACCELERATION) " mm/s²" else " mm/s"
            val target = if (opening.printerProfile.id == working.printerProfile.id) {
                working.copy(machineMotion = working.machineMotion.copy(
                    silentMotionLimits = control.update(afterLimits, before),
                ))
            } else null
            add(ProfileChange(
                "quiet/${control.labelResource}", resources.getString(printer.titleId), printer, -1,
                label, label, exactSettingInput(before, 1f) + units, exactSettingInput(after, 1f) + units, target,
            ))
        }
    }
    val filament = ProfileSettingsKind.FILAMENT
    addChange(filament, -1, "buildPlateType", a.opt("buildPlateType"), b.opt("buildPlateType"))
    val beforeSlots = a.getJSONArray("filamentSlots")
    val afterSlots = b.getJSONArray("filamentSlots")
    repeat(maxOf(beforeSlots.length(), afterSlots.length())) { index ->
        val before = beforeSlots.optJSONObject(index)
        val after = afterSlots.optJSONObject(index)
        if (before != null && after != null) {
            compare(filament, index, before, after)
            addChange(filament, index, "slotColor", a.getJSONArray("filamentColors").opt(index),
                b.getJSONArray("filamentColors").opt(index))
        } else {
            addChange(filament, index, "slotProfile", before?.optString("name") ?: "—",
                after?.optString("name") ?: "—", false)
        }
    }
    compare(ProfileSettingsKind.SLICING, -1, a.getJSONObject("slicing"), b.getJSONObject("slicing"))
}

@Composable
internal fun ProfileChangeReview(tools: ProfileEditorTools, onDismiss: () -> Unit) {
    val session = tools.state.session
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val changes by androidx.compose.runtime.key(session, configuration) {
        produceState<Result<List<ProfileChange>>?>(null) {
            value = withContext(Dispatchers.Default) { runCatching { session.changes(resources) } }
        }
    }
    val entries = changes?.getOrNull().orEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_review)) },
        text = {
            when {
                changes == null -> CircularProgressIndicator()
                changes?.isFailure == true -> Text(stringResource(R.string.profile_invalid_draft))
                entries.isEmpty() -> Text(stringResource(R.string.profile_same_settings))
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                    itemsIndexed(entries, key = { _, row -> row.id }) { index, row ->
                        if (entries.getOrNull(index - 1)?.section != row.section) {
                            Text(
                                row.section,
                                Modifier.padding(top = 12.dp, bottom = 6.dp).semantics { heading() },
                                style = MaterialTheme.typography.labelLarge,
                                color = DuckyPalette.accent,
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            var expanded by remember(row.id) { mutableStateOf(false) }
                            Column(
                                Modifier.weight(1f).padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                val query = row.query
                                if (query == null) {
                                    Text(row.label, fontWeight = FontWeight.Medium)
                                } else {
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(
                                            onClickLabel = stringResource(R.string.profile_locate, row.label),
                                        ) {
                                            onDismiss()
                                            tools.locate(row.kind, query, row.slot)
                                        },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(row.label, Modifier.weight(1f, fill = false), fontWeight = FontWeight.Medium)
                                        Icon(Icons.Default.ChevronRight, null, tint = DuckyPalette.textMuted)
                                    }
                                }
                                Text(
                                    row.before + "  →  " + row.after,
                                    modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(bottom = 8.dp),
                                    color = DuckyPalette.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = if (expanded) 14 else 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            row.reset?.let { target ->
                                IconButton(onClick = { tools.edit(target) }, enabled = tools.enabled) {
                                    Icon(Icons.Default.Restore, stringResource(R.string.profile_reset_one, row.label))
                                }
                            }
                        }
                        HorizontalDivider(color = DuckyPalette.hairline)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}
