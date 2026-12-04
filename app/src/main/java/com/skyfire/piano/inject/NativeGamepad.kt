package com.skyfire.piano.inject

/**
 * uinput 虚拟手柄的 JNI 薄壳。
 *
 * 和 [NativeKeyboard] 共用 `libskykbd.so`，但用独立的 fd / 设备，
 * 不会把键盘设备踢掉。设备能力在 C 里固定为Sky默认手柄布局需要的
 * 按键、十字键 HAT 和左右摇杆 X 轴；具体某个音发什么由
 * [com.skyfire.piano.core.keys.GamepadMap] 决定，这里只负责写事件。
 *
 * 注意：不能再用 uinput 直接暴露 BTN_* —— Sky 会把它当键盘。
 * 这里走 /dev/uhid，带 Generic Desktop / Game Pad 的 HID 报告描述符。
 *
 * 打开 /dev/uhid 失败、创建失败都只返回 false，调用方退回触摸，
 * 不尝试用 InputManager 伪造手柄。
 */
object NativeGamepad {

    @Volatile
    private var loaded = false

    @Volatile
    var lastError: String? = null
        private set

    fun load(libDir: String): Boolean {
        if (loaded) return true
        return runCatching {
            System.load("$libDir/libskykbd.so")
            loaded = true
            true
        }.onFailure {
            lastError = "load libskykbd.so 失败：${it.javaClass.simpleName}: ${it.message}"
        }.getOrDefault(false)
    }

    fun create(
        deviceName: String = "Xbox 360 Controller",
        vendorId: Int = 0x045E,
        productId: Int = 0x028E,
        deviceVersion: Int = 1,
        phys: String = "usb-0000:00:14.0-1/input0",
        descriptor: String = "generic",
    ): Boolean {
        lastError = null
        val ok = runCatching {
            create0(
                deviceName.take(48).ifBlank { "Xbox 360 Controller" },
                vendorId.coerceIn(0, 0xFFFF),
                productId.coerceIn(0, 0xFFFF),
                deviceVersion.coerceIn(0, 0xFFFF),
                phys.take(63).ifBlank { "usb-0000:00:14.0-1/input0" },
                if (descriptor == "ds4") "ds4" else "generic",
            )
        }
            .onFailure { lastError = "手柄 create 失败：${it.javaClass.simpleName}: ${it.message}" }
            .getOrDefault(false)
        if (!ok && lastError == null) {
            lastError = "打不开 /dev/uhid 或 UHID_CREATE2 失败（需要 Shizuku/root，见 logcat skyfire-kbd）"
        }
        return ok
    }

    /** [type] 用 Linux EV_KEY(1) / EV_ABS(3)，[value] 按下为映射值、抬起为 0。 */
    fun send(type: Int, code: Int, value: Int) {
        if (!loaded) return
        runCatching { send0(type, code, value) }
            .onFailure { lastError = "手柄 send 失败：${it.message}" }
    }

    fun releaseAll() {
        if (!loaded) return
        runCatching { releaseAll0() }
    }

    fun destroy() {
        if (!loaded) return
        runCatching { destroy0() }
    }

    private external fun create0(
        deviceName: String,
        vendorId: Int,
        productId: Int,
        deviceVersion: Int,
        phys: String,
        descriptor: String,
    ): Boolean
    private external fun send0(type: Int, code: Int, value: Int)
    private external fun releaseAll0()
    private external fun destroy0()
}
