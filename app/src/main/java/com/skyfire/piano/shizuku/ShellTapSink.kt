package com.skyfire.piano.shizuku

import android.content.Context
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.platform.TapSink
import com.skyfire.piano.core.sheet.GestureWindow
import com.skyfire.piano.core.plan.AbsPlan
import com.skyfire.piano.core.plan.KeyPlan
import kotlin.math.roundToInt
import kotlin.math.max
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shizuku / root 直注后端：不碰无障碍服务。
 *
 * 起一个 `app_process` 守护进程（见 [com.skyfire.piano.inject.InjectDaemon]），
 * 它用 InputManager.injectInputEvent 直接往输入子系统丢 MotionEvent，
 * 多指、按压时长、毫秒级时间点都是我们自己排的。
 *
 * 守护进程起不来（老系统、隐藏 API 被拦、su 弹窗没人点）就退回
 * 常驻 `sh` + `input tap`：单击能弹，但和弦只能一个个来，精度差一截。
 */
class ShellTapSink(
    private val ctx: Context,
    private val backend: String = "auto",
    private val keyboard: Boolean = false,
    private val keyboardBackend: String = "uinput",
    private val keyboardProfile: com.skyfire.piano.core.keys.KeyboardProfile =
        com.skyfire.piano.core.keys.KeyboardProfiles.builtin,
    private val gamepad: Boolean = false,
    private val gamepadProfile: com.skyfire.piano.core.keys.GamepadProfile =
        com.skyfire.piano.core.keys.GamepadProfiles.default,
    private val gamepadSkipBack: Boolean = true,
    private val gamepadMapping: List<com.skyfire.piano.core.keys.GamepadInput> =
        com.skyfire.piano.core.keys.GamepadMap.notes15,
) : TapSink {

    override var label: String = "ADB"
        private set

    override val keyboardCapable: Boolean get() = keyboard || gamepad

    override val supportsAbsolute: Boolean get() = ready && daemonMode && absReady

    override fun pressR3(): Boolean {
        Logx.log("手柄", "R3 请求 gamepad=$gamepad daemon=$daemonMode ready=$ready")
        if (!gamepad || !daemonMode || !ready) return false
        if (!write("R")) return false
        // Sky的布局编辑要按住 R3；守护进程按住 1.5s，这里等它完整释放。
        Thread.sleep(1700)
        return true
    }

    /** 给界面/日志看的说明：用的是守护进程还是 input 兜底 */
    @Volatile
    var detail: String = "未启动"
        private set

    @Volatile
    private var ready = false

    @Volatile
    private var daemonMode = false

    /** 守护进程支持绝对时间轴（READY 里带 abs=1） */
    @Volatile
    private var absReady = false

    /** 当前一次绝对时间轴播放的回执状态 */
    private var absIds = HashSet<Int>()
    private var absRemaining = 0
    private var absOnDone: ((Boolean) -> Unit)? = null
    private var absWatchdog: Runnable? = null

    /** pause/stop 在绝对时间轴写入前发生：io 里看到就不要再发 A */
    @Volatile
    private var absCancelled = false

    private var proc: ShellProcess? = null
    private var stdin: BufferedWriter? = null
    private var reader: Thread? = null

    private val appCtx = ctx.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val pending = ConcurrentHashMap<Int, (Boolean) -> Unit>()
    private val watchdogs = ConcurrentHashMap<Int, Runnable>()
    private val seq = AtomicInteger(1)
    private val absSeq = AtomicInteger(1)
    private val readyLine = LinkedBlockingQueue<String>()
    private val captureLine = LinkedBlockingQueue<String>()
    private val abortLine = LinkedBlockingQueue<String>()
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "skyfire-shelltap") }
    private val writeLock = Any()

    val isReady: Boolean get() = ready

    init {
        last = this
    }

    companion object {
        /** 绝对时间轴：留一点余量给守护进程排队 */
        private const val ABS_LEAD_MS = 90L
        private const val ABS_CHUNK = 96

        /** 最近一次建好的后端：截图这种「顺手借一下 root」的地方用它，避免重复起进程 */
        @Volatile
        var last: ShellTapSink? = null
            private set

        /** 单引号包一层；名字里出现单引号时按 POSIX 规则转义 */
        private fun shellQuote(value: String): String =
            "'" + value.replace("'", "'\\''") + "'"
    }

    /**
     * 启动（会阻塞，最长 [timeoutMs]），必须在后台线程调。
     * @return 是否拿到了可用的后端
     */
    fun start(timeoutMs: Long = 3500L): Boolean {
        if (ready) return true
        val apk = runCatching {
            appCtx.packageManager.getApplicationInfo(appCtx.packageName, 0).sourceDir
        }.getOrNull() ?: return false

        // 选后端：auto = 有 Shizuku 先用它；root 优先走 evdev（只有 root 能写触摸屏节点）
        Logx.log(
            "注入",
            "start backend=$backend shizuku=${ShellAccess.shizukuReady()} root=${ShellAccess.rootReady()}",
        )
        val wantRoot = when {
            // 手柄/键盘都优先按用户选择；Shizuku 的 shell 也能打开 /dev/uhid
            backend == "root" -> true
            backend == "shizuku" -> false
            else -> !ShellAccess.shizukuReady() && ShellAccess.rootReady()
        }
        if (gamepad && !ShellAccess.shizukuReady() && !ShellAccess.rootReady()) {
            detail = "手柄模式需要 Shizuku 或 root"
            return false
        }
        if (backend == "shizuku" && !ShellAccess.shizukuReady()) {
            detail = "Shizuku 未授权"
            return false
        }
        if (backend == "root" && !ShellAccess.rootReady()) {
            detail = "root 未授权"
            return false
        }
        // 用 WindowManager 的当前窗口尺寸，而不是 resources.displayMetrics：
        // 后者在部分机型上还是「自然方向」的 1440x2560，换算完坐标整体偏一大截
        val rot = runCatching {
            (appCtx.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager)
                .getDisplay(android.view.Display.DEFAULT_DISPLAY)?.rotation ?: 0
        }.getOrDefault(0)
        val bounds = runCatching {
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
            wm.currentWindowMetrics.bounds
        }.getOrNull()
        val dm = appCtx.resources.displayMetrics
        var w = bounds?.width() ?: dm.widthPixels
        var h = bounds?.height() ?: dm.heightPixels
        // 横屏时宽必须大于高：拿到「竖着」的尺寸就换过来
        if (rot % 2 == 1 && w < h) {
            val t = w; w = h; h = t
        }
        Logx.log("注入", "screen=${w}x${h} rot=$rot (bounds=${bounds?.width()}x${bounds?.height()}, dm=${dm.widthPixels}x${dm.heightPixels})")
        // 键盘/手柄模式下，别的输入法/小窗文本应用可能把 IME 留在前台。起虚拟设备前先把可见的 IME 收掉；
        // 拿不到 shell 就跳过，不影响正常路径。
        if (keyboard && !gamepad) {
            runCatching {
                ShellAccess.exec(
                    "dumpsys input_method 2>/dev/null | grep -q 'mInputShown=true' && input keyevent 4",
                    timeoutMs = 1500,
                )
            }
        }
        val mode = when {
            gamepad -> "gamepad"
            keyboard -> "keyboard"
            wantRoot -> "evdev"
            else -> "input"
        }
        val mapAndroid = keyboardProfile.bindings.joinToString(",") { it.androidCode.toString() }
        val mapLinux = keyboardProfile.bindings.joinToString(",") { it.linuxCode.toString() }
        val mapHid = keyboardProfile.bindings.joinToString(",") { it.hidUsage.toString() }
        val deviceName = shellQuote(
            if (gamepad) gamepadProfile.name
            else com.skyfire.piano.core.keys.KeyboardProfiles.normalizeDeviceName(keyboardProfile.deviceName)
        )
        val libsDir = runCatching {
            appCtx.packageManager.getApplicationInfo(appCtx.packageName, 0).nativeLibraryDir
        }.getOrNull().orEmpty()
        val logPath =
            if (wantRoot) "/data/local/tmp/skyfire_inject_root.log"
            else "/data/local/tmp/skyfire_inject_shizuku.log"
        val daemonCmd =
            "CLASSPATH='$apk' exec app_process /system/bin --nice-name=skyfire-inject " +
                "com.skyfire.piano.inject.InjectDaemon --mode=$mode --w=$w --h=$h --rot=$rot " +
                "--libs='$libsDir' --kbd=$keyboardBackend " +
                "--devname=$deviceName --vendor=${if (gamepad) gamepadProfile.vendorId else keyboardProfile.vendorId} " +
                "--product=${if (gamepad) gamepadProfile.productId else keyboardProfile.productId} " +
                "--devver=${if (gamepad) gamepadProfile.deviceVersion else keyboardProfile.deviceVersion} " +
                (if (gamepad) "--phys=${shellQuote(gamepadProfile.phys)} --descriptor=${gamepadProfile.descriptor} " +
                    "--skip-back=${if (gamepadSkipBack) 1 else 0} " +
                    "--pad-map=${shellQuote(com.skyfire.piano.core.keys.GamepadMap.encode(gamepadMapping))} " else "") +
                "--android=$mapAndroid --linux=$mapLinux --hid=$mapHid " +
                "2>>$logPath"
        val p = ShellAccess.startShell(daemonCmd, preferRoot = wantRoot)
        if (p == null) {
            detail = if (wantRoot) "root 起不来" else "没有可用的 shell 后端"
            return false
        }
        proc = p
        label = when {
            gamepad -> "手柄"
            keyboard -> "键盘"
            else -> p.backend
        }
        stdin = BufferedWriter(OutputStreamWriter(p.out, Charsets.UTF_8))
        startReader(p)

        val first = runCatching { readyLine.poll(timeoutMs, TimeUnit.MILLISECONDS) }.getOrNull()
        if (first != null && first.startsWith("READY") && first.contains("inj=1") &&
            (!gamepad || first.contains("gamepad=uhid"))
        ) {
            daemonMode = true
            ready = true
            absReady = first.contains("abs=1")
            detail = when {
                gamepad -> "${p.backend} · 虚拟手柄(UHID)"
                keyboard -> {
                    val kind = when {
                        first.contains("keyboard=uhid") -> "虚拟键盘(UHID)"
                        first.contains("keyboard=uinput") -> "虚拟键盘(uinput)"
                        else -> "键盘(InputManager)"
                    }
                    val fallback = if (first.contains("UHID 失败")) "（UHID 失败，已退回）" else ""
                    "${p.backend} · $kind$fallback"
                }
                else -> {
                    val modeText = if (first.contains("mode=evdev")) "evdev 直写" else "InputManager"
                    "${p.backend} · $modeText"
                }
            }
            Logx.log("注入", "daemon ready: $first")
            return true
        }

        Logx.log("注入", "daemon 不可用（$first），" + if (keyboard || gamepad) "键盘/手柄模式不再退回 input tap" else "退回 input tap")
        stopProc()
        if (keyboard || gamepad) {
            detail = (if (gamepad) "手柄模式起不来：" else "键盘模式起不来：") + (first ?: "超时")
            return false
        }
        return startInputShell()
    }

    /**
     * 借用常驻守护进程截图（它就是 root，省掉一次 su 往返）。
     * 自动标定走这条路，避免新起 su 卡在授权框上。
     */
    fun captureTo(path: String, timeoutMs: Long = 8000L): Boolean {
        if (!daemonMode || !ready) return false
        captureLine.clear()
        if (!write("C $path")) return false
        val line = runCatching { captureLine.poll(timeoutMs, TimeUnit.MILLISECONDS) }.getOrNull()
            ?: return false
        return line.startsWith("C ok")
    }

    /** 兜底：常驻 sh，用 /system/bin/input tap 一个个点 */
    private fun startInputShell(): Boolean {
        val p = ShellAccess.startShell("exec sh") ?: run {
            detail = "sh 起不来"
            return false
        }
        proc = p
        label = p.backend
        stdin = BufferedWriter(OutputStreamWriter(p.out, Charsets.UTF_8))
        daemonMode = false
        ready = true
        detail = "${p.backend} · input tap 兜底"
        Logx.log("注入", "input-tap fallback via ${p.backend}")
        return true
    }

    private fun startReader(p: ShellProcess) {
        val t = Thread({
            try {
                p.input.bufferedReader(Charsets.UTF_8).use { r ->
                    while (true) {
                        val line = r.readLine() ?: break
                        when {
                            line.startsWith("READY") -> readyLine.offer(line)
                            line.startsWith("C ") -> captureLine.offer(line)
                            line.startsWith("X ") -> abortLine.offer(line)
                            line.startsWith("D ") -> ack(line.drop(2).trim().substringBefore(' ').toIntOrNull())
                            line.startsWith("E ") -> {
                                val id = line.drop(2).trim().substringBefore(' ').toIntOrNull()
                                Logx.log("注入", "daemon error: $line")
                                ack(id)
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                Logx.log("注入", "reader 结束：${t.message}")
            } finally {
                // 进程没了：别让引擎卡在等 ack 上
                pending.keys.toList().forEach { ack(it) }
                if (daemonMode) {
                    ready = false
                    detail = "守护进程已退出"
                }
            }
        }, "skyfire-inject-reader")
        t.isDaemon = true
        t.start()
        reader = t
    }

    private fun ack(id: Int?) {
        if (id == null) return
        var absDone = false
        synchronized(this) {
            if (absIds.remove(id)) {
                absRemaining--
                if (absRemaining <= 0) absDone = true
            }
        }
        if (absDone) {
            completeAbs(true)
            return
        }
        watchdogs.remove(id)?.let { handler.removeCallbacks(it) }
        pending.remove(id)?.invoke(true)
    }

    override fun dispatch(
        window: GestureWindow,
        point: (Int) -> PointF?,
        pressFloorMs: Int,
        onDone: (accepted: Boolean) -> Unit,
    ): Boolean {
        if (!ready) return false
        if (keyboard || gamepad) return dispatchKeys(window, onDone)
        val strokes = window.strokes.mapNotNull { st ->
            val p = point(st.key) ?: return@mapNotNull null
            Stroke(p.x, p.y, st.offsetMs.toInt(), st.pressMs.toInt().coerceAtLeast(1))
        }
        if (strokes.isEmpty()) {
            onDone(true)
            return true
        }
        return if (daemonMode) dispatchDaemon(strokes, window, onDone) else dispatchInput(strokes, window, onDone)
    }

    /**
     * 绝对时间轴：一次把整首的 down/up 交给守护进程，手指可以跨批次保持。
     *
     * 旧协议是「一窗演完再发下一窗」，长音会挡住后面的键；这里每个 stroke 自带
     * `System.nanoTime()` 绝对时间，守护进程用优先队列统一排，暂停时 `X` 立即清空。
     */
    override fun dispatchAbsolute(
        events: List<com.skyfire.piano.core.sheet.PressEvent>,
        point: (Int) -> PointF?,
        pressFloorMs: Int,
        onDone: (accepted: Boolean) -> Unit,
    ): Boolean {
        if (!supportsAbsolute) return false
        if (events.isEmpty()) {
            onDone(true)
            return true
        }
        // 先把坐标和相对时间算好；绝对时间要等 io 线程处理完上一条 X 才能定。
        data class Tpl(val key: Int, val x: Float, val y: Float, val atMs: Long, val pressMs: Int)
        val firstMs = events.first().timeMs
        val templates = ArrayList<Tpl>(events.size + 8)
        for (e in events) {
            for (st in e.strokes) {
                val press = max(pressFloorMs, st.pressMs).coerceAtLeast(1)
                if (keyboard || gamepad) {
                    val limit = if (gamepad) 15 else keyboardProfile.bindings.size
                    if (st.key !in 0 until limit) continue
                    templates.add(Tpl(st.key, 0f, 0f, e.timeMs - firstMs, press))
                } else {
                    val p = point(st.key) ?: continue
                    templates.add(Tpl(st.key, p.x, p.y, e.timeMs - firstMs, press))
                }
            }
        }
        if (templates.isEmpty()) {
            onDone(true)
            return true
        }
        val baseId = absSeq.getAndIncrement() * 10_000
        absCancelled = false
        // 整个 X → 等待 → A 写入都放在单线程 io 里：pause/release 的 X 也走同一条队列，
        // 保证「旧 A 写完 → X → 新 A」的顺序，不会被后一个 dispatch 插到前面。
        io.execute {
            try {
                abortLine.clear()
                write("X")
                runCatching { abortLine.poll(200, TimeUnit.MILLISECONDS) }
                if (absCancelled) {
                    completeAbs(false)
                    return@execute
                }
                val nowUs = System.nanoTime() / 1000L
                val leadUs = ABS_LEAD_MS * 1000L
                val strokes = templates.map {
                    val at = nowUs + leadUs + it.atMs * 1000L
                    AbsPlan.Stroke(it.key, it.x, it.y, at, at + it.pressMs * 1000L)
                }
                val chunks = strokes.chunked(ABS_CHUNK)
                synchronized(this) {
                    clearAbsLocked(false)
                    absIds = HashSet(chunks.indices.mapTo(ArrayList()) { baseId + it })
                    absRemaining = chunks.size
                    absOnDone = onDone
                }
                val lastUs = strokes.maxOf { it.upUs }
                val watchdog = Runnable {
                    Logx.log("注入", "abs ack 超时 base=$baseId remaining=$absRemaining")
                    completeAbs(false)
                }
                absWatchdog = watchdog
                handler.postDelayed(watchdog, ((lastUs - nowUs) / 1000L + 5000L).coerceAtLeast(5000L))
                transformLine()?.let { write(it) }
                for ((i, chunk) in chunks.withIndex()) {
                    val line = if (keyboard || gamepad) {
                        AbsPlan.encodeKeys(baseId + i, chunk)
                    } else {
                        AbsPlan.encodeTouch(baseId + i, chunk)
                    }
                    if (!write(line)) {
                        completeAbs(false)
                        return@execute
                    }
                }
            } catch (t: Throwable) {
                Logx.log("注入", "abs 写入失败：${t.message}")
                completeAbs(false)
            }
        }
        return true
    }

    private fun completeAbs(ok: Boolean) {
        val cb: ((Boolean) -> Unit)?
        synchronized(this) {
            cb = absOnDone
            clearAbsLocked(true)
        }
        cb?.invoke(ok)
    }

    private fun clearAbsLocked(cancelWatchdog: Boolean) {
        if (cancelWatchdog) {
            absWatchdog?.let { handler.removeCallbacks(it) }
        }
        absWatchdog = null
        absIds = HashSet()
        absRemaining = 0
        absOnDone = null
    }

    /**
     * 键盘窗：坐标完全不参与，按谱面 key 查 15 键映射，发 `K id count code off press`。
     * 守护进程负责按时间轴按/抬，跑完回 `D id ok`。
     */
    private fun dispatchKeys(window: GestureWindow, onDone: (Boolean) -> Unit): Boolean {
        if (!daemonMode) {
            onDone(false)
            return false
        }
        val strokes = window.strokes.mapNotNull { st ->
            // 键盘协议传音高索引；守护进程按 --android/--linux/--hid 里的方案映射成实际键。
            // 手柄模式固定 15 键，守护进程按Sky默认手柄布局映射。
            val limit = if (gamepad) 15 else keyboardProfile.bindings.size
            if (st.key !in 0 until limit) return@mapNotNull null
            KeyPlan.Stroke(st.key, st.offsetMs.toInt(), st.pressMs.toInt().coerceAtLeast(1))
        }
        if (strokes.isEmpty()) {
            onDone(true)
            return true
        }
        val id = seq.getAndIncrement()
        pending[id] = onDone
        val wd = Runnable {
            watchdogs.remove(id)
            if (pending.remove(id) != null) {
                Logx.log("注入", "key ack 超时 id=$id")
                onDone(true)
            }
        }
        watchdogs[id] = wd
        handler.postDelayed(wd, window.spanMs + 1500L)
        val sb = StringBuilder("K ").append(id).append(' ').append(strokes.size)
        strokes.forEach { sb.append(' ').append(it.code).append(' ').append(it.off).append(' ').append(it.press) }
        return write(sb.toString())
    }

    private class Stroke(val x: Float, val y: Float, val off: Int, val press: Int)

    private fun dispatchDaemon(
        strokes: List<Stroke>,
        window: GestureWindow,
        onDone: (Boolean) -> Unit,
    ): Boolean {
        val id = seq.getAndIncrement()
        pending[id] = onDone
        val wd = Runnable {
            watchdogs.remove(id)
            if (pending.remove(id) != null) {
                Logx.log("注入", "ack 超时 id=$id")
                onDone(true)
            }
        }
        watchdogs[id] = wd
        handler.postDelayed(wd, window.spanMs + 1500L)
        // 守护进程是常驻的，启动时那套 w/h/rot 可能已经过期（比如在竖屏下被
        // 拉起来、之后由横屏的游戏调用），每次派发先对齐一次
        val sync = transformLine()
        val body = buildLine(id, strokes)
        return write(if (sync == null) body else sync + "\n" + body)
    }

    @Volatile private var lastW = -1
    @Volatile private var lastH = -1
    @Volatile private var lastRot = -1

    /** 当前显示方向/尺寸有变化才返回 S 行，没变返回 null */
    private fun transformLine(): String? {
        val dm = appCtx.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
            ?: return null
        val d = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return null
        val rot = d.rotation
        val p = android.graphics.Point()
        @Suppress("DEPRECATION")
        d.getRealSize(p)
        var w = p.x
        var h = p.y
        if (rot % 2 == 1 && w < h) {
            val tmp = w; w = h; h = tmp
        }
        if (w == lastW && h == lastH && rot == lastRot) return null
        lastW = w
        lastH = h
        lastRot = rot
        Logx.log("注入", "sync transform ${w}x${h} rot=$rot")
        return "S $w $h $rot"
    }

    /** W <id> <count> 然后每个 stroke 四段：x y off press */
    private fun buildLine(id: Int, strokes: List<Stroke>): String {
        val sb = StringBuilder("W ").append(id).append(' ').append(strokes.size)
        // 标定点是浮点像素；直接 toInt() 会把落点系统性地向左上截断近 1px。
        // roundToInt() 让触摸中心和标定中心对齐（对按键准确度是低风险收益）。
        strokes.forEach { sb.append(' ').append(it.x.roundToInt()).append(' ').append(it.y.roundToInt()).append(' ').append(it.off).append(' ').append(it.press) }
        return sb.toString()
    }

    private fun dispatchInput(
        strokes: List<Stroke>,
        window: GestureWindow,
        onDone: (Boolean) -> Unit,
    ): Boolean {
        io.execute {
            val t0 = SystemClock.uptimeMillis()
            var last = 0L
            strokes.sortedBy { it.off }.forEach { st ->
                val due = t0 + st.off
                val wait = due - SystemClock.uptimeMillis()
                if (wait > 0) runCatching { Thread.sleep(wait) }
                write("/system/bin/input tap ${st.x.toInt()} ${st.y.toInt()} >/dev/null 2>&1 &")
                last = st.off.toLong() + st.press
            }
            val left = t0 + last - SystemClock.uptimeMillis()
            if (left > 0) runCatching { Thread.sleep(left) }
            onDone(true)
        }
        return true
    }

    private fun write(line: String): Boolean = synchronized(writeLock) {
        val w = stdin ?: return false
        return try {
            w.write(line)
            w.newLine()
            w.flush()
            true
        } catch (t: Throwable) {
            Logx.log("注入", "写入失败：${t.message}")
            false
        }
    }

    override fun release() {
        // 先叫停守护进程：绝对时间轴里可能还有几十秒的 down/up 排着，
        // 只清 ack 不够，手指会继续按到下一首。走单线程 io，和 A 写入保持顺序。
        absCancelled = true
        if (daemonMode) runCatching { io.execute { write("X") } }
        completeAbs(false)
        // 停播时清掉等 ack 的窗口，别让引擎等一个不会来的回执
        pending.keys.toList().forEach { id ->
            watchdogs.remove(id)?.let { handler.removeCallbacks(it) }
            pending.remove(id)
        }
    }

    /** 彻底关掉（切回无障碍 / 关服务时调） */
    fun shutdown() {
        release()
        runCatching { write("Q") }
        io.shutdownNow()
        stopProc()
        ready = false
        daemonMode = false
        absReady = false
        detail = "已停止"
    }

    private fun stopProc() {
        runCatching { stdin?.close() }
        stdin = null
        proc?.destroy()
        proc = null
        reader?.interrupt()
        reader = null
    }
}
