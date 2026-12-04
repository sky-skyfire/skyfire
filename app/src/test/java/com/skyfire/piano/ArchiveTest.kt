package com.skyfire.piano

import com.skysheet.Archive
import com.skysheet.ArchiveError
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** 压缩包认不认得出、限制守不守得住 */
class ArchiveTest {

    private val abc = (
        "<DontCopyThisLine> 240 3 24 测试 扒谱\n" +
            "B1 . B3 . C2 . B3 . A4 A5 B1 C2"
        ).toByteArray()

    private fun tar(vararg entries: Pair<String, ByteArray>): ByteArray {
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

    @Test
    fun tarIsRecognizedAndRead() {
        val data = tar("好/晴天.txt" to abc, "好/稻香.txt" to abc)
        assertTrue(Archive.isArchive(data, "合集.tar"))
        val entries = Archive.read(data, "合集.tar")
        assertEquals(2, entries.size)
        assertEquals("好/晴天.txt", entries[0].name)
        assertEquals(abc.size, entries[0].bytes.size)
    }

    @Test
    fun tarGzIsRecognized() {
        val data = gzip(tar("a.txt" to abc))
        assertTrue(Archive.isArchive(data, "合集.tar.gz"))
        assertEquals("tar.gz", Archive.kind(data, "合集.tar.gz"))
        assertEquals(1, Archive.read(data, "合集.tar.gz").size)
    }

    @Test
    fun tgzSingleFileWithGzSuffixStripsName() {
        val data = gzip(abc)
        assertEquals("gz", Archive.kind(data, "晴天.txt.gz"))
        val e = Archive.read(data, "晴天.txt.gz")
        assertEquals(1, e.size)
        assertEquals("晴天.txt", e[0].name)
    }

    @Test
    fun bzip2IsRecognized() {
        val data = bzip2(abc)
        assertTrue(Archive.isArchive(data, "晴天.txt.bz2"))
        assertEquals(1, Archive.read(data, "晴天.txt.bz2").size)
    }

    @Test
    fun tarSlipRejected() {
        val data = tar("../evil.txt" to abc)
        val err = runCatching { Archive.read(data, "x.tar") }.exceptionOrNull()
        assertTrue("路径穿越要挡住：${err?.message}", err is ArchiveError)
    }

    @Test
    fun sevenZipGivesReadableError() {
        // 7z 的 magic 不认，但按扩展名也要给一句人话，而不是空包
        val fake = byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C, 0x00, 0x04)
        val err = runCatching { Archive.read(fake, "合集.7z") }.exceptionOrNull()
        assertTrue(err is ArchiveError && err.message!!.contains("7z"))
    }

    @Test
    fun tooManyEntriesRejected() {
        val list = (0 until Archive.MAX_ENTRIES + 5).map { "f$it.txt" to abc }.toTypedArray()
        val data = tar(*list)
        val err = runCatching { Archive.read(data, "big.tar") }.exceptionOrNull()
        assertTrue("条目太多要拦住：${err?.message}", err is ArchiveError)
    }
}
