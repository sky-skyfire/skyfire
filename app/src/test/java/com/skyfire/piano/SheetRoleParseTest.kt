package com.skyfire.piano

import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.SheetParser
import com.skyfire.piano.core.sheet.VoiceRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetRoleParseTest {

    private fun parse(json: String) = SheetParser.parse(json, KeyRows.K15)

    @Test
    fun `reads explicit voice and duration`() {
        val sheet = parse(
            """[{"bpm":120,"songNotes":[
                {"time":0,"key":"1Key0","voice":0,"dur":500},
                {"time":0,"key":"1Key7","voice":1},
                {"time":0,"key":"1Key4","voice":2}
            ]}]""",
        )
        assertEquals(3, sheet.noteCount)
        assertEquals(VoiceRole.ACCOMPANIMENT, sheet.notes.first { it.key == 0 }.role)
        assertEquals(VoiceRole.MELODY, sheet.notes.first { it.key == 7 }.role)
        assertEquals(VoiceRole.HARMONY, sheet.notes.first { it.key == 4 }.role)
        assertEquals(500, sheet.notes.first { it.key == 0 }.durationMs)
        assertEquals(0, sheet.notes.first { it.key == 7 }.durationMs)
    }

    @Test
    fun `infers three roles when none is written`() {
        val sheet = parse(
            """[{"bpm":120,"songNotes":[
                {"time":0,"key":"1Key12"},
                {"time":0,"key":"1Key3"},
                {"time":0,"key":"1Key7"}
            ]}]""",
        )
        assertEquals(VoiceRole.ACCOMPANIMENT, sheet.notes.first { it.key == 3 }.role)
        assertEquals(VoiceRole.HARMONY, sheet.notes.first { it.key == 7 }.role)
        assertEquals(VoiceRole.MELODY, sheet.notes.first { it.key == 12 }.role)
    }

    @Test
    fun `duration extends sheet end`() {
        val sheet = parse(
            """[{"bpm":120,"songNotes":[
                {"time":100,"key":"1Key0","dur":900}
            ]}]""",
        )
        assertEquals(1000L, sheet.durationMs)
    }

    @Test
    fun `role and duration survive round trip through parser fields`() {
        val sheet = parse(
            """[{"bpm":120,"songNotes":[
                {"time":0,"key":"1Key2","voice":2,"dur":320}
            ]}]""",
        )
        val n = sheet.notes.single()
        assertEquals(VoiceRole.HARMONY, n.role)
        assertEquals(320, n.durationMs)
        assertTrue(n.key in 0..14)
    }
}
