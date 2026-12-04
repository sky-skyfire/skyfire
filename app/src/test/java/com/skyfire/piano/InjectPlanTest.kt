package com.skyfire.piano

import com.skyfire.piano.inject.WavePlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 注入守护进程的协议与排程：这部分没有真机也能验，
 * 而它恰好是最容易把和弦弹错的地方（字段错位 / 同一时刻抬按顺序颠倒）。
 */
class InjectPlanTest {

    @Test
    fun `解析一窗三个音`() {
        val p = WavePlan.parse("W 7 3 100 200 0 40 300 400 10 40 500 600 10 80")
        assertEquals(7, p?.id)
        assertEquals(3, p?.strokes?.size)
        val s = p!!.strokes
        assertEquals(100f, s[0].x, 0f)
        assertEquals(200f, s[0].y, 0f)
        assertEquals(0, s[0].off)
        assertEquals(40, s[0].press)
        assertEquals(500f, s[2].x, 0f)
        assertEquals(80, s[2].press)
    }

    @Test
    fun `坏行直接丢掉而不是崩`() {
        assertNull(WavePlan.parse("hi"))
        assertNull(WavePlan.parse("W x 3 1 2 0 4"))
        // 尾巴缺一段数字：只保留完整的那个音
        val p = WavePlan.parse("W 1 2 10 20 0 30 90 90")
        assertEquals(1, p?.strokes?.size)
    }

    @Test
    fun `按压时长至少 1ms`() {
        val p = WavePlan.parse("W 1 1 10 20 0 0")
        assertEquals(1, p!!.strokes[0].press)
        assertEquals(1, p.strokes[0].up)
    }

    @Test
    fun `同一时刻先抬后按`() {
        // 第一个音 0~50，第二个音 50 起：50ms 处应当先 UP 再 DOWN
        val strokes = listOf(
            WavePlan.Stroke(1f, 1f, 0, 50),
            WavePlan.Stroke(2f, 2f, 50, 50),
        )
        val plan = WavePlan.plan(strokes).filter { it.time == 50 }
        assertEquals(2, plan.size)
        assertTrue("抬在前", plan[0].up)
        assertTrue("按在后", !plan[1].up)
    }

    @Test
    fun `事件按时间升序且每个音两条`() {
        val strokes = listOf(
            WavePlan.Stroke(1f, 1f, 30, 20),
            WavePlan.Stroke(2f, 2f, 10, 40),
            WavePlan.Stroke(3f, 3f, 10, 5),
        )
        val plan = WavePlan.plan(strokes)
        assertEquals(6, plan.size)
        assertEquals(plan.map { it.time }, plan.map { it.time }.sorted())
        // 10ms 处两个按下（第三根先结束，同一时刻的抬优先）
        val at10 = plan.filter { it.time == 10 }
        assertTrue(at10.all { !it.up })
        assertEquals(2, at10.size)
    }
}
