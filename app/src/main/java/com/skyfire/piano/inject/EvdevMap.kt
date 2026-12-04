package com.skyfire.piano.inject

/**
 * 屏幕坐标 ↔ 触摸屏原始坐标的换算（纯函数，能单测）。
 *
 * 触摸屏报的是「自然方向」的坐标（MuMu 是竖的 1440×2560），横屏时 InputReader
 * 会按 `rotateAndScaleAxis` 把坐标转到窗口坐标系；我们往 evdev 里写就得反过来。
 *
 * 横屏（ROTATION_90）实测三组（MuMu / event4，pointer_location 读数）：
 *   原始 (720,1280) → 屏幕 (1280,720)      ← 中心，对称看不出翻转
 *   原始 (200, 400) → 屏幕 (400,1240)      ← 下沿：X 轴翻转
 *   原始 (1200,2200)→ 屏幕 (2200,240)      ← 上沿：再次确认翻转
 * 也就是 logicalX = rawY、logicalY = maxX - rawX。
 *
 * 之前只按「交换」算，漏了 X 轴翻转，所以点越靠上下偏得越多（中间那点恰好抵消，
 * 早期用中心点试的时候就被骗过去了）。
 */
object EvdevMap {

    fun toDev(
        sx: Float,
        sy: Float,
        screenW: Int,
        screenH: Int,
        maxX: Int,
        maxY: Int,
        rotation: Int,
    ): Pair<Int, Int> {
        val w = screenW.toFloat()
        val h = screenH.toFloat()
        val vx: Float
        val vy: Float
        when (rotation) {
            1 -> {                       // 横屏（ROTATION_90）：轴互换 + X 轴翻转
                vx = maxX - sy / h * maxX
                vy = sx / w * maxY
            }
            2 -> {                       // 倒竖屏：双轴翻转
                vx = (w - sx) / w * maxX
                vy = (h - sy) / h * maxY
            }
            3 -> {                       // 反向横屏（ROTATION_270）：互换 + Y 轴翻转
                vx = sy / h * maxX
                vy = maxY - sx / w * maxY
            }
            else -> {                    // 竖屏：一一对应
                vx = sx / w * maxX
                vy = sy / h * maxY
            }
        }
        return vx.toInt().coerceIn(0, maxX) to vy.toInt().coerceIn(0, maxY)
    }
}
