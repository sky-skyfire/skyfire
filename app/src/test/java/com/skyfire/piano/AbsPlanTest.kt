package com.skyfire.piano

import com.skyfire.piano.core.plan.AbsPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbsPlanTest {

    @Test
    fun `touch line round trips`() {
        val strokes = listOf(
            AbsPlan.Stroke(3, 120.4f, 240.6f, 1_000L, 1_200L),
            AbsPlan.Stroke(4, 300f, 400f, 1_100L, 1_150L),
        )
        val line = AbsPlan.encodeTouch(7, strokes)
        val parsed = AbsPlan.parse(line)
        assertNotNull(parsed)
        assertTrue(parsed!!.touch)
        assertEquals(7, parsed.id)
        assertEquals(2, parsed.strokes.size)
        assertEquals(3, parsed.strokes[0].key)
        assertEquals(120f, parsed.strokes[0].x, 0.01f)
        assertEquals(1_200L, parsed.strokes[0].upUs)
    }

    @Test
    fun `key line round trips`() {
        val strokes = listOf(AbsPlan.Stroke(5, 0f, 0f, 2_000L, 2_050L))
        val parsed = AbsPlan.parse(AbsPlan.encodeKeys(9, strokes))
        assertNotNull(parsed)
        assertFalse(parsed!!.touch)
        assertEquals(5, parsed.strokes.single().key)
        assertEquals(2_050L, parsed.strokes.single().upUs)
    }

    @Test
    fun `events release before press at the same time`() {
        val parsed = AbsPlan.Parsed(
            1,
            true,
            listOf(
                AbsPlan.Stroke(1, 0f, 0f, 100L, 200L),
                AbsPlan.Stroke(2, 0f, 0f, 200L, 300L),
            ),
        )
        val events = AbsPlan.events(parsed)
        val at200 = events.filter { it.timeUs == 200L }
        assertEquals(2, at200.size)
        assertTrue(at200.first().up)
    }

    @Test
    fun `bad line is rejected`() {
        assertEquals(null, AbsPlan.parse("A 1 2 0 0 0 10"))
        assertEquals(null, AbsPlan.parse("Z 1 1 0 0 0 10 20"))
    }
}
