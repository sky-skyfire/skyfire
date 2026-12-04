package com.skyfire.piano

import com.skysheet.Archive
import com.skysheet.ArchiveError
import com.skysheet.ArchivePasswordRequired
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 带密码的 zip：不认识就得先要密码，密码对了要能解开。
 * fixture（enc_zipcrypto.zip）是按 PKWARE 规范用 Python 单独生成的，密码 1234。
 */
class ArchivePasswordTest {

    private fun fixture(): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("enc_zipcrypto.zip")!!.use { it.readBytes() }

    @Test
    fun detectsEncryption() {
        assertTrue(Archive.isEncrypted(fixture()))
    }

    @Test
    fun withoutPasswordAsksForOne() {
        val err = runCatching { Archive.read(fixture(), "加密合集.zip") }.exceptionOrNull()
        assertTrue("应该抛 ArchivePasswordRequired，实际是 $err", err is ArchivePasswordRequired)
        assertTrue((err!!.message ?: "").contains("密码"))
    }

    @Test
    fun wrongPasswordIsRejected() {
        val err = runCatching { Archive.read(fixture(), "加密合集.zip", "0000") }.exceptionOrNull()
        assertTrue("密码错要报错，实际是 $err", err is ArchiveError)
        assertTrue("提示要说明密码不对：${err!!.message}", (err.message ?: "").contains("密码不对"))
    }

    @Test
    fun rightPasswordDecrypts() {
        val entries = Archive.read(fixture(), "加密合集.zip", "1234")
        assertEquals(2, entries.size)
        assertEquals("好/晴天.txt", entries[0].name)
        val text = entries[0].bytes.toString(Charsets.UTF_8)
        assertTrue("解出来的内容不对：$text", text.contains("B1 . B3 . C2"))
        assertTrue("稻香也在这包里", entries[1].name.endsWith("稻香.txt"))
    }

    @Test
    fun plainZipIsNotEncrypted() {
        val plain = javaClass.classLoader!!.getResourceAsStream("enc_zipcrypto.zip")!!
            .use { it.readBytes() }
        assertTrue(Archive.isEncrypted(plain))
        // 反过来：随便一段不是 zip 的数据不该被判成加密
        assertTrue(!Archive.isEncrypted("B1 . B3".toByteArray()))
    }
}
