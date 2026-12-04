package com.skyfire.piano

import com.skyfire.piano.core.sheet.PressEvent
import com.skyfire.piano.core.sheet.Stroke
import com.skyfire.piano.core.sheet.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HumanizeParamsTest {

    @Test
    fun `和弦散开把同刻和弦拆成带微偏移的事件`() {
        val input = listOf(
            PressEvent(1000, listOf(Stroke(0, 80), Stroke(1, 80), Stroke(2, 80))),
        )
        val out = Timeline.humanize(
            input,
            rnd = Random(7),
            timeMs = 0,
            pressMs = 0,
            chordSpreadMs = 4,
        )
        assertEquals(3, out.size)
        // 三个音仍应在 1000ms 附近，而不是被拆到很远
        assertTrue(out.all { it.timeMs in 996..1004 })
        assertEquals(setOf(0, 1, 2), out.mapNotNull { it.strokes.firstOrNull()?.key }.toSet())
    }

    @Test
    fun `节奏呼吸只改时间轴且不会变成负数`() {
        val input = listOf(
            PressEvent(0, listOf(Stroke(0, 40))),
            PressEvent(2600, listOf(Stroke(1, 40))),
            PressEvent(5200, listOf(Stroke(2, 40))),
        )
        val out = Timeline.humanize(
            input,
            rnd = Random(3),
            timeMs = 0,
            pressMs = 0,
            breathMs = 8,
        )
        assertEquals(3, out.size)
        assertTrue(out.all { it.timeMs >= 0 })
        assertTrue(out.zipWithNext().all { (a, b) -> a.timeMs <= b.timeMs })
    }

    @Test
    fun `长音尾巴只延长较长的音`() {
        val input = listOf(
            PressEvent(0, listOf(Stroke(0, 20), Stroke(1, 100))),
        )
        val out = Timeline.humanize(
            input,
            rnd = Random(1),
            timeMs = 0,
            pressMs = 0,
            tailMs = 10,
        )
        val strokes = out.first().strokes
        assertEquals(20, strokes.first { it.key == 0 }.pressMs)
        assertTrue(strokes.first { it.key == 1 }.pressMs >= 100)
    }
}
