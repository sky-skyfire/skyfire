package com.skyfire.piano

import com.skyfire.piano.data.CloudException
import com.skyfire.piano.data.HttpBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream

/**
 * 云曲库响应体的解压与上限。
 *
 * 这几条以前没有测试：换 gzip 之前服务器回什么就读什么，换之后如果解压判断写错，
 * 表现是「所有云曲库都解析失败」—— 比性能问题严重得多，所以单独钉住。
 */
class HttpBodyTest {

    private fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        return out.toByteArray()
    }

    private fun deflate(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out).use { it.write(text.toByteArray()) }
        return out.toByteArray()
    }

    @Test
    fun `没有 Content-Encoding 时原样读出`() {
        val body = "{\"code\":1}".toByteArray()
        assertArrayEquals(body, HttpBody.read(ByteArrayInputStream(body), null))
        assertArrayEquals(body, HttpBody.read(ByteArrayInputStream(body), "identity"))
    }

    @Test
    fun `gzip 响应能解压`() {
        val text = "[" + (0 until 500).joinToString(",") { "\"曲目$it\"" } + "]"
        val got = HttpBody.read(ByteArrayInputStream(gzip(text)), "gzip")
        assertEquals(text, String(got))
        // 大小写和带参数的写法（gzip; q=1.0）都认
        assertEquals(text, String(HttpBody.read(ByteArrayInputStream(gzip(text)), "GZIP")))
        assertEquals(text, String(HttpBody.read(ByteArrayInputStream(gzip(text)), "gzip; q=1.0")))
    }

    @Test
    fun `deflate 响应能解压`() {
        val text = "{\"data\":\"弹琴\"}"
        assertEquals(text, String(HttpBody.read(ByteArrayInputStream(deflate(text)), "deflate")))
    }

    @Test
    fun `解压后超过上限会拒绝`() {
        val big = "x".repeat(64 * 1024)
        val e = assertThrows(CloudException::class.java) {
            HttpBody.read(ByteArrayInputStream(gzip(big)), "gzip", limit = 32 * 1024)
        }
        assertEquals(true, e.message!!.contains("响应超过"))
    }

    @Test
    fun `压缩炸弹按解压后大小算`() {
        // 8MB 上限的 1/8：1MB 的重复内容压缩后只有几 KB，仍然必须被上限拦住
        val bomb = "y".repeat(1024 * 1024)
        val packed = gzip(bomb)
        assertEquals(true, packed.size < 16 * 1024)
        assertThrows(CloudException::class.java) {
            HttpBody.read(ByteArrayInputStream(packed), "gzip", limit = 128 * 1024)
        }
    }

    @Test
    fun `截断的 gzip 不会静默返回半截数据`() {
        val packed = gzip("x".repeat(10_000))
        val cut = packed.copyOf(packed.size - 6)
        assertThrows(Exception::class.java) {
            HttpBody.read(ByteArrayInputStream(cut), "gzip")
        }
    }
}
