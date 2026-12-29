package com.skyfire.piano.core

import com.skyfire.piano.core.keys.KeyLayout
import com.skyfire.piano.core.sheet.Sheet
import com.skyfire.piano.core.sheet.SustainMode
import kotlinx.coroutines.flow.MutableStateFlow

data class PlayState(
    val serviceReady: Boolean = false,
    val playing: Boolean = false,
    val paused: Boolean = false,
    val title: String = "",
    val sheetPath: String = "",
    val progressMs: Long = 0L,
    val totalMs: Long = 0L,
    val speed: Float = 1f,
    val sustain: SustainMode = SustainMode.OFF,
    val favorite: Boolean = false,
    val message: String? = null,
    /** 悬浮面板用：只有手柄模式开启时才显示「布局 R3」 */
    val gamepadMode: Boolean = false,
    /** 标定保存一次就 +1，主界面据此重新读布局。 */
    val layoutVersion: Int = 0,
)

/** 界面 / 悬浮面板 / 两个演奏后端共享的状态与控制器入口。 */
object Playback {
    val state = MutableStateFlow(PlayState())

    /** 无障碍服务（PianoService）是否在线；LeaveGameWatcher 据此让位。 */
    @Volatile
    var a11yOnline: Boolean = false
        private set

    fun setA11yOnline(online: Boolean) {
        a11yOnline = online
    }

    @Volatile
    private var a11y: PianoController? = null

    @Volatile
    private var shell: PianoController? = null

    /**
     * 真正开始/暂停/续播的那个引擎。
     *
     * 只按 preferShell 取 controller 会有竞态：用户先点了播放（当时 shell 还没预热好，
     * 走的是无障碍引擎），一两秒后 shell 绑定完成，面板再点暂停就会打到 idle 的 shell
     * 引擎上 —— 看起来就是「点了暂停没反应」。记住实际接管的引擎，切换后端时再清掉。
     */
    @Volatile
    private var active: PianoController? = null

    /** true = 优先用 shell 注入（用户开了高级功能且守护进程起来了） */
    @Volatile
    var preferShell: Boolean = false
        private set

    /** 当前该走哪个后端：优先接管的引擎，否则 shell 就绪就用它，再退无障碍 */
    val controller: PianoController?
        get() = active ?: if (preferShell) shell ?: a11y else a11y

    fun markActive(c: PianoController) {
        active = c
    }

    fun clearActive(c: PianoController) {
        if (active === c) active = null
    }

    fun bindA11y(c: PianoController) {
        a11y = c
    }

    fun bindShell(c: PianoController?) {
        shell = c
        preferShell = c != null
    }

    fun unbind(c: PianoController) {
        if (a11y === c) a11y = null
        if (shell === c) {
            shell = null
            preferShell = false
        }
        clearActive(c)
    }

    fun update(block: (PlayState) -> PlayState) {
        state.value = block(state.value)
    }
}

/** 由 [com.skyfire.piano.service.play.PlaybackEngine] 实现，界面只依赖这个接口。 */
interface PianoController {
    fun play(sheet: Sheet, layout: KeyLayout, fromMs: Long = 0L)

    /** 只装谱（标题/时长归零），不动手弹 —— 面板里选完谱等用户点播放 */
    fun prepare(sheet: Sheet, layout: KeyLayout)
    fun pause()
    fun resume()
    fun stop()
    fun seek(ms: Long)
    fun setSpeed(speed: Float)
    fun setSustain(mode: SustainMode)
    fun isPlaying(): Boolean
}
