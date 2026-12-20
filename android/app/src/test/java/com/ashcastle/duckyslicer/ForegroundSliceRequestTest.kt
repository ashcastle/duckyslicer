package com.ashcastle.duckyslicer

import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundSliceRequestTest {
    @Test
    fun finishAcceptsAnIdDeserializedFromAnotherIntent() {
        val active = AtomicReference<String?>("slice-17")
        val delivered = String("slice-17".toCharArray())
        assertNotSame(active.get(), delivered)
        assertTrue(active.clearMatchingSliceRequest(delivered))
        assertNull(active.get())
        assertFalse(active.clearMatchingSliceRequest(delivered))
    }

    @Test
    fun delayedFinishDoesNotClearTheNextJob() {
        val next = "slice-18"
        val active = AtomicReference<String?>(next)
        assertFalse(active.clearMatchingSliceRequest("slice-17"))
        assertSame(next, active.get())
    }
}
