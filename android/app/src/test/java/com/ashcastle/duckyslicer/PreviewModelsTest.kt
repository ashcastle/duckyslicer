package com.ashcastle.duckyslicer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PreviewModelsTest {
    @Test
    fun nativePayloadKeepsMetadataSegmentsAndRolesWithoutJson() {
        val payload = floatArrayOf(
            17_491f, 4f, 0f, 1f, 2f, 0.2f, 0.4f, 2f, 2f, 2f,
            1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f,
            0.2f, 0.4f,
            1f, 2f, 3f, 4f, 0.2f, 0f, 0f,
            3f, 4f, 5f, 6f, 0.4f, 9f, 1f,
            1f, 2f,
        )

        val preview = GcodeLayerPreview.fromNative(payload)

        assertEquals(0, preview.startLayer)
        assertEquals(1, preview.endLayer)
        assertEquals(2, preview.layerCount)
        assertArrayEquals(payload.copyOfRange(22, 36), preview.segments, 0f)
        assertArrayEquals(floatArrayOf(0.2f, 0.4f), preview.layerZValues, 0f)
        assertEquals(1, preview.toolSegmentCounts[0])
        assertEquals(1, preview.toolSegmentCounts[1])
        assertEquals(1, preview.roleSegmentCounts[0])
        assertEquals(1, preview.roleSegmentCounts[9])
    }

    @Test
    fun boundedSurfaceTailSupportsBothDecodersAndCannotChangeThePathIndex() {
        val base = floatArrayOf(
            17_491f, 4f, 0f, 1f, 2f, 0.2f, 0.4f, 2f, 2f, 2f,
            1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f,
            0.2f, 0.4f,
            1f, 2f, 3f, 4f, 0.2f, 0f, 0f,
            3f, 4f, 5f, 6f, 0.4f, 9f, 1f,
            1f, 2f,
        )
        val tail = floatArrayOf(0.7f, -3f, 12f, 0.4f, 0f, 0f, 1f)
        val raw = base + tail
        val direct = ByteBuffer.allocateDirect(raw.size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
        direct.asFloatBuffer().put(raw)
        for (preview in listOf(
            GcodeLayerPreview.fromNative(raw),
            GcodeLayerPreview.fromTrustedNative(direct, raw.size),
        )) {
            assertEquals(1, preview.surface?.count)
            assertEquals(2, preview.buildRenderPlan(10).segmentCount)
            assertEquals(1f, preview.frame!!.x, 0f)
            assertEquals(7f, preview.frame!!.y, 0f)
            assertEquals(0.3f, preview.frame!!.z, 0.0001f)
            val scene = ToolpathScene(preview, 220f, 220f, 0.92f, 0.75f, PreviewDetail.PERFORMANCE)
            assertEquals(1, ToolpathMeshBuilder.build(scene, useNativePacking = false).pointCount)
            assertEquals(0, ToolpathMeshBuilder.build(scene.copy(visibleRoles = setOf(9)), false).pointCount)
            assertEquals(0, ToolpathMeshBuilder.build(scene.copy(opacity = 0.5f), false).pointCount)
        }
        for ((index, badValue) in listOf(0 to -1f, 2 to Float.NaN, 4 to 10f, 5 to 1.5f, 6 to Float.POSITIVE_INFINITY)) {
            val invalid = tail.copyOf().apply { this[index] = badValue }
            assertThrows(IllegalStateException::class.java) { GcodeLayerPreview.fromNative(base + invalid) }
        }
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromTrustedNative(direct, raw.size - 1)
        }
    }

    @Test
    fun trustedDirectPayloadKeepsExactMetadataAndRejectsInvalidBuffers() {
        val payload = floatArrayOf(
            17_491f, 4f, 0f, 1f, 2f, 0.2f, 0.4f, 2f, 2f, 2f,
            1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f,
            0.2f, 0.4f,
            1f, 2f, 3f, 4f, 0.2f, 0f, 0f,
            3f, 4f, 5f, 6f, 0.4f, 9f, 1f,
            1f, 2f,
        )
        val direct = ByteBuffer.allocateDirect(payload.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
        direct.asFloatBuffer().put(payload)

        val preview = GcodeLayerPreview.fromTrustedNative(direct, payload.size)

        assertEquals(2, preview.layerCount)
        assertArrayEquals(payload.copyOfRange(22, 36), preview.segments, 0f)
        assertEquals(1, preview.roleSegmentCounts[0])
        assertEquals(1, preview.roleSegmentCounts[9])
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromTrustedNative(ByteBuffer.allocate(payload.size * 4), payload.size)
        }
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromTrustedNative(direct, payload.size - 1)
        }
    }

    @Test
    fun nativePayloadRejectsNullTruncatedOrUnknownFormats() {
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromNative(null)
        }
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromNative(floatArrayOf(17_491f, 2f))
        }
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromNative(floatArrayOf(99f, 2f, 0f, 0f, 0f, 0f, 0f))
        }
    }

    @Test
    fun nativePayloadRejectsNonFiniteCoordinatesAndInvalidRoles() {
        val valid = floatArrayOf(
            17_491f, 4f, 0f, 0f, 1f, 0.2f, 0.2f, 1f, 1f, 1f,
            1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
            0.2f,
            1f, 2f, 3f, 4f, 0.2f, 0f, 0f,
            1f,
        )
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromNative(valid.copyOf().apply { this[21] = Float.NaN })
        }
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromNative(valid.copyOf().apply { this[26] = 1.5f })
        }
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromNative(valid.copyOf().apply { this[26] = 10f })
        }
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromNative(valid.copyOf().apply { this[27] = 1.5f })
        }
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromNative(valid.copyOf().apply { this[27] = 16f })
        }
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromNative(valid.copyOf().apply { this[10] = 0f })
        }
        assertThrows(IllegalStateException::class.java) {
            GcodeLayerPreview.fromNative(valid.copyOf().apply { this[28] = 0f })
        }
    }

    @Test
    fun exactVisibleLayerHeightsCanBackProjectPauseEvents() {
        val preview = GcodeLayerPreview(
            startLayer = 4,
            endLayer = 5,
            layerCount = 10,
            minZMm = 1.05f,
            maxZMm = 1.25f,
            segments = floatArrayOf(
                0f, 0f, 1f, 0f, 1.05f, 0f, 0f,
                1f, 0f, 1f, 1f, 1.05f, 0f, 0f,
                0f, 0f, 0f, 1f, 1.25f, 0f, 0f,
            ),
            roleSegmentCounts = intArrayOf(3, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        )

        assertEquals(1.05f, preview.printZForLayer(4))
        assertEquals(1.25f, preview.printZForLayer(5))
        assertEquals(null, preview.printZForLayer(3))
        assertEquals(null, preview.printZForLayer(6))
    }

    @Test
    fun memoryPressureDropsOnlyRebuildablePreviewCaches() {
        val preview = GcodeLayerPreview(
            startLayer = 0,
            endLayer = 1,
            layerCount = 2,
            minZMm = 0.2f,
            maxZMm = 0.4f,
            segments = floatArrayOf(
                0f, 0f, 10f, 0f, 0.2f, 0f, 0f,
                10f, 0f, 10f, 10f, 0.2f, 0f, 0f,
                0f, 0f, 0f, 10f, 0.4f, 1f, 0f,
                0f, 10f, 10f, 10f, 0.4f, 1f, 0f,
            ),
            roleSegmentCounts = intArrayOf(2, 2, 0, 0, 0, 0, 0, 0, 0, 0),
        )
        val authoritativeSegments = preview.segments.copyOf()
        val first = preview.buildRenderPlan(segmentBudget = 4)
        val firstOffsets = first.segmentOffsets.copyOf()
        val firstConnections = first.connectsToPrevious.copyOf()

        assertTrue(preview.derivedCacheStateForTest().indexedPathCount > 0)
        assertEquals(1, preview.derivedCacheStateForTest().renderPlanCount)

        preview.releaseDerivedMemoryForMemoryPressure()

        assertEquals(PreviewDerivedCacheState(0, 0), preview.derivedCacheStateForTest())
        assertArrayEquals(authoritativeSegments, preview.segments, 0f)
        val rebuilt = preview.buildRenderPlan(segmentBudget = 4)
        assertNotSame(first, rebuilt)
        assertArrayEquals(firstOffsets, rebuilt.segmentOffsets)
        assertArrayEquals(firstConnections, rebuilt.connectsToPrevious)
        assertTrue(preview.derivedCacheStateForTest().indexedPathCount > 0)
        assertEquals(1, preview.derivedCacheStateForTest().renderPlanCount)
    }

    @Test
    fun nativePreviewPoolRejectsLeasesReleasedAfterATrim() {
        NativePreviewBufferPool.trimForMemoryPressure()
        val retained = NativePreviewBufferPool.acquire()
        NativePreviewBufferPool.release(retained)
        assertEquals(1, NativePreviewBufferPool.retainedBufferCountForTest())

        val stale = NativePreviewBufferPool.acquire()
        NativePreviewBufferPool.trimForMemoryPressure()
        NativePreviewBufferPool.release(stale)
        assertEquals(0, NativePreviewBufferPool.retainedBufferCountForTest())

        val fresh = NativePreviewBufferPool.acquire()
        assertNotSame(stale.buffer, fresh.buffer)
        assertTrue(fresh.buffer.isDirect)
        assertEquals(ByteOrder.nativeOrder(), fresh.buffer.order())
        assertEquals(GcodeLayerPreview.MAX_PAYLOAD_BYTES, fresh.buffer.capacity())
        NativePreviewBufferPool.release(fresh)
        assertEquals(1, NativePreviewBufferPool.retainedBufferCountForTest())
        NativePreviewBufferPool.trimForMemoryPressure()
    }
}
