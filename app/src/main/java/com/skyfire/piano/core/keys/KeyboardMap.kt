package com.skyfire.piano.core.keys

import com.skyfire.piano.core.sheet.KeyRows

/**
 * Sky 15 键的键盘映射。
 *
 * 游戏里用实体键盘弹琴时是这套排布（截图里的键标）：
 *
 * ```
 * Y U I O P
 * H J K L ;
 * N M , . /
 * ```
 *
 * 谱面的 key 索引按「行优先」排列，和 [KeyLayout.points] 一致：
 * 0..4 第一排、5..9 第二排、10..14 第三排。
 *
 * [androidCode] 用于 InputManager 的 KeyEvent 注入（Shizuku 兜底），
 * [linuxCode] 用于 uinput 虚拟键盘（root 优先）。两套编码不是一回事：
 * Android KEYCODE_Y = 53，而 Linux KEY_Y = 21。
 */
data class KeyboardKey(
    val label: String,
    val androidCode: Int,
    val linuxCode: Int,
    /** HID Keyboard/Keypad 页的 usage；只有 UHID 后端会用到 */
    val hidUsage: Int,
)

object KeyboardMap {

    /** 顺序就是谱面索引顺序，不能改。 */
    val keys15: List<KeyboardKey> = listOf(
        KeyboardKey("Y", 53, 21, 0x1C),
        KeyboardKey("U", 49, 22, 0x18),
        KeyboardKey("I", 37, 23, 0x0C),
        KeyboardKey("O", 43, 24, 0x12),
        KeyboardKey("P", 44, 25, 0x13),
        KeyboardKey("H", 36, 35, 0x0B),
        KeyboardKey("J", 38, 36, 0x0D),
        KeyboardKey("K", 39, 37, 0x0E),
        KeyboardKey("L", 40, 38, 0x0F),
        KeyboardKey(";", 74, 39, 0x33),
        KeyboardKey("N", 42, 49, 0x11),
        KeyboardKey("M", 41, 50, 0x10),
        KeyboardKey(",", 55, 51, 0x36),
        KeyboardKey(".", 56, 52, 0x37),
        KeyboardKey("/", 76, 53, 0x38),
    )

    val rowsLabel: String = "Y U I O P / H J K L ; / N M , . /"

    fun key(index: Int): KeyboardKey? = keys15.getOrNull(index)

    fun androidCode(index: Int): Int? = key(index)?.androidCode

    fun linuxCode(index: Int): Int? = key(index)?.linuxCode

    fun hidUsage(index: Int): Int? = key(index)?.hidUsage

    fun indexForLinux(code: Int): Int = keys15.indexOfFirst { it.linuxCode == code }

    /** 目前只定义了 15 键；14/21 键的键盘映射没有可靠资料，宁可明确拒绝。 */
    fun supports(rows: KeyRows): Boolean = rows == KeyRows.K15
}
