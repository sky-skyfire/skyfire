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
     * 能不能把所有事件按绝对时间一次性交给后端自己排。
     * 无障碍手势一次只能派发一个，必须 false；shell/root 守护进程为 true。
     */
    val supportsAbsolute: Boolean get() = false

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

    /**
     * 绝对时间轴：events 已按时间升序，后端自己把每个 stroke 展开成 down/up，
     * 不再等上一窗结束。默认不支持的后端返回 false，引擎会退回 [dispatch]。
     */
    fun dispatchAbsolute(
        events: List<com.skyfire.piano.core.sheet.PressEvent>,
        point: (Int) -> PointF?,
        pressFloorMs: Int,
        onDone: (accepted: Boolean) -> Unit,
    ): Boolean = false

    /** 手柄模式：开始前按一下 R3（右摇杆按下），触发光遇的布局操作 */
    fun pressR3(): Boolean = false

    /** 停止时清掉后端里的残留（未完成的手势、后台进程） */
    fun release()
}
