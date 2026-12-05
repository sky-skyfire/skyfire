package com.skyfire.piano.data

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File

/** 外部存储访问：默认走「所有文件访问权限」，没授权时退回应用专属目录。 */
object Storage {

    fun hasAllFilesAccess(): Boolean = Environment.isExternalStorageManager()

    fun canRead(dir: String): Boolean = runCatching { File(dir).let { it.isDirectory && it.canRead() } }
        .getOrDefault(false)

    fun ensureDir(dir: String): Boolean = runCatching { File(dir).let { it.isDirectory || it.mkdirs() } }
        .getOrDefault(false)

    /** 应用专属目录，永远可读写；没拿到全部文件权限时用它兜底。 */
    fun appSheetDir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "sheets").also { it.mkdirs() }

    /** 能直接读的 + 需要 sky-sheet-kit 转换的，全都收进来 */
    private val SHEET_EXT = setOf("txt", "json", "js", "abc", "zip", "text", "sheet", "skystudio")

    fun listSheets(
        dir: String,
        knownFiles: Collection<String> = emptySet(),
        /** 曲库目录由用户维护：按扩展名信任文件名，省掉每个 entry 的 stat；目录误入解析会失败，不会进列表。 */
        trustNames: Boolean = false,
    ): List<File> = runCatching {
        val root = File(dir).absoluteFile
        // 不要用 listFiles(filter)：过滤里每个 File.isFile 都会触发一次 stat。
        // 曲库有 4.8 万首时，这一下光列目录就要 50 秒以上（FUSE 上每个 entry 一次 IPC）。
        // 先只拿文件名，已知索引里的路径直接放行，只有新文件才 stat 确认是不是普通文件。
        val known = if (knownFiles.isEmpty()) null else knownFiles.toHashSet()
        val names = root.list() ?: return emptyList()
        names.asSequence()
            .filter { !it.startsWith(".") }
            .filter { it.substringAfterLast('.', "").lowercase() in SHEET_EXT }
            .map { File(root, it) }
            .filter { f ->
                !inQuarantine(root, f) &&
                    (trustNames || known?.contains(f.absolutePath) == true || f.isFile)
            }
            .toList()
    }.getOrDefault(emptyList())

    /**
     * 是不是躺在「无法解析」目录里。
     *
     * 那里面全是已经确认解析不了的东西，再解析一遍纯属浪费：一堆文件重新读、重新试着
     * 转换，最后还是失败。`listSheets` 只列当前层（本来就不会下去），这个判断是给
     * 「以后万一改成递归」兜底的，也顺手挡住曲库被指到子目录上的情况。
     *
     * 只在 [root] 之下判断：如果用户把曲库目录本身设成「无法解析」，那它就是普通目录。
     */
    internal fun inQuarantine(root: File, f: File): Boolean {
        val rootPath = root.absolutePath.trimEnd('/')
        var p = f.absoluteFile.parentFile ?: return false
        while (p.absolutePath.trimEnd('/') != rootPath) {
            if (!p.absolutePath.startsWith(rootPath)) return false
            if (p.name == SongRepo.QUARANTINE_DIR) return true
            p = p.parentFile ?: return false
        }
        return false
    }
}
