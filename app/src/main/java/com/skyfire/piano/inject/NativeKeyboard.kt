package com.skyfire.piano.inject

/**
 * uinput 虚拟键盘的 JNI 薄壳。
 *
 * ioctl(UI_SET_KEYBIT/UI_DEV_CREATE) 没法从 Java 做（Android 35 的
 * `Os.ioctlInt` 只剩 2 参数版本，传不了 arg），所以用 [skykbd.c] 编译出
 * `libskykbd.so`，守护进程按 nativeLibraryDir 绝对路径加载。
 *
 * 加载/创建失败就返回 false，调用方退回 InputManager KeyEvent。
 */
object NativeKeyboard {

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
        codes: IntArray,
        deviceName: String = "Skyfire Keyboard",
        vendorId: Int = 0x1209,
        productId: Int = 0x0001,
        deviceVersion: Int = 1,
    ): Boolean {
        if (!loaded) return false
        return runCatching {
            create0(
                codes,
                deviceName.take(48).ifBlank { "Skyfire Keyboard" },
                vendorId.coerceIn(0, 0xFFFF),
                productId.coerceIn(0, 0xFFFF),
                deviceVersion.coerceIn(0, 0xFFFF),
            )
        }
            .onFailure { lastError = "create 失败：${it.message}" }
            .getOrDefault(false)
    }

    fun send(code: Int, down: Boolean) {
        if (!loaded) return
        runCatching { send0(code, down) }
    }

    fun destroy() {
        if (!loaded) return
        runCatching { destroy0() }
    }

    private external fun create0(
        codes: IntArray,
        deviceName: String,
        vendorId: Int,
        productId: Int,
        deviceVersion: Int,
    ): Boolean
    private external fun send0(code: Int, down: Boolean)
    private external fun destroy0()
}
