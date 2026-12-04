package com.skyfire.piano

import com.skyfire.piano.core.keys.GamepadMap
import com.skyfire.piano.core.keys.PadKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadMapTest {

    @Test
    fun `默认布局 15 键顺序和Sky一致`() {
        val notes = GamepadMap.notes15
        assertEquals(15, notes.size)
        assertEquals(
            listOf("LT", "RT", "▼", "A", "◀", "X", "▲", "Y", "▶", "R↓", "LB", "RB", "L↑", "L↓", "R↑"),
            notes.map { it.label },
        )
    }

    @Test
    fun `只支持 15 键谱面`() {
        assertTrue(GamepadMap.supportsKeyCount(15))
        assertFalse(GamepadMap.supportsKeyCount(14))
        assertFalse(GamepadMap.supportsKeyCount(21))
        assertFalse(GamepadMap.supportsKeyCount(8))
    }

    @Test
    fun `按键和轴的 Linux 编码与Sky手柄布局一致`() {
        val lt = GamepadMap.input(0)!!
        assertEquals(PadKind.KEY, lt.kind)
        assertEquals(0x138, lt.code) // BTN_TL2

        val rt = GamepadMap.input(1)!!
        assertEquals(0x139, rt.code) // BTN_TR2

        val down = GamepadMap.input(2)!!
        assertEquals(PadKind.ABS, down.kind)
        assertEquals(0x11, down.code) // ABS_HAT0Y
        assertEquals(1, down.onValue)

        val a = GamepadMap.input(3)!!
        assertEquals(0x130, a.code) // BTN_A

        val left = GamepadMap.input(4)!!
        assertEquals(0x10, left.code) // ABS_HAT0X
        assertEquals(-1, left.onValue)

        val rDown = GamepadMap.input(9)!!
        assertEquals(0x04, rDown.code) // ABS_RY
        assertEquals(32767, rDown.onValue)

        val lb = GamepadMap.input(10)!!
        assertEquals(0x136, lb.code) // BTN_TL

        val lUp = GamepadMap.input(12)!!
        assertEquals(0x01, lUp.code) // ABS_Y
        assertEquals(-32767, lUp.onValue)

        val lDown = GamepadMap.input(13)!!
        assertEquals(0x01, lDown.code) // ABS_Y
        assertEquals(32767, lDown.onValue)

        val rUp = GamepadMap.input(14)!!
        assertEquals(0x04, rUp.code) // ABS_RY
        assertEquals(-32767, rUp.onValue)
    }

    @Test
    fun `共用轴的冲突只包含实际共用轴的对`() {
        assertEquals(listOf(2 to 6, 4 to 8, 12 to 13, 9 to 14), GamepadMap.sharedAxisPairs)
        assertTrue(GamepadMap.conflicts(2, 6))
        assertTrue(GamepadMap.conflicts(6, 2))
        assertTrue(GamepadMap.conflicts(4, 8))
        assertTrue(GamepadMap.conflicts(12, 13))
        assertTrue(GamepadMap.conflicts(9, 14))
        assertFalse(GamepadMap.conflicts(0, 1))
        assertFalse(GamepadMap.conflicts(2, 7))
        assertFalse(GamepadMap.conflicts(12, 14))
    }

    @Test
    fun `越界索引返回 null`() {
        assertNull(GamepadMap.input(-1))
        assertNull(GamepadMap.input(15))
    }
}
