package com.skyfire.piano.core.keys

/**
 * 手柄模式挂到系统里的「设备身份」。
 *
 * Sky目前只认 Xbox 360 这套身份（VID 0x045E / PID 0x028E + USB 形态的 phys）；
 * 这里把它做成预设，另外保留 Xbox One 和一个可编辑的自定义身份，
 * 方便以后换手柄/换游戏时试。预设只改设备信息，不改 15 键映射。
 */
data class GamepadProfile(
    val id: String,
    val name: String,
    val vendorId: Int,
    val productId: Int,
    val deviceVersion: Int,
    val phys: String,
    val descriptor: String = "generic",
    val builtin: Boolean = false,
)

object GamepadProfiles {

    const val XBOX360 = "xbox360"
    const val XBOX_ONE = "xbox-one"
    const val DS4 = "ds4"
    const val CUSTOM = "custom"

    /** 已验证：Sky 会认成 Xbox 360 手柄 */
    const val DEFAULT_PHYS = "usb-0000:00:14.0-1/input0"

    val xbox360 = GamepadProfile(
        id = XBOX360,
        name = "Xbox 360 Controller",
        vendorId = 0x045E,
        productId = 0x028E,
        deviceVersion = 1,
        phys = DEFAULT_PHYS,
        descriptor = "generic",
        builtin = true,
    )

    /** 实验：Xbox One 的 UHID 身份，Sky 未必认；失败就回 Xbox 360 */
    val xboxOne = GamepadProfile(
        id = XBOX_ONE,
        name = "Xbox Wireless Controller",
        vendorId = 0x045E,
        productId = 0x0B13,
        deviceVersion = 1,
        phys = DEFAULT_PHYS,
        descriptor = "generic",
        builtin = true,
    )

    /** 已验证：DS4 v1 精确描述符；hid-sony 会建出手柄/触摸板/体感三套 input */
    val ds4 = GamepadProfile(
        id = DS4,
        name = "Wireless Controller",
        vendorId = 0x054C,
        productId = 0x05C4,
        deviceVersion = 1,
        phys = DEFAULT_PHYS,
        descriptor = "ds4",
        builtin = true,
    )

    val presets = listOf(xbox360)
    val default = xbox360

    fun find(id: String?): GamepadProfile =
        presets.firstOrNull { it.id == id } ?: default

    fun normalizeName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(48).ifBlank { default.name }

    fun normalizePhys(raw: String): String =
        raw.trim().take(63).ifBlank { DEFAULT_PHYS }

    fun parseId(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val v = if (s.startsWith("0x", ignoreCase = true)) {
            s.substring(2).toIntOrNull(16)
        } else {
            s.toIntOrNull()
        }
        return v?.takeIf { it in 0..0xFFFF }
    }

    fun formatId(value: Int): String = "0x%04X".format(value.coerceIn(0, 0xFFFF))
}
