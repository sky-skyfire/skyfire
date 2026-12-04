package com.skysheet

/**
 * 数据模型：Note / Song / ConvertResult。
 *
 * `Song.toJson()` / `toTxtBytes()` 的输出严格对齐 Sky Studio 导出的明文谱
 * （字段顺序、紧凑格式、UTF-16LE+BOM），与 Python 版 `sky-sheet-kit` 逐字节一致。
 */

/** 无法识别的谱面 / 数据损坏。 */
class SheetError(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 15 键的音名（与 A1..C5 同一套） */
val NOTE_NAMES: List<String> = listOf(
    "c4", "d4", "e4", "f4", "g4", "a4", "b4",
    "c5", "d5", "e5", "f5", "g5", "a5", "b5", "c6"
)

private val KEY_RE = Regex("^([1-9])Key(\\d{1,2})$")

/** '1Key9' -> 9 */
fun keyIndex(key: String): Int {
    val m = KEY_RE.find(key) ?: throw SheetError("非法键名: '$key'")
    return m.groupValues[2].toInt()
}

/** '1Key9' -> 1 */
fun keyLayer(key: String): Int {
    val m = KEY_RE.find(key) ?: throw SheetError("非法键名: '$key'")
    return m.groupValues[1].toInt()
}

/** 9 -> "1Key9" */
fun keyStr(index: Int, layer: Int = 1): String = "${layer}Key$index"

private val NAME_SUFFIX_RE = Regex("\\s*[（(]\\d{1,2}[)）]$")
private val NAME_PREFIX_RE = Regex("^(?:复件|副本|copy of|Copy of|Copy Of)\\s+")
private val EXT_RE = Regex("\\.[A-Za-z0-9]{1,5}$")

/** 从文件名里拿曲名：去扩展名、去「复件/副本」前缀、去尾部 (1)。 */
fun cleanName(filename: String?): String {
    if (filename.isNullOrEmpty()) return ""
    var name = filename.replace('\\', '/').substringAfterLast('/')
    name = EXT_RE.replace(name, "")
    name = NAME_PREFIX_RE.replace(name.trim(), "")
    var prev: String? = null
    while (prev != name) {
        prev = name
        name = NAME_SUFFIX_RE.replace(name.trim(), "")
    }
    return name.trim { it == ' ' || it == '.' || it == '。' || it == '_' || it == '\u3000' }
}

/**
 * 一个音符。`time` 是整数毫秒。
 *
 * 二选一给参数：`key`（"1Key0".."1Key14"）或 `index`（0..14，可选 `layer`）。
 */
data class Note(
    val time: Int,
    val key: String = "",
    val index: Int = -1,
    val layer: Int = 1
) {
    val idx: Int
    val lyr: Int
    val keyName: String

    init {
        if (key.isNotEmpty()) {
            idx = keyIndex(key)
            lyr = keyLayer(key)
            keyName = key
        } else {
            idx = index
            lyr = layer
            keyName = keyStr(index, layer)
        }
    }

    companion object {
        fun of(time: Int, index: Int, layer: Int = 1) = Note(time = time, key = "", index = index, layer = layer)
    }
}

/** 一首曲子。`source` / `warnings` 只用于诊断，不写进 JSON。 */
class Song(
    var name: String = "",
    var author: String = "",
    var transcribedBy: String = "",
    var isComposed: Boolean = true,
    var bpm: Int = 120,
    var bitsPerPage: Int = 16,
    var pitchLevel: Int = 0,
    var notes: MutableList<Note> = mutableListOf(),
    var source: String = "",
    var warnings: MutableList<String> = mutableListOf()
) {
    /** 一格的毫秒数（Sky Studio 用整除，不是浮点） */
    val slotMs: Int get() = maxOf(1, 60000 / maxOf(1, bpm))

    /** 最后一个音符的时间 */
    val durationMs: Int get() = notes.maxOfOrNull { it.time } ?: 0

    /** 按时间稳定排序：同一拍内保持原顺序 */
    fun sorted(): Song {
        notes.sortBy { it.time }
        return this
    }

    /** 单元素数组的 JSON 文本（紧凑，与 Python json.dumps(separators=(",",":")) 一致） */
    fun toJson(): String {
        val sb = StringBuilder(64 + notes.size * 32)
        sb.append("[{\"name\":")
        appendJsonString(sb, name)
        sb.append(",\"author\":")
        appendJsonString(sb, author)
        sb.append(",\"transcribedBy\":")
        appendJsonString(sb, transcribedBy)
        sb.append(",\"isComposed\":").append(if (isComposed) "true" else "false")
        sb.append(",\"bpm\":").append(bpm)
        sb.append(",\"bitsPerPage\":").append(bitsPerPage)
        sb.append(",\"pitchLevel\":").append(pitchLevel)
        sb.append(",\"isEncrypted\":false")
        sb.append(",\"songNotes\":[")
        for ((i, n) in notes.withIndex()) {
            if (i > 0) sb.append(',')
            sb.append("{\"time\":").append(n.time).append(",\"key\":")
            appendJsonString(sb, n.keyName)
            sb.append('}')
        }
        sb.append("]}]")
        return sb.toString()
    }

    /**
     * 可直接落盘的 .txt 内容。
     *
     * - `utf-16-le`（默认）→ UTF-16LE + BOM，与官方/常见导出件一致
     * - `utf-8` → UTF-8 + BOM
     * - `utf-8-raw` → 无 BOM 的 UTF-8
     */
    fun toTxtBytes(encoding: String = "utf-16-le"): ByteArray {
        val text = toJson()
        return when (encoding) {
            "utf-16", "utf-16-le", "utf16" -> byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + encode(text, Charsets.UTF_16LE)
            "utf-8", "utf8" -> byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + encode(text, Charsets.UTF_8)
            else -> encode(text, Charsets.UTF_8)
        }
    }

    /** 反向导出 ABC 网格（调试 / 互通留一手） */
    fun toAbc(pageSlots: Int? = null): String {
        val slot = slotMs
        val slots = LinkedHashMap<Int, MutableList<Int>>()
        for (n in notes) slots.getOrPut(n.time / slot) { mutableListOf() }.add(n.idx)
        val last = slots.keys.maxOrNull() ?: 0
        val tokens = ArrayList<String>(last + 1)
        for (i in 0..last) {
            val idxs = slots[i]
            tokens.add(
                if (idxs.isNullOrEmpty()) "." else idxs.sorted().joinToString("") {
                    "${('A' + it / 5)}${it % 5 + 1}"
                }
            )
        }
        val head = "<DonCopyThisLine> $bpm $pitchLevel $bitsPerPage $name $author"
        val step = pageSlots ?: bitsPerPage
        val rows = tokens.chunked(maxOf(1, step)).map { it.joinToString(" ") }
        return (listOf(head) + rows).joinToString("\n")
    }

    override fun toString() = "Song($name, ${notes.size} notes, bpm=$bpm)"

    companion object {
        private fun encode(text: String, cs: java.nio.charset.Charset): ByteArray =
            cs.newEncoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE)
                .let { enc -> enc.encode(java.nio.CharBuffer.wrap(text)).let { buf ->
                    val out = ByteArray(buf.remaining()); buf.get(out); out
                } }
    }
}

/** 一次转换的产物（zip 里可能有多首）。 */
class ConvertResult(
    var songs: MutableList<Song> = mutableListOf(),
    var sourcePath: String = "",
    var sourceFormat: String = "",
    var warnings: MutableList<String> = mutableListOf()
) {
    fun isEmpty() = songs.isEmpty()
    fun first(): Song = songs.firstOrNull() ?: throw SheetError("没有转换出任何谱面")
    val size: Int get() = songs.size
}

// --------------------------------------------------------------------------- //
// JSON 字符串转义：与 Python json.dumps(ensure_ascii=False) 逐字节一致
// --------------------------------------------------------------------------- //
fun appendJsonString(sb: StringBuilder, s: String) {
    sb.append('"')
    var i = 0
    while (i < s.length) {
        val c = s[i]
        when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c == '\b' -> sb.append("\\b")
            c == '\u000C' -> sb.append("\\f")
            c.code < 0x20 -> sb.append("\\u").append(String.format(java.util.Locale.ROOT, "%04x", c.code))
            else -> sb.append(c)
        }
        i++
    }
    sb.append('"')
}

fun jsonString(s: String): String = StringBuilder(s.length + 2).also { appendJsonString(it, s) }.toString()
