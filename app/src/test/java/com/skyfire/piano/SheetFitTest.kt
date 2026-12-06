package com.skyfire.piano

import com.skyfire.piano.core.sheet.KeyMapping
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.Note
import com.skyfire.piano.core.sheet.Sheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SheetFitTest {

    private fun sheet(keys: Int): Sheet = Sheet(
        title = "fit",
        bpm = 120.0,
        notes = (0 until keys).map { Note(it * 100L, it) },
        mapping = KeyMapping.FLAT,
        layout = KeyRows.K15,
        dropped = 0,
        maxIndex = keys - 1,
        keyCount = keys,
        cols = keys,
    )

    @Test
    fun `谱面需要更多键时只提示不拒绝`() {
        val fitted = sheet(21).fitToKeys(15, 5)
        assertEquals(15, fitted.notes.size)
        assertEquals(15, fitted.keyCount)
        assertEquals(6, fitted.dropped)
        assertNotNull(fitted.warning)
    }

    @Test
    fun `谱面装得下时不提示`() {
        val fitted = sheet(15).fitToKeys(15, 5)
        assertEquals(15, fitted.notes.size)
        assertNull(fitted.warning)
    }

    @Test
    fun `超范围音符可以折八度而不是直接丢掉`() {
        val fitted = sheet(21).fitToKeys(
            15, 5, com.skyfire.piano.core.sheet.OutOfRangeMode.FOLD,
        )
        assertEquals(21, fitted.notes.size)
        assertEquals(6, fitted.folded)
        assertEquals(8, fitted.notes.first { it.key >= 8 && it.timeMs == 1500L }.key)
        assertEquals(13, fitted.notes.last().key)
        assertEquals(0, fitted.dropped)
    }

    @Test
    fun `跳过模式保持原行为`() {
        val fitted = sheet(21).fitToKeys(
            15, 5, com.skyfire.piano.core.sheet.OutOfRangeMode.SKIP,
        )
        assertEquals(15, fitted.notes.size)
        assertEquals(6, fitted.dropped)
        assertEquals(0, fitted.folded)
    }
}
