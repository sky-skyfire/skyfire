package com.skyfire.piano.core.json

/**
 * 极小的 JSON 解析器。
 *
 * 为什么不直接用 org.json：`unitTests.isReturnDefaultValues = true` 时 android.jar 的桩会让
 * JSONObject 全返回默认值，解析逻辑没法在 JVM 上验证；而谱面解析正是最该被钉住的部分。
 *
 * 只做「读」：对象 → Map<String, Any?>，数组 → List<Any?>，数字 → Double，字符串 → String，
 * true/false → Boolean，null → null。遇到语法错误抛 [JsonException]。
 */
object MiniJson {

    class JsonException(message: String) : RuntimeException(message)

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skipWs()
        val v = p.value()
        p.skipWs()
        if (!p.eof()) throw JsonException("多余内容 @${p.pos}")
        return v
    }

    fun parseObject(text: String): Map<String, Any?> {
        val v = parse(text)
        @Suppress("UNCHECKED_CAST")
        return v as? Map<String, Any?> ?: throw JsonException("顶层不是对象")
    }

    private class Parser(val s: String) {
        var pos = 0

        fun eof() = pos >= s.length

        fun skipWs() {
            while (pos < s.length) {
                when (s[pos]) {
                    ' ', '\t', '\n', '\r', '\uFEFF' -> pos++
                    else -> return
                }
            }
        }

        fun value(): Any? {
            if (eof()) throw JsonException("意外结束")
            return when (val c = s[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw JsonException("非法字符 '$c' @$pos")
            }
        }

        private fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, pos)) throw JsonException("期望 $word @$pos")
            pos += word.length
            return v
        }

        private fun obj(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (peek() == '}') { pos++; return map }
            while (true) {
                skipWs()
                if (peek() != '"') throw JsonException("键必须是字符串 @$pos")
                val k = str()
                skipWs()
                expect(':')
                skipWs()
                map[k] = value()
                skipWs()
                when (peek()) {
                    ',' -> { pos++; continue }
                    '}' -> { pos++; return map }
                    else -> throw JsonException("对象缺少 , 或 } @$pos")
                }
            }
        }

        private fun arr(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWs()
            if (peek() == ']') { pos++; return list }
            while (true) {
                skipWs()
                list.add(value())
                skipWs()
                when (peek()) {
                    ',' -> { pos++; continue }
                    ']' -> { pos++; return list }
                    else -> throw JsonException("数组缺少 , 或 ] @$pos")
                }
            }
        }

        private fun str(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (eof()) throw JsonException("字符串未闭合")
                when (val c = s[pos++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (eof()) throw JsonException("转义未闭合")
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw JsonException("\\u 不完整")
                                val hex = s.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> throw JsonException("未知转义 \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun num(): Double {
            val start = pos
            if (peek() == '-') pos++
            while (!eof() && (s[pos].isDigit() || s[pos] == '.' || s[pos] == 'e' || s[pos] == 'E' ||
                    s[pos] == '+' || s[pos] == '-')) pos++
            val raw = s.substring(start, pos)
            return raw.toDoubleOrNull() ?: throw JsonException("非法数字 '$raw'")
        }

        private fun peek(): Char = if (eof()) '\u0000' else s[pos]

        private fun expect(c: Char) {
            if (eof() || s[pos] != c) throw JsonException("期望 '$c' @$pos")
            pos++
        }
    }
}
