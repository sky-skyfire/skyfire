package com.skyfire.piano.data

import android.os.Environment
import com.skyfire.piano.platform.Logx
import java.io.File

/**
 * 外部存储里的固定目录。
 *
 * 统一放在 `Sky音乐/` 下面：
 *
 * ```
 * Sky音乐/
 * ├─ 曲库/        谱面（默认曲库，无法解析/、编辑器备份/ 也在里面）
 * ├─ 乐器插件/    zip 乐器包
 * ├─ 云曲库插件/  zip 云曲库插件包（声明式，只读接口，不执行代码）
 * ├─ 云曲库/      从云端下载的谱面（按插件分子目录，不混进本地曲库）
 * ├─ 转换输出/    格式转换出来的 txt
 * └─ 导入明细/    每次导入的完整报告
 * ```
 *
 * 旧版本的默认曲库是 `SkyTunes音乐/本地乐谱`，中间版本短暂用过 `Sky音乐/本地乐谱`。
 * 首次启动会把旧曲库改名到 `Sky音乐/曲库`（同分区元数据操作，不搬文件），
 * 并把曲库索引里的路径前缀一起迁走；用户自定义过路径就不动。
 */
object StoragePaths {

    const val ROOT_NAME = "Sky音乐"
    const val LEGACY_ROOT_NAME = "SkyTunes音乐"
    const val LIBRARY_DIR_NAME = "曲库"
    const val PACK_DIR_NAME = "乐器插件"
    const val CLOUD_PLUGIN_DIR_NAME = "云曲库插件"
    const val CLOUD_LIBRARY_DIR_NAME = "云曲库"
    const val CONVERT_DIR_NAME = "转换输出"
    const val IMPORT_LOG_DIR_NAME = "导入明细"

    const val DEFAULT_SHEET_PATH = "/storage/emulated/0/$ROOT_NAME/$LIBRARY_DIR_NAME/"
    const val LEGACY_DEFAULT_SHEET_PATH = "/storage/emulated/0/$LEGACY_ROOT_NAME/本地乐谱/"
    const val PREVIOUS_DEFAULT_SHEET_PATH = "/storage/emulated/0/$ROOT_NAME/本地乐谱/"

    fun root(): File = File(Environment.getExternalStorageDirectory(), ROOT_NAME)

    fun legacyRoot(): File = File(Environment.getExternalStorageDirectory(), LEGACY_ROOT_NAME)

    fun libraryDir(): File = File(root(), LIBRARY_DIR_NAME)

    fun packDir(): File = File(root(), PACK_DIR_NAME)

    fun cloudPluginDir(): File = File(root(), CLOUD_PLUGIN_DIR_NAME)

    fun cloudLibraryDir(): File = File(root(), CLOUD_LIBRARY_DIR_NAME)

    fun convertDir(): File = File(root(), CONVERT_DIR_NAME)

    fun importLogDir(): File = File(root(), IMPORT_LOG_DIR_NAME)

    fun rootPath(): String = root().absolutePath

    fun legacyRootPath(): String = legacyRoot().absolutePath

    fun libraryPath(): String = libraryDir().absolutePath

    fun legacyLibraryPath(): String = File(legacyRoot(), "本地乐谱").absolutePath

    fun previousLibraryPath(): String = File(root(), "本地乐谱").absolutePath

    /** 把 Sky音乐 下的几个目录先建好，用户打开文件管理器就能看见。 */
    fun ensureLayout() {
        listOf(root(), libraryDir(), packDir(), cloudPluginDir(), cloudLibraryDir(), convertDir(), importLogDir()).forEach {
            runCatching { it.mkdirs() }
        }
    }

    /**
     * 把旧版默认曲库迁到 `Sky音乐/曲库`。
     *
     * @return 被移动过的旧曲库路径前缀（可能 0 或 1 个），调用方拿去改曲库索引。
     */
    fun migrateLegacyLayout(prefs: Prefs): List<String> {
        // 没存过 = 一直用默认值；这时 getter 已经返回新名字，要看磁盘上真实存的值
        val stored = prefs.storedSheetPath
        if (stored != null &&
            stored != LEGACY_DEFAULT_SHEET_PATH &&
            stored != PREVIOUS_DEFAULT_SHEET_PATH
        ) {
            return emptyList()
        }

        root().mkdirs()
        val dest = libraryDir()
        val source = listOf(
            File(legacyRoot(), "本地乐谱"),
            File(root(), "本地乐谱"),
        ).firstOrNull { it.isDirectory }

        // ensureLayout 可能先把空的 曲库/ 建出来了；空目录可以删掉再改名，
        // 不然后面的判断会把「空壳」当成已有曲库，旧谱面永远迁不过来。
        if (dest.isDirectory && dest.list()?.isEmpty() != false) {
            runCatching { dest.delete() }
        }

        val moved = ArrayList<String>(1)
        if (source != null && !dest.exists()) {
            if (runCatching { source.renameTo(dest) }.getOrDefault(false)) {
                moved += source.absolutePath
                Logx.log("存储", "曲库已从 ${source.absolutePath} 迁到 ${dest.absolutePath}")
            } else {
                Logx.log("存储", "曲库改名失败，继续用 ${source.absolutePath}")
                prefs.sheetPath = source.absolutePath.trimEnd('/') + "/"
                ensureLayout()
                return emptyList()
            }
        } else if (source != null && dest.exists()) {
            // 两边都有东西就不合并（合并失败会丢文件），继续用旧曲库
            Logx.log("存储", "$LIBRARY_DIR_NAME 已有内容，旧曲库保留在原处")
            prefs.sheetPath = source.absolutePath.trimEnd('/') + "/"
            ensureLayout()
            return emptyList()
        }

        // 乐器插件也搬过来；ensureLayout 建出来的空目录先删掉
        val legacyPacks = File(legacyRoot(), PACK_DIR_NAME)
        if (packDir().isDirectory && packDir().list()?.isEmpty() != false) {
            runCatching { packDir().delete() }
        }
        if (!packDir().exists() && legacyPacks.isDirectory) {
            runCatching { legacyPacks.renameTo(packDir()) }
                .onFailure { Logx.log("存储", "乐器插件目录迁移失败：${it.message}") }
        }

        prefs.sheetPath = DEFAULT_SHEET_PATH
        ensureLayout()
        return moved
    }

}
