package com.ashcastle.duckyslicer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteAutoSetupInstrumentedTest {
    @Test
    fun defaultProjectCanSliceWithBothReadOnlySetupProposals() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val model = File.createTempFile("remote-setup-", ".stl", context.cacheDir)
        val initial = SliceOptions()
        val octo = RemoteDeviceProfile("local", "Test", RemoteDeviceKind.OCTOPRINT, "http://localhost")
        val octoResponse = JSONObject(
            """{"profiles":{"active":{"id":"active","current":true,
                "volume":{"formFactor":"rectangular","origin":"center",
                    "width":220,"depth":220,"height":250},
                "extruder":{"count":1,"nozzleDiameter":0.6}}}}""",
        )
        val moonrakerResponse = JSONObject(
            """{"result":{"status":{"toolhead":{"axis_minimum":[-4,-2,0,0],"axis_maximum":[235,235,260,0]},
                "configfile":{"settings":{"printer":{"kinematics":"corexy"},
                    "extruder":{"nozzle_diameter":0.4,"filament_diameter":1.75}}}}}}""",
        )
        try {
            DenseBinaryStlFixture.writeTorus(model, majorSegments = 32, minorSegments = 12)
            listOf(
                requireNotNull(parseRemoteAutoSetup(octo, octoResponse)) to "marlin2",
                requireNotNull(
                    parseRemoteAutoSetup(octo.copy(kind = RemoteDeviceKind.KLIPPER), moonrakerResponse),
                ) to "klipper",
            ).forEach { (setup, firmware) ->
                val proposal = requireNotNull(setup.proposal(initial, 220f, 220f, 250f, firmware))
                val result = OnDeviceSlicer.slice(model, proposal)
                try {
                    assertTrue(result.layers > 10)
                    assertTrue(result.filamentMm > 0f)
                    assertTrue(result.output.length() > 1_000)
                } finally {
                    result.output.delete()
                }
            }
        } finally {
            model.delete()
        }
    }
}
