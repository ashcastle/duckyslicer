package com.ashcastle.duckyslicer

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NonPlanarTopTest {
    @get:Rule val folder = TemporaryFolder()

    private val original = """
        G90
        G21
        M83
        ;LAYER_CHANGE
        ;Z:0.2
        ;HEIGHT:0.2
        G1 X1 Y1 Z.2 F1000
        ;TYPE:Top surface
        G1 X9 E.4
        ;LAYER_CHANGE
        ;Z:0.4
        ;HEIGHT:0.2
        G1 X1 Y2 Z.4 F10000
        ;TYPE:Outer wall
        G1 X2 Y2 E.06
        ;TYPE:Top surface
        G1 X8 Y2 E.3 F3600
        G1 Z.8 F12000
        G1 X1 Y1
        ;TYPE:Custom
        G28 X0
    """.trimIndent()

    private fun surface(z1: Float = 0.30f, z2: Float = 0.42f): TopSurfaceMap {
        val model = folder.newFile()
        val data = ByteBuffer.allocate(184).order(ByteOrder.LITTLE_ENDIAN)
        data.position(80)
        data.putInt(2)
        for (v in listOf(
            floatArrayOf(0f, 0f, z1, 10f, 0f, z2, 10f, 10f, z2),
            floatArrayOf(0f, 0f, z1, 10f, 10f, z2, 0f, 10f, z1),
        )) {
            data.put(ByteArray(12))
            v.forEach { data.putFloat(it) }
            data.putShort(0)
        }
        model.writeBytes(data.array())
        return requireNotNull(TopSurfaceMap.read(model) {})
    }

    private fun rewrite(
        code: String = original,
        map: TopSurfaceMap = surface(),
        minHeight: Double = 0.08,
        limit: Long = 100_000,
    ): String? {
        val input = folder.newFile().apply { writeText(code) }
        val candidate = folder.newFile()
        val applied = NonPlanarTop(map, minHeight, 2.0, 0.4).rewrite(input, candidate, limit, {})
        assertEquals(code, input.readText())
        return if (applied) candidate.readText() else null
    }

    @Test
    fun variesZAndFlowInsideOnlyTheTopStrokeAndRestoresFeedAndEndpoint() {
        val result = requireNotNull(rewrite())
        assertTrue(result.startsWith(original.substringBefore("G1 X8 Y2")))
        assertTrue(result.endsWith(";DUCKY_NONPLANAR_END\nG1 Z.8 F12000\nG1 X1 Y1\n;TYPE:Custom\nG28 X0\n"))
        val block = result.substringAfter(";DUCKY_NONPLANAR_BEGIN\n").substringBefore(";DUCKY_NONPLANAR_END")
        assertTrue(block.endsWith("G1 F3600\n"))
        val moves = block.lines().filter { it.startsWith("G1 X") }
        assertTrue(moves.first().endsWith(" F800"))
        var x = 2.0
        var z = 0.4
        var total = 0.0
        for (move in moves) {
            val fields = move.split(' ').drop(1).associate { it.first() to it.drop(1).toDouble() }
            val nextX = fields.getValue('X')
            val nextZ = fields.getValue('Z')
            assertEquals(2.0, fields.getValue('Y'), 0.0)
            assertTrue(nextZ in 0.33..0.4)
            assertTrue(abs(nextZ - z) <= 0.12 * (nextX - x) + 0.000001)
            val expected = 0.3 / moves.size * ((nextZ + z) / 2 - 0.2) / 0.2
            assertEquals(expected, fields.getValue('E'), 0.000001)
            total += fields.getValue('E')
            x = nextX
            z = nextZ
        }
        assertTrue(total in 0.2..0.29)
        assertEquals(8.0, x, 0.0)
        assertEquals(0.4, z, 0.0)
        assertTrue(requireNotNull(rewrite(minHeight = 0.18)).contains(" Z0.38 "))
    }

    @Test
    fun ignoresFlatSteepOccludedOrMissingGeometryAndRespectsMinimumHeight() {
        assertNull(rewrite(map = surface(0.35f, 0.35f)))
        assertNull(rewrite(map = surface(0.3f, 3f)))
        assertNull(rewrite(map = surface(2f, 2.1f)))
        assertNull(rewrite(code = original.replace("Y2", "Y20")))
        assertNull(rewrite(minHeight = 0.2))
        assertNull(TopSurfaceMap.read(folder.newFile()) {})
    }

    @Test
    fun rejectsUncertainCoordinatesUnsupportedMovesAndExcessiveOutput() {
        for (mode in listOf("G91", "M82", "G20", "G92 X2", "G2 X2 Y3 I1 J2", "T1", "G1 XNaN")) {
            assertNull(mode, rewrite(original.replace("G1 Z.8", mode + "\nG1 Z.8")))
        }
        assertNull(rewrite(original.replace("Z.4 F10000", "Z.8 F10000")))
        assertNull(rewrite(original.replace("M83", "M82")))
        assertNull(rewrite(limit = 100))
    }

    @Test
    fun discardsPartialRewriteOnIncompatibilityAndCancellation() {
        val root = folder.newFolder()
        val store = SliceArtifactStore(root, usableSpace = { Long.MAX_VALUE })
        store.prepareForSlice()
        val source = File(root, SliceArtifactStore.NATIVE_OUTPUT_NAME).apply { writeText(original) }
        assertFalse(store.rewriteNativeOutput(source) { _, output ->
            output.writeText("partial")
            false
        })
        val processor = NonPlanarTop(surface(), 0.08, 2.0, 0.4)
        assertThrows(SlicingCancelledException::class.java) {
            store.rewriteNativeOutput(source) { input, output ->
                processor.rewrite(input, output, 100_000, { throw SlicingCancelledException() })
            }
        }
        assertEquals(original, source.readText())
        assertTrue(File(root, SliceArtifactStore.OUTPUT_DIRECTORY).listFiles()!!.isEmpty())
    }
}
