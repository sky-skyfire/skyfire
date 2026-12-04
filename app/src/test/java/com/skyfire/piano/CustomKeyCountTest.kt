package com.skyfire.piano

import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.SheetParser
import org.junit.Assert.assertEquals
import org.junit.Test

class CustomKeyCountTest {

    @Test
    fun `自定义键数可以解析超出 15 键的扁平索引`() {
        val json = """[{"bpm":120,"songNotes":[
            {"time":0,"key":"1Key0"},
            {"time":10,"key":"1Key17"}
        ]}]"""
        val sheet = SheetParser.parse(json, KeyRows.K15, keyCount = 18, cols = 7)
        assertEquals(18, sheet.keyCount)
        assertEquals(2, sheet.noteCount)
        assertEquals(17, sheet.maxIndex)
        assertEquals(2, SheetParser.meta(json, KeyRows.K15, keyCount = 18, cols = 7).noteCount)
    }

    @Test
    fun `自定义列数影响行列式映射`() {
        val json = """[{"bpm":120,"songNotes":[
            {"time":0,"key":"2Key3"}
        ]}]"""
        val sheet = SheetParser.parse(json, KeyRows.K15, keyCount = 18, cols = 7)
        assertEquals(1, sheet.noteCount)
        assertEquals(10, sheet.notes.single().key) // (2-1)*7 + 3
        assertEquals(10, sheet.maxIndex)
    }

    @Test
    fun `自定义键数小于默认预设时丢弃越界音`() {
        val json = """[{"bpm":120,"songNotes":[
            {"time":0,"key":"1Key4"},
            {"time":10,"key":"1Key5"}
        ]}]"""
        val sheet = SheetParser.parse(json, KeyRows.K15, keyCount = 5, cols = 5)
        assertEquals(5, sheet.keyCount)
        assertEquals(1, sheet.noteCount)
        assertEquals(1, sheet.dropped)
    }
}
