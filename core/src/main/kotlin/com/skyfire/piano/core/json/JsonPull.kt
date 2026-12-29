package com.skyfire.piano.core.json

/**
 * 拉取式 JSON 读取器：不建整棵树，按需消费 token。
 *
 * 只给云曲库那种「一个大数组 + 少量浅层标量」的响应用。插件在清单里写
 * `indexParser: "stream"` 才会走这里；结构不认识时返回 null，调用方回退 org.json，
 * 所以解析能力不需要覆盖全部 JSON 语法。
 *
 * 异常类型复用 [MiniJson.JsonException]，上层可以统一捕获。
 */
class JsonPull(private val s: String) {

    enum class Tok { OBJ, ARR, STR, NUM, BOOL, NULL }

    var pos = 0
        private set

    private fun skipWs() {
        while (pos < s.length) {
            when (s[pos]) {
                ' ', '\t', '\n', '\r', '\uFEFF' -> pos++
                else -> return
            }
        }
    }

    fun peek(): Tok {
        skipWs()
        if (pos >= s.length) throw MiniJson.JsonException("意外结束 @$pos")
        return when (s[pos]) {
            '{' -> Tok.OBJ
            '[' -> Tok.ARR
            '"' -> Tok.STR
            't', 'f' -> Tok.BOOL
            'n' -> Tok.NULL
            '-', in '0'..'9' -> Tok.NUM
            else -> throw MiniJson.JsonException("非法字符 '${s[pos]}' @$pos")
        }
    }

    fun beginObject() = expect('{')
    fun endObject() = expect('}')
    fun beginArray() = expect('[')
    fun endArray() = expect(']')
    fun expectColon() = expect(':')

    /**
     * 对象/数组里是否还有下一个元素，顺带吃掉元素之间的逗号。
     *
     * 旧的实现只判断 `}`/`]`，第二个元素会卡在逗号上；这里把逗号消费掉，
     * 首次调用时没有逗号，行为不受影响。
     */
    fun hasNext(): Boolean {
        skipWs()
        if (pos < s.length && s[pos] == ',') {
            pos++
            skipWs()
        }
        if (pos >= s.length) throw MiniJson.JsonException("意外结束 @$pos")
        return s[pos] != '}' && s[pos] != ']'
    }

    fun nextName(): String {
        skipWs()
        return readString()
    }

    fun nextString(): String {
        skipWs()
        return readString()
    }

    fun nextScalar(): String = when (peek()) {
        Tok.STR -> readString()
        Tok.NUM -> readNumber()
        Tok.BOOL -> if (s.startsWith("true", pos)) {
            pos += 4
            "true"
        } else {
            pos += 5
            "false"
        }
        else -> throw MiniJson.JsonException("不是标量 @$pos")
    }

    /** JSON null 返回 null，其余同 [nextScalar]。 */
    fun nextScalarOrNull(): String? {
        if (peek() == Tok.NULL) {
            pos += 4
            return null
        }
        return nextScalar()
    }

    fun skipValue() {
        when (peek()) {
            Tok.OBJ -> {
                beginObject()
                while (hasNext()) {
                    nextName()
                    expectColon()
                    skipValue()
                }
                endObject()
            }

            Tok.ARR -> {
                beginArray()
                while (hasNext()) skipValue()
                endArray()
            }

            Tok.NULL -> pos += 4
            else -> nextScalar()
        }
    }

    private fun expect(c: Char) {
        skipWs()
        if (pos >= s.length || s[pos] != c) throw MiniJson.JsonException("期望 '$c' @$pos")
        pos++
    }

    private fun readString(): String {
        if (pos >= s.length || s[pos] != '"') throw MiniJson.JsonException("期望 '\"' @$pos")
        pos++
        val sb = StringBuilder(16)
        while (true) {
            if (pos >= s.length) throw MiniJson.JsonException("字符串未闭合")
            when (val c = s[pos++]) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= s.length) throw MiniJson.JsonException("转义未闭合")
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
                            if (pos + 4 > s.length) throw MiniJson.JsonException("\\u 不完整")
                            val hex = s.substring(pos, pos + 4)
                            pos += 4
                            val code = hex.toIntOrNull(16)
                                ?: throw MiniJson.JsonException("非法 \\u 转义 '$hex'")
                            sb.append(code.toChar())
                        }

                        else -> throw MiniJson.JsonException("未知转义 \\$e")
                    }
                }

                else -> {
                    if (c.code < 0x20) throw MiniJson.JsonException("字符串里有控制字符 @${pos - 1}")
                    sb.append(c)
                }
            }
        }
    }

    private fun readNumber(): String {
        val start = pos
        if (pos < s.length && s[pos] == '-') pos++
        while (pos < s.length) {
            val c = s[pos]
            if (c.isDigit() || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') pos++ else break
        }
        return s.substring(start, pos)
    }
}
