package com.skyfire.piano.service.play

import android.content.Context
import android.graphics.PointF
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.platform.TapSink
import com.skyfire.piano.core.PianoController
import com.skyfire.piano.core.Playback
import com.skyfire.piano.core.PlayState
import com.skyfire.piano.core.keys.KeyLayout
import com.skyfire.piano.core.sheet.GestureWindow
import com.skyfire.piano.core.sheet.Sheet
import com.skyfire.piano.core.sheet.SustainMode
import com.skyfire.piano.core.sheet.Timeline
import com.skyfire.piano.data.Prefs
import kotlin.math.max
import kotlin.math.roundToInt

/** shell/root 绝对时间轴：留一点余量给守护进程把整首排进优先队列。 */
private const val ABS_LEAD_MS = 90L

/**
 * 演奏引擎：把 [Timeline] 编译出的手势窗口按绝对时间派发出去。
 *
 * 原来这套逻辑长在 [com.skyfire.piano.service.PianoService] 里（无障碍服务），
 * 现在抽出来，换成 [TapSink] 就行 —— 无障碍走 dispatchGesture，
 * 连了 Shizuku / root 就走 shell 注入，一条时间轴两种后端。
 */
class PlaybackEngine(
    private val ctx: Context,
    private val sink: TapSink,
    private val prefs: Prefs,
) : PianoController {

    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private var ticker: Handler? = null

    private var sheet: Sheet? = null
    private var layout: KeyLayout? = null

    /** 键盘/手柄模式：不注入触摸，按音高索引发按键；不需要标定 */
    private val keyboard: Boolean get() = prefs.keyboardMode || prefs.gamepadMode

    /** 手柄模式：固定 15 键，忽略键盘方案 */
    private val gamepad: Boolean get() = prefs.gamepadMode

    /** 未缩放的原始布局，旋转屏幕后用它按新分辨率重新算坐标 */
    private var baseLayout: KeyLayout? = null
    private var windows: List<GestureWindow> = emptyList()
    private var windowIndex = 0

    private var speed = 1f
    private var mode = SustainMode.OFF
    private var totalMs = 0L
    private var baseMs = 0L
    /**
     * 进度条的时间原点：`progressBase` 是 [anchorUptime] 那一刻对应的谱面位置。
     *
     * 以前进度直接从 `baseMs` 推算，而注入实际从「第一个事件」开始；中间有大段空谱
     * 或 seek 到空白处时，进度会先跳到第一个事件、再往回走（或直接顶到末尾）。
     */
    private var progressBase = 0L
    private var anchorUptime = 0L

    private var session = false
    private var paused = false
    private var generation = 0

    /** 连续被后端拒绝的窗口数：注入通道断了就别无限重试（以前会一直重发 + 写日志） */
    private var rejected = 0

    fun start() {
        if (handler != null) return
        val t = HandlerThread("skyfire-play").also { it.start() }
        // 这个线程只干「到点发按键」：默认 nice=0，游戏把 CPU 吃满时 postDelayed 会晚几毫秒。
        // URGENT_DISPLAY(-8) 和 Choreographer 同级，低于音频线程(-16)，不会抢音频的带宽。
        runCatching {
            android.os.Process.setThreadPriority(
                t.threadId,
                android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY,
            )
        }
        worker = t
        handler = Handler(t.looper)
        ticker = Handler(ctx.mainLooper)
        refreshDisplayCache()
        runCatching {
            val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
            displayManager = dm
            dm?.registerDisplayListener(displayListener, null)
        }
        Playback.update { it.copy(serviceReady = true, speed = prefs.speed, sustain = prefs.sustain) }
        Logx.log("演奏", "engine started (${sink.label})")
    }

    /** 退出时调用：停掉播放、收掉线程与后端 */
    fun shutdown() {
        runCatching { stopPlayback(publish = false) }
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }
        displayManager = null
        runCatching { sink.release() }
        worker?.quitSafely()
        worker = null
        handler = null
        ticker = null
        Playback.update { PlayState(serviceReady = false) }
    }

    // ---------------- 外部指令 ----------------

    /** 按设置过滤声部；外部谱面的 role 由 SheetParser 推断。 */
    private fun voiceFiltered(s: Sheet): Sheet = when (prefs.voiceMode) {
        "melody" -> s.copy(notes = s.notes.filter { it.role == com.skyfire.piano.core.sheet.VoiceRole.MELODY })
        "melody_harmony" -> s.copy(notes = s.notes.filter { it.role != com.skyfire.piano.core.sheet.VoiceRole.ACCOMPANIMENT })
        else -> s
    }

    override fun play(sheet: Sheet, layout: KeyLayout, fromMs: Long) {
        val m = com.skyfire.piano.platform.DisplaySize.of(ctx)
        val scaled = layout.scaledTo(m.x, m.y)
        if (keyboard) {
            if (!sink.keyboardCapable) {
                Playback.update { it.copy(message = "键盘/手柄模式需要 Shizuku 或 root 注入") }
                return
            }
            if (gamepad) {
                if (!com.skyfire.piano.core.keys.GamepadMap.supportsKeyCount(sheet.keyCount)) {
                    Playback.update {
                        it.copy(message = "手柄模式只支持 15 键谱面，这首是 ${sheet.keyCount} 键")
                    }
                    return
                }
            } else {
                val profile = prefs.activeKeyboardProfile()
                if (!profile.complete) {
                    Playback.update { it.copy(message = "键盘方案「${profile.name}」还有键没设置") }
                    return
                }
                if (sheet.keyCount != profile.keyCount) {
                    Playback.update {
                        it.copy(
                            message = "当前键盘方案是 ${profile.keyCount} 键，和谱面的 ${sheet.keyCount} 键不一致",
                        )
                    }
                    return
                }
            }
        } else if (!scaled.complete) {
            Playback.update { it.copy(message = "键位还没标定完整（${scaled.points.size}/${scaled.keyCount}）") }
            return
        }
        val playSheet = voiceFiltered(sheet)
        if (playSheet.notes.isEmpty()) {
            Playback.update { it.copy(message = "当前声部筛选后没有可弹的音符") }
            return
        }
        this.sheet = playSheet
        this.baseLayout = layout
        this.layout = scaled
        Playback.markActive(this)
        this.speed = prefs.speed
        this.mode = prefs.sustain
        this.totalMs = Timeline.totalMs(playSheet, speed, mode, pressFloorMs())
        session = true
        paused = false
        Playback.update {
            it.copy(
                title = sheet.title,
                sheetPath = sheet.path,
                totalMs = totalMs,
                speed = speed,
                sustain = mode,
                favorite = prefs.favorites.contains(sheet.path),
                message = null,
            )
        }
        Logx.log("演奏", "play ${sheet.title} notes=${sheet.noteCount} from=$fromMs speed=$speed mode=$mode via=${sink.label}")
        restart(fromMs)
    }

    override fun prepare(sheet: Sheet, layout: KeyLayout) {
        val m = com.skyfire.piano.platform.DisplaySize.of(ctx)
        val scaled = layout.scaledTo(m.x, m.y)
        if (keyboard) {
            if (!sink.keyboardCapable) {
                Playback.update { it.copy(message = "键盘/手柄模式需要 Shizuku 或 root 注入") }
                return
            }
            if (gamepad) {
                if (!com.skyfire.piano.core.keys.GamepadMap.supportsKeyCount(sheet.keyCount)) {
                    Playback.update {
                        it.copy(message = "手柄模式只支持 15 键谱面，这首是 ${sheet.keyCount} 键")
                    }
                    return
                }
            } else {
                val profile = prefs.activeKeyboardProfile()
                if (!profile.complete) {
                    Playback.update { it.copy(message = "键盘方案「${profile.name}」还有键没设置") }
                    return
                }
                if (sheet.keyCount != profile.keyCount) {
                    Playback.update {
                        it.copy(
                            message = "当前键盘方案是 ${profile.keyCount} 键，和谱面的 ${sheet.keyCount} 键不一致",
                        )
                    }
                    return
                }
            }
        } else if (!scaled.complete) {
            Playback.update { it.copy(message = "键位还没标定完整（${scaled.points.size}/${scaled.keyCount}）") }
            return
        }
        stopPlayback(publish = false)
        val playSheet = voiceFiltered(sheet)
        if (playSheet.notes.isEmpty()) {
            Playback.update { it.copy(message = "当前声部筛选后没有可弹的音符") }
            return
        }
        this.sheet = playSheet
        this.baseLayout = layout
        this.layout = scaled
        Playback.markActive(this)
        this.speed = prefs.speed
        this.mode = prefs.sustain
        this.totalMs = Timeline.totalMs(playSheet, speed, mode, pressFloorMs())
        baseMs = 0L
        Playback.update {
            it.copy(
                title = sheet.title,
                sheetPath = sheet.path,
                totalMs = totalMs,
                speed = speed,
                sustain = mode,
                favorite = prefs.favorites.contains(sheet.path),
                playing = false,
                paused = false,
                progressMs = 0,
                message = null,
            )
        }
        Logx.log("演奏", "prepare ${sheet.title} notes=${sheet.noteCount}（等用户点播放）")
    }

    override fun pause() {
        if (!session || paused) return
        val now = progressNow()
        paused = true
        generation++
        handler?.removeCallbacksAndMessages(null)
        sink.release()
        baseMs = now
        publish(playing = false)
        Logx.log("演奏", "pause @$now")
    }

    override fun resume() {
        // 按过停止（session 已结束）再点播放：把当前这首从头来一遍，
        // 否则面板上的播放键看起来「点了没反应」。
        if (!session) {
            val s = sheet ?: return
            val l = layout ?: return
            Logx.log("演奏", "resume after stop -> replay from $baseMs")
            play(s, l, baseMs)
            return
        }
        if (!paused) return
        paused = false
        restart(baseMs)
        Logx.log("演奏", "resume @$baseMs")
    }

    override fun stop() {
        stopPlayback(publish = true)
    }

    override fun seek(ms: Long) {
        val target = ms.coerceIn(0L, totalMs)
        baseMs = target
        when {
            // 正在播：直接跳到新位置继续
            session && !paused -> restart(target)
            // 暂停中：只挪进度，不上报 playing
            session -> Playback.update { it.copy(playing = false, paused = true, progressMs = target) }
            // 按过停止（没有会话）：进度条照样能拖，按播放时从这里开始
            else -> Playback.update { it.copy(playing = false, paused = false, progressMs = target) }
        }
    }

    override fun setSpeed(speed: Float) {
        val v = speed.coerceIn(0.1f, 3f)
        if (v == this.speed) return
        val at = progressNow()
        this.speed = v
        prefs.speed = v
        sheet?.let { totalMs = Timeline.totalMs(it, v, mode, pressFloorMs()) }
        Playback.update { it.copy(speed = v, totalMs = totalMs) }
        if (session && !paused) restart(at)
    }

    override fun setSustain(mode: SustainMode) {
        if (mode == this.mode) return
        val at = progressNow()
        this.mode = mode
        prefs.sustain = mode
        Playback.update { it.copy(sustain = mode) }
        if (session && !paused) restart(at)
    }

    override fun isPlaying(): Boolean = session && !paused

    /**
     * 横竖屏切换：键位坐标原本是按当时的分辨率缩放的，屏幕一换就不准了。
     * 用原始布局按新尺寸重新算一遍，正在放的话从当前位置续播。
     */
    /** 派发前确认键位仍对应当前显示尺寸；根注入没有 Service 回调时靠这里兜底。 */
    private fun refreshLayoutForDisplay(): KeyLayout? {
        val base = baseLayout ?: return layout
        val current = layout
        val m = displaySize()
        if (current != null && current.screenW == m.x && current.screenH == m.y) return current
        val scaled = base.scaledTo(m.x, m.y)
        if (!scaled.complete) return current
        layout = scaled
        Logx.log("演奏", "dispatch 重新缩放键位 -> ${m.x}x${m.y}（base=${base.screenW}x${base.screenH}）")
        return scaled
    }

    fun onDisplayChanged() {
        // 先刷缓存：即使还没装谱（baseLayout 为空），后续 dispatch 也要用新尺寸
        val m = refreshDisplayCache()
        val base = baseLayout ?: return
        val scaled = base.scaledTo(m.x, m.y)
        if (!scaled.complete) return
        layout = scaled
        val playing = session && !paused
        val at = progressNow()
        if (playing) restart(at)
        Logx.log(
            "演奏",
            "display ${m.x}x${m.y} 键位重新缩放" + if (playing) "，从 ${at}ms 续播" else "",
        )
    }

    // ---------------- 播放核心 ----------------

    private fun stopPlayback(publish: Boolean) {
        Playback.clearActive(this)
        session = false
        paused = false
        generation++
        handler?.removeCallbacksAndMessages(null)
        ticker?.removeCallbacksAndMessages(null)
        windows = emptyList()
        windowIndex = 0
        baseMs = 0
        progressBase = 0
        sink.release()
        if (publish) Playback.update { it.copy(playing = false, paused = false, progressMs = 0) }
    }

    private fun pressFloorMs(): Int {
        val configured = prefs.pressFloorMs
        if (keyboard) return max(configured, 30)
        if (configured > 0) return configured
        val hz = runCatching {
            (ctx.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager)
                .getDisplay(android.view.Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f
        }.getOrDefault(60f)
        return ((1000.0 / hz.coerceIn(30f, 240f)).roundToInt() + 1).coerceIn(8, 40)
    }

    private fun restart(fromMs: Long) {
        val s = sheet ?: return
        val l = layout ?: return
        val gen = ++generation
        baseMs = fromMs.coerceIn(0L, max(0L, totalMs))
        val floor = pressFloorMs()

        // 无障碍必须按窗口夹到下一个事件；shell/root 的绝对时间轴允许长音跨键。
        fun compile(allowOverlap: Boolean): List<com.skyfire.piano.core.sheet.PressEvent> {
            val fresh = Timeline.buildEvents(s, mode, speed, floor, allowOverlap = allowOverlap)
            val shaped = if (prefs.humanize) {
                // 拟人化会加时间抖动/尾音，可能把 press 拉过下一事件；再夹一次，
                // 防止同一个键的上一次按下盖住下一次按下（听感上就是吞音）。
                val human = Timeline.humanize(
                    fresh,
                    timeMs = prefs.humanTimeMs,
                    pressMs = prefs.humanPressMs,
                    chordSpreadMs = prefs.humanChordSpreadMs,
                    breathMs = prefs.humanBreathMs,
                    tailMs = prefs.humanTailMs,
                )
                if (allowOverlap) Timeline.clampToNextSameKey(human) else Timeline.clampToNext(human)
            } else {
                fresh
            }
            return shaped.filter { it.timeMs >= baseMs }
        }

        var events = compile(sink.supportsAbsolute && prefs.absoluteTimeline)
        if (events.isEmpty()) {
            finish()
            return
        }

        // 真实末尾 = 最后事件 + 它的按住时长。拟人尾音/延音会把这部分推到 totalMs 之外，
        // 只靠 Timeline.totalMs 的估算仍可能让进度条提前到顶（用户报的「进度条到最后、还在弹」）。
        val endMs = events.maxOf { e -> e.timeMs + (e.strokes.maxOfOrNull { it.pressMs } ?: 0) }
        if (endMs > totalMs) {
            totalMs = endMs
            Playback.update { it.copy(totalMs = totalMs) }
        }

        val useAbs = sink.supportsAbsolute && prefs.absoluteTimeline
        if (useAbs) {
            val firstAt = events.first().timeMs
            // 守护进程拿到的是 nanoTime 绝对时间，这里留 90ms 让它把整首排进队列。
            // anchor 直接对应「谱面 firstAt 那一刻」；进度也从 progressBase=firstAt 走，
            // 不再减 (firstAt-baseMs)，否则 seek 到空白段会让进度先跳到下一个音。
            anchorUptime = SystemClock.uptimeMillis() + ABS_LEAD_MS
            progressBase = firstAt
            session = true
            paused = false
            publish(playing = true)
            startTicker(gen)
            val point = pointProvider(l)
            val accepted = runCatching {
                sink.dispatchAbsolute(events, point, floor) { ok ->
                    ticker?.post {
                        if (gen != generation) return@post
                        if (!ok) Playback.update { it.copy(message = "注入通道没有响应，已停止演奏") }
                        finish()
                    }
                }
            }.getOrDefault(false)
            if (accepted) {
                Logx.log(
                    "演奏",
                    "absolute from=$baseMs events=${events.size} via=${sink.label}",
                )
                return
            }
            Logx.log("演奏", "absolute 不接受，回退窗口派发")
            events = compile(false)
            if (events.isEmpty()) {
                finish()
                return
            }
        }

        windows = Timeline.pack(
            events,
            maxStrokes = if (keyboard) Timeline.MAX_KEYBOARD_STROKES else Timeline.MAX_STROKES,
        )
        windowIndex = 0
        val driftLog = if (keyboard) 0f else (l.humanizeRadius * prefs.humanDrift * 10).toInt() / 10f
        Logx.log(
            "演奏",
            "restart from=$baseMs events=${events.size} windows=${windows.size} floor=${floor}ms " +
                "human=${prefs.humanize} drift=${driftLog}px keyboard=$keyboard gamepad=$gamepad " +
                "spacing=${l.spacing.toInt()}px time=±${prefs.humanTimeMs} press=±${prefs.humanPressMs} " +
                "chord=±${prefs.humanChordSpreadMs} breath=±${prefs.humanBreathMs} tail=${prefs.humanTailMs}",
        )
        if (windows.isEmpty()) {
            finish()
            return
        }
        session = true
        paused = false
        // 锚点对齐「第一个窗口应该开始的时间」：anchor 就是该窗口的 wall time，
        // dispatch 用 (w.startMs - firstStart) 相对它推算 —— 两边同一个基准。
        val firstStart = windows.first().startMs
        // R3 是光遇的布局方案切换，不能自动发；手动切换在悬浮面板的「布局 R3」按钮。
        anchorUptime = SystemClock.uptimeMillis()
        progressBase = firstStart
        publish(playing = true)
        startTicker(gen)
        handler?.removeCallbacksAndMessages(null)
        dispatch(0, gen)
    }

    /** 绝对时间轴用的坐标提供器：漂移/抖动和窗口派发保持同一套规则。 */
    private fun pointProvider(l: KeyLayout): (Int) -> PointF? {
        val screen = displaySize()
        val maxX = (screen.x - 1).toFloat()
        val maxY = (screen.y - 1).toFloat()
        val human = prefs.humanize
        val jitter = if (human && !keyboard) java.util.Random() else null
        val drift = if (human && !keyboard) l.humanizeRadius * prefs.humanDrift else 0f
        return { key ->
            l.pointOf(key)?.let { p ->
                val dx = jitter?.nextFloat()?.let { (it * 2f - 1f) * drift } ?: 0f
                val dy = jitter?.nextFloat()?.let { (it * 2f - 1f) * drift } ?: 0f
                PointF((p.x + dx).coerceIn(0f, maxX), (p.y + dy).coerceIn(0f, maxY))
            }
        }
    }

    private fun dispatch(index: Int, gen: Int) {
        if (gen != generation || !session || paused) return
        if (index >= windows.size) {
            finish()
            return
        }
        val h = handler ?: return
        val w = windows[index]
        // 窗口只能在前一个手势结束后发，但「该在什么时候开始」是固定的：
        // 到点再发，否则每换一个窗口就把后面的音往前挪一点，整首会越弹越快。
        val target = anchorUptime + (w.startMs - windows.first().startMs)
        val wait = target - SystemClock.uptimeMillis()
        if (wait > 1L) {
            h.postDelayed({ dispatch(index, gen) }, wait)
            return
        }
        // 根注入的后端不在 AccessibilityService 里，横屏/竖屏切换时不一定能收到
        // onConfigurationChanged。这里每次派发前对一下当前显示尺寸，必要时用
        // 原始布局重新缩放；15 键这种覆盖整屏的布局对宽高比最敏感。
        val l = refreshLayoutForDisplay() ?: return
        // 兜底：个别 ROM 不回调 DisplayListener，每 64 个窗口重新问一次系统
        if (index % 64 == 0) refreshDisplayCache()
        val screen = displaySize()
        val maxX = (screen.x - 1).toFloat()
        val maxY = (screen.y - 1).toFloat()
        val human = prefs.humanize
        val jitter = if (human) java.util.Random() else null
        // 漂移半径跟着键的大小走（键间距的 0.5%，夹 0.4~2px），不是拍脑袋的固定值
        // 漂移倍率来自设置：0=关，0.5=小，1=中，1.5=大；键盘模式没有坐标，漂移强制为 0
        val drift = if (human && !keyboard) l.humanizeRadius * prefs.humanDrift else 0f
        val point: (Int) -> PointF? = { key ->
            l.pointOf(key)?.let { p ->
                val dx = jitter?.nextFloat()?.let { (it * 2f - 1f) * drift } ?: 0f
                val dy = jitter?.nextFloat()?.let { (it * 2f - 1f) * drift } ?: 0f
                PointF((p.x + dx).coerceIn(0f, maxX), (p.y + dy).coerceIn(0f, maxY))
            }
        }
        var settled = false
        val done: (Boolean) -> Unit = { accepted ->
            if (!settled) {
                settled = true
                if (gen == generation) {
                    if (accepted) {
                        // 不再每个窗口都 publishProgress：窗口是 25–100Hz 的，
                        // 进度条 4Hz（下面 250ms 的 ticker）就够。以前每窗一次
                        // StateFlow 更新，会把整个面板/主界面按窗口频率重组。
                        h.post { dispatch(index + 1, gen) }
                    } else {
                        h.postDelayed({ dispatch(index, gen) }, 24L)
                    }
                }
            }
        }
        if (index % 20 == 0) {
            Logx.log(
                "演奏",
                "dispatch window=$index/${windows.size} strokes=${w.strokes.size} span=${w.spanMs} via=${sink.label}",
            )
        }
        val accepted = runCatching { sink.dispatch(w, point, pressFloorMs(), done) }.getOrDefault(false)
        if (!accepted) {
            // 后端这一窗压根发不出去（进程没起来/手势被拒）：稍后重试同一窗。
            // 但别无限重试：注入通道真的断了就停下来告诉用户，否则会一直弹、
            // 一直写日志（Logx 已在 500ms 内去重，这里再加一道硬上限）。
            settled = true
            rejected++
            if (rejected > 90) {
                Playback.update { it.copy(message = "注入通道没有响应，已停止演奏") }
                Logx.log("演奏", "dispatch 连续 ${rejected} 次被拒，停止")
                finish()
                return
            }
            Logx.log("演奏", "dispatch rejected window=$index via=${sink.label}")
            h.postDelayed({ dispatch(index, gen) }, 28L)
        } else {
            rejected = 0
        }
    }

    private fun startTicker(gen: Int) {
        val t = ticker ?: return
        t.post(object : Runnable {
            override fun run() {
                if (gen != generation || !session || paused) return
                publishProgress()
                t.postDelayed(this, 250L)
            }
        })
    }

    private fun progressNow(): Long {
        if (!session) return baseMs
        if (paused) return baseMs
        // 进度以 progressBase（第一个事件）+ 距 anchor 的经过时间为准，
        // 上限是真实末尾 totalMs（已在 restart 里按最后一个事件的按住时长校正）。
        val lo = baseMs.coerceAtMost(totalMs)
        return (progressBase + (SystemClock.uptimeMillis() - anchorUptime)).coerceIn(lo, totalMs)
    }

    private fun publishProgress() {
        val p = progressNow()
        Playback.update { it.copy(progressMs = p, totalMs = totalMs) }
        // 通话守卫：shell 注入可以在完全没有无障碍的情况下跑，这时没有窗口事件可听。
        // AudioManager.mode 不需要权限；通话/语音通话时立刻暂停并释放手指。
        val now = SystemClock.uptimeMillis()
        if (now - lastCallCheck > 1000L) {
            lastCallCheck = now
            val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            val mode = audio?.mode ?: android.media.AudioManager.MODE_NORMAL
            if (mode == android.media.AudioManager.MODE_IN_CALL ||
                mode == android.media.AudioManager.MODE_IN_COMMUNICATION
            ) {
                Playback.update { it.copy(message = "通话中，已暂停演奏") }
                pause()
            }
        }
    }

    private var lastCallCheck = 0L

    /**
     * 显示尺寸缓存：`DisplaySize.of()` 每次都要走 `DisplayManager.getDisplay` +
     * `getRealSize`（两次 binder IPC）。它原来在 dispatch 里每个窗口调一次，
     * 25–100 个窗口/秒就是每秒上百次 IPC，游戏满帧时纯属白烧。
     *
     * 尺寸只在旋转/分辨率变化时变，这里用 DisplayListener 更新缓存，
     * 派发时只读内存 —— 旋转仍然即时生效，因为 listener 会回调。
     * 用单个 Point 引用替换（而不是分开的两个 Int），避免跨线程读到一半新一半旧。
     */
    @Volatile private var cachedSize: android.graphics.Point? = null
    private var displayManager: android.hardware.display.DisplayManager? = null

    private val displayListener = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != android.view.Display.DEFAULT_DISPLAY) return
            refreshDisplayCache()
        }
    }

    private fun refreshDisplayCache(): android.graphics.Point {
        val p = com.skyfire.piano.platform.DisplaySize.of(ctx)
        cachedSize = p
        return p
    }

    private fun displaySize(): android.graphics.Point =
        cachedSize ?: refreshDisplayCache()

    private fun publish(playing: Boolean) {
        Playback.update {
            it.copy(
                playing = playing,
                paused = session && paused,
                progressMs = if (paused) baseMs else it.progressMs,
                totalMs = totalMs,
                title = sheet?.title ?: it.title,
            )
        }
    }

    private fun finish() {
        session = false
        paused = false
        generation++
        handler?.removeCallbacksAndMessages(null)
        ticker?.removeCallbacksAndMessages(null)
        windows = emptyList()
        Playback.update { it.copy(playing = false, paused = false, progressMs = totalMs) }
        Logx.log("演奏", "finish ${sheet?.title}")
    }
}
