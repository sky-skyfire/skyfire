package com.skysheet

import java.io.File

/**
 * 格式嗅探 + 分发，外加 zip 批量拆包。
 *
 * 上层 App 只需要：
 *
 *     val res = convertBytes(data, "x.js")     // zip 也行，会拆出多首
 */
data class Format(
    val name: String,
    val detect: (String) -> Boolean,
    val parse: (String, String, Int) -> List<Song>
)

val FORMATS: List<Format> = listOf(
    Format("skystudio-json", SkyStudio::detect) { t, f, _ -> SkyStudio.parse(t, f) },
    Format("skymusic-json", SkyMusic::detect) { t, f, _ -> SkyMusic.parse(t, f) },
    Format("abc", Abc::detect) { t, f, _ -> listOf(Abc.parse(t, f)) },
    Format("grid", Abc::detectGrid) { t, f, bpm -> listOf(Abc.parseGrid(t, f, bpm)) },
    Format("autojs", AutoJs::detect) { t, f, _ -> AutoJs.parse(t, f) }
)

/** 返回格式名；识别不了返回 "unknown"。 */
fun detectFormat(data: ByteArray, filename: String = ""): String {
    if (data.isEmpty()) return "unknown"
    if (data.size >= 2 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte()) return "zip"
    val text = decodeAny(data)
    for (fmt in FORMATS) {
        try {
            if (fmt.detect(text)) return fmt.name
        } catch (_: Exception) {
            continue
        }
    }
    return "unknown"
}

private fun dispatch(text: String, filename: String, gridBpm: Int): ConvertResult {
    for (fmt in FORMATS) {
        val hit = try { fmt.detect(text) } catch (_: Exception) { false }
        if (!hit) continue
        val songs = fmt.parse(text, filename, gridBpm).toMutableList()
        val res = ConvertResult(songs = songs, sourceFormat = fmt.name)
        for (s in songs) res.warnings.addAll(s.warnings)
        return res
    }
    throw SheetError("无法识别的谱面格式：${filename.ifEmpty { "<bytes>" }}")
}

/** 单文件转换。压缩包会自动展开（zip / tar / tar.gz / gz / bz2 …）。 */
fun convertBytes(
    data: ByteArray,
    filename: String = "",
    gridBpm: Int = 240,
    /** zip 有密码时用它解开 */
    password: String? = null,
): ConvertResult {
    if (data.isEmpty()) throw SheetError("空文件")
    if (Archive.isArchive(data, filename)) return convertArchive(data, filename, gridBpm, password)
    return dispatch(decodeAny(data), filename, gridBpm)
}

private fun convertArchive(
    data: ByteArray,
    filename: String,
    gridBpm: Int,
    password: String?,
): ConvertResult {
    val entries = try {
        Archive.read(data, filename, password)
    } catch (e: ArchiveError) {
        throw SheetError(e.message ?: "压缩包打不开")
    }
    val songs = ArrayList<Song>()
    val warnings = ArrayList<String>()

    for (entry in entries) {
        if (looksBinary(entry.bytes)) {
            warnings.add("跳过加密或损坏条目: ${entry.name}")
            continue
        }
        try {
            songs.addAll(convertBytes(entry.bytes, entry.name, gridBpm).songs)
        } catch (e: SheetError) {
            warnings.add("${entry.name}: ${e.message}")
        } catch (e: Exception) {
            warnings.add("${entry.name}: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
    return ConvertResult(
        songs = songs,
        sourceFormat = Archive.kind(data, filename),
        sourcePath = filename,
        warnings = warnings,
    )
}

fun convertPath(path: String, gridBpm: Int = 240): ConvertResult {
    val data = File(path).readBytes()
    val res = convertBytes(data, File(path).name, gridBpm)
    res.sourcePath = path
    return res
}

/** 一步到位：任意格式 -> 可直接落盘的 txt 字节（多首时取第一首）。 */
fun convertToTxt(data: ByteArray, filename: String = "", encoding: String = "utf-16-le", gridBpm: Int = 240): ByteArray =
    convertBytes(data, filename, gridBpm).first().toTxtBytes(encoding)

/** 把一首歌压成可比较的指纹（忽略 bpm，只看节拍位置和键位）。 */
fun signature(song: Song): List<Pair<Int, String>> {
    val slot = song.slotMs
    return song.notes.map { Pair(Math.floorDiv(it.time, slot), it.keyName) }
}

/** 去重：音符指纹相同 -> 留长的；曲名相同 -> 留长的。返回保持输入顺序。 */
fun dedupe(songs: List<Song>, byName: Boolean = true): List<Song> {
    val order = ArrayList<List<Pair<Int, String>>>()
    val best = LinkedHashMap<List<Pair<Int, String>>, Song>()
    for (s in songs) {
        val sig = signature(s)
        val cur = best[sig]
        if (cur == null || s.notes.size > cur.notes.size) {
            if (cur == null) order.add(sig)
            best[sig] = s
        }
    }
    val picked = order.map { best[it]!! }
    if (!byName) return picked

    val order2 = ArrayList<String>()
    val best2 = LinkedHashMap<String, Song>()
    for (s in picked) {
        val key = pyStrip(s.name)
        val cur = best2[key]
        if (cur == null || s.notes.size > cur.notes.size) {
            if (cur == null) order2.add(key)
            best2[key] = s
        }
    }
    return order2.map { best2[it]!! }
}
