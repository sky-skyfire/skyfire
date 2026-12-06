package com.skyfire.piano

import com.skyfire.piano.core.volume.parseVolumeKeyLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VolumeKeyProtocolTest {

    @Test
    fun `volume up down and release are parsed`() {
        assertEquals(true to true, parseVolumeKeyLine("V up 1"))
        assertEquals(false to true, parseVolumeKeyLine("V down 1"))
        assertEquals(true to false, parseVolumeKeyLine("V up 0"))
        assertEquals(false to false, parseVolumeKeyLine("V down 0"))
    }

    @Test
    fun `non key lines and broken lines are ignored`() {
        assertNull(parseVolumeKeyLine("READY keys ok=1"))
        assertNull(parseVolumeKeyLine("V up"))
        assertNull(parseVolumeKeyLine("V up x"))
    }
}
