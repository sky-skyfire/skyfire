package com.skyfire.piano

import com.skyfire.piano.data.decodeScoreText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreDecodeTextTest {

    @Test
    fun `默认 utf8 保持原样`() {
        val json = """[{"name":"x","songNotes":[]}]"""
        assertEquals(json, decodeScoreText(json.toByteArray(Charsets.UTF_8), "utf8"))
    }

    @Test
    fun `auto 跳过损坏的 UTF-16LE 前缀`() {
        val json = """[{"name":"x","songNotes":[]}]"""
        val garbage = byteArrayOf(0xEF.toByte(), 0xBF.toByte(), 0xBD.toByte(), 0xEF.toByte(), 0xBF.toByte(), 0xBD.toByte())
        val decoded = decodeScoreText(garbage + json.toByteArray(Charsets.UTF_16LE), "auto")
        assertTrue(decoded, decoded.startsWith("["))
        assertTrue(decoded.contains("songNotes"))
    }

    @Test
    fun `auto 识别 UTF-16BE`() {
        val json = """[{"name":"x"}]"""
        val decoded = decodeScoreText(json.toByteArray(Charsets.UTF_16BE), "auto")
        assertEquals(json, decoded)
    }

    @Test
    fun `插件可以显式指定 gbk`() {
        val json = """[{"name":"测试"}]"""
        val decoded = decodeScoreText(json.toByteArray(charset("GBK")), "gbk")
        assertEquals(json, decoded)
    }
}
