package com.skyfire.piano.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.service.VolumeActions
import com.skyfire.piano.service.VolumeKeyDaemon
import com.skyfire.piano.core.PianoController
import com.skyfire.piano.core.Playback
import com.skyfire.piano.core.PlayState
import com.skyfire.piano.core.keys.KeyLayout
import com.skyfire.piano.service.play.A11ySink
import com.skyfire.piano.service.play.GameDetect
import com.skyfire.piano.service.play.PlaybackEngine
import com.skyfire.piano.core.sheet.Sheet
import com.skyfire.piano.core.sheet.SustainMode
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.data.VolumeAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * 演奏服务（无障碍）：时间轴与注入逻辑都在 [PlaybackEngine] 里，
 * 这里只负责无障碍特有的三件事 ——
 * 1. 提供 dispatchGesture 的宿主（[A11ySink]）
 * 2. 监听窗口切换做「离开游戏自动暂停」
 * 3. 音量键暂停/继续
 */
class PianoService : AccessibilityService(), PianoController {

    private var engine: PlaybackEngine? = null
    private var pausedByLeave = false
    private var inGameSeen = false
    private var lastPackage: String? = null
    private var targetPackage: String? = null
    private val main = Handler(Looper.getMainLooper())
    private var leaveCheck: Runnable? = null
    private var stateScope: CoroutineScope? = null
    private var wasPlaying = false

    private val prefs get() = Prefs.get(this)

    override fun onServiceConnected() {
        super.onServiceConnected()
        Logx.init(this)
        instance = this
        Playback.setA11yOnline(true)
        engine = PlaybackEngine(this, A11ySink(this), prefs).also { it.start() }
        Playback.bindA11y(this)
        stateScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob()).also { s ->
            s.launch {
                Playback.state.collect { st ->
                    // shell 后端开始播放时不一定有游戏窗口事件；目标包名取用户
                    // 手动选择/上次学习的包名，没有目标时等第一次前台事件再定格。
                    if (st.playing && !wasPlaying) {
                        targetPackage = prefs.gamePackage.ifBlank { null }
                        inGameSeen = false
                        lastPackage = null
                    }
                    wasPlaying = st.playing
                }
            }
        }
        Logx.log("演奏", "connected")
        runCatching { VolumeKeyDaemon.reconfigure(this) }
        // 某些 ROM 只读 XML 的 flag 不生效，运行时再显式请求一次键盘过滤
        runCatching {
            serviceInfo = serviceInfo.apply {
                flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            }
            Logx.log("演奏", "request filter keys, flags=${serviceInfo.flags}")
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    override fun onInterrupt() {
        // 隐藏/显示悬浮窗会触发窗口切换；这类自家动作不算打断。
        if (SystemClock.uptimeMillis() < ignoreWindowsUntil) return
        // 真正的外部打断：正在播时只暂停，保留谱面，用户切回游戏仍可继续。
        if (Playback.state.value.playing) Playback.controller?.pause() else stop()
    }

    private fun teardown() {
        cancelLeaveCheck()
        stateScope?.cancel()
        stateScope = null
        instance = null
        Playback.setA11yOnline(false)
        targetPackage = null
        Playback.unbind(this)
        engine?.shutdown()
        engine = null
        if (Playback.controller == null && PianoService.instance == null) {
            Playback.update { PlayState(serviceReady = false) }
        }
    }

    // ---------------- 全部转发给引擎 ----------------

    override fun play(sheet: Sheet, layout: KeyLayout, fromMs: Long) {
        targetPackage = prefs.gamePackage.ifBlank { null }
        inGameSeen = false
        lastPackage = null
        engine?.play(sheet, layout, fromMs)
    }

    override fun prepare(sheet: Sheet, layout: KeyLayout) {
        engine?.prepare(sheet, layout)
    }

    override fun pause() {
        engine?.pause()
    }

    override fun resume() {
        engine?.resume()
    }

    override fun stop() {
        engine?.stop()
    }

    override fun seek(ms: Long) {
        engine?.seek(ms)
    }

    override fun setSpeed(speed: Float) {
        engine?.setSpeed(speed)
    }

    override fun setSustain(mode: SustainMode) {
        engine?.setSustain(mode)
    }

    override fun isPlaying(): Boolean = engine?.isPlaying() == true

    /**
     * 横竖屏切换：键位坐标原本是按当时的分辨率缩放的，屏幕一换就不准了。
     * 引擎里用原始布局按新尺寸重算，正在放的话从当前位置续播。
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        engine?.onDisplayChanged()
        com.skyfire.piano.service.play.ShellPlayback.onDisplayChanged()
    }

    // ---------------- 无障碍回调 ----------------

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        // 目标已经定格后，回到 Skyfire 自己也算离开；目标还没定格时忽略自家窗口，
        // 避免从播放页点开始、游戏还没启动的两秒内误停。
        if (GameDetect.isIgnored(this, pkg) && (pkg != packageName || targetPackage == null)) {
            cancelLeaveCheck()
            return
        }
        if (pkg == lastPackage) return
        lastPackage = pkg
        // 引擎可能已经切到 shell 注入；防误触也要打到真正接管的那个引擎，
        // 否则只暂停了 idle 的无障碍引擎，面板上看起来「暂停没生效」。
        val c = Playback.controller ?: return
        val playing = c.isPlaying() || Playback.state.value.playing
        if (prefs.leaveGameAction == "off" || !(playing || Playback.state.value.paused)) return
        val action = prefs.leaveGameAction
        val target = targetPackage
        if (target != null && pkg == target) {
            cancelLeaveCheck()
            inGameSeen = true
            if (pausedByLeave && action == "pause") {
                pausedByLeave = false
                c.resume()
                Logx.log("演奏", "back to game -> resume")
            }
            return
        }
        if (target == null) {
            // 第一次看到的用户安装游戏：定格为本场目标；没有目标前不暂停。
            if (!GameDetect.isHome(this, pkg) &&
                (GameDetect.isCandidateGame(this, pkg) || GameDetect.isGame(this, pkg, prefs.gamePackage))
            ) {
                targetPackage = pkg
                inGameSeen = true
                if (prefs.gamePackage.isBlank()) {
                    prefs.gamePackage = pkg
                    Logx.log("演奏", "learned game package: $pkg")
                }
            }
            return
        }
        if (!inGameSeen) return
        if (playing) {
            // 音量面板、系统设置、权限弹窗等瞬时窗口不算「离开游戏」。
            // 真正的离开延迟 900ms 再确认，避免隐藏悬浮窗/按音量键时误暂停。
            scheduleLeaveCheck()
        }
    }

    private fun scheduleLeaveCheck() {
        cancelLeaveCheck()
        val task = Runnable {
            leaveCheck = null
            val st = Playback.state.value
            if (!st.playing && !st.paused) return@Runnable
            val pkg = lastPackage ?: return@Runnable
            if (GameDetect.isIgnored(this, pkg) && pkg != packageName) return@Runnable
            val target = targetPackage ?: return@Runnable
            if (pkg == target) return@Runnable
            val c = Playback.controller ?: return@Runnable
            when (prefs.leaveGameAction) {
                "off" -> return@Runnable
                "stop" -> {
                    pausedByLeave = false
                    c.stop()
                    Playback.update { it.copy(message = "离开游戏，已停止") }
                    Logx.log("演奏", "leave game -> stop ($pkg)")
                }
                else -> {
                    pausedByLeave = true
                    c.pause()
                    Playback.update { it.copy(message = "离开游戏，已暂停（切回游戏自动继续）") }
                    Logx.log("演奏", "leave game -> pause ($pkg)")
                }
            }
        }
        leaveCheck = task
        main.postDelayed(task, 900L)
    }

    private fun cancelLeaveCheck() {
        leaveCheck?.let { main.removeCallbacks(it) }
        leaveCheck = null
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        event ?: return false
        if (!prefs.volumeKeysEnabled) return false
        val action = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> VolumeAction.of(prefs.volumeUpAction)
            KeyEvent.KEYCODE_VOLUME_DOWN -> VolumeAction.of(prefs.volumeDownAction)
            else -> return false
        }
        if (action == VolumeAction.NONE) return false
        // root / Shizuku 守护进程接管时，无障碍这边让路：不执行动作，也不吞事件，
        // 「放行」模式下系统音量照常变化；抓取了设备时根本收不到这个 KeyEvent。
        if (VolumeKeyDaemon.active) return false
        // 按住音量键会连发 DOWN：只执行一次，后续事件吞掉，别让动作疯狂切换
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return true
        VolumeActions.perform(this, action)
        return true
    }

    companion object {
        val SKY_PACKAGES = GameDetect.SKY_PACKAGES

        /** 系统窗口/输入法/启动器不算离开游戏；实际判断在 [GameDetect]。 */
        val IGNORED_PACKAGES = GameDetect.IGNORED_PACKAGES

        @Volatile
        private var ignoreWindowsUntil = 0L

        /** 隐藏/显示悬浮窗会带来窗口切换事件；短时间内不要当成「离开游戏」。 */
        fun suppressLeavePause(ms: Long = 1500L) {
            ignoreWindowsUntil = SystemClock.uptimeMillis() + ms
        }

        @Volatile
        var instance: PianoService? = null
            private set
    }
}
