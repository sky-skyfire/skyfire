package com.skyfire.piano

import com.skyfire.piano.core.sheet.PressEvent
import com.skyfire.piano.core.sheet.Stroke
import com.skyfire.piano.core.sheet.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放链路里的“吞音符”回归测试。
 *
 * 触摸注入系统一次只允许 20 条 stroke；键盘模式走 uinput/UHID，不受这个限制，
 * 所以 21 键以上的键盘和弦必须完整送到 [Timeline.pack] 的窗口里。
 */
class PlaybackNoteLossTest {

    @Test
    fun `键盘模式 21 键和弦不会被 20 指上限截断`() {
        val chord = (0 until 21).map { Stroke(it, 30) }
        val windows = Timeline.pack(
            listOf(PressEvent(0L, chord)),
            maxStrokes = Timeline.MAX_KEYBOARD_STROKES,
        )
        assertEquals(1, windows.size)
        assertEquals(21, windows.single().strokes.size)
    }

    @Test
    fun `触摸模式仍只发前 20 指并保留系统限制`() {
        val chord = (0 until 21).map { Stroke(it, 30) }
        val windows = Timeline.pack(listOf(PressEvent(0L, chord)))
        assertEquals(1, windows.size)
        assertEquals(Timeline.MAX_STROKES, windows.single().strokes.size)
    }

    @Test
    fun `拟人化尾音不会把上一次按下拖过下一次按下`() {
        val events = listOf(
            PressEvent(0L, listOf(Stroke(0, 100))),
            PressEvent(50L, listOf(Stroke(1, 30))),
        )
        val human = Timeline.humanize(
            events,
            rnd = kotlin.random.Random(7),
            timeMs = 0,
            pressMs = 0,
            tailMs = 200,
        )
        val clamped = Timeline.clampToNext(human)
        val first = clamped.first().strokes.first()
        assertTrue("上一次按下的 press=${first.pressMs} 盖住了下一个音", first.pressMs < 50)
    }

}
