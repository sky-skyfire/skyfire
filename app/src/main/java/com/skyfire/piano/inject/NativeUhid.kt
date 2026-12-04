package com.skyfire.piano.inject

/**
 * UHID 虚拟键盘的 JNI 薄壳。
 *
 * 和 [NativeKeyboard] 的 uinput 不同，UHID 会先创建一个真正的 HID 设备
 * （带 report descriptor），内核 HID 层再把它转成 input 设备。
 *
 * report 是「1 字节修饰键 + 98 位按键 bitmap」，没有 boot keyboard 的
 * 6KRO 限制；键位顺序仍按 [com.skyfire.piano.core.keys.KeyboardMap.keys15]。
 */
object NativeUhid {

    @Volatile
    var lastError: String? = null
        private set

    fun create(
        usages: IntArray,
        deviceName: String = "Skyfire Keyboard",
        vendorId: Int = 0x1209,
        productId: Int = 0x0002,
        deviceVersion: Int = 1,
    ): Boolean {
        lastError = null
        val ok = runCatching {
            create0(
                usages,
                deviceName.take(48).ifBlank { "Skyfire Keyboard" },
                vendorId.coerceIn(0, 0xFFFF),
                productId.coerceIn(0, 0xFFFF),
                deviceVersion.coerceIn(0, 0xFFFF),
            )
        }
            .onFailure { lastError = "UHID create 失败：${it.javaClass.simpleName}: ${it.message}" }
            .getOrDefault(false)
        if (!ok && lastError == null) {
            lastError = "打不开 /dev/uhid、UHID_CREATE2 失败，或 HID usage 超出 0x04..0x65（见 logcat skyfire-kbd）"
        }
        return ok
    }

    fun send(index: Int, down: Boolean) {
        runCatching { send0(index, down) }
            .onFailure { lastError = "UHID send 失败：${it.message}" }
    }

    fun destroy() {
        runCatching { destroy0() }
    }

    private external fun create0(
        usages: IntArray,
        deviceName: String,
        vendorId: Int,
        productId: Int,
        deviceVersion: Int,
    ): Boolean
    private external fun send0(index: Int, down: Boolean)
    private external fun destroy0()
}
