package com.skysheet

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel

/** 一条包内条目 */
data class ArchiveEntry(val name: String, val bytes: ByteArray)

/** 压缩包坏了 / 结构可疑 */
open class ArchiveError(message: String) : Exception(message)

/** 包里的条目上了密码，得让人输密码 */
class ArchivePasswordRequired(val entry: String) :
    ArchiveError("「$entry」有密码，要先输密码才能解开")

/** 超出本次导入的上限（条目数 / 解开后的总量）。上层可以据此弹「整包导入」 */
class ArchiveTooBig(
    val entries: Int,
    val bytes: Long,
    val limits: Archive.Limits,
    message: String,
) : ArchiveError(message)

/**
 * 统一的压缩包读取：zip、tar、tar.gz / tgz、gz、tar.bz2 / tbz、bz2。
 *
 * 7z 和 rar 没做 —— commons-compress 解 7z 要额外带 xz，rar 要 junrar，
 * 这两个库当前拿不到，所以遇到就报一句人话，让用户先解压。
 *
 * 所有限制都在这里，安全判定和解析共用一套，免得两处口径不一致。
 */
object Archive {

    const val MAX_ENTRIES = 2000
    const val MAX_TOTAL = 256L * 1024 * 1024
    const val MAX_RATIO = 200L
    const val RATIO_FLOOR = 8L * 1024 * 1024

    /**
     * 一次导入放多大。默认档挡陌生包；用户在弹窗里点了「整包导入」就用宽松档。
     * 压缩比的闸（[maxRatio]）两档一样 —— 那是炸弹的特征，不该被「信任一次」绕开。
     */
    data class Limits(
        val maxEntries: Int = MAX_ENTRIES,
        val maxTotal: Long = MAX_TOTAL,
        val maxRatio: Long = MAX_RATIO,
        /** 输入文件本身多大（压缩包按压缩后算） */
        val maxInput: Long = 64L * 1024 * 1024,
    ) {
        companion object {
            val DEFAULT = Limits()
            val RELAXED = Limits(
                maxEntries = 60_000,
                maxTotal = 4L * 1024 * 1024 * 1024,
                maxRatio = MAX_RATIO,
                maxInput = 256L * 1024 * 1024,
            )
        }
    }

    val EXT = setOf(
        "zip", "tar", "tar.gz", "tgz", "gz", "tar.bz2", "tbz", "tbz2", "bz2",
    )

    fun isArchive(data: ByteArray, filename: String = ""): Boolean {
        if (data.isEmpty()) return false
        if (zipMagic(data)) return true
        if (data.size >= 2 && (data[0].toInt() and 0xFF) == 0x1F && (data[1].toInt() and 0xFF) == 0x8B) return true
        if (data.size >= 3 && data[0] == 'B'.code.toByte() && data[1] == 'Z'.code.toByte() &&
            data[2] == 'h'.code.toByte()
        ) return true
        val name = filename.lowercase()
        if (name.endsWith(".tar")) return true
        return tarMagic(data)
    }

    /** 给界面看的类型名：zip / tar / tar.gz / bz2 … */
    fun kind(data: ByteArray, filename: String): String {
        when {
            zipMagic(data) -> return "zip"
            gzipMagic(data) -> return if (filename.lowercase().let { it.endsWith(".tar.gz") || it.endsWith(".tgz") }) "tar.gz" else "gz"
            bzip2Magic(data) -> return if (filename.lowercase().let { it.endsWith(".tar.bz2") || it.endsWith(".tbz") || it.endsWith(".tbz2") }) "tar.bz2" else "bz2"
            tarMagic(data) || filename.lowercase().endsWith(".tar") -> return "tar"
        }
        return filename.substringAfterLast('.', "archive").ifEmpty { "archive" }
    }

    /** 读整包。条目顺序保持原样；目录条目跳过。zip 有密码就传 [password]。 */
    fun read(
        data: ByteArray,
        filename: String = "",
        password: String? = null,
        limits: Limits = Limits.DEFAULT,
    ): List<ArchiveEntry> {
        if (data.isEmpty()) throw ArchiveError("压缩包是空的")
        return when {
            zipMagic(data) -> readZip(data, password, limits)
            gzipMagic(data) -> readGzip(data, filename, limits)
            bzip2Magic(data) -> readBzip2(data, filename, limits)
            tarMagic(data) || filename.lowercase().endsWith(".tar") -> readTar(data, limits)
            filename.lowercase().endsWith(".7z") -> throw ArchiveError("7z 暂时解不开，先解压或转成 zip")
            filename.lowercase().endsWith(".rar") -> throw ArchiveError("rar 暂时解不开，先解压或转成 zip")
            else -> throw ArchiveError("看不懂这个压缩包：$filename")
        }
    }

    /**
     * 流式读取：一次只把一份的内容读进内存，边读边交出去。
     * 大包（两万首）走这里才不会把几百 MB 全堆在堆上。
     */
    fun entries(
        data: ByteArray,
        filename: String = "",
        password: String? = null,
        limits: Limits = Limits.DEFAULT,
    ): Sequence<ArchiveEntry> {
        if (data.isEmpty()) throw ArchiveError("压缩包是空的")
        val name = filename.lowercase()
        return when {
            zipMagic(data) -> zipSeq(data, password, limits)
            gzipMagic(data) -> {
                val asTar = name.endsWith(".tar.gz") || name.endsWith(".tgz")
                gzSeq(data, filename, asTar, limits)
            }
            bzip2Magic(data) -> {
                val asTar = name.endsWith(".tar.bz2") || name.endsWith(".tbz") ||
                    name.endsWith(".tbz2")
                bz2Seq(data, filename, asTar, limits)
            }
            tarMagic(data) || name.endsWith(".tar") ->
                tarSeq(ByteArrayInputStream(data), data.size.toLong(), limits)
            name.endsWith(".7z") -> throw ArchiveError("7z 暂时解不开，先解压或转成 zip")
            name.endsWith(".rar") -> throw ArchiveError("rar 暂时解不开，先解压或转成 zip")
            else -> throw ArchiveError("看不懂这个压缩包：$filename")
        }
    }

    private fun zipSeq(data: ByteArray, password: String?, limits: Limits): Sequence<ArchiveEntry> =
        sequence {
            val z = runCatching { openZip(data, Charsets.UTF_8) }.getOrElse {
                throw ArchiveError("压缩包读不下去：${it.message ?: "结构损坏"}")
            }
            try {
                var count = 0
                var total = 0L
                for (e in z.entries) {
                    if (e.isDirectory) continue
                    checked(e.name, count + 1, limits)
                    val gpb = e.generalPurposeBit
                    if (gpb?.usesStrongEncryption() == true) {
                        throw ArchiveError(
                            "「${e.name}」用了 AES 加密，应用里解不开；先解压成不加密的 zip 再来"
                        )
                    }
                    val bytes = if (gpb?.usesEncryption() == true) {
                        if (password.isNullOrEmpty()) throw ArchivePasswordRequired(e.name)
                        decryptEntry(z, e, password, limits).also { total += it.size }
                    } else {
                        val want = if (e.size in 1..Int.MAX_VALUE.toLong()) e.size.toInt() else 0
                        val before = total
                        val raw = z.getInputStream(e).use { input ->
                            if (want > 0) readExact(input, want, limits)
                            else drain(input, total, limits) { v -> total = v }
                        }
                        if (want > 0) total = before + raw.size
                        raw
                    }
                    count++
                    if (total > limits.maxTotal) throw tooBig(count, total, limits)
                    checkTotal(total, data.size.toLong(), count, limits)
                    if (bytes.isNotEmpty()) yield(ArchiveEntry(e.name, bytes))
                }
                if (count == 0) throw ArchiveError("压缩包是空的")
            } finally {
                runCatching { z.close() }
            }
        }

    private fun tarSeq(input: InputStream, rawSize: Long, limits: Limits): Sequence<ArchiveEntry> =
        sequence {
            var count = 0
            var total = 0L
            TarArchiveInputStream(input).use { tin ->
                while (true) {
                    val e = try {
                        tin.nextEntry
                    } catch (ex: Exception) {
                        throw ArchiveError("tar 读不下去：${ex.message ?: "结构损坏"}")
                    } ?: break
                    if (e.isDirectory) continue
                    checked(e.name, count + 1, limits)
                    val want = if (e.size in 1..Int.MAX_VALUE.toLong()) e.size.toInt() else 0
                    val before = total
                    val bytes = if (want > 0) readExact(tin, want, limits) else drain(tin, total, limits) { total = it }
                    // drain 自己会累计 total，精确读的那条得自己加
                    if (want > 0) total = before + bytes.size
                    count++
                    if (total > limits.maxTotal) throw tooBig(count, total, limits)
                    checkTotal(total, rawSize, count, limits)
                    if (bytes.isNotEmpty()) yield(ArchiveEntry(e.name, bytes))
                }
            }
            if (count == 0) throw ArchiveError("压缩包是空的")
        }

    private fun gzSeq(
        data: ByteArray,
        filename: String,
        asTar: Boolean,
        limits: Limits,
    ): Sequence<ArchiveEntry> = sequence {
        val gz = runCatching {
            GzipCompressorInputStream(ByteArrayInputStream(data), true)
        }.getOrElse { throw ArchiveError("gz 解不开：${it.message ?: "结构损坏"}") }
        gz.use { g ->
            if (asTar) {
                yieldAll(tarSeq(g, data.size.toLong(), limits))
            } else {
                val bytes = readBounded(g, limits)
                if (bytes.size > limits.maxTotal) throw tooBig(1, bytes.size.toLong(), limits)
                checkTotal(bytes.size.toLong(), data.size.toLong(), 1, limits)
                yield(ArchiveEntry(stripSuffix(filename, ".gz"), bytes))
            }
        }
    }

    private fun bz2Seq(
        data: ByteArray,
        filename: String,
        asTar: Boolean,
        limits: Limits,
    ): Sequence<ArchiveEntry> = sequence {
        val bz = runCatching {
            BZip2CompressorInputStream(ByteArrayInputStream(data), true)
        }.getOrElse { throw ArchiveError("bz2 解不开：${it.message ?: "结构损坏"}") }
        bz.use { b ->
            if (asTar) {
                yieldAll(tarSeq(b, data.size.toLong(), limits))
            } else {
                val bytes = readBounded(b, limits)
                if (bytes.size > limits.maxTotal) throw tooBig(1, bytes.size.toLong(), limits)
                checkTotal(bytes.size.toLong(), data.size.toLong(), 1, limits)
                yield(ArchiveEntry(stripSuffix(stripSuffix(filename, ".bz2"), ".bz"), bytes))
            }
        }
    }

    /** 整段读，但一超上限就停，不把内存吃穿 */
    private fun readBounded(input: InputStream, limits: Limits): ByteArray = drain(input, 0, limits) { }

    private fun tooBig(entries: Int, bytes: Long, limits: Limits): ArchiveTooBig = ArchiveTooBig(
        entries,
        bytes,
        limits,
        if (entries > limits.maxEntries) {
            "压缩包太大：超过 ${limits.maxEntries} 条上限"
        } else {
            "解开后超过 ${limits.maxTotal / 1048576}MB 上限"
        },
    )

    // ------------------------------------------------------------------ //

    private fun zipMagic(d: ByteArray) =
        d.size >= 4 && d[0] == 'P'.code.toByte() && d[1] == 'K'.code.toByte() &&
            (d[2].toInt() == 3 || d[2].toInt() == 5 || d[2].toInt() == 7)

    private fun gzipMagic(d: ByteArray) =
        d.size >= 2 && (d[0].toInt() and 0xFF) == 0x1F && (d[1].toInt() and 0xFF) == 0x8B

    private fun bzip2Magic(d: ByteArray) =
        d.size >= 3 && d[0] == 'B'.code.toByte() && d[1] == 'Z'.code.toByte() &&
            d[2] == 'h'.code.toByte()

    /** ustar 的 magic 在 257 字节处 */
    private fun tarMagic(d: ByteArray): Boolean {
        if (d.size < 265) return false
        val m = String(d, 257, 5, Charsets.US_ASCII)
        return m == "ustar"
    }

    /** zip 的中央目录里有条目数，不用解压就能数出来；tar 家族数不出来（要整段解），返回 null */
    fun countEntries(data: ByteArray, filename: String = ""): Int? {
        if (!zipMagic(data)) return null
        return runCatching {
            openZip(data, Charsets.UTF_8).use { z ->
                var n = 0
                for (e in z.entries) if (!e.isDirectory) n++
                n
            }
        }.getOrNull()
    }

    /** 包里是不是有加密条目（zip 才有；tar/gz 本身不带密码） */
    fun isEncrypted(data: ByteArray): Boolean {
        if (!zipMagic(data)) return false
        return runCatching {
            openZip(data, Charsets.UTF_8).use { zf ->
                zf.entries.asSequence().any { e ->
                    val g = e.generalPurposeBit
                    g?.usesEncryption() == true || g?.usesStrongEncryption() == true
                }
            }
        }.getOrDefault(false)
    }

    private fun openZip(data: ByteArray, charset: java.nio.charset.Charset): ZipFile =
        ZipFile.builder()
            .setSeekableByteChannel(SeekableInMemoryByteChannel(data))
            .setCharset(charset)
            .setUseUnicodeExtraFields(true)
            .get()

    private fun readZip(data: ByteArray, password: String?, limits: Limits): List<ArchiveEntry> {
        // 中文 Windows 打的包名字常是 GBK：先 UTF-8，出现替换字符再换 GBK 重来
        var entries = runCatching { readZipWith(data, Charsets.UTF_8, password, limits) }
            .getOrElse { e ->
                if (e is ArchivePasswordRequired || e is ArchiveError) throw e
                throw ArchiveError("压缩包读不下去：${e.message ?: "结构损坏"}")
            }
        if (entries.any { it.name.contains('\uFFFD') }) {
            val alt = runCatching {
                readZipWith(data, charsetOrNull("GBK") ?: Charsets.UTF_8, password, limits)
            }.getOrDefault(emptyList())
            if (alt.isNotEmpty()) entries = alt
        }
        return entries
    }

    private fun readZipWith(
        data: ByteArray,
        charset: java.nio.charset.Charset,
        password: String?,
        limits: Limits,
    ): List<ArchiveEntry> {
        val out = ArrayList<ArchiveEntry>()
        var total = 0L
        val zf = runCatching { openZip(data, charset) }.getOrElse {
            throw ArchiveError("压缩包读不下去：${it.message ?: "结构损坏"}")
        }
        zf.use { z ->
            for (e in z.entries) {
                if (e.isDirectory) continue
                checked(e.name, out.size + 1, limits)
                val gpb = e.generalPurposeBit
                val strong = gpb?.usesStrongEncryption() == true
                val weak = gpb?.usesEncryption() == true || strong
                if (!weak) {
                    val bytes = z.getInputStream(e).use { drain(it, total, limits) { v -> total = v } }
                    if (bytes.isNotEmpty()) out.add(ArchiveEntry(e.name, bytes))
                    continue
                }
                // 加密条目
                if (strong) {
                    throw ArchiveError(
                        "「${e.name}」用了 AES 加密，应用里解不开；先解压成不加密的 zip 再来"
                    )
                }
                if (password.isNullOrEmpty()) throw ArchivePasswordRequired(e.name)
                val bytes = decryptEntry(z, e, password, limits)
                total += bytes.size
                if (total > limits.maxTotal) throw tooBig(0, total, limits)
                if (bytes.isNotEmpty()) out.add(ArchiveEntry(e.name, bytes))
            }
        }
        checkTotal(total, data.size.toLong(), out.size, limits)
        return out
    }

    /** ZipCrypto（传统 PKWARE 加密）：12 字节头 + 数据一起走密钥流 */
    private fun decryptEntry(z: ZipFile, e: ZipArchiveEntry, password: String, limits: Limits): ByteArray {
        val raw = z.getRawInputStream(e).use { it.readBytes() }
        if (raw.size <= 12) throw ArchiveError("「${e.name}」数据不完整")
        if (raw.size > limits.maxTotal) throw tooBig(0, raw.size.toLong(), limits)
        val crypto = ZipCrypto(password)
        val head = ByteArray(12)
        for (i in 0 until 12) head[i] = crypto.decrypt(raw[i])
        // 校验位：有 data descriptor 时是时间高字节，否则是 CRC 高字节
        val want = if (e.generalPurposeBit?.usesDataDescriptor() == true) {
            ((e.time shr 8) and 0xFF).toByte()
        } else {
            ((e.crc shr 24) and 0xFF).toByte()
        }
        if (head[11] != want) throw ArchiveError("密码不对，解不开「${e.name}」")
        val body = ByteArray(raw.size - 12)
        for (i in 12 until raw.size) body[i - 12] = crypto.decrypt(raw[i])
        return when (e.method) {
            0 -> body
            8 -> inflateRaw(body, limits)
            else -> throw ArchiveError("「${e.name}」的压缩方式 ${e.method} 解不开")
        }
    }

    private fun inflateRaw(body: ByteArray, limits: Limits): ByteArray {
        val inf = java.util.zip.Inflater(true)
        try {
            inf.setInput(body)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(32 * 1024)
            while (!inf.finished()) {
                val n = inf.inflate(buf)
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break
                    continue
                }
                out.write(buf, 0, n)
                if (out.size().toLong() > limits.maxTotal) throw tooBig(0, out.size().toLong(), limits)
            }
            return out.toByteArray()
        } catch (ex: java.util.zip.DataFormatException) {
            throw ArchiveError("密码不对或者数据坏了：${ex.message}")
        } finally {
            inf.end()
        }
    }

    /** PKWARE 传统加密的密钥流 */
    private class ZipCrypto(password: String) {
        private var k0 = 0x12345678
        private var k1 = 0x23456789
        private var k2 = 0x34567890

        init {
            for (b in password.toByteArray(Charsets.UTF_8)) update(b)
        }

        private fun update(b: Byte) {
            val c = b.toInt() and 0xFF
            k0 = crc32(k0, c)
            k1 = (k1 + (k0 and 0xFF)) * 134775813 + 1
            k2 = crc32(k2, (k1 ushr 24) and 0xFF)
        }

        private fun streamByte(): Int {
            val t = (k2 or 2) and 0xFFFF
            return ((t * (t xor 1)) ushr 8) and 0xFF
        }

        fun decrypt(c: Byte): Byte {
            val p = ((c.toInt() and 0xFF) xor streamByte()).toByte()
            update(p)
            return p
        }

        private fun crc32(crc: Int, b: Int): Int =
            (crc ushr 8) xor CRC_TABLE[(crc xor b) and 0xFF]
    }

    private fun readTar(data: ByteArray, limits: Limits): List<ArchiveEntry> {
        val out = ArrayList<ArchiveEntry>()
        var total = 0L
        TarArchiveInputStream(ByteArrayInputStream(data)).use { tin ->
            while (true) {
                val e = try { tin.nextEntry } catch (ex: Exception) {
                    throw ArchiveError("tar 读不下去：${ex.message ?: "结构损坏"}")
                } ?: break
                if (e.isDirectory) continue
                checked(e.name, out.size + 1, limits)
                val bytes = drain(tin, total, limits) { total = it }
                if (bytes.isNotEmpty()) out.add(ArchiveEntry(e.name, bytes))
            }
        }
        checkTotal(total, data.size.toLong(), out.size, limits)
        return out
    }

    private fun readGzip(data: ByteArray, filename: String, limits: Limits): List<ArchiveEntry> {
        val inner = runCatching {
            GzipCompressorInputStream(ByteArrayInputStream(data), true).use { readBounded(it, limits) }
        }.getOrElse { throw ArchiveError("gz 解不开：${it.message ?: "结构损坏"}") }
        if (inner.size > limits.maxTotal) throw tooBig(0, inner.size.toLong(), limits)
        // .tar.gz / .tgz，或者里面本来就是 tar
        val name = filename.lowercase()
        if (name.endsWith(".tar.gz") || name.endsWith(".tgz") || tarMagic(inner)) return readTar(inner, limits)
        // 单个 .gz 也要过压缩比这道闸，不然 20MB 的 A 压成几十 KB 就混进来了
        checkTotal(inner.size.toLong(), data.size.toLong(), 1, limits)
        return listOf(ArchiveEntry(stripSuffix(filename, ".gz"), inner))
    }

    private fun readBzip2(data: ByteArray, filename: String, limits: Limits): List<ArchiveEntry> {
        val inner = runCatching {
            BZip2CompressorInputStream(ByteArrayInputStream(data), true).use { readBounded(it, limits) }
        }.getOrElse { throw ArchiveError("bz2 解不开：${it.message ?: "结构损坏"}") }
        if (inner.size > limits.maxTotal) throw tooBig(0, inner.size.toLong(), limits)
        val name = filename.lowercase()
        if (name.endsWith(".tar.bz2") || name.endsWith(".tbz") || name.endsWith(".tbz2") || tarMagic(inner)) {
            return readTar(inner, limits)
        }
        checkTotal(inner.size.toLong(), data.size.toLong(), 1, limits)
        return listOf(ArchiveEntry(stripSuffix(stripSuffix(filename, ".bz2"), ".bz"), inner))
    }

    // ------------------------------------------------------------------ //

    /** 已知长度就一次分配到位，不再 BAOS 撑大再拷贝一遍（两万份时这部分垃圾很可观） */
    private fun readExact(input: InputStream, size: Int, limits: Limits): ByteArray {
        if (size <= 0) return ByteArray(0)
        if (size.toLong() > limits.maxTotal) throw tooBig(0, size.toLong(), limits)
        val out = ByteArray(size)
        var off = 0
        while (off < size) {
            val n = input.read(out, off, size - off)
            if (n <= 0) break
            off += n
        }
        return if (off == size) out else out.copyOf(off)
    }

    private fun drain(input: InputStream, already: Long, limits: Limits, setTotal: (Long) -> Unit): ByteArray {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(32 * 1024)
        var total = already
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > limits.maxTotal) throw tooBig(0, total, limits)
            setTotal(total)
            bos.write(buf, 0, n)
        }
        return bos.toByteArray()
    }

    private fun checked(name: String, index: Int, limits: Limits) {
        if (index > limits.maxEntries) {
            throw ArchiveTooBig(
                index,
                0,
                limits,
                "压缩包里条目太多（$index 个，这次的包上限 ${limits.maxEntries} 个）",
            )
        }
        val normalized = name.replace('\\', '/')
        // 只有「..」这一整段才是往上跳；「Heal the world..-822C7.txt」这种名字里带两个点是正常的
        val escapes = normalized.split('/').any { it == ".." }
        if (normalized.startsWith("/") || escapes ||
            normalized.matches(Regex("^[A-Za-z]:.*"))
        ) {
            throw ArchiveError("压缩包里有可疑路径「$name」，解包可能写到别的地方")
        }
    }

    private fun checkTotal(total: Long, rawSize: Long, entries: Int, limits: Limits) {
        if (entries == 0) throw ArchiveError("压缩包是空的")
        if (total > RATIO_FLOOR && total / maxOf(1L, rawSize) > limits.maxRatio) {
            throw ArchiveError("压缩比 ${total / rawSize}:1，疑似压缩炸弹")
        }
    }

    private fun stripSuffix(name: String, suffix: String): String {
        val path = name.replace('\\', '/')
        val dir = path.substringBeforeLast('/', "")
        val base = path.substringAfterLast('/')
        val cut = (if (base.lowercase().endsWith(suffix)) base.dropLast(suffix.length) else base)
            .ifEmpty { "sheet" }
        return if (dir.isEmpty()) cut else "$dir/$cut"
    }

    private fun charsetOrNull(name: String): java.nio.charset.Charset? =
        runCatching { java.nio.charset.Charset.forName(name) }.getOrNull()

    private val CRC_TABLE = IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
        c
    }
}
