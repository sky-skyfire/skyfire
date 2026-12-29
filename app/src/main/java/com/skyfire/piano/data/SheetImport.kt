package com.skyfire.piano.data

import android.content.Context
import com.skyfire.piano.platform.Logx
import com.skysheet.convertBytes
import java.io.File
import java.security.MessageDigest

/**
 * 用 sky-sheet-kit 兜底。
 *
 * Sky Studio 原生只认自己那一套明文/加密 JSON，遇到这些就抓瞎：
 * ABC 文本谱、纯方格谱、光遇乐谱 App 的 AES 加密 JSON、AutoJs 弹琴脚本、zip 打包的合集。
 * 这里先统一转成标准 txt 塞进缓存目录，再让 [SongRepo] 照常解析 —— 上层完全无感。
 */
object SheetImport {

    private fun keyOf(path: String): String {
        val md5 = MessageDigest.getInstance("MD5").digest(path.toByteArray())
        return buildString { for (b in md5.take(5)) append("%02x".format(b.toInt() and 0xFF)) }
    }

    /**
     * 转换成功则返回生成出来的 txt 文件（可能是 0..n 个，zip 里可能有多首）。
     * 失败时把原因交给 [onError]：上层要区分「压根不是谱面」和「谱面坏了」。
     */
    fun convert(
        ctx: Context,
        src: File,
        onError: (String) -> Unit = {},
        password: String? = null,
    ): List<File> {
        val bytes = runCatching { src.readBytes() }.getOrNull() ?: return emptyList()
        if (bytes.isEmpty()) return emptyList()

        val res = runCatching { convertBytes(bytes, src.name, password = password) }.getOrElse {
            Logx.log("导入", "认不出来 ${src.name}: ${it.message}")
            onError(it.message ?: "")
            return emptyList()
        }
        if (res.songs.isEmpty()) return emptyList()

        // 按来源文件分目录，避免两个同名谱互相覆盖
        val outDir = File(File(ctx.filesDir, "converted"), keyOf(src.absolutePath)).apply { mkdirs() }
        val made = ArrayList<File>(res.songs.size)

        res.songs.forEachIndexed { i, song ->
            if (song.notes.isEmpty()) return@forEachIndexed
            val base = song.name.ifBlank { src.name.substringBeforeLast('.') }
                .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
                .trim()
                .take(60)
                .ifBlank { "sheet" }
            val suffix = if (res.songs.size > 1) "_${i + 1}" else ""
            val out = File(outDir, "$base$suffix.txt")
            runCatching { out.writeBytes(song.toTxtBytes("utf-8-raw")) }
                .onSuccess { made.add(out) }
                .onFailure { Logx.log("导入", "写不出来 ${out.name}: ${it.message}") }
        }
        Logx.log("导入", "${src.name} -> ${res.sourceFormat} ${made.size} 首")
        return made
    }
}
