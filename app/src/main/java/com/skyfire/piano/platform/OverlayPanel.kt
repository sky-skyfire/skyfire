package com.skyfire.piano.platform

import android.content.Context

/** 悬浮面板控制入口：下层的音量键动作不直接依赖 ui.overlay.OverlayService。 */
interface OverlayPanelControl {
    fun show(ctx: Context)
    fun hidePanelOnly(ctx: Context)
}

object OverlayPanel {
    @Volatile
    var control: OverlayPanelControl? = null

    fun show(ctx: Context) {
        control?.show(ctx)
    }

    fun hidePanelOnly(ctx: Context) {
        control?.hidePanelOnly(ctx)
    }
}
