package com.skyfire.piano.data

import com.skysheet.Archive
import com.skysheet.ArchiveError

/**
 * 导入之前的粗筛。
 *
 * 不做沙箱，也不假装能查杀病毒 —— 只是把几类「明显不是乐谱」和「明显在坑人」的东西
 * 挡在曲库外面：
 *
 * - 可执行文件改个后缀冒充谱面（ELF / dex / class / PE / Mach-O / 静态库）
 * - 网页脚本片段（`<script>`、`javascript:`、`onerror=`）塞进 txt
 * - 压缩炸弹：解开后爆炸性变大、条目成千上万
 * - zip 里的路径穿越：`../`、绝对路径、`C:`，解包时能写到别的目录去
 *
 * 判定不通过的整份文件都不会落盘；解析失败（但文件本身没毛病）的会挪到
 * 「无法解析」目录，和曲库里扫出来的坏谱一起在设置里能看到原因。
 */
object SafetyScan {

    /** 单个文件上限：谱面再大也不会超过这个数，超过基本是别的什么东西 */
    const val MAX_FILE = 32L * 1024 * 1024

    private const val MAX_UNZIP = 256L * 1024 * 1024
    private const val MAX_ENTRIES = 2000
    private const val MAX_RATIO = 200L            // 压缩比超过 200:1 就当炸弹
    private const val RATIO_FLOOR = 8L * 1024 * 1024  // 小文件不算，免得误伤

    /** 认的扩展名；不在这里的直接拒，别让 APK 之类混进来 */
    val ALLOWED = setOf(
        "txt", "json", "js", "abc", "text", "sheet", "skystudio", "sky", "skysheet",
        // 压缩包：zip 最常用，tar/gz/bz2 系列也认（解包逻辑在 com.skysheet.Archive）
        "zip", "tar", "tar.gz", "tgz", "gz", "tar.bz2", "tbz", "tbz2", "bz2",
    )

    class Unsafe(message: String) : Exception(message)

    /** fatal 不为空 = 整份拒收；notes = 顺手记一笔的提醒 */
    data class Verdict(val fatal: String? = null, val notes: List<String> = emptyList()) {
        val ok: Boolean get() = fatal == null
    }

    fun check(
        displayName: String,
        data: ByteArray,
        password: String? = null,
        limits: Archive.Limits = Archive.Limits.DEFAULT,
        /** 压缩包里的条目没有扩展名也算正常，这时别卡后缀 */
        requireExt: Boolean = true,
    ): Verdict {
        val ext = displayName.substringAfterLast('.', "").lowercase()
        if (requireExt) {
            if (ext.isEmpty()) return Verdict("没有扩展名，看不出来是什么")
            if (ext !in ALLOWED) return Verdict("不是乐谱格式（.$ext）")
        }
        if (data.isEmpty()) return Verdict("空文件")

        // 换个后缀的可执行文件
        execKind(data)?.let { return Verdict("这其实是 $it，不是乐谱") }

        if (Archive.isArchive(data, displayName)) {
            // 压缩包按压缩后的大小算：炸弹另有压缩比 / 总量两道闸
            if (data.size > limits.maxInput) {
                return Verdict(
                    "文件太大：${data.size / 1048576}MB，上限 ${limits.maxInput / 1048576}MB"
                )
            }
            return scanArchive(data, displayName, password, limits)
        }
        if (data.size > MAX_FILE) {
            return Verdict("文件太大：${data.size / 1048576}MB，上限 ${MAX_FILE / 1048576}MB")
        }
        return scanText(data)
    }

    // ------------------------------------------------------------------ //

    private fun execKind(d: ByteArray): String? {
        fun at(i: Int) = d[i].toInt() and 0xFF
        if (d.size >= 4 && at(0) == 0x7F && at(1) == 0x45 && at(2) == 0x4C && at(3) == 0x46)
            return "Linux 可执行文件"
        if (d.size >= 8 && d[0] == 'd'.code.toByte() && d[1] == 'e'.code.toByte() &&
            d[2] == 'x'.code.toByte() && at(3) == 0x0A
        ) return "Android 的 dex"
        if (d.size >= 4 && at(0) == 0xCA && at(1) == 0xFE && at(2) == 0xBA && at(3) == 0xBE)
            return "Java class / Mach-O"
        if (d.size >= 2 && d[0] == 'M'.code.toByte() && d[1] == 'Z'.code.toByte())
            return "Windows 程序"
        if (d.size >= 8 && d[0] == '!'.code.toByte() && String(d, 1, 7, Charsets.US_ASCII) == "<arch>\n")
            return "静态库"
        return null
    }

    /** 文本谱：控制字符太多说明是二进制，再扫一眼网页脚本特征 */
    private fun scanText(data: ByteArray): Verdict {
        // 先按 BOM/常见编码解码再数控制字符：UTF-16 的谱面一半字节是 0x00，按字节数会把好谱判成二进制
        val text = runCatching { com.skysheet.decodeAny(data) }.getOrNull()
            ?: String(data, Charsets.ISO_8859_1)
        var ctrl = 0
        for (ch in text) {
            val c = ch.code
            if (c < 0x20 && c != 0x09 && c != 0x0A && c != 0x0D && c != 0x0C) ctrl++
        }
        if (ctrl > 64 && ctrl * 50 > text.length) {
            return Verdict("内容是二进制，不是文本谱")
        }

        // 只截前 256KB 找特征，整份转字符串太浪费
        val head = String(data, 0, minOf(data.size, 256 * 1024), Charsets.ISO_8859_1).lowercase()
        val hits = ArrayList<String>()
        if (head.contains("<script")) hits += "<script>"
        if (head.contains("javascript:")) hits += "javascript:"
        if (head.contains("onerror=")) hits += "onerror="
        if (head.contains("document.cookie")) hits += "document.cookie"
        if (hits.isNotEmpty()) {
            return Verdict("里面夹着网页脚本（${hits.joinToString("、")}），不当谱面处理")
        }
        return Verdict()
    }

    /**
     * 压缩包：结构、路径穿越、条目数、解压总量、压缩比全在 [Archive.read] 里把关
     * （抛 ArchiveError 就整份拒收）；这里只管包内有没有可执行文件、空条目。
     */
    private fun scanArchive(
        data: ByteArray,
        displayName: String,
        password: String?,
        limits: Archive.Limits,
    ): Verdict {
        val notes = ArrayList<String>()
        val entries = try {
            Archive.read(data, displayName, password, limits)
        } catch (e: ArchiveError) {
            return Verdict(e.message ?: "压缩包打不开")
        } catch (e: Exception) {
            return Verdict("压缩包损坏：${e.message ?: e.javaClass.simpleName}")
        }
        if (entries.isEmpty()) return Verdict("压缩包是空的")

        for (e in entries) {
            if (e.bytes.isEmpty()) {
                notes += "「${e.name}」是空的"
                continue
            }
            val head = e.bytes.copyOf(minOf(8, e.bytes.size))
            execKind(head)?.let { notes += "「${e.name}」其实是 $it，已跳过" }
        }
        return Verdict(notes = notes)
    }
}
