package com.skyfire.piano.core.play

import android.graphics.PointF
import com.skyfire.piano.core.sheet.GestureWindow

/**
 * 触摸注入后端：无障碍手势 / Shizuku·root 直注。
 *
 * 引擎只按绝对时间派发「窗口」，窗口内每个 stroke 的起止由后端自己排；
 * [dispatch] 的 onDone 决定下一窗什么时候发（手势真正跑完才发下一段，
 * 否则系统会把两次 dispatch 合并/取消）。
 */
interface TapSink {

    /** 界面上显示的后端名字，例如「无障碍」「Shizuku」 */
    val label: String

    /** 这个后端能不能发键盘事件（键盘模式要求 uinput/KeyEvent 后端） */
    val keyboardCapable: Boolean get() = false

    /**
     * @param point 取某个琴键的屏幕坐标；返回 null 表示这个键没标定，直接跳过
     * @param pressFloorMs 最短按压时长（ms），后端可以据此抬高极短的 press
     */
    fun dispatch(
        window: GestureWindow,
        point: (Int) -> PointF?,
        pressFloorMs: Int,
        onDone: (accepted: Boolean) -> Unit,
    ): Boolean

    /** 手柄模式：开始前按一下 R3（右摇杆按下），触发Sky的布局操作 */
    fun pressR3(): Boolean = false

    /** 停止时清掉后端里的残留（未完成的手势、后台进程） */
    fun release()
}
