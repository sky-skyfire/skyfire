package com.skyfire.piano.service

import android.app.Notification
import com.skyfire.piano.i18n.I18n
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import com.skyfire.piano.core.A11y
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import com.skyfire.piano.ui.theme.ThemeEngine
import androidx.core.content.ContextCompat
import com.skyfire.piano.MainActivity
import com.skyfire.piano.R
import com.skyfire.piano.core.keys.AutoKeys
import com.skyfire.piano.core.keys.Calibration
import com.skyfire.piano.core.Logx
import com.skyfire.piano.core.Playback
import com.skyfire.piano.core.keys.KeyLayout
import com.skyfire.piano.core.keys.KeyPoint
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.data.CloudApis
import com.skyfire.piano.data.CloudApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import com.skyfire.piano.data.CloudIndexCache
import com.skyfire.piano.data.CloudLibrary
import com.skyfire.piano.data.CloudPlugin
import com.skyfire.piano.data.CloudPluginStore
import com.skyfire.piano.data.CloudSearch
import com.skyfire.piano.core.sheet.SheetParser
import com.skyfire.piano.ui.OverlayLifecycleOwner
import com.skyfire.piano.ui.SkyTheme
import com.skyfire.piano.ui.themeConfig
import com.skyfire.piano.ui.attachOwners
import com.skyfire.piano.ui.detachCompose
import com.skyfire.piano.ui.overlay.BoxCalibrationContent
import com.skyfire.piano.ui.overlay.BubbleContent
import com.skyfire.piano.ui.overlay.CalibrationContent
import com.skyfire.piano.ui.overlay.PanelContent
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 悬浮面板 + 全屏标定浮层。
 *
 * 面板用 Compose 画（和主界面同一套 Miuix 主题），但宿主是 WindowManager 而不是 Activity，
 * 所以手动补了 LifecycleOwner / SavedStateRegistryOwner（见 [OverlayLifecycleOwner]）。
 */
class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var owner: OverlayLifecycleOwner
    private val prefs by lazy { Prefs.get(this) }

    private var panel: ComposeView? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var bubble: ComposeView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var calib: ComposeView? = null
    private var calibParams: WindowManager.LayoutParams? = null

    private var calibrating = false
    private var suppressPanelAfterCalibration = false
    private val mainHandler = Handler(Looper.getMainLooper())

    // 面板一级的乐谱列表：进面板时扫一遍，之后靠 SongRepo 的 mtime 索引秒开
    private val repo by lazy { com.skyfire.piano.data.SongRepo.get(this, prefs) }
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate)
    private var songs by mutableStateOf<List<com.skyfire.piano.data.SongInfo>>(emptyList())
    private var loadingSongs by mutableStateOf(false)
    // 面板里的云曲库：同一套面板一级，切换本地/云端列表；点云端曲下载后停在暂停预览
    private var cloudMode by mutableStateOf(false)
    private var cloudPlugins by mutableStateOf<List<CloudPlugin>>(emptyList())
    private var cloudSongs by mutableStateOf<List<String>>(emptyList())
    /**
     * cloudSongs 的小写折表。悬浮面板每次按键都要过滤 6 万条；
     * `contains(ignoreCase=true)` 实测 60–124 ms，折好再普通 contains 只要 5–7 ms。
     */
    private var cloudSongsFold by mutableStateOf<List<String>>(emptyList())
    private var cloudLoading by mutableStateOf(false)
    private var cloudError by mutableStateOf<String?>(null)
    private var cloudBusy by mutableStateOf<String?>(null)
    private var cloudPlugin by mutableStateOf<CloudPlugin?>(null)
    private val cloudCache = HashMap<String, List<String>>()
    private val cloudApis = HashMap<String, CloudApi>()
    private val cloudIndexVersions = HashMap<String, String>()
    // 云端收藏和主界面一致：本地收藏按插件存 prefs，插件声明的远端收藏只读合并。
    private var cloudLocalFavorites by mutableStateOf<Set<String>>(emptySet())
    private var cloudRemoteFavorites by mutableStateOf<Set<String>>(emptySet())
    private var cloudFavoritesListener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null
    // 小鱼这类分页曲库不能靠「只加载前两页 + 本地 contains」搜全库，
    // 悬浮窗也要走服务端搜索；其余插件仍回落到本地过滤。
    private var cloudSearchResults by mutableStateOf<List<String>?>(null)
    private var cloudSearching by mutableStateOf(false)
    private var cloudSearchError by mutableStateOf<String?>(null)
    private var cloudSearchJob: Job? = null
    private var cloudSearchSeq = 0
    // 面板当前层级放在 Service 里：ComposeView 重挂/重建都不会把用户踢回二级
    private var panelLevel by mutableIntStateOf(0)
    // 收起后的小球位置：记住用户最后一次拖到的位置，首次则贴着面板当前位置，
    // 不再固定跳到屏幕最右边。
    private var lastBubbleX: Int? = null
    private var lastBubbleY: Int? = null
    // 收起时停在哪一页（0 选谱 / 1 控制）。点小球展开时回到这一页，
    // 不要因为「上一首还在」就自动跳进播放页。
    private var collapsedLevel = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Logx.init(this)
        instance = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        owner = OverlayLifecycleOwner().also { it.create() }
        // 面板是播放的主入口：开着高级功能就把注入进程先拉起来
        if (prefs.shellTap) com.skyfire.piano.core.play.ShellPlayback.warm(this)
        // 云曲库插件列表在开面板前就后台读好，别等第一次点悬浮窗才在主线程读盘
        if (prefs.cloudEnabled) loadCloudPlugins()
        // App 和悬浮窗各有一套 Compose 状态：App 里点星后，已存在的面板也要立刻亮。
        cloudFavoritesListener = prefs.watchCloudFavorites {
            cloudPlugin?.let { cloudLocalFavorites = prefs.cloudFavoritesFor(it.id) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        when (intent?.action) {
            ACTION_HIDE -> {
                hideAll()
                stopSelf()
            }
            // 主界面在前台时不需要悬浮面板，但播放要继续。
            // 只隐藏不 dispose：removePanel() 会 detachCompose，主线程在窗口切换的
            // 时机做组合销毁容易把播放调度一起卡住；保留 Compose 树还能让下次呼出免首帧。
            ACTION_HIDE_PANEL -> {
                PianoService.suppressLeavePause()
                // 只把窗口透明并设为不可触摸：保留 overlay window 本身，
                // 避免隐藏瞬间的窗口/焦点重排把游戏输入和播放调度一起卡住。
                panel?.let { v ->
                    v.alpha = 0f
                    panelParams?.let { p ->
                        p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        runCatching { wm.updateViewLayout(v, p) }
                    }
                }
                removeBubble()
            }
            ACTION_SHOW_PANEL -> {
                PianoService.suppressLeavePause()
                showPanel()
            }
            ACTION_SHOW_BUBBLE -> {
                PianoService.suppressLeavePause()
                if (calibrating) return START_NOT_STICKY
                if (panel != null) collapse() else showBubble()
            }
            ACTION_CALIBRATE -> {
                val rows = KeyRows.byName(intent.getStringExtra(EXTRA_ROWS)) ?: prefs.keyRows
                val keyCount = intent.getIntExtra(EXTRA_KEY_COUNT, prefs.touchKeyCount(rows))
                val cols = intent.getIntExtra(EXTRA_COLS, prefs.touchCols(rows))
                suppressPanelAfterCalibration = intent.getBooleanExtra(EXTRA_QUIET, false)
                showCalibration(rows, keyCount = keyCount, cols = cols)
            }
            else -> {
                PianoService.suppressLeavePause()
                showPanel()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Logx.log("面板", "onDestroy")
        hideAll()
        cloudFavoritesListener?.let { prefs.unwatch(it) }
        cloudFavoritesListener = null
        runCatching { owner.destroy() }
        instance = null
        super.onDestroy()
    }

    // ---------------- 悬浮面板 ----------------

    /** 面板本身没有消息条；重要提示直接发系统 Toast，避免用户以为点了没反应。 */
    private fun toast(message: String) {
        Playback.update { it.copy(message = message) }
        mainHandler.post { Toast.makeText(this, I18n.tr(message), Toast.LENGTH_SHORT).show() }
    }

    /**
     * 主界面/悬浮窗共用一个「上次选中的云曲库」配置；面板已存在时也要跟上，
     * 否则 App 里收藏的曲目属于三花、面板还停在上一个插件，看起来就是「点了收藏却打不开」。
     */
    private fun syncLastCloudPlugin() {
        val id = prefs.lastCloudPlugin ?: return
        val plugin = cloudPlugins.firstOrNull { it.id == id } ?: return
        if (cloudPlugin?.id == plugin.id) return
        if (cloudMode) {
            selectCloud(plugin)
        } else {
            cloudPlugin = plugin
            cloudLocalFavorites = prefs.cloudFavoritesFor(plugin.id)
            cloudRemoteFavorites = emptySet()
        }
    }

    /** 曲库列表和过滤折表一起换，避免 UI 读到一半新一半旧。 */
    private fun publishCloudSongs(list: List<String>) {
        cloudSongs = list
        cloudSongsFold = if (list.isEmpty()) emptyList() else CloudSearch.fold(list)
    }

    /** startLevel：指定打开时停在哪一页（0 选谱 / 1 控制），null 就按当前演奏状态决定 */
    private fun showPanel(startLevel: Int? = null) {
        if (calibrating) return
        com.skyfire.piano.ui.overlay.OverlayUi.panelAlpha =
            (prefs.overlayAlpha / 100f).coerceIn(0.40f, 1f)
        if (!prefs.cloudEnabled) {
            cloudMode = false
            cloudPlugin = null
            cloudPlugins = emptyList()
            publishCloudSongs(emptyList())
            cloudLocalFavorites = emptySet()
            cloudRemoteFavorites = emptySet()
        } else if (cloudPlugins.isEmpty()) {
            // 只加载分类 chip 的名字，不把面板自动切进云端
            loadCloudPlugins()
        }
        removeBubble()
        syncLastCloudPlugin()
        // 收起时保留已组合好的面板，只是隐藏；再点小球直接显形，省掉一次 ComposeView 首帧
        panel?.let { old ->
            // App 可能在面板收起期间收藏了云曲，重开时重新读一次。
            cloudPlugin?.let { cloudLocalFavorites = prefs.cloudFavoritesFor(it.id) }
            panelLevel = startLevel ?: if (Playback.state.value.title.isBlank()) 0 else 1
            // collapse() 会把面板设为 GONE；重新展开时必须同时恢复 visibility，
            // 只改 alpha 会让面板继续不可见，看起来就是“隐藏后再也打不开”。
            old.visibility = android.view.View.VISIBLE
            old.alpha = 1f
            panelParams?.let { p ->
                p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                runCatching { wm.updateViewLayout(old, p) }
            }
            panelFocusable(panelLevel == 0)
            return
        }
        cloudPlugin?.let { cloudLocalFavorites = prefs.cloudFavoritesFor(it.id) }
        if (songs.isEmpty() && !loadingSongs) refreshSongs()
        // 每次打开：有歌就进控制页，没歌就是选谱页
        panelLevel = startLevel ?: if (Playback.state.value.title.isBlank()) 0 else 1
        val density = resources.displayMetrics.density
        val scr = screenPx()
        Logx.log("面板", "panel metrics ${scr.x}x${scr.y} density=$density dp=${scr.y / density}")
        val params = baseParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            x = (16 * density).roundToInt()
            // 横屏只有 366dp 高，起始位置压低一点，给卡片多留几行列表
            y = (scr.y * 0.10f).roundToInt()
        }
        val view = ComposeView(this).apply {
            attachOwners(owner)
            setContent {
                SkyTheme(
                    // MuMu 这类软件画布上，miuix 的 Card/TextField 会用 AGSL RuntimeShader，
                    // 一画就抛 Software rendering doesn't support RuntimeShader；
                    // 只有窗口真没硬件加速时才临时退回 Material 组件，真机维持原样。
                    if (LocalView.current.isHardwareAccelerated) prefs.themeConfig()
                    else prefs.themeConfig().copy(engine = ThemeEngine.MATERIAL)
                ) {
                    val state by Playback.state.collectAsState()
                    // 演奏状态被清空（停止、服务重连）时自动退回选谱页，
                    // 免得停在一张「未在播放」的空控制页上
                    LaunchedEffect(state.title) {
                        if (state.title.isBlank() && panelLevel != 0) {
                            panelLevel = 0
                            panelFocusable(true)
                        }
                    }
                    PanelContent(
                        screenHDp = scr.y / density,
                        panelTopDp = params.y / density,
                        state = state,
                        songs = songs,
                        favorites = prefs.favorites,
                        loadingSongs = loadingSongs,
                        cloudEnabled = prefs.cloudEnabled,
                        cloudPlugins = cloudPlugins,
                        cloudPluginId = cloudPlugin?.id,
                        cloudMode = cloudMode,
                        cloudSongs = cloudSongs,
                        cloudSongsFold = cloudSongsFold,
                        cloudLoading = cloudLoading,
                        cloudError = cloudError,
                        cloudBusy = cloudBusy,
                        cloudSearchResults = cloudSearchResults,
                        cloudSearching = cloudSearching,
                        cloudSearchError = cloudSearchError,
                        cloudLocalFavorites = cloudLocalFavorites,
                        cloudRemoteFavorites = cloudRemoteFavorites,
                        onToggleCloudFavorite = { toggleCloudFavorite(it) },
                        onDrag = { dx, dy -> movePanel(dx, dy) },
                        onCollapse = { collapse() },
                        onClose = { closePanel() },
                        onToggle = {
                            val c = Playback.controller ?: run {
                                Playback.update { it.copy(message = "演奏服务没连上，回主界面点「一键开启演奏服务」") }
                                return@PanelContent
                            }
                            // 按钮画的是暂停/播放，就以界面状态为准；不要再用 c.isPlaying()
                            // 二次判断，否则切后端/预热竞态时会走成相反动作。
                            if (Playback.state.value.playing) c.pause() else c.resume()
                        },
                        onStop = {
                            Playback.controller?.stop()
                            collapse()
                        },
                        onSeek = { Playback.controller?.seek(it) },
                        onSpeed = { Playback.controller?.setSpeed(it) },
                        onSustain = { Playback.controller?.setSustain(it) },
                        onLayoutR3 = {
                            Thread {
                                val ok = com.skyfire.piano.core.play.ShellPlayback.pressLayoutR3()
                                val why = com.skyfire.piano.core.play.ShellPlayback.detail
                                toast(
                                    if (ok) "已长按 R3：布局切到下一套"
                                    else "R3 没发出去：$why",
                                )
                            }.start()
                        },
                        showLayoutR3 = state.gamepadMode,
                        onFavorite = {
                            val path = Playback.state.value.sheetPath
                            if (path.isNotBlank()) {
                                val added = prefs.toggleFavorite(path)
                                Playback.update { it.copy(favorite = added) }
                            }
                        },
                        onPick = { pickSong(it) },
                        onSelectCloud = { plugin -> selectCloud(plugin) },
                        onLocalCloud = { cloudMode = false },
                        onPickCloud = { name -> pickCloud(name) },
                        onRefreshCloud = { refreshCloud() },
                        onCloudSearch = { query -> searchCloud(query) },
                        onCalibrate = {
                            removePanel()
                            suppressPanelAfterCalibration = false
                            showCalibration(
                                prefs.keyRows,
                                keyCount = prefs.touchKeyCount(),
                                cols = prefs.touchCols(),
                            )
                        },
                        onAutoCalibrate = { autoCalibrate() },
                        onRefreshSongs = { refreshSongs() },
                        onFocusChange = { panelFocusable(it) },
                        level = panelLevel,
                        onLevelChange = {
                            panelLevel = it
                            // 选谱页有搜索框，需要窗口可聚焦才能弹输入法；控制页立刻还回去
                            panelFocusable(it == 0)
                        },
                    )
                }
            }
        }
        val panelCreateAt = android.os.SystemClock.uptimeMillis()
        var firstPanelDraw = true
        view.viewTreeObserver.addOnPreDrawListener(
            object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (firstPanelDraw) {
                        firstPanelDraw = false
                        Logx.log("面板", "panel first draw +${android.os.SystemClock.uptimeMillis() - panelCreateAt}ms")
                    }
                    return true
                }
            },
        )
        runCatching { wm.addView(view, params) }
            .onSuccess {
                Logx.log("面板", "panel addView +${android.os.SystemClock.uptimeMillis() - panelCreateAt}ms")
                panel = view
                panelParams = params
                panelFocusable(panelLevel == 0)
            }
            .onFailure { Logx.log("面板", "addView(panel) 失败：${it.message}") }
    }

    /**
     * 搜索框要弹输入法，窗口必须可聚焦；平时保持 FLAG_NOT_FOCUSABLE，
     * 免得把游戏的焦点抢走（很多游戏失去焦点会暂停）。
     */
    private fun panelFocusable(focusable: Boolean) {
        val v = panel ?: return
        val p = panelParams ?: return
        p.flags = if (focusable) {
            p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (focusable) {
            p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        }
        runCatching { wm.updateViewLayout(v, p) }
            .onFailure { Logx.log("面板", "panelFocusable($focusable) 失败：${it.message}") }
    }

    private fun refreshSongs() {
        if (loadingSongs) return
        loadingSongs = true
        scope.launch {
            val list = runCatching {
                repo.scan { partial, _, _ ->
                    // 回调在 IO 线程：回到主线程再写 Compose 状态
                    mainHandler.post { if (loadingSongs) songs = partial }
                }
            }.getOrDefault(emptyList())
            songs = list
            loadingSongs = false
            Logx.log("面板", "panel songs=${list.size}")
        }
    }

    /** 只读插件列表给分类 chip 用，不选中、不发网络请求。 */
    private var loadingCloudPlugins = false
    private fun loadCloudPlugins() {
        if (!prefs.cloudEnabled) {
            cloudPlugins = emptyList()
            return
        }
        if (loadingCloudPlugins) return
        loadingCloudPlugins = true
        scope.launch {
            val list = withContext(Dispatchers.IO) { CloudPluginStore.installed(this@OverlayService) }
            cloudPlugins = list
            if (list.isEmpty()) {
                cloudPlugin = null
                cloudError = "还没有安装云曲库插件，去「云曲库 → 管理插件」安装"
            } else if (cloudPlugin?.id !in list.map { it.id }) {
                cloudPlugin = list.first()
            }
            loadingCloudPlugins = false
        }
    }

    /** 进入云曲库时刷新插件分类；选中插件后拉它的索引。 */
    private var refreshingCloud = false
    private fun refreshCloud(force: Boolean = false) {
        if (!prefs.cloudEnabled) {
            cloudMode = false
            cloudPlugins = emptyList()
            cloudPlugin = null
            publishCloudSongs(emptyList())
            cloudLocalFavorites = emptySet()
            cloudRemoteFavorites = emptySet()
            resetCloudSearch()
            cloudError = null
            return
        }
        if (refreshingCloud) return
        refreshingCloud = true
        scope.launch {
            val list = withContext(Dispatchers.IO) { CloudPluginStore.installed(this@OverlayService) }
            cloudPlugins = list
            refreshingCloud = false
            if (list.isEmpty()) {
                cloudPlugin = null
                publishCloudSongs(emptyList())
                cloudLocalFavorites = emptySet()
                cloudRemoteFavorites = emptySet()
                cloudError = "还没有安装云曲库插件，去「云曲库 → 管理插件」安装"
                cloudLoading = false
                return@launch
            }
            val plugin = list.firstOrNull { it.id == prefs.lastCloudPlugin }
                ?: cloudPlugin?.let { old -> list.firstOrNull { it.id == old.id } }
                ?: list.first()
            selectCloud(plugin, force)
        }
    }

    /**
     * 选中一个插件分类：和主界面一样，先看内存缓存，再看带版本号的磁盘索引缓存；
     * 版本相同就不重新拉完整索引，同时读取插件声明的远端收藏。
     */
    private fun selectCloud(plugin: CloudPlugin, force: Boolean = false) {
        if (!prefs.cloudEnabled) return
        cloudMode = true
        cloudPlugin = plugin
        prefs.lastCloudPlugin = plugin.id
        cloudLocalFavorites = prefs.cloudFavoritesFor(plugin.id)
        cloudRemoteFavorites = emptySet()
        resetCloudSearch()
        val api = cloudApis.getOrPut(plugin.id) { CloudApis.forPlugin(plugin) }
        val cached = cloudCache[plugin.id]
        if (cached != null && !force) {
            publishCloudSongs(cached)
            cloudLoading = false
            cloudError = null
            loadRemoteFavorites(api, plugin)
            return
        }
        cloudLoading = true
        cloudError = null
        scope.launch {
            var versionHint: String? = null
            // 有缓存就先显示；没有版本接口的插件也用静态缓存，避免每次进来都等整库。
            val snapshot = withContext(Dispatchers.IO) {
                CloudIndexCache.read(this@OverlayService, plugin.id)
            }
            if (snapshot != null) {
                cloudCache[plugin.id] = snapshot.songs
                cloudIndexVersions[plugin.id] = snapshot.version
                if (cloudPlugin?.id == plugin.id) {
                    publishCloudSongs(snapshot.songs)
                    cloudLoading = false
                    cloudError = null
                }
                if (plugin.indexVersionPath.isNotBlank()) {
                    val remoteVersion = runCatching {
                        withContext(Dispatchers.IO) { api.indexVersion() }
                    }.getOrNull()
                    if (remoteVersion != null && remoteVersion == snapshot.version) {
                        loadRemoteFavorites(api, plugin)
                        return@launch
                    }
                    if (remoteVersion == null) {
                        if (cloudPlugin?.id == plugin.id) {
                            Playback.update { it.copy(message = "索引版本校验失败，先读本地缓存") }
                        }
                        loadRemoteFavorites(api, plugin)
                        return@launch
                    }
                    versionHint = remoteVersion
                }
            }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    api.list { partial ->
                        // 第一页先到就先亮；回调在 IO 线程，切回主线程更新状态。
                        scope.launch {
                            if (cloudPlugin?.id == plugin.id) {
                                publishCloudSongs(partial)
                                cloudLoading = false
                                cloudError = null
                            }
                        }
                    }
                }
            }
            result.onSuccess { songs ->
                cloudCache[plugin.id] = songs
                if (cloudPlugin?.id == plugin.id) {
                    publishCloudSongs(songs)
                    cloudLoading = false
                    cloudError = null
                }
                val version = versionHint ?: if (plugin.indexVersionPath.isNotBlank()) {
                    runCatching {
                        withContext(Dispatchers.IO) { api.indexVersion() }
                    }.getOrNull()
                } else "static"
                if (version != null) {
                    cloudIndexVersions[plugin.id] = version
                    withContext(Dispatchers.IO) {
                        CloudIndexCache.write(
                            this@OverlayService,
                            plugin.id,
                            version,
                            songs,
                            api.canLoadMore,
                        )
                    }
                }
                loadRemoteFavorites(api, plugin)
            }.onFailure {
                if (cloudPlugin?.id == plugin.id) {
                    cloudLoading = false
                    cloudError = it.message ?: "读取云曲库失败"
                }
            }
        }
    }

    private fun loadRemoteFavorites(api: CloudApi, plugin: CloudPlugin) {
        if (!api.canRemoteFavorites) return
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { api.remoteFavorites() }
            }
            if (cloudPlugin?.id != plugin.id) return@launch
            result.onSuccess { cloudRemoteFavorites = it.toSet() }
        }
    }

    private fun toggleCloudFavorite(name: String) {
        val plugin = cloudPlugin ?: return
        if (name in cloudRemoteFavorites && name !in cloudLocalFavorites) {
            Playback.update { it.copy(message = "这是插件提供的云端收藏") }
            return
        }
        val added = prefs.toggleCloudFavorite(plugin.id, name)
        cloudLocalFavorites = prefs.cloudFavoritesFor(plugin.id)
        pushCloudFavorite(plugin, name, added)
        Playback.update { it.copy(message = if (added) "已收藏云端曲" else "已取消收藏") }
    }

    /** 插件声明 favoritesSync 时把变化写回云端；失败只记日志，不打断演奏。 */
    private fun pushCloudFavorite(plugin: CloudPlugin, name: String, added: Boolean) {
        val api = cloudApis.getOrPut(plugin.id) { CloudApis.forPlugin(plugin) }
        if (!api.canSyncFavorites) return
        val all = cloudLocalFavorites + cloudRemoteFavorites
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { api.syncFavorites(name, added, all) }
            }.onFailure {
                Logx.log("云曲库", "收藏写回失败（${plugin.id}）：${it.message}")
            }
        }
    }

    private fun resetCloudSearch() {
        cloudSearchJob?.cancel()
        cloudSearchJob = null
        cloudSearchSeq++
        cloudSearchResults = null
        cloudSearching = false
        cloudSearchError = null
    }

    /** 悬浮窗搜索框：支持服务端搜索的插件（小鱼）走远端，其余保留本地过滤。 */
    private fun searchCloud(raw: String) {
        if (!prefs.cloudEnabled || !cloudMode) return
        val plugin = cloudPlugin ?: return
        val query = raw.trim()
        val api = cloudApis.getOrPut(plugin.id) { CloudApis.forPlugin(plugin) }
        cloudSearchJob?.cancel()
        cloudSearchJob = null
        cloudSearchSeq++
        val seq = cloudSearchSeq
        if (query.isEmpty() || !api.canSearch) {
            cloudSearchResults = null
            cloudSearching = false
            cloudSearchError = null
            return
        }
        cloudSearching = true
        cloudSearchError = null
        cloudSearchJob = scope.launch {
            delay(350)
            val result = runCatching {
                withContext(Dispatchers.IO) { api.search(query, 1, 200) }
            }
            if (seq != cloudSearchSeq || cloudPlugin?.id != plugin.id) return@launch
            cloudSearching = false
            result.onSuccess {
                cloudSearchResults = it
                cloudSearchError = null
            }.onFailure {
                cloudSearchResults = null
                cloudSearchError = it.message ?: "搜索失败"
            }
        }
    }

    /**
     * 点云端曲：和主界面一致，下载到本地曲库后只装谱并进入暂停预览，
     * 由用户点播放；下载失败留在云列表提示。
     */
    private fun pickCloud(name: String) {
        if (cloudBusy != null) return
        if (!prefs.cloudEnabled) {
            toast("云曲库未开启，到设置里打开")
            return
        }
        val plugin = cloudPlugin ?: CloudPluginStore.installed(this).firstOrNull() ?: run {
            Playback.update { it.copy(message = "还没有安装云曲库插件") }
            return
        }
        val layout = if (prefs.keyboardMode) {
            KeyLayout.empty(
                prefs.activeKeyboardProfile().keyRows,
                prefs.activeKeyboardProfile().keyCount,
                prefs.activeKeyboardProfile().cols,
            )
        } else {
            prefs.layout()?.takeIf { it.complete }
        }
        if (layout == null) {
            toast("先标定琴键，再弹云端曲")
            return
        }
        val controller = Playback.controller
        if (controller == null) {
            Playback.update { it.copy(message = "演奏服务没连上，先回主界面开启") }
            return
        }
        cloudBusy = name
        Playback.update { it.copy(message = "正在下载「${name.substringBeforeLast('.')}」…") }
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val existing = CloudLibrary.existingFile(plugin, name)
                    val raw = if (existing == null) CloudApis.forPlugin(plugin).fetch(name) else null
                    val file = existing ?: CloudLibrary.save(this@OverlayService, prefs, plugin, name, raw!!)
                    val text = raw ?: com.skyfire.piano.core.sheet.TextDecode.decode(file.readBytes()).text
                    val profile = if (prefs.keyboardMode) prefs.activeKeyboardProfile() else null
                    val targetCount = profile?.keyCount ?: prefs.touchKeyCount()
                    val targetCols = profile?.cols ?: prefs.touchCols()
                    // 先用最大键数解析；超出当前方案只提示，不阻止下载/预览。
                    val probe = SheetParser.parse(
                        text = text,
                        layout = profile?.keyRows ?: prefs.keyRows,
                        mapping = prefs.sheetKeyMapping,
                        title = name.substringBeforeLast('.'),
                        path = file.absolutePath,
                        keyCount = 32,
                        cols = targetCols,
                    )
                    probe.fitToKeys(targetCount, targetCols, prefs.outOfRangeMode)
                }
            }
            cloudBusy = null
            result.onSuccess { sheet ->
                // 和主界面保持一致：下载完只装谱并打开二级控制条，停在那里等用户点播放。
                controller.prepare(sheet, layout)
                panelLevel = 1
                panelFocusable(false)
                val warning = sheet.warning
                if (warning != null) toast(warning)
                else Playback.update { it.copy(message = "已下载，点播放开始「${sheet.title}」") }
                // 云曲库文件不在本地曲库目录里，不必重扫面板列表
            }.onFailure {
                toast("云曲库读取失败：${it.message ?: "未知错误"}")
            }
        }
    }

    /** 一级点一首：直接开弹，面板留在二级。 */
    private fun pickSong(info: com.skyfire.piano.data.SongInfo) {
        val layout = if (prefs.keyboardMode) {
            KeyLayout.empty(
                prefs.activeKeyboardProfile().keyRows,
                prefs.activeKeyboardProfile().keyCount,
                prefs.activeKeyboardProfile().cols,
            )
        } else {
            prefs.layout()?.takeIf { it.complete }
        }
        if (layout == null) {
            Playback.update { it.copy(message = "还没标定琴键，点下面的「标定琴键」") }
            return
        }
        if (!info.playable) return
        scope.launch {
            val sheet = runCatching { repo.load(info.path) }.getOrNull()
            if (sheet == null) {
                Playback.update { it.copy(message = "这首谱面读不出来") }
                return@launch
            }
            panelLevel = 1
            // 选谱只加载，不自动开弹；要弹由用户在二级点播放
            val c = Playback.controller
            if (c == null) {
                Playback.update { it.copy(message = "演奏服务没连上，回主界面点「一键开启演奏服务」") }
                return@launch
            }
            c.prepare(sheet, layout)
            sheet.warning?.let { toast(it) }
        }
    }

    private fun collapse() {
        // 已经停止/没歌时一律回选谱页，别把空的控制页也记下来
        collapsedLevel = if (Playback.state.value.title.isBlank()) 0 else panelLevel
        val anchorX = panelParams?.x
        val anchorY = panelParams?.y
        // 不 removePanel：保留 Compose 树，隐藏窗口，下次打开没有首帧 inflate
        panel?.let { it.visibility = android.view.View.GONE }
        showBubble(anchorX, anchorY)
    }


    private fun closePanel() {
        Playback.controller?.stop()
        // 清掉歌名，回到主界面时 onPause 就不会又把面板拉起来
        Playback.update { it.copy(title = "", sheetPath = "", progressMs = 0) }
        hideAll()
        stopSelf()
    }

    private fun movePanel(dx: Float, dy: Float) {
        val p = panelParams ?: return
        val v = panel ?: return
        val metrics = resources.displayMetrics
        val w = v.width.takeIf { it > 0 } ?: (304 * resources.displayMetrics.density).roundToInt()
        val h = v.height.takeIf { it > 0 } ?: (220 * resources.displayMetrics.density).roundToInt()
        p.x = (p.x + dx).roundToInt().coerceIn(-w / 2, metrics.widthPixels - 48)
        p.y = (p.y + dy).roundToInt().coerceIn(0, metrics.heightPixels - 48)
        runCatching { wm.updateViewLayout(v, p) }
    }

    private fun removePanel() {
        panel?.let {
            runCatching { wm.removeView(it) }
            it.detachCompose()
        }
        panel = null
        panelParams = null
    }

    // ---------------- 收起后的小球 ----------------

    private fun showBubble(anchorX: Int? = null, anchorY: Int? = null) {
        if (bubble != null) return
        val density = resources.displayMetrics.density
        val scr = screenPx()
        val size = (54 * density).roundToInt()
        val defaultX = (16 * density).roundToInt()
        val defaultY = (scr.y * 0.45f).roundToInt()
        val params = baseParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            // 收起时贴着面板当前位置；没有锚点（自动识别失败等）就回左侧默认位置。
            // 不读取上次小球位置，避免旧版本留在右边的小球位置继续把新小球带过去。
            x = (anchorX ?: defaultX).coerceIn(0, (scr.x - size).coerceAtLeast(0))
            y = (anchorY ?: defaultY).coerceIn(0, (scr.y - size).coerceAtLeast(0))
        }
        val view = ComposeView(this).apply {
            attachOwners(owner)
            setContent {
                SkyTheme(
                    // MuMu 这类软件画布上，miuix 的 Card/TextField 会用 AGSL RuntimeShader，
                    // 一画就抛 Software rendering doesn't support RuntimeShader；
                    // 只有窗口真没硬件加速时才临时退回 Material 组件，真机维持原样。
                    if (LocalView.current.isHardwareAccelerated) prefs.themeConfig()
                    else prefs.themeConfig().copy(engine = ThemeEngine.MATERIAL)
                ) {
                    val state by Playback.state.collectAsState()
                    BubbleContent(
                        playing = state.playing,
                        onDrag = { dx, dy -> moveBubble(dx, dy) },
                        onExpand = {
                            removeBubble()
                            showPanel(startLevel = collapsedLevel)
                        },
                    )
                }
            }
        }
        runCatching { wm.addView(view, params) }
            .onSuccess {
                bubble = view
                bubbleParams = params
            }
    }

    private fun moveBubble(dx: Float, dy: Float) {
        val p = bubbleParams ?: return
        val v = bubble ?: return
        val m = resources.displayMetrics
        val size = (54 * m.density).roundToInt()
        p.x = (p.x + dx).roundToInt().coerceIn(-size / 2, m.widthPixels - size / 2)
        p.y = (p.y + dy).roundToInt().coerceIn(0, m.heightPixels - size)
        lastBubbleX = p.x
        lastBubbleY = p.y
        runCatching { wm.updateViewLayout(v, p) }
    }

    private fun removeBubble() {
        bubbleParams?.let {
            lastBubbleX = it.x
            lastBubbleY = it.y
        }
        bubble?.let {
            runCatching { wm.removeView(it) }
            it.detachCompose()
        }
        bubble = null
        bubbleParams = null
    }

    // ---------------- 标定浮层 ----------------

    /**
     * @param detected 自动识别出来的 15 个点。给了就进预览模式：只展示、等确认，
     *                 不接点击（屏幕上还留着游戏的琴键，误触会把结果改掉）
     */
    private fun showCalibration(
        rows: KeyRows,
        detected: List<KeyPoint>? = null,
        keyCount: Int = rows.keyCount,
        cols: Int = rows.cols,
    ) {
        if (calib != null) return
        removePanel()
        removeBubble()
        calibrating = true
        val preview = detected != null
        val points = mutableStateListOf<KeyPoint>().apply { if (detected != null) addAll(detected) }
        val done = mutableStateOf(false)

        // 不要用 MATCH_PARENT：Service 的配置可能还停在竖屏，MATCH_PARENT 会被
        // 解析成 1280x2800，铺在横屏 2800x1280 上以后，标定记录的坐标和显示坐标
        // 差一个 90° 旋转 + 缩放 —— 注入出去就是整体偏移
        val screen = screenPx()
        val params = baseParams(screen.x, screen.y)
        Logx.log("面板", "calib window ${screen.x}x${screen.y}")
        val view = ComposeView(this).apply {
            attachOwners(owner)
            setContent {
                SkyTheme(
                    // MuMu 这类软件画布上，miuix 的 Card/TextField 会用 AGSL RuntimeShader，
                    // 一画就抛 Software rendering doesn't support RuntimeShader；
                    // 只有窗口真没硬件加速时才临时退回 Material 组件，真机维持原样。
                    if (LocalView.current.isHardwareAccelerated) prefs.themeConfig()
                    else prefs.themeConfig().copy(engine = ThemeEngine.MATERIAL)
                ) {
                    if (done.value) return@SkyTheme
                    val gridRows = if (cols > 0) ((keyCount + cols - 1) / cols) else rows.rows
                    if (!preview) {
                        // 手动标定走方框：可拖、可改大小，保存时顺带记录平均键尺寸
                        BoxCalibrationContent(
                            keyCount = keyCount,
                            rows = gridRows,
                            cols = cols,
                            onSave = { boxList ->
                                val pts = boxList.map { KeyPoint(it.cx, it.cy) }
                                val avgW = boxList.map { it.w }.average().toFloat()
                                val avgH = boxList.map { it.h }.average().toFloat()
                                if (saveLayout(
                                        rows, pts, screen.x, screen.y, keyCount, cols, avgW, avgH,
                                    )
                                ) {
                                    done.value = true
                                    hideCalibration()
                                    Playback.update {
                                        it.copy(message = "键位已保存（$keyCount 键，平均 ${avgW.toInt()}×${avgH.toInt()}px）")
                                    }
                                }
                            },
                            onCancel = {
                                done.value = true
                                hideCalibration()
                            },
                        )
                        return@SkyTheme
                    }
                    CalibrationContent(
                        points = points,
                        target = keyCount,
                        rows = gridRows,
                        cols = cols,
                        preview = preview,
                        onSave = {
                            if (saveLayout(rows, points.toList(), screen.x, screen.y, keyCount, cols)) {
                                done.value = true
                                hideCalibration()
                                Playback.update { it.copy(message = "键位已保存（$keyCount 键）") }
                            }
                        },
                        onTap = { x, y ->
                            // 整块屏幕都能落点：按钮已经在顶部一条里自己吞掉点击了，
                            // 这里再按屏幕下缘切一刀的话，横屏时会把游戏键盘的最后一排整个屏蔽
                            val step = Calibration.add(points.toList(), keyCount, KeyPoint(x, y))
                            if (step is Calibration.Step.Added) {
                                points.clear()
                                points.addAll(step.points)
                                if (step.complete) {
                                    if (saveLayout(rows, step.points, screen.x, screen.y, keyCount, cols)) {
                                        done.value = true
                                        hideCalibration()
                                        Playback.update { it.copy(message = "键位已保存（$keyCount 键）") }
                                    }
                                }
                            } else if (step is Calibration.Step.Rejected) {
                                Playback.update { it.copy(message = step.reason) }
                            }
                        },
                        onUndo = {
                            val next = Calibration.undo(points.toList())
                            points.clear()
                            points.addAll(next)
                        },
                        onCancel = {
                            done.value = true
                            hideCalibration()
                        },
                    )
                }
            }
        }
        runCatching { wm.addView(view, params) }
            .onSuccess {
                calib = view
                calibParams = params
                Logx.log("面板", "calibration shown keys=$keyCount cols=$cols preview=$preview")
            }
            .onFailure {
                calibrating = false
                Logx.log("面板", "addView(calib) 失败：${it.message}")
                Playback.update { s -> s.copy(message = "无法显示标定浮层：${it.message}") }
            }
    }

    // ---------------- 截图自动识别琴键 ----------------

    private var autoPending = false

    /**
     * 点「自动」：先把我们自己的面板和小球藏掉再抓屏。
     * 不藏的话它们会被一起拍进去，蓝色提示点和按钮会被当成琴键候选。
     */
    private fun autoCalibrate() {
        if (autoPending) return
        if (calib != null) return
        val customCount = prefs.touchKeyCount()
        if (customCount != prefs.keyRows.keyCount) {
            removePanel()
            removeBubble()
            showCalibration(prefs.keyRows, keyCount = customCount, cols = prefs.touchCols())
            Playback.update { it.copy(message = "自定义键数请手动标定") }
            return
        }
        // 自动识别是从面板进来的；之前若走过「标定到网格」的静默流程，
        // suppress 还是 true，保存后就会把面板也藏掉，看起来像悬浮窗消失了。
        suppressPanelAfterCalibration = false
        autoPending = true
        removePanel()
        removeBubble()
        Playback.update { it.copy(message = "正在截图识别琴键…") }
        runCatching {
            android.widget.Toast.makeText(this, I18n.tr("正在识别琴键…"), android.widget.Toast.LENGTH_SHORT).show()
        }
        // 等一帧让窗口真正消失，截图里才干净
        mainHandler.postDelayed({ captureAndDetect() }, 500)
    }

    private fun captureAndDetect() {
        val rows = prefs.keyRows
        // 无障碍没开 / 服务没连上时，走 root 或 Shizuku 的 screencap —— 这条路不挑无障碍
        val t0 = android.os.SystemClock.uptimeMillis()
        val svc = if (A11y.isEnabled(this)) PianoService.instance else null
        if (svc == null) {
            Logx.log("面板", "auto detect: 无障碍不可用，改用 shell 截图")
            Thread {
                val bmp = com.skyfire.piano.inject.ScreenShot.capture()
                mainHandler.post {
                    if (bmp == null) {
                        autoPending = false
                        failDetect(com.skyfire.piano.inject.ScreenShot.lastError ?: "截图失败，改手动标定吧")
                    } else {
                        detectFrom(bmp, rows)
                    }
                }
            }.start()
            return
        }
        runCatching {
            svc.takeScreenshot(
                android.view.Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val buf = result.hardwareBuffer
                        val bmp = Bitmap.wrapHardwareBuffer(buf, result.colorSpace)
                            ?.copy(Bitmap.Config.ARGB_8888, false)
                        runCatching { buf.close() }
                        if (bmp == null) {
                            failDetect("截图解码失败")
                            return
                        }
                        val w = bmp.width
                        val h = bmp.height
                        val px = IntArray(w * h)
                        bmp.getPixels(px, 0, w, 0, 0, w, h)
                        bmp.recycle()
                        detectFrom(
                            com.skyfire.piano.inject.ScreenShot.Shot(px, w, h, w, h),
                            rows,
                        )
                    }

                    override fun onFailure(errorCode: Int) {
                        Logx.log("面板", "a11y screenshot 失败 code=$errorCode，回退 shell 截图")
                        Thread {
                            val shot = com.skyfire.piano.inject.ScreenShot.capture()
                            mainHandler.post {
                                if (shot == null) {
                                    autoPending = false
                                    failDetect(
                                        "系统不让截图（$errorCode），" +
                                            (com.skyfire.piano.inject.ScreenShot.lastError ?: "shell 也失败了"),
                                    )
                                } else {
                                    detectFrom(shot, rows)
                                }
                            }
                        }.start()
                    }
                },
            )
        }.onFailure {
            autoPending = false
            failDetect("截图失败：${it.message}")
        }
    }

    /** 从一张截图里认出琴键；连通域识别放后台线程，别占主线程 */
    private fun detectFrom(shot: com.skyfire.piano.inject.ScreenShot.Shot, rows: com.skyfire.piano.core.sheet.KeyRows) {
        val w = shot.w
        val h = shot.h
        val px = shot.px
        // 截图下采样过（识别出来的点是截图空间的），要按比例还原到显示空间
        val sx = if (w > 0) shot.realW.toFloat() / w else 1f
        val sy = if (h > 0) shot.realH.toFloat() / h else 1f
        val t1 = android.os.SystemClock.uptimeMillis()
        val t2 = t1
        Thread {
            val raw = runCatching { AutoKeys.detect(px, w, h) }.getOrNull()
            val res = raw?.let { r ->
                r.copy(points = r.points.map { com.skyfire.piano.core.keys.KeyPoint(it.x * sx, it.y * sy) })
            }
            val t3 = android.os.SystemClock.uptimeMillis()
            Logx.log(
                "面板",
                "auto: 像素 ${w}x${h} getPixels=${t2 - t1}ms detect=${t3 - t2}ms " +
                    "scale=${"%.3f".format(sx)}x${"%.3f".format(sy)}",
            )
            mainHandler.post {
                autoPending = false
                if (res == null) {
                    val dark = meanLuma(px, w, h) < 8f
                    failDetect(
                        if (dark) "截图是全黑的（系统拦了截屏），改手动标定吧"
                        else "没认出琴键（画面上看不到琴键？），改手动标定吧",
                    )
                } else {
                    Logx.log(
                        "面板",
                        "auto detect ${res.points.size} keys hit=${res.hits}/${res.candidates} " +
                            "dx=${res.dx.toInt()} dy=${res.dy.toInt()} screen=${w}x$h",
                    )
                    showCalibration(rows, res.points)
                }
            }
        }.start()
    }

    /** 截图平均亮度：全黑基本就是被系统拦了截屏，不能再报「没认出琴键」误导人 */
    private fun meanLuma(px: IntArray, w: Int, h: Int): Float {
        var sum = 0L
        var n = 0
        val step = ((w * h) / 40000).coerceAtLeast(1)
        var i = 0
        while (i < px.size) {
            val c = px[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            sum += maxOf(r, maxOf(g, b))
            n++
            i += step
        }
        return if (n == 0) 0f else sum.toFloat() / n
    }

    private fun failDetect(reason: String) {
        Logx.log("面板", "auto detect failed: $reason")
        Playback.update { it.copy(message = reason) }
        // 就在游戏上层给个 toast：面板这时已经被藏起来了，光写状态用户什么都看不见
        runCatching { android.widget.Toast.makeText(this, I18n.tr(reason), android.widget.Toast.LENGTH_LONG).show() }
        showBubble()
        // 面板也要回来，否则用户以为整个悬浮窗都没了
        if (!isFinishingService) showPanel(startLevel = 0)
    }

    private fun hideCalibration() {
        calib?.let {
            runCatching { wm.removeView(it) }
            it.detachCompose()
        }
        calib = null
        calibParams = null
        calibrating = false
        if (!isFinishingService && !suppressPanelAfterCalibration) {
            // 标定结束后回到面板的选谱页：标定完下一步是挑曲子，
            // 别直接停在上一首的控制页上
            showPanel(startLevel = 0)
        }
    }

    /**
     * 保存键位。
     *
     * 基准尺寸必须用**标定浮层实际铺开的尺寸**，而不是重新读 displayMetrics：
     * 点坐标来自标定窗口，窗口尺寸和 [screenPx] 一致；再套一层 DisplaySize
     * 一旦服务上下文还停在竖屏，就会把横屏点存成竖屏基准，注入整体跑偏。
     *
     * @return false 表示点数不够或写 prefs 失败，调用方不要关掉浮层
     */
    private fun saveLayout(
        rows: KeyRows,
        points: List<KeyPoint>,
        screenW: Int,
        screenH: Int,
        keyCount: Int = rows.keyCount,
        cols: Int = rows.cols,
        keyW: Float = 0f,
        keyH: Float = 0f,
    ): Boolean {
        if (points.size != keyCount) {
            val msg = "只识别到 ${points.size}/$keyCount 个键，先手动补点"
            Logx.log("面板", "layout save rejected: $msg")
            Playback.update { it.copy(message = msg) }
            return false
        }
        return runCatching {
            val layout = KeyLayout(
                rows = rows,
                points = points,
                screenW = screenW,
                screenH = screenH,
                keyCount = keyCount,
                cols = cols,
                keyW = keyW,
                keyH = keyH,
            )
            prefs.saveLayout(layout)
            Playback.update { it.copy(layoutVersion = it.layoutVersion + 1) }
            Logx.log("面板", "layout saved $keyCount keys, screen=${screenW}x$screenH")
            true
        }.onFailure {
            Logx.log("面板", "layout save failed: ${it.message}")
            Playback.update { s -> s.copy(message = "键位保存失败：${it.message}") }
        }.getOrDefault(false)
    }

    // ---------------- 杂项 ----------------

    private var isFinishingService = false

    private fun hideAll() {
        isFinishingService = true
        removePanel()
        removeBubble()
        calib?.let {
            runCatching { wm.removeView(it) }
            it.detachCompose()
        }
        calib = null
        calibParams = null
        calibrating = false
        isFinishingService = false
    }

    /**
     * 横竖屏切换：悬浮窗是按屏幕绝对像素摆的，尺寸一变就可能跑到屏幕外；
     * 标定浮层是全屏的，也要重新撑满，否则点不到琴键。
     */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        com.skyfire.piano.core.play.ShellPlayback.onDisplayChanged()
        val m = resources.displayMetrics
        panelParams?.let { p ->
            p.x = p.x.coerceIn(0, maxOf(0, m.widthPixels - 48))
            p.y = p.y.coerceIn(0, maxOf(0, m.heightPixels - 48))
            panel?.let { v -> runCatching { wm.updateViewLayout(v, p) } }
        }
        bubbleParams?.let { p ->
            val size = (54 * m.density).roundToInt()
            p.x = p.x.coerceIn(0, maxOf(0, m.widthPixels - size))
            p.y = p.y.coerceIn(0, maxOf(0, m.heightPixels - size))
            bubble?.let { v -> runCatching { wm.updateViewLayout(v, p) } }
        }
        calibParams?.let { p ->
            val screen = screenPx()
            p.width = screen.x
            p.height = screen.y
            calib?.let { v -> runCatching { wm.updateViewLayout(v, p) } }
            Logx.log("面板", "calib resized ${screen.x}x${screen.y}")
        }
        Logx.log("面板", "config ${m.widthPixels}x${m.heightPixels}：面板/小球/标定已重新贴合")
    }

    /**
     * 悬浮窗（Service 上下文）里的 resources.displayMetrics 有时还停在竖屏，
     * 拿它算高度会把面板排成竖屏尺寸，横屏时整块被屏幕下缘切掉。
     * currentWindowMetrics 给的是当前方向下的真实尺寸。
     */
    private fun screenPx(): android.graphics.Point {
        val b = wm.currentWindowMetrics.bounds
        return android.graphics.Point(b.width(), b.height())
    }

    private fun baseParams(w: Int, h: Int): WindowManager.LayoutParams {
        // NOT_TOUCH_MODAL 必须加：不加的话窗口的可触摸区域会被撑到整个屏幕，
        // 面板一开，游戏那边就点不动了
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        return WindowManager.LayoutParams(w, h, TYPE_OVERLAY, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun openApp() {
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            )
        }
    }

    private fun ensureForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, I18n.tr(getString(R.string.notif_channel_service)), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notif: Notification = Notification.Builder(this, CHANNEL)
            .setContentTitle(I18n.tr(getString(R.string.app_name)))
            .setContentText(I18n.tr("演奏面板运行中"))
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    companion object {
        private const val CHANNEL = "skyfire_overlay"
        private const val NOTIF_ID = 1001
        private const val TYPE_OVERLAY = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

        const val ACTION_SHOW = "com.skyfire.piano.SHOW_PANEL"
        const val ACTION_SHOW_PANEL = "com.skyfire.piano.SHOW_PANEL_ONLY"
        const val ACTION_SHOW_BUBBLE = "com.skyfire.piano.SHOW_BUBBLE_ONLY"
        const val ACTION_HIDE_PANEL = "com.skyfire.piano.HIDE_PANEL_ONLY"
        const val ACTION_HIDE = "com.skyfire.piano.HIDE_PANEL"
        const val ACTION_CALIBRATE = "com.skyfire.piano.CALIBRATE"
        const val EXTRA_ROWS = "rows"
        const val EXTRA_KEY_COUNT = "key_count"
        const val EXTRA_COLS = "cols"
        const val EXTRA_QUIET = "quiet"

        @Volatile
        var instance: OverlayService? = null
            private set

        fun show(ctx: Context) {
            start(ctx, Intent(ctx, OverlayService::class.java).setAction(ACTION_SHOW))
        }

        fun hide(ctx: Context) {
            start(ctx, Intent(ctx, OverlayService::class.java).setAction(ACTION_HIDE))
        }

        /** 只收起面板/小球，播放与前台服务继续。 */
        fun hidePanelOnly(ctx: Context) {
            start(ctx, Intent(ctx, OverlayService::class.java).setAction(ACTION_HIDE_PANEL))
        }

        fun showPanelOnly(ctx: Context) {
            start(ctx, Intent(ctx, OverlayService::class.java).setAction(ACTION_SHOW_PANEL))
        }

        /** 离开 App 时只恢复最小悬浮窗，不展开控制面板。 */
        fun showBubbleOnly(ctx: Context) {
            start(ctx, Intent(ctx, OverlayService::class.java).setAction(ACTION_SHOW_BUBBLE))
        }

        fun calibrate(
            ctx: Context,
            rows: KeyRows,
            keyCount: Int = rows.keyCount,
            cols: Int = rows.cols,
            quiet: Boolean = false,
        ) {
            start(
                ctx,
                Intent(ctx, OverlayService::class.java)
                    .setAction(ACTION_CALIBRATE)
                    .putExtra(EXTRA_ROWS, rows.keyCount.toString())
                    .putExtra(EXTRA_KEY_COUNT, keyCount)
                    .putExtra(EXTRA_COLS, cols)
                    .putExtra(EXTRA_QUIET, quiet)
            )
        }

        private fun start(ctx: Context, intent: Intent) {
            runCatching { ContextCompat.startForegroundService(ctx, intent) }
                .onFailure { Logx.log("面板", "启动失败：${it.message}") }
        }
    }
}
