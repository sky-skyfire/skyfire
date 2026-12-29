package com.skyfire.piano.core.sheet

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 谱面文件的编码识别。
 *
 * 只试 utf-8 / utf-16 的话，GBK 存的谱面会整首读成乱码、接着 JSON 解析失败。
 * 这里按 BOM → UTF-16 特征 → 严格 UTF-8 → GB18030 的顺序判定。
 */
object TextDecode {

    data class Result(val text: String, val charset: String)

    fun decode(bytes: ByteArray): Result {
        if (bytes.isEmpty()) return Result("", "UTF-8")

        // 1) BOM
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return Result(String(bytes, 3, bytes.size - 3, Charsets.UTF_8), "UTF-8-BOM")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return Result(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE), "UTF-16LE")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return Result(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE), "UTF-16BE")
        }

        // 2) 没有 BOM 的 UTF-16：ASCII 居多的 JSON 会出现大量 0x00
        val probe = minOf(bytes.size, 512)
        var zeros = 0
        var i = 0
        while (i < probe) {
            if (bytes[i] == 0.toByte()) zeros++
            i++
        }
        if (probe >= 8 && zeros > probe / 4) {
            val evenZeros = (0 until probe step 2).count { bytes[it] == 0.toByte() }
            val oddZeros = (1 until probe step 2).count { bytes[it] == 0.toByte() }
            val cs = if (evenZeros > oddZeros) Charsets.UTF_16BE else Charsets.UTF_16LE
            return Result(String(bytes, cs), if (cs == Charsets.UTF_16BE) "UTF-16BE" else "UTF-16LE")
        }

        // 3) 严格 UTF-8
        strict(bytes, Charsets.UTF_8)?.let { return Result(it, "UTF-8") }

        // 4) 中文 Windows 常见编码
        strict(bytes, Charset.forName("GB18030"))?.let { return Result(it, "GB18030") }

        return Result(String(bytes, Charsets.UTF_8), "UTF-8(替换非法字节)")
    }

    private fun strict(bytes: ByteArray, cs: Charset): String? = try {
        cs.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }
}
