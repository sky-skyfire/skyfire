package com.skyfire.piano.data

/** 演奏时音量上/下键各自可以执行的动作。 */
enum class VolumeAction(val id: String, val label: String) {
    NONE("none", "不拦截（系统音量）"),
    TOGGLE("toggle", "播放 / 暂停"),
    PAUSE("pause", "暂停"),
    RESUME("resume", "继续"),
    HIDE_PANEL("hide_panel", "隐藏悬浮窗"),
    SHOW_PANEL("show_panel", "显示悬浮窗"),
    SPEED_UP("speed_up", "倍速 +0.1×"),
    SPEED_DOWN("speed_down", "倍速 -0.1×"),
    SPEED_RESET("speed_reset", "复位 1.0×"),
    STOP("stop", "停止并释放"),
    ;

    companion object {
        fun of(id: String?): VolumeAction = entries.firstOrNull { it.id == id } ?: NONE
    }
}
