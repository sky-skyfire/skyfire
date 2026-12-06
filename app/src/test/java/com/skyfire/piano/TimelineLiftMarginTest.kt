package com.skyfire.piano

import com.skyfire.piano.core.sheet.KeyMapping
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.Note
import com.skyfire.piano.core.sheet.Sheet
import com.skyfire.piano.core.sheet.SustainMode
import com.skyfire.piano.core.sheet.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineLiftMarginTest {

    private fun sheet(notes: List<Note>) = Sheet(
        title = "t",
        bpm = 120.0,
        notes = notes,
        mapping = KeyMapping.FLAT,
        layout = KeyRows.K15,
        dropped = 0,
        maxIndex = notes.maxOfOrNull { it.key } ?: 0,
    )

    @Test
    fun `same key keeps lift margin instead of gap minus one`() {
        val s = sheet(
            listOf(
                Note(0, 0, durationMs = 900),
                Note(30, 0, durationMs = 100),
            ),
        )
        val d = Timeline.pressDurations(s, SustainMode.OFF, floorMs = 0)
        assertEquals(30 - Timeline.LIFT_MARGIN_MS, d[0])
    }

    @Test
    fun `floor cannot push press past the same key gap`() {
        val s = sheet(
            listOf(
                Note(0, 0, durationMs = 900),
                Note(30, 0, durationMs = 100),
            ),
        )
        val d = Timeline.pressDurations(s, SustainMode.OFF, floorMs = 40)
        assertEquals(30 - Timeline.LIFT_MARGIN_MS, d[0])
    }

    @Test
    fun `overlap keeps long note across another key`() {
        val s = sheet(
            listOf(
                Note(0, 0, durationMs = 900),
                Note(100, 1, durationMs = 100),
            ),
        )
        val withOverlap = Timeline.buildEvents(s, SustainMode.OFF, allowOverlap = true)
        val noOverlap = Timeline.buildEvents(s, SustainMode.OFF, allowOverlap = false)
        assertEquals(900, withOverlap.first().strokes.first().pressMs)
        assertEquals(99, noOverlap.first().strokes.first().pressMs)
    }

    @Test
    fun `explicit duration is used before sustain formula`() {
        val s = sheet(listOf(Note(0, 0, durationMs = 700)))
        val d = Timeline.pressDurations(s, SustainMode.VIOLIN, floorMs = 0)
        assertEquals(700, d[0])
        assertTrue(d[0] <= Timeline.MAX_PRESS_MS)
    }
}
