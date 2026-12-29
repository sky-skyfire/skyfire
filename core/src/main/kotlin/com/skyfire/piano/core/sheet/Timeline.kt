package com.skyfire.piano.core.sheet

import kotlin.random.Random

import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.PI

/** 延音（按住时长）策略：无延音 / 小提琴 / 电吉他 三档。 */
enum class SustainMode(val label: String) {
    OFF("无延音"),
    VIOLIN("小提琴"),
    GUITAR("电吉他");

    companion object {
        fun byName(name: String?): SustainMode = entries.firstOrNull { it.name == name } ?: OFF
    }
}

/** 一条要按下的手指：音高索引 + 按住时长。 */
data class Stroke(val key: Int, val pressMs: Int)

/** 同一时刻要按下的所有键（和弦 = 多条 stroke，一次手势注入）。 */
data class PressEvent(val timeMs: Long, val strokes: List<Stroke>)

/** 打包进一次 dispatchGesture 的一条 stroke，offset 是相对窗口起点的毫秒数。 */
data class WindowStroke(val offsetMs: Long, val key: Int, val pressMs: Int)

/** 一次 dispatchGesture 的完整内容。 */
data class GestureWindow(
    val startMs: Long,
    val strokes: List<WindowStroke>,
) {
    val spanMs: Long get() = strokes.maxOfOrNull { it.offsetMs + it.pressMs } ?: 0L
}

/**
 * 把谱面编译成「绝对时间 → 手势窗口」。
 *
 * 三条设计上的取舍：
 * 1. 只保留绝对时间轴，不把时间差拆成固定块再逐块忙等，避免误差一路累加。
 * 2. 延音按琴键索引建表，每个音符用自己算出的时长；按音符序号取用会错位。
 * 3. 同一时刻的多个音合并成一条手势的多条 stroke（和弦），不逐音发 `press()`。
 */
object Timeline {

    /**
     * 拟人化抖动：真人不会每个音都卡在同一毫秒、按一样长。
     *
     * 三条约束：
     * 1. 同一时刻的音必须抖同一个值，否则和弦会被拆成几个手势窗口；
     * 2. 抖动会被相邻时间差限制，不能把相邻音推过彼此；排序仍保留作为兜底；
     * 3. 时长只小幅伸缩，抬指仍要明显晚于按下。
     */
    fun humanize(
        events: List<PressEvent>,
        rnd: Random = Random.Default,
        timeMs: Int = 6,
        pressMs: Int = 4,
        chordSpreadMs: Int = 0,
        breathMs: Int = 0,
        tailMs: Int = 0,
    ): List<PressEvent> {
        if (timeMs <= 0 && pressMs <= 0 && chordSpreadMs <= 0 && breathMs <= 0 && tailMs <= 0) {
            return events
        }
        val start = events.firstOrNull()?.timeMs ?: 0L
        val out = ArrayList<PressEvent>(events.size + 8)
        var groupStart = 0
        while (groupStart < events.size) {
            val groupTime = events[groupStart].timeMs
            var groupEnd = groupStart + 1
            while (groupEnd < events.size && events[groupEnd].timeMs == groupTime) groupEnd++
            // 抖动不能把相邻事件推过彼此：快速谱面里 ±6ms 已经能让两个相距 8ms 的音
            // 交换顺序，听感会变成「抢拍」。以最近的相邻时间差的一半为局部上限。
            val before = if (groupStart > 0) groupTime - events[groupStart - 1].timeMs else Long.MAX_VALUE
            val after = if (groupEnd < events.size) events[groupEnd].timeMs - groupTime else Long.MAX_VALUE
            val cap = (minOf(before, after).coerceAtLeast(0L) / 2L)
            val shift = if (timeMs > 0) {
                rnd.nextInt(-timeMs, timeMs + 1).toLong().coerceIn(-cap, cap)
            } else 0L
            // 慢速呼吸：整首曲子按几秒一个周期轻轻前后摆，不是每个音独立抖
            val breath = if (breathMs > 0) {
                (sin((groupTime - start) / 2600.0 * 2.0 * PI) * breathMs).roundToLong()
                    .coerceIn(-cap, cap)
            } else 0L
            val base = (groupTime + shift + breath).coerceAtLeast(0L)
            for (e in events.subList(groupStart, groupEnd)) {
                val strokes = e.strokes.map { st ->
                    val d = if (pressMs > 0) rnd.nextInt(-pressMs, pressMs + 1) else 0
                    // 只给本来就比较长的音加尾音，短促音保持干脆
                    val tail = if (tailMs > 0 && st.pressMs >= 30) rnd.nextInt(0, tailMs + 1) else 0
                    st.copy(pressMs = (st.pressMs + d + tail).coerceAtLeast(12))
                }
                // 和弦散开：真人不会把和弦弹得绝对同一毫秒；拆成带微偏移的独立事件，
                // 仍会被 Timeline.pack 装进同一个窗口，不会多一次等待。
                if (chordSpreadMs > 0 && strokes.size > 1) {
                    for (st in strokes) {
                        val offset = rnd.nextInt(-chordSpreadMs, chordSpreadMs + 1).toLong()
                            .coerceIn(-cap, cap)
                        out.add(PressEvent((base + offset).coerceAtLeast(0L), listOf(st)))
                    }
                } else {
                    out.add(PressEvent(base, strokes))
                }
            }
            groupStart = groupEnd
        }
        out.sortBy { it.timeMs }
        return out
    }

    /** 触摸单次手势最多 20 条 stroke（系统硬限制，第 21 条会抛异常）。 */
    const val MAX_STROKES = 20

    /** 键盘协议单窗最多 32 条；uinput/UHID 不受 20 指手势限制。 */
    const val MAX_KEYBOARD_STROKES = 32

    /** 单次手势最长 900ms，太长会被系统判超时、停止响应变钝。 */
    const val MAX_SPAN_MS = 900L

    /** 延音上限，防止极慢 BPM 下按出「长按」把下一个音吞掉。 */
    const val MAX_PRESS_MS = 4000

    /**
     * 同键抬起余量：下一次同键按下之前至少留这么多毫秒给系统采样到“抬起”。
     * 1ms 在 120Hz 屏幕上可能整帧被吞，下一音会被游戏当成连按/长按。
     */
    const val LIFT_MARGIN_MS = 6

    fun pressDurations(
        sheet: Sheet,
        mode: SustainMode,
        floorMs: Int,
        liftMarginMs: Int = LIFT_MARGIN_MS,
    ): IntArray {
        val n = sheet.notes.size
        val out = IntArray(n)
        val beat = if (sheet.bpm > 0) 60_000.0 / sheet.bpm else 500.0
        val main = when (mode) {
            SustainMode.OFF -> 1.0
            SustainMode.VIOLIN -> beat * 1.8
            SustainMode.GUITAR -> beat * 1.2
        }
        val chord = when (mode) {
            SustainMode.OFF -> 1.0
            SustainMode.VIOLIN -> beat * 0.75
            SustainMode.GUITAR -> beat * 0.5
        }
        val short = 1.0
        val oneBeat = beat

        for (i in 0 until n) {
            val note = sheet.notes[i]
            // 显式时长优先：编辑器/转谱写进来的 dur 就是作者想要的发音长度。
            if (note.durationMs > 0) {
                out[i] = note.durationMs.coerceIn(1, MAX_PRESS_MS)
                continue
            }
            val next = sheet.notes.getOrNull(i + 1)
            val prev = if (i > 0) sheet.notes[i - 1] else null
            var isMain = false
            var dur = short
            if (next == null || next.timeMs - note.timeMs > oneBeat) {
                isMain = true
                dur = main
            } else if (next.timeMs == note.timeMs) {
                dur = if (i == 0 || prev!!.timeMs != note.timeMs) chord else short
            } else if (next.timeMs - note.timeMs <= short) {
                dur = short
            }
            if (isMain && next != null && next.timeMs != note.timeMs) dur = main
            out[i] = dur.roundToInt().coerceAtLeast(1)
        }

        // 同一键上的下一次按下之前必须抬起，否则会被游戏当成一次长按。
        // 先从后往前建「下一个同键、且时间严格更大」的索引表，避免每个音都向后扫一遍：
        // 密集谱（几万个音）时原来的 O(n²) 会在播放前的准备阶段吃掉大量时间。
        val nextSame = IntArray(n) { n }
        val lastSame = HashMap<Int, Int>(minOf(n, 32))
        for (i in n - 1 downTo 0) {
            val note = sheet.notes[i]
            var j = lastSame[note.key] ?: n
            // 同刻的重复键不是「下一次按下」，沿已经算好的链继续往后找。
            while (j < n && sheet.notes[j].timeMs <= note.timeMs) j = nextSame[j]
            nextSame[i] = j
            lastSame[note.key] = i
        }
        for (i in 0 until n) {
            val j = nextSame[i]
            if (j < n) {
                val gap = (sheet.notes[j].timeMs - sheet.notes[i].timeMs).toInt()
                val cap = (gap - liftMarginMs).coerceAtLeast(1)
                if (out[i] > cap) out[i] = cap
            }
            if (out[i] > MAX_PRESS_MS) out[i] = MAX_PRESS_MS
        }

        // 下限（防「按下与抬起落在两帧之间被游戏吞掉」）。
        // 下限不能反过来跨过下一次同键：否则 floor 会把刚夹好的 cap 又顶回去。
        if (floorMs > 0) {
            for (i in out.indices) {
                val j = nextSame[i]
                val maxByGap = if (j < n) {
                    val gap = (sheet.notes[j].timeMs - sheet.notes[i].timeMs).toInt()
                    (gap - liftMarginMs).coerceAtLeast(1)
                } else Int.MAX_VALUE
                val floor = minOf(floorMs, maxByGap)
                if (out[i] < floor) out[i] = floor
            }
        }
        return out
    }

    /**
     * @param speed 0.1～3.0，越大越快；时间与延音一起按比例缩短。
     * @param floorMs 最短按压时长（防吞），0 表示不限制。
     * @param allowOverlap True 时不做「下一个任意事件前 1ms」的整体夹取，
     *   让长音可以跨过其它键继续按住（shell/root 的绝对时间轴用；无障碍手势仍要 false）。
     */
    fun buildEvents(
        sheet: Sheet,
        mode: SustainMode,
        speed: Float = 1f,
        floorMs: Int = 0,
        allowOverlap: Boolean = false,
    ): List<PressEvent> {
        if (sheet.notes.isEmpty()) return emptyList()
        val s = speed.coerceIn(0.1f, 3f)
        val durations = pressDurations(sheet, mode, floorMs)
        val grouped = LinkedHashMap<Long, MutableList<Stroke>>()
        for (i in sheet.notes.indices) {
            val note = sheet.notes[i]
            val t = (note.timeMs / s).roundToLong()
            val press = (durations[i] / s).roundToInt().coerceAtLeast(if (floorMs > 0) floorMs else 1)
            grouped.getOrPut(t) { ArrayList(4) }.add(Stroke(note.key, press))
        }
        val events = grouped.entries
            .sortedBy { it.key }
            .map { (t, strokes) -> PressEvent(t, strokes.sortedBy { it.key }) }
        return if (allowOverlap) events else clampToNext(events)
    }

    /**
     * 按住时长不能越过下一个事件：系统同一时刻只允许一个手势在派发，
     * 前一个手势没结束就发不出下一个。原始谱面的「小提琴延音 1.8 拍」在慢速下会超过
     * 到下一个音的距离，这里统一夹到「下一个事件前 1ms」——听感依旧是连奏，但时间轴不漂。
     */
    fun clampToNext(events: List<PressEvent>): List<PressEvent> {
        if (events.size < 2) return events
        return events.mapIndexed { i, e ->
            if (i == events.lastIndex) return@mapIndexed e
            val next = events[i + 1].timeMs
            val gap = (next - e.timeMs).toInt()
            if (gap <= 1) return@mapIndexed e
            PressEvent(e.timeMs, e.strokes.map { it.copy(pressMs = it.pressMs.coerceAtMost(gap - 1)) })
        }
    }

    /**
     * 只夹「同一键」的下一次按下，不夹其它键。
     * shell/root 的绝对时间轴允许长音跨过伴奏继续按住，但同一根手指不能重叠。
     */
    fun clampToNextSameKey(events: List<PressEvent>, marginMs: Int = LIFT_MARGIN_MS): List<PressEvent> {
        if (events.size < 2) return events
        val nextSame = HashMap<Int, Long>()
        val out = events.toMutableList()
        for (i in events.indices.reversed()) {
            val e = events[i]
            var changed = false
            val strokes = e.strokes.map { st ->
                val next = nextSame[st.key]
                if (next == null) {
                    st
                } else {
                    val cap = (next - e.timeMs - marginMs).toInt().coerceAtLeast(1)
                    if (st.pressMs > cap) {
                        changed = true
                        st.copy(pressMs = cap)
                    } else st
                }
            }
            if (changed) out[i] = e.copy(strokes = strokes)
            for (st in e.strokes) nextSame[st.key] = e.timeMs
        }
        return out
    }

    /** 把事件装进一次次的 dispatchGesture：不超过 20 条 stroke、不超过 900ms。 */
    fun pack(
        events: List<PressEvent>,
        maxStrokes: Int = MAX_STROKES,
        maxSpanMs: Long = MAX_SPAN_MS,
    ): List<GestureWindow> {
        if (events.isEmpty()) return emptyList()
        // 触摸后端仍受系统 20 指限制；键盘模式可以传 32，给 uinput/UHID 用。
        val limit = maxStrokes.coerceIn(1, MAX_KEYBOARD_STROKES)
        val out = ArrayList<GestureWindow>(events.size / 2 + 1)
        var start = 0L
        var strokes = ArrayList<WindowStroke>(limit)

        fun flush() {
            if (strokes.isNotEmpty()) {
                out.add(GestureWindow(start, strokes.sortedWith(compareBy({ it.offsetMs }, { it.key }))))
                strokes = ArrayList(limit)
            }
        }

        for (e in events) {
            val end = e.timeMs + (e.strokes.maxOfOrNull { it.pressMs } ?: 0)
            if (strokes.isEmpty()) {
                // 新窗口从当前事件开始，偏移量永远相对当前窗口
                start = e.timeMs
            } else {
                val tooMany = strokes.size + e.strokes.size > limit
                val tooLong = end - start > maxSpanMs
                if (tooMany || tooLong) {
                    flush()
                    start = e.timeMs
                }
            }
            // 单个和弦本身就超过 20 指：只保留前 limit 指（21 键全按这种极端情况，
            // 系统同一时刻只允许一个手势，无法用两条手势拼出真和弦）
            for (st in e.strokes.take(limit)) {
                strokes.add(WindowStroke(e.timeMs - start, st.key, st.pressMs))
            }
            if (strokes.size >= limit) flush()
        }
        flush()
        return out
    }

    /**
     * 总时长（毫秒），用于进度条与列表展示。
     *
     * 最后一个音也要算按住时长：只取 `timeMs` 时，VIOLIN 延音（1.8 拍）和拟人尾音
     * 都落在 totalMs 之外，表现为「进度条已经到最末尾、注入还在弹」。
     * 最小按下时长 1ms 不计入，保持 OFF 模式的旧语义。
     */
    fun totalMs(
        sheet: Sheet,
        speed: Float = 1f,
        mode: SustainMode = SustainMode.OFF,
        floorMs: Int = 0,
    ): Long {
        if (sheet.notes.isEmpty()) return 0
        val s = speed.coerceIn(0.1f, 3f)
        // 不依赖 notes 已排序：last() 在未排序谱面上会取到中间的音
        val idx = sheet.notes.indices.maxByOrNull { sheet.notes[it].timeMs } ?: 0
        val durations = pressDurations(sheet, mode, floorMs)
        // 只有「最小按下时长 1ms」不算延音；显式 dur / 延音档位都是真实发声长度
        val tail = if (durations[idx] <= 1) 0 else durations[idx]
        return ((sheet.notes[idx].timeMs + tail) / s).roundToLong()
    }
}
