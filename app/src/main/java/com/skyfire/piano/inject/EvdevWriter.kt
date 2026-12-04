package com.skyfire.piano.inject

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * root 专用：直接往触摸屏的 evdev 节点写多点事件（MT-B 协议）。
 *
 * 不用 uinput 是因为创建虚拟设备要 ioctl（UI_SET_EVBIT / ABS_MT_*），
 * 纯 Kotlin 做不到；而「往现成的触摸屏写」只要 root 就能 open，
 * 效果同样是系统级触摸事件，还绕开了 app_process 反射隐藏 API 那一层。
 *
 * 坐标要换算成设备原始单位：从 `getevent -p` 里读 ABS_MT_POSITION_X/Y 的 max。
 * 没有 MT 能力、没有 getevent、节点打不开 —— 一律返回 null，调用方退回 InputManager。
 */
class EvdevWriter private constructor(
    private val out: FileOutputStream,
    screenW0: Int,
    screenH0: Int,
    private val maxX: Int,
    private val maxY: Int,
    /** Surface.ROTATION_0/90/180/270 的序号 0..3 —— 触摸屏坐标空间是「自然方向」，屏幕转了要反算 */
    rotation0: Int,
) {

    // 常在后台的服务拿到的配置可能是旧的（比如在竖屏时起的守护进程，
    // 之后被横屏的游戏调用），所以这三个字段允许按窗口刷新
    @Volatile private var screenW: Int = screenW0
    @Volatile private var screenH: Int = screenH0
    @Volatile private var rotation: Int = rotation0

    private class Slot(val id: Int, val x: Float, val y: Float)

    private val slots = HashMap<Int, Slot>()
    private var nextId = 1
    private var touchDown = false

    /** 屏幕方向/尺寸变了就换一套换算参数，不用重启守护进程 */
    fun applyTransform(w: Int, h: Int, rot: Int) {
        if (w <= 0 || h <= 0) return
        var ww = w
        var hh = h
        if (rot % 2 == 1 && ww < hh) {
            val t = ww; ww = hh; hh = t
        }
        screenW = ww
        screenH = hh
        rotation = rot
    }

    fun press(x: Float, y: Float) {
        val slot = firstFreeSlot()
        val id = nextId++
        slots[slot] = Slot(id, x, y)
        write(EV_ABS, ABS_MT_SLOT, slot)
        write(EV_ABS, ABS_MT_TRACKING_ID, id)
        val (dx, dy) = toDev(x, y)
        write(EV_ABS, ABS_MT_POSITION_X, dx)
        write(EV_ABS, ABS_MT_POSITION_Y, dy)
        write(EV_ABS, ABS_MT_PRESSURE, 90)
        if (!touchDown) {
            touchDown = true
            write(EV_KEY, BTN_TOUCH, 1)
        }
        sync()
    }

    fun release(x: Float, y: Float) {
        var best = -1
        var bestD = MAX_MATCH_DIST2
        for ((slot, s) in slots) {
            val d = (s.x - x) * (s.x - x) + (s.y - y) * (s.y - y)
            if (d <= bestD) {
                bestD = d
                best = slot
            }
        }
        if (best < 0) return
        write(EV_ABS, ABS_MT_SLOT, best)
        write(EV_ABS, ABS_MT_TRACKING_ID, -1)
        slots.remove(best)
        if (slots.isEmpty() && touchDown) {
            touchDown = false
            write(EV_KEY, BTN_TOUCH, 0)
        }
        sync()
    }

    fun releaseAll() {
        for (slot in slots.keys.toList()) {
            write(EV_ABS, ABS_MT_SLOT, slot)
            write(EV_ABS, ABS_MT_TRACKING_ID, -1)
        }
        slots.clear()
        if (touchDown) {
            touchDown = false
            write(EV_KEY, BTN_TOUCH, 0)
        }
        sync()
    }

    // ---------------- 底层写 ----------------

    private fun firstFreeSlot(): Int {
        var i = 0
        while (slots.containsKey(i)) i++
        return i
    }

    /** 屏幕坐标 → 设备原始坐标，映射规则独立成 EvdevMap 方便单测 */
    private fun toDev(sx: Float, sy: Float): Pair<Int, Int> =
        EvdevMap.toDev(sx, sy, screenW, screenH, maxX, maxY, rotation)

    private fun write(type: Int, code: Int, value: Int) {
        val buf = ByteBuffer.allocate(24).order(ByteOrder.nativeOrder())
        // timeval 全 0：内核对 evdev write 会用当前时间补齐
        buf.putLong(0L).putLong(0L)
        buf.putShort(type.toShort()).putShort(code.toShort()).putInt(value)
        out.write(buf.array())
    }

    private fun sync() {
        write(EV_SYN, SYN_REPORT, 0)
        out.flush()
    }

    companion object {
        private const val EV_SYN = 0x00
        private const val EV_KEY = 0x01
        private const val EV_ABS = 0x03
        private const val SYN_REPORT = 0
        private const val BTN_TOUCH = 0x14a
        private const val ABS_MT_SLOT = 0x2f
        private const val ABS_MT_POSITION_X = 0x35
        private const val ABS_MT_POSITION_Y = 0x36
        private const val ABS_MT_TRACKING_ID = 0x39
        private const val ABS_MT_PRESSURE = 0x3a
        private const val MAX_MATCH_DIST2 = 64f * 64f

        fun open(screenW: Int, screenH: Int, rotation: Int): EvdevWriter? {
            val found = probeDevices() ?: return null
            // 横屏（rot 1/3）时宽必须大于高；拿到竖的尺寸说明调用方给错了，换过来
            var w = screenW
            var h = screenH
            if (rotation % 2 == 1 && w < h) {
                val t = w; w = h; h = t
            }
            return try {
                EvdevWriter(FileOutputStream(found.first), w, h, found.second, found.third, rotation)
            } catch (t: Throwable) {
                null
            }
        }

        /**
         * 一次 `getevent -p` 把所有输入设备的信息读出来，挑第一个带
         * ABS_MT_POSITION_X/Y 的节点。Android 的 /proc/bus/input/devices
         * 通常不给 ABS 位图，所以只能这么探。
         * @return (节点, maxX, maxY)
         */
        private fun probeDevices(): Triple<String, Int, Int>? {
            val text = runCatching {
                val p = ProcessBuilder("/system/bin/getevent", "-p").redirectErrorStream(true).start()
                val sb = StringBuilder()
                val t = Thread {
                    runCatching {
                        p.inputStream.bufferedReader().forEachLine { line ->
                            if (sb.length < 200000) {
                                sb.append(line)
                                sb.append('\n')
                            }
                        }
                    }
                }
                t.isDaemon = true
                t.start()
                Thread.sleep(700)
                runCatching { p.destroy() }
                sb.toString()
            }.getOrNull() ?: return null

            var node: String? = null
            var mx: Int? = null
            var my: Int? = null
            fun flush(): Triple<String, Int, Int>? {
                val n = node
                val x = mx
                val y = my
                return if (n != null && x != null && y != null && x > 0 && y > 0) Triple(n, x, y) else null
            }

            // getevent 打的是数字码：0035 = ABS_MT_POSITION_X，0036 = ABS_MT_POSITION_Y
            // 这里不走正则，纯字符串切：反斜杠在这种自动生成的代码里太容易写坏
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.startsWith("add device")) {
                    flush()?.let { return it }
                    val ev = line.substringAfter("/dev/input/event", "").takeWhile { it.isDigit() }
                    node = if (ev.isEmpty()) null else "/dev/input/event" + ev
                    mx = null
                    my = null
                    continue
                }
                // 形如 "0035  : value 0, min 0, max 1440, fuzz 0, ..."（冒号前空格数不固定）
                val head = line.takeWhile { !it.isWhitespace() }
                if (head.length != 4) continue
                if (!line.substring(head.length).trimStart().startsWith(":")) continue
                val code = head.toIntOrNull(16) ?: continue
                if (code != ABS_MT_POSITION_X && code != ABS_MT_POSITION_Y) continue
                val maxStr = line.substringAfter("max ", "").takeWhile { it.isDigit() }
                val v = maxStr.toIntOrNull() ?: continue
                if (code == ABS_MT_POSITION_X) mx = v else my = v
            }
            return flush()
        }

        private fun hasBitUnused(hex: String, code: Int): Boolean {
            val idx = code / 4
            if (idx >= hex.length) return false
            val nibble = hex[hex.length - 1 - idx].digitToIntOrNull(16) ?: return false
            return (nibble shr (code % 4)) and 1 == 1
        }
    }
}
