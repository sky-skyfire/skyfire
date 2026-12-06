package com.skyfire.piano

import com.skyfire.piano.core.sheet.Note
import com.skyfire.piano.core.sheet.VoiceRole
import com.skyfire.piano.core.sheet.VoiceSplit
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceSplitTest {

    @Test
    fun `single note is melody`() {
        val out = VoiceSplit.ensure(listOf(Note(0, 4, -1)))
        assertEquals(VoiceRole.MELODY, out[0].role)
    }

    @Test
    fun `lowest is accompaniment highest is melody middle is harmony`() {
        val out = VoiceSplit.ensure(
            listOf(
                Note(0, 7, -1),
                Note(0, 12, -1),
                Note(0, 3, -1),
            ),
        )
        // 按 key 排序：3=伴奏，7=和声，12=主旋律
        assertEquals(VoiceRole.ACCOMPANIMENT, out.first { it.key == 3 }.role)
        assertEquals(VoiceRole.HARMONY, out.first { it.key == 7 }.role)
        assertEquals(VoiceRole.MELODY, out.first { it.key == 12 }.role)
    }

    @Test
    fun `explicit roles are not overwritten`() {
        val out = VoiceSplit.ensure(
            listOf(Note(0, 0, VoiceRole.MELODY), Note(0, 14, VoiceRole.ACCOMPANIMENT)),
        )
        assertEquals(VoiceRole.MELODY, out.first { it.key == 0 }.role)
        assertEquals(VoiceRole.ACCOMPANIMENT, out.first { it.key == 14 }.role)
    }
}
