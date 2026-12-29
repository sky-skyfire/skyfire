package com.skyfire.piano.inject

import android.os.SystemClock
import android.view.InputEvent
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.skyfire.piano.core.keys.GamepadInput
import com.skyfire.piano.core.keys.GamepadMap
import com.skyfire.piano.core.keys.PadKind
import com.skyfire.piano.core.keys.KeyboardMap
import com.skyfire.piano.core.plan.AbsPlan
import com.skyfire.piano.core.plan.KeyPlan
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 触控注入守护进程 —— 用 Shizuku / root 以特权身份跑起来，代替无障碍。
 *
 * 两条注入路线：
 *  - `--mode=input`：反射 InputManager(Global).injectInputEvent，Shizuku(shell) 与 root 都能用
 *  - `--mode=evdev`：root 专用，直接往触摸屏 /dev/input/eventX 写 MT-B 事件
 *
 * 协议（一行一条，stdin 进 stdout 出）：
 *   W <id> <count> <x> <y> <offMs> <pressMs> ...   播放一窗手势
 *   P                                             探活
 *   Q                                             退出
 *   → READY mode=input|evdev inj=0|1 ...          起好了
 *   → D <id> ok       这一窗放完了
 *   → E <id> <msg>    失败了（引擎会退回无障碍）
 */
object InjectDaemon {

    @JvmStatic
    fun main(args: Array<String>) {
        var mode = "input"
        var screenW = 0
        var screenH = 0
        var rotation = 0
        var libsDir = ""
        var keyboardBackend = "uinput"
        var deviceName = "Skyfire Keyboard"
        var vendorId = 0x1209
        var productId = 0x0001
        var deviceVersion = 1
        var gamepadPhys = "usb-0000:00:14.0-1/input0"
        var gamepadDescriptor = "generic"
        var gamepadSkipBack = true
        var gamepadMap: List<GamepadInput>? = null
        var androidCodes: IntArray? = null
        var linuxCodes: IntArray? = null
        var hidUsages: IntArray? = null
        var grabKeys = false
        for (a in args) {
            when {
                a.startsWith("--mode=") -> mode = a.removePrefix("--mode=")
                a.startsWith("--w=") -> screenW = a.removePrefix("--w=").toIntOrNull() ?: 0
                a.startsWith("--h=") -> screenH = a.removePrefix("--h=").toIntOrNull() ?: 0
                a.startsWith("--rot=") -> rotation = a.removePrefix("--rot=").toIntOrNull() ?: 0
                a.startsWith("--libs=") -> libsDir = a.removePrefix("--libs=")
                a.startsWith("--kbd=") -> keyboardBackend = a.removePrefix("--kbd=")
                a.startsWith("--devname=") -> deviceName = a.removePrefix("--devname=")
                a.startsWith("--vendor=") -> vendorId = a.removePrefix("--vendor=").toIntOrNull() ?: 0x1209
                a.startsWith("--product=") -> productId = a.removePrefix("--product=").toIntOrNull() ?: 0x0001
                a.startsWith("--devver=") -> deviceVersion = a.removePrefix("--devver=").toIntOrNull() ?: 1
                a.startsWith("--phys=") -> gamepadPhys = a.removePrefix("--phys=")
                a.startsWith("--descriptor=") -> gamepadDescriptor = a.removePrefix("--descriptor=")
                a.startsWith("--skip-back=") -> gamepadSkipBack = a.removePrefix("--skip-back=") != "0"
                a.startsWith("--pad-map=") -> gamepadMap = GamepadMap.decode(a.removePrefix("--pad-map="))
                a.startsWith("--android=") -> androidCodes = intsOf(a.removePrefix("--android="))
                a.startsWith("--linux=") -> linuxCodes = intsOf(a.removePrefix("--linux="))
                a.startsWith("--hid=") -> hidUsages = intsOf(a.removePrefix("--hid="))
                a.startsWith("--grab=") -> grabKeys = a.removePrefix("--grab=") == "1"
            }
        }

        // 守护进程的循环是「睡到时间点 -> 写一批按键」，默认 nice=0 时唤醒会被游戏线程挤晚。
        // 提到 URGENT_DISPLAY(-8)：只影响唤醒抖动，不改变协议和按键内容。
        runCatching {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY)
        }

        if (mode == "keys") {
            runKeysMode(libsDir, grabKeys)
            return
        }

        val device = openDevice(
            mode, screenW, screenH, rotation, libsDir, keyboardBackend,
            androidCodes, linuxCodes, hidUsages,
            deviceName, vendorId, productId, deviceVersion, gamepadPhys, gamepadDescriptor,
            gamepadSkipBack, gamepadMap,
        )
        val absolute = AbsScheduler(device)
        absolute.start()
        say(
            "READY mode=${device.name} inj=${if (device.usable) 1 else 0} abs=1 " +
                (device.keyboardKind?.let { "keyboard=$it " } ?: "") +
                (device.gamepadKind?.let { "gamepad=$it " } ?: "") + device.note,
        )

        val reader = System.`in`.bufferedReader()
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) continue
            try {
                when (line[0]) {
                    'S' -> applyTransform(device, line)
                    'C' -> capture(line)
                    'W' -> {
                        absolute.requestAbort()
                        playWindow(device, line)
                    }
                    'K' -> {
                        absolute.requestAbort()
                        playKeys(device, line)
                    }
                    'A', 'P' -> {
                        val parsed = AbsPlan.parse(line)
                        if (parsed == null) say("E 0 bad-abs") else absolute.add(parsed)
                    }
                    'X' -> absolute.requestAbort()
                    'R' -> device.pressR3()
                    'Q' -> break
                }
            } catch (t: Throwable) {
                say("E 0 ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        absolute.stop()
        runCatching { device.releaseAll() }
        (device as? KeyboardDevice)?.close()
        (device as? GamepadDevice)?.close()
    }

    private fun say(line: String) {
        synchronized(System.out) {
            System.out.println(line)
            System.out.flush()
        }
    }

    /**
     * 绝对时间轴调度器：所有 `A`/`P` 批次共用一个优先队列，手指可以跨批次保持。
     * 暂停/停止用 `X`：清空队列并立刻抬起当前所有手指。
     */
    private class AbsScheduler(private val device: TapDevice) {

        private data class QEv(
            val batch: Int,
            val up: Boolean,
            val touch: Boolean,
            val key: Int,
            val x: Float,
            val y: Float,
            val atUs: Long,
            val seq: Long,
        )

        private val lock = Object()
        private val queue = java.util.PriorityQueue<QEv>(
            compareBy<QEv> { it.atUs }.thenBy { if (it.up) 0 else 1 }.thenBy { it.seq },
        )
        private val remaining = HashMap<Int, Int>()
        private var seq = 0L

        @Volatile private var running = true
        @Volatile private var abortRequested = false

        private val thread = Thread({ loop() }, "skyfire-abs").apply { isDaemon = true }

        fun start() = thread.start()

        fun add(parsed: AbsPlan.Parsed) {
            synchronized(lock) {
                remaining[parsed.id] = parsed.strokes.size * 2
                for (ev in AbsPlan.events(parsed)) {
                    queue.add(
                        QEv(
                            batch = parsed.id,
                            up = ev.up,
                            touch = parsed.touch,
                            key = ev.stroke.key,
                            x = ev.stroke.x,
                            y = ev.stroke.y,
                            atUs = ev.timeUs,
                            seq = seq++,
                        ),
                    )
                }
                lock.notifyAll()
            }
        }

        fun requestAbort() {
            synchronized(lock) {
                queue.clear()
                remaining.clear()
                abortRequested = true
                lock.notifyAll()
            }
        }

        fun stop() {
            running = false
            requestAbort()
            runCatching { thread.interrupt() }
        }

        private fun loop() {
            while (running) {
                if (abortRequested) {
                    abortRequested = false
                    runCatching { device.releaseAll() }
                    say("X ok")
                    continue
                }
                val ev = synchronized(lock) { queue.peek() }
                if (ev == null) {
                    synchronized(lock) {
                        runCatching { lock.wait(50) }
                    }
                    continue
                }
                val now = System.nanoTime() / 1000L
                val waitUs = ev.atUs - now
                if (waitUs > 0) {
                    // 最后 2ms 自旋，其它时间小睡；比 Thread.sleep(1) 的 1–2ms 量化更准。
                    if (waitUs > 2_000) {
                        runCatching { Thread.sleep((waitUs - 1_000).coerceAtMost(4_000L) / 1_000L) }
                    } else {
                        Thread.yield()
                    }
                    continue
                }
                synchronized(lock) {
                    queue.poll()
                    val left = (remaining[ev.batch] ?: 0) - 1
                    if (left <= 0) remaining.remove(ev.batch) else remaining[ev.batch] = left
                }
                runCatching {
                    if (ev.up) {
                        if (ev.touch) device.release(ev.x, ev.y) else device.key(ev.key, false)
                    } else {
                        if (ev.touch) device.press(ev.x, ev.y) else device.key(ev.key, true)
                    }
                }.onFailure {
                    say("E ${ev.batch} ${it.javaClass.simpleName}: ${it.message}")
                }
                val done = synchronized(lock) { !remaining.containsKey(ev.batch) }
                if (done) say("D ${ev.batch} ok")
            }
        }
    }

    // ---------------- 音量键监听 ----------------

    /**
     * `--mode=keys`：只读/拦截音量键，和触摸注入的守护进程互不影响。
     * 输出协议：READY keys ok=0|1 grab=0|1 info=... / V up|down 0|1 / E keys ...
     */
    private fun runKeysMode(libsDir: String, grab: Boolean) {
        if (!NativeKeys.load(libsDir)) {
            println("E keys ${NativeKeys.lastError}")
            System.out.flush()
            return
        }
        val ok = NativeKeys.open(grab)
        println(
            "READY keys ok=${if (ok) 1 else 0} grab=${if (NativeKeys.isGrabbed()) 1 else 0} " +
                NativeKeys.info(),
        )
        System.out.flush()
        if (!ok) return

        val quit = AtomicBoolean(false)
        Thread({
            runCatching {
                System.`in`.bufferedReader().forEachLine { if (it.startsWith("Q")) quit.set(true) }
            }
            quit.set(true)
        }, "skyfire-keys-stdin").apply { isDaemon = true }.start()

        while (!quit.get()) {
            val ev = NativeKeys.poll(250)
            when {
                ev >= 0 -> {
                    println("V ${if (ev and 0x100 != 0) "up" else "down"} ${ev and 1}")
                    System.out.flush()
                }
                ev == -2 -> {
                    println("E keys device-lost")
                    System.out.flush()
                    break
                }
                ev == -3 -> {
                    println("E keys not-open")
                    System.out.flush()
                    break
                }
            }
        }
        NativeKeys.close()
    }

    // ---------------- 注入后端 ----------------

    /** C <path>：让守护进程自己跑 screencap。它已经是 root，不用再拉一个 su
     *  （新 su 可能弹授权框、也可能永远不返回，自动标定就会卡死在那儿） */
    private fun capture(line: String) {
        val path = line.substringAfter(' ').trim()
        if (path.isEmpty()) {
            System.out.println("C err no-path")
            System.out.flush()
            return
        }
        val ok = try {
            val p = Runtime.getRuntime().exec(
                arrayOf("/system/bin/sh", "-c", "screencap '$path' && chmod 644 '$path'"),
            )
            val done = p.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)
            if (!done) {
                runCatching { p.destroyForcibly() }
                false
            } else {
                p.exitValue() == 0
            }
        } catch (t: Throwable) {
            false
        }
        System.out.println(if (ok) "C ok" else "C err")
        System.out.flush()
    }

    /** S <w> <h> <rot>：屏幕方向变了就换换算参数（守护进程常驻，不能只认启动时那次） */
    private fun applyTransform(device: TapDevice, line: String) {
        val p = line.split(' ')
        if (p.size < 4) return
        val w = p[1].toIntOrNull() ?: return
        val h = p[2].toIntOrNull() ?: return
        val rot = p[3].toIntOrNull() ?: return
        (device as? EvdevDevice)?.ev?.applyTransform(w, h, rot)
        System.out.println("S ok ${w}x${h} rot=$rot")
        System.out.flush()
    }

    interface TapDevice {
        val name: String
        val usable: Boolean
        val note: String

        /** 键盘模式下是 uinput/input；触摸设备返回 null */
        val keyboardKind: String? get() = null

        /** 手柄模式下是 uhid；其他设备返回 null */
        val gamepadKind: String? get() = null

        fun press(x: Float, y: Float)
        fun release(x: Float, y: Float)
        fun releaseAll()

        /** 键盘事件（uinput 用 Linux code，InputManager 用 Android code） */
        fun key(code: Int, down: Boolean) {}
        fun pressR3() {}
    }

    private fun intsOf(csv: String): IntArray? {
        if (csv.isBlank()) return null
        val out = ArrayList<Int>()
        for (part in csv.split(',')) {
            val v = part.trim().toIntOrNull() ?: return null
            out.add(v)
        }
        return out.toIntArray()
    }

    private fun openDevice(
        mode: String,
        w: Int,
        h: Int,
        rot: Int,
        libsDir: String,
        keyboardBackend: String,
        androidCodes: IntArray?,
        linuxCodes: IntArray?,
        hidUsages: IntArray?,
        deviceName: String,
        vendorId: Int,
        productId: Int,
        deviceVersion: Int,
        gamepadPhys: String,
        gamepadDescriptor: String,
        gamepadSkipBack: Boolean,
        gamepadMap: List<GamepadInput>?,
    ): TapDevice {
        if (mode == "gamepad") {
            return GamepadDevice.open(
                libsDir, deviceName, vendorId, productId, deviceVersion, gamepadPhys,
                gamepadDescriptor, gamepadSkipBack, gamepadMap,
            )
        }
        if (mode == "keyboard") {
            return KeyboardDevice.open(
                libsDir, keyboardBackend, androidCodes, linuxCodes, hidUsages,
                deviceName, vendorId, productId, deviceVersion,
            )
        }
        if (mode == "evdev" || mode == "auto") {
            if (w > 0 && h > 0) {
                val ev = EvdevWriter.open(w, h, rot)
                if (ev != null) return EvdevDevice(ev)
            }
        }
        val inj = Injector()
        return MotionDevice(inj)
    }

    /**
     * 键盘设备：按当前键盘方案把「音高索引」映射成实际键。
     * 默认 uinput；可选 UHID；native 都失败才退回 InputManager。
     */
    private class KeyboardDevice(
        /** "uinput" / "uhid"；null 表示退回 InputManager */
        private val nativeKind: String?,
        private val injector: Injector?,
        private val androidCodes: IntArray,
        private val linuxCodes: IntArray,
        private val hidUsages: IntArray,
        private val fallbackNote: String? = null,
        private val deviceName: String = "Skyfire Keyboard",
        private val vendorId: Int = 0x1209,
        private val productId: Int = 0x0001,
        private val deviceVersion: Int = 1,
    ) : TapDevice {
        private val count = minOf(androidCodes.size, linuxCodes.size, hidUsages.size)
        override val name = "keyboard"
        override val usable get() = count > 0 && (nativeKind != null || injector?.available == true)
        override val keyboardKind: String
            get() = when {
                nativeKind != null -> nativeKind
                injector?.available == true -> "input"
                else -> "none"
            }
        override val note: String
            get() = when {
                nativeKind == "uhid" -> "虚拟键盘/UHID（$count 键 · $deviceName）" + (fallbackNote?.let { "（$it）" } ?: "")
                nativeKind == "uinput" -> "虚拟键盘/uinput（$count 键 · $deviceName）" + (fallbackNote?.let { "（$it）" } ?: "")
                injector?.available == true ->
                    "InputManager KeyEvent（$count 键）" +
                        (fallbackNote?.let { "（$it）" } ?: NativeKeyboard.lastError?.let { "（uinput: $it）" } ?: "")
                else -> fallbackNote ?: injector?.error ?: NativeKeyboard.lastError ?: "没有可用的键盘注入通道"
            }

        private val downAt = HashMap<Int, Long>()

        override fun press(x: Float, y: Float) = Unit

        override fun release(x: Float, y: Float) = Unit

        override fun key(index: Int, down: Boolean) {
            if (index !in 0 until count) return
            val now = SystemClock.uptimeMillis()
            val start = downAt[index]
            if (down) downAt[index] = now else downAt.remove(index)
            when (nativeKind) {
                "uinput" -> {
                    NativeKeyboard.send(linuxCodes[index], down)
                    return
                }
                "uhid" -> {
                    NativeUhid.send(index, down)
                    return
                }
            }
            val inj = injector ?: return
            val code = androidCodes[index]
            if (down) {
                inj.inject(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, -1, 0, 0))
            } else {
                inj.inject(KeyEvent(start ?: now, now, KeyEvent.ACTION_UP, code, 0, 0, -1, 0, 0))
            }
        }

        override fun releaseAll() {
            when (nativeKind) {
                "uinput" -> {
                    // 只抬真正按下的键；全部 15/32 个键都发 KEY_UP 会让
                    // InputReader 刷 "key was not down"，也容易干扰游戏的重键判断。
                    downAt.keys.toList().forEach { i ->
                        if (i in linuxCodes.indices) NativeKeyboard.send(linuxCodes[i], false)
                    }
                    downAt.clear()
                    return
                }
                "uhid" -> {
                    downAt.keys.toList().forEach { i ->
                        if (i in 0 until count) NativeUhid.send(i, false)
                    }
                    downAt.clear()
                    return
                }
            }
            val inj = injector ?: return
            val now = SystemClock.uptimeMillis()
            downAt.entries.toList().forEach { (index, start) ->
                downAt.remove(index)
                val code = androidCodes.getOrNull(index) ?: return@forEach
                inj.inject(KeyEvent(start, now, KeyEvent.ACTION_UP, code, 0, 0, -1, 0, 0))
            }
        }

        fun close() {
            when (nativeKind) {
                "uinput" -> NativeKeyboard.destroy()
                "uhid" -> NativeUhid.destroy()
            }
        }

        companion object {
            fun open(
                libsDir: String,
                requested: String,
                requestedAndroid: IntArray?,
                requestedLinux: IntArray?,
                requestedHid: IntArray?,
                deviceName: String,
                vendorId: Int,
                productId: Int,
                deviceVersion: Int,
            ): KeyboardDevice {
                val fallbackAndroid = KeyboardMap.keys15.map { it.androidCode }.toIntArray()
                val fallbackLinux = KeyboardMap.keys15.map { it.linuxCode }.toIntArray()
                val fallbackHid = KeyboardMap.keys15.map { it.hidUsage }.toIntArray()
                val android = requestedAndroid ?: fallbackAndroid
                val linux = requestedLinux ?: fallbackLinux
                val hid = requestedHid ?: fallbackHid
                val count = minOf(android.size, linux.size, hid.size)
                fun fallback(note: String?) = KeyboardDevice(
                    null, Injector(), android, linux, hid, note,
                    deviceName, vendorId, productId, deviceVersion,
                )
                fun nativeDevice(kind: String, note: String? = null) = KeyboardDevice(
                    kind, null, android, linux, hid, note,
                    deviceName, vendorId, productId, deviceVersion,
                )
                if (count <= 0) return fallback("键盘方案没有有效按键")
                if (libsDir.isBlank()) return fallback("没有 nativeLibraryDir")
                if (!NativeKeyboard.load(libsDir)) return fallback(NativeKeyboard.lastError)
                val backend = if (requested.equals("uhid", ignoreCase = true)) "uhid" else "uinput"
                if (backend == "uhid") {
                    if (NativeUhid.create(hid, deviceName, vendorId, productId, deviceVersion)) {
                        return nativeDevice("uhid")
                    }
                    val uhidError = NativeUhid.lastError ?: "未知错误"
                    if (NativeKeyboard.create(linux, deviceName, vendorId, productId, deviceVersion)) {
                        return nativeDevice("uinput", "UHID 失败，退回 uinput：$uhidError")
                    }
                    return fallback("UHID/uinput 都失败：$uhidError / ${NativeKeyboard.lastError ?: "未知错误"}")
                }
                if (NativeKeyboard.create(linux, deviceName, vendorId, productId, deviceVersion)) {
                    return nativeDevice("uinput")
                }
                return fallback(NativeKeyboard.lastError)
            }
        }
    }

    /**
     * 手柄设备：固定按光遇默认 15 键布局发事件。
     * 键盘/手柄互斥，守护进程里只会有一个设备。
     */
    private class GamepadDevice(
        private val available: Boolean,
        private val noteText: String,
        private val skipBack: Boolean = true,
        private val mapping: List<GamepadInput> = GamepadMap.notes15,
    ) : TapDevice {
        override val name = "gamepad"
        override val usable get() = available
        override val note get() = noteText
        override val gamepadKind: String? get() = if (available) "uhid" else null

        override fun press(x: Float, y: Float) = Unit

        override fun release(x: Float, y: Float) = Unit

        /** 当前按下的音高索引；releaseAll 只抬这些，不刷没按过的键 */
        private val down = HashSet<Int>()

        override fun key(index: Int, down: Boolean) {
            if (!available) return
            val input = mapping.getOrNull(index) ?: return
            if (down) this.down.add(index) else this.down.remove(index)
            // EV_KEY=1, EV_ABS=3；值由 GamepadMap 给出，抬起统一回 0。
            val type = if (input.kind == PadKind.KEY) 1 else 3
            NativeGamepad.send(type, input.code, if (down) input.onValue else 0)
        }

        override fun releaseAll() {
            if (!available) return
            // 先把真正按着的音抬掉，再让摇杆/十字键回中；播完/切模式时调用。
            for (i in down.toList()) {
                val input = mapping.getOrNull(i) ?: continue
                val type = if (input.kind == PadKind.KEY) 1 else 3
                NativeGamepad.send(type, input.code, 0)
            }
            down.clear()
            NativeGamepad.releaseAll()
        }

        /** 开始前触发一次 R3；GamepadMap 不把 R3 当第 16 个音。 */
        override fun pressR3() {
            if (!available) return
            // 光遇的「点击拖动布局」要按住 R3 才响应；实测 120ms 太短，
            // 1.2s 能切换布局方案；这里取 1.5s，避免不同帧率/对局状态下判成短按。
            NativeGamepad.send(1, GamepadMap.R3_CODE, 1)
            Thread.sleep(1500)
            NativeGamepad.send(1, GamepadMap.R3_CODE, 0)
            Thread.sleep(120)
        }

        fun close() {
            if (!available) return
            NativeGamepad.destroy()
        }

        companion object {
            fun open(
                libsDir: String,
                deviceName: String,
                vendorId: Int,
                productId: Int,
                deviceVersion: Int,
                phys: String,
                descriptor: String,
                skipBack: Boolean,
                customMap: List<GamepadInput>?,
            ): GamepadDevice {
                if (libsDir.isBlank()) return GamepadDevice(false, "没有 nativeLibraryDir")
                if (!NativeGamepad.load(libsDir)) {
                    return GamepadDevice(false, NativeGamepad.lastError ?: "libskykbd 加载失败")
                }
                if (!NativeGamepad.create(deviceName, vendorId, productId, deviceVersion, phys, descriptor)) {
                    return GamepadDevice(false, NativeGamepad.lastError ?: "虚拟手柄创建失败")
                }
                return GamepadDevice(
                    true,
                    "虚拟手柄/UHID（15 键 · $deviceName）",
                    skipBack,
                    customMap ?: GamepadMap.notes15,
                )
            }
        }
    }

    private class EvdevDevice(val ev: EvdevWriter) : TapDevice {
        override val name = "evdev"
        override val usable = true
        override val note = "evdev mt-b"
        override fun press(x: Float, y: Float) = ev.press(x, y)
        override fun release(x: Float, y: Float) = ev.release(x, y)
        override fun releaseAll() = ev.releaseAll()
    }

    /** 反射 InputManager 注入：多指靠 MotionEvent 的 pointer 数组 */
    private class MotionDevice(private val injector: Injector) : TapDevice {
        override val name = "input"
        override val usable get() = injector.available
        override val note get() = injector.error ?: "InputManager"

        private class Active(val id: Int, val x: Float, val y: Float)

        private val active = ArrayList<Active>(8)
        private var downTime = 0L

        private fun allocId(): Int {
            for (i in 0 until 32) if (active.none { it.id == i }) return i
            return 0
        }

        override fun press(x: Float, y: Float) {
            val id = allocId()
            active.add(Active(id, x, y))
            val action = if (active.size == 1) {
                downTime = SystemClock.uptimeMillis()
                MotionEvent.ACTION_DOWN
            } else {
                MotionEvent.ACTION_POINTER_DOWN or ((active.size - 1) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            }
            inject(action)
        }

        override fun release(x: Float, y: Float) {
            val idx = active.indexOfFirst { kotlin.math.abs(it.x - x) < 0.5f && kotlin.math.abs(it.y - y) < 0.5f }
            if (idx < 0) return
            val action = if (active.size == 1) {
                MotionEvent.ACTION_UP
            } else {
                MotionEvent.ACTION_POINTER_UP or (idx shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            }
            inject(action)
            active.removeAt(idx)
            if (active.isEmpty()) downTime = 0L
        }

        override fun releaseAll() {
            while (active.isNotEmpty()) {
                val action = if (active.size == 1) {
                    MotionEvent.ACTION_UP
                } else {
                    MotionEvent.ACTION_POINTER_UP or ((active.size - 1) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                }
                inject(action)
                active.removeAt(active.lastIndex)
            }
            downTime = 0L
        }

        private fun inject(action: Int) {
            val n = active.size
            if (n == 0) return
            val now = SystemClock.uptimeMillis()
            val props = Array(n) { i ->
                MotionEvent.PointerProperties().apply {
                    id = active[i].id
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
            val coords = Array(n) { i ->
                MotionEvent.PointerCoords().apply {
                    x = active[i].x
                    y = active[i].y
                    pressure = 1f
                    size = 1f
                }
            }
            val ev = MotionEvent.obtain(
                if (downTime == 0L) now else downTime,
                now,
                action,
                n,
                props,
                coords,
                0,
                0,
                1f,
                1f,
                0,
                0,
                InputDevice.SOURCE_TOUCHSCREEN,
                0,
            )
            try {
                injector.inject(ev)
            } finally {
                ev.recycle()
            }
        }
    }

    // ---------------- 播放一窗 ----------------

    private fun playWindow(device: TapDevice, line: String) {
        val parsed = WavePlan.parse(line)
        if (parsed == null) {
            System.out.println("E 0 bad-line")
            System.out.flush()
            return
        }
        val id = parsed.id
        val strokes = parsed.strokes
        if (!device.usable) {
            System.out.println("E $id no-injector")
            System.out.flush()
            return
        }
        if (strokes.isEmpty()) {
            System.out.println("D $id ok")
            System.out.flush()
            return
        }

        val start = SystemClock.uptimeMillis()
        val timeline = WavePlan.plan(strokes)
        var k = 0
        while (k < timeline.size) {
            val t = timeline[k].time
            sleepUntil(start + t)
            var j = k
            while (j < timeline.size && timeline[j].time == t) {
                val ev = timeline[j]
                if (ev.up) device.release(ev.stroke.x, ev.stroke.y) else device.press(ev.stroke.x, ev.stroke.y)
                j++
            }
            k = j
        }
        device.releaseAll()
        System.out.println("D $id ok")
        System.out.flush()
    }

    private fun sleepUntil(target: Long) {
        while (true) {
            val left = target - SystemClock.uptimeMillis()
            if (left <= 0) return
            try {
                Thread.sleep(if (left > 4) left - 1 else 1)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    /** K <id> <count> <code> <off> <press> ...：按时间轴按/抬虚拟键盘 */
    private fun playKeys(device: TapDevice, line: String) {
        val parsed = KeyPlan.parse(line)
        if (parsed == null) {
            System.out.println("E 0 bad-line")
            System.out.flush()
            return
        }
        val id = parsed.id
        if (!device.usable) {
            System.out.println("E $id no-keyboard")
            System.out.flush()
            return
        }
        if (parsed.strokes.isEmpty()) {
            System.out.println("D $id ok")
            System.out.flush()
            return
        }
        val start = SystemClock.uptimeMillis()
        val timeline = KeyPlan.plan(parsed.strokes)
        var k = 0
        while (k < timeline.size) {
            val t = timeline[k].time
            sleepUntil(start + t)
            var j = k
            while (j < timeline.size && timeline[j].time == t) {
                val ev = timeline[j]
                device.key(ev.code, !ev.up)
                j++
            }
            k = j
        }
        device.releaseAll()
        System.out.println("D $id ok")
        System.out.flush()
    }
}

/**
 * 反射拿注入入口。Android 14 起 `InputManager.getInstance()` 被挪到
 * `InputManagerGlobal`，所以两条路都试；拿不到就把原因带回去（界面会退回 input tap）。
 */
class Injector {

    private var target: Any? = null
    private var method: Method? = null

    val error: String?

    init {
        val tried = ArrayList<String>()
        var err: String? = null

        for (name in listOf("android.hardware.input.InputManager", "android.hardware.input.InputManagerGlobal")) {
            if (method != null) break
            try {
                val cls = Class.forName(name)
                val holder = cls.getMethod("getInstance").invoke(null)
                target = holder
                method = cls.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
                tried.add("$name OK")
            } catch (t: Throwable) {
                var c: Throwable? = t
                val sb = StringBuilder(name).append(": ")
                while (c != null) {
                    sb.append(c.javaClass.simpleName).append(':').append(c.message).append(" <- ")
                    c = c.cause
                }
                tried.add(sb.toString())
            }
        }
        if (method == null) err = tried.joinToString(" | ")
        error = err
    }

    val available: Boolean get() = target != null && method != null

    fun inject(ev: InputEvent) {
        method?.invoke(target, ev, 0)
    }
}
