package com.skyfire.piano.editor.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.skyfire.piano.editor.core.Codec
import com.skyfire.piano.editor.core.Note
import com.skyfire.piano.editor.audio.Sampler
import com.skyfire.piano.editor.core.Sheet
import com.skyfire.piano.editor.core.defaultDurationMs
import com.skyfire.piano.editor.core.nearestDurationSlots
import kotlin.math.max
import kotlin.math.roundToInt

/** 编辑器的全部可变状态（Compose 侧只读它）。 */
class EditorState(private val context: Context) {

    var sheet: Sheet by mutableStateOf(Sheet(name = "未命名"))
        private set
    var fileLabel: String by mutableStateOf("新建")
        private set
    var tool: Int by mutableIntStateOf(1)          // 1=主旋律，2=和声，3=伴奏，0=橡皮，4=选择
    /** 新音符默认长度（格数）；0 = 不写 dur，播放时按延音档推算；-1 = 按声部默认值 */
    var noteLenSlots: Int by mutableIntStateOf(1)
    var slotsPerPage: Int by mutableIntStateOf(24)
    var page: Int by mutableIntStateOf(0)
    var playing: Boolean by mutableStateOf(false)
    var position: Int by mutableIntStateOf(0)
    var message: String by mutableStateOf("")
    var rev: Int by mutableIntStateOf(0)         // 每次编辑 +1，驱动 Canvas 重绘

    /** 当前选中的音符（time,key）；只有 tool=4 时用来改长度 */
    var selectedTime: Int? by mutableStateOf(null)
        private set
    var selectedKey: Int? by mutableStateOf(null)
        private set

    /** 当前格剪贴板：只存音符内容，粘贴时重新定位到目标格 */
    private var slotClipboard: List<Note> = emptyList()
    var hasSlotClipboard: Boolean by mutableStateOf(false)
        private set

    /** 有未保存的改动：返回时据此弹「要不要存」 */
    var dirty by mutableStateOf(false)
        private set

    fun markDirty() {
        rev++
        dirty = true
    }

    fun markSaved() {
        dirty = false
    }

    val sampler = Sampler(com.skyfire.piano.data.InstrumentStore.loader(context))
    /** 当前录入格（15 键面板往这里写） */
    var cursor: Int by mutableIntStateOf(0)
    /** 按一个键后自动进一格 */
    var autoAdvance: Boolean by mutableStateOf(false)

    private val undoStack = ArrayDeque<List<Note>>()
    private val redoStack = ArrayDeque<List<Note>>()

    /**
     * 能用的音色 = 随包的（assets，目前只有 Piano）+ 用户导入的（filesDir）。
     *
     * 谱面里写着没有的音色时退回第一套，免得播放时 open 直接抛。
     */
    var instruments: List<String> by mutableStateOf(
        com.skyfire.piano.data.InstrumentStore.all(context).ifEmpty { listOf("Piano") }
    )
        private set

    /** 导入 / 删除音色之后重新读一遍，编辑器里的列表跟着变 */
    fun reloadInstruments() {
        instruments = com.skyfire.piano.data.InstrumentStore.all(context).ifEmpty { listOf("Piano") }
        if (sheet.instrument !in instruments) {
            sheet.instrument = instruments.first()
            sampler.setInstrument(sheet.instrument)
        }
    }

    init {
        message = "从曲库挑一首开始改"
    }

    /** 谱面里记的音色不在包里时，落到能用的那一套 */
    private fun usable(instrument: String): String =
        if (instrument in instruments) instrument else instruments.first()

    // ---------------------------------------------------------- 载入 / 保存

    fun load(newSheet: Sheet, label: String) {
        stop()
        sheet = newSheet
        fileLabel = label
        page = 0
        position = 0
        undoStack.clear()
        redoStack.clear()
        newSheet.instrument = usable(newSheet.instrument)
        sampler.setInstrument(newSheet.instrument)
        message = "已载入 $label · ${newSheet.notes.size} 音符"
        dirty = false
        rev++
    }

    fun toAbc(): ByteArray = Codec.encodeUtf16Bom(Codec.toAbc(sheet))
    fun toJson(): ByteArray {
        // 保存前统一做一次同键防吞音封顶，作者能看到提示；播放时还会再夹一次。
        sanitizeDurations()
        return Codec.encodeUtf16Bom(Codec.toJson(sheet))
    }
    fun suggestedName(): String = (sheet.name.ifBlank { "sheet" }) + ".txt"

    // ---------------------------------------------------------- 光标 + 键盘录入

    /** 跳到某一格：播放中就顺带让音频跳过去 */
    fun seek(slot: Int) {
        cursor = slot.coerceAtLeast(0)
        if (playing) sampler.seek(cursor * sheet.slotMs)
        val p = cursor / slotsPerPage
        if (p != page) page = p.coerceIn(0, pageCount() - 1)
    }

    fun stepCursor(delta: Int) = seek(cursor + delta)

    /** 某个键在某一格是哪个声部，0 = 没有 */
    fun layerAt(key: Int, slot: Int = cursor): Int {
        val t = slot * sheet.slotMs
        return sheet.notes.firstOrNull { it.time == t && it.key == key }?.layer ?: 0
    }

    fun durationAt(slot: Int, key: Int): Int =
        sheet.notes.firstOrNull { it.time == slot * sheet.slotMs && it.key == key }?.durationMs ?: 0

    /** 清掉某一格里的全部音 */
    fun clearSlot(slot: Int = cursor) {
        val t = slot * sheet.slotMs
        if (sheet.notes.none { it.time == t }) return
        snapshot()
        sheet.notes.removeAll { it.time == t }
        markDirty()
    }

    /** 复制当前格的音符（时间会换成相对 0，粘贴时再落到目标格） */
    fun copySlot(slot: Int = cursor) {
        val t = slot * sheet.slotMs
        val copied = sheet.notes.filter { it.time == t }.map { it.copy(time = 0) }
        if (copied.isEmpty()) {
            message = "第 ${slot + 1} 格没有音符"
            return
        }
        slotClipboard = copied
        hasSlotClipboard = true
        message = "已复制第 ${slot + 1} 格 · ${copied.size} 个音"
    }

    /** 把剪贴板粘贴到当前格；目标格原有音符会被替换 */
    fun pasteSlot(slot: Int = cursor) {
        if (slotClipboard.isEmpty()) {
            message = "剪贴板是空的，先复制一格"
            return
        }
        snapshot()
        val t = slot * sheet.slotMs
        sheet.notes.removeAll { it.time == t }
        sheet.notes.addAll(slotClipboard.map { it.copy(time = t) })
        sheet.sort()
        if (selectedTime == t) {
            selectedTime = null
            selectedKey = null
        }
        markDirty()
        message = "已粘贴到第 ${slot + 1} 格 · ${slotClipboard.size} 个音"
    }

    /** 试听当前格的和弦/单音，不启动整曲播放 */
    fun auditionSlot(slot: Int = cursor) {
        val notes = sheet.notes.filter { it.time == slot * sheet.slotMs }
        if (notes.isEmpty()) {
            message = "第 ${slot + 1} 格没有音符"
            return
        }
        notes.forEach {
            runCatching { sampler.preview(sheet.instrument, it.key, sheet.pitch) }
        }
        message = "试听第 ${slot + 1} 格 · ${notes.size} 个音"
    }

    /**
     * 把显式时长吸附到标准时值档（1/2/4/8/12/16 格）。
     * dur=0 的“自动”音保持不变；整次操作可撤销。
     */
    fun quantizeDurations(): Int {
        val sm = sheet.slotMs
        val targets = HashMap<Note, Int>()
        for (n in sheet.notes) {
            if (n.durationMs <= 0) continue
            val slots = (n.durationMs.toDouble() / sm).roundToInt().coerceAtLeast(1)
            val ms = (nearestDurationSlots(slots) * sm).coerceIn(1, 8000)
            if (ms != n.durationMs) targets[n] = ms
        }
        if (targets.isEmpty()) {
            message = "时值已经是标准档"
            return 0
        }
        snapshot()
        targets.forEach { (note, ms) -> note.durationMs = ms }
        markDirty()
        message = "已量化 ${targets.size} 个音的时值"
        return targets.size
    }

    /** 15 键面板点一下：有就删，没有就按当前声部写上（同格连点 = 和弦） */
    fun toggleKey(key: Int) {
        snapshot()
        val t = cursor * sheet.slotMs
        val i = sheet.notes.indexOfFirst { it.time == t && it.key == key }
        if (i >= 0) sheet.notes.removeAt(i)
        else {
            val layer = if (tool == 0 || tool == 4) 1 else tool
            sheet.notes.add(Note(t, key, layer, newDurationMs(layer)))
        }
        markDirty()
        if (autoAdvance) seek(cursor + 1)
    }

    private fun newDurationMs(layer: Int): Int = when {
        noteLenSlots < 0 -> defaultDurationMs(layer, sheet.slotMs)
        noteLenSlots == 0 -> 0
        else -> (noteLenSlots * sheet.slotMs).coerceIn(sheet.slotMs, 8000)
    }

    // ---------------------------------------------------------- 撤销

    private fun snapshot() {
        undoStack.addLast(sheet.notes.map { it.copy() })
        if (undoStack.size > 80) undoStack.removeFirst()
        redoStack.clear()
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(sheet.notes.map { it.copy() })
        sheet.notes.clear(); sheet.notes.addAll(prev)
        sheet.sort(); markDirty()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(sheet.notes.map { it.copy() })
        sheet.notes.clear(); sheet.notes.addAll(next)
        sheet.sort(); markDirty()
    }

    // ---------------------------------------------------------- 画

    fun beginStroke() = snapshot()

    fun paint(slot: Int, key: Int, erase: Boolean) {
        val t = slot * sheet.slotMs
        val i = sheet.notes.indexOfFirst { it.time == t && it.key == key }
        if (erase) {
            if (i >= 0) sheet.notes.removeAt(i)
        } else {
            if (i >= 0) {
                if (sheet.notes[i].layer != tool) sheet.notes[i].layer = tool
            } else {
                sheet.notes.add(Note(t, key, tool, newDurationMs(tool)))
            }
        }
        markDirty()
    }

    /** 选择工具：点已有音符，供下方长度 +/- 使用 */
    fun select(slot: Int, key: Int) {
        val note = sheet.notes.firstOrNull { it.time == slot * sheet.slotMs && it.key == key }
        if (note == null) {
            selectedTime = null
            selectedKey = null
            message = "这一格没有音符"
            return
        }
        selectedTime = note.time
        selectedKey = note.key
        message = "已选中 ${com.skyfire.piano.editor.core.noteName(key)} · " +
            "长度 ${note.durationMs.coerceAtLeast(sheet.slotMs)}ms"
    }

    fun selectedNote(): Note? {
        val t = selectedTime ?: return null
        val k = selectedKey ?: return null
        return sheet.notes.firstOrNull { it.time == t && it.key == k }
    }

    /** 选中音符长度 ± 一格；- 到 0 表示改回自动 */
    fun adjustSelectedDuration(deltaSlots: Int) {
        val note = selectedNote() ?: return
        snapshot()
        val current = note.durationMs.coerceAtLeast(sheet.slotMs)
        val next = (current + deltaSlots * sheet.slotMs).coerceIn(0, 8000)
        note.durationMs = if (next < sheet.slotMs) 0 else next
        markDirty()
        message = "长度 ${if (note.durationMs == 0) "自动" else "${note.durationMs}ms"}"
    }

    /**
     * 保存前把同键长音夹到「下一次同键 - 20ms」。
     * 这层是给作者看的提示；播放时 [Timeline.pressDurations] 还会再夹一次。
     */
    fun sanitizeDurations(): Int {
        val sm = sheet.slotMs
        var changed = 0
        val nextSame = HashMap<Int, Int>()
        for (n in sheet.notes.sortedByDescending { it.time }) {
            val next = nextSame[n.key]
            if (next != null) {
                val cap = (next - n.time - 20).coerceAtLeast(40)
                if (n.durationMs > cap) {
                    n.durationMs = cap
                    changed++
                }
            }
            nextSame[n.key] = n.time
        }
        if (changed > 0) {
            markDirty()
            message = "同键防吞音：已自动封顶 $changed 个音"
        }
        return changed
    }

    fun previewKey(key: Int) {
        runCatching { sampler.preview(sheet.instrument, key, sheet.pitch) }
            .onFailure { message = "试听失败：${it.message}" }
    }

    // ---------------------------------------------------------- 格操作

    fun insertSlot(atSlot: Int) {
        snapshot()
        val sm = sheet.slotMs
        val shifted = sheet.notes.map { n ->
            if (n.time >= atSlot * sm) n.copy(time = n.time + sm) else n
        }
        sheet.notes.clear(); sheet.notes.addAll(shifted)
        markDirty()
    }

    fun deleteSlot(atSlot: Int) {
        snapshot()
        val sm = sheet.slotMs
        val kept = sheet.notes.filterNot { it.time in atSlot * sm until (atSlot + 1) * sm }
        val shifted = kept.map { n ->
            if (n.time >= (atSlot + 1) * sm) n.copy(time = n.time - sm) else n
        }
        sheet.notes.clear(); sheet.notes.addAll(shifted)
        markDirty()
    }

    fun clearAll() {
        snapshot(); sheet.notes.clear(); markDirty()
    }

    /** 主旋律 ↔ 和声互换；伴奏不动。 */
    fun swapLayers() {
        snapshot()
        val swapped = sheet.notes.map {
            val layer = when (it.layer) {
                1 -> 2
                2 -> 1
                else -> it.layer
            }
            it.copy(layer = layer)
        }
        sheet.notes.clear(); sheet.notes.addAll(swapped)
        markDirty()
    }

    fun mergeLayers() {
        snapshot()
        val seen = HashSet<Long>()
        val kept = sheet.notes.filter { n ->
            n.layer = 1
            seen.add(n.time.toLong() shl 8 or n.key.toLong())
        }
        sheet.notes.clear(); sheet.notes.addAll(kept)
        markDirty()
    }

    // ---------------------------------------------------------- 参数

    fun changeBpm(delta: Int) {
        snapshot()
        val old = sheet.slotMs
        val slots = sheet.notes.map { (it.time.toDouble() / old).roundToInt() }
        sheet.bpm = max(20, sheet.bpm + delta)
        val sm = sheet.slotMs
        sheet.notes.forEachIndexed { i, n ->
            n.time = slots[i] * sm
            if (n.durationMs > 0) n.durationMs = (n.durationMs.toDouble() * sm / old).roundToInt().coerceIn(1, 8000)
        }
        markDirty()
    }

    /** 拖速度条：直接设 BPM，音符时间按比例换算（和 changeBpm 一套算法） */
    fun setBpm(v: Int) {
        val target = v.coerceIn(40, 400)
        if (target == sheet.bpm) return
        snapshot()
        val old = sheet.slotMs
        val slots = sheet.notes.map { (it.time.toDouble() / old).roundToInt() }
        sheet.bpm = target
        val sm = sheet.slotMs
        sheet.notes.forEachIndexed { i, n ->
            n.time = slots[i] * sm
            if (n.durationMs > 0) n.durationMs = (n.durationMs.toDouble() * sm / old).roundToInt().coerceIn(1, 8000)
        }
        markDirty()
    }

    /** 调性：直接选 0..11 个半音（整首移调，播放和试听都跟着走） */
    fun setPitch(k: Int) {
        sheet.pitch = ((k % 12) + 12) % 12
        markDirty()
    }

    fun changePitch(delta: Int) {
        sheet.pitch = (sheet.pitch + delta).coerceIn(-24, 24)
        markDirty()
    }

    fun setBits(v: Int) {
        sheet.bits = v.coerceIn(1, 64)
        markDirty()
    }

    fun cycleInstrument() {
        val i = instruments.indexOf(sheet.instrument)
        sheet.instrument = instruments[(i + 1).mod(instruments.size)]
        sampler.setInstrument(sheet.instrument)
        message = "音色: ${sheet.instrument}"
        markDirty()
    }

    fun rename(name: String) {
        sheet.name = name
        markDirty()
    }

    // ---------------------------------------------------------- 播放

    /** 上次点播放的时刻：界面别把起播前那几十毫秒当成「已经放完」 */
    var lastPlayAt: Long = 0L
        private set

    /** 当前页第一格对应的时间：从这一页开播用 */
    fun pageStartMs(): Int = page * slotsPerPage * sheet.slotMs

    fun play(fromMs: Int = pageStartMs()) {
        if (sheet.notes.isEmpty()) { message = "谱面是空的"; return }
        val snapshot = sheet
        val start = fromMs.coerceIn(0, max(0, sheet.notes.maxOfOrNull { it.time } ?: 0))
        playing = true
        lastPlayAt = android.os.SystemClock.elapsedRealtime()
        position = start
        message = "播放中 · ${com.skyfire.piano.data.InstrumentStore.display(sheet.instrument)}" +
            " · 第${page + 1}页起 ${start}ms"
        // 解码 15 个采样要几十毫秒，别卡 UI 线程
        Thread {
            runCatching {
                sampler.setInstrument(snapshot.instrument)
                sampler.play(snapshot, snapshot.instrument, start)
            }.onFailure {
                playing = false
                message = "播放失败：${it.message}"
            }
        }.start()
    }

    fun stop() {
        sampler.stop()
        playing = false
        position = 0
    }

    fun totalSlots(): Int = max(1, sheet.slotCount())
    fun pageCount(): Int = max(1, (totalSlots() + slotsPerPage - 1) / slotsPerPage)

    fun followPlayhead() {
        if (!playing) return
        val slot = position / sheet.slotMs
        val p = slot / slotsPerPage
        if (p != page && p in 0 until pageCount()) page = p
    }
}
