package com.skyfire.piano.data

import com.skyfire.piano.core.json.MiniJson
import java.nio.charset.StandardCharsets

/** 单个谱面文件的解析结果（缓存条目）。 */
internal data class SongCacheEntry(
    val mtime: Long,
    val size: Long,
    val bpm: Double,
    val notes: Int,
    val durationMs: Long,
    val maxIndex: Int,
    val name: String,
    val error: String?,
) {
    fun toInfo(path: String, name: String) = SongInfo(
        path = path,
        name = name,
        bpm = bpm,
        notes = notes,
        durationMs = durationMs,
        maxIndex = maxIndex,
        size = size,
        mtime = mtime,
        error = error,
    )

    companion object {
        fun from(info: SongInfo) = SongCacheEntry(
            mtime = info.mtime,
            size = info.size,
            bpm = info.bpm,
            notes = info.notes,
            durationMs = info.durationMs,
            maxIndex = info.maxIndex,
            name = info.name,
            error = info.error,
        )
    }
}

/** sky-sheet-kit 转换出来的一个 txt：生成文件路径 + 它的解析结果。 */
internal data class ConvertedSheet(val path: String, val entry: SongCacheEntry)

/**
 * 「源文件本身不是能直接读的谱面」时的缓存：要么转出了一串 txt，要么压根不是谱。
 *
 * 没有这一层的话，ABC / 方格谱 / Sky乐谱加密 JSON / AutoJs 脚本每次刷新都要重新
 * 解密、重新转换、重新写文件 —— 目录里这类 JSON 一多，「刷新列表」就明显卡住。
 */
internal data class SourceCacheEntry(
    val mtime: Long,
    val size: Long,
    val skipped: Boolean,
    val outputs: List<ConvertedSheet>,
)

/**
 * 曲库索引的序列化。纯函数，方便 JVM 单测；SongRepo 只管读写文件。
 *
 * 现在落盘用二进制 `SKYIDX3`（[encode]），读取同时兼容：
 *
 * ```text
 * SKYIDX3   二进制：varint 计数 + UTF-8 字符串 + 8 字节 double，没有字段名和转义
 * SKYIDX2   行式文本（旧版写出）：E/S/O 行，Tab 分隔
 * { ... }   更早的 JSON 索引
 * ```
 *
 * 为什么换二进制：20,000 首的文本索引 3.27MB，在 MuMu 上读一次 838ms，其中解析 750ms
 * —— 每行要切 9 个字段、做 6 次字符串→数字转换、建 2 个子串。二进制按字节顺序读，
 * 数字是定长/varint，字符串只做一次 UTF-8 解码，解析时间降到几十毫秒（见
 * docs/progress_20261202_arch.md 的实测表）。旧格式仍然能读，下次落盘自动升级。
 */
internal object SheetIndex {

    private const val MAGIC_TEXT = "SKYIDX2"
    private const val MAGIC_BIN = "SKYIDX3\n"
    private val MAGIC_BIN_BYTES = MAGIC_BIN.toByteArray(StandardCharsets.US_ASCII)

    /** 索引格式：0 = 旧 JSON，2 = SKYIDX2 文本，3 = SKYIDX3 二进制 */
    const val FORMAT_JSON = 0
    const val FORMAT_TEXT = 2
    const val FORMAT_BINARY = 3

    // ---------------- 写：二进制 ----------------

    fun encode(
        entries: Map<String, SongCacheEntry>,
        sources: Map<String, SourceCacheEntry>,
        version: Long = 0,
        dirPath: String? = null,
        dirMtime: Long = 0,
    ): ByteArray {
        val w = Writer(64 + entries.size * 96 + sources.size * 120)
        w.raw(MAGIC_BIN_BYTES)
        w.uByte(FORMAT_BINARY)
        w.varLong(version)
        if (dirPath.isNullOrBlank()) {
            w.uByte(0)
        } else {
            w.uByte(1)
            w.str(dirPath)
            w.zigzag(dirMtime)
        }
        w.varLong(entries.size.toLong())
        for ((path, e) in entries) {
            w.str(path)
            w.entry(e)
        }
        w.varLong(sources.size.toLong())
        for ((path, s) in sources) {
            w.str(path)
            w.zigzag(s.mtime)
            w.varLong(s.size)
            w.uByte(if (s.skipped) 1 else 0)
            w.varLong(s.outputs.size.toLong())
            for (o in s.outputs) {
                w.str(o.path)
                w.entry(o.entry)
            }
        }
        return w.toByteArray()
    }

    private fun Writer.entry(e: SongCacheEntry) {
        str(e.name)
        zigzag(e.mtime)
        varLong(e.size)
        double(e.bpm)
        varLong(e.notes.toLong())
        zigzag(e.durationMs)
        varLong(e.maxIndex.toLong())
        str(e.error ?: "")
    }

    // ---------------- 读 ----------------

    /** 读字节：先看是不是二进制，不是就按 UTF-8 文本走旧格式。 */
    fun decode(bytes: ByteArray): Decoded {
        if (startsWith(bytes, MAGIC_BIN_BYTES)) {
            return runCatching { decodeBinary(bytes) }
                .getOrElse { Decoded(HashMap(), HashMap(), format = FORMAT_BINARY) }
        }
        return decode(String(bytes, StandardCharsets.UTF_8))
    }

    fun decode(text: String): Decoded {
        if (text.startsWith(MAGIC_TEXT)) {
            return runCatching { decodeV2(text) }
                .getOrElse { Decoded(HashMap(), HashMap(), format = FORMAT_TEXT) }
        }
        return runCatching { decodeLegacy(text) }
            .getOrElse { Decoded(HashMap(), HashMap(), format = FORMAT_JSON) }
    }

    class Decoded(
        val entries: HashMap<String, SongCacheEntry>,
        val sources: HashMap<String, SourceCacheEntry>,
        /** 写这份索引时的 App 版本；0 表示是旧格式（没这个字段） */
        val version: Long = 0,
        /** 索引对应的曲库目录；旧索引为空，只能重新列目录 */
        val dirPath: String? = null,
        /** 索引写入时曲库目录的 mtime；与当前一致时可跳过 readdir */
        val dirMtime: Long = 0,
        /** 来源格式，见 FORMAT_* */
        val format: Int = FORMAT_JSON,
    )

    private fun decodeBinary(bytes: ByteArray): Decoded {
        val r = Reader(bytes, MAGIC_BIN_BYTES.size)
        val format = r.uByte()
        require(format == FORMAT_BINARY) { "未知的二进制版本 $format" }
        val version = r.varLong()
        val entries = HashMap<String, SongCacheEntry>(1024)
        val sources = HashMap<String, SourceCacheEntry>(64)
        var dirPath: String? = null
        var dirMtime = 0L
        if (r.uByte() == 1) {
            dirPath = r.str()
            dirMtime = r.zigzag()
        }
        val entryCount = r.count(bytes.size / 8 + 1)
        repeat(entryCount) {
            entries[r.str()] = r.entry()
        }
        val sourceCount = r.count(bytes.size / 8 + 1)
        repeat(sourceCount) {
            val path = r.str()
            val mtime = r.zigzag()
            val size = r.varLong()
            val skipped = r.uByte() == 1
            val outCount = r.count(bytes.size / 8 + 1)
            val outputs = ArrayList<ConvertedSheet>(outCount)
            repeat(outCount) {
                val outPath = r.str()
                outputs.add(ConvertedSheet(outPath, r.entry()))
            }
            sources[path] = SourceCacheEntry(mtime, size, skipped, outputs)
        }
        require(r.exhausted()) { "索引尾部有多余字节" }
        return Decoded(entries, sources, version, dirPath, dirMtime, FORMAT_BINARY)
    }

    private fun Reader.entry(): SongCacheEntry {
        val name = str()
        val mtime = zigzag()
        val size = varLong()
        val bpm = double()
        val notes = varLong().toInt()
        val duration = zigzag()
        val maxIndex = varLong().toInt()
        val err = str()
        return SongCacheEntry(
            mtime = mtime,
            size = size,
            bpm = bpm,
            notes = notes,
            durationMs = duration,
            maxIndex = maxIndex,
            name = name,
            error = err.ifEmpty { null },
        )
    }

    // ---------------- 写：旧的文本格式（只给测试和排障用） ----------------

    fun encodeText(
        entries: Map<String, SongCacheEntry>,
        sources: Map<String, SourceCacheEntry>,
        version: Long = 0,
        dirPath: String? = null,
        dirMtime: Long = 0,
    ): String = buildString(32 + entries.size * 128 + sources.size * 160) {
        append(MAGIC_TEXT).append('\n')
        append("V\t").append(version).append('\n')
        if (!dirPath.isNullOrBlank()) {
            append("D\t").append(esc(dirPath)).append('\t').append(dirMtime).append('\n')
        }
        for ((path, e) in entries) {
            append("E\t").append(esc(path)).append('\t')
            append(e.mtime).append('\t')
            append(e.size).append('\t')
            append(e.bpm).append('\t')
            append(e.notes).append('\t')
            append(e.durationMs).append('\t')
            append(e.maxIndex).append('\t')
            append(esc(e.name)).append('\t')
            append(esc(e.error ?: "")).append('\n')
        }
        for ((path, s) in sources) {
            append("S\t").append(esc(path)).append('\t')
            append(s.mtime).append('\t')
            append(s.size).append('\t')
            append(if (s.skipped) '1' else '0').append('\n')
            for (o in s.outputs) {
                append("O\t").append(esc(o.path)).append('\t')
                append(o.entry.mtime).append('\t')
                append(o.entry.size).append('\t')
                append(o.entry.bpm).append('\t')
                append(o.entry.notes).append('\t')
                append(o.entry.durationMs).append('\t')
                append(o.entry.maxIndex).append('\t')
                append(esc(o.entry.name)).append('\t')
                append(esc(o.entry.error ?: "")).append('\n')
            }
        }
    }

    // ---------------- 旧的文本格式（只读兼容） ----------------

    private fun decodeV2(text: String): Decoded {
        val entries = HashMap<String, SongCacheEntry>()
        val sources = HashMap<String, SourceCacheEntry>()
        // 同一个源文件的多个输出：先攒起来，遇到下一个 S 再落进 sources
        var lastSrc: String? = null
        var lastOutputs: MutableList<ConvertedSheet>? = null
        var version = 0L
        var dirPath: String? = null
        var dirMtime = 0L

        fun flushSource() {
            val p = lastSrc ?: return
            val prev = sources[p] ?: return
            sources[p] = prev.copy(outputs = lastOutputs?.toList() ?: emptyList())
        }

        val lines = text.lineSequence()
        for (line in lines) {
            if (line.isEmpty()) continue
            when (line[0]) {
                'V' -> version = field(line, 1).toLongOrNull() ?: 0L
                'D' -> {
                    dirPath = unesc(field(line, 1))
                    dirMtime = field(line, 2).toLongOrNull() ?: 0L
                }
                'E' -> {
                    val path = unesc(field(line, 1))
                    if (path.isNotEmpty()) entries[path] = readEntry(line, 2)
                }
                'S' -> {
                    flushSource()
                    val path = unesc(field(line, 1))
                    if (path.isEmpty()) {
                        lastSrc = null
                        lastOutputs = null
                    } else {
                        sources[path] = SourceCacheEntry(
                            mtime = field(line, 2).toLongOrNull() ?: 0L,
                            size = field(line, 3).toLongOrNull() ?: 0L,
                            skipped = field(line, 4) == "1",
                            outputs = emptyList(),
                        )
                        lastSrc = path
                        lastOutputs = ArrayList()
                    }
                }
                'O' -> {
                    val outPath = unesc(field(line, 1))
                    if (outPath.isNotEmpty()) {
                        lastOutputs?.add(ConvertedSheet(outPath, readEntry(line, 2)))
                    }
                }
            }
        }
        flushSource()
        return Decoded(entries, sources, version, dirPath, dirMtime, FORMAT_TEXT)
    }

    /** 从第 [from] 个字段起读一个缓存条目：mtime, size, bpm, notes, duration, maxIndex, name, err */
    private fun readEntry(line: String, from: Int): SongCacheEntry {
        val err = unesc(field(line, from + 7))
        return SongCacheEntry(
            mtime = field(line, from).toLongOrNull() ?: 0L,
            size = field(line, from + 1).toLongOrNull() ?: 0L,
            bpm = field(line, from + 2).toDoubleOrNull() ?: 0.0,
            notes = field(line, from + 3).toIntOrNull() ?: 0,
            durationMs = field(line, from + 4).toLongOrNull() ?: 0L,
            maxIndex = field(line, from + 5).toIntOrNull() ?: 0,
            name = unesc(field(line, from + 6)),
            error = err.ifEmpty { null },
        )
    }

    /** 取第 [index] 个制表符分隔字段；不整行 split，少建一堆临时字符串。 */
    private fun field(line: String, index: Int): String {
        var start = 0
        var f = 0
        var i = 0
        while (i < line.length) {
            if (line[i] == '\t') {
                if (f == index) return line.substring(start, i)
                f++
                start = i + 1
            }
            i++
        }
        return if (f == index) line.substring(start) else ""
    }

    private fun esc(s: String): String {
        if (s.indexOf('\\') < 0 && s.indexOf('\t') < 0 && s.indexOf('\n') < 0 && s.indexOf('\r') < 0) return s
        val sb = StringBuilder(s.length + 8)
        for (c in s) when (c) {
            '\\' -> sb.append("\\\\")
            '\t' -> sb.append("\\t")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            else -> sb.append(c)
        }
        return sb.toString()
    }

    private fun unesc(s: String): String {
        if (s.indexOf('\\') < 0) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> { sb.append('\\'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    else -> { sb.append(c); i++ }
                }
            } else {
                sb.append(c); i++
            }
        }
        return sb.toString()
    }

    // ---------------- 旧 JSON 格式（只读兼容） ----------------

    private fun decodeLegacy(text: String): Decoded {
        val root = runCatching { MiniJson.parseObject(text) }.getOrNull()
            ?: return Decoded(HashMap(), HashMap(), format = FORMAT_JSON)
        val out = Decoded(
            entries = HashMap(),
            sources = HashMap(),
            version = (root["ver"] as? Number)?.toLong() ?: 0,
            dirPath = root["dir"] as? String,
            dirMtime = (root["dirMtime"] as? Number)?.toLong() ?: 0,
            format = FORMAT_JSON,
        )
        (root["entries"] as? Map<*, *>)?.forEach { (k, v) ->
            val path = k as? String ?: return@forEach
            val m = v as? Map<*, *> ?: return@forEach
            out.entries[path] = SongCacheEntry(
                mtime = (m["mtime"] as? Number)?.toLong() ?: 0,
                size = (m["size"] as? Number)?.toLong() ?: 0,
                bpm = (m["bpm"] as? Number)?.toDouble() ?: 0.0,
                notes = (m["notes"] as? Number)?.toInt() ?: 0,
                durationMs = (m["duration"] as? Number)?.toLong() ?: 0,
                maxIndex = (m["maxIndex"] as? Number)?.toInt() ?: 0,
                name = m["name"]?.toString().orEmpty(),
                error = m["err"]?.toString(),
            )
        }
        (root["sources"] as? Map<*, *>)?.forEach { (k, v) ->
            val path = k as? String ?: return@forEach
            val m = v as? Map<*, *> ?: return@forEach
            val outs = ArrayList<ConvertedSheet>()
            (m["out"] as? List<*>)?.forEach { item ->
                val o = item as? Map<*, *> ?: return@forEach
                val op = o["path"]?.toString() ?: return@forEach
                val e = o["e"] as? Map<*, *> ?: return@forEach
                outs.add(
                    ConvertedSheet(
                        path = op,
                        entry = SongCacheEntry(
                            mtime = (e["mtime"] as? Number)?.toLong() ?: 0,
                            size = (e["size"] as? Number)?.toLong() ?: 0,
                            bpm = (e["bpm"] as? Number)?.toDouble() ?: 0.0,
                            notes = (e["notes"] as? Number)?.toInt() ?: 0,
                            durationMs = (e["duration"] as? Number)?.toLong() ?: 0,
                            maxIndex = (e["maxIndex"] as? Number)?.toInt() ?: 0,
                            name = e["name"]?.toString().orEmpty(),
                            error = e["err"]?.toString(),
                        ),
                    )
                )
            }
            out.sources[path] = SourceCacheEntry(
                mtime = (m["mtime"] as? Number)?.toLong() ?: 0,
                size = (m["size"] as? Number)?.toLong() ?: 0,
                skipped = m["skipped"] == true,
                outputs = outs,
            )
        }
        return out
    }

    // ---------------- 二进制读写工具 ----------------

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) return false
        for (i in prefix.indices) if (bytes[i] != prefix[i]) return false
        return true
    }

    private class Writer(capacity: Int) {
        private var buf = ByteArray(capacity.coerceAtLeast(64))
        private var n = 0

        private fun ensure(k: Int) {
            if (n + k <= buf.size) return
            var cap = buf.size
            while (cap < n + k) cap = cap shl 1
            buf = buf.copyOf(cap)
        }

        fun uByte(v: Int) {
            ensure(1)
            buf[n++] = v.toByte()
        }

        fun raw(b: ByteArray) {
            ensure(b.size)
            System.arraycopy(b, 0, buf, n, b.size)
            n += b.size
        }

        fun varLong(value: Long) {
            var v = value
            while (true) {
                val b = (v and 0x7F).toInt()
                v = v ushr 7
                if (v == 0L) {
                    uByte(b)
                    return
                }
                uByte(b or 0x80)
            }
        }

        fun zigzag(v: Long) = varLong((v shl 1) xor (v shr 63))

        fun str(s: String) {
            if (s.isEmpty()) {
                uByte(0)
                return
            }
            val b = s.toByteArray(StandardCharsets.UTF_8)
            varLong(b.size.toLong())
            raw(b)
        }

        fun double(d: Double) {
            val bits = d.toRawBits()
            ensure(8)
            for (i in 0 until 8) buf[n++] = (bits ushr (i * 8)).toByte()
        }

        fun toByteArray(): ByteArray = buf.copyOf(n)
    }

    private class Reader(private val b: ByteArray, start: Int = 0) {
        private var p = start

        fun exhausted(): Boolean = p == b.size

        fun uByte(): Int {
            require(p < b.size) { "索引被截断" }
            return b[p++].toInt() and 0xFF
        }

        fun varLong(): Long {
            var shift = 0
            var out = 0L
            while (true) {
                val x = uByte()
                out = out or ((x and 0x7F).toLong() shl shift)
                if (x and 0x80 == 0) return out
                shift += 7
                require(shift <= 63) { "varint 过长" }
            }
        }

        fun zigzag(): Long {
            val v = varLong()
            return (v ushr 1) xor -(v and 1L)
        }

        /** 计数字段：负数/大得离谱的值直接判坏，避免恶意文件把 ArrayList 撑爆 */
        fun count(limit: Int): Int {
            val v = varLong()
            require(v in 0..limit.toLong()) { "计数越界 $v" }
            return v.toInt()
        }

        fun str(): String {
            val len = varLong()
            require(len in 0..(b.size - p).toLong()) { "字符串越界 $len" }
            val s = String(b, p, len.toInt(), StandardCharsets.UTF_8)
            p += len.toInt()
            return s
        }

        fun double(): Double {
            require(p + 8 <= b.size) { "double 越界" }
            var bits = 0L
            for (i in 0 until 8) bits = bits or ((b[p + i].toLong() and 0xFF) shl (i * 8))
            p += 8
            return Double.fromBits(bits)
        }
    }
}
