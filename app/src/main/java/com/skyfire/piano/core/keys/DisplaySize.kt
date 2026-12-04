package com.skyfire.piano.core.keys

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.view.Display

/**
 * 「当前显示尺寸」的唯一来源。
 *
 * `resources.displayMetrics` 在 Service/Application 上下文里可能是**启动那一刻**的配置：
 * 竖屏起的服务、横屏的游戏来用，宽高就是反的，按它缩放键位会整体偏一大截。
 * 这里统一走 DisplayManager 的默认显示 + 当前 rotation。
 */
object DisplaySize {

    fun of(ctx: Context): Point {
        val p = Point()
        val d = runCatching {
            (ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
                .getDisplay(Display.DEFAULT_DISPLAY)
        }.getOrNull()
        if (d != null) {
            runCatching {
                @Suppress("DEPRECATION")
                d.getRealSize(p)
            }
            val rot = runCatching { d.rotation }.getOrDefault(android.view.Surface.ROTATION_0)
            // 有些机型 getRealSize 永远给「自然方向」，横屏时自己换过来
            if (rot % 2 == 1 && p.x < p.y) {
                val t = p.x
                p.x = p.y
                p.y = t
            }
        }
        if (p.x <= 0 || p.y <= 0) {
            val m = ctx.resources.displayMetrics
            p.set(m.widthPixels, m.heightPixels)
        }
        return p
    }
}
