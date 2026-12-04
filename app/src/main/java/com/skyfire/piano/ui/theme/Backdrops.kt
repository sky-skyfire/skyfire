package com.skyfire.piano.ui.theme

/**
 * 全局背景预设。
 *
 * 参考 SukiSU-Nova 的外观叠层：不引入图片资源，用几组渐变色就能把「纯色底」变成有层次
 * 的背景；用户也可以用自己的相册图片。颜色都取低饱和，保证前景文字和卡片仍然清楚。
 */
data class BackdropPreset(
    val id: String,
    val label: String,
    /** 从上到下的渐变颜色（ARGB） */
    val colors: List<Long>,
)

object Backdrops {

    val presets: List<BackdropPreset> = listOf(
        BackdropPreset("aurora", "极光", listOf(0xFF0E3B4A, 0xFF14496B, 0xFF2A1B57)),
        BackdropPreset("dusk", "暮色", listOf(0xFF3A2440, 0xFF6B3346, 0xFFA45A3A)),
        BackdropPreset("moss", "苔原", listOf(0xFF1F3A2E, 0xFF2F5D45, 0xFF6B7A3A)),
        BackdropPreset("ocean", "深海", listOf(0xFF0A2540, 0xFF123B5E, 0xFF1B5A73)),
        BackdropPreset("sakura", "樱", listOf(0xFF6E3A4E, 0xFFA45A6E, 0xFFD9A0A8)),
        BackdropPreset("ash", "烟灰", listOf(0xFF232323, 0xFF3A3A3C, 0xFF5A5A5E)),
    )

    fun byId(id: String): BackdropPreset? = presets.firstOrNull { it.id == id }

    /** 模糊滑杆 0..1 → dp；集中在这里夹值，界面和绘制共用同一套换算。 */
    fun blurDp(value: Float): Float = value.coerceIn(0f, 1f) * 36f

    /** 遮罩透明度 0..1 → 0..0.72，留一点底色，别把背景完全盖死。 */
    fun veilAlpha(value: Float): Float = value.coerceIn(0f, 1f) * 0.72f
}
