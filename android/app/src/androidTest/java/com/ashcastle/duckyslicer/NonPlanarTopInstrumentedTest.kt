package com.ashcastle.duckyslicer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NonPlanarTopInstrumentedTest {
    @Test
    fun shallowRoofFollowsTransformedMeshAndKeepsPreviewLayerIdentity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val model = File.createTempFile("roof-", ".stl", context.cacheDir)
        try {
            writeRoof(model, 3.6f)
            val part = ProjectObject(
                id = "roof",
                model = inspectModel(model.absolutePath),
                transform = ModelTransform(offsetXmm = 35f, offsetYmm = -18f, rotationZdeg = 90f),
            )
            val options = SliceOptions().selectPrinter(PrinterProfile.CUSTOM_CARTESIAN.copy(gcodeFlavor = "klipper"))
            val planar = OnDeviceSlicer.slice(listOf(part), options)
            val shaped = OnDeviceSlicer.slice(
                listOf(part.copy(variableLayerHeights = VariableLayerHeights(nonPlanarTop = true))),
                options,
            )
            try {
                assertFalse(planar.output.readText().contains("DUCKY_NONPLANAR"))
                assertTrue(planar.warnings.isEmpty())
                assertEquals(planar.layers, shaped.layers)
                assertTrue(shaped.suggestedName.startsWith("NP-"))
                assertTrue(SliceWarningCode.NONPLANAR_APPLIED in shaped.warnings)
                val code = shaped.output.readText()
                assertTrue(code.lineSequence().count { it == ";DUCKY_NONPLANAR_BEGIN" } > 4)
                assertEquals(planar.layers, code.lineSequence().count { it == ";LAYER_CHANGE" })

                val payload = ByteBuffer.allocateDirect(GcodeLayerPreview.MAX_PAYLOAD_BYTES)
                    .order(ByteOrder.nativeOrder())
                val used = NativeEngine.previewGcodeRangeInto(shaped.output.absolutePath, 0, Int.MAX_VALUE, payload)
                val preview = GcodeLayerPreview.fromTrustedNative(payload, used)
                assertEquals(planar.layers, preview.layerCount)
                val surface = requireNotNull(preview.surface)
                assertTrue(surface.count in 256..40_000)
                val layer = preview.layerCount / 2
                val section = loadGcodePreview(shaped.output.absolutePath, layer, layer)
                assertTrue(section.surface == null)
                assertEquals(layer, section.startLayer)
                assertEquals(layer, section.endLayer)
                assertTrue(section.segments.isNotEmpty())
                assertTrue((4 until preview.segments.size step GcodeLayerPreview.SEGMENT_STRIDE).any { i ->
                    preview.layerZValues.none { abs(preview.segments[i] - it) < 0.002f }
                })
            } finally {
                planar.output.delete()
                shaped.output.delete()
            }
        } finally {
            model.delete()
        }
    }

    @Test
    fun flatRoofLeavesOriginalPlanarArtifact() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val model = File.createTempFile("flat-", ".stl", context.cacheDir)
        try {
            writeRoof(model, 3f)
            val part = ProjectObject(
                id = "flat",
                model = inspectModel(model.absolutePath),
                variableLayerHeights = VariableLayerHeights(nonPlanarTop = true),
            )
            val outcome = OnDeviceSlicer.slice(listOf(part))
            try {
                assertTrue(SliceWarningCode.NONPLANAR_SKIPPED in outcome.warnings)
                assertFalse(outcome.output.readText().contains("DUCKY_NONPLANAR"))
            } finally {
                outcome.output.delete()
            }
        } finally {
            model.delete()
        }
    }

    private fun writeRoof(file: File, high: Float) {
        val vertices = arrayOf(
            floatArrayOf(0f, 0f, 0f), floatArrayOf(30f, 0f, 0f),
            floatArrayOf(30f, 12f, 0f), floatArrayOf(0f, 12f, 0f),
            floatArrayOf(0f, 0f, 3f), floatArrayOf(30f, 0f, high),
            floatArrayOf(30f, 12f, high), floatArrayOf(0f, 12f, 3f),
        )
        val buffer = ByteBuffer.allocate(84 + 12 * 50).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(80)
        buffer.putInt(12)
        fun quad(a: Int, b: Int, c: Int, d: Int) {
            for (triangle in listOf(intArrayOf(a, b, c), intArrayOf(a, c, d))) {
                buffer.put(ByteArray(12))
                for (i in triangle) vertices[i].forEach { buffer.putFloat(it) }
                buffer.putShort(0)
            }
        }
        quad(0, 3, 2, 1)
        quad(4, 5, 6, 7)
        quad(0, 1, 5, 4)
        quad(1, 2, 6, 5)
        quad(2, 3, 7, 6)
        quad(3, 0, 4, 7)
        file.writeBytes(buffer.array())
    }
}
