package com.skyfire.piano.data

import android.content.Context
import com.skyfire.piano.platform.Logx
import java.io.File
import java.io.FileOutputStream

object CloudLibrary {

    /** 云端下载不混进本地曲库：Sky音乐/云曲库/<plugin id>/。 */
    fun dirFor(plugin: CloudPlugin): File =
        File(StoragePaths.cloudLibraryDir(), plugin.id).apply { mkdirs() }

    /** 已经下过就直接复用，不重复请求、不生成 (2) 副本。 */
    fun existingFile(plugin: CloudPlugin, name: String): File? =
        File(dirFor(plugin), "${safeStem(name)}.txt").takeIf { it.isFile }

    /**
     * 曲名 → 落盘文件名（不含扩展名）。云列表给「已下载」标记时，
     * 索引里的名字可能带 ` #id`，不能直接和文件名比较。
     */
    fun stemOf(name: String): String = safeStem(name)

    /** 当前插件已下载的全部曲目 stem（一次目录扫描，列表侧只读内存 Set）。 */
    fun downloadedStems(plugin: CloudPlugin): Set<String> =
        dirFor(plugin).listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.extension.equals("txt", ignoreCase = true) }
            ?.map { it.nameWithoutExtension }
            ?.toSet()
            ?: emptySet()

    /**
     * 保存到专用云曲库目录。同名同插件的文件已存在时直接返回旧文件；
     * 不做覆盖，避免用户手动改过的版本被云端静默替换。
     */
    fun save(ctx: Context, prefs: Prefs, plugin: CloudPlugin, name: String, raw: String): File {
        val dir = dirFor(plugin)
        val target = File(dir, "${safeStem(name)}.txt")
        if (target.isFile) return target
        val tmp = File(dir, ".${target.name}.downloading")
        try {
            val bytes = raw.toByteArray(Charsets.UTF_16LE)
            FileOutputStream(tmp).use { out ->
                out.write(0xFF)
                out.write(0xFE)
                out.write(bytes)
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            Logx.log("云曲库", "下载 ${plugin.id} -> ${target.absolutePath} (${target.length()}B)")
            return target
        } catch (e: Exception) {
            tmp.delete()
            throw CloudException("写入云曲库失败：${e.message}", e)
        }
    }

    private fun safeStem(name: String): String {
        // 小鱼适配器会在曲名后带「#id」用于回查谱面，落盘文件名不保留编号
        val stripped = name.substringBeforeLast('.', name).replace(Regex("\\s*#\\d+\\s*$"), "")
        val raw = stripped.ifBlank { "cloud" }
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            sb.append(
                if (ch.isLetterOrDigit() || ch == ' ' || ch == '-' || ch == '_' || ch == '.') ch
                else '_'
            )
        }
        return sb.toString().trim().take(80).ifBlank { "cloud" }
    }
}
