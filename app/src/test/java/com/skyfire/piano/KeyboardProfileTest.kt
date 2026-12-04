package com.skyfire.piano

import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.keys.KeyboardProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardProfileTest {

    @Test
    fun `内置 15 键完整且字符映射正确`() {
        val p = KeyboardProfiles.builtin
        assertEquals(KeyRows.K15, p.keyRows)
        assertEquals(15, p.bindings.size)
        assertTrue(p.complete)
        assertEquals("Y", p.bindings[0].label)
        assertEquals(0x1C, p.bindings[0].hidUsage)

        val y = KeyboardProfiles.fromChar('Y')
        assertNotNull(y)
        assertEquals(53, y!!.androidCode)
        assertEquals(21, y.linuxCode)
        assertEquals(0x1C, y.hidUsage)

        val one = KeyboardProfiles.fromChar('1')
        assertNotNull(one)
        assertEquals(8, one!!.androidCode)
        assertEquals(2, one.linuxCode)
        assertEquals(0x1E, one.hidUsage)

        val zero = KeyboardProfiles.fromChar('0')
        assertEquals(7, zero!!.androidCode)
        assertEquals(11, zero.linuxCode)
        assertEquals(0x27, zero.hidUsage)

        val semicolon = KeyboardProfiles.fromChar(';')
        assertEquals(74, semicolon!!.androidCode)
        assertEquals(39, semicolon.linuxCode)
        assertEquals(0x33, semicolon.hidUsage)
    }

    @Test
    fun `方案序列化往返保留键码和键数`() {
        val p = KeyboardProfiles.newBlank("我的 21 键", KeyRows.K21)
        val changed = p.withBinding(0, KeyboardProfiles.fromChar('Q')!!)
        val json = KeyboardProfiles.encode(listOf(changed))
        val decoded = KeyboardProfiles.decode(json)
        assertEquals(1, decoded.size)
        assertEquals(changed.id, decoded[0].id)
        assertEquals(KeyRows.K21, decoded[0].keyRows)
        assertEquals(21, decoded[0].bindings.size)
        assertEquals("Q", decoded[0].bindings[0].label)
        assertEquals(0x14, decoded[0].bindings[0].hidUsage)
        assertFalse(decoded[0].complete) // 新建方案后面还有未设置键
    }

    @Test
    fun `挂载设备字段可保存并往返`() {
        val p = KeyboardProfiles.newBlank("设备测试", KeyRows.K15)
            .withDevice("  My  Piano  ", 0x1234, 0xABCD, 0x0002)
        assertEquals("My Piano", p.deviceName)
        assertEquals(0x1234, p.vendorId)
        assertEquals(0xABCD, p.productId)
        assertEquals(0x0002, p.deviceVersion)

        val decoded = KeyboardProfiles.decode(KeyboardProfiles.encode(listOf(p))).single()
        assertEquals("My Piano", decoded.deviceName)
        assertEquals(0x1234, decoded.vendorId)
        assertEquals(0xABCD, decoded.productId)
        assertEquals(0x0002, decoded.deviceVersion)
    }

    @Test
    fun `旧方案没有设备字段时使用默认值`() {
        val legacy = """{"profiles":[{"id":"old","name":"旧方案","rows":"K15","keys":[]}]}"""
        val p = KeyboardProfiles.decode(legacy).single()
        assertEquals("Skyfire Keyboard", p.deviceName)
        assertEquals(0x1209, p.vendorId)
        assertEquals(0x0001, p.productId)
        assertEquals(1, p.deviceVersion)
    }

    @Test
    fun `自定义键数方案保留绑定和键数`() {
        val p = KeyboardProfiles.newCustom("18 键", 18, 7)
        assertEquals(18, p.keyCount)
        assertEquals(7, p.cols)
        assertEquals(18, p.bindings.size)
        assertEquals(15, p.bindings.count { it.assigned })
        val decoded = KeyboardProfiles.decode(KeyboardProfiles.encode(listOf(p))).single()
        assertEquals(18, decoded.keyCount)
        assertEquals(7, decoded.cols)
        assertEquals(18, decoded.bindings.size)
    }

    @Test
    fun `复制方案不会复用 id 且内置不可删`() {
        val copy = KeyboardProfiles.duplicate(KeyboardProfiles.builtin, "副本")
        assertTrue(copy.id != KeyboardProfiles.builtin.id)
        assertEquals("副本", copy.name)
        assertFalse(copy.builtin)
    }
}
