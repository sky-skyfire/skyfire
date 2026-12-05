package com.skyfire.piano

import com.skyfire.piano.core.sheet.PressEvent
import com.skyfire.piano.core.sheet.Stroke
import com.skyfire.piano.core.sheet.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 拟人化抖动：能抖，但不能把和弦抖散、不能抖出「按 0ms」、不能把时间轴抖乱。
 */
class HumanizeTest {

    private fun ev(t: Long, vararg keys: Int) =
        PressEvent(t, keys.map { Stroke(it, 60) })

    @Test
    fun `同一时刻的和弦仍然同时按下`() {
        val src = listOf(ev(0, 1), ev(200, 2, 3, 4), ev(400, 5))
        val out = Timeline.humanize(src, Random(7))
        // 三个音的 timeMs 必须还是一样的，否则会被拆成三次手势
        val chord = out.filter { it.strokes.size == 3 }
        assertEquals(1, chord.size)
        assertEquals(3, chord.first().strokes.size)
    }

    @Test
    fun `时间轴保持升序且不为负`() {
        val src = (0 until 40).map { ev(it * 30L, it) }
        val out = Timeline.humanize(src, Random(11))
        assertEquals(src.size, out.size)
        assertTrue(out.zipWithNext().all { (a, b) -> a.timeMs <= b.timeMs })
        assertTrue(out.all { it.timeMs >= 0 })
    }

    @Test
    fun `抖动幅度控制在正负六毫秒`() {
        val src = (0 until 60).map { ev(it * 50L, it) }
        val out = Timeline.humanize(src, Random(3))
        val srcByKey = src.associateBy { it.strokes.first().key }
        for (e in out) {
            val key = e.strokes.first().key
            val base = srcByKey.getValue(key).timeMs
            assertTrue("key=$key 偏了 ${e.timeMs - base}ms", kotlin.math.abs(e.timeMs - base) <= 6)
        }
    }

    @Test
    fun `按压时长有变化但不会归零`() {
        val src = (0 until 30).map { ev(it * 50L, it) }
        val out = Timeline.humanize(src, Random(5))
        val presses = out.flatMap { e -> e.strokes.map { it.pressMs } }
        assertTrue("应该有长有短", presses.toSet().size > 1)
        assertTrue("不能按 0ms", presses.all { it >= 12 })
    }

    @Test
    fun `参数为 0 时原样返回`() {
        val src = (0 until 10).map { ev(it * 50L, it) }
        val out = Timeline.humanize(src, Random(9), timeMs = 0, pressMs = 0)
        assertEquals(src.map { it.timeMs }, out.map { it.timeMs })
        assertEquals(src.flatMap { e -> e.strokes.map { it.pressMs } }, out.flatMap { e -> e.strokes.map { it.pressMs } })
    }

    @Test
    fun `参数越大抖得越开`() {
        val src = (0 until 40).map { ev(it * 100L, it) }
        fun spread(ms: Int): Int {
            val base = src.map { it.timeMs }
            val out = Timeline.humanize(src, Random(4), timeMs = ms, pressMs = 0).map { it.timeMs }
            return out.zip(base).maxOf { (a, b) -> kotlin.math.abs(a - b) }.toInt()
        }
        assertTrue(spread(10) > spread(3))
    }

    @Test
    fun `密集音符的抖动不会越过相邻事件`() {
        // 8ms 一个音，±6ms 的原始抖动足以让两个音交换顺序；现在按间隔的一半封顶。
        val src = (0 until 40).map { ev(it * 8L, it) }
        val out = Timeline.humanize(src, Random(13), timeMs = 6, pressMs = 0)
        assertEquals(src.size, out.size)
        for ((a, b) in src.zip(out)) {
            assertTrue("base=${a.timeMs} out=${b.timeMs}", kotlin.math.abs(b.timeMs - a.timeMs) <= 4)
        }
        assertTrue(out.zipWithNext().all { (a, b) -> a.timeMs <= b.timeMs })
    }

    @Test
    fun `抖动是随机的 不是每次同一个偏移`() {
        val src = (0 until 20).map { ev(it * 100L, it) }
        val a = Timeline.humanize(src, Random(1)).map { it.timeMs }
        val b = Timeline.humanize(src, Random(2)).map { it.timeMs }
        assertTrue(a != b)
    }
}
