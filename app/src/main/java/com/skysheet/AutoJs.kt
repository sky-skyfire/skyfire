package com.skysheet

/**
 * AutoJs 自动弹琴脚本（.js）
 *
 * 这类脚本本质是「用坐标点屏幕」，但音符就藏在调用序列里，可以完整还原成谱面：
 *
 *     function c4() {press(x[0], y[0], 35); sum = sum + 35}
 *     function t1() {while (s != 1) {sleep(100)}; sleep((time - sum) / speedControl); sum = 0}
 *     c4(); t1(); d4(); t1(); ...
 *
 * 支持的变体：
 * * 音符函数名三套：`c4..c6`（音名）、`A1..C5`（行列）、`A1..A7,B1..B7,C1`（7 列宽布局）
 * * 间隔写法三套：`function tN(){sleep(EXPR)}`、行内 `sleep(300/s)`、`function Y2(){sleep(two)}`
 * * 间隔可能是数组下标：`sleep(wait[2])` where `var wait=[240000/speed, ...]`
 * * `sum` 是运行时的累积按压时长，间隔会 `(time - sum)` 补足到整拍
 * * 扁平脚本：通篇只有 `press(x, y, d)` / `gestures(...)` + `sleep(ms)`
 * * sojson v4 混淆：`['sojson.v4']...Function("<数字字母串>")`
 */
object AutoJs {
    const val NUM = "-?\\d+(?:\\.\\d+)?"

    private val CALL_RE = uregex("([A-Za-z_]${W}*)${WS}*\\(")
    private val FUNC_RE = uregex("function${WS}+(${W}+)${WS}*\\([^)]*\\)${WS}*")
    private val OBF_RE = uregex("\"[\\dA-Za-z]{60,}\"")
    private val DIGITS_RE = uregex("[0-9]+")
    private val SEQUENCE_NOTE_RE = uregex("[A-Ca-g][0-9]{1,2}${WS}*\\(")
    private val NUM_RE = uregex("^-?[0-9]+(?:\\.[0-9]+)?$")
    private val ARRAY_ITEM_RE = uregex("([A-Za-z_]${W}*)${WS}*\\[${WS}*([0-9]+)${WS}*\\]")
    private val IDENT_RE = uregex("[A-Za-z_]${W}*")
    private val ARITH_RE = uregex("^[\\d\\.\\+\\-\\*/\\(\\)\\s]+$")
    private val COMMENT_RE = uregex("//[^\\n]*")
    private val MATH_RE = uregex("(?<!${W})Math\\.${W}+\\(")
    private val VAR_RE = uregex("(?:var${WS}+|let${WS}+|const${WS}+)?(${W}+)${WS}*=${WS}*([^;\\n{}]{1,120})")
    private val ARR_RE = uregex("(?:var${WS}+|let${WS}+|const${WS}+)?(${W}+)${WS}*=${WS}*\\[([^\\[\\]]{1,400})\\]")
    private val ARR_ITEM_OK_RE = uregex("^[${W}\\.${WS}\\+\\-\\*/\\(\\)]+$")
    private val X_DECL_RE = uregex("(?<!${W})x${WS}*=${WS}*\\[([^\\]]*)\\]")
    private val PRESS_RE = uregex("press${WS}*\\(${WS}*([^,]+),${WS}*([^,)]+)")
    private val PRESS_MS_RE = uregex("press${WS}*\\([^,]+${WS}*,[^,]+${WS}*,${WS}*([0-9]+(?:\\.[0-9]+)?)")
    private val XIDX_RE = uregex("(?<!${W})x${WS}*\\[([0-9]+)\\]")
    private val YIDX_RE = uregex("(?<!${W})y${WS}*\\[([0-9]+)\\]")
    private val ROWCOL_RE = uregex("([A-C])([1-7])")
    private val JIANPU_RE = uregex("[a-z][0-9]")
    private val PER_ROW7_RE = uregex("[A-C][67]")
    private val FUNC_PARAMS_RE = uregex("function${WS}+${W}+${WS}*\\(([^)]*)\\)")
    private val LIST_DECL_RE = uregex("(?<!${W})list${WS}*=${WS}*\\[")
    private val LIST_ITEM_RE = uregex("""\[\s*\[([0-9,\s]+)\]\s*,\s*([^,]+?)\s*,\s*([^\]]+?)\s*\]""")

    data class Call(val pos: Int, val name: String, val args: String)

    /** 按出现顺序返回调用及其参数。括号配平，能处理 sleep((a-b)/c)。 */
    fun calls(text: String): List<Call> {
        val out = ArrayList<Call>()
        for (m in CALL_RE.findAll(text)) {
            val i = m.range.last          // '(' 的位置
            var depth = 0
            var k = i
            while (k < text.length) {
                val c = text[k]
                if (c == '(') depth++
                else if (c == ')') { depth--; if (depth == 0) break }
                k++
            }
            val end = if (k > text.length) text.length else k
            out.add(Call(m.range.first, m.groupValues[1], text.substring(minOf(i + 1, text.length), minOf(end, text.length))))
        }
        return out
    }

    data class Block(val name: String, val start: Int, val end: Int, val body: String)

    /** 兼容 function f(){...} 与 function f() stmt; */
    fun jsBlocks(text: String): List<Block> {
        val out = ArrayList<Block>()
        for (m in FUNC_RE.findAll(text)) {
            val i = m.range.last + 1
            if (i < text.length && text[i] == '{') {
                var depth = 0
                var j = i
                while (j < text.length) {
                    if (text[j] == '{') depth++
                    else if (text[j] == '}') { depth--; if (depth == 0) break }
                    j++
                }
                out.add(Block(m.groupValues[1], m.range.first, j + 1, text.substring(minOf(i + 1, text.length), minOf(j, text.length))))
            } else {
                var j = text.indexOf(';', i)
                if (j == -1) j = text.length
                out.add(Block(m.groupValues[1], m.range.first, j + 1, text.substring(minOf(i, text.length), j)))
            }
        }
        return out
    }

    /** sojson v4：取最长的数字字母串，按非数字切分后 chr 拼回。 */
    fun deobfuscate(text: String): String? {
        val m = OBF_RE.find(text) ?: return null
        val raw = m.value.substring(1, m.value.length - 1)
        val sb = StringBuilder()
        for (d in DIGITS_RE.findAll(raw)) {
            val cp = d.value.toIntOrNull() ?: return null
            if (cp < 0 || cp > 0x10FFFF) return null
            sb.appendCodePoint(cp)
        }
        val src = sb.toString()
        if (src.isEmpty()) return null
        for (c in src.take(200)) if (c.code < 9) return null
        return src
    }

    fun detect(text: String): Boolean {
        val head = text.trimStart('\uFEFF').trimStart()
        if (head.take(400).contains("sojson")) {          // sojson 混淆：先解再判断
            val src = deobfuscate(head) ?: return false
            return src.contains("press") || src.contains("sleep")
        }
        if (head.startsWith("[") || head.startsWith("{")) return false   // 真 JSON
        if ((head.contains("press(") || head.contains("press (")) && head.contains("sleep(")) return true
        // 「乐谱转 js 专有模板」：没有 press()，音符在 list 数组里，靠 gestures 按
        return head.contains("sleep(") && head.contains("gestures") && LIST_DECL_RE.containsMatchIn(head)
    }

    // ----------------------------------------------------------------------- //
    // 音名 / 坐标 -> 键位
    // ----------------------------------------------------------------------- //
    /** c4..c6 或 A1..C5 / A1..C1。大小写有意义：A4 是行列，a4 是音名。 */
    fun nameToIndex(name: String, perRow: Int = 5): Int? {
        if (name.isEmpty()) return null
        if (name[0].isLowerCase()) {
            val i = NOTE_NAMES.indexOf(name)
            return if (i >= 0) i else null
        }
        val m = ROWCOL_RE.find(name) ?: return null
        if (m.range.first != 0 || m.range.last != name.length - 1) return null
        val row = m.groupValues[1][0] - 'A'
        val col = m.groupValues[2].toInt() - 1
        return if (col < perRow) row * perRow + col else null
    }

    private fun cluster(values: List<Double>, tol: Double): List<Double> {
        val groups = ArrayList<MutableList<Double>>()
        for (v in values.sorted()) {
            if (groups.isNotEmpty() && v - groups.last().last() <= tol) groups.last().add(v)
            else groups.add(mutableListOf(v))
        }
        return groups.map { g -> g.sum() / g.size }
    }

    // ----------------------------------------------------------------------- //
    // 表达式求值（只做四则运算，安全）
    // ----------------------------------------------------------------------- //
    class Env(text: String) {
        val rhsNum = LinkedHashMap<String, String>()
        val rhsExpr = LinkedHashMap<String, String>()
        val arrays = LinkedHashMap<String, List<String>>()
        private val cache = HashMap<String, Double?>()
        var sum: Double = 0.0

        init {
            for (m in VAR_RE.findAll(text)) {
                val k = m.groupValues[1]
                var v = m.groupValues[2].trim()
                if (v.startsWith("=") || v.startsWith(">")) continue
                // `let t0 = 25,//默认间隔-`：右值被逗号和注释污染，先剪干净
                v = v.replace(Regex("//[^\n]*"), "").substringBefore(",").trim()
                if (v.isEmpty()) continue
                if (NUM_RE.matches(v)) {
                    if (!rhsNum.containsKey(k)) rhsNum[k] = v
                } else {
                    if (!rhsExpr.containsKey(k)) rhsExpr[k] = v
                }
            }
            for (m in ARR_RE.findAll(text)) {
                val items = m.groupValues[2].split(",").map { it.trim() }.filter { it.isNotEmpty() }
                if (items.isNotEmpty() && items.all { ARR_ITEM_OK_RE.matches(it) }) {
                    if (!arrays.containsKey(m.groupValues[1])) arrays[m.groupValues[1]] = items
                }
            }
        }

        fun resolve(name: String, depth: Int = 0): Double? {
            if (cache.containsKey(name)) return cache[name]
            if (depth > 6) return null
            val expr = rhsNum[name] ?: rhsExpr[name] ?: return null
            cache[name] = null
            val value = eval(expr, depth + 1)
            cache[name] = value
            return value
        }

        fun arrayItem(name: String, index: Int): Double? {
            val items = arrays[name] ?: return null
            if (index < 0 || index >= items.size) return null
            return eval(items[index])
        }

        fun lookup(name: String): Double? {
            if (name == "sum") return sum
            val v = resolve(name)
            if (v == null && name in setOf("s", "speedControl", "zt", "jp", "speed")) return 1.0
            return v
        }

        fun eval(exprIn: String, depth: Int = 0): Double? {
            var e = COMMENT_RE.replace(exprIn, "")
            e = MATH_RE.replace(e, "(")
            for (round in 0 until 4) {                      // 数组下标
                val hit = ARRAY_ITEM_RE.find(e) ?: break
                val v = arrayItem(hit.groupValues[1], hit.groupValues[2].toInt()) ?: break
                e = e.substring(0, hit.range.first) + numRepr(v) + e.substring(hit.range.last + 1)
            }
            for (round in 0 until 6) {                      // 变量替换
                val ids = LinkedHashSet<String>()
                for (m in IDENT_RE.findAll(e)) ids.add(m.value)
                if (ids.isEmpty()) break
                var ok = true
                for (name in ids) {
                    val v = lookup(name)
                    if (v == null) { ok = false; continue }
                    e = Regex("(?<!${W})" + Regex.escape(name) + "(?!${W})").replace(e, numRepr(v))
                }
                if (ok) break
            }
            val t = e.trim { isPySpace(it) }
            if (t.isEmpty() || !ARITH_RE.matches(t)) return null
            return try { Arith(t).parse() } catch (_: Exception) { null }
        }
    }

    /** Python repr(float(v)) 的近似：整数补 .0，其余交给 Double.toString（含 E 的自然被算术校验挡掉） */
    private fun numRepr(v: Double): String =
        if (!v.isNaN() && !v.isInfinite() && v == Math.floor(v) && kotlin.math.abs(v) < 1e16)
            String.format(java.util.Locale.ROOT, "%.1f", v)
        else v.toString()

    /** 四则运算递归下降（替代 Python 的 eval，安全且行为一致） */
    private class Arith(private val s: String) {
        private var i = 0
        fun parse(): Double {
            val v = expr(); skip()
            if (i < s.length) throw IllegalArgumentException("多余字符")
            return v
        }
        private fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
        private fun expr(): Double {
            var v = term()
            while (true) {
                skip()
                if (i < s.length && (s[i] == '+' || s[i] == '-')) {
                    val op = s[i++]; val r = term()
                    v = if (op == '+') v + r else v - r
                } else return v
            }
        }
        private fun term(): Double {
            var v = unary()
            while (true) {
                skip()
                if (i < s.length && (s[i] == '*' || s[i] == '/')) {
                    val op = s[i++]; val r = unary()
                    if (op == '*') v *= r else { if (r == 0.0) throw ArithmeticException(); v /= r }
                } else return v
            }
        }
        private fun unary(): Double {
            skip()
            if (i < s.length && s[i] == '-') { i++; return -unary() }
            if (i < s.length && s[i] == '+') { i++; return unary() }
            return atom()
        }
        private fun atom(): Double {
            skip()
            if (i < s.length && s[i] == '(') {
                i++; val v = expr(); skip()
                if (i >= s.length || s[i] != ')') throw IllegalArgumentException("缺右括号")
                i++; return v
            }
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (st == i) throw IllegalArgumentException("缺数字")
            return s.substring(st, i).toDouble()
        }
    }

    // ----------------------------------------------------------------------- //
    // 解析主体
    // ----------------------------------------------------------------------- //
    /** 简谱命名（低音1..7 / 中音1..7 / 高音1）用小写字母+数字1..7；出现 1/2/3/7 就不是音名了 */
    private fun jianpuMode(names: List<String>): Boolean {
        for (name in names) {
            if (name.isNotEmpty() && name[0].isLowerCase() && JIANPU_RE.matches(name) && name[1] !in "456")
                return true
        }
        return false
    }

    /** 返回 (最后定义的结束位置, 每行键数) */
    private fun parseFunctions(
        text: String, env: Env, noteIdx: MutableMap<String, Int>,
        gaps: MutableMap<String, String>, pressMs: MutableMap<String, Double>, ncol: Int,
        gapParams: MutableMap<String, List<String>> = mutableMapOf()
    ): Pair<Int, Int> {
        val blocks = jsBlocks(text)
        val perRow = if (blocks.any { PER_ROW7_RE.matches(it.name) }) 7 else 5

        val pressBlocks = blocks.mapNotNull { b ->
            val p = PRESS_RE.find(b.body) ?: null
            if (p != null) Triple(b.name, p, b.body) else null
        }
        val jianpu = jianpuMode(pressBlocks.map { it.first })

        var tail = 0
        var order = 0
        for ((name, blockStart, end, body) in blocks) {
            if (end > tail) tail = end
            val press = PRESS_RE.find(body)
            val sleeps = calls(body).filter { it.name == "sleep" }.map { it.args }
            if (press != null) {
                val mx = XIDX_RE.find(press.groupValues[1])
                val my = YIDX_RE.find(press.groupValues[2])
                if (mx != null && my != null) {                    // 坐标数组，最可靠
                    noteIdx[name] = my.groupValues[1].toInt() * ncol + mx.groupValues[1].toInt()
                } else {
                    val idx = if (jianpu) null else nameToIndex(name, perRow)
                    if (idx == null) {                             // 落回声明顺序（= 音高顺序）
                        noteIdx[name] = order
                        order++
                    } else noteIdx[name] = idx
                }
                val pa = PRESS_MS_RE.find(body)
                pressMs[name] = pa?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0
            } else if (sleeps.isNotEmpty()) {
                gaps[name] = sleeps.last()      // 最后一个才是时长（前面是暂停检测）
                // t(t){sleep(t)} 被 t(480) 调用：时长来自实参
                val ps = funcParams(text, blockStart)
                if (ps.isNotEmpty()) gapParams[name] = ps
            }
        }
        return Pair(tail, perRow)
    }

    /** 取 function 定义里的形参名（用于 t(t){sleep(t)} 这种参数化间隔函数） */
    private fun funcParams(text: String, start: Int): List<String> {
        val head = text.substring(start, minOf(start + 200, text.length))
        val m = FUNC_PARAMS_RE.find(head) ?: return emptyList()
        return m.groupValues[1].split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun runSequence(
        seq: String, env: Env, noteIdx: MutableMap<String, Int>,
        gaps: Map<String, String>, pressMs: Map<String, Double>, perRow: Int = 5,
        gapParams: Map<String, List<String>> = emptyMap()
    ): List<Pair<Double, Int>> {
        val notes = ArrayList<Pair<Double, Int>>()
        var t = 0.0
        var beat = 0.0
        val pending = ArrayList<Int>()

        fun flush() { for (idx in pending) notes.add(Pair(beat, idx)); pending.clear() }

        for (c in calls(seq)) {
            val name = c.name
            if (!noteIdx.containsKey(name) && !gaps.containsKey(name)) {
                val idx = nameToIndex(name, perRow)      // 序列里直接写音名、但没定义函数
                if (idx != null) noteIdx[name] = idx
            }
            if (noteIdx.containsKey(name)) {
                pending.add(noteIdx[name]!!)
                val p = pressMs[name] ?: 1.0
                t += p
                env.sum += p
            } else if (gaps.containsKey(name) || name == "sleep") {
                flush()
                var expr = gaps[name] ?: c.args
                val ps = gapParams[name]
                if (ps != null && ps.isNotEmpty()) {          // t(t){sleep(t)} 被 t(480) 调用
                    val argv = c.args.split(",").map { it.trim() }
                    for (i in ps.indices) {
                        if (i < argv.size)
                            expr = Regex("(?<![\\p{L}\\p{N}_])" + Regex.escape(ps[i]) + "(?![\\p{L}\\p{N}_])")
                                .replace(expr, "(" + argv[i] + ")")
                    }
                }
                val value = env.eval(expr)
                if (value != null && value != 0.0) t += value
                beat = t
                env.sum = 0.0
            }
        }
        flush()
        return notes
    }

    /** 无函数脚本：从坐标聚类反推键位。 */
    private fun parseFlat(text: String, env: Env): List<Pair<Double, Int>> {
        val points = ArrayList<Pair<Double, Double>>()
        val allCalls = calls(text)
        for (c in allCalls) {
            if (c.name == "press") {
                val nums = DIGITS_NUM_RE.findAll(c.args).map { it.value }.toList()
                if (nums.size >= 2) points.add(Pair(nums[0].toDouble(), nums[1].toDouble()))
            } else if (c.name == "gestures") {
                for (seg in GESTURE_RE.findAll(c.args)) {
                    points.add(Pair(seg.groupValues[2].toDouble(), seg.groupValues[3].toDouble()))
                }
            }
        }
        if (points.isEmpty()) return emptyList()

        var best: Triple<List<Double>, List<Double>, Double>? = null
        for (tol in listOf(30.0, 45.0, 60.0, 80.0, 100.0, 130.0, 170.0, 220.0)) {
            val cols = cluster(points.map { it.first }, tol)
            val rows = cluster(points.map { it.second }, tol)
            if (cols.size <= 7 && rows.size <= 3) {
                best = Triple(cols, rows, tol)
                if (rows.size == 3 && (cols.size == 5 || cols.size == 7)) break
            }
        }
        val (cols, rows, tol) = best ?: return emptyList()
        val ncol = cols.size

        fun indexOf(x: Double, y: Double): Int? {
            var ci = 0
            for (i in cols.indices) if (kotlin.math.abs(cols[i] - x) < kotlin.math.abs(cols[ci] - x)) ci = i
            var ri = 0
            for (i in rows.indices) if (kotlin.math.abs(rows[i] - y) < kotlin.math.abs(rows[ri] - y)) ri = i
            if (kotlin.math.abs(cols[ci] - x) > tol * 1.5 || kotlin.math.abs(rows[ri] - y) > tol * 1.5) return null
            return ri * ncol + ci
        }

        val notes = ArrayList<Pair<Double, Int>>()
        var t = 0.0
        var beat = 0.0
        val pending = ArrayList<Int>()
        fun flush() { for (idx in pending) notes.add(Pair(beat, idx)); pending.clear() }

        for (c in allCalls) {
            if (c.name == "press") {
                val nums = DIGITS_NUM_RE.findAll(c.args).map { it.value }.toList()
                if (nums.size >= 2) {
                    indexOf(nums[0].toDouble(), nums[1].toDouble())?.let { pending.add(it) }
                    val d = if (nums.size > 2) nums[2].toDouble() else 1.0
                    t += d
                }
            } else if (c.name == "gestures") {
                var dur = 0.0
                for (seg in GESTURE_RE.findAll(c.args)) {
                    dur = maxOf(dur, seg.groupValues[1].toDouble())
                    indexOf(seg.groupValues[2].toDouble(), seg.groupValues[3].toDouble())?.let { pending.add(it) }
                }
                t += if (dur == 0.0) 1.0 else dur
            } else if (c.name == "sleep") {
                flush()
                val value = env.eval(c.args)
                if (value != null && value != 0.0) t += value
                beat = t
            }
        }
        flush()
        return notes
    }

    /**
     * 「乐谱转 js 专有模板」：没有 press()，音符在 list 数组里
     *
     *     let t0 = 449, t1 = 225, t2 = 898, pT = 35;
     *     list = [ [[6],pT,t0], [[3],pT,t0], [[6,8],pT,t0], ... ]
     *     function pre(item){ ...; sleepTime = item[2]-item[1]>0 ? item[2]-item[1] : 0 }
     *
     * 每个条目 = [琴键(1 起), 按压 ms, 整步 ms]，走一步是 item[2]。
     */
    private fun parseListTemplate(text: String, env: Env): List<Pair<Double, Int>> {
        val decl = LIST_DECL_RE.find(text) ?: return emptyList()
        val start = text.indexOf('[', decl.range.first)
        if (start < 0) return emptyList()
        var depth = 0
        var i = start
        while (i < text.length) {
            if (text[i] == '[') depth++
            else if (text[i] == ']') { depth--; if (depth == 0) break }
            i++
        }
        if (i > text.length) return emptyList()
        val body = text.substring(start + 1, i)

        // t0 这种变量的右值常写成 `449,//默认间隔-`（声明列表），要先剪掉逗号和注释
        fun value(exprRaw: String): Double? {
            var e = exprRaw.trim()
            val raw = env.rhsNum[e] ?: env.rhsExpr[e]
            if (raw != null) e = COMMENT_RE.replace(raw, "").split(",")[0].trim()
            return env.eval(e)
        }

        val events = ArrayList<Pair<Double, Int>>()
        var t = 0.0
        for (m in LIST_ITEM_RE.findAll(body)) {
            val dt = try { value(m.groupValues[3]) } catch (_: Exception) { null }
            for (k in m.groupValues[1].split(",")) {
                val v = k.trim().toIntOrNull() ?: continue
                val idx = v - 1                       // 模板里琴键从 1 开始编号
                if (idx in 0..20) events.add(Pair(t, idx))     // 7 列 × 3 排 = 21 键
            }
            t += dt ?: 0.0
        }
        return events
    }

    /**
     * 把已知的音符/间隔函数体挖掉，剩下的文本就是调用序列。
     *
     * 比「取最后一个函数定义之后」稳：有些脚本把 UI 代码（悬浮窗、进度条）写在序列后面，
     * 那些函数的结束位置会把整段序列吞掉。
     */
    private fun sequenceText(src: String, noteIdx: Map<String, Int>, gaps: Map<String, String>): String {
        val spans = jsBlocks(src)
            .filter { it.name in noteIdx || it.name in gaps }
            .map { it.start to it.end }
            .sortedBy { it.first }
        val merged = ArrayList<Pair<Int, Int>>()
        for ((a, b) in spans) {
            val last = merged.lastOrNull()
            if (last != null && a <= last.second) {
                merged[merged.size - 1] = last.first to maxOf(last.second, b)
            } else {
                merged.add(a to b)
            }
        }
        val sb = StringBuilder(src.length)
        var pos = 0
        for ((a, b) in merged) {
            if (a > pos) sb.append(src, pos, a)
            pos = maxOf(pos, b)
        }
        sb.append(src, minOf(pos, src.length), src.length)
        return sb.toString()
    }

    fun parse(text: String, filename: String = ""): List<Song> {
        var src = text.replace("\r\n", "\n").replace('\r', '\n')
        var payload: String? = null
        if (src.contains("sojson") || (!src.contains("press") && !src.contains("sleep"))) {
            val decoded = deobfuscate(src)
            if (decoded != null &&
                (decoded.contains("press") || decoded.contains("sleep") ||
                    decoded.contains("function") || SEQUENCE_NOTE_RE.containsMatchIn(decoded))
            ) {
                if (src.contains("function") && src.contains("press")) payload = decoded  // 外层有函数定义
                else src = decoded                                                    // 整份都在 payload 里
            }
        }

        val scan = if (payload != null) "$src\n$payload" else src
        val env = Env(scan)

        val xs = X_DECL_RE.find(src)
        val ncol = xs?.groupValues?.get(1)?.split(",")?.size ?: 5

        val noteIdx = LinkedHashMap<String, Int>()
        val gaps = LinkedHashMap<String, String>()
        val pressMs = LinkedHashMap<String, Double>()
        val gapParams = LinkedHashMap<String, List<String>>()
        val (tail, perRow) = parseFunctions(scan, env, noteIdx, gaps, pressMs, ncol, gapParams)

        var events: List<Pair<Double, Int>>
        if (noteIdx.isNotEmpty()) {
            val seq = if (payload != null) {
                val innerTail = jsBlocks(payload).map { it.end }.maxOrNull() ?: 0
                payload.substring(minOf(innerTail, payload.length))
            } else src.substring(minOf(tail, src.length))
            events = runSequence(seq, env, noteIdx, gaps, pressMs, perRow, gapParams)
            if (events.isEmpty() && payload == null) {      // 序列可能夹在 UI 代码之前
                events = runSequence(sequenceText(src, noteIdx, gaps), env, noteIdx, gaps, pressMs, perRow, gapParams)
            }
        } else {
            events = parseFlat(scan, env)
        }

        val allEvents = if (events.isEmpty()) parseListTemplate(scan, env) else events
        if (allEvents.isEmpty()) throw SheetError("脚本里没解析到音符（可能不是琴谱脚本）")

        val fitted = fit(allEvents)
        var pitch = 0
        val finalNotes = ArrayList<Note>(fitted.notes.size)
        for (n in fitted.notes) {
            if (n.idx >= 15) {                       // 7 列 × 3 排：第 3 排落到第 2 层
                pitch = 7
                finalNotes.add(Note.of(n.time, n.idx - 15, 2))
            } else {
                finalNotes.add(n)
            }
        }
        val song = Song(
            name = cleanName(filename), author = "", transcribedBy = "", isComposed = true,
            bpm = fitted.bpm, bitsPerPage = 16, pitchLevel = pitch,
            notes = finalNotes, source = "autojs"
        )
        if (fitted.maxError > fitted.slot * 0.25) {
            song.warnings.add(String.format(java.util.Locale.ROOT,
                "时间轴对齐误差 %.0fms（格 %dms）", fitted.maxError, fitted.slot))
        }
        return listOf(song)
    }

    private val DIGITS_NUM_RE = uregex(NUM)
    private val GESTURE_RE = uregex("\\[\\s*($NUM)\\s*,\\s*\\[\\s*($NUM)\\s*,\\s*($NUM)")
}
