package com.skyfire.piano.service.play

import android.content.Context
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.platform.TapSink
import com.skyfire.piano.core.Playback
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.shizuku.ShellTapSink

/**
 * 免无障碍的演奏后端：一个 [PlaybackEngine] + 一条 shell 注入通道。
 *
 * 守护进程拉起要一两秒（app_process 冷启动），所以在开启开关、打开悬浮窗、
 * 启动 App 时就预热，真正按播放时它已经在跑了。
 */
object ShellPlayback {

    @Volatile
    private var engine: PlaybackEngine? = null

    @Volatile
    private var sink: ShellTapSink? = null

    @Volatile
    private var starting = false

    /** 当前引擎用的注入后端（auto/shizuku/root），改了要重起 */
    @Volatile
    private var activeBackend: String = ""

    /** 当前引擎是不是键盘模式；切换键盘模式也要重起守护进程 */
    @Volatile
    private var activeKeyboard: Boolean = false

    /** 当前引擎是不是手柄模式；与键盘模式互斥 */
    @Volatile
    private var activeGamepad: Boolean = false

    /** 当前的键盘后端（uinput / uhid），换后端也要重起守护进程 */
    @Volatile
    private var activeKeyboardBackend: String = ""

    /** 当前键盘方案签名（id + 键码），改键位后也要重起守护进程 */
    @Volatile
    private var activeKeyboardProfileSig: String = ""

    /** 当前手柄身份签名；换预设/改身份也要重起守护进程 */
    @Volatile
    private var activeGamepadProfileSig: String = ""

    /** 起不来时的原因，界面直接拿去提示 */
    @Volatile
    var lastError: String? = null
        private set

    val isReady: Boolean get() = engine != null

    /** 给日志/设置页看的一句话状态 */
    val detail: String get() = sink?.detail ?: (lastError ?: "未启动")

    /**
     * 预热（幂等）。必须在主线程以外调也可以，回调在主线程外，调用方自己切。
     */
    @Synchronized
    fun warm(ctx: Context, onReady: ((Boolean) -> Unit)? = null) {
        val pref = Prefs.get(ctx).injectBackend
        val keyboard = Prefs.get(ctx).keyboardMode
        val gamepad = Prefs.get(ctx).gamepadMode
        val keyboardBackend = Prefs.get(ctx).keyboardBackend
        val profile = Prefs.get(ctx).activeKeyboardProfile()
        val profileSig = profile.id + ":" + profile.bindings.joinToString(",") {
            "${it.androidCode}/${it.linuxCode}/${it.hidUsage}"
        }
        val gpProfile = Prefs.get(ctx).activeGamepadProfile
        val gpSkipBack = Prefs.get(ctx).gamepadSkipBack
        val gpMapping = Prefs.get(ctx).activeGamepadMapping
        val gpSig = "${gpProfile.id}:${gpProfile.name}:${gpProfile.vendorId}:${gpProfile.productId}:" +
            "${gpProfile.deviceVersion}:${gpProfile.phys}:${gpProfile.descriptor}:$gpSkipBack:" +
            com.skyfire.piano.core.keys.GamepadMap.encode(gpMapping)
        if (engine != null && activeBackend == pref && activeKeyboard == keyboard &&
            activeGamepad == gamepad &&
            activeKeyboardBackend == keyboardBackend && activeKeyboardProfileSig == profileSig &&
            activeGamepadProfileSig == gpSig
        ) {
            onReady?.invoke(true)
            return
        }
        if (engine != null &&
            (activeBackend != pref || activeKeyboard != keyboard || activeGamepad != gamepad ||
                activeKeyboardBackend != keyboardBackend || activeKeyboardProfileSig != profileSig ||
                activeGamepadProfileSig != gpSig)
        ) {
            // 换了注入后端 / 键盘模式 / 键盘后端 / 键盘方案 / 手柄身份：先把旧的收掉
            shutdown()
        }
        if (starting) return
        starting = true
        val app = ctx.applicationContext
        Thread({
            val s = ShellTapSink(app, pref, keyboard, keyboardBackend, profile, gamepad, gpProfile, gpSkipBack, gpMapping)
            val ok = runCatching { s.start() }.getOrDefault(false)
            synchronized(this) {
                starting = false
                if (ok) {
                    val e = PlaybackEngine(app, s, Prefs.get(app))
                    e.start()
                    sink = s
                    engine = e
                    activeBackend = pref
                    activeKeyboard = keyboard
                    activeGamepad = gamepad
                    activeKeyboardBackend = keyboardBackend
                    activeKeyboardProfileSig = profileSig
                    activeGamepadProfileSig = gpSig
                    lastError = null
                    Playback.bindShell(e)
                    LeaveGameWatcher.start(app)
                    Logx.log("注入", "shell backend ready: ${s.detail}")
                } else {
                    // 先记原因再收尾：shutdown() 会把 detail 改成「已停止」
                    val why = s.detail
                    lastError = why
                    runCatching { s.shutdown() }
                    Playback.bindShell(null)
                    Logx.log("注入", "shell backend failed: $why")
                }
            }
            onReady?.invoke(ok)
        }, "skyfire-shell-warm").start()
    }

    /** 屏幕方向/尺寸变化：根注入的引擎不挂在 AccessibilityService 上，需要显式通知。 */
    fun onDisplayChanged() {
        engine?.onDisplayChanged()
    }

    /** 手动发一次长按 R3，循环光遇的布局方案；给悬浮面板的「布局」按钮用。 */
    @Synchronized
    fun pressLayoutR3(): Boolean {
        val s = sink
        if (s == null) {
            Logx.log("手柄", "R3：注入通道未启动")
            return false
        }
        val ok = runCatching { s.pressR3() }.getOrDefault(false)
        Logx.log("手柄", "R3：sink=${s.detail} ok=$ok")
        return ok
    }

    /** 关掉后端（用户关开关 / 退出时） */
    @Synchronized
    fun shutdown() {
        LeaveGameWatcher.stop()
        val e = engine
        val s = sink
        engine = null
        sink = null
        Playback.bindShell(null)
        runCatching { e?.shutdown() }
        // PlaybackEngine.shutdown 只 release 通道；这里要把 app_process 守护进程也收掉，
        // 否则每次换后端/方案都会多一个 Skyfire Keyboard 设备
        runCatching { s?.shutdown() }
        Logx.log("注入", "shell backend stopped")
    }
}
