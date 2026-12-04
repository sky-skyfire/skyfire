package com.skyfire.piano.core.keys

/**
 * Sky手柄乐器布局（15 键）。
 *
 * 2026-12-04 用户实机布局是：
 *
 * ```
 * LT      RT      D▼      ×       D◀
 * □       D▲      △       D▶      R↓
 * LB      RB      L↑      L↓      R↑
 * ```
 *
 * 没有 ○，也没有 R→；摇杆只有上下。谱面的音高索引按这个顺序直接当下标用。
 *
 * 注意物理限制（不是实现问题，真实手柄也按不了）：
 * - D▲/D▼ 共用 HAT0Y，不能同时按；
 * - D◀/D▶ 共用 HAT0X，不能同时按；
 * - L↑/L↓ 共用 ABS_Y；
 * - R↑/R↓ 共用 ABS_RY。
 * 所以含这些组合的和弦在手柄模式下会失真；界面里要提前说明。
 */
enum class PadKind {
    /** EV_KEY，按下发 onValue、抬起发 0 */
    KEY,

    /** EV_ABS，按下发 onValue、抬起发 0 */
    ABS,
}

data class GamepadInput(
    val label: String,
    val kind: PadKind,
    val code: Int,
    val onValue: Int,
)

object GamepadMap {

    // Linux input-event-codes.h；不要换成 Android KeyEvent 的 KEYCODE_BUTTON_*，
    // 写 uinput 用的是 Linux 编码。
    private const val BTN_A = 0x130
    private const val BTN_B = 0x131
    private const val BTN_X = 0x133
    private const val BTN_Y = 0x134
    private const val BTN_TL = 0x136
    private const val BTN_TR = 0x137
    private const val BTN_TL2 = 0x138
    private const val BTN_TR2 = 0x139
    private const val BTN_SELECT = 0x13A
    private const val BTN_START = 0x13B
    private const val BTN_THUMBL = 0x13D
    const val R3_CODE = 0x13E

    private const val ABS_X = 0x00
    private const val ABS_Y = 0x01
    private const val ABS_RX = 0x03
    private const val ABS_RY = 0x04
    private const val ABS_HAT0X = 0x10
    private const val ABS_HAT0Y = 0x11

    /** 顺序就是谱面索引顺序，不能改。 */
    val notes15: List<GamepadInput> = listOf(
        GamepadInput("LT", PadKind.KEY, BTN_TL2, 1),
        GamepadInput("RT", PadKind.KEY, BTN_TR2, 1),
        GamepadInput("▼", PadKind.ABS, ABS_HAT0Y, 1),
        GamepadInput("A", PadKind.KEY, BTN_A, 1),
        GamepadInput("◀", PadKind.ABS, ABS_HAT0X, -1),
        GamepadInput("X", PadKind.KEY, BTN_X, 1),
        GamepadInput("▲", PadKind.ABS, ABS_HAT0Y, -1),
        GamepadInput("Y", PadKind.KEY, BTN_Y, 1),
        GamepadInput("▶", PadKind.ABS, ABS_HAT0X, 1),
        GamepadInput("R↓", PadKind.ABS, ABS_RY, 32767),
        GamepadInput("LB", PadKind.KEY, BTN_TL, 1),
        GamepadInput("RB", PadKind.KEY, BTN_TR, 1),
        GamepadInput("L↑", PadKind.ABS, ABS_Y, -32767),
        GamepadInput("L↓", PadKind.ABS, ABS_Y, 32767),
        GamepadInput("R↑", PadKind.ABS, ABS_RY, -32767),
    )

    /**
     * 按用户实机布局图（2026-12-04）：
     * 4 十字 + □△× + L1/R1/L2/R2 + L↑/L↓/R↑/R↓；没有 ○，也没有 R→。
     * 第 10 个音给 R↓；其余三根摇杆方向放在底排。
     */
    val layoutLabel: String =
        "LT RT ▼ A ◀ / X ▲ Y ▶ R↓ / LB RB L↑ L↓ R↑"

    /**
     * 自定义手柄时可选的物理输入。标签直接显示给用户；不要放同一个物理键两次。
     * 顺序按「面键 / 肩键 / 十字键 / 摇杆 / 系统键」排。
     */
    val catalog: List<GamepadInput> = listOf(
        GamepadInput("×/A", PadKind.KEY, BTN_A, 1),
        GamepadInput("○/B", PadKind.KEY, BTN_B, 1),
        GamepadInput("□/X", PadKind.KEY, BTN_X, 1),
        GamepadInput("△/Y", PadKind.KEY, BTN_Y, 1),
        GamepadInput("L1", PadKind.KEY, BTN_TL, 1),
        GamepadInput("R1", PadKind.KEY, BTN_TR, 1),
        GamepadInput("L2", PadKind.KEY, BTN_TL2, 1),
        GamepadInput("R2", PadKind.KEY, BTN_TR2, 1),
        GamepadInput("D↑", PadKind.ABS, ABS_HAT0Y, -1),
        GamepadInput("D↓", PadKind.ABS, ABS_HAT0Y, 1),
        GamepadInput("D←", PadKind.ABS, ABS_HAT0X, -1),
        GamepadInput("D→", PadKind.ABS, ABS_HAT0X, 1),
        GamepadInput("L↑", PadKind.ABS, ABS_Y, -32767),
        GamepadInput("L↓", PadKind.ABS, ABS_Y, 32767),
        GamepadInput("L←", PadKind.ABS, ABS_X, -32767),
        GamepadInput("L→", PadKind.ABS, ABS_X, 32767),
        GamepadInput("R↑", PadKind.ABS, ABS_RY, -32767),
        GamepadInput("R↓", PadKind.ABS, ABS_RY, 32767),
        GamepadInput("R←", PadKind.ABS, ABS_RX, -32767),
        GamepadInput("R→", PadKind.ABS, ABS_RX, 32767),
        GamepadInput("SELECT", PadKind.KEY, BTN_SELECT, 1),
        GamepadInput("START", PadKind.KEY, BTN_START, 1),
        GamepadInput("L3", PadKind.KEY, BTN_THUMBL, 1),
        GamepadInput("R3", PadKind.KEY, R3_CODE, 1),
    )

    private fun sameInput(a: GamepadInput, b: GamepadInput): Boolean =
        a.kind == b.kind && a.code == b.code && a.onValue == b.onValue

    /** 自定义 15 键映射的存储格式：KEY:0x130:1,ABS:0x11:1,... */
    fun encode(list: List<GamepadInput>): String =
        list.joinToString(",") { "${it.kind.name}:${it.code}:${it.onValue}" }

    /**
     * 解析自定义映射；任何一项不认识或数量不是 15 就整份回退到当前默认，
     * 避免半坏数据把某些音静音。
     */
    fun decode(raw: String?): List<GamepadInput> {
        if (raw.isNullOrBlank()) return notes15
        val parsed = raw.split(',').mapNotNull { part ->
            val bits = part.split(':')
            if (bits.size != 3) return@mapNotNull null
            val kind = runCatching { PadKind.valueOf(bits[0]) }.getOrNull() ?: return@mapNotNull null
            val code = bits[1].toIntOrNull() ?: return@mapNotNull null
            val value = bits[2].toIntOrNull() ?: return@mapNotNull null
            catalog.firstOrNull { it.kind == kind && it.code == code && it.onValue == value }
        }
        return if (parsed.size == notes15.size) parsed else notes15
    }

    /** 把某个音换成另一个物理键；如果目标键已被别的音占用，两个音对调。 */
    fun replaceAt(list: List<GamepadInput>, index: Int, input: GamepadInput): List<GamepadInput> {
        if (index !in list.indices) return list
        val out = list.toMutableList()
        val other = out.indexOfFirst { it !== out[index] && sameInput(it, input) }
        if (other >= 0) out[other] = out[index]
        out[index] = input
        return out
    }

    /**
     * 共用同一根轴的音高索引对（下标从 0 开始）。当前默认布局用 HAT 表示十字键，
     * 如果实测证明独立 BTN_DPAD_* 也能被游戏识别，可把前两组去掉。
     */
    val sharedAxisPairs: List<Pair<Int, Int>> = listOf(
        2 to 6,   // D▼ + D▲，共用 HAT0Y
        4 to 8,   // D◀ + D▶，共用 HAT0X
        12 to 13, // L↑ + L↓，共用 ABS_Y
        9 to 14,  // R↓ + R↑，共用 ABS_RY
    )

    /** [a]/[b] 是否共用一根轴（不能同时按下）。 */
    fun conflicts(a: Int, b: Int): Boolean =
        sharedAxisPairs.any { (x, y) -> (x == a && y == b) || (x == b && y == a) }

    fun input(index: Int): GamepadInput? = notes15.getOrNull(index)

    fun supportsKeyCount(keyCount: Int): Boolean = keyCount == notes15.size
}
