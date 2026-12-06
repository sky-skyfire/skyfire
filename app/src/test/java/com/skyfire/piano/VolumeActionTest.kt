package com.skyfire.piano

import com.skyfire.piano.data.VolumeAction
import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeActionTest {
    @Test
    fun `stop action round trips`() {
        assertEquals(VolumeAction.STOP, VolumeAction.of("stop"))
        assertEquals("停止并释放", VolumeAction.STOP.label)
    }
}
