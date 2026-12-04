package com.skyfire.piano

import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.SheetParser
import org.junit.Test

/**
 * 曲库扫描的性能基准（不是断言，只打印耗时）。
 *
 * 用来回答一个问题：目录里几百首 JSON 时，「刷新列表」的时间到底花在哪。
 * 结论会写进 commit / 文档，别让它变成没人看懂的谜。
 */
class ScanBenchTest {

    private fun sheetJson(notes: Int): String = buildString(notes * 40 + 64) {
        append("""[{"name":"bench","author":"a","bpm":120,"bitsPerPage":16,"pitchLevel":0,"isEncrypted":false,"songNotes":[""")
        for (i in 0 until notes) {
            if (i > 0) append(',')
            append("""{"time":""").append(i * 125).append(""","key":"1Key""").append(i % 15).append("\"}")
        }
        append("]}]")
    }

    @Test
    fun `打印单文件解析耗时`() {
        for (notes in intArrayOf(200, 800, 2000, 5000)) {
            val json = sheetJson(notes)
            // 预热一轮，避免把 JIT 的一次性开销算进去
            repeat(3) { SheetParser.parse(json, KeyRows.K21) }
            val n = 20
            val t0 = System.nanoTime()
            repeat(n) { SheetParser.parse(json, KeyRows.K21) }
            val ms = (System.nanoTime() - t0) / 1_000_000.0 / n
            println(
                "BENCH notes=$notes size=${json.length / 1024}KB parse=%.2fms 预估595首=%.1fs"
                    .format(ms, ms * 595 / 1000)
            )
        }
    }

    @Test
    fun `打印大目录的模拟总耗时`() {
        // 595 首、平均 1200 音符，冷扫（没有任何缓存）要多久
        val json = sheetJson(1200)
        val t0 = System.nanoTime()
        repeat(50) { SheetParser.parse(json, KeyRows.K21) }
        val per = (System.nanoTime() - t0) / 1_000_000.0 / 50
        println("BENCH 平均单首 %.2fms → 595 首冷扫约 %.1fs".format(per, per * 595 / 1000))
    }
}
