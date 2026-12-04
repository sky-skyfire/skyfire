package com.skyfire.piano

import com.skysheet.convertBytes
import com.skysheet.convertToTxt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * sky-sheet-kit 集成后的回归测试：保证「Sky Studio 读不了的谱」还能被转成标准 txt。
 * 这些用例走纯 JVM，不需要 Android 环境。
 */
class SheetImportTest {

    @Test
    fun `方格谱转成标准 sky studio txt`() {
        val src = "A1A2 B1 C2 A1 B2 . A1 A2".toByteArray()
        val res = convertBytes(src, "方格.txt")
        assertEquals("grid", res.sourceFormat)
        assertEquals(1, res.songs.size)
        val song = res.songs[0]
        assertTrue("要有音符", song.notes.isNotEmpty())
        assertEquals(240, song.bpm)

        // 默认导出是 UTF-16LE+BOM，这里要比对文本所以显式要无 BOM 的 UTF-8
        val txt = String(convertToTxt(src, "方格.txt", "utf-8-raw"), Charsets.UTF_8)
        assertTrue(txt.startsWith("[{\"name\":"))
        assertTrue(txt.contains("\"songNotes\":[{\"time\":0"))
        assertTrue(txt.contains("1Key0"))
    }

    @Test
    fun `abc 文本谱保留 bpm 与作者`() {
        val src = """
            <DontCopyThisLine> 120 0 16 曲作者 扒谱人
            A1 . . B2 . A1
            . C3 . . A2 .
        """.trimIndent().toByteArray()
        val res = convertBytes(src, "abc.txt")
        assertEquals("abc", res.sourceFormat)
        val song = res.songs.single()
        assertEquals(120, song.bpm)
        assertEquals(5, song.notes.size)
        assertEquals("曲作者", song.author)
    }

    @Test
    fun `乐谱转js模板 list 数组也能解析`() {
        // 没有 press() 字面量，音符全在 list 里：[[琴键], 按压ms, 整步ms]
        val src = """
            //以下为乐谱转js专有模板
            let t0 = 100,//默认间隔-
                t1 = 50,//较短间隔~
                t2 = 200,//较长间隔
                pT = 35;//默认按压时间
            list = [
            [[1],pT,t0],
            [[2,3],pT,t1],
            [[4],pT,t2]
            ];
            function pre(item) {
                let keys = item[0], items = [];
                gestures.apply(null, items);
                sleep(item[2] / 1);
            };
        """.trimIndent().toByteArray()

        val res = convertBytes(src, "模板.js")
        assertEquals("autojs", res.sourceFormat)
        val song = res.songs.single()
        assertEquals(4, song.notes.size)
        assertEquals(listOf(0, 1, 2, 3), song.notes.map { it.index }.sorted())
        // t0=100、t1=50、t2=200：0 / 100 / 100 / 300，量化后时间轴应严格递增不减
        assertTrue(song.notes.map { it.time }.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test
    fun `认不出来的格式给出明确报错`() {
        val err = runCatching { convertBytes("hello world".toByteArray(), "x.txt") }.exceptionOrNull()
        assertTrue("应当抛异常", err != null)
        assertTrue(err!!.message!!.contains("无法识别"))
    }

    @Test
    fun `参数化间隔函数按时长推进时间轴`() {
        // t(p){sleep(p)} 被 t(480) 调用：间隔来自实参，不是函数体里的字面量
        val src = """
            function a1() { press(0, 0, 30); }
            function b1() { press(1, 0, 30); }
            function t(p) { sleep(p); }
            a1(); t(480); b1(); t(240); a1();
        """.trimIndent().toByteArray()

        // 走 AutoJs.parse 拿原始时间轴：convertBytes 之后还会按 BPM 整格化，差值会被微调
        val song = com.skysheet.AutoJs.parse(String(src, Charsets.UTF_8), "间隔.js").single()
        assertEquals(3, song.notes.size)
        val times = song.notes.map { it.time }
        // 三拍之间应当相差 480 / 240。parse() 最后会按估算的 BPM 整格化，绝对值会被拉到最近的格子，
        // 所以这里只卡区间：没有参数化支持时 t(480) 求值失败，三拍会挤在同一时刻。
        val gap1 = times[1] - times[0]
        val gap2 = times[2] - times[1]
        assertTrue("第一段间隔 $gap1 偏离 480 太多", gap1 in 380..620)
        assertTrue("第二段间隔 $gap2 偏离 240 太多", gap2 in 190..340)
        assertTrue("三拍必须严格递增", times[0] < times[1] && times[1] < times[2])
    }

    @Test
    fun `序列后面还跟着 UI 函数也能解析`() {
        // 悬浮窗/进度条这类 UI 代码写在调用序列后面，函数体结束位置会把整段序列吞掉
        val src = """
            function a1() { press(0, 0, 30); }
            function b1() { press(1, 0, 30); }
            a1(); sleep(300); b1();
            function showPanel() {
                var w = floaty.window(ui.layout());
                w.setPosition(0, 0);
            }
        """.trimIndent().toByteArray()

        val song = com.skysheet.AutoJs.parse(String(src, Charsets.UTF_8), "带UI.js").single()
        assertEquals(2, song.notes.size)
        val gap = song.notes[1].time - song.notes[0].time
        assertTrue("两个音之间应当隔 300ms 左右，实际 $gap", gap in 240..400)
    }
}
