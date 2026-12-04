package com.skysheet

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/**
 * 把「毫秒浮点数」的音符流对齐到 Sky Studio 的整数格。
 *
 * Sky Studio 的播放粒度是 `slot = 60000 // bpm`（整除，不是浮点）。
 * 所以把任意来源的时间轴转过来时，必须挑一个 bpm 让 slot 尽量贴近原谱的最小节拍，
 * 再把每个时间点四舍五入到最近的格。
 */

/** 找一个整数 bpm，使 60000//bpm 最接近 unitMs。返回 (bpm, 误差, slot)。 */
fun bestBpm(unitMs: Double): Triple<Int, Double, Int> {
    val unit = maxOf(unitMs, 1.0)
    val target = 60000.0 / unit
    val base = target.toInt()
    var bestB = -1
    var bestErr = 0.0
    var bestSlot = 0
    var bestExact = 0.0
    for (b in maxOf(1, base - 4)..(base + 4)) {
        val slot = 60000 / b
        val err = abs(slot - unit)
        val exact = abs(60000.0 / b - unit)
        // 多个 bpm 落在同一格时，取 60000/bpm 最接近 unit 的，免得分页漂移
        if (bestB < 0 || err < bestErr - 1e-9 ||
            (abs(err - bestErr) <= 1e-9 && exact < bestExact - 1e-9)
        ) { bestB = b; bestErr = err; bestSlot = slot; bestExact = exact }
    }
    if (bestB < 0) {
        val b = maxOf(1, Math.rint(target).toInt())
        return Triple(b, 0.0, 60000 / b)
    }
    return Triple(bestB, bestErr, bestSlot)
}

/** 用相邻时间差的最小值当基准节拍（缺省 100ms）。 */
fun guessUnit(times: Iterable<Double>): Double {
    val set = java.util.TreeSet<Double>()
    for (t in times) set.add(Math.rint(t * 1000.0) / 1000.0)
    var minGap = Double.MAX_VALUE
    var prev: Double? = null
    for (v in set) {
        if (prev != null) {
            val g = v - prev!!
            if (g > 1.0 && g < minGap) minGap = g
        }
        prev = v
    }
    return if (minGap == Double.MAX_VALUE) 100.0 else minGap
}

/** events: [(time_ms, key_index)] -> (bpm, slot_ms, notes, 最大误差ms) */
fun fit(events: List<Pair<Double, Int>>, layer: Int = 1): FitResult {
    if (events.isEmpty()) return FitResult(120, 500, mutableListOf(), 0.0)
    val unit = guessUnit(events.map { it.first })
    val (bpm, _err, slotRaw) = bestBpm(unit)
    val slot = maxOf(1, slotRaw)
    var maxErr = 0.0
    val notes = ArrayList<Note>(events.size)
    for ((t, idx) in events) {
        val snapped = (Math.rint(t / slot) * slot).toInt()
        val e = abs(t - snapped)
        if (e > maxErr) maxErr = e
        notes.add(Note.of(snapped, idx, layer))
    }
    notes.sortBy { it.time }
    return FitResult(bpm, slot, notes, maxErr)
}

class FitResult(val bpm: Int, val slot: Int, val notes: MutableList<Note>, val maxError: Double)

// --------------------------------------------------------------------------- //
// AES-256-CBC（用平台自带实现，Android / JVM 都有）
// --------------------------------------------------------------------------- //
fun cbcDecrypt(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    return cipher.doFinal(data)
}

fun pkcs7Unpad(data: ByteArray): ByteArray {
    if (data.isEmpty()) return data
    val pad = data[data.size - 1].toInt() and 0xFF
    if (pad < 1 || pad > 16 || pad > data.size) throw SheetError("PKCS#7 填充非法")
    for (i in data.size - pad until data.size) {
        if ((data[i].toInt() and 0xFF) != pad) throw SheetError("PKCS#7 填充非法")
    }
    return data.copyOfRange(0, data.size - pad)
}

fun base64Decode(text: String): ByteArray {
    var s = text.trim()
    while (s.length % 4 != 0) s += "="
    return java.util.Base64.getMimeDecoder().decode(s)
}
