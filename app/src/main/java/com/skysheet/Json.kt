package com.skysheet

/**
 * 极小 JSON（零依赖，Android 上也不用 org.json）。
 *
 * 只做两件事：把琴谱文件读成树、按 Python `json` 的语义取值。
 * 数字统一存 Double（Python 里 int/float 的差别在这里无关紧要，
 * 取值时用 `asInt()` 复刻 `int()` 的截断语义）。
 */
sealed class Json {
    class Obj(val map: LinkedHashMap<String, Json> = LinkedHashMap()) : Json() {
        operator fun get(key: String): Json? = map[key]
        operator fun set(key: String, value: Json) { map[key] = value }
        fun has(key: String) = map.containsKey(key)
        val size get() = map.size
    }

    class Arr(val items: MutableList<Json> = mutableListOf()) : Json() {
        operator fun get(i: Int): Json? = items.getOrNull(i)
        val size get() = items.size
        fun toIntList(): List<Int> = items.map { it.asInt() }
    }

    class Str(val value: String) : Json()
    class Num(val value: Double, val isInt: Boolean = false) : Json()
    class Bool(val value: Boolean) : Json()
    object Null : Json()

    // ---- 取值（复刻 Python 的鸭子类型） ----
    fun asString(): String = when (this) {
        is Str -> value
        is Num -> if (isInt) value.toLong().toString() else value.toString()
        is Bool -> if (value) "True" else "False"
        else -> ""
    }

    fun asDoubleOrNull(): Double? = when (this) {
        is Num -> value
        is Bool -> if (value) 1.0 else 0.0
        is Str -> value.trim().toDoubleOrNull()
        else -> null
    }

    fun asInt(): Int = asDoubleOrNull()?.toInt() ?: 0

    fun asBool(): Boolean = when (this) {
        is Bool -> value
        is Num -> value != 0.0
        is Str -> value.isNotEmpty()
        else -> false
    }

    fun isNum(): Boolean = this is Num
    fun isStr(): Boolean = this is Str
    fun isArr(): Boolean = this is Arr
    fun isObj(): Boolean = this is Obj

    companion object {
        fun parse(text: String): Json {
            val p = Parser(text)
            p.skipWs()
            val v = p.value()
            p.skipWs()
            if (!p.eof()) throw SheetError("JSON 解析失败: 多余内容 @${p.pos}")
            return v
        }

        fun parseOrNull(text: String): Json? = try { parse(text) } catch (_: Exception) { null }
    }
}

private class Parser(val s: String) {
    var pos = 0
    fun eof() = pos >= s.length
    fun skipWs() {
        while (pos < s.length && s[pos].let { it == ' ' || it == '\t' || it == '\n' || it == '\r' }) pos++
    }

    fun value(): Json {
        skipWs()
        if (eof()) throw SheetError("JSON 解析失败: 意外结束")
        return when (s[pos]) {
            '{' -> obj()
            '[' -> arr()
            '"' -> Json.Str(string())
            't' -> { expect("true"); Json.Bool(true) }
            'f' -> { expect("false"); Json.Bool(false) }
            'n' -> { expect("null"); Json.Null }
            else -> number()
        }
    }

    private fun expect(word: String) {
        if (!s.startsWith(word, pos)) throw SheetError("JSON 解析失败: 期望 $word @$pos")
        pos += word.length
    }

    private fun obj(): Json.Obj {
        val out = Json.Obj()
        pos++ // {
        skipWs()
        if (pos < s.length && s[pos] == '}') { pos++; return out }
        while (true) {
            skipWs()
            val k = string()
            skipWs()
            if (pos >= s.length || s[pos] != ':') throw SheetError("JSON 解析失败: 缺冒号 @$pos")
            pos++
            out.map[k] = value()
            skipWs()
            if (pos >= s.length) throw SheetError("JSON 解析失败: 对象未闭合")
            when (s[pos]) {
                ',' -> pos++
                '}' -> { pos++; return out }
                else -> throw SheetError("JSON 解析失败: 对象内意外字符 '${s[pos]}' @$pos")
            }
        }
    }

    private fun arr(): Json.Arr {
        val out = Json.Arr()
        pos++ // [
        skipWs()
        if (pos < s.length && s[pos] == ']') { pos++; return out }
        while (true) {
            out.items.add(value())
            skipWs()
            if (pos >= s.length) throw SheetError("JSON 解析失败: 数组未闭合")
            when (s[pos]) {
                ',' -> pos++
                ']' -> { pos++; return out }
                else -> throw SheetError("JSON 解析失败: 数组内意外字符 '${s[pos]}' @$pos")
            }
        }
    }

    private fun string(): String {
        if (s[pos] != '"') throw SheetError("JSON 解析失败: 期望字符串 @$pos")
        pos++
        val sb = StringBuilder()
        while (true) {
            if (pos >= s.length) throw SheetError("JSON 解析失败: 字符串未闭合")
            val c = s[pos++]
            when {
                c == '"' -> return sb.toString()
                c == '\\' -> {
                    if (pos >= s.length) throw SheetError("JSON 解析失败: 转义未结束")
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
                            if (pos + 4 > s.length) throw SheetError("JSON 解析失败: \\u 不完整")
                            val hex = s.substring(pos, pos + 4)
                            pos += 4
                            sb.append(hex.toInt(16).toChar())
                        }
                        else -> throw SheetError("JSON 解析失败: 未知转义 \\$e")
                    }
                }
                else -> sb.append(c)
            }
        }
    }

    private fun number(): Json {
        val start = pos
        if (pos < s.length && (s[pos] == '-' || s[pos] == '+')) pos++
        var isInt = true
        while (pos < s.length) {
            val c = s[pos]
            if (c in '0'..'9') { pos++ }
            else if (c == '.') { isInt = false; pos++ }
            else if (c == 'e' || c == 'E') { isInt = false; pos++
                if (pos < s.length && (s[pos] == '-' || s[pos] == '+')) pos++
            } else break
        }
        if (pos == start) throw SheetError("JSON 解析失败: 意外字符 '${s[start]}' @$start")
        val text = s.substring(start, pos)
        val d = text.toDoubleOrNull() ?: throw SheetError("JSON 解析失败: 非法数字 $text")
        return Json.Num(d, isInt)
    }
}
