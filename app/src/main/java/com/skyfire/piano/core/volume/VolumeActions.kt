package com.skyfire.piano.core.volume

import android.content.Context
import com.skyfire.piano.core.Playback
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.data.VolumeAction
import com.skyfire.piano.service.OverlayService
import com.skyfire.piano.service.PianoService

/**
 * 音量键动作的统一入口。
 *
 * 无障碍的 onKeyEvent 和 root/Shizuku 的 evdev 守护进程都走这里，
 * 保证两条链路执行的动作完全一致。
 */
object VolumeActions {

    fun dispatch(ctx: Context, up: Boolean) {
        val p = Prefs.get(ctx)
        perform(ctx, VolumeAction.of(if (up) p.volumeUpAction else p.volumeDownAction))
    }

    fun perform(ctx: Context, action: VolumeAction) {
        val st = Playback.state.value
        // 不能固定打无障碍引擎：shell 注入接管后 engine 是 idle 的，Playback.controller 才是当前引擎
        val c = Playback.controller
        when (action) {
            VolumeAction.NONE -> return
            VolumeAction.TOGGLE -> {
                if (c == null || (!st.playing && !st.paused)) return
                if (st.paused) c.resume() else c.pause()
            }
            VolumeAction.PAUSE -> if (c != null && st.playing) c.pause()
            VolumeAction.RESUME -> if (c != null && st.paused) c.resume()
            VolumeAction.HIDE_PANEL -> {
                PianoService.suppressLeavePause()
                OverlayService.hidePanelOnly(ctx)
            }
            // 不要求已经载入歌曲：选谱页也允许用音量键呼出
            VolumeAction.SHOW_PANEL -> {
                PianoService.suppressLeavePause()
                OverlayService.show(ctx)
            }
            VolumeAction.SPEED_UP -> c?.setSpeed((st.speed + 0.1f).coerceIn(0.1f, 3f))
            VolumeAction.SPEED_DOWN -> c?.setSpeed((st.speed - 0.1f).coerceIn(0.1f, 3f))
            VolumeAction.SPEED_RESET -> c?.setSpeed(1f)
            // 紧急停止：stop() 会走 sink.release()，shell 下同时发 X 让手指立刻抬起
            VolumeAction.STOP -> c?.stop()
        }
    }
}
