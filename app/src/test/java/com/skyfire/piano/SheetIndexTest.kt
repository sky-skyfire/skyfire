package com.skyfire.piano

import com.skyfire.piano.data.ConvertedSheet
import com.skyfire.piano.data.SheetIndex
import com.skyfire.piano.data.SongCacheEntry
import com.skyfire.piano.data.SourceCacheEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 曲库索引的序列化。这一层决定「刷新列表」到底要不要重读几百个文件，坏了会静默变慢，
 * 所以单独测：往返一致、旧格式兼容、脏数据不炸。
 */
class SheetIndexTest {

    private fun entry(name: String, notes: Int = 120, err: String? = null) = SongCacheEntry(
        mtime = 1_700_000_000_123,
        size = 4096,
        bpm = 92.5,
        notes = notes,
        durationMs = 187_500,
        maxIndex = 14,
        name = name,
        error = err,
    )

    @Test
    fun `缓存条目和转换结果都能原样读回来`() {
        val entries = linkedMapOf(
            "/storage/emulated/0/sheets/晴天.json" to entry("晴天.json"),
            "/storage/emulated/0/sheets/带\"引号\"的谱.txt" to entry("带\"引号\"的谱.txt", err = "缺少 songNotes 字段"),
        )
        val sources = linkedMapOf(
            "/storage/emulated/0/sheets/共舞.abc" to SourceCacheEntry(
                mtime = 111,
                size = 222,
                skipped = false,
                outputs = listOf(
                    ConvertedSheet("/data/converted/ab12/共舞.txt", entry("共舞.txt", notes = 340)),
                    ConvertedSheet("/data/converted/ab12/共舞_2.txt", entry("共舞_2.txt", notes = 88)),
                ),
            ),
            "/storage/emulated/0/sheets/legacy-script.js" to SourceCacheEntry(
                mtime = 333,
                size = 444,
                skipped = true,
                outputs = emptyList(),
            ),
        )

        val decoded = SheetIndex.decode(SheetIndex.encodeText(entries, sources))

        assertEquals(entries.keys, decoded.entries.keys)
        for ((path, e) in entries) {
            val got = decoded.entries[path]!!
            assertEquals(e.mtime, got.mtime)
            assertEquals(e.size, got.size)
            assertEquals(e.bpm, got.bpm, 0.0001)
            assertEquals(e.notes, got.notes)
            assertEquals(e.durationMs, got.durationMs)
            assertEquals(e.maxIndex, got.maxIndex)
            assertEquals(e.name, got.name)
            assertEquals(e.error, got.error)
        }

        val abc = decoded.sources["/storage/emulated/0/sheets/共舞.abc"]!!
        assertEquals(111, abc.mtime)
        assertEquals(222, abc.size)
        assertEquals(false, abc.skipped)
        assertEquals(2, abc.outputs.size)
        assertEquals("/data/converted/ab12/共舞.txt", abc.outputs[0].path)
        assertEquals(340, abc.outputs[0].entry.notes)

        val script = decoded.sources["/storage/emulated/0/sheets/legacy-script.js"]!!
        assertTrue("跳过标记要保留，不然下次刷新又会重跑一遍转换", script.skipped)
        assertTrue(script.outputs.isEmpty())
    }

    @Test
    fun `旧版索引没有 sources 字段也能读`() {
        // 老版本只写 entries，升级后第一次启动读到的就是这个形态
        val legacy = """{"entries":{"/x/晴天.json":{"mtime":1,"size":2,"bpm":120.0,""" +
            """"notes":9,"duration":1000,"maxIndex":3,"name":"晴天.json"}}}"""
        val decoded = SheetIndex.decode(legacy)
        assertEquals(1, decoded.entries.size)
        assertEquals(9, decoded.entries["/x/晴天.json"]!!.notes)
        assertNull(decoded.entries["/x/晴天.json"]!!.error)
        assertTrue(decoded.sources.isEmpty())
    }

    @Test
    fun `目录元数据能往返，旧索引没有它也不影响`() {
        val withDir = SheetIndex.decode(
            SheetIndex.encodeText(emptyMap(), emptyMap(), version = 7, dirPath = "/storage/emulated/0/曲库", dirMtime = 1_700_000_000_000),
        )
        assertEquals(7, withDir.version)
        assertEquals("/storage/emulated/0/曲库", withDir.dirPath)
        assertEquals(1_700_000_000_000, withDir.dirMtime)
        assertTrue(SheetIndex.decode("""{"ver":1,"entries":{},"sources":{}}""").dirPath == null)
    }

    @Test
    fun `脏数据不会抛异常`() {
        assertTrue(SheetIndex.decode("").entries.isEmpty())
        assertTrue(SheetIndex.decode("{").entries.isEmpty())
        assertTrue(SheetIndex.decode("[]").entries.isEmpty())
        assertTrue(SheetIndex.decode("""{"entries":[],"sources":"x"}""").entries.isEmpty())
    }

    @Test
    fun `行式索引转义制表符换行和反斜杠`() {
        val name = "带\t制表\n换行\\反斜杠.txt"
        val err = "错误\t里有\n控制字符\\"
        val path = "/x/" + name
        val decoded = SheetIndex.decode(SheetIndex.encodeText(mapOf(path to entry(name, err = err)), emptyMap()))
        assertEquals(name, decoded.entries[path]!!.name)
        assertEquals(err, decoded.entries[path]!!.error)
    }

    /** 生产路径：二进制写出 → 二进制读回，所有字段一致（含负数、空串、中文、emoji）。 */
    @Test
    fun `二进制索引原样往返`() {
        val entries = linkedMapOf(
            "/storage/emulated/0/Sky音乐/曲库/晴天.json" to entry("晴天.json"),
            "/storage/emulated/0/Sky音乐/曲库/空.bpm" to entry("空.bpm", notes = 0, err = ""),
            "/x/极端.txt" to entry("极端.txt", notes = Int.MAX_VALUE),
        )
        val sources = linkedMapOf(
            "/storage/emulated/0/Sky音乐/曲库/共舞.abc" to SourceCacheEntry(
                mtime = -5,
                size = Long.MAX_VALUE,
                skipped = false,
                outputs = listOf(
                    ConvertedSheet("/data/converted/ab12/共舞.txt", entry("共舞.txt", notes = 340)),
                ),
            ),
        )
        val bytes = SheetIndex.encode(
            entries, sources,
            version = 16,
            dirPath = "/storage/emulated/0/Sky音乐/曲库",
            dirMtime = 1_700_000_000_000,
        )
        assertEquals(SheetIndex.FORMAT_BINARY, SheetIndex.decode(bytes).format)
        val decoded = SheetIndex.decode(bytes)
        assertEquals(16, decoded.version)
        assertEquals("/storage/emulated/0/Sky音乐/曲库", decoded.dirPath)
        assertEquals(1_700_000_000_000, decoded.dirMtime)
        assertEquals(entries.keys, decoded.entries.keys)
        for ((path, e) in entries) {
            val got = decoded.entries[path]!!
            assertEquals(e.mtime, got.mtime)
            assertEquals(e.size, got.size)
            assertEquals(e.bpm, got.bpm, 0.0001)
            assertEquals(e.notes, got.notes)
            assertEquals(e.durationMs, got.durationMs)
            assertEquals(e.maxIndex, got.maxIndex)
            assertEquals(e.name, got.name)
            assertEquals(e.error?.ifEmpty { null }, got.error)
        }
        val src = decoded.sources["/storage/emulated/0/Sky音乐/曲库/共舞.abc"]!!
        assertEquals(-5, src.mtime)
        assertEquals(Long.MAX_VALUE, src.size)
        assertEquals(1, src.outputs.size)
        assertEquals("/data/converted/ab12/共舞.txt", src.outputs[0].path)
        assertEquals(340, src.outputs[0].entry.notes)
    }

    @Test
    fun `二进制索引截断或脏数据不抛异常`() {
        val bytes = SheetIndex.encode(
            mapOf("/x/a.txt" to entry("a.txt")), emptyMap(), version = 3,
        )
        for (cut in intArrayOf(0, 8, 12, bytes.size / 2, bytes.size - 1)) {
            val d = SheetIndex.decode(bytes.copyOf(cut))
            assertTrue("cut=$cut 应该安全返回空索引", d.entries.isEmpty())
        }
        assertTrue(SheetIndex.decode(ByteArray(0)).entries.isEmpty())
        // 二进制魔数后面接一堆乱字节
        val junk = "SKYIDX3\n".toByteArray() + byteArrayOf(3, 1, 2, 3, 4, 5, 6, 7)
        assertTrue(SheetIndex.decode(junk).entries.isEmpty())
    }

    @Test
    fun `二进制索引比文本索引小`() {
        val entries = (0 until 500).associate { i ->
            "/storage/emulated/0/Sky音乐/曲库/第${i}首-名字比较长的谱面文件.txt" to
                entry("第${i}首-名字比较长的谱面文件.txt", notes = 100 + i)
        }
        val bin = SheetIndex.encode(entries, emptyMap()).size
        val text = SheetIndex.encodeText(entries, emptyMap()).toByteArray().size
        assertTrue("二进制 $bin 应小于文本 $text", bin < text)
    }
}
