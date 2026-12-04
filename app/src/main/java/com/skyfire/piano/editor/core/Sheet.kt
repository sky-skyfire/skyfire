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

/** 一个音符；时间是毫秒，层号 1/2。 */
data class Note(var time: Int, var key: Int, var layer: Int = 1)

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

/** 乐器列表（与 APK assets/Instruments 下的目录一致）。 */
val INSTRUMENTS = listOf(
    "Piano", "Guitar", "Harp", "Flute", "Ukulele",
    "Orff", "Xylophone", "Bassoon", "Electric Guitar", "Winter Piano",
)
