package com.skyfire.piano.core.sheet

import com.skyfire.piano.core.json.MiniJson

/** 键位方案：14 / 15 / 21 键，对应光遇里 2×7、3×5、3×7 的琴键排布。 */
enum class KeyRows(val keyCount: Int, val rows: Int, val cols: Int) {
    K14(14, 2, 7),
    K15(15, 3, 5),
    K21(21, 3, 7);

    companion object {
        fun of(keyCount: Int): KeyRows? = entries.firstOrNull { it.keyCount == keyCount }
        fun byName(name: String?): KeyRows? = when (name?.trim()?.uppercase()) {
            "14", "K14" -> K14
            "15", "K15" -> K15
            "21", "K21" -> K21
            else -> null
        }
    }
}

/** 谱面里 key 字段的两种写法：扁平索引（`1Key13`）与行列（`2Key4`）。 */
enum class KeyMapping { AUTO, FLAT, ROW_MAJOR }

data class Note(
    val timeMs: Long,
    val key: Int,
    /**
     * 声部角色：0=伴奏，1=主旋律，2=和声。
     *
     * Sky Studio 的 `songNotes` 没有这个字段；导入时如果整首都没有显式角色，
     * 由 [VoiceSplit] 按「同刻最低音=伴奏、最高音=主旋律、中间=和声」推断。
     * 编辑器写出的 JSON 会带 `"voice"`，重进曲库时保留。
     */
    val role: Int = VoiceRole.MELODY,
    /** 显式时长（毫秒）；0 = 沿用延音档和相邻音推算。 */
    val durationMs: Int = 0,
)

/** 声部角色常量；与编辑器三层、预览配色共用。 */
object VoiceRole {
    const val ACCOMPANIMENT = 0
    const val MELODY = 1
    const val HARMONY = 2

    fun name(role: Int): String = when (role) {
        ACCOMPANIMENT -> "伴奏"
        HARMONY -> "和声"
        else -> "主旋律"
    }
}

/** 超出当前键数时的处理方式。 */
object OutOfRangeMode {
    const val SKIP = "skip"
    const val FOLD = "fold"
    const val NEAREST = "nearest"

    /** 光遇 14/15/21 键都是 C 大调自然音，往低一个八度折 = 减 7 个音级。 */
    const val OCTAVE_KEYS = 7
}

/**
 * 声部推断：只对「没有任何显式角色」的谱面生效。
 *
 * 同一时刻的一组音按音高排序：最低音是伴奏，最高音是主旋律，中间是和声。
 * 单音一律算主旋律。这个规则不比人工分轨准，但比「全部同色」有用，
 * 而且不会覆盖编辑器写出的显式 `voice`。
 */
object VoiceSplit {
    fun ensure(notes: List<Note>): List<Note> {
        if (notes.isEmpty()) return notes
        if (notes.any { it.role in 0..2 }) {
            return notes.map { if (it.role in 0..2) it else it.copy(role = VoiceRole.MELODY) }
        }
        val out = notes.toMutableList()
        val groups = LinkedHashMap<Long, MutableList<Int>>()
        for (i in notes.indices) groups.getOrPut(notes[i].timeMs) { ArrayList() }.add(i)
        for (indices in groups.values) {
            if (indices.size == 1) {
                out[indices[0]] = out[indices[0]].copy(role = VoiceRole.MELODY)
                continue
            }
            val sorted = indices.sortedBy { notes[it].key }
            val minKey = notes[sorted.first()].key
            val maxKey = notes[sorted.last()].key
            for (i in sorted) {
                val role = when {
                    minKey != maxKey && notes[i].key == minKey -> VoiceRole.ACCOMPANIMENT
                    minKey != maxKey && notes[i].key == maxKey -> VoiceRole.MELODY
                    else -> VoiceRole.HARMONY
                }
                out[i] = out[i].copy(role = role)
            }
        }
        return out
    }
}

data class Sheet(
    val title: String,
    val bpm: Double,
    val notes: List<Note>,
    /** 实际采用的映射方式（AUTO 会被解析成具体的一种）。 */
    val mapping: KeyMapping,
    val layout: KeyRows,
    /** 落在键位范围外被丢弃的音符数。 */
    val dropped: Int,
    /** 谱面里用到的最大音高索引。 */
    val maxIndex: Int,
    /** 来源文件路径（列表用）。 */
    val path: String = "",
    /** 实际参与映射的键数；自定义键盘方案可以不是 14/15/21。 */
    val keyCount: Int = layout.keyCount,
    /** 行优先映射的列数。 */
    val cols: Int = layout.cols,
    /** 谱面超出当前键数时的提示；只提示，不阻止打开/播放。 */
    val warning: String? = null,
    /** 被折八度/夹到最近键的音符数（预览和列表可以显示）。 */
    val folded: Int = 0,
){
    val noteCount: Int get() = notes.size

    /** 最后一个音的结束时间（显式时长会算进去）。 */
    val durationMs: Long
        get() = notes.maxOfOrNull { it.timeMs + it.durationMs.coerceAtLeast(0) } ?: 0L

    fun roleCount(role: Int): Int = notes.count { it.role == role }

    /** 只看某些声部；用于预览图例和演奏前过滤。 */
    fun withRoles(roles: Set<Int>): Sheet =
        if (roles.size >= 3) this else copy(notes = notes.filter { it.role in roles })

    /**
     * 装进目标键数：装不下的音按 [outOfRange] 处理，只返回 warning，不抛异常。
     * 这是「谱面需要更多键时只提示、不禁止」的统一入口，主界面和悬浮窗都走这里。
     *
     * `fold` 对应小邓的 OCTAVE_FOLD：光遇 14/15/21 键是 C 大调自然音，
     * 超出一个八度就减 7 个音级折回去；折完还越界再按 nearest/skip 处理。
     */
    fun fitToKeys(
        targetCount: Int,
        targetCols: Int = cols,
        outOfRange: String = OutOfRangeMode.SKIP,
    ): Sheet {
        val kept = ArrayList<Note>(notes.size)
        var foldedCount = 0
        var skipped = 0
        for (n in notes) {
            var k = n.key
            var didFold = false
            if (k >= targetCount) {
                if (outOfRange == OutOfRangeMode.SKIP) {
                    skipped++
                    continue
                }
                var guard = 0
                while (k >= targetCount && guard++ < 8) {
                    k -= OutOfRangeMode.OCTAVE_KEYS
                    didFold = true
                }
                if (k < 0 || k >= targetCount) {
                    if (outOfRange == OutOfRangeMode.NEAREST) {
                        k = k.coerceIn(0, targetCount - 1)
                        didFold = true
                    } else {
                        skipped++
                        continue
                    }
                }
                if (didFold) foldedCount++
            }
            kept.add(if (k == n.key) n else n.copy(key = k))
        }
        val warning = when {
            foldedCount > 0 ->
                "有 $foldedCount 个超出键位的音符已折叠到低八度（原调可能变化）"
            dropped > 0 -> "谱面有 $dropped 个音符无法解析或超出 32 键范围，播放时会跳过"
            maxIndex >= targetCount ->
                "谱面需要 ${maxIndex + 1} 键，当前方案只有 $targetCount 键，超出的 $skipped 个音会跳过"
            else -> null
        }
        return copy(
            notes = kept,
            keyCount = targetCount,
            cols = targetCols,
            dropped = dropped + skipped,
            maxIndex = kept.maxOfOrNull { it.key } ?: 0,
            warning = warning,
            folded = folded + foldedCount,
        )
    }
}

class SheetFormatException(message: String) : RuntimeException(message)

/**
 * Sky Studio 谱面解析。纯函数：不碰文件系统，方便 JVM 单测。
 *
 * 真实格式：
 * ```json
 * [{ "bpm": 92, "songNotes": [ {"time": 0, "key": "1Key0"}, ... ] }]
 * ```
 * `bpm` 可能是字符串；顶层也可能是对象而不是数组（有些导出器会去掉外层数组）。
 */
object SheetParser {

    fun parse(
        text: String,
        layout: KeyRows,
        mapping: KeyMapping = KeyMapping.AUTO,
        title: String = "",
        path: String = "",
        keyCount: Int = layout.keyCount,
        cols: Int = layout.cols,
    ): Sheet {
        val cleaned = text.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) throw SheetFormatException("文件为空")

        val root = try {
            MiniJson.parse(cleaned)
        } catch (e: MiniJson.JsonException) {
            throw SheetFormatException("不是合法的 JSON：${e.message}")
        }

        val songObj: Map<String, Any?> = when (root) {
            is List<*> -> root.firstOrNull() as? Map<String, Any?>
                ?: throw SheetFormatException("谱面数组里没有歌曲对象")
            is Map<*, *> -> @Suppress("UNCHECKED_CAST") (root as Map<String, Any?>)
            else -> throw SheetFormatException("未知的谱面结构")
        }

        val bpm = readBpm(songObj["bpm"])
        val rawNotes = songObj["songNotes"] as? List<*>
            ?: throw SheetFormatException("缺少 songNotes 字段")

        // 先把 key 解析成 (row, col)，再按映射方式定音高索引
        val origins = ArrayList<Triple<Long, Int, Int>>(rawNotes.size)
        val roles = ArrayList<Int>(rawNotes.size)
        val durs = ArrayList<Int>(rawNotes.size)
        var dropped = 0
        for (item in rawNotes) {
            val note = item as? Map<*, *> ?: continue
            val t = readTime(note["time"]) ?: continue
            val token = note["key"]?.toString()?.trim().orEmpty()
            val origin = parseKey(token)
            if (origin == null) {
                dropped++
                continue
            }
            origins.add(Triple(t, origin.first, origin.second))
            roles.add(readRole(note))
            durs.add(readDuration(note))
        }
        if (origins.isEmpty()) throw SheetFormatException("没有任何可用的音符")

        val resolved = resolveMapping(origins, layout, mapping, cols)
        val notes = ArrayList<Note>(origins.size)
        var maxIndex = 0
        for ((i, origin) in origins.withIndex()) {
            val (t, row, col) = origin
            val idx = when (resolved) {
                KeyMapping.ROW_MAJOR -> (row - 1) * cols + col
                else -> col
            }
            if (idx < 0 || idx >= keyCount) {
                dropped++
                continue
            }
            if (idx > maxIndex) maxIndex = idx
            notes.add(Note(t, idx, roles[i], durs[i]))
        }
        if (notes.isEmpty()) throw SheetFormatException("音符全部超出 $keyCount 键范围")
        val voiced = VoiceSplit.ensure(notes).sortedBy { it.timeMs }

        return Sheet(
            title = title.ifBlank { path.substringAfterLast('/').substringBeforeLast('.') },
            bpm = bpm,
            notes = voiced,
            mapping = resolved,
            layout = layout,
            dropped = dropped,
            maxIndex = maxIndex,
            path = path,
            keyCount = keyCount,
            cols = cols,
        )
    }

    /**
     * 兼容 `1Key0`、`Key5`、`7` 三种写法。
     *
     * 手写扫描而不是三条正则：这个函数每个音符都要跑一次，一万多首谱面是两千万次调用，
     * 正则的编译缓存 + 匹配开销在首次扫描里是实打实的大头。语义与正则版完全一致。
     */
    fun parseKey(token: String): Pair<Int, Int>? {
        val t = token.trim()
        val n = t.length
        if (n == 0) return null
        var i = 0
        var a = 0
        val aStart = i
        while (i < n) {
            val c = t[i]
            if (c < '0' || c > '9') break
            a = a * 10 + (c - '0')
            if (a > 1_000_000) return null
            i++
        }
        val hasA = i > aStart
        // 中间是 Key（大小写不敏感）
        if (i + 3 <= n &&
            (t[i] == 'K' || t[i] == 'k') &&
            (t[i + 1] == 'E' || t[i + 1] == 'e') &&
            (t[i + 2] == 'Y' || t[i + 2] == 'y')
        ) {
            i += 3
            var b = 0
            val bStart = i
            while (i < n) {
                val c = t[i]
                if (c < '0' || c > '9') return null
                b = b * 10 + (c - '0')
                if (b > 1_000_000) return null
                i++
            }
            if (i == bStart) return null
            return if (hasA) a to b else 1 to b
        }
        // 纯数字 = 扁平索引
        if (hasA && i == n) return 1 to a
        return null
    }

    /**
     * AUTO 判定：出现过第 2 行及以后 ⇒ 行优先；否则（全部写成 `1KeyN`）⇒ 扁平索引。
     * 两种写法在只用到第一行时结果相同，所以这个判据不会误伤。
     */
    fun resolveMapping(
        origins: List<Triple<Long, Int, Int>>,
        layout: KeyRows,
        requested: KeyMapping,
        cols: Int = layout.cols,
    ): KeyMapping {
        if (requested != KeyMapping.AUTO) return requested
        val maxRow = origins.maxOfOrNull { it.second } ?: 1
        val maxCol = origins.maxOfOrNull { it.third } ?: 0
        return when {
            maxRow > 1 -> KeyMapping.ROW_MAJOR
            maxCol >= cols -> KeyMapping.FLAT
            else -> KeyMapping.FLAT
        }
    }

    private fun readBpm(v: Any?): Double {
        val d = when (v) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> null
        } ?: return 120.0
        return if (d.isFinite() && d > 0.0) d else 120.0
    }

    private fun readTime(v: Any?): Long? = when (v) {
        is Number -> v.toLong()
        is String -> v.trim().toDoubleOrNull()?.toLong()
        else -> null
    }?.takeIf { it >= 0 }

    /** 显式声部：0/1/2；缺失或非法返回 -1，交给 VoiceSplit 推断。 */
    private fun readRole(note: Map<*, *>): Int {
        val v = note["voice"] ?: note["role"] ?: return -1
        val n = when (v) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull()
            else -> null
        } ?: return -1
        return if (n in 0..2) n else -1
    }

    /** 显式时长；0 表示没有写，播放时按延音档/相邻音推算。 */
    private fun readDuration(note: Map<*, *>): Int {
        val v = note["dur"] ?: note["duration"] ?: return 0
        val n = when (v) {
            is Number -> v.toInt()
            is String -> v.trim().toDoubleOrNull()?.toInt()
            else -> null
        } ?: return 0
        return n.coerceIn(1, MAX_EXPLICIT_DURATION_MS)
    }

    private const val MAX_EXPLICIT_DURATION_MS = 8000

    // ---------------- 只要元数据（列表用） ----------------

    /**
     * 列表页只需要 bpm / 音符数 / 时长 / 最大音高这四个数。
     * 走完整 [parse] 要为每个音符建一个 Map、一个 Triple、一个 Note ——
     * 一万多首谱面就是上千万个对象，首次扫描的大头就在这里。
     */
    fun meta(
        text: String,
        layout: KeyRows,
        mapping: KeyMapping = KeyMapping.AUTO,
        keyCount: Int = layout.keyCount,
        cols: Int = layout.cols,
    ): SheetMeta {
        fastMeta(text, layout, mapping, keyCount, cols)?.let { return it }
        // 结构不标准就走老路，正确性优先
        val s = parse(text, layout, mapping, keyCount = keyCount, cols = cols)
        return SheetMeta(s.bpm, s.noteCount, s.durationMs, s.maxIndex, s.mapping, s.dropped)
    }

    /** 音符缓冲：并行数组，避免每个音符一个对象 */
    private class NoteBuf {
        var times = LongArray(256)
        var rows = IntArray(256)
        var cols = IntArray(256)
        var n = 0
        var dropped = 0

        fun add(t: Long, row: Int, col: Int) {
            if (n == times.size) {
                val cap = n + (n shr 1) + 16
                times = times.copyOf(cap)
                rows = rows.copyOf(cap)
                cols = cols.copyOf(cap)
            }
            times[n] = t
            rows[n] = row
            cols[n] = col
            n++
        }

        fun maxRow(): Int {
            var m = 1
            for (i in 0 until n) if (rows[i] > m) m = rows[i]
            return m
        }
    }

    /**
     * 直接在文本上扫 `songNotes` 数组，不建 JSON 树。
     *
     * 遇到任何看不懂的结构（字段缺失、类型不对、截断）返回 null，交给 [parse] 兜底 ——
     * 这条快路径只覆盖「标准 Sky Studio 谱面」这一类绝大多数情况。
     */
    private fun fastMeta(
        text: String,
        layout: KeyRows,
        requested: KeyMapping,
        keyCount: Int,
        cols: Int,
    ): SheetMeta? {
        val t = if (text.isNotEmpty() && text[0] == '\uFEFF') text.substring(1) else text
        val at = t.indexOf("\"songNotes\"")
        if (at < 0) return null
        var p = t.indexOf('[', at)
        if (p < 0) return null
        val bpm = fastBpm(t, at)
        val buf = NoteBuf()
        p++
        while (true) {
            while (p < t.length && (isWs(t[p]) || t[p] == ',')) p++
            if (p >= t.length) return null
            if (t[p] == ']') break
            if (t[p] != '{') return null
            val end = objectEnd(t, p) ?: return null
            val timeSpan = fieldSpan(t, p + 1, end, "time") ?: return null
            val keySpan = fieldSpan(t, p + 1, end, "key") ?: return null
            val time = numberAt(t, timeSpan.first, timeSpan.second) ?: return null
            val token = stringAt(t, keySpan.first, keySpan.second) ?: return null
            if (time >= 0) {
                val origin = parseKey(token)
                if (origin == null) buf.dropped++ else buf.add(time, origin.first, origin.second)
            }
            p = end + 1
        }
        if (buf.n == 0) throw SheetFormatException("没有任何可用的音符")

        val resolved = when {
            requested != KeyMapping.AUTO -> requested
            buf.maxRow() > 1 -> KeyMapping.ROW_MAJOR
            else -> KeyMapping.FLAT
        }
        var count = 0
        var maxIndex = 0
        var maxTime = 0L
        for (i in 0 until buf.n) {
            val row = buf.rows[i]
            val col = buf.cols[i]
            val idx = if (resolved == KeyMapping.ROW_MAJOR) (row - 1) * cols + col else col
            if (idx < 0 || idx >= keyCount) {
                buf.dropped++
                continue
            }
            count++
            if (idx > maxIndex) maxIndex = idx
            if (buf.times[i] > maxTime) maxTime = buf.times[i]
        }
        if (count == 0) throw SheetFormatException("音符全部超出 $keyCount 键范围")
        return SheetMeta(bpm, count, maxTime, maxIndex, resolved, buf.dropped)
    }

    /** JSON 里只可能出现这四种空白；Char.isWhitespace 要走 Character，每个字符都调用太贵 */
    private fun isWs(c: Char) = c == ' ' || c == '\n' || c == '\r' || c == '\t'
    private fun fastBpm(t: String, before: Int): Double {
        val i = t.lastIndexOf("\"bpm\"", before)
        if (i < 0) return 120.0
        var p = i + 5
        while (p < t.length && (t[p] == ':' || isWs(t[p]))) p++
        if (p >= t.length) return 120.0
        val v: Double? = if (t[p] == '"') {
            val e = t.indexOf('"', p + 1)
            if (e < 0) null else t.substring(p + 1, e).trim().toDoubleOrNull()
        } else {
            var e = p
            while (e < t.length && (t[e].isDigit() || t[e] == '.' || t[e] == '-' || t[e] == '+' || t[e] == 'e' || t[e] == 'E')) e++
            t.substring(p, e).toDoubleOrNull()
        }
        val d = v ?: return 120.0
        return if (d.isFinite() && d > 0.0) d else 120.0
    }

    /** 从 `{` 找配对的 `}`，跳过字符串里的括号 */
    private fun objectEnd(t: String, start: Int): Int? {
        var depth = 0
        var i = start
        var inStr = false
        var esc = false
        while (i < t.length) {
            val c = t[i]
            if (inStr) {
                if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '{', '[' -> depth++
                    '}', ']' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return null
    }

    /** 在 [from, to) 里找 `"name": value`，返回值在文本中的区间 */
    private fun fieldSpan(t: String, from: Int, to: Int, name: String): Pair<Int, Int>? {
        val needle = "\"" + name + "\""
        var i = from
        while (i < to) {
            val j = t.indexOf(needle, i)
            if (j < 0 || j + needle.length > to) return null
            var p = j + needle.length
            while (p < to && isWs(t[p])) p++
            if (p < to && t[p] == ':') {
                var v = p + 1
                while (v < to && isWs(t[v])) v++
                if (v >= to) return null
                if (t[v] == '"') {
                    var e = v + 1
                    var esc = false
                    while (e < to) {
                        val c = t[e]
                        if (esc) {
                            esc = false
                        } else if (c == '\\') {
                            esc = true
                        } else if (c == '"') {
                            return v to (e + 1)
                        }
                        e++
                    }
                    return null
                }
                var e = v
                while (e < to && t[e] != ',' && t[e] != '}') e++
                return v to e
            }
            i = j + needle.length
        }
        return null
    }

    private fun numberAt(t: String, from: Int, to: Int): Long? {
        var i = from
        var neg = false
        if (i < to && (t[i] == '-' || t[i] == '+')) {
            neg = t[i] == '-'
            i++
        }
        var v = 0L
        var digits = 0
        var frac = false
        while (i < to) {
            val c = t[i]
            if (c in '0'..'9') {
                if (!frac) v = v * 10 + (c - '0')
                digits++
            } else if (c == '.') {
                frac = true
            } else {
                break
            }
            i++
        }
        if (digits == 0) return null
        return if (neg) -v else v
    }

    private fun stringAt(t: String, from: Int, to: Int): String? {
        if (to - from < 2 || t[from] != '"' || t[to - 1] != '"') return null
        val raw = t.substring(from + 1, to - 1)
        if (raw.indexOf('\\') < 0) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                sb.append(raw[i + 1])
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}

/** 列表用的轻量结果：不建 Note 列表也能知道音符数、时长、最大音高 */
data class SheetMeta(
    val bpm: Double,
    val noteCount: Int,
    val durationMs: Long,
    val maxIndex: Int,
    val mapping: KeyMapping,
    val dropped: Int,
)
