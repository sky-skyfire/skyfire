package com.skyfire.piano.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.skysheet.Archive
import com.skysheet.convertBytes
import java.io.ByteArrayOutputStream
import java.io.File

enum class ImportStatus { OK, SKIP, FAIL }

/** 一个被拖进来的文件（压缩包可能产出好几首）的处理结果 */
data class ImportLine(
    val source: String,
    val status: ImportStatus,
    val detail: String,
)

data class ImportReport(
    val dir: String,
    val lines: List<ImportLine>,
    /** 两万首时明细只留前几百条，真实数字靠计数 —— 别把两万个对象挂在界面上 */
    val okCount: Int = -1,
    val skipCount: Int = -1,
    val failCount: Int = -1,
    /** 这次导入的完整明细（每条一行，含原因）写在哪 */
    val logPath: String? = null,
) {
    val ok: Int get() = if (okCount >= 0) okCount else lines.count { it.status == ImportStatus.OK }
    val skip: Int get() = if (skipCount >= 0) skipCount else lines.count { it.status == ImportStatus.SKIP }
    val fail: Int get() = if (failCount >= 0) failCount else lines.count { it.status == ImportStatus.FAIL }
    val good: Int get() = ok
    /** 明细是不是被截断了（界面上补一句「还有 N 条没列出」） */
    val more: Int get() = (ok + skip + fail - lines.size).coerceAtLeast(0)
}

/**
 * 「导入乐谱」的实现：SAF 拿到的 uri → 查安全性 → 解析 → 落成标准 txt 进曲库目录。
 *
 * 每一步都可能失败，失败的那一条不进曲库：
 * - 安全判定不过（可执行文件、脚本、压缩炸弹、路径穿越）→ 只记原因，不落盘
 * - 认不出格式 / 谱面坏了 → 原样塞到曲库下的「无法解析」，设置里能看到
 * - 写出去了自己却读不懂 → 删掉，记原因
 */
object ScoreImporter {

    private fun nameOf(ctx: Context, uri: Uri): String {
        val fromResolver = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        return fromResolver ?: uri.lastPathSegment ?: "未命名"
    }

    private fun readBytes(ctx: Context, uri: Uri, limit: Long): ByteArray {
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("打不开这个文件")
        input.use { ins ->
            val bos = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                total += n
                if (total > limit) throw SafetyScan.Unsafe("文件超过 ${limit / 1048576}MB")
                bos.write(buf, 0, n)
            }
            return bos.toByteArray()
        }
    }

    /** 头部 magic 像压缩包就返回它在磁盘上的大小，否则 null */
    private fun archiveSizeOrNull(ctx: Context, uri: Uri): Long? {
        val head = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                val buf = ByteArray(8)
                var n = 0
                while (n < buf.size) {
                    val r = ins.read(buf, n, buf.size - n)
                    if (r <= 0) break
                    n += r
                }
                buf.copyOf(n)
            }
        }.getOrNull() ?: return null
        val looksArchive = com.skysheet.Archive.isArchive(head, "x.tar") ||
            (head.size >= 2 && (head[0].toInt() and 0xFF) == 0x1F && (head[1].toInt() and 0xFF) == 0x8B) ||
            (head.size >= 3 && head[0] == 'B'.code.toByte() && head[1] == 'Z'.code.toByte())
        if (!looksArchive) return null
        val size = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getLong(0) else -1L }
        }.getOrNull() ?: -1L
        return if (size > 0) size else null
    }

    /** 曲库里同名的自动加 (2)(3)…，不覆盖已有的谱；[taken] 是本轮已经发出去的名字 */
    /** 落盘时的名字规范化：非法字符换掉、截到 60 个字符（判重也要用同一套） */
    private fun cleanName(raw: String): String = raw
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .trim()
        .take(60)
        .ifBlank { "sheet" }

    private fun unique(dir: File, rawBase: String, taken: MutableSet<String>, ext: String = "txt"): File {
        val base = cleanName(rawBase)
        var f = File(dir, "$base.$ext")
        var i = 2
        while (f.exists() || !taken.add(f.name.lowercase())) {
            f = File(dir, "$base ($i).$ext")
            i++
        }
        return f
    }

    /**
     * 解析器的警告是一行字符串：
     *   `坏/乱码.txt: 无法识别的谱面格式：坏/乱码.txt`
     *   `跳过加密或损坏条目: 坏/病毒.txt`
     * 拆成「哪个文件」+「为什么」，并和前面记过的可执行文件提醒去重。
     */
    private fun warningLine(raw: String, noted: Set<String>, fallback: String = ""): ImportLine? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        if (text.startsWith("跳过加密或损坏条目")) {
            val who = text.substringAfter(':').ifEmpty { text.substringAfter('：') }.trim()
            if (who in noted) return null          // 已经按「其实是可执行文件」报过了
            return ImportLine(who, ImportStatus.SKIP, "内容是二进制，不是谱面")
        }
        // 「跳过 7 条非法音符」这种没带文件名，用外层条目的名字，别在明细里留空白行
        if (text.startsWith("跳过")) return ImportLine(fallback, ImportStatus.SKIP, text)

        val cut = text.indexOfFirst { it == ':' || it == '：' }
        if (cut <= 0) return ImportLine(fallback, ImportStatus.SKIP, text)

        val who = text.substring(0, cut).trim()
        var why = text.substring(cut + 1).trim()
        // 原因里两头都可能把文件名再念一遍，都去掉
        if (why.startsWith(who)) why = why.removePrefix(who).trimStart('：', ':', ' ')
        val tail = why.lastIndexOf(who)
        if (tail > 0) why = why.substring(0, tail).trimEnd('：', ':', '、', ' ')
        return ImportLine(who, ImportStatus.SKIP, why.ifBlank { "解析不了" })
    }

    private fun stash(dir: File, name: String, bytes: ByteArray) {
        runCatching { unique(dir, name.substringBeforeLast('.'), hashSetOf()).writeBytes(bytes) }
    }

    /**
     * 一次处理一个条目：查安全 → 解析 → 落盘 → 自己读回来验一遍。
     * 纯函数式（除了往 created 里登记写出来的文件），可以并行跑。
     */
    private fun handleOne(
        dir: File,
        bad: File,
        name: String,
        bytes: ByteArray,
        writeLock: Any,
        taken: MutableSet<String>,
        created: MutableList<File>,
        limits: Archive.Limits,
        verify: Boolean,
        existing: MutableMap<String, HashSet<Long>>,
        hashesOf: (String) -> HashSet<Int>,
    ): List<ImportLine> {
        val lines = ArrayList<ImportLine>()
        val verdict = SafetyScan.check(name, bytes, limits = limits, requireExt = name.contains('.'))
        if (!verdict.ok) {
            lines += ImportLine(name, ImportStatus.FAIL, "安全：${verdict.fatal}")
            return lines
        }
        val noted = HashSet<String>()
        verdict.notes.forEach { note ->
            val entry = Regex("「([^」]+)」").find(note)?.groupValues?.get(1)
            if (entry != null) noted += entry
            val why = if (entry == null) note else note.substringAfter('」').trimStart('，', ' ')
            lines += ImportLine(entry ?: name, ImportStatus.SKIP, why)
        }

        val res = try {
            convertBytes(bytes, name)
        } catch (e: com.skysheet.ArchivePasswordRequired) {
            stash(bad, name, bytes)
            lines += ImportLine(name, ImportStatus.FAIL, "有密码，「${e.entry}」要先输密码才能解开")
            return lines
        } catch (e: Exception) {
            stash(bad, name, bytes)
            lines += ImportLine(
                name,
                ImportStatus.FAIL,
                "解析不了：${e.message ?: "格式不认识"}（原件已放进「${SongRepo.QUARANTINE_DIR}」）",
            )
            return lines
        }
        res.warnings.forEach { w -> warningLine(w, noted, name)?.let { lines += it } }
        if (res.songs.isEmpty()) {
            stash(bad, name, bytes)
            lines += ImportLine(name, ImportStatus.FAIL, "解析完一首都没有")
            return lines
        }

        val made = saveSongs(
            dir = dir,
            source = name,
            songs = res.songs,
            lines = lines,
            writeLock = writeLock,
            taken = taken,
            created = created,
            format = res.sourceFormat,
            verify = verify,
            existing = existing,
            hashesOf = { stem -> hashesOf(stem) },
        )
        val said = lines.any { it.status == ImportStatus.SKIP || it.status == ImportStatus.FAIL }
        if (made == 0 && !said) {
            lines += ImportLine(name, ImportStatus.SKIP, "里面没有能写的音符")
        }
        return lines
    }

    /**
     * 落盘。同名加 (2)(3)，写完立刻用同一套解析器把字节读回来验一遍
     * —— 以前是写文件再 repo.reparse，那玩意儿会写缓存、动共享 Map，并行会打架。
     */
    private fun saveSongs(
        dir: File,
        source: String,
        songs: List<com.skysheet.Song>,
        lines: MutableList<ImportLine>,
        writeLock: Any,
        taken: MutableSet<String>,
        created: MutableList<File>,
        format: String,
        /** 大批量时省掉「写出来再读回来」，那是每份多解析一遍 */
        verify: Boolean,
        /** 库里已有的（规范化名字 → 出现过的大小），同名同大小就跳过 */
        existing: MutableMap<String, HashSet<Long>>,
        /** 同名文件的内容哈希（第一次用到才读），内容一致就跳过 —— 重导不会长出一堆副本 */
        hashesOf: (String) -> HashSet<Int>,
    ): Int {
        var made = 0
        var empty = 0
        // 包里的谱名常自带 .txt，别写出「晴天.txt.txt」
        fun tidy(raw: String): String {
            var n = raw.trim()
            while (n.endsWith(".txt", ignoreCase = true)) n = n.dropLast(4)
            return n.trim().ifBlank { source.substringBeforeLast('.') }
        }
        val bases = songs.map { tidy(it.name) }
        val repeated = bases.groupingBy { it }.eachCount()
        val seen = HashMap<String, Int>()

        for ((i, song) in songs.withIndex()) {
            if (song.notes.isEmpty()) {
                empty++
                continue
            }
            // 只有同一份包里重名才加序号，不然一包两首会变成「晴天_1」「稻香_2」
            var base = bases[i]
            if ((repeated[base] ?: 0) > 1) {
                val n = (seen[base] ?: 0) + 1
                seen[base] = n
                base = base + "_" + n
            }
            val txt = runCatching { song.toTxtBytes("utf-16-le") }.getOrNull()
            if (txt == null) {
                lines += ImportLine(source, ImportStatus.FAIL, "写不出来：编码失败")
                continue
            }
            // 先验后写：读不回来就别往曲库里放（两万首的大批量就跳过，太浪费）
            if (verify) {
                val back = runCatching { convertBytes(txt, "check.txt") }.getOrNull()
                if (back == null || back.songs.isEmpty()) {
                    lines += ImportLine(source, ImportStatus.FAIL, "写出来的谱自己读不懂")
                    continue
                }
            }
            // 起名要互斥（否则两个线程会抢同一个名字），写盘各自进行
            var dupName: String? = null
            val size = txt.size.toLong()
            // 谱名自己带「(2)」时（源文件就叫这名），判重时按去掉序号的名字对齐，
            // 不然重导会一直多出一份
            val stemKey = cleanName(base.replace(Regex(" \\(\\d+\\)$"), ""))
            val out = synchronized(writeLock) {
                // 名字一样、内容也一样 → 已经导过（包括上一轮写的「晴天 (2).txt」）
                val sizes = existing.getOrPut(stemKey) { HashSet() }
                val hashes = hashesOf(stemKey)
                val h = java.util.Arrays.hashCode(txt)
                if (size in sizes && h in hashes) {
                    dupName = stemKey + ".txt"
                    null
                } else {
                    val made = unique(dir, base, taken)
                    sizes += size
                    hashes += h
                    made
                }
            }
            if (out == null) {
                lines += ImportLine(dupName ?: base, ImportStatus.SKIP, "库里已经有了（同名同大小），跳过")
                continue
            }
            if (runCatching { out.writeBytes(txt) }.isFailure) {
                lines += ImportLine(source, ImportStatus.FAIL, "写不进去")
                continue
            }
            created += out
            made++
            lines += ImportLine(
                out.name,
                ImportStatus.OK,
                "${song.notes.size} 个音 · ${song.bpm.toInt()} bpm · 来自 $format",
            )
        }
        if (made == 0 && empty > 0) {
            lines += ImportLine(source, ImportStatus.SKIP, "里面没有音符")
        }
        return made
    }

    /**
     * 导入。压缩包边走边解（内存里只有当前这一份），解析和落盘丢给几个线程并行做。
     *
     * @param onProgress (已处理条目, 预计总数：0 表示这包太大数不清, 当前名字)
     */
    suspend fun run(
        ctx: Context,
        dirPath: String,
        repo: SongRepo,
        uris: List<Uri>,
        onProgress: (Int, Int, String) -> Unit = { _, _, _ -> },
        /** zip 有密码时带上来 */
        password: String? = null,
        limits: Archive.Limits = Archive.Limits.DEFAULT,
    ): ImportReport {
        // 曲库目录写不进去（没授权、被删了）就退回应用专属目录，别让人白选一堆文件
        val pre = ArrayList<ImportLine>()
        var dir = File(dirPath)
        if (!dir.isDirectory || !dir.canWrite()) {
            dir = Storage.appSheetDir(ctx)
            pre += ImportLine(
                "曲库目录",
                ImportStatus.SKIP,
                "写不进去，这次改存到 ${dir.absolutePath}",
            )
        }
        dir.mkdirs()
        val bad = File(dir, SongRepo.QUARANTINE_DIR).apply { mkdirs() }

        // 明细落到 Sky音乐/导入明细：界面上只留 400 条，完整名单在这儿
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
            .format(java.util.Date())
        val logDir = if (Storage.hasAllFilesAccess()) {
            StoragePaths.importLogDir()
        } else {
            dir.parentFile ?: dir
        }
        runCatching { logDir.mkdirs() }
        val logFile = File(logDir, "导入明细-$stamp.txt")
        val logLock = Any()
        val logWriter = runCatching {
            java.io.BufferedWriter(java.io.OutputStreamWriter(logFile.outputStream(), Charsets.UTF_8))
        }.getOrNull()
        fun logLine(line: ImportLine) {
            val w = logWriter ?: return
            synchronized(logLock) {
                runCatching { w.write("${line.status.name}\t${line.source}\t${line.detail}\n") }
            }
        }
        logWriter?.let {
            synchronized(logLock) {
                runCatching { it.write("# 导入明细 ${logFile.name}\n# 状态\t名字\t原因\n") }
            }
        }

        // 库里已有的文件：同一个名字（连同「 (2)」副本）出现过的大小 + 内容哈希
        val existing = HashMap<String, HashSet<Long>>()
        val existingHash = HashMap<String, HashSet<Int>>()
        val files = dir.listFiles() ?: emptyArray()
        val filesByStem = HashMap<String, MutableList<File>>()
        runCatching {
            files.forEach { f ->
                if (!f.isFile) return@forEach
                val stem = cleanName(f.name.substringBeforeLast('.').replace(Regex(" \\(\\d+\\)$"), ""))
                existing.getOrPut(stem) { HashSet() }.add(f.length())
                filesByStem.getOrPut(stem) { ArrayList() }.add(f)
            }
        }
        /** 同名文件的内容哈希，第一次用到才读 */
        fun hashesOf(stem: String): HashSet<Int> = existingHash.getOrPut(stem) {
            val out = HashSet<Int>()
            filesByStem[stem]?.forEach { f ->
                runCatching { out.add(java.util.Arrays.hashCode(f.readBytes())) }
            }
            out
        }

        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        val threads = minOf(6, maxOf(2, cores - 2))
        val pool = java.util.concurrent.Executors.newFixedThreadPool(threads)
        val gate = java.util.concurrent.Semaphore(threads * 2)
        val created = java.util.Collections.synchronizedList(ArrayList<File>())
        val taken = java.util.Collections.synchronizedSet(HashSet<String>())
        val writeLock = Any()
        val done = java.util.concurrent.atomic.AtomicInteger()
        val picked = java.util.concurrent.atomic.AtomicInteger()
        val okN = java.util.concurrent.atomic.AtomicInteger()
        val skipN = java.util.concurrent.atomic.AtomicInteger()
        val failN = java.util.concurrent.atomic.AtomicInteger()
        val shown = ArrayList<ImportLine>()
        val shownLock = Any()
        val lastEmit = java.util.concurrent.atomic.AtomicLong(0L)
        // 界面上只展示前 400 条，剩下的只报数字
        val maxShown = 400
        var slot = 0
        var verifyAll = true

        fun submit(name: String, bytes: ByteArray) {
            slot++
            gate.acquire()
            try {
                pool.execute {
                    val got = try {
                        handleOne(dir, bad, name, bytes, writeLock, taken, created, limits, verifyAll, existing, { stem -> hashesOf(stem) })
                    } catch (t: Throwable) {
                        listOf(
                            ImportLine(name, ImportStatus.FAIL, "处理出错：${t.message ?: t.javaClass.simpleName}")
                        )
                    }
                    got.forEach { line ->
                        logLine(line)
                        when (line.status) {
                            ImportStatus.OK -> okN.incrementAndGet()
                            ImportStatus.SKIP -> skipN.incrementAndGet()
                            ImportStatus.FAIL -> failN.incrementAndGet()
                        }
                    }
                    synchronized(shownLock) {
                        val room = maxShown - shown.size
                        if (room > 0) shown.addAll(got.take(room))
                    }
                    gate.release()
                    val d = done.incrementAndGet()
                    val now = System.currentTimeMillis()
                    if (now - lastEmit.get() > 150) {
                        lastEmit.set(now)
                        onProgress(d, 0, name)
                    }
                }
            } catch (t: Throwable) {
                gate.release()
                throw t
            }
        }

        try {
            for ((fileIndex, uri) in uris.withIndex()) {
                val name = nameOf(ctx, uri)
                onProgress(picked.get() + fileIndex, 0, name)
                val bytes = try {
                    readBytes(ctx, uri, limits.maxInput)
                } catch (e: Exception) {
                    // 超了这次的大小上限：如果它是个压缩包，就别直接判死，让界面问一句
                    val packSize = archiveSizeOrNull(ctx, uri)
                    if (packSize != null && packSize > limits.maxInput) {
                        pool.shutdownNow()
                        created.forEach { runCatching { it.delete() } }
                        throw com.skysheet.ArchiveTooBig(
                            0,
                            packSize,
                            limits,
                            "这个包 ${packSize / 1048576}MB，超过本次 ${limits.maxInput / 1048576}MB 上限",
                        )
                    }
                    failN.incrementAndGet()
                    val failLine = ImportLine(name, ImportStatus.FAIL, "读不出来：${e.message ?: "未知原因"}")
                    logLine(failLine)
                    synchronized(shownLock) {
                        if (shown.size < maxShown) shown += failLine
                    }
                    done.incrementAndGet()
                    continue
                }
                if (Archive.isArchive(bytes, name)) {
                    // 一共要导两万多首的话，逐份「写出来再读回来」纯属浪费
                    val count = Archive.countEntries(bytes, name)
                    verifyAll = count != null && count <= 3000
                    // zip 能直接数出条目数：超了就别写一堆再回滚
                    if (count != null && count > limits.maxEntries) {
                        pool.shutdownNow()
                        runCatching { pool.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS) }
                        created.forEach { runCatching { it.delete() } }
                        throw com.skysheet.ArchiveTooBig(
                            count,
                            bytes.size.toLong(),
                            limits,
                            "这个包有 $count 条，超过本次 ${limits.maxEntries} 条上限",
                        )
                    }
                    // 逐条解、逐条排队；解压本身是顺序的，解析和落盘并行
                    Archive.entries(bytes, name, password, limits).forEach { entry ->
                        submit(entry.name, entry.bytes)
                    }
                } else {
                    submit(name, bytes)
                }
            }
            pool.shutdown()
            pool.awaitTermination(30, java.util.concurrent.TimeUnit.MINUTES)
        } catch (e: com.skysheet.ArchiveTooBig) {
            // 超限：先等 worker 停手，再把这次刚写进去的撤掉，让界面问一句「整包导入吗」
            pool.shutdownNow()
            runCatching { pool.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS) }
            created.forEach { runCatching { it.delete() } }
            throw e
        } catch (t: Throwable) {
            pool.shutdownNow()
            throw t
        }

        val lines = ArrayList<ImportLine>(pre)
        synchronized(shownLock) { lines += shown }

        // 索引统一刷一次（并行时不再每个文件写一遍缓存）
        if (okN.get() > 0) {
            runCatching { repo.scan() }
        }
        onProgress(done.get(), done.get(), "")
        val okTotal = okN.get() + pre.count { it.status == ImportStatus.OK }
        val skipTotal = skipN.get() + pre.count { it.status == ImportStatus.SKIP }
        val failTotal = failN.get() + pre.count { it.status == ImportStatus.FAIL }
        pre.forEach { logLine(it) }
        logWriter?.let { w ->
            synchronized(logLock) {
                runCatching {
                    w.write("# 合计 进库 $okTotal · 跳过 $skipTotal · 没进来 $failTotal\n")
                    w.flush()
                    w.close()
                }
            }
        }
        return ImportReport(
            dir = dir.absolutePath,
            lines = lines,
            okCount = okTotal,
            skipCount = skipTotal,
            failCount = failTotal,
            logPath = if (logWriter != null) logFile.absolutePath else null,
        )
    }
}
