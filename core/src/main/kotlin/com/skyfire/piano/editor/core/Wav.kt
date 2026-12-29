package com.skyfire.piano.editor.core

import kotlin.math.max

/** RIFF/WAVE 解码：16/24/8bit PCM，立体声混成单声道。 */
object Wav {

    class Audio(val rate: Int, val samples: FloatArray)

    private fun u16(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
    private fun u32(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF) or
        ((b[i + 1].toInt() and 0xFF) shl 8) or
        ((b[i + 2].toInt() and 0xFF) shl 16) or
        ((b[i + 3].toInt() and 0xFF) shl 24)

    fun decode(bytes: ByteArray): Audio {
        require(bytes.size > 44) { "wav 太短" }
        require(String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") { "不是 RIFF" }
        require(String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") { "不是 WAVE" }
        var pos = 12
        var channels = 1
        var rate = 44100
        var bits = 16
        var dataOff = -1
        var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = u32(bytes, pos + 4)
            when (id) {
                "fmt " -> {
                    channels = max(1, u16(bytes, pos + 10))
                    rate = u32(bytes, pos + 12)
                    bits = u16(bytes, pos + 22)
                }
                "data" -> {
                    dataOff = pos + 8
                    dataLen = minOf(size, bytes.size - dataOff)
                }
            }
            pos += 8 + size + (size and 1)
        }
        require(dataOff >= 0) { "缺少 data 块" }
        val frames = dataLen / ((bits / 8) * channels)
        val out = FloatArray(frames)
        when (bits) {
            16 -> {
                var o = dataOff
                for (i in 0 until frames) {
                    var acc = 0f
                    for (c in 0 until channels) {
                        val v = (bytes[o].toInt() and 0xFF) or (bytes[o + 1].toInt() shl 8)
                        acc += v / 32768f
                        o += 2
                    }
                    out[i] = acc / channels
                }
            }
            24 -> {
                var o = dataOff
                for (i in 0 until frames) {
                    var acc = 0f
                    for (c in 0 until channels) {
                        var v = (bytes[o].toInt() and 0xFF) or
                            ((bytes[o + 1].toInt() and 0xFF) shl 8) or
                            (bytes[o + 2].toInt() shl 16)
                        if (v and 0x800000 != 0) v = v or 0xFF000000.toInt()
                        acc += v / 8388608f
                        o += 3
                    }
                    out[i] = acc / channels
                }
            }
            8 -> {
                var o = dataOff
                for (i in 0 until frames) {
                    var acc = 0f
                    for (c in 0 until channels) {
                        acc += ((bytes[o].toInt() and 0xFF) - 128) / 128f
                        o += 1
                    }
                    out[i] = acc / channels
                }
            }
            else -> throw IllegalArgumentException("不支持的位深 $bits")
        }
        return Audio(rate, out)
    }

    /** 线性插值重采样。 */
    fun resample(src: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to || src.isEmpty()) return src
        val n = max(1, (src.size.toDouble() * to / from).toInt())
        val out = FloatArray(n)
        val step = from.toDouble() / to
        for (i in 0 until n) {
            val p = i * step
            val i0 = p.toInt()
            if (i0 >= src.size - 1) { out[i] = src.last(); continue }
            val f = (p - i0).toFloat()
            out[i] = src[i0] * (1 - f) + src[i0 + 1] * f
        }
        return out
    }

    /** 头尾淡入淡出，避免爆音。 */
    fun fade(src: FloatArray, rate: Int): FloatArray {
        val n = src.size
        val fin = minOf(rate * 2 / 1000, n / 2)
        val fout = minOf(rate * 10 / 1000, n / 2)
        for (i in 0 until fin) src[i] *= i.toFloat() / fin
        for (i in 0 until fout) src[n - 1 - i] *= i.toFloat() / fout
        return src
    }
}
