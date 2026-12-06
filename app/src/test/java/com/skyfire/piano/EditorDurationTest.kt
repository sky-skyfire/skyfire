package com.skyfire.piano

import com.skyfire.piano.editor.core.defaultDurationMs
import com.skyfire.piano.editor.core.nearestDurationSlots
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorDurationTest {

    @Test
    fun `per-layer defaults follow 380 560 960`() {
        assertEquals(380, defaultDurationMs(1, 100))
        assertEquals(560, defaultDurationMs(2, 100))
        assertEquals(960, defaultDurationMs(3, 100))
        // 未知声部按主旋律
        assertEquals(380, defaultDurationMs(0, 100))
    }

    @Test
    fun `duration never shorter than one slot or longer than 8000`() {
        assertEquals(500, defaultDurationMs(1, 500))
        assertEquals(2000, defaultDurationMs(2, 2000))
        assertEquals(8000, defaultDurationMs(3, 10_000))
    }

    @Test
    fun `nearest duration slots snap to the six standard values`() {
        assertEquals(1, nearestDurationSlots(1))
        assertEquals(2, nearestDurationSlots(3))
        assertEquals(4, nearestDurationSlots(5))
        assertEquals(8, nearestDurationSlots(10))
        assertEquals(12, nearestDurationSlots(14))
        assertEquals(16, nearestDurationSlots(20))
    }
}
