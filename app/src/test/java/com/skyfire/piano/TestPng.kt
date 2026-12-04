package com.skyfire.piano

import java.io.DataInputStream
import java.util.zip.Inflater

/**
 * 单测里用的极小 PNG 解码器。
 *
 * Android 单测的编译 classpath 是 android.jar，没有 java.awt / javax.imageio，
 * 所以 ImageIO.read() 用不了；BitmapFactory 在单测里又是被 mock 的空实现。
 * 而自动标定这个算法必须拿**真实截图**当回归基准，不然改阈值全靠猜。
 *
 * 只支持项目里那两张固定素材的格式：8 位、RGB / RGBA、非隔行，够用了。
 */
object TestPng {

    class Image(val px: IntArray, val w: Int, val h: Int)

    fun decode(stream: java.io.InputStream): Image {
        val data = DataInputStream(stream)
        val sig = ByteArray(8)
        data.readFully(sig)
        // PNG 魔数：89 50 4E 47 0D 0A 1A 0A
        require(sig[1].toInt() == 0x50 && sig[2].toInt() == 0x4E) { "不是 PNG" }

        var w = 0
        var h = 0
        var colorType = 0
        val idat = java.io.ByteArrayOutputStream()
        while (true) {
            val len = data.readInt()
            val type = ByteArray(4)
            data.readFully(type)
            val name = String(type, Charsets.US_ASCII)
            val body = ByteArray(len)
            data.readFully(body)
            data.readInt() // CRC，跳过
            when (name) {
                "IHDR" -> {
                    val b = DataInputStream(body.inputStream())
                    w = b.readInt()
                    h = b.readInt()
                    b.readByte() // bitDepth
                    colorType = b.readByte().toInt()
                    require(b.readByte().toInt() == 0) { "不支持隔行 PNG" }
                }
                "IDAT" -> idat.write(body)
                "IEND" -> break
            }
        }
        val channels = when (colorType) {
            2 -> 3
            6 -> 4
            else -> error("不支持的 colorType=$colorType")
        }
        // 解压后的数据每行前面多一个滤波类型字节
        val raw = ByteArray((w * channels + 1) * h)
        Inflater().run {
            setInput(idat.toByteArray())
            var off = 0
            while (off < raw.size) {
                val n = inflate(raw, off, raw.size - off)
                if (n == 0) break
                off += n
            }
            end()
        }

        val stride = w * channels
        val out = ByteArray(stride * h)
        val line = ByteArray(stride + 1)
        var pos = 0
        for (y in 0 until h) {
            System.arraycopy(raw, pos, line, 0, stride + 1)
            pos += stride + 1
            unfilter(line, out, y, stride, channels)
        }
        val px = IntArray(w * h)
        for (i in 0 until w * h) {
            val o = i * channels
            val r = out[o].toInt() and 0xFF
            val g = out[o + 1].toInt() and 0xFF
            val b = out[o + 2].toInt() and 0xFF
            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Image(px, w, h)
    }

    /** PNG 五种逐行滤波 */
    private fun unfilter(line: ByteArray, out: ByteArray, y: Int, stride: Int, bpp: Int) {
        val type = line[0].toInt()
        val base = y * stride
        val prev = (y - 1) * stride
        for (i in 0 until stride) {
            val x = line[i + 1].toInt() and 0xFF
            val a = if (i >= bpp) out[base + i - bpp].toInt() and 0xFF else 0
            val b = if (y > 0) out[prev + i].toInt() and 0xFF else 0
            val c = if (y > 0 && i >= bpp) out[prev + i - bpp].toInt() and 0xFF else 0
            val v = when (type) {
                0 -> x
                1 -> x + a
                2 -> x + b
                3 -> x + (a + b) / 2
                4 -> {
                    val p = a + b - c
                    val pa = kotlin.math.abs(p - a)
                    val pb = kotlin.math.abs(p - b)
                    val pc = kotlin.math.abs(p - c)
                    x + if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
                }
                else -> error("未知滤波类型 $type")
            }
            out[base + i] = v.toByte()
        }
    }
}
