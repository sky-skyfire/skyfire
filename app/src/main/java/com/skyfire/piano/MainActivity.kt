package com.skyfire.piano

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.skyfire.piano.platform.A11y
import com.skyfire.piano.core.A11yToggle
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.service.play.GameDetect
import com.skyfire.piano.service.VolumeKeyDaemon
import com.skyfire.piano.core.Playback
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.data.SongInfo
import com.skyfire.piano.ui.overlay.OverlayService
import com.skyfire.piano.shizuku.ShellAccess
import com.skyfire.piano.ui.AppBackendHint
import com.skyfire.piano.ui.MainScreen
import com.skyfire.piano.ui.MainState
import com.skyfire.piano.ui.DisclaimerDialog
import com.skyfire.piano.ui.ProbeScreen
import com.skyfire.piano.ui.theme.SkyTheme
import com.skyfire.piano.ui.TapProbe
import com.skyfire.piano.ui.theme.skyIsDark
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_REFRESH_LIBRARY = "refresh_library"
    }


    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var state: MainState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Logx.init(this)
        VolumeKeyDaemon.onUserNote = { msg -> VolumeKeyDaemon.toast(applicationContext, msg) }
        VolumeKeyDaemon.reconfigure(this)
        state = MainState(applicationContext)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setContent {
            val config = state.themeConfig()
            SkyTheme(config) {
                ApplySystemBars(dark = skyIsDark(state.theme))
                if (config.engine == com.skyfire.piano.ui.theme.ThemeEngine.COUI) {
                    // COUI 的菜单/弹窗材质需要一张窗口级背景源；只在这一套引擎下录。
                    com.itos.coui.menu.ProvideCouiMenuBackdrop { modifier ->
                        Box(Modifier.fillMaxSize().then(modifier)) { App(state) }
                    }
                } else {
                    App(state)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_REFRESH_LIBRARY, false) && ::state.isInitialized) {
            scope.launch {
                state.refreshSongs()
                state.refreshBad()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        runCatching { VolumeKeyDaemon.reconfigure(this) }
        if (::state.isInitialized) {
            val hadAllFiles = state.allFiles
            state.refreshPermissions()
            // 刚从系统设置里拿到「全部文件访问」：之前扫出来的 EACCES 失败条目
            // 还在索引里，自动重扫一次，别让用户以为曲库真的只剩几首。
            if (!hadAllFiles && state.allFiles) {
                scope.launch {
                    state.refreshSongs()
                    state.refreshBad()
                }
            }
            // 自己的界面在前台时不需要悬浮面板挡着；只要服务还在，播放/选谱都继续
            if (OverlayService.instance != null) OverlayService.hidePanelOnly(this)
        }
    }

    override fun onStop() {
        super.onStop()
        // 离开 App 时恢复最小悬浮窗；面板展开留给用户自己点小球
        if (!isFinishing && !isChangingConfigurations && ::state.isInitialized &&
            OverlayService.instance != null
        ) {
            OverlayService.showBubbleOnly(this)
        }
        // 升级后组件状态可能被重置；退到后台时补一次，避免在前台动 alias 被杀
        runCatching {
            val prefs = com.skyfire.piano.data.Prefs.get(this)
            com.skyfire.piano.platform.LauncherIcons.applyIfNeeded(
                this,
                com.skyfire.piano.platform.LauncherIcons.find(prefs.appIcon),
                prefs.appIconDynamic,
            )
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    @Composable
    private fun ApplySystemBars(dark: Boolean) {
        LaunchedEffect(dark) {
            val c = WindowInsetsControllerCompat(window, window.decorView)
            c.isAppearanceLightStatusBars = !dark
            c.isAppearanceLightNavigationBars = !dark
            WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        }
    }

    @Composable
    private fun App(state: MainState) {
        LaunchedEffect(Unit) {
            // backend() 会真的 exec 一次 `su`，在带 root 弹窗的机器上可能卡住，必须离开主线程
            val backend = withContext(Dispatchers.IO) { ShellAccess.backend() }
            AppBackendHint.update(backend)
            withContext(Dispatchers.IO) { state.refreshBackends() }
            // 高级功能开着（或键盘模式）就先把注入进程拉起来，别等按播放那一刻
            if ((state.prefs.shellTap || state.prefs.keyboardMode || state.prefs.gamepadMode) && backend != "none") {
                com.skyfire.piano.service.play.ShellPlayback.warm(this@MainActivity)
            }
            state.refreshSongs()
            state.refreshBad()
        }
        val playState by Playback.state.collectAsState()
        LaunchedEffect(playState.layoutVersion) { state.layoutRev = playState.layoutVersion }
        LaunchedEffect(state.gamepadMode) {
            Playback.update { it.copy(gamepadMode = state.gamepadMode) }
        }
        // 权限可能在系统设置里被改，回到前台后持续对一下状态；Settings/A11y 都是 binder 调用，别堵主线程
        LaunchedEffect(Unit) {
            while (true) {
                withContext(Dispatchers.IO) { state.refreshPermissions() }
                delay(1500)
            }
        }
        LaunchedEffect(state.message) {
            if (state.message != null) {
                delay(2800)
                state.message = null
            }
        }

        var showDisclaimer by remember { mutableStateOf(!state.prefs.disclaimerAccepted) }
        if (showDisclaimer) {
            DisclaimerDialog(onAccept = {
                state.prefs.disclaimerAccepted = true
                showDisclaimer = false
            })
        }

        if (state.probe) {
            BackHandler { state.probe = false }
            ProbeScreen(
                calibrated = state.layoutComplete,
                playing = playState.playing,
                onBack = { state.probe = false; TapProbe.reset() },
                onCalibrate = { startCalibration(stayInApp = true) },
                onPlayTest = { playTestScale() },
            )
            return
        }

        // 单曲页/谱面预览现在是 NavDisplay 的标准二级页，预测性返回由 NavDisplay 接。
        // 这里只保留「主界面切到收藏/设置」的 tab 返回：它不在 NavDisplay 栈里。
        var overlayBack by remember { mutableFloatStateOf(0f) }
        val tabBackActive = state.tab != 0 && state.sub == null
        if (tabBackActive && Build.VERSION.SDK_INT >= 34) {
            androidx.compose.runtime.DisposableEffect(tabBackActive) {
                val dispatcher = window.onBackInvokedDispatcher
                val callback = object : android.window.OnBackAnimationCallback {
                    override fun onBackStarted(backEvent: android.window.BackEvent) {
                        overlayBack = 0f
                    }
                    override fun onBackProgressed(backEvent: android.window.BackEvent) {
                        overlayBack = backEvent.progress.coerceIn(0f, 1f)
                    }
                    override fun onBackCancelled() {
                        overlayBack = 0f
                    }
                    override fun onBackInvoked() {
                        overlayBack = 0f
                        state.tab = 0
                    }
                }
                dispatcher.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                    callback,
                )
                onDispose {
                    dispatcher.unregisterOnBackInvokedCallback(callback)
                }
            }
        }

        // Android 14+ 由上面的平台动画回调接；这里只给旧系统兜底。
        BackHandler(enabled = Build.VERSION.SDK_INT < 34 && tabBackActive) { state.tab = 0 }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = if (tabBackActive) overlayBack.coerceIn(0f, 1f) else 0f
                    scaleX = 1f - 0.06f * p
                    scaleY = 1f - 0.06f * p
                    translationX = -size.width * 0.04f * p
                    alpha = 1f - 0.18f * p
                },
        ) {
            MainScreen(
                state = state,
                onToggleA11y = { toggleService() },
                onCalibrate = { startCalibration() },
                onRequestOverlay = { requestOverlay() },
                onOpenPanel = { OverlayService.show(this@MainActivity) },
                onOpenSong = { state.openSong(it) },
                onPlayOpened = { state.opened?.let { startOrCheck(it) } },
                onOpenFileAccess = { requestAllFiles() },
                onOpenFolder = { scope.launch { state.refreshSongs() } },
                onOpenProbe = { state.probe = true; TapProbe.reset() },
                onShellTapChange = { on -> setShellTap(on) },
                onInputModeChange = { mode -> setInputMode(mode) },
                onKeyboardBackendChange = { b -> setKeyboardBackend(b) },
                onKeyboardProfileChanged = { restartKeyboardIfNeeded() },
                onInjectBackendChange = { b -> setInjectBackend(b) },
                onHumanizeChange = { on -> setHumanize(on) },
            )
            MessageBar(state)
        }
    }

    @Composable
    private fun MessageBar(state: MainState) {
        val msg = state.message ?: return
        Box(Modifier.fillMaxSize().padding(bottom = 30.dp)) {
            // 轻量提示条：不用 Snackbar，避免和 Miuix 的 popup host 抢层级
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp),
                cornerRadius = 14.dp,
                colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surface),
            ) {
                Text(
                    text = msg,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }

    // ---------------- 动作 ----------------

    /** 演奏服务那一行：走 shell 注入时不该去动无障碍开关 */
    private fun toggleService() {
        if (state.shellMode) {
            state.toast("正在检查 ${state.privilegedLabel}…")
            com.skyfire.piano.service.play.ShellPlayback.warm(this) { ok ->
                runOnUiThread {
                    state.refreshPermissions()
                    state.toast(
                        if (ok) "${state.privilegedLabel}已就绪：${com.skyfire.piano.service.play.ShellPlayback.detail}"
                        else "注入进程起不来：${com.skyfire.piano.service.play.ShellPlayback.lastError}"
                    )
                }
            }
            return
        }
        toggleA11y()
    }

    /** 拟人化开关：下次播放生效（引擎在 restart 时读 prefs） */
    private fun setHumanize(on: Boolean) {
        state.humanize = on
        state.prefs.humanize = on
        state.toast(if (on) "已开启拟人化：节奏和落点会有细微抖动" else "已关闭拟人化：精确对齐")
    }

    /** 换注入后端（auto / shizuku / root）：重起守护进程 */
    private fun setInjectBackend(backend: String) {
        state.injectBackend = backend
        state.prefs.injectBackend = backend
        state.toast(
            when (backend) {
                "shizuku" -> "注入方式：Shizuku"
                "root" -> "注入方式：root（优先 evdev 直写）"
                else -> "注入方式：自动"
            }
        )
        if (!state.shellTap) return
        com.skyfire.piano.service.play.ShellPlayback.shutdown()
        com.skyfire.piano.service.play.ShellPlayback.warm(this) { ok ->
            runOnUiThread {
                scope.launch {
                    withContext(Dispatchers.IO) { state.refreshBackends() }
                    state.toast(
                        if (ok) "已切换：" + com.skyfire.piano.service.play.ShellPlayback.detail
                        else "切换失败：" + com.skyfire.piano.service.play.ShellPlayback.lastError
                    )
                }
            }
        }
    }

    /** 高级开关：开 = 拉起 app_process 守护进程，关 = 收掉并回到无障碍 */
    private fun setShellTap(on: Boolean) {
        if (!on) {
            // 关掉特权触摸时，键盘/手柄模式也不能继续挂着
            if (state.keyMode) {
                state.keyboardMode = false
                state.gamepadMode = false
                state.prefs.setInputMode("touch")
            }
        }
        state.shellTap = on
        state.prefs.shellTap = on
        if (on) {
            state.toast("正在启动注入进程…")
            com.skyfire.piano.service.play.ShellPlayback.warm(this) { ok ->
                runOnUiThread {
                    state.refreshPermissions()
                    state.toast(
                        if (ok) "${state.privilegedLabel}已就绪，可以不开无障碍"
                        else "起不来：${com.skyfire.piano.service.play.ShellPlayback.lastError}"
                    )
                }
            }
        } else {
            com.skyfire.piano.service.play.ShellPlayback.shutdown()
            state.refreshPermissions()
            state.toast("已关闭${state.privilegedLabel}，回到无障碍手势")
        }
    }

    /** 演奏方式：触摸 / 键盘 / 手柄；后两者都自动开特权后端 */
    private fun setInputMode(mode: String) {
        val target = when (mode) {
            "keyboard", "gamepad" -> mode
            else -> "touch"
        }
        if (target == "keyboard" && !state.anyBackend) {
            state.toast("键盘模式需要 Shizuku 或 root")
            return
        }
        if (target == "gamepad" && !state.gamepadVisible) {
            state.toast("手柄模式默认隐藏；先在调试页打开")
            return
        }
        if (target == "gamepad" && !state.anyBackend) {
            state.toast("手柄模式需要 Shizuku 或 root")
            return
        }
        if (target == state.inputMode) return

        state.keyboardMode = target == "keyboard"
        state.gamepadMode = target == "gamepad"
        state.prefs.setInputMode(target)
        com.skyfire.piano.core.Playback.update {
            it.copy(gamepadMode = state.gamepadMode)
        }
        if (target != "touch") {
            state.shellTap = true
            state.prefs.shellTap = true
        }
        state.toast(
            when (target) {
                "keyboard" -> "正在启动虚拟键盘…"
                "gamepad" -> "正在启动虚拟手柄…"
                else -> "正在切回触摸注入…"
            }
        )
        com.skyfire.piano.service.play.ShellPlayback.shutdown()
        if (target != "touch" || state.shellTap) {
            com.skyfire.piano.service.play.ShellPlayback.warm(this) { ok ->
                runOnUiThread {
                    state.refreshPermissions()
                    state.shellDetail = com.skyfire.piano.service.play.ShellPlayback.detail
                    if (!ok && target != "touch") {
                        // 起不来就退回触摸，别留下「开关亮着、设备没有」的假状态
                        state.keyboardMode = false
                        state.gamepadMode = false
                        state.prefs.setInputMode("touch")
                        com.skyfire.piano.core.Playback.update {
                            it.copy(gamepadMode = false)
                        }
                        com.skyfire.piano.service.play.ShellPlayback.shutdown()
                        state.toast(
                            (if (target == "gamepad") "手柄模式起不来：" else "键盘模式起不来：") +
                                (com.skyfire.piano.service.play.ShellPlayback.lastError ?: "未知错误") +
                                "，已退回触摸",
                        )
                    } else {
                        state.toast(
                            when (target) {
                                "keyboard" -> "键盘模式已就绪："
                                "gamepad" -> "手柄模式已就绪："
                                else -> "已切回触摸注入："
                            } + com.skyfire.piano.service.play.ShellPlayback.detail,
                        )
                    }
                }
            }
        }
    }

    private fun restartKeyboardIfNeeded() {
        if (!state.keyboardMode) return
        state.toast("正在应用键盘方案…")
        com.skyfire.piano.service.play.ShellPlayback.shutdown()
        com.skyfire.piano.service.play.ShellPlayback.warm(this) { ok ->
            runOnUiThread {
                state.refreshPermissions()
                state.shellDetail = com.skyfire.piano.service.play.ShellPlayback.detail
                state.toast(
                    if (ok) "键盘方案已生效：" + com.skyfire.piano.service.play.ShellPlayback.detail
                    else "键盘方案启动失败：" + com.skyfire.piano.service.play.ShellPlayback.lastError
                )
            }
        }
    }

    private fun setKeyboardBackend(backend: String) {
        val normalized = if (backend == "uhid") "uhid" else "uinput"
        if (state.keyboardBackend == normalized) return
        state.keyboardBackend = normalized
        state.prefs.keyboardBackend = normalized
        if (!state.keyboardMode) {
            state.toast("键盘后端：${if (normalized == "uhid") "UHID" else "uinput"}（下次开启生效）")
            return
        }
        state.toast("正在切换键盘后端…")
        com.skyfire.piano.service.play.ShellPlayback.shutdown()
        com.skyfire.piano.service.play.ShellPlayback.warm(this) { ok ->
            runOnUiThread {
                state.refreshPermissions()
                state.shellDetail = com.skyfire.piano.service.play.ShellPlayback.detail
                state.toast(
                    if (ok) "键盘后端已切换：" + com.skyfire.piano.service.play.ShellPlayback.detail
                    else "键盘后端起不来：" + com.skyfire.piano.service.play.ShellPlayback.lastError
                )
            }
        }
    }

    private fun toggleA11y() {
        // 没有任何特权后端时不去起 su / 等失败：直接把用户送到系统无障碍开关页
        // （Shizuku 活着但还没授权的情况仍走下面的授权流程）
        if (!state.anyBackend && !ShellAccess.isShizukuAlive()) {
            Logx.log("界面", "toggleA11y no backend -> accessibility settings")
            state.toast("没有可用的 Shizuku / root，正在打开系统无障碍设置…")
            A11y.openSettings(this)
            return
        }
        scope.launch {
            val comp = A11y.component(this@MainActivity)
            val enabledInSettings = A11y.isEnabled(this@MainActivity) ||
                A11yToggle.isEnabled(runCatching { ShellAccess.readEnabledServices() }.getOrDefault(""), comp)
            val connected = com.skyfire.piano.service.PianoService.instance != null
            // 设置里已启用但服务没绑上（被系统杀掉/刚升级）：先关再开，等于强制重连
            if (enabledInSettings && !connected) {
                state.busy = true
                val r = withContext(Dispatchers.IO) {
                    ShellAccess.setEnabled(comp, false)
                    Thread.sleep(250)
                    ShellAccess.setEnabled(comp, true)
                }
                state.busy = false
                state.refreshPermissions()
                if (r.ok) {
                    state.toast("已强制重连演奏服务")
                } else {
                    state.toast("没有 shell 后端，请在系统设置里把本服务关掉再打开一次")
                    A11y.openSettings(this@MainActivity)
                }
                return@launch
            }
            val target = !enabledInSettings
            // 有 root 时直接用 root，不再打扰 Shizuku：Stellr 双 server 会把授权结果
            // 发给另一个进程，应用侧收不到，反复申请只会一直弹窗/刷 toast。
            if (target && !state.rootOk && ShellAccess.isShizukuAlive() &&
                !ShellAccess.hasShizukuPermission()
            ) {
                when (val req = ShellAccess.requestShizukuPermission()) {
                    ShellAccess.ShizukuRequestResult.REQUESTED -> {
                        state.toast("已向 Shizuku 申请授权，等待结果…")
                        val granted = withContext(Dispatchers.IO) {
                            ShellAccess.awaitShizukuPermission(2500L)
                        }
                        withContext(Dispatchers.IO) { state.refreshBackends() }
                        Logx.log("界面", "shizuku request granted=$granted root=${state.rootOk}")
                        if (!granted) {
                            state.toast("Shizuku 没有回传授权结果，改用可用后端")
                        }
                    }
                    ShellAccess.ShizukuRequestResult.COOLDOWN -> {
                        state.toast("刚刚已经申请过；如仍无结果，请重启 Stellr 或改用 root")
                    }
                    else -> Logx.log("界面", "shizuku request skipped: $req root=${state.rootOk}")
                }
            }
            state.busy = true
            val result = withContext(Dispatchers.IO) { ShellAccess.setEnabled(comp, target) }
            state.busy = false
            state.refreshPermissions()
            if (result.ok) {
                state.toast(if (target) "已通过 ${result.backend} 开启演奏服务" else "已关闭演奏服务")
            } else {
                state.toast("没有可用的 shell 后端，正在打开系统设置…")
                A11y.openSettings(this@MainActivity)
            }
            Logx.log("界面", "toggleA11y target=$target result=$result")
        }
    }

    private fun startCalibration(stayInApp: Boolean = false) {
        if (state.keyMode) {
            state.toast(if (state.gamepadMode) "手柄模式不需要标定琴键" else "键盘模式不需要标定琴键")
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            requestOverlay()
            state.toast("先授予悬浮窗权限，再回来标定")
            return
        }
        OverlayService.calibrate(
            this,
            state.prefs.keyRows,
            keyCount = state.prefs.touchKeyCount(),
            cols = state.prefs.touchCols(),
            quiet = stayInApp,
        )
        state.toast("按顺序点 ${state.prefs.touchKeyCount()} 个琴键，点满自动保存")
        if (!stayInApp) moveTaskToBack(true)
    }

    private fun startOrCheck(song: SongInfo) {
        if (!state.serviceOk) {
            if (state.shellMode) {
                state.toast("注入进程还在起，稍等一下再按播放")
                com.skyfire.piano.service.play.ShellPlayback.warm(this)
                return
            }
            state.toast("先开启演奏服务（无障碍）")
            toggleA11y()
            return
        }
        val layout = state.effectiveLayout()
        if (layout == null) {
            state.toast("先标定 ${state.prefs.touchKeyCount()} 个琴键位置")
            startCalibration()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            requestOverlay()
            return
        }
        scope.launch {
            state.busy = true
            val result = runCatching { state.repo.load(song.path) }
            state.busy = false
            result.onSuccess { sheet ->
                val controller = Playback.controller
                if (controller == null) {
                    state.toast("演奏服务还没连上，稍后再试")
                    return@onSuccess
                }
                sheet.warning?.let { state.toast(it) }
                state.prefs.lastSheet = song.path
                controller.play(sheet, layout)
                OverlayService.show(this@MainActivity)
                state.closeOpened()
                launchGameOrBackground()
            }.onFailure {
                state.toast("谱面读取失败：${it.message}")
                Logx.log("界面", "load sheet failed: ${it.message}")
            }
        }
    }

    /** 放一段 15 音的上行音阶到标定坐标上；注入测试页会自己计数。 */
    private fun playTestScale() {
        val layout = state.effectiveLayout()
        if (layout == null) {
            state.toast("先标定 15 个点")
            return
        }
        val controller = Playback.controller ?: run {
            state.toast("演奏服务还没连上")
            return
        }
        val notes = (0 until state.prefs.keyRows.keyCount).map {
            com.skyfire.piano.core.sheet.Note(it * 280L, it)
        }
        val sheet = com.skyfire.piano.core.sheet.Sheet(
            title = "注入测试",
            bpm = 214.0,
            notes = notes,
            mapping = com.skyfire.piano.core.sheet.KeyMapping.FLAT,
            layout = state.prefs.keyRows,
            dropped = 0,
            maxIndex = notes.size - 1,
        )
        controller.play(sheet, layout)
        state.toast("正在注入 ${notes.size} 个音…")
    }

    /** 演奏开始后尽量把游戏拉到前台，找不到就退到后台让面板浮在上面。 */
    private fun launchGameOrBackground() {
        val pkg = GameDetect.preferredGamePackage(this, state.prefs.gamePackage)
        val intent = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (intent != null) {
            runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            }
        } else {
            moveTaskToBack(true)
        }
    }

    /**
     * 开场悬浮窗：先试 Shizuku / root 直接 `appops set ... SYSTEM_ALERT_WINDOW allow`，
     * 成功后 Settings.canDrawOverlays 会立刻变 true（读的就是这个 AppOps），不用跳设置页。
     */
    private fun requestOverlay() {
        if (Settings.canDrawOverlays(this)) {
            state.overlayOk = true
            return
        }
        lifecycleScope.launch {
            val viaShell = withContext(Dispatchers.IO) {
                val r = ShellAccess.exec("appops set $packageName SYSTEM_ALERT_WINDOW allow")
                r.ok && Settings.canDrawOverlays(this@MainActivity)
            }
            if (viaShell) {
                state.refreshPermissions()
                state.toast("悬浮窗已开启（${ShellAccess.backend()}）")
                return@launch
            }
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        "package:$packageName".toUri(),
                    )
                )
            }
            state.toast("没有 shell 后端，去设置里允许「显示在其他应用上层」")
        }
    }

    private fun requestAllFiles() {
        if (android.os.Environment.isExternalStorageManager()) {
            state.allFiles = true
            return
        }
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    "package:$packageName".toUri(),
                )
            )
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1002) }
        }
    }
}
