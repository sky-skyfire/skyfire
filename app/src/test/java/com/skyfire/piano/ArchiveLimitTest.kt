package com.skyfire.piano

import com.skysheet.Archive
import com.skysheet.ArchiveError
import com.skysheet.ArchiveTooBig
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * 一个包里几万首怎么导：条目数上限、放宽之后还能不能读、流式读出来的东西对不对。
 * 这些是「整包导入」那条路的地基，坏了就会把用户几百 MB 的包卡在 2000 条。
 */
class ArchiveLimitTest {

    private val abc = (
        "<DontCopyThisLine> 240 3 24 测试 扒谱\n" +
            "B1 . B3 . C2 . B3 . A4 A5 B1 C2"
        ).toByteArray()

    private fun tar(entries: List<Pair<String, ByteArray>>): ByteArray {
        val bos = ByteArrayOutputStream()
        TarArchiveOutputStream(bos).use { t ->
            entries.forEach { (name, data) ->
                val e = TarArchiveEntry(name)
                e.size = data.size.toLong()
                t.putArchiveEntry(e)
                t.write(data)
                t.closeArchiveEntry()
            }
        }
        return bos.toByteArray()
    }

    private fun gzip(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GzipCompressorOutputStream(bos).use { it.write(data) }
        return bos.toByteArray()
    }

    private fun bzip2(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        BZip2CompressorOutputStream(bos).use { it.write(data) }
        return bos.toByteArray()
    }

    private fun many(count: Int): List<Pair<String, ByteArray>> =
        (1..count).map { i -> "第${i}首.txt" to abc }

    @Test
    fun overEntryLimitIsRejectedByDefaultButNotTooBig() {
        val pack = tar(many(2105))
        val err = runCatching { Archive.read(pack, "包.tar") }.exceptionOrNull()
        assertTrue("默认档应该抛 ArchiveTooBig，实际是 $err", err is ArchiveTooBig)
        val big = err as ArchiveTooBig
        assertTrue("要带上超了多少条：${big.entries}", big.entries > 2000)
        assertTrue("默认上限还是 2000：${big.limits.maxEntries}", big.limits.maxEntries == 2000)
    }

    @Test
    fun relaxedLimitReadsTheWholePackage() {
        val pack = tar(many(2105))
        val entries = Archive.read(pack, "包.tar", limits = Archive.Limits.RELAXED)
        assertEquals(2105, entries.size)
        assertEquals("第2105首.txt", entries.last().name)
        assertTrue(entries.all { it.bytes.contentEquals(abc) })
    }

    @Test
    fun streamingMatchesReadAndKeepsOrder() {
        val src = many(300).mapIndexed { i, (n, b) -> (if (i == 5) "好/带目录的.txt" else n) to b }
        val pack = tar(src)
        val streamed = Archive.entries(pack, "包.tar").toList()
        val read = Archive.read(pack, "包.tar")
        assertEquals(read.size, streamed.size)
        assertEquals(read.map { it.name }, streamed.map { it.name })
        assertTrue(streamed.all { it.bytes.contentEquals(abc) })
        assertTrue("带中文路径的条目要原样保留", streamed.any { it.name == "好/带目录的.txt" })
    }

    @Test
    fun streamingWorksForTarGzAndTarBz2() {
        val src = many(120)
        val t = tar(src)
        listOf(
            "包.tar.gz" to gzip(t),
            "包.tgz" to gzip(t),
            "包.tar.bz2" to bzip2(t),
        ).forEach { (name, bytes) ->
            val got = Archive.entries(bytes, name).toList()
            assertEquals("$name 条目数", 120, got.size)
            assertTrue("$name 内容", got.all { it.bytes.contentEquals(abc) })
        }
    }

    @Test
    fun streamingAlsoEnforcesTheEntryLimit() {
        val pack = tar(many(2200))
        var seen = 0
        val err = runCatching {
            Archive.entries(pack, "包.tar").forEach { seen++ }
        }.exceptionOrNull()
        assertTrue("流式读也要在 2000 条上停住，实际是 $err", err is ArchiveTooBig)
        assertTrue("停下之前放出去的是前面的条目：$seen", seen in 1500..2000)
    }

    @Test
    fun ratioGuardStillAppliesWhenRelaxed() {
        // 20MB 的重复内容压缩后只有几十 KB，压缩比远超 200:1 —— 放宽档也不该放过
        val bomb = gzip(ByteArray(20 * 1024 * 1024) { 'A'.code.toByte() })
        val err = runCatching {
            Archive.read(bomb, "炸弹.gz", limits = Archive.Limits.RELAXED)
        }.exceptionOrNull()
        assertTrue("压缩比该拦，实际是 $err", err is ArchiveError)
        assertTrue("提示里要有压缩比：${err!!.message}", (err.message ?: "").contains("压缩比"))
    }

    @Test
    fun relaxedInputCapIsBiggerThanDefault() {
        assertTrue(Archive.Limits.DEFAULT.maxInput < Archive.Limits.RELAXED.maxInput)
        assertEquals(2000, Archive.Limits.DEFAULT.maxEntries)
        assertTrue(Archive.Limits.RELAXED.maxEntries >= 21034)
    }

    @Test
    fun namesWithDoubleDotAreFine() {
        // 「Heal the world..-822C7.txt」这种真实文件名带两个点，以前会被当成路径穿越
        val pack = tar(listOf("Heal the world..-822C7.txt" to abc, "a..b/c.txt" to abc))
        val got = Archive.read(pack, "包.tar")
        assertEquals(2, got.size)
        assertEquals("Heal the world..-822C7.txt", got[0].name)
        assertEquals(2, Archive.entries(pack, "包.tar").toList().size)
    }

    @Test
    fun realTraversalIsStillRejected() {
        val bad = tar(listOf("../逃出去.txt" to abc))
        val err = runCatching { Archive.read(bad, "包.tar") }.exceptionOrNull()
        assertTrue("真的往上跳要拦，实际是 $err", err is ArchiveError)
        assertTrue((err!!.message ?: "").contains("可疑路径"))
        val err2 = runCatching { Archive.entries(bad, "包.tar").toList() }.exceptionOrNull()
        assertTrue("流式也要拦，实际是 $err2", err2 is ArchiveError)
    }

    @Test
    fun v3SheetWhoseNotesComeLastIsStillRecognized() {
        // Sky Studio v3：columns/instruments 在前，songNotes 在末尾 —— 以前只看开头 6KB 会判成「无法识别」
        val pad = (1..400).joinToString(",") { "{\"i\":$it,\"t\":\"x\"}" }
        val v3 = """
            [{"name":"V3 测试","type":"composed","bpm":380,"pitch":"C","version":3,
              "columns":[$pad],"instruments":[{"name":"Piano"}],
              "songNotes":[{"key":"1Key4","time":100},{"key":"1Key0","time":200}]}]
        """.trimIndent().toByteArray()
        val res = com.skysheet.convertBytes(v3, "v3.txt")
        assertEquals(1, res.songs.size)
        assertEquals(380, res.songs[0].bpm)
        assertEquals(2, res.songs[0].notes.size)
    }

    @Test
    fun legacyKeyOneToFifteenIsAccepted() {
        // 早期导出：「Key1」…「Key15」，不是 App 的「1Key0」写法，以前这些音符会被整批丢掉
        val json = """
            [{"name":"老写法","bpm":200,"bitsPerPage":16,"pitchLevel":0,"isComposed":false,
              "songNotes":[{"time":747,"key":"Key1"},{"time":959,"key":"Key6"},{"time":1220,"key":"Key15"},
                           {"time":1300,"key":"1Key4"}]}]
        """.trimIndent().toByteArray()
        val songs = com.skysheet.convertBytes(json, "old.txt").songs
        assertEquals(1, songs.size)
        assertEquals(4, songs[0].notes.size)
        assertEquals(listOf("1Key0", "2Key0", "3Key4", "1Key4"), songs[0].notes.map { it.key })
        assertEquals(200, songs[0].bpm)
    }
}
