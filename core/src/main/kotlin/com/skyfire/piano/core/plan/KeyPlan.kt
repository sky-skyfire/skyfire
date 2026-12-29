package com.skyfire.piano.core.plan

/**
 * 键盘协议 `K <id> <count> <noteIndex> <offMs> <pressMs> ...` 的纯逻辑。
 *
 * 注意这里传的是谱面的音高索引（0..N-1），不是 Linux/Android 键码；
 * 守护进程按当前键盘方案把索引映射到实际按键。索引 0 必须合法。
 */
object KeyPlan {

    data class Stroke(val code: Int, val off: Int, val press: Int) {
        val up: Int get() = off + press
    }

    data class Ev(val time: Int, val up: Boolean, val code: Int)

    data class Parsed(val id: Int, val strokes: List<Stroke>)

    fun parse(line: String): Parsed? {
        val parts = line.trim().split(' ').filter { it.isNotEmpty() }
        if (parts.size < 4 || parts[0] != "K") return null
        val id = parts[1].toIntOrNull() ?: return null
        val count = parts[2].toIntOrNull() ?: return null
        val strokes = ArrayList<Stroke>(count.coerceIn(0, 32))
        var i = 3
        while (i + 2 < parts.size && strokes.size < count) {
            val code = parts[i].toIntOrNull()
            val off = parts[i + 1].toIntOrNull()
            val press = parts[i + 2].toIntOrNull()
            if (code != null && off != null && press != null && code >= 0) {
                strokes.add(Stroke(code, off.coerceAtLeast(0), press.coerceAtLeast(1)))
            }
            i += 3
        }
        return Parsed(id, strokes)
    }

    /** 同一时刻先抬后按，避免同一个键的连击被吞；按时间升序。 */
    fun plan(strokes: List<Stroke>): List<Ev> =
        strokes.flatMap { listOf(Ev(it.off, false, it.code), Ev(it.up, true, it.code)) }
            .sortedWith(compareBy<Ev> { it.time }.thenBy { !it.up })
}
