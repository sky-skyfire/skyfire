package com.skysheet

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 文本解码：琴谱在 Windows 上多为 UTF-16LE，本地分享又常是 GBK，统一兜住。
 */
private val TEXT_ENCODINGS = listOf("UTF-8", "GBK", "GB18030", "ISO-8859-1")

/** Python `str.isprintable()` 的近似实现（影响编码打分，不需要 100% 精确） */
private fun isPrintable(c: Char): Boolean {
    if (c == ' ') return true
    if (Character.isISOControl(c)) return false
    return when (Character.getType(c).toByte()) {
        Character.SPACE_SEPARATOR, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
        Character.FORMAT, Character.SURROGATE, Character.UNASSIGNED -> false
        else -> true
    }
}

private fun score(text: String): Int {
    val sample = if (text.length > 400) text.substring(0, 400) else text
    if (sample.isEmpty()) return 0
    var n = 0
    for (c in sample) if (isPrintable(c) || c == '\r' || c == '\n' || c == '\t') n++
    return n
}

private fun decodeStrict(data: ByteArray, charset: Charset): String? = try {
    charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(data))
        .toString()
} catch (_: Throwable) {
    null
}

private fun decodeReplace(data: ByteArray, charset: Charset): String =
    charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
        .decode(ByteBuffer.wrap(data))
        .toString()

private fun bestOf(data: ByteArray, encodings: List<String>): String? {
    var best: String? = null
    var bestScore = -1
    for (enc in encodings) {
        val cs = try { Charset.forName(enc) } catch (_: Exception) { continue }
        val text = decodeStrict(data, cs) ?: continue
        val s = score(text)
        if (best == null || s > bestScore) { best = text; bestScore = s }
    }
    return best
}

fun decodeAny(data: ByteArray): String {
    if (data.isEmpty()) return ""
    // 1) BOM 优先（UTF-16 的 BOM 解码后会留在字符串里，要去掉）
    if (data.size >= 2 && data[0] == 0xFF.toByte() && data[1] == 0xFE.toByte())
        return decodeReplace(data, Charsets.UTF_16LE).trimStart('\uFEFF')
    if (data.size >= 2 && data[0] == 0xFE.toByte() && data[1] == 0xFF.toByte())
        return decodeReplace(data, Charsets.UTF_16BE).trimStart('\uFEFF')
    if (data.size >= 3 && data[0] == 0xEF.toByte() && data[1] == 0xBB.toByte() && data[2] == 0xBF.toByte())
        return decodeReplace(data.copyOfRange(3, data.size), Charsets.UTF_8)

    // 2) 大量 NUL 字节 = 无 BOM 的 UTF-16，按 NUL 落在奇/偶位判字节序
    val sample = if (data.size > 4096) data.copyOfRange(0, 4096) else data
    var zeros = 0
    for (b in sample) if (b == 0.toByte()) zeros++
    if (zeros > sample.size * 0.2) {
        var even = 0
        var odd = 0
        var i = 0
        while (i < sample.size - 1) { if (sample[i] == 0.toByte()) even++; i += 2 }
        i = 1
        while (i < sample.size) { if (sample[i] == 0.toByte()) odd++; i += 2 }
        val order = if (even > odd) listOf("UTF-16BE", "UTF-16LE") else listOf("UTF-16LE", "UTF-16BE")
        bestOf(data, order)?.let { return it }
    }

    // 3) 普通单字节 / 变长编码
    //    注意：绝不能放 UTF-16 —— 没有 BOM 时它不报错，会按本机字节序把 UTF-8 解成乱码。
    for (enc in TEXT_ENCODINGS) {
        val cs = try { Charset.forName(enc) } catch (_: Exception) { continue }
        val text = decodeStrict(data, cs) ?: continue
        val limit = minOf(200, maxOf(1, text.length)) * 0.9
        if (score(text) >= limit) return text
    }
    return bestOf(data, TEXT_ENCODINGS) ?: decodeReplace(data, Charsets.UTF_8)
}

/** 二进制嗅探：加密 zip 条目解出来会是垃圾，转之前先挡一下 */
fun looksBinary(data: ByteArray): Boolean {
    if (data.isEmpty()) return false
    val head = if (data.size > 512) data.copyOfRange(0, 512) else data
    if (head.size >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) return true
    if (head.size >= 4 && String(head, 0, 4, Charsets.ISO_8859_1) == "%PDF") return true
    var ctrl = 0
    for (b in head) {
        val c = b.toInt() and 0xFF
        if (c < 9 || (c in 14..31)) ctrl++
    }
    return ctrl > head.size * 0.1
}

// --------------------------------------------------------------------------- //
// Python 兼容的小工具
// --------------------------------------------------------------------------- //
/** Python `str.split()` —— 按任意空白切分并丢掉空串 */
val WS_SPLIT = Regex("[ \\t\\n\\r\\u000B\\u000C\\u001C-\\u001F\\u0085\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000]+")

fun pySplit(s: String): List<String> {
    val t = s.trim { isPySpace(it) }
    if (t.isEmpty()) return emptyList()
    return t.split(WS_SPLIT).filter { it.isNotEmpty() }
}

fun isPySpace(c: Char): Boolean = when (c) {
    ' ', '\t', '\n', '\r', '\u000B', '\u000C', '\u001C', '\u001D', '\u001E', '\u001F',
    '\u0085', '\u00A0', '\u1680', '\u2028', '\u2029', '\u202F', '\u205F', '\u3000' -> true
    else -> c in '\u2000'..'\u200A'
}

fun pyStrip(s: String): String = s.trim { isPySpace(it) }
