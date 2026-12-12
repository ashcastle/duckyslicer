package com.ashcastle.duckyslicer

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

internal const val OCTO_SETUP = """{
    "profiles":{
        "old":{"id":"old","default":true,"current":false},
        "active":{"id":"active","current":true,
            "volume":{"formFactor":"rectangular","origin":"center","custom_box":false,
                "width":250,"depth":210,"height":200},
            "extruder":{"count":1,"nozzleDiameter":0.6}}
    }
}"""

internal const val KLIPPER_SETUP = """{
    "result":{"status":{
        "toolhead":{"axis_minimum":[-5,-8,-2,0],"axis_maximum":[235,230,250,0]},
        "configfile":{"settings":{
            "printer":{"kinematics":"corexy"},
            "extruder":{"nozzle_diameter":0.4,"filament_diameter":1.75},
            "gcode_macro START_PRINT":{"gcode":"PRIVATE_MACRO"}
        }}
    }}
}"""

class RemoteAutoSetupTest {
    private val octo = RemoteDeviceProfile("o", "Local", RemoteDeviceKind.OCTOPRINT, "http://localhost")
    private val klipper = octo.copy(id = "k", kind = RemoteDeviceKind.KLIPPER)

    @Test
    fun octoPrintUsesOnlyTheExplicitCurrentProfileWithItsActualOrigin() {
        val setup = requireNotNull(parseRemoteAutoSetup(octo, JSONObject(OCTO_SETUP)))
        val current = SliceOptions()
        assertNull(setup.proposal(current, 250f, 210f, 200f, ""))
        assertNull(setup.proposal(current, 260f, 210f, 200f, "marlin"))
        val proposal = requireNotNull(setup.proposal(current, 250f, 210f, 200f, "marlin2"))
        assertEquals(-125f, proposal.bedOriginX)
        assertEquals(-105f, proposal.bedOriginY)
        assertEquals(rectangularBedPolygon(250f, 210f), proposal.bedPolygon)
        assertEquals(0.6f, proposal.nozzleDiameter)
        assertEquals(0.6f, proposal.quality.nozzleDiameter)
        assertEquals("marlin2", proposal.gcodeFlavor)
        assertFalse(proposal.printerProfile.builtIn)
        assertTrue(ProfileValidation.printer(proposal.printerProfile))
        assertTrue(ProfileValidation.slicing(proposal.quality))
        val lowerLeft = requireNotNull(
            parseRemoteAutoSetup(octo, JSONObject(OCTO_SETUP.replace("center", "lowerleft"))),
        )
        assertEquals(0f, lowerLeft.machine.bedOriginX)
        assertEquals(0f, lowerLeft.machine.bedOriginY)
        val noBox = JSONObject(OCTO_SETUP.replace("\"custom_box\":false", "\"custom_box\":null"))
        assertEquals(setup, parseRemoteAutoSetup(octo, noBox))
    }

    @Test
    fun octoPrintRejectsAmbiguousOrUnsupportedPrinterProfiles() {
        listOf(
            "\"current\":true" to "\"current\":false",
            "\"current\":false" to "\"current\":true",
            "\"id\":\"active\"" to "\"id\":\"other\"",
            "center" to "unknown",
            "rectangular" to "circular",
            "\"count\":1" to "\"count\":2",
            "\"custom_box\":false" to "\"custom_box\":{}",
            "\"nozzleDiameter\":0.6" to "\"nozzleDiameter\":\"0.6\"",
            "\"width\":250" to "\"width\":1600",
        ).forEach { (key, value) ->
            assertNull(key, parseRemoteAutoSetup(octo, JSONObject(OCTO_SETUP.replace(key, value))))
        }
        assertNull(parseRemoteAutoSetup(octo, JSONObject(KLIPPER_SETUP)))
    }

    @Test
    fun klipperUsesEditableTravelCapsAndDoesNotImportOrInheritMachineGcode() {
        val current = SliceOptions(
            printerProfile = PrinterProfile.U1_04.copy(
                machineStartGcode = "STALE_START", machineEndGcode = "STALE_END",
            ),
        )
        val setup = requireNotNull(parseRemoteAutoSetup(klipper, JSONObject(KLIPPER_SETUP)))
        assertEquals(235f, setup.machine.bedSizeX)
        assertEquals(230f, setup.machine.bedSizeY)
        assertFalse(setup.toString().contains("PRIVATE_MACRO"))
        assertNull(setup.proposal(current, 236f, 230f, 250f, "klipper"))
        assertNull(setup.proposal(current, 220f, 220f, Float.NaN, "klipper"))
        assertNull(setup.proposal(current, 220f, 220f, 245f, "marlin"))
        val proposal = requireNotNull(setup.proposal(current, 220f, 220f, 245f, "klipper"))
        assertEquals("corexy", proposal.printerStructure)
        assertEquals("klipper", proposal.gcodeFlavor)
        assertEquals(rectangularBedPolygon(220f, 220f), proposal.bedPolygon)
        assertEquals(245f, proposal.maxPrintHeight)
        assertFalse(proposal.printerProfile.emitMachineLimitsToGcode)
        assertEquals("", proposal.printerProfile.machineStartGcode)
        assertEquals("", proposal.printerProfile.machineEndGcode)
        assertEquals("STALE_START", current.printerProfile.machineStartGcode)
    }

    @Test
    fun defaultU1ToRemotePrinterRoundTripsAndBuildsANativeConfiguration() {
        val withStepper = KLIPPER_SETUP.replace("gcode_macro START_PRINT", "extruder_stepper second_motor")
        val setup = requireNotNull(parseRemoteAutoSetup(klipper, JSONObject(withStepper)))
        val base = SliceOptions()
        assertEquals(PrinterProfile.U1_04, base.printerProfile)
        val proposal = requireNotNull(setup.proposal(base, 220f, 220f, 245f, "klipper"))
        val restored = requireNotNull(proposal.toProjectJson().toProjectSliceOptionsOrNull())
        val config = restored.toNativeConfig()
        assertEquals("klipper", config.gcodeFlavor)
        assertEquals("corexy", config.printerStructure)
        assertEquals(0.4f, config.nozzleDiameter)
        assertEquals("", config.machineStartGcode)
        assertEquals("", config.machineEndGcode)
        assertEquals(1, restored.printerProfile.extruderCount)
    }

    @Test
    fun klipperMotionCapsCanLowerButNeverRaiseTheGenericProfileLimits() {
        fun limited(extra: String): SliceOptions {
            val json = JSONObject(KLIPPER_SETUP.replace("\"kinematics\"", "$extra,\"kinematics\""))
            val setup = requireNotNull(parseRemoteAutoSetup(klipper, json))
            return requireNotNull(setup.proposal(SliceOptions(), 220f, 220f, 245f, "klipper"))
        }
        val low = limited(
            """"max_velocity":125,"max_accel":900,"max_z_velocity":6,"max_z_accel":75""",
        )
        assertEquals(125f, low.maxSpeedX)
        assertEquals(125f, low.maxSpeedY)
        assertEquals(6f, low.maxSpeedZ)
        assertEquals(900f, low.maxAccelerationX)
        assertEquals(900f, low.maxAccelerationY)
        assertEquals(75f, low.maxAccelerationZ)
        assertEquals(900f, low.machineMotion.maxAccelerationTravel)
        assertEquals(900f, low.machineMotion.maxAccelerationExtruding)
        assertEquals(6f, low.machineMotion.silentMotionLimits.maxSpeedZ)
        val high = limited(
            """"max_velocity":500,"max_accel":9000,"max_z_velocity":55,"max_z_accel":600""",
        )
        assertEquals(MachineMotionSettings.fromProfile(PrinterProfile.CUSTOM_CARTESIAN), high.machineMotion)
        val globalOnly = limited(""""max_velocity":10,"max_accel":100""")
        assertEquals(10f, globalOnly.maxSpeedZ)
        assertEquals(100f, globalOnly.maxAccelerationZ)
    }

    @Test
    fun klipperRejectsUnknownGeometryMissingCriticalFieldsAndExtraTools() {
        listOf(
            "corexy" to "delta",
            "axis_maximum" to "unavailable",
            "[-5,-8,-2,0]" to "[5,0,0,0]",
            "nozzle_diameter" to "missing",
            "filament_diameter" to "missing",
            "gcode_macro START_PRINT" to "extruder1",
            "gcode_macro START_PRINT" to "dual_carriage",
        ).forEach { (key, value) ->
            assertNull(key, parseRemoteAutoSetup(klipper, JSONObject(KLIPPER_SETUP.replace(key, value))))
        }
        assertNull(parseRemoteAutoSetup(klipper, JSONObject(OCTO_SETUP)))
    }

    @Test
    fun proposalDoesNotTruncateAProjectOrCarryOverIncompatibleFilamentSettings() {
        val setup = requireNotNull(parseRemoteAutoSetup(klipper, JSONObject(KLIPPER_SETUP)))
        val pla = FilamentProfile.GENERIC_PLA
        listOf(
            SliceOptions(filamentSlots = listOf(pla, pla)),
            SliceOptions(filamentDiameter = 2.85f),
            SliceOptions(filamentProfile = pla.copy(filamentEndGcode = "OLD_END")),
            SliceOptions(filamentProfile = pla.copy(compatiblePrinters = listOf("Other printer"))),
        ).forEach { current ->
            assertNull(setup.proposal(current, 200f, 200f, 210f, "klipper"))
        }
    }

    @Test
    fun staleCanceledAndMisdirectedResultsCannotBecomeActiveProposals() {
        val setup = requireNotNull(parseRemoteAutoSetup(klipper, JSONObject(KLIPPER_SETUP)))
        val outcome = RemoteOperationOutcome.SetupRead(setup)
        val reading = RemoteOperationState(profiles = listOf(klipper, octo), selectedProfileId = klipper.id)
            .beginRemoteOperation(4, klipper.id, RemoteNetworkOperationKind.SETUP)
        assertSame(reading, reading.finishRemoteOperation(2, klipper.id, outcome))
        assertNull(reading.copy(selectedProfileId = octo.id).finishRemoteOperation(4, klipper.id, outcome).autoSetup)
        val canceled = reading.withRemoteRequestCancellationRequested(4, klipper.id)
            .finishRemoteOperation(4, klipper.id, outcome)
        assertNull(canceled.autoSetup)
        assertEquals(RemoteOperationMessage.REQUEST_CANCELED, canceled.message)
        val completed = reading.finishRemoteOperation(4, klipper.id, outcome)
        assertSame(setup, completed.autoSetup)
        assertNull(completed.changeRemoteSelection(octo.id).autoSetup)
        assertNull(completed.beginRemoteOperation(5, klipper.id).autoSetup)
    }
}
