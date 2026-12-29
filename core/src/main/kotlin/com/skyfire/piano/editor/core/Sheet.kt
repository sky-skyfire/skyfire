package com.skyfire.piano.editor.core

import kotlin.math.max
import kotlin.math.roundToInt

/** 15 键：A1..A5 B1..B5 C1..C5，下标 0..14。 */
object Keys {
    val names: List<String> = buildList {
        for (row in listOf("A", "B", "C")) for (c in 1..5) add("$row$c")
    }

    fun index(token: String): Int {
        val t = token.trim().uppercase()
        require(t.length == 2) { "非法键名: $token" }
        val row = "ABC".indexOf(t[0])
        val col = t[1].digitToIntOrNull() ?: -1
        require(row >= 0 && col in 1..5) { "非法键名: $token" }
        return row * 5 + (col - 1)
    }

    fun name(i: Int): String = names[i]
}

/**
 * 一个音符；时间是毫秒，层号 1/2/3 = 主旋律/和声/伴奏（0 表示无）。
 *
 * [durationMs] 是显式时长；0 = 不写，播放时按延音档/相邻音推算。
 */
data class Note(
    var time: Int,
    var key: Int,
    var layer: Int = 1,
    var durationMs: Int = 0,
)

class Sheet(
    var name: String = "",
    var author: String = "",
    var transcriber: String = "",
    var bpm: Int = 320,
    var bits: Int = 16,
    var pitch: Int = 0,
    var instrument: String = "Piano",
    val notes: MutableList<Note> = mutableListOf(),
) {
    val slotMs: Int get() = max(1, 60000 / max(1, bpm))

    fun slotOf(timeMs: Int): Int = (timeMs.toDouble() / slotMs).roundToInt()

    fun slotCount(): Int = (notes.maxOfOrNull { slotOf(it.time) } ?: -1) + 1

    fun durationMs(): Int = notes.maxOfOrNull { it.time } ?: 0

    fun sort() = notes.sortWith(compareBy({ it.time }, { it.layer }, { it.key }))

    fun copy(): Sheet = Sheet(
        name = name, author = author, transcriber = transcriber, bpm = bpm,
        bits = bits, pitch = pitch, instrument = instrument,
        notes = notes.map { it.copy() }.toMutableList(),
    )
    fun layerCount(layer: Int) = notes.count { it.layer == layer }

    /** 在第 slot 格上找到某个键（不分层）。 */
    fun find(slot: Int, key: Int): Note? {
        val t = slot * slotMs
        return notes.firstOrNull { it.time == t && it.key == key }
    }
}

/** 15 个键的实际音高（采样本体就是这么录的：Piano key0=C4 … key14=C6）。 */
val NOTE_NAMES = listOf(
    "C4", "D4", "E4", "F4", "G4", "A4", "B4",
    "C5", "D5", "E5", "F5", "G5", "A5", "B5", "C6",
)

fun noteName(key: Int): String = NOTE_NAMES[key.coerceIn(0, 14)]

/** 按声部落音时的默认音长：主旋律 380 / 和声 560 / 伴奏 960ms（不小于一格）。 */
fun defaultDurationMs(layer: Int, slotMs: Int): Int = when (layer) {
    2 -> 560
    3 -> 960
    else -> 380
}.coerceAtLeast(slotMs).coerceAtMost(8000)

/** 编辑器可用的标准时值档（单位：格）：16 分 / 8 分 / 4 分 / 2 分 / 附点 2 分 / 全音符。 */
val DURATION_STEPS = intArrayOf(1, 2, 4, 8, 12, 16)

/** 把任意格数吸附到最近的标准时值档；相等时取较短的一档。 */
fun nearestDurationSlots(slots: Int): Int {
    val s = slots.coerceAtLeast(1)
    return DURATION_STEPS.minBy { kotlin.math.abs(it - s) }
}

/** 乐器列表（与 APK assets/Instruments 下的目录一致）。 */
val INSTRUMENTS = listOf(
    "Piano", "Guitar", "Harp", "Flute", "Ukulele",
    "Orff", "Xylophone", "Bassoon", "Electric Guitar", "Winter Piano",
)
