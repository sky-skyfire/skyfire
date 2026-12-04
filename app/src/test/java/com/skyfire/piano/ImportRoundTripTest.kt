package com.skyfire.piano

import com.skyfire.piano.core.sheet.KeyMapping
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.SheetParser
import com.skyfire.piano.core.sheet.TextDecode
import com.skysheet.convertBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「导入乐谱」写文件那一步的回环：任意格式 → Song → UTF-16LE txt → 应用自己的解析器。
 *
 * 真机上跑 SAF 不好测，但这条链路是纯 Kotlin，能在这里验完。
 */
class ImportRoundTripTest {

    private val abc = (
        "<DontCopyThisLine> 240 3 24 测试 扒谱\n" +
            "B1 . B3 . C2 . B3 . A4 A5 B1 C2 . . B5 A5\n" +
            "C1 . C3 C4 . B2 . . A1"
        ).toByteArray()

    @Test
    fun abcToTxtSurvivesRoundTrip() {
        val res = convertBytes(abc, "晴天.txt")
        assertEquals(1, res.songs.size)
        val song = res.songs[0]
        assertTrue("ABC 应该解析出音符", song.notes.isNotEmpty())

        val txt = song.toTxtBytes("utf-16-le")
        // Sky Studio 导出的明文谱是 UTF-16LE + BOM，读回来要能认
        assertEquals(0xFF.toByte(), txt[0])
        assertEquals(0xFE.toByte(), txt[1])

        val text = TextDecode.decode(txt).text
        val sheet = SheetParser.parse(text, KeyRows.K21, KeyMapping.AUTO)
        assertNotNull(sheet)
        assertTrue("读回来的谱面要有音符", sheet.notes.isNotEmpty())
        assertEquals(song.notes.size, sheet.notes.size)
    }

    @Test
    fun brokenFileThrowsInsteadOfSilentlyEmpty() {
        val junk = "hello world，这里没有任何谱面结构".toByteArray()
        val failed = runCatching { convertBytes(junk, "乱码.txt") }
        assertTrue("认不出来就该抛，交给上层记原因", failed.isFailure)
    }
}
