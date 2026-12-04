package com.skyfire.piano.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

/**
 * 读取 HTTP 响应体：按 `Content-Encoding` 解压，并把解压后的字节数卡在上限内。
 *
 * 单独拆出来是为了能纯 JVM 单测 —— 压缩炸弹、截断的 gzip、服务器不认
 * Accept-Encoding 时回明文，这几种情况都在 [HttpBodyTest] 里覆盖。
 * 上限按**解压后**的字节算：压缩比 1000:1 的响应也撑不爆内存。
 */
internal object HttpBody {

    /** 云曲库索引上限；超过按坏响应处理（避免 OOM，也防止被恶意服务器拖死）。 */
    const val DEFAULT_LIMIT = 8 * 1024 * 1024

    fun read(input: InputStream, contentEncoding: String?, limit: Int = DEFAULT_LIMIT): ByteArray {
        val encoding = contentEncoding?.lowercase().orEmpty()
        val stream: InputStream = when {
            encoding.contains("gzip") -> GZIPInputStream(input)
            encoding.contains("deflate") -> InflaterInputStream(input)
            else -> input
        }
        val out = ByteArrayOutputStream(8 * 1024)
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            total += n
            if (total > limit) throw CloudException("响应超过 ${limit / 1024 / 1024}MB")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
