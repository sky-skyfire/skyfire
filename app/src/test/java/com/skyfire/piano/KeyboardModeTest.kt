package com.skyfire.piano

import com.skyfire.piano.core.keys.KeyboardMap
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.plan.KeyPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardModeTest {

    @Test
    fun `15 键映射按行优先且编码不重复`() {
        assertEquals(15, KeyboardMap.keys15.size)
        assertEquals("Y", KeyboardMap.key(0)?.label)
        assertEquals("P", KeyboardMap.key(4)?.label)
        assertEquals("H", KeyboardMap.key(5)?.label)
        assertEquals(";", KeyboardMap.key(9)?.label)
        assertEquals("N", KeyboardMap.key(10)?.label)
        assertEquals("/", KeyboardMap.key(14)?.label)
        assertEquals(15, KeyboardMap.keys15.map { it.linuxCode }.toSet().size)
        assertEquals(15, KeyboardMap.keys15.map { it.androidCode }.toSet().size)
        assertEquals(15, KeyboardMap.keys15.map { it.hidUsage }.toSet().size)
        assertEquals(0x1C, KeyboardMap.key(0)?.hidUsage)
        assertEquals(0x38, KeyboardMap.key(14)?.hidUsage)
        assertEquals(0, KeyboardMap.indexForLinux(21))
        assertEquals(-1, KeyboardMap.indexForLinux(999))
        assertNull(KeyboardMap.key(15))
    }

    @Test
    fun `只有 15 键谱面支持键盘模式`() {
        assertTrue(KeyboardMap.supports(KeyRows.K15))
        assertFalse(KeyboardMap.supports(KeyRows.K14))
        assertFalse(KeyboardMap.supports(KeyRows.K21))
    }

    @Test
    fun `键盘协议解析字段并按时间排先抬后按`() {
        val parsed = KeyPlan.parse("K 7 2 21 0 100 22 50 40")
        assertEquals(7, parsed?.id)
        assertEquals(2, parsed?.strokes?.size)
        assertEquals(21, parsed?.strokes?.get(0)?.code)
        assertEquals(100, parsed?.strokes?.get(0)?.up)

        val plan = KeyPlan.plan(
            listOf(
                KeyPlan.Stroke(21, 0, 50),
                KeyPlan.Stroke(22, 50, 50),
            ),
        )
        assertEquals(listOf(0, 50, 50, 100), plan.map { it.time })
        assertFalse(plan[0].up)
        // 50ms 这一组：21 抬起应排在 22 按下之前
        assertTrue(plan[1].up)
        assertFalse(plan[2].up)
        assertEquals(21, plan[1].code)
        assertEquals(22, plan[2].code)
    }

    @Test
    fun `坏行返回 null 而不是崩溃`() {
        assertNull(KeyPlan.parse("W 1 1 100 100 0 80"))
        assertNull(KeyPlan.parse("K nope 1 21 0 80"))
        assertNull(KeyPlan.parse("K 1 1"))
    }
}
