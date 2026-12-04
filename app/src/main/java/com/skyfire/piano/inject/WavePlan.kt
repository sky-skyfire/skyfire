package com.skyfire.piano.inject

/**
 * 注入守护进程里的纯逻辑：解析一行 `W` 协议、把一窗音符摊成事件序列。
 *
 * 单独拎出来是因为这部分最容易出错（同时刻的抬/按顺序、协议字段错位），
 * 而它不碰任何 Android API，可以直接在 JVM 单测里钉住。
 */
object WavePlan {

    data class Stroke(val x: Float, val y: Float, val off: Int, val press: Int) {
        /** 抬起时刻 */
        val up: Int get() = off + press
    }

    /** 一个事件：某时刻按下或抬起某个 stroke */
    data class Ev(val time: Int, val up: Boolean, val stroke: Stroke)

    data class Parsed(val id: Int, val strokes: List<Stroke>)

    /**
     * `W <id> <count> x y off press x y off press ...`
     * 字段坏掉就跳过那一段，不把整窗丢掉。
     */
    fun parse(line: String): Parsed? {
        val parts = line.trim().split(' ').filter { it.isNotEmpty() }
        if (parts.size < 4 || parts[0] != "W") return null
        val id = parts[1].toIntOrNull() ?: return null
        val strokes = ArrayList<Stroke>(parts.size / 4)
        var i = 3
        while (i + 3 < parts.size) {
            val x = parts[i].toFloatOrNull()
            val y = parts[i + 1].toFloatOrNull()
            val off = parts[i + 2].toIntOrNull()
            val press = parts[i + 3].toIntOrNull()
            if (x != null && y != null && off != null && press != null) {
                strokes.add(Stroke(x, y, off, press.coerceAtLeast(1)))
            }
            i += 4
        }
        return Parsed(id, strokes)
    }

    /**
     * 事件序列：按时间升序；同一时刻「抬起」排在「按下」之前，
     * 这样新音符能拿到刚空出来的指针 id，不会顶掉还按着的那根手指。
     */
    fun plan(strokes: List<Stroke>): List<Ev> =
        strokes.flatMap { listOf(Ev(it.off, false, it), Ev(it.up, true, it)) }
            .sortedWith(compareBy<Ev> { it.time }.thenBy { !it.up })
}
