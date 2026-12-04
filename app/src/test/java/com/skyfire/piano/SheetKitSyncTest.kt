package com.skyfire.piano

import com.skysheet.convertBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跟着 sky-sheet-kit 同步的那几处改动，这里钉一遍「转换结果」而不是内部实现。
 *
 * 重点是 AutoJs「list 模板」从 15 键扩到 21 键（7 列 × 3 排）：
 * 第 3 排（编号 16..21）要落到第 2 层并带 pitchLevel=7，
 * 不然 21 键谱会被静默截掉六个键。
 */
class SheetKitSyncTest {

    private fun convert(script: String) = convertBytes(script.toByteArray(), "模板谱.js")

    /** 一份最小的「乐谱转 js 专有模板」：没有 press()，音符在 list 里 */
    private fun listTemplate(rows: String, vars: String = "var t0 = 25;\nvar pT = 30;\n") =
        """
        |$vars|list = [
        |$rows
        |]
        |function pre(item){ sleepTime = item[2]-item[1]>0 ? item[2]-item[1] : 0 }
        |gestures(400, 1, pre)
        |sleep(t0)
        """.trimMargin()

    @Test
    fun `list 模板的 21 键会落到第二层`() {
        val res = convert(
            listTemplate(
                """
                |  [[1],pT,t0],
                |  [[16],pT,t0],
                |  [[21],pT,t0]
                """.trimMargin(),
            ),
        )
        assertEquals("应该只出一首", 1, res.songs.size)
        val song = res.songs[0]
        assertEquals("autojs", song.source)
        assertEquals("有第 3 排的音符就要报 pitchLevel=7", 7, song.pitchLevel)

        val layer2 = song.notes.filter { it.layer == 2 }
        assertTrue("16 / 21 两个键都该在第 2 层", layer2.size >= 2)
        // 16 -> 第 2 层的第 0 个键；21 -> 第 5 个
        assertTrue("键 16 应该映射到第 2 层 index 0", layer2.any { it.index == 0 })
        assertTrue("键 21 应该映射到第 2 层 index 5", layer2.any { it.index == 5 })
        // 15 键以内的音符还在第 1 层
        assertTrue("键 1 应该留在第 1 层 index 0", song.notes.any { it.layer == 1 && it.index == 0 })
    }

    @Test
    fun `纯 15 键的 list 模板 pitchLevel 仍是 0`() {
        val res = convert(
            listTemplate(
                """
                |  [[1],pT,t0],
                |  [[15],pT,t0]
                """.trimMargin(),
            ),
        )
        val song = res.songs[0]
        assertEquals("没碰到第 3 排就别抬高 pitchLevel", 0, song.pitchLevel)
        assertTrue(song.notes.all { it.layer == 1 })
    }

    @Test
    fun `变量右值被逗号和注释污染时仍能取到数`() {
        // 以前 `let t0 = 25,//默认间隔-` 会让 t0 解析失败，整首时间轴为 0
        val res = convert(
            listTemplate(
                """
                |  [[1],pT,t0],
                |  [[2],pT,t0],
                |  [[3],pT,t0]
                """.trimMargin(),
                vars = "let t0 = 25,//默认间隔-\nlet pT = 30,\n",
            ),
        )
        val song = res.songs[0]
        assertTrue("三个音符应该有先后", song.notes.map { it.time }.toSet().size >= 2)
        assertTrue("间隔应该是 25ms 量级，不是 0", song.notes.maxOf { it.time } >= 40)
    }

    @Test
    fun `list 模板里作者位置为空也能认`() {
        val res = convert(
            listTemplate(
                """
                |  [[1],pT,t0],
                |  [[2],pT,t0]
                """.trimMargin(),
            ),
        )
        assertEquals(1, res.songs.size)
        assertTrue(res.songs[0].notes.isNotEmpty())
    }
}
