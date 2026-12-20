package com.ashcastle.duckyslicer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Check the actual automatic-width path separately from the fixed reference process. */
@RunWith(AndroidJUnit4::class)
class AutoWidthSupportInstrumentedTest {
    @Test
    fun organicSupportKeepsTheDesignedOuterDimensions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val source = File.createTempFile("auto-width-", ".stl", instrumentation.targetContext.cacheDir)
        try {
            instrumentation.context.assets.open("models/support-overhang.stl").use { input ->
                source.outputStream().use(input::copyTo)
            }
            val options = SliceOptions().selectPrinter(PrinterProfile.U1_04)
                .selectFilament(FilamentProfile.GENERIC_PLA.copy(compatiblePrinters = listOf(PrinterProfile.U1_04.name)))
                .selectQuality(QualityProfile.STANDARD)
                .copy(
                    supportType = "tree(auto)", supportStyle = "organic", supportEnabled = true,
                    brimType = "no_brim", brimWidth = 0f, skirtLoops = 0, wipeTowerEnabled = false,
                )
            assertEquals(0f, options.outerWallLineWidth)
            assertEquals(0f, options.supportLineWidth)
            val output = OnDeviceSlicer.slice(source, options).output
            try {
                // The footprint of a support is not the size of the part. Measure
                // the deposited outer wall, including the actual extrusion width.
                var role = ""
                var relative = false
                var supportMoves = 0
                var width = 0f
                var minX = Float.POSITIVE_INFINITY
                var maxX = Float.NEGATIVE_INFINITY
                var minY = Float.POSITIVE_INFINITY
                var maxY = Float.NEGATIVE_INFINITY
                output.forEachLine { line ->
                    when {
                        line.startsWith("; external perimeters extrusion width = ") ->
                            width = line.substringAfter(" = ").substringBefore("mm").toFloat()
                        line.startsWith("M83") -> relative = true
                        line.startsWith("M82") -> relative = false
                        line.startsWith(";TYPE:") -> role = line.substringAfter(':').trim()
                        relative && line.startsWith("G1 ") && " E" in line && " X" in line -> {
                            val e = line.substringAfter(" E").substringBefore(' ').toFloat()
                            if (e <= 0f) return@forEachLine
                            if (role == "Support") supportMoves++
                            if (role != "Outer wall" || " Y" !in line) return@forEachLine
                            val x = line.substringAfter(" X").substringBefore(' ').toFloat()
                            val y = line.substringAfter(" Y").substringBefore(' ').toFloat()
                            minX = minOf(minX, x)
                            maxX = maxOf(maxX, x)
                            minY = minOf(minY, y)
                            maxY = maxOf(maxY, y)
                        }
                    }
                }
                assertTrue("Missing organic support paths", supportMoves > 0)
                assertTrue("No automatic outer width reported", width > 0f)
                assertEquals(44f, maxX - minX + width, 0.02f)
                assertEquals(44f, maxY - minY + width, 0.02f)
            } finally {
                output.delete()
            }
        } finally {
            source.delete()
        }
    }
}
