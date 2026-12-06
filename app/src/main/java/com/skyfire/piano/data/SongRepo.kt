package com.skyfire.piano.data

import android.content.Context
import com.skyfire.piano.core.Logx
import com.skyfire.piano.core.ScanProgress
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.Sheet
import com.skyfire.piano.core.sheet.SheetFormatException
import com.skyfire.piano.core.sheet.SheetParser
import com.skyfire.piano.core.sheet.TextDecode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.text.CollationKey
import java.text.Collator
import java.util.Locale

/** 解析不了的文件：列在「无法解析」页里，可以一键挪到单独目录。 */
data class BadFile(
    val path: String,
    val name: String,
    val reason: String,
    val size: Long,
)

/** 挪走的结果 */
data class Quarantine(
    val moved: Int,
    val failed: Int,
    val dir: String,
)

data class SongInfo(
    val path: String,
    val name: String,
    val bpm: Double,
    val notes: Int,
    val durationMs: Long,
    val maxIndex: Int,
    val size: Long,
    val mtime: Long,
    val error: String? = null,
) {
    val playable: Boolean get() = error == null && notes > 0

    /**
     * 列表显示用的名字（去掉扩展名）。在构造时算一次：
     * 20 行一组的列表每个滚动帧都要用，以前每行每帧 substringBeforeLast 一次。
     */
    val displayName: String = name.substringBeforeLast('.')
}

/**
 * 乐谱目录扫描 + 解析结果索引。
 *
 * 目录里几百首谱面时，刷新列表的开销全在「读文件 + 解析」，所以这里做两层缓存：
 *
 *  1. 能直接解析的谱面：path + mtime + size 命中就不再碰文件；
 *  2. 源文件本身不是谱面的（ABC / 方格谱 / Sky乐谱加密 JSON / AutoJs 脚本 / zip）：
 *     缓存「转换出了哪几个 txt」或者「压根不是谱」，命中直接复用。
 *
 * 第二层是关键。以前这类文件每次刷新都要重走 sky-sheet-kit：解密、重新解析、把 txt
 * 重新写一遍，一首几十毫秒；目录里这种 JSON 一多，刷新就能卡住好几秒。
 *
 * 没命中的文件（首扫、或者刚改过的）并行解析，不再一首一首排队。
 */
class SongRepo(private val ctx: Context, private val prefs: Prefs) {

    companion object {
        /** 解析不了的文件挪到这里（乐谱目录下的子目录，扫描只认文件，所以不会再列出来） */
        const val QUARANTINE_DIR = "无法解析"

        /**
         * 进程内只留一份索引。
         *
         * 主界面和悬浮面板以前各 new 一个 SongRepo：同一份索引读两遍、目录扫两遍，
         * 两万首时内存里还压着两份缓存。索引是按 mtime 命中即可的只读数据，
         * 共用一个实例既省内存也省一遍冷启动解析。
         */
        @Volatile
        private var shared: SongRepo? = null

        fun get(ctx: Context, prefs: Prefs): SongRepo =
            shared ?: synchronized(this) {
                shared ?: SongRepo(ctx.applicationContext, prefs).also { shared = it }
            }
    }

    private val indexFile = File(ctx.filesDir, "sheet_index.json")
    private val cache = HashMap<String, SongCacheEntry>()
    private val sources = HashMap<String, SourceCacheEntry>()

    /** 同一时间只跑一轮扫描：主界面启动、悬浮面板、导入后刷新可能同时进来 */
    private val scanLock = Mutex()

    private var indexLoaded = false

    /** 上次索引对应的曲库目录和目录 mtime；两者都没变时可以跳过 readdir。 */
    private var cachedDirPath: String? = null
    private var cachedDirMtime = 0L

    /**
     * 索引两万多条、几 MB，解析一次要几十到几百毫秒。
     * 这个类是在 Activity 构造期 new 出来的，放在 init 里读会把首帧卡住，
     * 所以推迟到第一次 scan（已经在 IO 线程里）再读。
     */
    private fun ensureIndex() {
        if (indexLoaded) return
        indexLoaded = true
        loadCache()
    }

    /**
     * 扫描乐谱目录。
     *
     * @param onBatch 边扫边回调（已排序的当前快照, 已处理, 总数），在 IO 线程调用。
     *   一万多首冷扫要几十秒，等扫完再出列表等于干等；传了它就能扫到一批列一批。
     *   回调有节流（约 350ms 一次、至少新增 120 首），不会把 UI 刷爆。
     */
    suspend fun scan(onBatch: ((List<SongInfo>, Int, Int) -> Unit)? = null): List<SongInfo> = withContext(Dispatchers.IO) {
        // 主界面启动、悬浮面板、导入后刷新可能同时触发扫描：串行执行，别让两轮
        // 扫描同时抢 FUSE（一遍两万次 stat 已经够慢了，跑两遍就是双倍等待）
        scanLock.withLock { scanLocked(onBatch) }
    }

    private suspend fun scanLocked(onBatch: ((List<SongInfo>, Int, Int) -> Unit)? = null): List<SongInfo> {
        ensureIndex()
        // 首次启动时如果还没拿到「全部文件访问」，扫描会把每首都记成 EACCES；
        // 用户随后在设置里授权后，这些失败缓存会一直命中，导致曲库永远只剩少数几首。
        // 只要现在已有全盘权限，就把权限类失败条目丢掉重试一次。
        var retriedDenied = false
        if (Storage.hasAllFilesAccess()) {
            val before = cache.size
            cache.entries.removeAll { (_, entry) ->
                val err = entry.error ?: return@removeAll false
                err.contains("EACCES", ignoreCase = true) ||
                    err.contains("Permission denied", ignoreCase = true)
            }
            val dropped = before - cache.size
            if (dropped > 0) {
                retriedDenied = true
                Logx.log("曲库", "已获得全部文件访问权限，重试 $dropped 个之前 EACCES 的谱面")
            }
        }
        val started = System.currentTimeMillis()
        val dir = prefs.sheetPath
        val dirMtime = runCatching { File(dir).lastModified() }.getOrDefault(0L)
        val tList = System.currentTimeMillis()
        val files = cachedListing(dir, dirMtime) ?: Storage.listSheets(
            dir,
            // 目录 mtime 变了才走到这里；索引里的路径是已知文件，不必再逐个 isFile。
            cache.keys + sources.keys,
            trustNames = true,
        )
        val listMs = System.currentTimeMillis() - tList
        if (files.isEmpty()) {
            ScanProgress.end()
            return emptyList()
        }
        // 第一次（数据被清过/刚换目录）要把每首都读一遍，一万多首时是几十秒，
        // 界面靠这个进度知道还在干活。异常也要收尾，不然进度条永远挂着。
        ScanProgress.begin(files.size)
        return try {

        var changed = retriedDenied
        if (cachedDirPath != dir || cachedDirMtime != dirMtime) changed = true
        val out = ArrayList<SongInfo>(files.size)
        val todo = ArrayList<File>()

        // 第一遍：缓存能命中就直接出结果，只有没见过的才进待办。
        // stat 一万多个文件在 FUSE 上并不便宜，分几路并行做。
        val tStat = System.currentTimeMillis()
        val lanes = lanesFor(files.size)
        val buckets = Array(lanes) { ArrayList<File>() }
        files.forEachIndexed { i, f -> buckets[i % lanes].add(f) }
        val checked = coroutineScope {
            buckets.filter { it.isNotEmpty() }.map { bucket ->
                async(Dispatchers.IO) { bucket.map { f -> f to cachedFor(f) } }
            }.awaitAll()
        }
        for (list in checked) {
            for ((f, cached) in list) {
                if (cached != null) out.addAll(cached) else todo.add(f)
            }
        }

        val statMs = System.currentTimeMillis() - tStat
        // 缓存命中的直接算已完成
        ScanProgress.tick(files.size - todo.size)

        // 排序键缓存在这里，边扫边出列表和最后那次排序共用
        val collator = Collator.getInstance(Locale.CHINA).apply { strength = Collator.PRIMARY }
        val pub = PartialPublisher(collator, onBatch, files.size)
        // 全缓存命中时 out 就是最终结果，下面统一排一次就行；再强制排一遍纯属浪费
        if (todo.isNotEmpty()) pub.maybe(out, files.size - todo.size, force = true)

        // 第二遍：没缓存的并行查（首扫或文件刚改动时才会走到）。
        // 每查完一首就落进索引并且可以马上出现在列表里，不用等整轮跑完。
        val tParse = System.currentTimeMillis()
        val tickEvery = when {
            files.size >= 5000 -> 40
            files.size >= 2000 -> 20
            files.size >= 500 -> 8
            else -> 1
        }
        if (todo.isNotEmpty()) {
            val base = files.size - todo.size
            var doneCount = 0
            investigateStream(todo) { f, r ->
                val path = f.absolutePath
                when (r) {
                    is Outcome.Direct -> {
                        sources.remove(path)
                        cache[path] = SongCacheEntry.from(r.info)
                        out.add(r.info)
                    }
                    is Outcome.Converted -> {
                        cache.remove(path)
                        val st = stamp(f)
                        sources[path] = SourceCacheEntry(
                            mtime = if (st != null) st[0] else f.lastModified(),
                            size = if (st != null) st[1] else f.length(),
                            skipped = false,
                            outputs = r.items.map { ConvertedSheet(it.path, SongCacheEntry.from(it)) },
                        )
                        out.addAll(r.items)
                    }
                    Outcome.Skipped -> {
                        cache.remove(path)
                        val st = stamp(f)
                        sources[path] = SourceCacheEntry(
                            mtime = if (st != null) st[0] else f.lastModified(),
                            size = if (st != null) st[1] else f.length(),
                            skipped = true,
                            outputs = emptyList(),
                        )
                        Logx.log("曲库", "跳过 ${f.name}（不是琴谱脚本）")
                    }
                    is Outcome.Failed -> {
                        // 坏文件只记进索引，不进乐谱列表：它们有自己的「无法解析」页
                        sources.remove(path)
                        cache[path] = SongCacheEntry.from(r.info)
                    }
                }
                changed = true
                doneCount++
                // 两万首时每首写一次 Compose 进度太碎；每 40 首刷一次足够
                if (doneCount == todo.size || doneCount % tickEvery == 0) {
                    ScanProgress.tick(base + doneCount)
                }
                pub.maybe(out, base + doneCount)
            }
        }

        // 清掉已删除文件的缓存
        val parseMs = System.currentTimeMillis() - tParse
        val alive = files.map { it.absolutePath }.toHashSet()
        if (cache.keys.retainAll(alive)) changed = true
        if (sources.keys.retainAll(alive)) changed = true

        // 记下这份清单对应的目录状态。扫描期间目录又变了（有人往里拷文件）就不记，
        // 免得下次启动误信索引、跳过 readdir 漏掉新文件。
        val dirStill = runCatching { File(dir).lastModified() }.getOrDefault(0L)
        if (dirStill == dirMtime) {
            cachedDirPath = dir
            cachedDirMtime = dirMtime
        } else {
            cachedDirPath = null
            cachedDirMtime = 0L
            changed = true
        }
        val tSave = System.currentTimeMillis()
        if (changed) saveCache()
        val saveMs = System.currentTimeMillis() - tSave
        val tSort = System.currentTimeMillis()

        // 一万多首时 Collator.compare 要跑十几万次；排序键在 PartialPublisher 里已经缓过，
        // 这里直接复用，比较退化成字节数组比较。
        //
        // 热启动（全部命中缓存、目录没变、没有增删）时 out 和上次的快照是同一批路径：
        // 直接返回快照，省掉一轮 20k 条的排序（MuMu 上实测 373–412ms）。changed 为 false
        // 本身就意味着「每个文件都命中且没有 retainAll 删键、目录 mtime 没变」，
        // 再加一个 size 相等兜底即可。
        val sorted = snapshotCache?.takeIf { !changed && it.size == out.size } ?: pub.sorted(out)

        // 每次都打一行：全缓存命中时也要能看出「这次到底有没有干活」
        val sortMs = System.currentTimeMillis() - tSort
        val ms = System.currentTimeMillis() - started
        val perFile = if (todo.isEmpty()) 0.0 else parseMs.toDouble() / todo.size
        Logx.log(
            "曲库",
            "scan ${files.size} 首 in ${ms}ms（缓存 ${files.size - todo.size} / 解析 ${todo.size}）" +
                " 列目录 ${listMs} · 核对 ${statMs} · 解析 ${parseMs}（${"%.2f".format(perFile)}ms/首）" +
                " · 排序 ${sortMs} · 索引 ${saveMs}",
        )
        sorted
        } finally {
            ScanProgress.end()
        }
    }

    suspend fun load(path: String): Sheet = withContext(Dispatchers.IO) {
        val bytes = File(path).readBytes()
        val text = TextDecode.decode(bytes).text
        val title = File(path).name.substringBeforeLast('.')
        val profile = if (prefs.keyboardMode) prefs.activeKeyboardProfile() else null
        val rows = profile?.keyRows ?: prefs.keyRows
        val targetCount = profile?.keyCount ?: prefs.touchKeyCount(rows)
        val targetCols = profile?.cols ?: prefs.touchCols(rows)

        // 先用最大键数解析，确认谱面有没有装不下的音符。
        // 超出当前方案时只给提示、不阻止播放：装不下的音会跳过，用户仍可打开/试听。
        val probe = SheetParser.parse(
            text,
            rows,
            prefs.sheetKeyMapping,
            title = title,
            path = path,
            keyCount = 32,
            cols = targetCols,
        )
        probe.fitToKeys(targetCount, targetCols, prefs.outOfRangeMode)
    }

    /** 重新解析并刷新缓存（例如用户改动了文件内容但 mtime 没变时手动触发）。 */
    suspend fun reparse(path: String): SongInfo = withContext(Dispatchers.IO) {
        ensureIndex()
        val f = File(path)
        val info = parseInfo(f)
        sources.remove(path)
        cache[path] = SongCacheEntry.from(info)
        saveCache()
        info
    }

    /**
     * 目录 mtime 没变时用索引里的路径重建文件列表，跳过 FUSE 上昂贵的 readdir。
     *
     * 只用于大目录（>=200 首）；小目录直接 listFiles 更简单，出错成本也低。
     * 文件内容改了不会改目录 mtime，所以后面的逐文件 stat 仍然会命中并重新解析；
     * 新增/删除/改名会改目录 mtime，自动退回完整 listFiles。
     */
    private fun cachedListing(dir: String, currentDirMtime: Long): List<File>? {
        if (currentDirMtime <= 0L) return null
        if (cachedDirPath != dir || cachedDirMtime != currentDirMtime) return null
        if (cache.isEmpty() && sources.isEmpty()) return null

        val root = File(dir).absoluteFile
        val rootPath = root.absolutePath.trimEnd('/')
        val outputs = HashSet<String>()
        sources.values.forEach { src -> src.outputs.forEach { outputs.add(it.path) } }

        val paths = LinkedHashSet<String>()
        fun add(path: String) {
            val f = File(path)
            // 目录 mtime 未变，说明这里不可能有人把文件换成目录；先不 stat，
            // 交给 cachedFor 的 Os.stat 统一核对，省掉每首一次重复系统调用。
            if (f.parentFile?.absolutePath?.trimEnd('/') == rootPath) paths.add(path)
        }
        cache.keys.forEach { path -> if (path !in outputs) add(path) }
        sources.keys.forEach(::add)
        if (paths.size < 200) return null
        return paths.map(::File)
    }

    /**
     * 给界面首帧用的索引快照：不 stat、不 listFiles，只把上次确认过的结果先吐出来。
     *
     * 它可能包含已删除的文件，下一次 scan 会用真实目录校正；但首屏不用再等
     * listFiles + 一万次 stat，列表可以立刻出现。
     */
    fun cachedSnapshot(): List<SongInfo> {
        ensureIndex()
        val path = prefs.sheetPath
        snapshotCache?.let { if (snapshotPath == path) return it }
        if (cache.isEmpty() && sources.isEmpty()) return emptyList()
        val rootPath = File(path).absoluteFile.absolutePath.trimEnd('/')
        val outputs = HashSet<String>()
        sources.values.forEach { src -> src.outputs.forEach { outputs.add(it.path) } }

        val out = ArrayList<SongInfo>(cache.size + sources.size)
        fun add(path: String, entry: SongCacheEntry) {
            if (entry.error == null) out.add(entry.toInfo(path, entry.name))
        }
        for ((path, entry) in cache) {
            if (path in outputs) continue
            val parent = File(path).parentFile?.absolutePath?.trimEnd('/')
            if (parent == rootPath) add(path, entry)
        }
        for (src in sources.values) {
            if (src.skipped) continue
            src.outputs.forEach { add(it.path, it.entry) }
        }
        if (out.isEmpty()) return emptyList()
        val collator = Collator.getInstance(Locale.CHINA).apply { strength = Collator.PRIMARY }
        val keys = HashMap<String, CollationKey>(out.size)
        for (song in out) keys[song.path] = collator.getCollationKey(song.name)
        val sorted = out.sortedBy { keys[it.path] }
        snapshotCache = sorted
        snapshotPath = path
        return sorted
    }

    /** 缓存命中就返回要列出来的条目，没命中返回 null（进待办） */
    private fun cachedFor(f: File): List<SongInfo>? {
        val path = f.absolutePath
        val entry = cache[path]
        val src = sources[path]
        // 索引里没见过的文件直接进待办：没必要先为它做一次 stat（首扫两万首时省两万次）
        if (entry == null && src == null) return null
        // Os.stat 一次系统调用拿到 mtime+size；Java 的 lastModified()/length() 各算一次
        val st = stamp(f)
        val mtime = if (st != null) st[0] else f.lastModified()
        val size = if (st != null) st[1] else f.length()
        // 解析失败的也认缓存：同一份内容重试一百次结果还是失败，白烧 CPU。
        // 换 App 版本时 loadCache() 会把失败条目清掉，转换器升级后自然重试一次。
        if (entry != null && entry.mtime == mtime && entry.size == size) {
            // 解析不了的只进「无法解析」页，不进乐谱列表
            return if (entry.error != null) emptyList() else listOf(entry.toInfo(path, f.name))
        }
        if (src != null && src.mtime == mtime && src.size == size && outputsAlive(src)) {
            if (src.skipped) return emptyList()
            return src.outputs.map { it.entry.toInfo(it.path, it.entry.name) }
        }
        return null
    }

    // ---------- 单个文件的判定 ----------

    private sealed interface Outcome {
        /** 能直接读的谱面 */
        data class Direct(val info: SongInfo) : Outcome

        /** 经 sky-sheet-kit 转换出来的谱面（zip 里可能有多首） */
        data class Converted(val items: List<SongInfo>) : Outcome

        /** 不是谱面（App 自己的运行脚本之类），不列出来 */
        object Skipped : Outcome

        /** 看着像谱面但坏了：列成错误条目 */
        data class Failed(val info: SongInfo) : Outcome
    }

    /**
     * 并行跑 investigate，每查完一首就回调一次（在 Mutex 里串行，回调要快）。
     *
     * 以前是 awaitAll 之后一次性回填，冷扫时用户要等到最后一首才有列表；
     * 现在扫到哪算到哪，配合 [PartialPublisher] 边扫边出。
     */
    private suspend fun investigateStream(
        files: List<File>,
        onOne: (File, Outcome) -> Unit,
    ) = coroutineScope {
        val lanes = lanesFor(files.size)
        val buckets = Array(lanes) { ArrayList<File>() }
        files.forEachIndexed { i, f -> buckets[i % lanes].add(f) }
        val gate = Mutex()
        val jobs = buckets.filter { it.isNotEmpty() }.map { bucket ->
            async(Dispatchers.IO) {
                for (f in bucket) {
                    val outcome = investigate(f)
                    gate.withLock { onOne(f, outcome) }
                }
            }
        }
        jobs.awaitAll()
    }

    private fun investigate(f: File): Outcome {
        val info = parseInfo(f)
        if (info.error == null) return Outcome.Direct(info)

        // Sky Studio 读不了：ABC / 方格谱 / Sky乐谱加密 JSON / AutoJs 脚本 / zip
        var why: String? = null
        val converted = SheetImport.convert(ctx, f, onError = { why = it })
        if (converted.isNotEmpty()) {
            val items = converted.map { parseInfo(it) }.filter { it.error == null }
            if (items.isNotEmpty()) return Outcome.Converted(items)
        }
        // 不是谱面的脚本：不列出，也别当错误条目挂着
        val reason = why
        if (reason != null && isNotSheet(reason)) return Outcome.Skipped
        return Outcome.Failed(info)
    }

    /** 转换出来的 txt 还在不在（应用数据被清过就没了，得重转一遍） */
    private fun outputsAlive(src: SourceCacheEntry): Boolean =
        src.outputs.all { File(it.path).isFile }

    private fun parseInfo(f: File): SongInfo {
        val name = f.name
        return try {
            val bytes = f.readBytes()
            val text = TextDecode.decode(bytes).text
            // 列表只要四个数：走轻量解析，不建 Note 列表（完整 Sheet 留到真正开弹时再解）
            // 键盘方案可能自定义键数；触摸模式用自定义触摸键数，否则用 21 键探测
            val profile = if (prefs.keyboardMode) prefs.activeKeyboardProfile() else null
            val customTouch = prefs.touchKeyCount
            val probe = profile?.keyCount ?: customTouch.takeIf { it in 1..32 } ?: KeyRows.K21.keyCount
            val probeCols = profile?.cols
                ?: prefs.touchCols.takeIf { it in 1..32 }
                ?: KeyRows.K21.cols
            val meta = SheetParser.meta(
                text,
                KeyRows.K21,
                prefs.sheetKeyMapping,
                keyCount = probe,
                cols = probeCols,
            )
            val st = stamp(f)
            SongInfo(
                path = f.absolutePath,
                name = name,
                bpm = meta.bpm,
                notes = meta.noteCount,
                durationMs = meta.durationMs,
                maxIndex = meta.maxIndex,
                size = if (st != null) st[1] else f.length(),
                mtime = if (st != null) st[0] else f.lastModified(),
            )
        } catch (e: SheetFormatException) {
            badInfo(f, name, e.message ?: "解析失败")
        } catch (e: Exception) {
            badInfo(f, name, e.message ?: e.javaClass.simpleName)
        }
    }

    /** 「脚本里没解析到音符」这类压根不是谱面，不当错误处理 */
    private fun isNotSheet(msg: String) =
        msg.contains("没解析到音符") || msg.contains("不是琴谱")

    private fun badInfo(f: File, name: String, msg: String) = SongInfo(
        path = f.absolutePath,
        name = name,
        bpm = 0.0,
        notes = 0,
        durationMs = 0,
        maxIndex = 0,
        size = f.length(),
        mtime = f.lastModified(),
        error = msg,
    )

    // ---------- 解析不了的文件 ----------

    /** 当前索引里解析不了的文件（含「不是琴谱脚本」的），按名字排序 */
    fun badFiles(): List<BadFile> {
        ensureIndex()
        val out = ArrayList<BadFile>()
        for ((path, e) in cache) {
            val err = e.error ?: continue
            out.add(BadFile(path, nameOf(path), err, e.size))
        }
        for ((path, src) in sources) {
            if (!src.skipped) continue
            out.add(BadFile(path, nameOf(path), "不是琴谱脚本", src.size))
        }
        out.sortBy { it.name.lowercase() }
        return out
    }

    /** 挪到乐谱目录下的 [QUARANTINE_DIR] 子目录；返回成功/失败条数 */
    suspend fun quarantine(paths: List<String>): Quarantine = withContext(Dispatchers.IO) {
        ensureIndex()
        val dir = File(prefs.sheetPath, QUARANTINE_DIR).apply { mkdirs() }
        var moved = 0
        var failed = 0
        for (raw in paths) {
            val src = File(raw)
            if (!src.isFile) {
                failed++
                continue
            }
            val dst = uniqueQuarantineTarget(dir, src.name)
            val ok = runCatching { src.renameTo(dst) }.getOrDefault(false) ||
                runCatching {
                    src.copyTo(dst, overwrite = false)
                    src.delete()
                }.getOrDefault(false)
            if (ok) {
                moved++
                cache.remove(raw)
                sources.remove(raw)
            } else {
                failed++
                Logx.log("曲库", "挪不动 ${src.name}")
            }
        }
        if (moved > 0) {
            // 文件挪走了，目录清单已经和索引对不上；让下次扫描老实重新列一遍
            cachedDirPath = null
            cachedDirMtime = 0L
            saveCache()
        }
        Logx.log("曲库", "quarantine moved=$moved failed=$failed dir=${dir.absolutePath}")
        Quarantine(moved, failed, dir.absolutePath)
    }

    private fun nameOf(path: String): String = path.substringAfterLast('/')

    /**
     * mtime(ms) + size，一次 `Os.stat` 拿全。
     *
     * FUSE 上一次 stat 也要走一次 IPC，两次调用（lastModified + length）等于翻倍；
     * mtime 用秒 + 纳秒合回毫秒，和 Java 的 lastModified() 同一量级，老索引不会失效。
     */
    private fun stamp(f: File): LongArray? = runCatching {
        val st = android.system.Os.stat(f.absolutePath)
        longArrayOf(st.st_mtim.tv_sec * 1000L + st.st_mtim.tv_nsec / 1_000_000L, st.st_size)
    }.getOrNull()

    /** 目录越大越值得多开几路，但别超过核数：这条链是「读盘 + 轻 CPU」，超订阅反而更慢 */
    private fun lanesFor(count: Int): Int {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val cap = if (count >= 2000) 8 else 4
        return minOf(cap, cores)
    }

    // ---------- 索引持久化 ----------

    private fun loadCache() {
        runCatching {
            if (!indexFile.isFile) return
            val sizeKb = indexFile.length() / 1024
            val t0 = System.currentTimeMillis()
            val bytes = indexFile.readBytes()
            val tRead = System.currentTimeMillis()
            val decoded = SheetIndex.decode(bytes)
            val t1 = System.currentTimeMillis()
            cache.putAll(decoded.entries)
            sources.putAll(decoded.sources)
            val t2 = System.currentTimeMillis()
            Logx.log(
                "曲库",
                "索引读取 ${decoded.entries.size} 条 in ${t2 - t0}ms（读盘 ${tRead - t0}ms · 解析 ${t1 - tRead}ms · ${sizeKb}KB · v${decoded.format}）",
            )
            cachedDirPath = decoded.dirPath
            cachedDirMtime = decoded.dirMtime
            val ver = appVersion()
            if (decoded.version != ver) {
                // 转换器随 App 一起升级：转换结果和「不是谱面」的结论都可能过期，丢掉重来。
                // 能直接读的谱面不受影响，照样复用。
                val droppedSources = sources.size
                val droppedFails = cache.size
                sources.clear()
                cache.values.removeAll { it.error != null }
                saveCache()
                Logx.log(
                    "曲库",
                    "索引版本 ${decoded.version} -> $ver：重扫 $droppedSources 个转换源、" +
                        "${droppedFails - cache.size} 个失败条目"
                )
            }
            if (decoded.format != SheetIndex.FORMAT_BINARY) {
                // 旧 JSON / SKYIDX2 索引读一次就够了：原地转成二进制，下次冷启动省掉整段文本解析
                saveCache()
                Logx.log("曲库", "索引格式已升级为 SKYIDX3（旧格式 v${decoded.format}）")
            }
        }.onFailure { Logx.log("曲库", "索引读取失败：${it.message}") }
    }

    /**
     * 目录改名后把索引里的旧路径前缀换掉。
     * 不重写的话，两万多首的缓存会在改名后全部失效，第一次扫描要重新解析一遍。
     *
     * 索引现在是二进制，不能像以前那样对文本做 replace；这里解码后改键再编码。
     * 改名只发生在首次启动前，一次 20k 条的编解码（约 100ms）比整库重扫便宜得多。
     */
    fun migrateIndex(oldPrefix: String, newPrefix: String) {
        runCatching {
            if (!indexFile.isFile) return
            val decoded = SheetIndex.decode(indexFile.readBytes())
            val hit = decoded.entries.keys.any { it.startsWith(oldPrefix) } ||
                decoded.sources.keys.any { it.startsWith(oldPrefix) } ||
                (decoded.dirPath?.startsWith(oldPrefix) == true)
            if (!hit) return
            fun move(path: String) =
                if (path.startsWith(oldPrefix)) newPrefix + path.substring(oldPrefix.length) else path

            val entries = LinkedHashMap<String, SongCacheEntry>(decoded.entries.size)
            decoded.entries.forEach { (k, v) -> entries[move(k)] = v }
            val sources = LinkedHashMap<String, SourceCacheEntry>(decoded.sources.size)
            decoded.sources.forEach { (k, v) ->
                sources[move(k)] = v.copy(outputs = v.outputs.map { it.copy(path = move(it.path)) })
            }
            val dirPath = decoded.dirPath?.let(::move)
            val tmp = File(indexFile.parentFile, ".${indexFile.name}.tmp")
            tmp.writeBytes(SheetIndex.encode(entries, sources, decoded.version, dirPath, decoded.dirMtime))
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeBytes(tmp.readBytes())
                tmp.delete()
            }
            Logx.log("曲库", "索引路径已从 $oldPrefix 迁到 $newPrefix")
        }.onFailure { Logx.log("曲库", "索引路径迁移失败：${it.message}") }
    }

    private fun appVersion(): Long = runCatching {
        val pm = ctx.packageManager
        val info = pm.getPackageInfo(ctx.packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) info.longVersionCode
        else info.versionCode.toLong()
    }.getOrDefault(0L)

    private fun saveCache() {
        runCatching {
            snapshotCache = null
            // 目录信息只写「上次完整列目录时」的 dir + mtime：reparse 只更新单首时
            // 目录 mtime 可能已经变了，写新值会让下次启动误信索引、漏掉新加的文件。
            val bytes = SheetIndex.encode(cache, sources, appVersion(), cachedDirPath, cachedDirMtime)
            // 先写临时文件再改名：写一半被杀不会留下一份半截索引（旧实现直接覆盖原文件）
            val tmp = File(indexFile.parentFile, ".${indexFile.name}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeBytes(bytes)
                tmp.delete()
            }
        }.onFailure { Logx.log("曲库", "索引写入失败：${it.message}") }
    }

    /** 上次 cachedSnapshot 的排序结果；扫描/重解析后失效 */
    private var snapshotCache: List<SongInfo>? = null
    private var snapshotPath: String? = null
}

/**
 * 边扫边出列表用：缓存每首的 CollationKey，节流回调已排序的快照。
 *
 * 排序键缓存是关键 —— 一万多首每 350ms 重算一次 CollationKey 的话，
 * 光排序就把省下的时间又烧回去了。
 */
internal class PartialPublisher(
    private val collator: Collator,
    private val onBatch: ((List<SongInfo>, Int, Int) -> Unit)?,
    private val total: Int,
    /** 可替换的时钟：单测里传假时钟，免得依赖 SystemClock */
    private val clock: () -> Long = { android.os.SystemClock.uptimeMillis() },
) {
    private val keys = HashMap<String, CollationKey>()
    private var lastAt = Long.MIN_VALUE / 4
    private var lastDone = -1

    fun maybe(items: List<SongInfo>, done: Int, force: Boolean = false) {
        val cb = onBatch ?: return
        if (items.isEmpty()) return
        val now = clock()
        if (!force) {
            if (done - lastDone < 120) return
            if (now - lastAt < 350L) return
        }
        lastAt = now
        lastDone = done
        cb(sorted(items), done, total)
    }

    fun sorted(items: List<SongInfo>): List<SongInfo> {
        for (i in items) {
            if (!keys.containsKey(i.path)) keys[i.path] = collator.getCollationKey(i.name)
        }
        return items.sortedBy { keys[it.path] }
    }
}

/**
 * 「无法解析」目录里的目标文件名：重名就加 _2、_3……
 * 单独提出来是为了能不依赖 Context 直接单测（重名处理错了会覆盖别人的谱）。
 */
internal fun uniqueQuarantineTarget(dir: File, name: String): File {
    var f = File(dir, name)
    if (!f.exists()) return f
    val base = name.substringBeforeLast('.', name)
    val ext = name.substringAfterLast('.', "")
    var n = 2
    while (f.exists()) {
        f = File(dir, if (ext.isEmpty()) "${base}_$n" else "${base}_$n.$ext")
        n++
    }
    return f
}
