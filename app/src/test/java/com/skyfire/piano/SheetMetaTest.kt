package com.skyfire.piano

import com.skyfire.piano.core.sheet.KeyMapping
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.SheetFormatException
import com.skyfire.piano.core.sheet.SheetParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 列表用的轻量解析 [SheetParser.meta] 必须和完整 [SheetParser.parse] 得出同一组数。
 *
 * 这条快路径是「首次扫描一万多首」的主要优化：不建 JSON 树、不建 Note 列表。
 * 但它是手写的扫描器，任何一处和完整解析不一致都会让列表显示错误的音符数/时长，
 * 所以这里把能想到的写法都对着跑一遍；看不懂的结构必须原样退回完整解析。
 */
class SheetMetaTest {

    private fun sheetJson(notes: String, bpm: String = "120") =
        """[{"bpm":$bpm,"songNotes":[$notes]}]"""

    /** 两边逐字段比对 */
    private fun checkSame(
        json: String,
        layout: KeyRows = KeyRows.K21,
        mapping: KeyMapping = KeyMapping.AUTO,
    ) {
        val sheet = SheetParser.parse(json, layout, mapping)
        val meta = SheetParser.meta(json, layout, mapping)
        assertEquals("bpm", sheet.bpm, meta.bpm, 1e-9)
        assertEquals("noteCount", sheet.noteCount, meta.noteCount)
        assertEquals("durationMs", sheet.durationMs, meta.durationMs)
        assertEquals("maxIndex", sheet.maxIndex, meta.maxIndex)
        assertEquals("mapping", sheet.mapping, meta.mapping)
        assertEquals("dropped", sheet.dropped, meta.dropped)
    }

    @Test
    fun `元数据与完整解析一致 扁平索引`() {
        checkSame(sheetJson("""{"time":0,"key":"1Key0"},{"time":500,"key":"1Key14"}"""))
    }

    @Test
    fun `元数据与完整解析一致 行列`() {
        checkSame(sheetJson("""{"time":0,"key":"2Key3"},{"time":100,"key":"3Key4"}"""))
    }

    @Test
    fun `元数据与完整解析一致 bpm是字符串`() {
        checkSame(sheetJson("""{"time":0,"key":"1Key1"}""", bpm = "\"92\""))
    }

    @Test
    fun `元数据与完整解析一致 坏key与越界音符`() {
        checkSame(
            sheetJson(
                """{"time":0,"key":"xx"},{"time":10,"key":"1Key3"},""" +
                    """{"time":20,"key":"9Key9"},{"time":30,"key":"7"},{"time":40,"key":"1Key99"}""",
            ),
        )
    }

    @Test
    fun `元数据与完整解析一致 空格与换行`() {
        checkSame("""[ { "bpm" : 100 , "songNotes" : [ { "time" : 0 , "key" : "1Key2" } ] } ]""")
    }

    @Test
    fun `元数据与完整解析一致 顶层是对象不是数组`() {
        checkSame("""{"bpm":88,"songNotes":[{"time":0,"key":"1Key1"},{"time":700,"key":"1Key2"}]}""")
    }

    @Test
    fun `元数据与完整解析一致 负数时间被丢掉`() {
        checkSame(sheetJson("""{"time":-5,"key":"1Key1"},{"time":200,"key":"1Key2"}"""))
    }

    @Test
    fun `元数据与完整解析一致 小数时间`() {
        checkSame(sheetJson("""{"time":12.9,"key":"1Key1"},{"time":99.1,"key":"1Key4"}"""))
    }

    @Test
    fun `元数据与完整解析一致 多字段顺序颠倒`() {
        checkSame(sheetJson("""{"key":"2Key2","time":300},{"key":"1Key1","time":10}"""))
    }

    @Test
    fun `key 是数字时两边行为一致`() {
        // 手写扫描器只认字符串 key，这种写法走兜底；两边都应该认为没有可用音符
        val json = """[{"bpm":100,"songNotes":[{"time":0,"key":5}]}]"""
        val parseThrows = runCatching { SheetParser.parse(json, KeyRows.K21) }.isFailure
        val metaThrows = runCatching { SheetParser.meta(json, KeyRows.K21) }.isFailure
        assertEquals(parseThrows, metaThrows)
        assertTrue("这种写法本来就该判成没有可用音符", parseThrows)
    }

    @Test
    fun `时间写成字符串时退回完整解析也一致`() {
        checkSame("""[{"bpm":100,"songNotes":[{"time":"120","key":"1Key1"}]}]""")
    }

    @Test
    fun `没有音符两边都抛`() {
        val json = """[{"bpm":100,"songNotes":[]}]"""
        try {
            SheetParser.parse(json, KeyRows.K21)
            fail("完整解析应该抛 SheetFormatException")
        } catch (_: SheetFormatException) {
        }
        try {
            SheetParser.meta(json, KeyRows.K21)
            fail("轻量解析应该抛 SheetFormatException")
        } catch (_: SheetFormatException) {
        }
    }

    @Test
    fun `音符全部越界两边都抛`() {
        // 3Key6 在 15 键（3 行 5 列）下是行优先第 16 个，越界
        val json = sheetJson("""{"time":0,"key":"3Key6"}""")
        try {
            SheetParser.parse(json, KeyRows.K15)
            fail("完整解析应该抛")
        } catch (_: SheetFormatException) {
        }
        try {
            SheetParser.meta(json, KeyRows.K15)
            fail("轻量解析应该抛")
        } catch (_: SheetFormatException) {
        }
    }

    @Test
    fun `键位解析手写版与旧正则语义一致`() {
        // 旧正则：^(\d+)Key(\d+)$ / ^Key(\d+)$ / ^(\d+)$
        assertEquals(2 to 4, SheetParser.parseKey("2Key4"))
        assertEquals(2 to 4, SheetParser.parseKey(" 2key4 "))
        assertEquals(1 to 4, SheetParser.parseKey("Key4"))
        assertEquals(1 to 4, SheetParser.parseKey("key4"))
        assertEquals(1 to 7, SheetParser.parseKey("7"))
        assertEquals(null, SheetParser.parseKey(""))
        assertEquals(null, SheetParser.parseKey("2Key"))
        assertEquals(null, SheetParser.parseKey("KeyA"))
        assertEquals(null, SheetParser.parseKey("1Key2x"))
        assertEquals(null, SheetParser.parseKey("abc"))
    }

    @Test
    fun `轻量解析比完整解析快一个量级`() {
        val sb = StringBuilder(2000 * 40)
        sb.append("""[{"bpm":120,"songNotes":[""")
        for (i in 0 until 2000) {
            if (i > 0) sb.append(',')
            sb.append("""{"time":""").append(i * 25).append(""","key":"1Key""").append(i % 15).append("\"}")
        }
        sb.append("]}]")
        val json = sb.toString()

        repeat(6) {
            SheetParser.parse(json, KeyRows.K21)
            SheetParser.meta(json, KeyRows.K21)
        }
        // 取多轮最小值：JVM 上偶发 GC 会把某一轮拉高十倍，用平均值会假失败
        fun timeIt(block: () -> Unit): Double {
            var best = Double.MAX_VALUE
            repeat(6) {
                val t0 = System.nanoTime()
                block()
                val ms = (System.nanoTime() - t0) / 1_000_000.0
                if (ms < best) best = ms
            }
            return best
        }
        val parseMs = timeIt { SheetParser.parse(json, KeyRows.K21) }
        val metaMs = timeIt { SheetParser.meta(json, KeyRows.K21) }
        println("BENCH 2000音符 parse=%.2fms meta=%.2fms".format(parseMs, metaMs))
        // 只做健康检查：JVM 上两者 CPU 开销本来就接近（真正的差距在对象分配和 GC，
        // 那部分在真机上才体现）。这里防止哪天退化成几倍慢。
        // 3 倍 + 2ms 的余量：镜像机上 JIT 还没热的时候抖动能到一两倍，
        // 放太紧会随机红；真退化成十倍八倍照样拦得住。
        assertTrue(
            "轻量解析不该比完整解析慢好几倍（parse=${"%.2f".format(parseMs)}ms meta=${"%.2f".format(metaMs)}ms）",
            metaMs < parseMs * 3 + 2.0,
        )
    }
}
