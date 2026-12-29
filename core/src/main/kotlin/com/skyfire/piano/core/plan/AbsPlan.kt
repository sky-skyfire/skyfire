package com.skyfire.piano.core.plan

/**
 * 绝对时间轴的注入协议（纯逻辑，JVM 可单测）。
 *
 * 和旧的 `W`/`K` 窗口不同，这里每个 stroke 带自己的绝对 down/up 时间（`System.nanoTime()/1000`），
 * 守护进程把所有批次放进同一个优先队列，手指可以跨批次保持按下：
 *
 * ```
 * A <batchId> <count> <key> <x> <y> <downUs> <upUs> ...
 * P <batchId> <count> <key> <downUs> <upUs> ...
 * ```
 *
 * `A` 是触摸（x/y），`P` 是键盘/手柄（只按 key 映射）。同一时刻先抬后按，
 * 这样同一个键的连击不会被吞。
 */
object AbsPlan {

    data class Stroke(
        val key: Int,
        val x: Float,
        val y: Float,
        val downUs: Long,
        val upUs: Long,
    )

    data class Parsed(val id: Int, val touch: Boolean, val strokes: List<Stroke>)

    data class Ev(val timeUs: Long, val up: Boolean, val stroke: Stroke)

    fun parse(line: String): Parsed? {
        val parts = line.trim().split(' ').filter { it.isNotEmpty() }
        if (parts.size < 4) return null
        val touch = when (parts[0]) {
            "A" -> true
            "P" -> false
            else -> return null
        }
        val id = parts[1].toIntOrNull() ?: return null
        val count = parts[2].toIntOrNull() ?: return null
        val stride = if (touch) 5 else 3
        if (count < 0 || parts.size < 3 + count * stride) return null
        val out = ArrayList<Stroke>(count)
        var i = 3
        while (i + stride - 1 < parts.size && out.size < count) {
            if (touch) {
                val key = parts[i].toIntOrNull() ?: return null
                val x = parts[i + 1].toFloatOrNull() ?: return null
                val y = parts[i + 2].toFloatOrNull() ?: return null
                val down = parts[i + 3].toLongOrNull() ?: return null
                val up = parts[i + 4].toLongOrNull() ?: return null
                out.add(Stroke(key, x, y, down, up.coerceAtLeast(down + 1)))
                i += 5
            } else {
                val key = parts[i].toIntOrNull() ?: return null
                val down = parts[i + 1].toLongOrNull() ?: return null
                val up = parts[i + 2].toLongOrNull() ?: return null
                out.add(Stroke(key, 0f, 0f, down, up.coerceAtLeast(down + 1)))
                i += 3
            }
        }
        if (out.size != count) return null
        return Parsed(id, touch, out)
    }

    /** 先按时间升序；同一时刻先抬后按，避免同键连击被当成一次长按。 */
    fun events(parsed: Parsed): List<Ev> =
        parsed.strokes.flatMap { listOf(Ev(it.downUs, false, it), Ev(it.upUs, true, it)) }
            .sortedWith(compareBy<Ev> { it.timeUs }.thenBy { !it.up })

    fun encodeTouch(batchId: Int, strokes: List<Stroke>): String = buildString {
        append("A ").append(batchId).append(' ').append(strokes.size)
        for (s in strokes) {
            append(' ').append(s.key)
            append(' ').append(s.x.toInt())
            append(' ').append(s.y.toInt())
            append(' ').append(s.downUs)
            append(' ').append(s.upUs)
        }
    }

    fun encodeKeys(batchId: Int, strokes: List<Stroke>): String = buildString {
        append("P ").append(batchId).append(' ').append(strokes.size)
        for (s in strokes) {
            append(' ').append(s.key)
            append(' ').append(s.downUs)
            append(' ').append(s.upUs)
        }
    }
}
