package com.skyfire.piano.editor.core

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 格式编解码，行为对齐 APK 里的 DataManager（LoadTxt / SaveSkyKeyboard / SaveJson / SaveConst）
 * 以及仓库里的 Python 实现：
 *
 *  - `[` / `{` 开头 → JSON（明文或 isEncrypted 位移加密）
 *  - `<` 开头       → ABC15 文本谱
 *  - first+second   → .sst / .csst（每格一个 15 位掩码）
 *  - 其它           → 无表头方格谱
 */
object Codec {

    const val MARK = "<DontCopyThisLine>"
    private const val RAGUS = "TB,R&Q}-ULFXF7={nU7v?fy#Khr9Mhuu"
    private const val TLAS = "ztB_kaFeQe/wa8Kq{r_jz!r=P])hQL(f)"

    // 预编译正则：parseJson 是按音符循环的，以前每个音符 new 一次 Regex
    // （1103 音符 ≈ 1103 次 Pattern.compile，15–45ms），编辑器打开/回退都会走这条。
    private val RE_EXT = Regex("""\.[A-Za-z0-9]{1,5}$""")
    private val RE_PAREN = Regex("""\s*[（(]\d{1,2}[)）]$""")
    private val RE_NOTE_KEY = Regex("""^([1-9])Key(\d{1,2})$""")
    private val RE_WS = Regex("""\s+""")

    /** 编辑器层号：1=主旋律、2=和声、3=伴奏；核心 role：0=伴奏、1=主旋律、2=和声。 */
    private fun layerToRole(layer: Int): Int = when (layer) {
        1 -> 1
        2 -> 2
        3 -> 0
        else -> 1
    }

    private fun roleToLayer(role: Int): Int = when (role) {
        0 -> 3
        2 -> 2
        else -> 1
    }

    // ------------------------------------------------------------ 编码

    fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        // 没有 BOM：若 \u0000 比例很高就按 UTF-16LE
        val sample = minOf(bytes.size, 4096)
        var zeros = 0
        for (i in 0 until sample) if (bytes[i] == 0.toByte()) zeros++
        if (sample > 0 && zeros > sample / 3) return String(bytes, Charsets.UTF_16LE)
        return String(bytes, Charsets.UTF_8)
    }

    fun encodeUtf16Bom(text: String): ByteArray {
        val body = text.toByteArray(Charsets.UTF_16LE)
        val out = ByteArray(body.size + 2)
        out[0] = 0xFF.toByte(); out[1] = 0xFE.toByte()
        body.copyInto(out, 2)
        return out
    }

    // ------------------------------------------------------------ 嗅探

    fun detect(text: String): String {
        val h = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (h.isEmpty()) throw IllegalArgumentException("空文件")
        if (h.startsWith("[") || h.startsWith("{")) {
            if (h.contains("\"songNotes\"")) return "json"
            val obj = runCatching {
                val arr = JSONArray(h)
                arr.optJSONObject(0)
            }.getOrNull() ?: runCatching { JSONObject(h) }.getOrNull()
                ?: throw IllegalArgumentException("JSON 解析失败")
            if (obj.has("first") && obj.has("second")) {
                return if (obj.has("rythmType") || obj.has("toneLevel")) "sst" else "csst"
            }
            throw IllegalArgumentException("JSON 里既没有 songNotes 也没有 first/second")
        }
        if (h.startsWith("<")) return "abc"
        return "grid"
    }

    fun parse(text: String, filename: String): Sheet = when (detect(text)) {
        "json" -> parseJson(text, filename)
        "abc" -> parseAbc(text, filename)
        "sst" -> parseMasks(text, filename, "sst")
        "csst" -> parseMasks(text, filename, "csst")
        else -> parseGrid(text, filename)
    }

    private fun stem(path: String): String =
        path.substringAfterLast('/').substringAfterLast('\\')
            .replace(RE_EXT, "")
            .replace(RE_PAREN, "")
            .trim()

    // ------------------------------------------------------------ JSON

    private fun decodeEncrypted(values: JSONArray): JSONArray {
        val sb = StringBuilder()
        for (i in 0 until values.length()) {
            sb.append((values.getInt(i) - RAGUS[i % 32].code + 100).toChar())
        }
        var s = sb.toString()
        val cut = s.indexOf(TLAS)
        if (cut >= 0) s = s.substring(0, cut)
        return JSONArray(s)
    }

    fun encodeEncrypted(notes: JSONArray): JSONArray {
        val payload = notes.toString() + TLAS
        val out = JSONArray()
        payload.forEachIndexed { i, c -> out.put(c.code + RAGUS[i % 32].code - 100) }
        return out
    }

    fun parseJson(text: String, filename: String): Sheet {
        val head = text.trimStart('\uFEFF')
        val obj = runCatching { JSONArray(head).optJSONObject(0) }.getOrNull()
            ?: JSONObject(head)
        var raw: Any? = obj.opt("songNotes")
        if (obj.optBoolean("isEncrypted") && raw is JSONArray && raw.length() > 0 &&
            raw.opt(0) is Number
        ) {
            raw = decodeEncrypted(raw)
        }
        val arr = raw as? JSONArray ?: throw IllegalArgumentException("songNotes 结构异常")
        val notes = mutableListOf<Note>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i)
            val t: Int
            val key: String
            if (item != null) {
                t = item.optInt("time")
                key = item.optString("key")
            } else {
                val pair = arr.optJSONArray(i) ?: continue
                t = pair.optInt(0)
                key = pair.optString(1)
            }
            val m = RE_NOTE_KEY.find(key) ?: continue
            val layer = m.groupValues[1].toInt()
            val idx = m.groupValues[2].toInt()
            val voice = item?.optInt("voice", -1) ?: -1
            val dur = when {
                item != null && item.has("dur") -> item.optInt("dur", 0)
                item != null && item.has("duration") -> item.optInt("duration", 0)
                else -> 0
            }
            val finalLayer = if (voice in 0..2) roleToLayer(voice) else layer
            if (idx in 0..14) notes.add(Note(t, idx, finalLayer, dur.coerceIn(0, 8000)))
        }
        val sheet = Sheet(
            name = obj.optString("name").ifBlank { stem(filename) },
            author = obj.optString("author"),
            transcriber = obj.optString("transcribedBy"),
            bpm = max(1, obj.optInt("bpm", 120)),
            bits = obj.optInt("bitsPerPage", 16),
            pitch = obj.optInt("pitchLevel", 0),
            notes = notes,
        )
        if (notes.isEmpty()) throw IllegalArgumentException("谱面里没有音符")
        sheet.sort()
        return sheet
    }

    // ------------------------------------------------------------ ABC15

    private fun isHex(s: String) = s.isNotEmpty() && s.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }

    fun parseAbc(text: String, filename: String): Sheet {
        val lines = text.trimStart('\uFEFF').replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val hi = lines.indexOfFirst { it.isNotBlank() }
        if (hi < 0) throw IllegalArgumentException("空文件")
        val head = lines[hi].trim().split(RE_WS)
        if (head.isEmpty() || !head[0].lowercase().removePrefix("<").startsWith("dontcopy")) {
            throw IllegalArgumentException("缺少 <DontCopyThisLine> 表头")
        }
        if (head.size < 4) throw IllegalArgumentException("表头字段不足")
        val bpm = max(1, head[1].toDoubleOrNull()?.roundToInt() ?: 120)
        val pitch = head[2].toDoubleOrNull()?.roundToInt() ?: 0
        val bits = max(1, head[3].toDoubleOrNull()?.roundToInt() ?: 16)

        val rest = head.drop(4).toMutableList()
        var k = 0
        var size = rest.size - (rest.size % 2)
        while (size > 0) {
            val tail = rest.subList(rest.size - size, rest.size)
            if (tail.all { isHex(it) } && rest.size - size <= 2) { k = size; break }
            size -= 2
        }
        val headPart = if (k > 0) rest.subList(0, rest.size - k) else rest
        val author = (headPart.getOrNull(0) ?: "").replace('_', ' ').trim()
        val transcriber = (headPart.getOrNull(1) ?: "").replace('_', ' ').trim()
        val markers = mutableListOf<Pair<Int, Int>>()
        if (k > 0) {
            val tail = rest.subList(rest.size - k, rest.size)
            var i = 0
            while (i + 1 < tail.size) {
                markers.add(tail[i].toInt(16) to tail[i + 1].toInt(16))
                i += 2
            }
        }

        val slotMs = max(1, 60000 / bpm)
        val slots = mutableListOf<MutableList<Note>>()
        for (li in hi + 1 until lines.size) {
            val line = lines[li].trim()
            if (line.isEmpty()) continue
            for (token in line.split(RE_WS)) {
                val bucket = mutableListOf<Note>()
                if (token != ".") {
                    var j = 0
                    while (j + 1 < token.length) {
                        runCatching { Keys.index(token.substring(j, j + 2)) }
                            .onSuccess { bucket.add(Note(slots.size * slotMs, it, 1)) }
                        j += 2
                    }
                }
                slots.add(bucket)
            }
        }
        val nonEmpty = slots.indices.filter { slots[it].isNotEmpty() }
        var cursor = 0
        for ((delta, noteIndex) in markers) {
            cursor += delta
            if (cursor >= nonEmpty.size) break
            val bucket = slots[nonEmpty[cursor]]
            if (noteIndex in bucket.indices) bucket[noteIndex].layer = 2
        }
        val notes = slots.flatten().toMutableList()
        val sheet = Sheet(
            name = stem(filename), author = author, transcriber = transcriber,
            bpm = bpm, bits = bits, pitch = pitch, notes = notes,
        )
        if (notes.isEmpty()) throw IllegalArgumentException("谱面里没有音符")
        sheet.sort()
        return sheet
    }

    fun toAbc(sheet: Sheet, layout: String = "grid"): String {
        val slotMs = sheet.slotMs
        val count = sheet.slotCount()
        val buckets = List(count) { mutableListOf<Note>() }
        for (n in sheet.notes) {
            val i = sheet.slotOf(n.time).coerceIn(0, max(0, count - 1))
            buckets[i].add(n)
        }
        val tokens = mutableListOf<String>()
        val markers = mutableListOf<Pair<Int, Int>>()
        var since = 0
        for (b in buckets) {
            b.sortWith(compareBy({ it.key }, { it.layer }))
            val sb = StringBuilder()
            val used = HashSet<Int>()
            for (n in b) {
                if (!used.add(n.key)) continue
                sb.append(Keys.name(n.key))
                if (n.layer >= 2) {
                    markers.add(since to (sb.length / 2 - 1))
                    since = 0
                }
            }
            if (sb.isNotEmpty()) { tokens.add(sb.toString()); since++ } else tokens.add(".")
        }
        var author = sheet.author.replace(' ', '_')
        var transcriber = sheet.transcriber.replace(' ', '_')
        if (markers.isNotEmpty()) {
            if (author.isEmpty() && transcriber.isEmpty()) { /* 两个都空，保持 */ }
            else if (author.isEmpty()) author = "_"
            else if (transcriber.isEmpty()) transcriber = "_"
        }
        val head = mutableListOf(MARK, sheet.bpm.toString(), sheet.pitch.toString(),
            sheet.bits.toString(), author, transcriber)
        for ((d, i) in markers) {
            head.add(d.toString(16).uppercase())
            head.add(i.toString(16).uppercase())
        }
        val lines: List<String> = when (layout) {
            "app" -> listOf(tokens.joinToString(" "))
            "line" -> tokens
            else -> {
                val page = max(1, sheet.bits)
                tokens.chunked(page).map { it.joinToString(" ") }
            }
        }
        return head.joinToString(" ") + "\n" + lines.joinToString("\n") + "\n"
    }

    // ------------------------------------------------------------ 方格 / 掩码

    fun parseGrid(text: String, filename: String, bpm: Int = 240): Sheet {
        val tokens = text.trimStart('\uFEFF').split(RE_WS).filter { it.isNotEmpty() }
        val slotMs = max(1, 60000 / max(1, bpm))
        val notes = mutableListOf<Note>()
        tokens.forEachIndexed { i, token ->
            if (token == ".") return@forEachIndexed
            var j = 0
            while (j + 1 < token.length) {
                runCatching { Keys.index(token.substring(j, j + 2)) }
                    .onSuccess { notes.add(Note(i * slotMs, it, 1)) }
                j += 2
            }
        }
        if (notes.isEmpty()) throw IllegalArgumentException("方格谱里没有音符")
        return Sheet(name = stem(filename), bpm = bpm, bits = 16, notes = notes)
            .also { it.sort() }
    }

    fun parseMasks(text: String, filename: String, fmt: String): Sheet {
        val obj = runCatching { JSONArray(text.trimStart('\uFEFF')).optJSONObject(0) }
            .getOrNull() ?: JSONObject(text.trimStart('\uFEFF'))
        val bpm = max(1, obj.optInt("bpm", 120))
        val slotMs = max(1, 60000 / bpm)
        val notes = mutableListOf<Note>()
        fun pack(key: String, layer: Int) {
            val arr = obj.optJSONArray(key) ?: return
            for (i in 0 until arr.length()) {
                val v = arr.opt(i)
                val mask = when (v) {
                    is Number -> v.toInt()
                    is String -> if (v.isEmpty()) 0 else v[0].code
                    else -> 0
                }
                for (bit in 0..14) if (mask and (1 shl bit) != 0) {
                    notes.add(Note(i * slotMs, bit, layer))
                }
            }
        }
        pack("first", 1)
        pack("second", 2)
        if (notes.isEmpty()) throw IllegalArgumentException("$fmt 里没有音符")
        val bits = if (fmt == "sst") obj.optInt("rythmType", 16) else obj.optInt("blockNum", 16)
        val pitch = if (fmt == "sst") obj.optInt("toneLevel", 0) else obj.optInt("pitch", 0)
        return Sheet(
            name = obj.optString("name").ifBlank { stem(filename) },
            author = obj.optString("author"),
            transcriber = obj.optString("transcriber").ifBlank { obj.optString("transcribedBy") },
            bpm = bpm, bits = if (bits > 0) bits else 16, pitch = pitch, notes = notes,
        ).also { it.sort() }
    }

    private fun masks(sheet: Sheet): Pair<JSONArray, JSONArray> {
        val count = sheet.slotCount()
        val first = IntArray(count)
        val second = IntArray(count)
        for (n in sheet.notes) {
            val i = sheet.slotOf(n.time).coerceIn(0, max(0, count - 1))
            if (n.layer <= 1) first[i] = first[i] or (1 shl n.key)
            else second[i] = second[i] or (1 shl n.key)
        }
        val a = JSONArray(); first.forEach { a.put(it) }
        val b = JSONArray(); second.forEach { b.put(it) }
        return a to b
    }

    fun toSst(sheet: Sheet): String {
        val (first, second) = masks(sheet)
        val o = JSONObject()
        o.put("first", first); o.put("second", second)
        o.put("rythmType", sheet.bits); o.put("bpm", sheet.bpm)
        o.put("metronomeBpm", sheet.bpm); o.put("toneLevel", sheet.pitch)
        return o.toString()
    }

    fun toCsst(sheet: Sheet): String {
        val (first, second) = masks(sheet)
        val o = JSONObject()
        o.put("first", first); o.put("second", second)
        o.put("author", sheet.author); o.put("transcriber", sheet.transcriber)
        o.put("blockNum", sheet.bits); o.put("bpm", sheet.bpm)
        o.put("metronomeBpm", sheet.bpm); o.put("pitch", sheet.pitch)
        return o.toString()
    }

    fun toJson(sheet: Sheet, encrypted: Boolean = false): String {
        val notes = JSONArray()
        for (n in sheet.notes) {
            // 前导数字固定写 1（行号），声部单独写 "voice"：
            // Sky Studio 的 2KeyN 是「第二排」，不能拿层号当行号，否则重进曲库会整体 +5。
            val item = JSONObject()
                .put("time", n.time)
                .put("key", "1Key${n.key}")
                .put("voice", layerToRole(n.layer))
            if (n.durationMs > 0) item.put("dur", n.durationMs)
            notes.put(item)
        }
        val o = JSONObject()
        o.put("name", sheet.name.ifBlank { "untitled" })
        o.put("author", sheet.author)
        o.put("arrangedBy", "")
        o.put("transcribedBy", sheet.transcriber)
        o.put("permission", "")
        o.put("isComposed", true)
        o.put("bpm", sheet.bpm)
        o.put("bitsPerPage", sheet.bits)
        o.put("pitchLevel", sheet.pitch)
        o.put("isEncrypted", encrypted)
        o.put("songNotes", if (encrypted) encodeEncrypted(notes) else notes)
        return JSONArray().put(o).toString()
    }
}
