package com.skyfire.piano.data

import android.content.Context
import android.net.Uri
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.editor.audio.SampleLoader
import java.io.File
import java.util.zip.ZipInputStream

/**
 * 乐器采样：随包带的和用户导入的放一起管。
 *
 * - 随包的只有 Piano，在 assets/instruments/Piano/0..14.pcm（内容是 wav）
 * - 导入的在 filesDir/instruments/<名字>/0..14.wav
 *
 * 插件包就是一个 zip：根目录放 instrument.json（可选）+ 15 个 wav，
 * 或者整包套一层文件夹也认。
 */
object InstrumentStore {

    const val MANIFEST = "instrument.json"
    const val KEY_COUNT = 15

    /** 插件包放在曲库旁边，方便用户自己拷来拷去 */
    const val PACK_DIR = "乐器插件"

    /** 音色名 → 中文：磁盘上、谱面里还是英文键，界面上显示中文 */
    private val NAMES = mapOf(
        "Piano" to "钢琴",
        "Electric Piano" to "电钢琴",
        "Harp" to "竖琴",
        "Guitar" to "吉他",
        "Violin" to "小提琴",
        "Flute" to "笛子",
        "Pan Flute" to "排箫",
        "Pipa" to "琵琶",
        "Saxophone" to "萨克斯",
        "Xylophone" to "颤音琴",
        "Bass" to "贝斯",
        "Bassoon" to "巴松管",
        "Aurora" to "极光人声",
        "Electric Guitar" to "电吉他",
        "Orff" to "奥尔夫",
        "Ukulele" to "尤克里里",
        "Winter Piano" to "冬之钢琴",
    )

    /** 给界面用的名字；认不出来的（用户自己起的名）原样返回 */
    fun display(name: String): String = NAMES[name] ?: name

    fun root(ctx: Context): File = File(ctx.filesDir, "instruments").apply { mkdirs() }

    /** 随包带的（assets 里那几套） */
    fun builtin(ctx: Context): List<String> = runCatching {
        ctx.assets.list("instruments")?.filter { it.isNotBlank() }?.sorted().orEmpty()
    }.getOrDefault(emptyList())

    /** 用户导入的 */
    fun installed(ctx: Context): List<String> = runCatching {
        root(ctx).listFiles { f -> f.isDirectory && sampleCount(f) > 0 }
            ?.map { it.name }?.sorted().orEmpty()
    }.getOrDefault(emptyList())

    /** 钢琴排第一，其余按名字排 —— 弹窗第一眼就是默认音色 */
    fun all(ctx: Context): List<String> =
        (builtin(ctx) + installed(ctx)).distinct()
            .sortedWith(compareBy({ it != "Piano" }, { it }))

    fun isBuiltin(ctx: Context, name: String): Boolean = name in builtin(ctx)

    fun sampleCount(dir: File): Int =
        (0 until KEY_COUNT).count { File(dir, "$it.wav").isFile }

    fun sizeBytes(ctx: Context, name: String): Long {
        val dir = File(root(ctx), name)
        if (!dir.isDirectory) return 0
        return dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0
    }

    fun sampleFile(ctx: Context, name: String, key: Int): File? =
        File(File(root(ctx), name), "$key.wav").takeIf { it.isFile }

    /**
     * 读一个采样：先看用户导入的，没有再退回 assets。
     * 读不到就抛（调用方自己包 runCatching，缺音色不该把播放整条链路带崩）。
     *
     * 内置采样存在 assets 时用 `.pcm` 扩展名：AAPT2 对 `.wav` 等媒体扩展名
     * 默认不压缩（跟我们有没有写 noCompress 无关），改扩展名后 deflate 才能把
     * 15 个采样从 2.67MB 压到 1.79MB。老名字 `.wav` 仍然兜底。
     */
    fun readSample(ctx: Context, name: String, key: Int): ByteArray {
        sampleFile(ctx, name, key)?.let { return it.readBytes() }
        runCatching {
            ctx.assets.open("instruments/$name/$key.pcm").use { it.readBytes() }
        }.getOrNull()?.let { return it }
        return ctx.assets.open("instruments/$name/$key.wav").use { it.readBytes() }
    }

    /** 给 Sampler 用的加载器 */
    fun loader(ctx: Context): SampleLoader =
        SampleLoader { instrument, key -> readSample(ctx, instrument, key) }

    data class Imported(val name: String, val keys: Int, val bytes: Long)

    /**
     * 导入插件包：一套也行，一整包也行。
     *
     * 认这三种排法：
     *   1. 根目录直接放 0..14.wav        → 一套，名字用 fallbackName
     *   2. <文件夹>/0..14.wav            → 每个文件夹一套，文件夹名当名字
     *   3. 上面两种混着放                 → 都装
     *
     * 文件夹里的 instrument.json（{"name": "Harp"}）优先于文件夹名。
     * 失败抛异常，调用方负责提示。
     */
    fun import(ctx: Context, stream: ZipInputStream, fallbackName: String): List<Imported> {
        val tmpRoot = File(root(ctx), ".importing").apply {
            deleteRecursively()
            mkdirs()
        }
        val declared = HashMap<String, String>()   // 文件夹 → manifest 里的名字
        try {
            while (true) {
                val e = stream.nextEntry ?: break
                if (e.isDirectory) continue
                val path = e.name.replace('\\', '/')
                val leaf = path.substringAfterLast('/')
                if (leaf.isBlank() || leaf.startsWith(".")) continue
                val folder = path.substringBeforeLast('/', "")

                if (leaf == MANIFEST) {
                    val text = stream.readBytes().toString(Charsets.UTF_8)
                    parseName(text)?.let { declared[folder] = it }
                    continue
                }
                if (!leaf.endsWith(".wav", ignoreCase = true)) continue
                // 只认 0..14.wav，别的（说明、封面、sf2）忽略
                val key = leaf.substringBefore('.').toIntOrNull() ?: continue
                if (key !in 0 until KEY_COUNT) continue

                val dir = if (folder.isEmpty()) tmpRoot else File(tmpRoot, sanitize(folder))
                dir.mkdirs()
                File(dir, "$key.wav").writeBytes(stream.readBytes())
            }
        } finally {
            runCatching { stream.close() }
        }

        val out = ArrayList<Imported>()
        // 根目录散装的（老格式：一个 zip 一套）
        if (sampleCount(tmpRoot) > 0) {
            out += promote(ctx, tmpRoot, declared[""] ?: fallbackName, move = false)
        }
        // 每个子文件夹一套
        tmpRoot.listFiles { f -> f.isDirectory }?.sortedBy { it.name }?.forEach { d ->
            if (sampleCount(d) == 0) return@forEach
            out += promote(ctx, d, declared[d.name] ?: d.name, move = true)
        }
        tmpRoot.deleteRecursively()

        if (out.isEmpty()) throw IllegalStateException("包里没有 0..14.wav")
        Logx.log("乐器", "导入 ${out.size} 套：" + out.joinToString("、") { "${it.name}(${it.keys})" })
        return out
    }

    /** 把解出来的一套搬到 filesDir/instruments/<名字> */
    private fun promote(ctx: Context, dir: File, rawName: String, move: Boolean): Imported {
        val safe = sanitize(rawName)
        val dest = File(root(ctx), safe)
        dest.deleteRecursively()
        dest.mkdirs()
        var count = 0
        for (k in 0 until KEY_COUNT) {
            val src = File(dir, "$k.wav")
            if (!src.isFile) continue
            src.copyTo(File(dest, "$k.wav"), overwrite = true)
            count++
        }
        if (move) dir.deleteRecursively()
        return Imported(safe, count, sizeBytes(ctx, safe))
    }

    /** 插件包目录：曲库旁边一个「乐器插件」，用户把 zip 丢进去就能一键导入 */
    fun packDir(): File = StoragePaths.packDir()

    fun packsIn(dir: File = packDir()): List<File> = runCatching {
        dir.listFiles { f -> f.isFile && f.extension.equals("zip", true) }?.sortedBy { it.name } ?: emptyList()
    }.getOrDefault(emptyList())

    /** 从磁盘上的 zip 导入（可能一次装进好几套） */
    fun importFile(ctx: Context, file: File): List<Imported> =
        file.inputStream().use { input ->
            import(ctx, java.util.zip.ZipInputStream(input), file.nameWithoutExtension)
        }

    fun delete(ctx: Context, name: String): Boolean {
        if (isBuiltin(ctx, name)) return false
        val dir = File(root(ctx), name)
        return runCatching { dir.deleteRecursively() }.getOrDefault(false)
    }

    /** 扫一遍可用的乐器数量（给设置页显示） */
    fun summary(ctx: Context): String {
        val b = builtin(ctx).size
        val i = installed(ctx).size
        return "内置 $b 套 · 已导入 $i 套"
    }

    private fun parseName(json: String): String? {
        // 不引 JSON 库：manifest 只有 name 一个字段有用
        val m = Regex("\"name\"\\s*:\\s*\"([^\"]+)\"").find(json) ?: return null
        return m.groupValues[1].trim().ifBlank { null }
    }

    private fun sanitize(name: String): String {
        val s = name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40)
        return s.ifBlank { "乐器" }
    }
}
