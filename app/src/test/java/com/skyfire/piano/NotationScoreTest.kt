package com.skyfire.piano

import com.skyfire.piano.core.sheet.Note
import com.skyfire.piano.core.sheet.VoiceRole
import com.skyfire.piano.ui.SCORE_BEATS_PER_SYSTEM
import com.skyfire.piano.ui.numberedHasLower
import com.skyfire.piano.ui.numberedLane
import com.skyfire.piano.ui.numberedXOffsets
import com.skyfire.piano.ui.scoreBeatMs
import com.skyfire.piano.ui.scoreKeyStep
import com.skyfire.piano.ui.scoreNumber
import com.skyfire.piano.ui.scoreOctave
import com.skyfire.piano.ui.scoreSystemCount
import com.skyfire.piano.ui.scoreSystemIndex
import com.skyfire.piano.ui.scoreSystemMs
import com.skyfire.piano.ui.scoreSystems
import com.skyfire.piano.ui.staffLane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotationScoreTest {

    @Test
    fun `four beats per system at current bpm`() {
        assertEquals(500f, scoreBeatMs(120f), 0.01f)
        assertEquals(2_000L, scoreSystemMs(120f))
        assertEquals(4, SCORE_BEATS_PER_SYSTEM)
    }

    @Test
    fun `systems bucket notes and include the last beat`() {
        val notes = listOf(
            Note(0L, 0),
            Note(4_000L, 7),
            Note(7_999L, 14),
        )
        val systems = scoreSystems(notes, 120f)
        assertEquals(4, systems.size)
        assertEquals(1, systems[0].notes.size)
        assertEquals(1, systems[2].notes.size)
        assertEquals(1, systems[3].notes.size)
        assertEquals(4, scoreSystemCount(notes, 120f))
    }

    @Test
    fun `current system is clamped to available systems`() {
        assertEquals(0, scoreSystemIndex(0L, 120f, 4))
        assertEquals(2, scoreSystemIndex(4_000L, 120f, 4))
        assertEquals(3, scoreSystemIndex(99_999L, 120f, 4))
    }

    @Test
    fun `key index maps to diatonic degree and octave`() {
        assertEquals(0, scoreKeyStep(0))
        assertEquals(1, scoreNumber(0))
        assertEquals(7, scoreNumber(6))
        assertEquals(1, scoreNumber(7))
        assertEquals(4, scoreOctave(0))
        assertEquals(5, scoreOctave(7))
        assertEquals(6, scoreOctave(14))
    }

    @Test
    fun `numbered chords are spread horizontally instead of stacked`() {
        val offsets = numberedXOffsets(2, 200f, 14f, 28f)
        assertEquals(2, offsets.size)
        assertTrue(offsets[1] - offsets[0] >= 14f)
        assertEquals(0f, numberedXOffsets(1, 200f, 14f, 28f).single(), 0.01f)

        val five = numberedXOffsets(5, 225f, 13f, 30f)
        assertEquals(5, five.size)
        assertTrue(five.zipWithNext().all { (a, b) -> b - a >= 13f })
    }

    @Test
    fun `accompaniment gets its own numbered lane`() {
        val melody = Note(0L, 7, VoiceRole.MELODY)
        val bass = Note(0L, 3, VoiceRole.ACCOMPANIMENT)
        assertEquals(0, numberedLane(melody))
        assertEquals(1, numberedLane(bass))
        assertTrue(numberedHasLower(listOf(melody, bass)))
        assertEquals(false, numberedHasLower(listOf(melody)))
    }

    @Test
    fun `staff splits low notes to bass and honors accompaniment`() {
        assertEquals(1, staffLane(Note(0L, 3, VoiceRole.MELODY)))
        assertEquals(0, staffLane(Note(0L, 10, VoiceRole.MELODY)))
        assertEquals(1, staffLane(Note(0L, 10, VoiceRole.ACCOMPANIMENT)))
    }
}
