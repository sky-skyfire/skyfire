package com.skyfire.piano

import com.skyfire.piano.core.json.MiniJson
import com.skyfire.piano.core.sheet.KeyMapping
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.Note
import com.skyfire.piano.core.sheet.PressEvent
import com.skyfire.piano.core.sheet.Sheet
import com.skyfire.piano.core.sheet.SheetFormatException
import com.skyfire.piano.core.sheet.SheetParser
import com.skyfire.piano.core.sheet.Stroke
import com.skyfire.piano.core.sheet.SustainMode
import com.skyfire.piano.core.sheet.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreLogicTest {

    // ---------- MiniJson ----------

    @Test
    fun `解析嵌套对象与数组`() {
        val v = MiniJson.parse("""{"a":[1,2,{"b":"x"}],"c":true,"d":null}""") as Map<*, *>
        assertEquals(3, v.size)
        val a = v["a"] as List<*>
        assertEquals(3, a.size)
        assertEquals(1.0, a[0])
        assertEquals("x", (a[2] as Map<*, *>)["b"])
        assertEquals(true, v["c"])
        assertEquals(null, v["d"])
    }

    @Test
    fun `解析转义与 unicode`() {
        val s = MiniJson.parse(""""a\"b\\c\n\t\u4e2d"""") as String
        assertEquals("a\"b\\c\n\t中", s)
    }

    @Test(expected = MiniJson.JsonException::class)
    fun `非法 JSON 抛异常`() {
        MiniJson.parse("""{"a":}""")
    }

    @Test
    fun `中文与 BOM 不影响解析`() {
        val v = MiniJson.parseObject("\uFEFF{\"名称\":\"晴天\"}")
        assertEquals("晴天", v["名称"])
    }

    // ---------- SheetParser ----------

    private fun sheetJson(vararg pairs: Pair<Long, String>, bpm: String = "120"): String =
        """[{"bpm":$bpm,"songNotes":[${pairs.joinToString(",") { """{"time":${it.first},"key":"${it.second}"}""" }}]}]"""

    @Test
    fun `扁平索引谱面`() {
        val sheet = SheetParser.parse(sheetJson(0L to "1Key0", 500L to "1Key14"), KeyRows.K15)
        assertEquals(2, sheet.noteCount)
        assertEquals(0, sheet.notes[0].key)
        assertEquals(14, sheet.notes[1].key)
        assertEquals(KeyMapping.FLAT, sheet.mapping)
        assertEquals(500L, sheet.durationMs)
        assertEquals(0, sheet.dropped)
    }

    @Test
    fun `行列谱面按行优先展开`() {
        val sheet = SheetParser.parse(
            sheetJson(0L to "1Key0", 100L to "2Key1", 200L to "3Key4", bpm = "\"90\""),
            KeyRows.K15,
        )
        assertEquals(KeyMapping.ROW_MAJOR, sheet.mapping)
        assertEquals(listOf(0, 6, 14), sheet.notes.map { it.key })
        assertEquals(90.0, sheet.bpm, 0.0001)
    }

    @Test
    fun `21 键谱面的两列数字`() {
        val sheet = SheetParser.parse(
            sheetJson(0L to "1Key0", 10L to "3Key6", 20L to "2Key10"),
            KeyRows.K21,
        )
        // 2Key10 → row-major = 1*7+10 = 17（按时间排序后 17 排在 20 之后）
        assertEquals(listOf(0, 20, 17), sheet.notes.map { it.key })
        assertEquals(20, sheet.maxIndex)
    }

    @Test
    fun `超出键位的音被丢弃并计数`() {
        val sheet = SheetParser.parse(
            sheetJson(0L to "1Key0", 10L to "1Key20"),
            KeyRows.K15,
        )
        assertEquals(1, sheet.noteCount)
        assertEquals(1, sheet.dropped)
    }

    @Test
    fun `key 也接受纯数字与 KeyN`() {
        val sheet = SheetParser.parse(sheetJson(0L to "7", 10L to "Key3"), KeyRows.K15)
        assertEquals(listOf(7, 3), sheet.notes.map { it.key })
    }

    @Test
    fun `顶层是对象也能解析`() {
        val sheet = SheetParser.parse(
            """{"bpm":100,"songNotes":[{"time":0,"key":"1Key0"}]}""",
            KeyRows.K15,
            title = "x",
        )
        assertEquals(100.0, sheet.bpm, 0.001)
        assertEquals("x", sheet.title)
    }

    @Test(expected = SheetFormatException::class)
    fun `缺少 songNotes 抛格式错误`() {
        SheetParser.parse("""[{"bpm":120}]""", KeyRows.K15)
    }

    @Test(expected = SheetFormatException::class)
    fun `空文件抛格式错误`() {
        SheetParser.parse("   ", KeyRows.K15)
    }

    @Test
    fun `bpm 非法时退回 120`() {
        val sheet = SheetParser.parse(sheetJson(0L to "1Key0", bpm = "\"abc\""), KeyRows.K15)
        assertEquals(120.0, sheet.bpm, 0.001)
    }

    // ---------- Timeline ----------

    private fun demoSheet(): Sheet = Sheet(
        title = "demo",
        bpm = 60.0,
        notes = listOf(Note(0, 0), Note(0, 1), Note(1000, 2), Note(3000, 3)),
        mapping = KeyMapping.FLAT,
        layout = KeyRows.K15,
        dropped = 0,
        maxIndex = 3,
    )

    @Test
    fun `延音算法区分弦首 和弦短音 主旋律`() {
        val d = Timeline.pressDurations(demoSheet(), SustainMode.VIOLIN, floorMs = 0)
        // 0: 和弦首音 0.75 拍 = 750；1: 和弦内短音 = 1；2/3: 主旋律 1.8 拍 = 1800
        assertEquals(750, d[0])
        assertEquals(1, d[1])
        assertEquals(1800, d[2])
        assertEquals(1800, d[3])
    }

    @Test
    fun `最短按压下限会抬升极短音`() {
        val d = Timeline.pressDurations(demoSheet(), SustainMode.OFF, floorMs = 12)
        assertTrue(d.all { it >= 12 })
    }

    @Test
    fun `同一时刻的音合并成一个事件`() {
        val events = Timeline.buildEvents(demoSheet(), SustainMode.OFF, speed = 1f, floorMs = 12)
        assertEquals(3, events.size)
        assertEquals(2, events[0].strokes.size)
        assertEquals(1000L, events[1].timeMs)
    }

    @Test
    fun `按压时长不会越过下一个事件`() {
        val events = Timeline.buildEvents(demoSheet(), SustainMode.VIOLIN, speed = 1f, floorMs = 12)
        for (i in 0 until events.lastIndex) {
            val gap = (events[i + 1].timeMs - events[i].timeMs).toInt()
            assertTrue("第 $i 个事件按得比间隔还长", events[i].strokes.all { it.pressMs < gap })
        }
    }

    @Test
    fun `速度加倍时时间轴同步减半`() {
        val events = Timeline.buildEvents(demoSheet(), SustainMode.OFF, speed = 2f, floorMs = 12)
        assertEquals(0L, events[0].timeMs)
        assertEquals(500L, events[1].timeMs)
        assertEquals(1500L, events.last().timeMs)
        assertEquals(1500L, Timeline.totalMs(demoSheet(), 2f))
    }

    @Test
    fun `一次手势不超过 20 条 stroke`() {
        val events = (0 until 3).map { i ->
            PressEvent(i * 100L, (0 until 10).map { Stroke(it, 20) })
        }
        val windows = Timeline.pack(events)
        assertEquals(2, windows.size)
        assertTrue(windows.all { it.strokes.size <= 20 })
        // 第二个窗口的第一条 stroke 偏移必须从 0 开始（新窗口重新计时）
        assertEquals(0L, windows[1].strokes.first().offsetMs)
    }

    @Test
    fun `窗口跨度不超过 900ms`() {
        val events = (0 until 20).map { i -> PressEvent(i * 100L, listOf(Stroke(0, 30))) }
        val windows = Timeline.pack(events)
        assertTrue(windows.all { it.spanMs <= Timeline.MAX_SPAN_MS })
        assertTrue(windows.size >= 2)
    }

    @Test
    fun `空谱面返回空时间轴`() {
        val empty = demoSheet().copy(notes = emptyList())
        assertTrue(Timeline.buildEvents(empty, SustainMode.OFF).isEmpty())
        assertEquals(0L, Timeline.totalMs(empty))
    }

    @Test
    fun `总时长要算上最后一个音的延音`() {
        // bpm=60 → 一拍 1000ms，VIOLIN 主音 1.8 拍；只取 timeMs 会让进度条提前到顶
        assertEquals(3000L, Timeline.totalMs(demoSheet(), 1f, SustainMode.OFF))
        assertEquals(4800L, Timeline.totalMs(demoSheet(), 1f, SustainMode.VIOLIN))
        // 显式 dur 优先于延音档位
        val explicit = demoSheet().copy(
            notes = listOf(Note(0, 0), Note(3000, 3, durationMs = 500)),
        )
        assertEquals(3500L, Timeline.totalMs(explicit, 1f, SustainMode.VIOLIN))
    }

    @Test
    fun `总时长不依赖音符顺序`() {
        // 云端/编辑器出来的谱面可能没排序：last() 会取到中间的音，进度条表现为「突然到末尾」
        val shuffled = demoSheet().copy(
            notes = listOf(Note(3000, 3), Note(0, 0), Note(1000, 2)),
        )
        assertEquals(3000L, Timeline.totalMs(shuffled, 1f, SustainMode.OFF))
    }

    @Test
    fun `解析出的真实谱面能编译成窗口`() {
        // 两小节 16 分音符，和弦 + 单音混合
        val notes = (0 until 32).map { Note(it * 125L, it % 15) }
        val sheet = demoSheet().copy(bpm = 120.0, notes = notes)
        val windows = Timeline.pack(Timeline.buildEvents(sheet, SustainMode.GUITAR, 1.2f, 10))
        assertNotNull(windows)
        assertFalse(windows.isEmpty())
        assertTrue(windows.all { w -> w.strokes.size <= 20 && w.spanMs <= 900 })
        // 所有音符都要落进某个窗口
        val total = windows.sumOf { it.strokes.size }
        assertEquals(notes.size, total)
    }
}
