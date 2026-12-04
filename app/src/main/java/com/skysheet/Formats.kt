package com.skysheet

import java.util.regex.Pattern

/**
 * 正则构造。Kotlin 的 `\w`/`\s`/`\d` 默认只认 ASCII，而 Python 版是 Unicode 语义，
 * 所以这里统一把模式写成显式字符类（见 WS / W）。
 */
internal const val WS = "[\\s\\u00A0\\u3000]"          // Python 的 \s
internal const val W = "[\\p{L}\\p{N}_]"                 // Python 的 \w

internal fun uregex(pattern: String, vararg opts: RegexOption): Regex = Regex(pattern, opts.toSet())

// --------------------------------------------------------------------------- //
// ABC 文本谱
// --------------------------------------------------------------------------- //

/**
 * ABC1-5 文本谱（Sky Studio 的 .txt 交换格式）
 *
 *     <DontCopyThisLine> <bpm> <pitchLevel> <bitsPerPage> <曲作者> <扒谱人> [残留]
 *     B1 . B3 . C2 . B3 . A4 A5 B1 C2 ...
 */
object Abc {
    private val HEADER_RE = uregex("^$WS*<$WS*Don(?:'|’)?t?CopyThisLine$WS*>", RegexOption.IGNORE_CASE)
    private val NOTE_TOKEN_RE = uregex("^(?:[A-C][1-5])+$")
    private val GRID_TOKEN_RE = uregex("^(?:\\.|[A-C][1-5])+$")
    private val PURE_INT_RE = uregex("^-?[0-9]+$")
    private val SINGLE_LETTER_RE = uregex("^[A-E]$")

    fun lines(text: String): List<String> =
        text.replace("\r\n", "\n").replace('\r', '\n').split("\n")

    fun detect(text: String): Boolean {
        for (line in lines(text)) {
            if (line.isNotBlank()) return HEADER_RE.find(line)?.range?.first == 0
        }
        return false
    }

    /** 没有头部的纯方格谱：整篇几乎只有 . / A1..C5 */
    fun detectGrid(text: String): Boolean {
        val lines = lines(text).filter { it.isNotBlank() }
        if (lines.isEmpty() || lines.size > 500) return false
        val tokens = ArrayList<String>()
        for (line in lines.take(20)) tokens.addAll(pySplit(line))
        if (tokens.size < 8) return false
        var good = 0
        for (t in tokens) if (t != "." && GRID_TOKEN_RE.matches(t)) good++
        return good >= tokens.size * 0.8
    }

    fun noteToIndex(tok: String): Int {
        val idx = (tok[0] - 'A') * 5 + (tok[1] - '1')
        if (idx < 0 || idx > 14) throw SheetError("音符越界: '$tok'")
        return idx
    }

    fun indexToNote(idx: Int): String = "${('A' + idx / 5)}${idx % 5 + 1}"

    fun parse(text: String, filename: String = ""): Song {
        val lines = lines(text)
        var head: List<String>? = null
        var bodyStart = 0
        for ((i, line) in lines.withIndex()) {
            if (line.isNotBlank()) {
                head = pySplit(line)
                bodyStart = i + 1
                break
            }
        }
        if (head.isNullOrEmpty() || HEADER_RE.find(head!![0])?.range?.first != 0)
            throw SheetError("不是 ABC 谱：缺 <DontCopyThisLine>")
        if (head!!.size < 4) throw SheetError("ABC 头部字段不足: ${head.take(6)}")
        val bpm: Int
        val pitch: Int
        val bpp: Int
        try {
            bpm = head[1].toInt()
            pitch = head[2].toInt()
            bpp = head[3].toInt()
        } catch (e: NumberFormatException) {
            throw SheetError("ABC 头部数值非法: ${head.subList(1, 4)}", e)
        }
        val realBpm = maxOf(1, bpm)

        // 第 5 段起是 曲作者/扒谱人；某些导出器还会在头部尾巴拖一串数字/字母（残留，丢弃）
        val rest = head.drop(4).filter { !PURE_INT_RE.matches(it) && !SINGLE_LETTER_RE.matches(it) }
        val author = rest.getOrNull(0) ?: ""
        val transcriber = rest.getOrNull(1) ?: ""

        val tokens = pySplit(lines.drop(bodyStart).joinToString(" "))
        val slot = 60000 / realBpm
        val notes = ArrayList<Note>(tokens.size * 2)
        for ((i, tok) in tokens.withIndex()) {
            if (tok == ".") continue
            if (tok.length % 2 != 0 || !NOTE_TOKEN_RE.matches(tok))
                throw SheetError("无法识别的格 token: '$tok' (第 $i 个)")
            val t = i * slot
            var j = 0
            while (j + 1 < tok.length) {
                notes.add(Note.of(t, noteToIndex(tok.substring(j, j + 2))))
                j += 2
            }
        }
        return Song(
            name = cleanName(filename), author = author, transcribedBy = transcriber,
            isComposed = true, bpm = realBpm,
            bitsPerPage = if (bpp == 0) 16 else bpp,
            pitchLevel = pitch, notes = notes, source = "abc"
        )
    }

    /** 纯方格谱（没有 bpm 头）。bpm 只能外部给，默认 240。 */
    fun parseGrid(text: String, filename: String = "", bpm: Int = 240, bitsPerPage: Int = 16): Song {
        val tokens = pySplit(lines(text).joinToString(" "))
        val slot = 60000 / maxOf(1, bpm)
        val notes = ArrayList<Note>()
        for ((i, tok) in tokens.withIndex()) {
            if (tok == ".") continue
            if (!NOTE_TOKEN_RE.matches(tok)) continue
            val t = i * slot
            var j = 0
            while (j + 1 < tok.length) {
                notes.add(Note.of(t, noteToIndex(tok.substring(j, j + 2))))
                j += 2
            }
        }
        if (notes.isEmpty()) throw SheetError("方格谱里没有音符")
        val song = Song(
            name = cleanName(filename), isComposed = true, bpm = bpm,
            bitsPerPage = bitsPerPage, notes = notes, source = "grid"
        )
        song.warnings.add("方格谱没有 bpm 信息，按 $bpm 处理")
        return song
    }
}

// --------------------------------------------------------------------------- //
// Sky Studio 自家 JSON 谱
// --------------------------------------------------------------------------- //

/**
 * `isEncrypted: true` 的变体把 songNotes 存成整数数组，编码是逐字符位移：
 *
 *     char = value - RAGUS[i % 32] + 100
 *
 * 明文尾部有 TLAS 标记，遇到就截断。加密是纯位移，没有密钥协商，直接可逆。
 */
object SkyStudio {
    const val RAGUS = "TB,R&Q}-ULFXF7={nU7v?fy#Khr9Mhuu"
    const val TLAS = "ztB_kaFeQe/wa8Kq{r_jz!r=P])hQL(f"

    private val KEY_RE = uregex("^[1-9]Key[0-9]{1,2}$")
    /** 早期导出用 Key1..Key15（从 1 数起），换成 App 的「行Key列」写法 */
    private val LEGACY_KEY_RE = uregex("^Key(0?[1-9]|1[0-5])$")

    fun normalizeKey(k: String): String? {
        if (KEY_RE.matches(k)) return k
        val m = LEGACY_KEY_RE.find(k) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: return null
        val idx = n - 1
        if (idx !in 0..14) return null
        return "${idx / 5 + 1}Key${idx % 5}"
    }
    private val EXT_RE = Regex("\\.[A-Za-z0-9]{1,5}$")

    fun detect(text: String): Boolean {
        val head = text.trimStart('\uFEFF').trimStart()
        if (!head.startsWith("[") && !head.startsWith("{")) return false
        // Sky Studio v3 把 columns / instruments 放前面，songNotes 在文件末尾 —— 只看开头 6KB 会漏判
        return text.contains("\"songNotes\"")
    }

    fun decodeEncrypted(values: List<Int>): Json {
        val sb = StringBuilder(values.size)
        val n = RAGUS.length
        for ((i, v) in values.withIndex()) {
            val cp = v - RAGUS[i % n].code + 100
            if (cp < 0 || cp > 0x10FFFF) throw SheetError("Sky Studio 加密谱解密失败: 字符码越界 $cp")
            sb.appendCodePoint(cp)
        }
        var text = sb.toString()
        val cut = text.indexOf(TLAS)
        if (cut != -1) text = text.substring(0, cut)
        return Json.parseOrNull(text) ?: throw SheetError("Sky Studio 加密谱解密失败")
    }

    private fun toSong(obj: Json.Obj): Song {
        var raw: Json? = obj["songNotes"]
        if (obj["isEncrypted"]?.asBool() == true) {
            val arr = raw as? Json.Arr
            if (arr != null && arr.items.isNotEmpty() && arr.items[0] is Json.Num) {
                raw = decodeEncrypted(arr.items.map { it.asInt() })
            }
            // 假加密（songNotes 已经是对象列表）直接当明文
        }
        val arr = raw as? Json.Arr ?: throw SheetError("songNotes 结构异常")

        val notes = ArrayList<Note>(arr.size)
        var bad = 0
        for (item in arr.items) {
            var t: Int
            var k: String
            try {
                if (item is Json.Obj) {
                    t = (item["time"] ?: throw SheetError("缺 time")).asInt()
                    k = (item["key"] ?: throw SheetError("缺 key")).asString()
                } else if (item is Json.Arr) {
                    t = (item[0] ?: throw SheetError("缺 time")).asInt()
                    k = (item[1] ?: throw SheetError("缺 key")).asString()
                } else { bad++; continue }
            } catch (_: Exception) { bad++; continue }
            val norm = normalizeKey(k)
            if (norm == null) { bad++; continue }
            notes.add(Note(time = t, key = norm))
        }

        val bpmRaw = obj["bpm"]?.asDoubleOrNull() ?: 0.0
        val song = Song(
            name = obj["name"]?.asString() ?: "",
            author = obj["author"]?.asString() ?: "",
            transcribedBy = obj["transcribedBy"]?.asString() ?: (obj["transcribed_by"]?.asString() ?: ""),
            isComposed = obj["isComposed"]?.asBool() ?: true,
            bpm = maxOf(1, (if (bpmRaw == 0.0) 120.0 else bpmRaw).toInt()),
            bitsPerPage = (obj["bitsPerPage"]?.asDoubleOrNull() ?: 0.0).let { if (it == 0.0) 16 else it.toInt() },
            pitchLevel = (obj["pitchLevel"]?.asDoubleOrNull() ?: 0.0).toInt(),
            notes = notes, source = "skystudio-json"
        )
        if (bad > 0) song.warnings.add("跳过 $bad 条非法音符")
        if (notes.isEmpty()) throw SheetError("谱面里没有音符")
        return song.sorted()
    }

    fun parse(text: String, filename: String = ""): List<Song> {
        val data = Json.parseOrNull(text.trimStart('\uFEFF'))
            ?: throw SheetError("JSON 解析失败")
        val items = if (data is Json.Arr) data.items else listOf(data)
        val songs = ArrayList<Song>()
        for (obj in items) {
            if (obj is Json.Obj && obj.has("songNotes")) {
                val s = toSong(obj)
                if (s.name.isEmpty()) s.name = EXT_RE.replace(filename, "")
                songs.add(s)
            }
        }
        if (songs.isEmpty()) throw SheetError("不是 Sky Studio 谱：没有 songNotes")
        return songs
    }
}

// --------------------------------------------------------------------------- //
// Sky乐谱 App JSON
// --------------------------------------------------------------------------- //

/**
 * 单个对象，音符在 `tracks` 里；`tracks` 两种形态：明文（字符串套字符串）或
 * 以 `eyJpdi` 开头的密文（base64 的 `{"iv"`）→ AES-256-CBC。
 * 解出来是 `[[[键位...], 时长ms, 力度], ...]`。
 */
object SkyMusic {
    /** AES-256，取自 App 的 libapp.so */
    val APP_KEY: ByteArray = "B444D8CAA76F332B13ADC033D0BE53FF".toByteArray(Charsets.US_ASCII)

    fun detect(text: String): Boolean {
        val head0 = text.trimStart('\uFEFF').trimStart()
        if (!head0.startsWith("{")) return false
        val head = head0.take(4000)
        return head.contains("\"tracks\"") && head.contains("\"tempo_bpm\"")
    }

    private fun peel(value: Json?): Json? {
        var v = value
        while (v is Json.Str) v = Json.parseOrNull(v.value)
        return v
    }

    fun decryptTracks(blobText: String, key: ByteArray = APP_KEY): Json? {
        val blob = Json.parseOrNull(String(base64Decode(blobText), Charsets.UTF_8))
            ?: throw SheetError("tracks 密文不是合法 JSON")
        val o = blob as? Json.Obj ?: throw SheetError("tracks 密文结构异常")
        val iv = base64Decode((o["iv"] ?: throw SheetError("密文缺 iv")).asString())
        val ct = base64Decode((o["value"] ?: throw SheetError("密文缺 value")).asString())
        val plain = try { cbcDecrypt(key, iv, ct) } catch (e: Exception) {
            throw SheetError("AES 解密失败: ${e.message}", e)
        }
        return peel(Json.Str(String(plain, Charsets.UTF_8)))
    }

    /** [[键位...], 时长, 力度] 的列表 */
    private fun isChordList(value: Json?): Boolean {
        val arr = value as? Json.Arr ?: return false
        if (arr.items.isEmpty()) return false
        for (item in arr.items) {
            val a = item as? Json.Arr ?: return false
            if (a.size < 2) return false
            if (a.items[0] !is Json.Arr) return false
        }
        return true
    }

    fun readTracks(obj: Json.Obj): Pair<Json.Arr, String> {
        val tracks = obj["tracks"]
        var value: Json?
        var mode: String
        if (tracks is Json.Str && tracks.value.trimStart().startsWith("eyJpdi")) {
            value = decryptTracks(tracks.value); mode = "encrypted"
        } else {
            value = peel(tracks); mode = "plain"
        }
        // 有的导出件外面还包一层 [和弦表, [[[], 总时长, 80]]]
        if (!isChordList(value)) {
            val arr = value as? Json.Arr
            if (arr != null && arr.size == 2 && isChordList(arr.items[0])) value = arr.items[0]
        }
        if (!isChordList(value)) throw SheetError("tracks 结构无法识别")
        return Pair(value as Json.Arr, mode)
    }

    fun parse(text: String, filename: String = ""): List<Song> {
        var obj = Json.parseOrNull(text.trimStart('\uFEFF')) ?: throw SheetError("JSON 解析失败")
        if (obj is Json.Arr) obj = obj.items.firstOrNull() ?: throw SheetError("空数组")
        val o = obj as? Json.Obj ?: throw SheetError("不是有效的乐谱文件：缺 tracks")
        if (!o.has("tracks")) throw SheetError("不是有效的乐谱文件：缺 tracks")

        val (chordsArr, mode) = readTracks(o)
        val chords = chordsArr.items
        if (chords.isEmpty()) throw SheetError("tracks 解出来是空的")

        // 步进式谱面：每项占 dur 毫秒。基准格 = 最短的一项，其余按它取整成整数格。
        var unit = Double.MAX_VALUE
        for (item in chords) {
            val a = item as? Json.Arr ?: continue
            if (a.size < 2) continue
            val d = a.items[1].asDoubleOrNull() ?: continue
            if (d > 0 && d < unit) unit = d
        }
        if (unit == Double.MAX_VALUE) throw SheetError("tracks 里没有时长信息")
        val (bpm, _err, slotRaw) = bestBpm(unit)
        val slot = maxOf(1, slotRaw)

        val notes = ArrayList<Note>()
        var dropped = 0
        var step = 0
        for (item in chords) {
            val a = item as? Json.Arr ?: continue
            if (a.size < 2) continue
            val keys = a.items[0] as? Json.Arr
            val st = try {
                maxOf(1, rint((a.items[1].asDoubleOrNull() ?: 0.0) / unit).toInt())
            } catch (_: Exception) { 1 }
            if (keys != null) {
                for (k in keys.items) {
                    val v = k.asDoubleOrNull()
                    if (k is Json.Num && v != null && v >= 0 && v <= 14)
                        notes.add(Note.of(step * slot, v.toInt()))
                    else dropped++
                }
            }
            step += st
        }
        if (notes.isEmpty()) throw SheetError("tracks 里没有可用音符")
        notes.sortBy { it.time }

        var name = o["title"]?.asString()?.let { pyStrip(it) } ?: ""
        if (name.isEmpty()) name = cleanName(filename)

        val song = Song(
            name = name, author = o["author"]?.asString() ?: "", transcribedBy = "",
            isComposed = true, bpm = bpm, bitsPerPage = 16, pitchLevel = 0,
            notes = notes, source = "skymusic-json($mode)"
        )
        val err = abs(slot - unit)
        if (err > slot * 0.25) {
            val firstDur = (chords.firstOrNull() as? Json.Arr)?.items?.getOrNull(1)?.asDoubleOrNull() ?: 0.0
            song.warnings.add(
                String.format(java.util.Locale.ROOT,
                    "时间轴对齐误差 %.0fms（原谱节拍 %.1fms，已取最接近的 %dms 格）", err, firstDur, slot)
            )
        }
        if (dropped > 0) song.warnings.add("丢弃 $dropped 个越界键位")
        return listOf(song)
    }
}

private fun abs(x: Double) = kotlin.math.abs(x)
private fun rint(x: Double) = Math.rint(x)
