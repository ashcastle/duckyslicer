package com.ashcastle.duckyslicer

import java.util.UUID
import kotlin.math.abs
import org.json.JSONObject

/**
 * Only keep whitelisted numeric settings. A Klipper configuration can also contain
 * executable macros, local paths and secrets, none of which belong in a project.
 */
internal data class RemoteAutoSetup(
    val profileId: String,
    val kind: RemoteDeviceKind,
    val machine: PrinterProfile,
    val filamentDiameter: Float? = null,
) {
    fun proposal(
        current: SliceOptions,
        width: Float,
        depth: Float,
        height: Float,
        firmware: String,
    ): SliceOptions? {
        if (current.resolvedFilamentSlots().size != 1) return null
        if (kind == RemoteDeviceKind.KLIPPER) {
            if (firmware != "klipper" || width !in 50f..machine.bedSizeX ||
                depth !in 50f..machine.bedSizeY || height !in 50f..machine.maxPrintHeight
            ) return null
        } else if (width != machine.bedSizeX || depth != machine.bedSizeY || height != machine.maxPrintHeight) {
            return null
        }
        val printer = machine.copy(
            bedSizeX = width,
            bedSizeY = depth,
            maxPrintHeight = height,
            bedPolygon = rectangularBedPolygon(width, depth),
            gcodeFlavor = firmware,
        )
        if (!ProfileValidation.printer(printer)) return null
        val material = current.resolvedFilamentSlots().single()
        if (!material.compatiblePrinters.matchesPrinter(printer) ||
            material.filamentStartGcode.isNotBlank() || material.filamentEndGcode.isNotBlank() ||
            (filamentDiameter != null && abs(current.filamentDiameter - filamentDiameter) > 0.001f)
        ) return null

        // Built-in standard presets target specific machines. Reuse a compatible
        // local process or create a generic one instead of assigning another machine's preset.
        val selected = current.selectPrinter(printer)
        val nozzle = printer.nozzleDiameter
        val updated = if (
            selected.quality.compatiblePrinters.matchesPrinter(printer) &&
            selected.quality.nozzleDiameter == nozzle &&
            selected.layerHeight in printer.minLayerHeight..printer.maxLayerHeight &&
            selected.firstLayerHeight in printer.minLayerHeight..printer.maxLayerHeight &&
            selected.printSpeed <= minOf(printer.maxSpeedX, printer.maxSpeedY)
        ) {
            selected
        } else {
            val layer = minOf(nozzle * 0.5f, 0.4f).coerceIn(printer.minLayerHeight, printer.maxLayerHeight)
            val process = QualityProfile(
                id = "remote-standard-$nozzle",
                name = "$layer mm · $nozzle mm",
                layerHeightMm = layer,
                firstLayerHeightMm = layer,
                perimeters = 2,
                fillDensity = 0.15f,
                printSpeed = minOf(50f, printer.maxSpeedX, printer.maxSpeedY),
                nozzleDiameter = nozzle,
            )
            if (!ProfileValidation.slicing(process)) return null
            selected.selectQuality(process)
        }
        return updated.takeIf { material.compatiblePrints.matchesQuality(it.quality) }
    }
}

internal fun parseRemoteAutoSetup(profile: RemoteDeviceProfile, response: JSONObject): RemoteAutoSetup? {
    if (response.has("error")) return null
    return when (profile.kind) {
        RemoteDeviceKind.OCTOPRINT -> {
            val profiles = response.optJSONObject("profiles") ?: return null
            val id = profiles.keys().asSequence().singleOrNull {
                profiles.optJSONObject(it)?.opt("current") == true
            } ?: return null
            val active = profiles.optJSONObject(id) ?: return null
            if (id.isBlank() || active.opt("id") != id) return null
            val volume = active.optJSONObject("volume") ?: return null
            val extruder = active.optJSONObject("extruder") ?: return null
            val origin = volume.opt("origin")
            if (volume.opt("formFactor") != "rectangular" ||
                (origin != "center" && origin != "lowerleft") ||
                (!volume.isNull("custom_box") && volume.opt("custom_box") != false) ||
                (extruder.opt("count") as? Number)?.toDouble() != 1.0
            ) return null
            val width = volume.number("width") ?: return null
            val depth = volume.number("depth") ?: return null
            val machine = profile.genericPrinter(
                width, depth,
                volume.number("height") ?: return null,
                extruder.number("nozzleDiameter") ?: return null,
            ).copy(
                bedOriginX = if (origin == "center") -width / 2f else 0f,
                bedOriginY = if (origin == "center") -depth / 2f else 0f,
            )
            RemoteAutoSetup(profile.id, profile.kind, machine)
        }
        RemoteDeviceKind.KLIPPER -> {
            val status = (response.optJSONObject("result") ?: response).optJSONObject("status") ?: return null
            val settings = status.optJSONObject("configfile")?.optJSONObject("settings") ?: return null
            val printer = settings.optJSONObject("printer") ?: return null
            val tool = settings.optJSONObject("extruder") ?: return null
            val kinematics = printer.opt("kinematics") as? String ?: return null
            // An extruder_stepper is a synchronized motor, not a second hotend.
            if (kinematics !in listOf("cartesian", "corexy", "corexz") ||
                settings.keys().asSequence().any {
                    it.startsWith("dual_carriage") || ADDITIONAL_EXTRUDER.matches(it)
                }
            ) return null
            val head = status.optJSONObject("toolhead") ?: return null
            val min = head.optJSONArray("axis_minimum") ?: return null
            val max = head.optJSONArray("axis_maximum") ?: return null
            // Only propose a positive XYZ box anchored at zero. Never add the
            // negative parking travel to its size, or infer bed size from mesh limits.
            for (i in 0..2) {
                val lower = (min.opt(i) as? Number)?.toFloat() ?: return null
                if (lower !in -1_500f..0f) return null
            }
            val filament = tool.number("filament_diameter") ?: return null
            if (filament !in 1f..3.5f) return null
            val machine = profile.genericPrinter(
                (max.opt(0) as? Number)?.toFloat() ?: return null,
                (max.opt(1) as? Number)?.toFloat() ?: return null,
                (max.opt(2) as? Number)?.toFloat() ?: return null,
                tool.number("nozzle_diameter") ?: return null,
            ).limitKlipperMotion(printer).copy(
                gcodeFlavor = "klipper",
                printerStructure = if (kinematics == "corexy") "corexy" else "undefine",
            )
            RemoteAutoSetup(profile.id, profile.kind, machine, filament)
        }
    }.takeIf { ProfileValidation.printer(it.machine) }
}

private val ADDITIONAL_EXTRUDER = Regex("extruder[0-9]+")

private fun JSONObject.number(key: String): Float? = (opt(key) as? Number)?.toFloat()

// A missing limit leaves the generic preset in place. Klipper applies the
// global limits to Z as well, even when no separate Z limits were specified.
private fun PrinterProfile.limitKlipperMotion(settings: JSONObject): PrinterProfile {
    fun limit(key: String): Float = settings.number(key)?.takeIf { it.isFinite() && it > 0f }
        ?: Float.MAX_VALUE
    val speed = limit("max_velocity")
    val acceleration = limit("max_accel")
    val limits = silentMotionLimits.copy(
        maxSpeedX = minOf(maxSpeedX, speed),
        maxSpeedY = minOf(maxSpeedY, speed),
        maxSpeedZ = minOf(maxSpeedZ, speed, limit("max_z_velocity")),
        maxAccelerationX = minOf(maxAccelerationX, acceleration),
        maxAccelerationY = minOf(maxAccelerationY, acceleration),
        maxAccelerationZ = minOf(maxAccelerationZ, acceleration, limit("max_z_accel")),
        maxAccelerationExtruding = minOf(maxAccelerationExtruding, acceleration),
        maxAccelerationTravel = minOf(maxAccelerationTravel, acceleration),
    )
    return copy(
        maxSpeedX = limits.maxSpeedX,
        maxSpeedY = limits.maxSpeedY,
        maxSpeedZ = limits.maxSpeedZ,
        maxAccelerationX = limits.maxAccelerationX,
        maxAccelerationY = limits.maxAccelerationY,
        maxAccelerationZ = limits.maxAccelerationZ,
        maxAccelerationExtruding = limits.maxAccelerationExtruding,
        maxAccelerationTravel = limits.maxAccelerationTravel,
        silentMotionLimits = limits,
    )
}

/** Editing an existing connection can point it at a different machine. Keep its URL out of the project. */
internal fun RemoteDeviceProfile.remotePrinterId(nozzle: Float): String {
    val source = "$id:$kind:$nozzle:${normalizeRemoteBaseUrl(baseUrl)}"
    return "remote-" + UUID.nameUUIDFromBytes(source.toByteArray())
}

private fun RemoteDeviceProfile.genericPrinter(
    width: Float,
    depth: Float,
    height: Float,
    nozzle: Float,
): PrinterProfile {
    val source = if (kind == RemoteDeviceKind.KLIPPER) "Klipper" else "OctoPrint"
    return PrinterProfile.CUSTOM_CARTESIAN.copy(
        id = remotePrinterId(nozzle),
        name = "$source · $nozzle mm",
        builtIn = false,
        bedSizeX = width,
        bedSizeY = depth,
        bedPolygon = rectangularBedPolygon(width, depth),
        maxPrintHeight = height,
        nozzleDiameter = nozzle,
        maxLayerHeight = nozzle * 0.7f,
        emitMachineLimitsToGcode = false,
    )
}
