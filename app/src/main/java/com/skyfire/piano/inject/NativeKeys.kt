package com.skyfire.piano.inject

/**
 * 音量键监听/拦截的 JNI 薄壳，对应 [skykeys.c]。
 *
 * 这里只做「安全调用」：打开失败、设备不安全（和电源/鼠标共用）、
 * 没有权限 grab 都只返回 false，交给上层回退到无障碍。
 */
object NativeKeys {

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

    fun open(grab: Boolean): Boolean {
        if (!loaded) return false
        return runCatching { open0(grab) }
            .onFailure { lastError = "open 失败：${it.message}" }
            .getOrDefault(false)
    }

    /** (up ? 0x100 : 0) | (down ? 1 : 0)；-1 超时，-2 设备掉线，-3 没打开 */
    fun poll(timeoutMs: Int): Int {
        if (!loaded) return -3
        return runCatching { poll0(timeoutMs) }.getOrDefault(-1)
    }

    fun info(): String {
        if (!loaded) return lastError ?: "未加载"
        return runCatching { info0() }.getOrDefault("?")
    }

    fun isGrabbed(): Boolean = loaded && runCatching { isGrabbed0() }.getOrDefault(false)

    fun close() {
        if (!loaded) return
        runCatching { close0() }
    }

    private external fun open0(grab: Boolean): Boolean
    private external fun poll0(timeoutMs: Int): Int
    private external fun info0(): String
    private external fun isGrabbed0(): Boolean
    private external fun close0()
}
