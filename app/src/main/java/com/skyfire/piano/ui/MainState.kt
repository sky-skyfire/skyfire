package com.skyfire.piano.ui

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.skyfire.piano.core.A11y
import com.skyfire.piano.core.Playback
import com.skyfire.piano.core.Logx
import com.skyfire.piano.core.keys.KeyLayout
import com.skyfire.piano.core.keys.GamepadMap
import com.skyfire.piano.core.keys.KeyboardProfile
import com.skyfire.piano.core.keys.KeyboardProfiles
import com.skyfire.piano.data.BadFile
import com.skyfire.piano.data.ImportReport
import com.skyfire.piano.data.ScoreImporter
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.data.SongInfo
import com.skyfire.piano.data.mergeSorted
import com.skyfire.piano.data.SongRepo
import com.skyfire.piano.core.sheet.SheetParser
import com.skyfire.piano.data.CloudPluginStore
import com.skyfire.piano.data.CloudPlugin
import com.skyfire.piano.data.CloudLibrary
import com.skyfire.piano.data.CloudApis
import com.skyfire.piano.data.CloudApi
import com.skyfire.piano.data.CloudIndexCache
import com.skyfire.piano.core.sheet.Sheet
import com.skyfire.piano.data.Storage
import com.skyfire.piano.data.StoragePaths
import com.skyfire.piano.ui.theme.ColorSpecMode
import com.skyfire.piano.ui.theme.PaletteStyle
import com.skyfire.piano.ui.theme.ThemeConfig
import com.skyfire.piano.ui.theme.ThemeEngine
import com.skyfire.piano.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 云曲库里的身份：插件 + 云端曲名（索引里的原始名字，不是落盘文件名）。 */
data class CloudRef(val pluginId: String, val name: String)

/** 主界面状态。没有 ViewModel 依赖，Activity 重建时重新扫一次目录即可。 */
class MainState(val ctx: Context) {

    val prefs: Prefs = Prefs.get(ctx)
    val repo: SongRepo = SongRepo.get(ctx, prefs)

    /** 设置页显示的版本号，直接取打包时写的 versionName */
    val versionName: String = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    }.getOrDefault("")

    var tab by mutableIntStateOf(0)

    // 滚动位置挂在状态上：点进曲谱再返回、切标签、旋转屏幕都不会回到顶部
    val songsScroll = androidx.compose.foundation.lazy.LazyListState()
    val favoritesScroll = androidx.compose.foundation.lazy.LazyListState()
    var songs by mutableStateOf<List<SongInfo>>(emptyList())
    /** songs 的版本号：列表一换就 +1，界面用它做 remember 的 key，别在每帧里比较两万条 */
    var songsRev by mutableIntStateOf(0)
    var loading by mutableStateOf(true)
    var query by mutableStateOf("")
    var opened by mutableStateOf<SongInfo?>(null)

    /** 单曲页打开只读谱面预览；返回时回到单曲页 */
    var previewOpen by mutableStateOf(false)

    /** 二级页当前这首的云端身份；本地谱面为 null。 */
    var openedCloud by mutableStateOf<CloudRef?>(null)
    var message by mutableStateOf<String?>(null)
    /** 收藏集合的版本号：收藏/取消后 +1，列表和角标据此重算 */
    var favoritesRev by mutableIntStateOf(0)
    var theme by mutableStateOf(prefs.theme)
    var busy by mutableStateOf(false)
    var probe by mutableStateOf(false)

    // 外观：底栏形态 / 液态玻璃 / 动态取色。放在 state 里而不是只读 prefs，
    // 这样设置页一改，底栏当帧就重画（SharedPreferences 不会触发重组）。
    var navStyle by mutableStateOf(prefs.navStyle)
    var navGlass by mutableStateOf(prefs.navGlass)
    var dynamicColor by mutableStateOf(prefs.dynamicColor)

    /** 外观：引擎 / 自定义种子色 / 取色风格 / 规范 / AMOLED；同样放在 state 里让界面当帧重绘 */
    var themeEngine by mutableStateOf(prefs.themeEngine)
    var couiAggressive by mutableStateOf(prefs.couiAggressive)
    var seedColor by mutableIntStateOf(prefs.seedColor)
    var paletteStyle by mutableStateOf(prefs.paletteStyle)
    var colorSpec by mutableStateOf(prefs.colorSpec)
    var amoled by mutableStateOf(prefs.amoled)

    /** 主页卡片贴纸改动后自增，让状态卡重画 */
    var stickerRev by androidx.compose.runtime.mutableIntStateOf(0)
    /** 首页卡片背景图换了之后 +1，用来触发重组 */
    var heroCardRev by androidx.compose.runtime.mutableIntStateOf(0)

    /** 外观：全局字体缩放（1 = 标准） */
    var fontScale by androidx.compose.runtime.mutableFloatStateOf(prefs.fontScale)

    /** 外观：全局背景（预设 id / custom）、图片 URI、模糊与压暗 */
    var backdrop by mutableStateOf(prefs.backdrop)
    var backdropUri by mutableStateOf(prefs.backdropUri)
    var backdropBlur by androidx.compose.runtime.mutableFloatStateOf(prefs.backdropBlur)
    var backdropDim by androidx.compose.runtime.mutableFloatStateOf(prefs.backdropDim)

    /** 当前完整的主题配置（SkyTheme 和外观页共用一份） */
    fun themeConfig(): ThemeConfig = ThemeConfig(
        engine = ThemeEngine.from(themeEngine),
        couiAggressive = couiAggressive,
        mode = ThemeMode.from(theme),
        dynamicColor = dynamicColor,
        seedColor = seedColor,
        paletteStyle = PaletteStyle.from(paletteStyle),
        colorSpec = ColorSpecMode.from(colorSpec),
        amoled = amoled,
        fontScale = fontScale,
        backdrop = backdrop,
        backdropUri = backdropUri,
        backdropBlur = backdropBlur,
        backdropDim = backdropDim,
    )

    /** 编辑页签是否显示（默认不显示） */
    var editorTab by mutableStateOf(prefs.editorTab)

    /** 高级功能：特权后端（Shizuku / root）名字，none 表示没有 —— 没有就不显示开关 */
    var shellBackend by mutableStateOf("none")
    var shellTap by mutableStateOf(prefs.shellTap)

    /** 键盘模式：虚拟键盘发按键，不注入触摸 */
    var keyboardMode by mutableStateOf(prefs.keyboardMode)

    /** 手柄模式：虚拟手柄发 15 个音，不注入触摸；和键盘模式互斥 */
    var gamepadMode by mutableStateOf(prefs.gamepadMode)

    /** 手柄模式默认隐藏；只有调试页开关打开后才显示相关入口。 */
    var gamepadVisible by mutableStateOf(prefs.gamepadVisible)

    /** 调试页是否显示；和手柄开关分开，长按版本号 5 次打开。 */
    var debugVisible by mutableStateOf(prefs.debugVisible)

    /** 手柄身份预设/自定义；改动后重启守护进程 */
    var gamepadProfile by mutableStateOf(prefs.activeGamepadProfile)

    /** 手柄模式开始前等待时长（毫秒），给用户拖动光遇布局留时间 */
    var gamepadStartDelayMs by mutableStateOf(prefs.gamepadStartDelayMs)

    /** 跳过第 10 个音（B/Circle），避免光遇把它当返回键 */
    var gamepadSkipBack by mutableStateOf(prefs.gamepadSkipBack)

    /** 开始前按一下 R3，触发光遇布局操作；不是按秒等待 */
    var gamepadPressR3 by mutableStateOf(prefs.gamepadPressR3)

    /** 当前 15 键映射：内置用固定表，自定义用保存的 15 项 */
    var gamepadMapping by mutableStateOf(prefs.activeGamepadMapping)

    fun setGamepadStartDelay(ms: Int) {
        prefs.gamepadStartDelayMs = ms
        gamepadStartDelayMs = prefs.gamepadStartDelayMs
    }

    /** 调试页开关：只控制调试页/调试入口，不碰正在跑的手柄模式。 */
    fun setDebugVisibility(on: Boolean) {
        prefs.debugVisible = on
        debugVisible = on
    }

    /** 调试页开关：显示/隐藏手柄模式。关掉时把正在跑的手柄模式一起停掉。 */
    fun setGamepadVisibility(on: Boolean) {
        val wasGamepad = gamepadMode
        prefs.gamepadVisible = on
        gamepadVisible = on
        if (!on && wasGamepad) {
            gamepadMode = false
            com.skyfire.piano.core.Playback.update { it.copy(gamepadMode = false) }
            com.skyfire.piano.core.play.ShellPlayback.shutdown()
        }
    }

    fun selectGamepadPressR3(on: Boolean) {
        prefs.gamepadPressR3 = on
        gamepadPressR3 = prefs.gamepadPressR3
    }

    /** 自定义手柄：改第 index 个音对应的物理按键；重复目标会对调。 */
    fun selectGamepadNote(index: Int, input: com.skyfire.piano.core.keys.GamepadInput) {
        prefs.gamepadCustomMap = com.skyfire.piano.core.keys.GamepadMap
            .replaceAt(prefs.gamepadCustomMap, index, input)
        gamepadMapping = prefs.activeGamepadMapping
        if (gamepadMode) com.skyfire.piano.core.play.ShellPlayback.warm(ctx)
    }

    fun selectGamepadSkipBack(skip: Boolean) {
        prefs.gamepadSkipBack = skip
        gamepadSkipBack = prefs.gamepadSkipBack
        if (gamepadMode) com.skyfire.piano.core.play.ShellPlayback.warm(ctx)
    }

    fun selectGamepadProfile(profile: com.skyfire.piano.core.keys.GamepadProfile) {
        prefs.setGamepadProfile(profile)
        gamepadProfile = prefs.activeGamepadProfile
        gamepadMapping = prefs.activeGamepadMapping
        if (gamepadMode) {
            com.skyfire.piano.core.play.ShellPlayback.warm(ctx)
        }
    }

    /** 键盘或手柄：都按音高索引发输入，都不需要标定 */
    val keyMode: Boolean get() = keyboardMode || gamepadMode

    /** 当前演奏方式：touch / keyboard / gamepad */
    val inputMode: String
        get() = when {
            keyboardMode -> "keyboard"
            gamepadMode -> "gamepad"
            else -> "touch"
        }

    /** 键盘后端：uinput / uhid，仅键盘模式生效 */
    var keyboardBackend by mutableStateOf(prefs.keyboardBackend)
    val keyboardBackendLabel: String
        get() = if (keyboardBackend == "uhid") "UHID" else "uinput"

    /** 键盘方案：内置 15 键 + 用户自定义方案 */
    var keyboardProfiles by mutableStateOf(prefs.allKeyboardProfiles())
    var keyboardProfileId by mutableStateOf(prefs.keyboardProfileId)
    val keyboardProfile: KeyboardProfile
        get() = KeyboardProfiles.find(keyboardProfiles, keyboardProfileId)

    fun refreshKeyboardProfiles() {
        keyboardProfiles = prefs.allKeyboardProfiles()
    }

    fun selectKeyboardProfile(profile: KeyboardProfile) {
        keyboardProfileId = profile.id
        prefs.keyboardProfileId = profile.id
    }

    fun saveKeyboardProfile(profile: KeyboardProfile) {
        if (profile.builtin) return
        val users = prefs.userKeyboardProfiles().toMutableList()
        val i = users.indexOfFirst { it.id == profile.id }
        if (i >= 0) users[i] = profile else users.add(profile)
        prefs.saveKeyboardProfiles(users)
        refreshKeyboardProfiles()
    }

    fun deleteKeyboardProfile(profile: KeyboardProfile) {
        if (profile.builtin) return
        val users = prefs.userKeyboardProfiles().filterNot { it.id == profile.id }
        prefs.saveKeyboardProfiles(users)
        if (keyboardProfileId == profile.id) {
            keyboardProfileId = KeyboardProfiles.BUILTIN_ID
            prefs.keyboardProfileId = KeyboardProfiles.BUILTIN_ID
        }
        refreshKeyboardProfiles()
    }

    /** 两条路的授权状态，设置页两行分别显示 */
    var shizukuOk by mutableStateOf(false)
    var rootOk by mutableStateOf(false)
    var shizukuImpl by mutableStateOf("未检测")
    var rootImpl by mutableStateOf("未检测")

    /** 拟人化抖动 */
    var humanize by mutableStateOf(prefs.humanize)
    var humanTimeMs by mutableStateOf(prefs.humanTimeMs)
    var humanPressMs by mutableStateOf(prefs.humanPressMs)
    var humanDrift by mutableStateOf(prefs.humanDrift)
    var humanChordSpreadMs by mutableStateOf(prefs.humanChordSpreadMs)
    var humanBreathMs by mutableStateOf(prefs.humanBreathMs)
    var humanTailMs by mutableStateOf(prefs.humanTailMs)

    /** 二级页面：null = 主界面，"humanize" = 拟人化参数页 */
    var sub by mutableStateOf<String?>(null)

    /** 「编辑」页签选中的那一首：只解析这一个文件 */
    var editorFile by mutableStateOf<java.io.File?>(null)

    /** 编辑后往哪存：曲库目录 + 原始文件名（非 txt 时 editorFile 是缓存里的转换产物） */
    var editorSaveDir by mutableStateOf<java.io.File?>(null)
    var editorSaveBase by mutableStateOf<String?>(null)

    /** 玻璃的两个独立开关 */
    var navBlur by mutableStateOf(prefs.navBlur)

    /** 预测性返回开关：关掉后二级页只做普通滑出，不跟手 */
    var predictiveBack by mutableStateOf(prefs.predictiveBack)

    /** 调试设置：外观页显示 Material 3 / Apple 这些默认藏起来的引擎。 */
    var revealHiddenEngines by mutableStateOf(prefs.revealHiddenEngines)

    /** 键间距（px）与据此算出的漂移半径，设置页直接显示给人看 */
    // 读一下 layoutRev：自动标定保存新点后这里会失效重算，设置里的数字跟着变
    val keySpacing: Float
        get() = layoutCached()?.spacing ?: 0f
    val driftPx: Float
        get() = (layoutCached()?.humanizeRadius ?: 1f) * humanDrift
    val keyWidth: Float
        get() = layoutCached()?.keyW ?: 0f
    val keyHeight: Float
        get() = layoutCached()?.keyH ?: 0f

    /** auto / shizuku / root */
    var injectBackend by mutableStateOf(prefs.injectBackend)

    /** 注入进程当前状态（Shizuku · evdev 直写 之类），进程起来后才准 */
    var shellDetail by mutableStateOf("未启动")

    /**
     * 特权后端在界面上的叫法。
     *
     * 「ADB 注入」只在走 Shizuku / adb shell 时准确；拿到 root 之后实际是
     * 往触摸屏节点直写 evdev 事件，界面上还写 ADB 就误导人了。
     */
    val privilegedLabel: String
        get() = when {
            gamepadMode -> "手柄"
            keyboardMode -> "键盘"
            injectBackend == "root" -> "root 注入"
            injectBackend == "shizuku" -> "ADB 注入"
            // auto：按实际跑起来的权限判断（shellDetail 形如「root · evdev 直写」）
            shellDetail.startsWith("root") -> "root 注入"
            else -> "ADB 注入"
        }

    /** 当前真正在用的后端：无障碍 / 手柄 / 键盘 / root 注入 / ADB 注入 */
    val injectLabel: String
        get() = when {
            gamepadMode && shellBackend != "none" -> "手柄模式"
            keyboardMode && shellBackend != "none" -> "键盘模式"
            shellMode -> privilegedLabel
            else -> "无障碍"
        }

    val anyBackend: Boolean get() = shizukuOk || rootOk

    val navFloating: Boolean get() = navStyle == NAV_FLOATING

    /** 底栏要给内容让出的高度（不放在 Scaffold 的 bottomBar 里，悬浮态要能压在内容上） */
    val navContentInset: androidx.compose.ui.unit.Dp
        get() = when {
            // 开了玻璃就让内容从底栏底下穿过去，玻璃后面才有东西可糊；
            // 不开玻璃的话老老实实让开，别把最后一条压住
            navFloating && navGlass -> 52.dp
            navFloating -> 84.dp
            else -> 76.dp
        }

    /** 「无法解析」页：解析不了的文件从这里挪到单独目录 */
    var badFiles by mutableStateOf<List<BadFile>>(emptyList())
    var badBusy by mutableStateOf(false)

    /** 设置页的滚动位置：从二级页回来不该跳回最上面 */
    val settingsScroll = androidx.compose.foundation.ScrollState(0)

    private val subScrolls = HashMap<String, androidx.compose.foundation.ScrollState>()

    /** 每个二级页自己的滚动位置，按 key 记住（来回切换都还在原处） */
    fun subScroll(key: String): androidx.compose.foundation.ScrollState =
        subScrolls.getOrPut(key) { androidx.compose.foundation.ScrollState(0) }

    /**
     * 「导入乐谱」的进度和结果放在这里，不放在页面里：
     * 页面是二级页，一返回就整个被销毁，remember 的东西跟着没了 —— 导入完退出去再进来
     * 结果就空了。挂在 MainState 上能一直留到用户自己点「清空」。
     */
    private val importScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var importBusy by mutableStateOf(false)
        private set
    var importDone by mutableIntStateOf(0)
        private set
    var importTotal by mutableIntStateOf(0)
        private set
    var importLabel by mutableStateOf("")
        private set
    var importReport by mutableStateOf<ImportReport?>(null)
        private set
    fun clearImport() {
        importReport = null
        importDone = 0
        importTotal = 0
        importLabel = ""
    }

    /** 挑中的压缩包有密码时，把包名放这儿，界面拿它弹输入框 */
    var importPasswordFor by mutableStateOf<String?>(null)
        private set
    private var pendingImportUris: List<android.net.Uri> = emptyList()
    private var pendingImportPassword: String? = null

    /** 包超过默认上限（2000 条 / 256MB）时放这儿，界面问一句「整包导入吗」 */
    var importTooBig by mutableStateOf<com.skysheet.ArchiveTooBig?>(null)
        private set

    /** 导入放到 MainState 的 scope 里跑，中途退出页面也不会把任务掐掉 */
    fun startImport(uris: List<android.net.Uri>, password: String? = null) {
        if (importBusy || uris.isEmpty()) return
        if (password == null) {
            // 先扫一眼有没有加密包：有就先要密码，别导到一半才失败
            importBusy = true
            importReport = null
            importDone = 0
            importTotal = uris.size
            importLabel = "看看压缩包要不要密码"
            importScope.launch {
                val locked = withContext(Dispatchers.IO) { firstEncrypted(uris) }
                importBusy = false
                importLabel = ""
                if (locked != null) {
                    pendingImportUris = uris
                    importPasswordFor = locked
                } else {
                    runImport(uris, null)
                }
            }
            return
        }
        runImport(uris, password)
    }

    /** 弹窗里点了「解密并导入」 */
    fun submitImportPassword(pwd: String) {
        val uris = pendingImportUris
        importPasswordFor = null
        pendingImportUris = emptyList()
        if (uris.isEmpty() || pwd.isBlank()) return
        startImport(uris, pwd)
    }

    fun cancelImportPassword() {
        importPasswordFor = null
        pendingImportUris = emptyList()
        toast("没输密码，这次没导")
    }

    private fun runImport(
        uris: List<android.net.Uri>,
        password: String?,
        limits: com.skysheet.Archive.Limits = com.skysheet.Archive.Limits.DEFAULT,
    ) {
        importBusy = true
        importReport = null
        importDone = 0
        importTotal = 0
        importLabel = ""
        importScope.launch {
            val res = try {
                withContext(Dispatchers.IO) {
                    ScoreImporter.run(ctx, prefs.sheetPath, repo, uris, { d, t, l ->
                        importDone = d
                        if (t > 0) importTotal = t
                        importLabel = l
                    }, password, limits)
                }
            } catch (e: com.skysheet.ArchiveTooBig) {
                // 超过默认上限：这次写的已经撤掉了，问一句再决定
                importBusy = false
                importDone = 0
                importTotal = 0
                importLabel = ""
                pendingImportUris = uris
                pendingImportPassword = password
                importTooBig = e
                return@launch
            } catch (e: com.skysheet.ArchiveError) {
                // 包里某条有问题（可疑路径 / 数据坏了 / 要密码）只该报一句，绝不能把 App 带崩
                importBusy = false
                importDone = 0
                importTotal = 0
                importLabel = ""
                importReport = com.skyfire.piano.data.ImportReport(
                    dir = prefs.sheetPath,
                    lines = listOf(
                        com.skyfire.piano.data.ImportLine(
                            "压缩包",
                            com.skyfire.piano.data.ImportStatus.FAIL,
                            e.message ?: "压缩包打不开",
                        )
                    ),
                    okCount = 0,
                    skipCount = 0,
                    failCount = 1,
                )
                toast("这个包没导完：${e.message ?: "压缩包有问题"}")
                return@launch
            }
            importReport = res
            importBusy = false
            importDone = 0
            importTotal = res.ok
            importLabel = ""
            refreshBad()
            toast("导入完成：进库 ${res.ok} 首")
        }
    }

    /** 弹窗里点了「整包导入」：用宽松上限重来一遍 */
    fun confirmBigImport() {
        val uris = pendingImportUris
        val pwd = pendingImportPassword
        importTooBig = null
        pendingImportUris = emptyList()
        pendingImportPassword = null
        if (uris.isNotEmpty()) runImport(uris, pwd, com.skysheet.Archive.Limits.RELAXED)
    }

    fun cancelBigImport() {
        importTooBig = null
        pendingImportUris = emptyList()
        pendingImportPassword = null
        toast("这个包先没导")
    }

    /** 挑中的文件里第一个加密压缩包的名字（没有就 null） */
    private fun firstEncrypted(uris: List<android.net.Uri>): String? = uris.firstNotNullOfOrNull { u ->
        val name = runCatching {
            ctx.contentResolver.query(u, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) c.getString(i) else null
            }
        }.getOrNull() ?: return@firstNotNullOfOrNull null
        val lower = name.lowercase()
        if (com.skysheet.Archive.EXT.none { lower.endsWith(it) }) return@firstNotNullOfOrNull null
        val head = runCatching {
            ctx.contentResolver.openInputStream(u)?.use { input ->
                val buf = ByteArray(512 * 1024)
                var n = 0
                while (n < buf.size) {
                    val r = input.read(buf, n, buf.size - n)
                    if (r <= 0) break
                    n += r
                }
                buf.copyOf(n)
            }
        }.getOrNull() ?: return@firstNotNullOfOrNull null
        // 头部还不够判断（zip 的加密标记在中央目录里，通常在尾部）——整份读一遍
        val all = if (head.size < 64 * 1024) {
            runCatching {
                ctx.contentResolver.openInputStream(u)?.use { it.readBytes() }
            }.getOrNull() ?: head
        } else head
        if (com.skysheet.Archive.isEncrypted(all)) name else null
    }

    var a11yOn by mutableStateOf(A11y.isEnabled(ctx))
    /** 系统里是「已启用」但服务没绑上（被杀/刚升级）时，界面要能区分出来 */
    var serviceConnected by mutableStateOf(com.skyfire.piano.core.Playback.controller != null)
    var allFiles by mutableStateOf(Storage.hasAllFilesAccess())
    var overlayOk by mutableStateOf(android.provider.Settings.canDrawOverlays(ctx))

    /** 高级功能开着（有特权后端且开关打开）时，不需要无障碍也算就绪 */
    val shellMode: Boolean get() = (shellTap || keyMode) && shellBackend != "none"

    /** 「可以开始演奏」的判据：要么 shell 注入可用，要么无障碍真的连上了 */
    val serviceOk: Boolean get() = shellMode || (a11yOn && serviceConnected)

    /** 标定在悬浮窗里完成，靠这个版本号触发主界面重组。 */
    var layoutRev by mutableIntStateOf(0)

    val layoutComplete: Boolean
        get() = layoutCached()?.complete == true

    // prefs.layout() 会解析 JSON；设置页和状态卡都会读它，别让每次重组都重新解析。
    private var layoutCacheRev = Int.MIN_VALUE
    private var layoutCacheRows = -1
    private var layoutCache: KeyLayout? = null

    fun layoutCached(): KeyLayout? {
        val rows = prefs.keyRows
        val keyCount = prefs.touchKeyCount(rows)
        if (layoutCacheRev != layoutRev || layoutCacheRows != keyCount) {
            layoutCache = prefs.layout(rows, keyCount, prefs.touchCols(rows))
            layoutCacheRev = layoutRev
            layoutCacheRows = keyCount
        }
        return layoutCache
    }

    /**
     * 演奏/预装谱面用的布局。
     *
     * 键盘模式不需要坐标：没标定也返回一个空布局，让引擎照常走按键路径；
     * 触摸模式仍要求完整标定。
     */
    fun effectiveLayout(): KeyLayout? {
        val l = layoutCached()
        return when {
            keyboardMode -> {
                // 键盘模式不用坐标；键数跟当前键盘方案走，而不是触摸标定的 prefs.keyRows
                KeyLayout.empty(keyboardProfile.keyRows, keyboardProfile.keyCount, keyboardProfile.cols)
            }
            gamepadMode -> {
                // 手柄模式固定 15 键，和游戏默认手柄布局一一对应
                KeyLayout.empty(com.skyfire.piano.core.sheet.KeyRows.K15, 15, 5)
            }
            else -> l?.takeIf { it.complete }
        }
    }

    /** 探一次 Shizuku / root 的授权状态（会 spawn su，别在主线程反复调） */
    fun refreshBackends() {
        shizukuOk = com.skyfire.piano.shizuku.ShellAccess.shizukuReady()
        rootOk = com.skyfire.piano.shizuku.ShellAccess.rootReady()
        shizukuImpl = com.skyfire.piano.shizuku.ShellAccess.describeShizuku(rootOk)
        rootImpl = com.skyfire.piano.shizuku.ShellAccess.describeRoot(rootOk)
        shellBackend = when {
            com.skyfire.piano.shizuku.ShellAccess.hasShizukuPermission() -> "Shizuku"
            rootOk -> "root"
            else -> "none"
        }
        shellDetail = com.skyfire.piano.core.play.ShellPlayback.detail
    }

    fun refreshPermissions() {
        a11yOn = A11y.isEnabled(ctx)
        serviceConnected = com.skyfire.piano.core.Playback.controller != null
        shellDetail = com.skyfire.piano.core.play.ShellPlayback.detail
        allFiles = Storage.hasAllFilesAccess()
        overlayOk = android.provider.Settings.canDrawOverlays(ctx)
    }

    private var storageChecked = false

    /** 扫描请求合并：启动、回前台、导入、云曲库可能同时来，排一轮就够了 */
    private val refreshLock = Mutex()
    private var refreshQueued = false

    /** 首次扫描前把旧曲库迁到 Sky音乐/曲库，建好其它目录，并把索引里的旧路径一起迁走。 */
    private suspend fun ensureStorage() {
        if (storageChecked) return
        storageChecked = true
        withContext(Dispatchers.IO) {
            // 先迁移再建目录：ensureLayout 会建出空的 曲库/，让迁移误以为目标已存在
            val moved = StoragePaths.migrateLegacyLayout(prefs)
            StoragePaths.ensureLayout()
            moved.forEach { old -> repo.migrateIndex(old, StoragePaths.libraryPath()) }
        }
    }

    suspend fun refreshSongs() {
        refreshQueued = true
        refreshLock.withLock {
            // 等锁期间如果又有人点了刷新，跑完这轮还要再补一轮，别把新文件漏掉
            while (refreshQueued) {
                refreshQueued = false
                refreshSongsOnce()
            }
        }
    }

    private suspend fun refreshSongsOnce() {
        ensureStorage()
        loading = true
        // 先吐上次索引的快照：不 listFiles、不逐首 stat，界面首帧就能先显示列表。
        // 随后的 scan 会用真实目录校正，并继续走原来的逐批回调。
        if (songs.isEmpty()) {
            val cached = withContext(Dispatchers.IO) { repo.cachedSnapshot() }
            if (cached.isNotEmpty()) {
                songs = cached
                songsRev++
            }
        }
        // 一万多首冷扫要几十秒，扫到一批就先列出来，别让人对着「正在读取」干等
        songs = runCatching {
            repo.scan { partial, _, _ -> songs = partial; songsRev++ }
        }.getOrDefault(emptyList())
        songsRev++
        loading = false
    }

    /** 云曲库总开关：默认关闭；关闭时不显示入口，也不允许请求网络。 */
    var cloudEnabled by mutableStateOf(prefs.cloudEnabled)

    /** 是否允许 http:// 插件；默认关闭，只接受 HTTPS。 */
    var cloudAllowHttp by mutableStateOf(prefs.cloudAllowHttp)

    /** 切换 HTTP 插件开关：立即重建插件列表，避免旧 HTTP 插件继续留在内存里。 */
    fun applyCloudAllowHttp(allowed: Boolean) {
        if (cloudAllowHttp == allowed) return
        cloudAllowHttp = allowed
        prefs.cloudAllowHttp = allowed
        if (!cloudEnabled) return
        cloudPlugins = emptyList()
        cloudPlugin = null
        cloudSongs = emptyList()
        cloudError = null
        cloudLoading = false
        cloudLoadingMore = false
        cloudHasMore = false
        cloudSearchLoadingMore = false
        resetCloudSearch()
        cloudRemoteFavorites = emptySet()
        cloudFavoritesRev++
        cloudIndexVersions.clear()
        cloudCache.clear()
        cloudMoreCache.clear()
        cloudApis.clear()
        ensureCloudLoaded(force = true)
    }

    /** 当前会话的云曲库状态；同一插件列表缓存复用，切分类不重复拉。 */
    var cloudPlugins by mutableStateOf<List<CloudPlugin>>(emptyList())
    var cloudPluginsLoading by mutableStateOf(false)
    /** 插件列表是否已经读过磁盘（列表 + Keystore 解密），管理页据此避免重复读取。 */
    private var cloudPluginsLoaded = false
    /** 插件安装包目录，和插件列表一起缓存；只有手动刷新或安装后才重读。 */
    var cloudPacks by mutableStateOf<List<java.io.File>>(emptyList())
    private var cloudPacksLoaded = false

    fun ensureCloudPluginList(force: Boolean = false) {
        if (!force && cloudPluginsLoaded) return
        cloudPluginsLoading = true
        importScope.launch {
            val list = withContext(Dispatchers.IO) { CloudPluginStore.installed(ctx) }
            cloudPlugins = list
            cloudPluginsLoaded = true
            cloudPluginsLoading = false
        }
    }

    fun reloadCloudPluginList() {
        cloudPluginsLoaded = false
        ensureCloudPluginList(force = true)
    }

    fun ensureCloudPacks(force: Boolean = false) {
        if (!force && cloudPacksLoaded) return
        importScope.launch {
            cloudPacks = withContext(Dispatchers.IO) { CloudPluginStore.packsIn() }
            cloudPacksLoaded = true
        }
    }
    var cloudPlugin by mutableStateOf<CloudPlugin?>(null)
    /** 云曲库管理页里点开的预览插件；null 表示没在预览 */
    var cloudViewPlugin by mutableStateOf<CloudPlugin?>(null)
    /** 设置页当前分类；放在 MainState 里，进二级页再返回不会重置成「常用」 */
    var settingsCategory by mutableStateOf("常用")
    var cloudSongs by mutableStateOf<List<String>>(emptyList())
    /** 云曲库收藏版本号；收藏/取消后 +1，当前插件的列表据此重算。 */
    var cloudFavoritesRev by mutableIntStateOf(0)
    /** 手动上传完整收藏列表是否正在请求；按钮据此显示「上传中…」。 */
    var cloudFavoritesUploading by mutableStateOf(false)
    /** 插件声明的云端收藏（只读），和本地收藏分开保存。 */
    var cloudRemoteFavorites by mutableStateOf<Set<String>>(emptySet())
    private val cloudIndexVersions = HashMap<String, String>()
    var cloudLoading by mutableStateOf(false)
    var cloudLoadingMore by mutableStateOf(false)
    var cloudHasMore by mutableStateOf(false)
    var cloudError by mutableStateOf<String?>(null)
    var cloudBusy by mutableStateOf<String?>(null)
    var cloudSearchResults by mutableStateOf<List<String>?>(null)
    var cloudSearching by mutableStateOf(false)
    var cloudSearchError by mutableStateOf<String?>(null)
    var cloudSearchHasMore by mutableStateOf(false)
    var cloudSearchLoadingMore by mutableStateOf(false)
    private var cloudSearchPage = 1
    private val searchPageSize = 200
    private var cloudSearchJob: Job? = null
    private var cloudSearchSeq = 0
    private val cloudCache = HashMap<String, List<String>>()
    private val cloudMoreCache = HashMap<String, Boolean>()
    private val cloudApis = HashMap<String, CloudApi>()

    fun applyCloudEnabled(enabled: Boolean) {
        if (cloudEnabled == enabled) return
        cloudEnabled = enabled
        prefs.cloudEnabled = enabled
        if (!enabled) {
            cloudPlugins = emptyList()
            cloudPluginsLoading = false
            cloudPlugin = null
            cloudSongs = emptyList()
            cloudError = null
            cloudLoading = false
            cloudLoadingMore = false
            cloudHasMore = false
            cloudBusy = null
            cloudSearchJob?.cancel()
            cloudSearchJob = null
            cloudSearchSeq++
            cloudSearchResults = null
            cloudSearching = false
            cloudSearchError = null
            cloudSearchHasMore = false
            cloudSearchLoadingMore = false
            cloudSearchPage = 1
            cloudRemoteFavorites = emptySet()
            cloudFavoritesRev++
            cloudFavoritesUploading = false
            cloudIndexVersions.clear()
            cloudCache.clear()
            cloudMoreCache.clear()
            cloudApis.clear()
        }
    }

    fun localCloudFavoritesFor(pluginId: String): Set<String> = prefs.cloudFavoritesFor(pluginId)

    fun remoteCloudFavoritesFor(pluginId: String): Set<String> =
        if (pluginId == cloudPlugin?.id) cloudRemoteFavorites else emptySet()

    fun cloudFavoritesFor(pluginId: String): Set<String> =
        localCloudFavoritesFor(pluginId) + remoteCloudFavoritesFor(pluginId)

    fun toggleCloudFavorite(pluginId: String, name: String): Boolean {
        val added = prefs.toggleCloudFavorite(pluginId, name)
        cloudFavoritesRev++
        pushCloudFavorite(pluginId, name, added)
        return added
    }

    /**
     * 只有插件声明 favoritesSync 时才写回；失败只记日志，不影响本地收藏。
     * list 模式发送本地收藏 + 已读到的远端收藏，避免把服务器原有收藏覆盖掉。
     */
    private fun pushCloudFavorite(pluginId: String, name: String, added: Boolean) {
        val plugin = cloudPlugin?.takeIf { it.id == pluginId }
            ?: cloudPlugins.firstOrNull { it.id == pluginId }
            ?: return
        val api = cloudApis.getOrPut(plugin.id) { CloudApis.forPlugin(plugin) }
        if (!api.canSyncFavorites) return
        val remote = if (pluginId == cloudPlugin?.id) cloudRemoteFavorites else emptySet()
        val all = prefs.cloudFavoritesFor(pluginId) + remote
        importScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { api.syncFavorites(name, added, all) }
            }.onFailure {
                Logx.log("云曲库", "收藏写回失败（${plugin.id}）：${it.message}")
            }
        }
    }

    fun toggleCloudFavorite(name: String): Boolean {
        val plugin = cloudPlugin ?: return false
        return toggleCloudFavorite(plugin.id, name)
    }

    /**
     * 手动把当前插件的完整收藏列表上传一次。
     * 不受 add/list 模式限制；add 插件也能在服务端已有数据时做一次全量校准。
     */
    fun syncCloudFavoritesNow() {
        val plugin = cloudPlugin ?: run {
            toast("请先安装云曲库插件")
            return
        }
        val api = cloudApis.getOrPut(plugin.id) { CloudApis.forPlugin(plugin) }
        if (!api.canSyncFavorites) {
            toast("当前插件未启用收藏写回")
            return
        }
        if (cloudFavoritesUploading) return
        val remote = if (plugin.id == cloudPlugin?.id) cloudRemoteFavorites else emptySet()
        val all = prefs.cloudFavoritesFor(plugin.id) + remote
        cloudFavoritesUploading = true
        importScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { api.syncFavoritesList(all) }
            }
            cloudFavoritesUploading = false
            result.onSuccess { sent ->
                if (sent) toast("收藏列表已上传")
                else toast("收藏接口未启用")
            }.onFailure {
                Logx.log("云曲库", "收藏列表上传失败（${plugin.id}）：${it.message}")
                toast("收藏列表上传失败：${it.message ?: "未知错误"}")
            }
        }
    }

    /** 云曲库 tab 每次进入时调用：刷新插件列表，并加载当前分类。 */
    private var cloudEnsureJob: Job? = null
    fun ensureCloudLoaded(force: Boolean = false) {
        if (!cloudEnabled) return
        cloudEnsureJob?.cancel()
        cloudPluginsLoading = true
        cloudEnsureJob = importScope.launch {
            // 插件 JSON + Keystore 解密不要放主线程；只有首次或强制刷新才读盘，
            // 之后 tab 切换直接复用 cloudPlugins。
            val list = if (!force && cloudPluginsLoaded) {
                cloudPlugins
            } else {
                withContext(Dispatchers.IO) { CloudPluginStore.installed(ctx) }.also {
                    cloudPluginsLoaded = true
                }
            }
            cloudPluginsLoading = false
            if (!cloudEnabled) return@launch
            cloudPlugins = list
            if (list.isEmpty()) {
                cloudPlugin = null
                cloudSongs = emptyList()
                cloudError = "尚未安装云曲库插件，请前往「云曲库 → 管理插件」安装"
                return@launch
            }
            val current = list.firstOrNull { it.id == prefs.lastCloudPlugin }
                ?: cloudPlugin?.let { old -> list.firstOrNull { it.id == old.id } }
                ?: list.first()
            cloudPlugin = current
            prefs.lastCloudPlugin = current.id
            loadCloud(current, force)
        }
    }

    fun selectCloudPlugin(plugin: CloudPlugin) {
        if (!cloudEnabled) return
        cloudPlugin = plugin
        prefs.lastCloudPlugin = plugin.id
        cloudRemoteFavorites = emptySet()
        cloudFavoritesRev++
        cloudFavoritesUploading = false
        resetCloudSearch()
        loadCloud(plugin, false)
    }

    fun refreshCloud() {
        if (!cloudEnabled) return
        val plugin = cloudPlugin ?: run { ensureCloudLoaded(force = true); return }
        cloudCache.remove(plugin.id)
        cloudMoreCache.remove(plugin.id)
        cloudApis.remove(plugin.id)
        resetCloudSearch()
        loadCloud(plugin, force = true)
    }

    private fun resetCloudSearch() {
        cloudSearchJob?.cancel()
        cloudSearchJob = null
        cloudSearchSeq++
        cloudSearchResults = null
        cloudSearching = false
        cloudSearchError = null
        cloudSearchHasMore = false
        cloudSearchLoadingMore = false
        cloudSearchPage = 1
    }

    /**
     * 搜索框变化时调用。支持服务端搜索的曲库（目前是小鱼）走 `obscure_search`，
     * 不支持的仍在界面本地过滤已加载列表。防抖 350ms，避免每敲一个字发请求。
     */
    fun searchCloud(raw: String) {
        if (!cloudEnabled) return
        val query = raw.trim()
        val plugin = cloudPlugin ?: return
        val api = cloudApis[plugin.id] ?: return
        cloudSearchJob?.cancel()
        cloudSearchJob = null
        cloudSearchSeq++
        val seq = cloudSearchSeq
        if (query.isEmpty() || !api.canSearch) {
            cloudSearchResults = null
            cloudSearching = false
            cloudSearchError = null
            cloudSearchHasMore = false
            cloudSearchLoadingMore = false
            cloudSearchPage = 1
            return
        }
        cloudSearching = true
        cloudSearchError = null
        cloudSearchHasMore = false
        cloudSearchLoadingMore = false
        cloudSearchPage = 1
        cloudSearchJob = importScope.launch {
            delay(350)
            val result = runCatching {
                withContext(Dispatchers.IO) { api.search(query, 1, searchPageSize) }
            }
            if (seq != cloudSearchSeq) return@launch
            cloudSearching = false
            result.onSuccess {
                cloudSearchResults = it
                cloudSearchHasMore = it.size >= searchPageSize
                cloudSearchError = null
            }.onFailure {
                cloudSearchResults = null
                cloudSearchHasMore = false
                cloudSearchError = it.message ?: "搜索失败"
            }
        }
    }

    /** 搜索结果超过 200 首时继续翻页；和列表的「加载更多」分开。 */
    fun loadMoreCloudSearch() {
        if (!cloudEnabled || cloudSearchLoadingMore || !cloudSearchHasMore) return
        val plugin = cloudPlugin ?: return
        val api = cloudApis[plugin.id] ?: return
        val keyword = query.trim()
        if (keyword.isEmpty()) return
        val next = cloudSearchPage + 1
        val seq = cloudSearchSeq
        cloudSearchLoadingMore = true
        importScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { api.search(keyword, next, searchPageSize) }
            }
            cloudSearchLoadingMore = false
            if (seq != cloudSearchSeq || cloudPlugin?.id != plugin.id) return@launch
            result.onSuccess { added ->
                if (added.isNotEmpty()) {
                    cloudSearchResults = (cloudSearchResults.orEmpty() + added).distinct().sorted()
                }
                cloudSearchPage = next
                cloudSearchHasMore = added.size >= searchPageSize
            }.onFailure {
                cloudSearchError = it.message ?: "加载更多搜索结果失败"
            }
        }
    }

    private fun loadCloud(plugin: CloudPlugin, force: Boolean) {
        if (!force) {
            cloudCache[plugin.id]?.let {
                if (cloudPlugin?.id == plugin.id) {
                    cloudSongs = it
                    cloudHasMore = cloudMoreCache[plugin.id] == true
                    cloudError = null
                    cloudLoading = false
                    cloudLoadingMore = false
                    val api = cloudApis[plugin.id] ?: CloudApis.forPlugin(plugin).also { api ->
                        cloudApis[plugin.id] = api
                    }
                    loadRemoteFavorites(api, plugin)
                }
                return
            }
        }
        resetCloudSearch()
        cloudLoading = true
        cloudLoadingMore = false
        cloudError = null
        importScope.launch {
            val api = cloudApis[plugin.id] ?: CloudApis.forPlugin(plugin).also {
                cloudApis[plugin.id] = it
            }
            // 有缓存就先亮出来（没有版本接口的插件也缓存），再去后台刷新。
            val cached = withContext(Dispatchers.IO) { CloudIndexCache.read(ctx, plugin.id) }
            // 先把本地索引亮出来，再去校验版本；不要为了一个很小的版本接口
            // 让整页停在「正在读取云端曲库」。版本不同再后台替换。
            if (cached != null) {
                cloudCache[plugin.id] = cached.songs
                cloudMoreCache[plugin.id] = cached.hasMore
                cloudIndexVersions[plugin.id] = cached.version
                if (cloudPlugin?.id == plugin.id) {
                    cloudSongs = cached.songs
                    cloudHasMore = cached.hasMore
                    cloudLoading = false
                    cloudLoadingMore = false
                    cloudError = null
                }
            }
            var versionHint: String? = null
            if (cached != null && plugin.indexVersionPath.isNotBlank()) {
                val remoteVersion = runCatching {
                    withContext(Dispatchers.IO) { api.indexVersion() }
                }.getOrNull()
                if (remoteVersion != null && remoteVersion == cached.version) {
                    loadRemoteFavorites(api, plugin)
                    return@launch
                }
                if (remoteVersion == null) {
                    // 版本接口暂时不可用：按本地缓存显示，避免整库重新拉一遍。
                    if (cloudPlugin?.id == plugin.id) {
                        toast("索引版本校验失败，先显示本地缓存")
                    }
                    loadRemoteFavorites(api, plugin)
                    return@launch
                }
                versionHint = remoteVersion
                if (cloudPlugin?.id == plugin.id) {
                    toast("云曲库有新版本，正在更新…")
                }
            }

            val result = runCatching {
                withContext(Dispatchers.IO) {
                    api.list { partial ->
                        // 分页插件第一页先显示；回调在 IO 线程，切回主线程。
                        importScope.launch {
                            if (cloudPlugin?.id == plugin.id) {
                                cloudSongs = partial
                                cloudLoading = false
                                cloudError = null
                            }
                        }
                    }
                }
            }
            result.onSuccess { songs ->
                cloudCache[plugin.id] = songs
                cloudMoreCache[plugin.id] = api.canLoadMore
                if (cloudPlugin?.id == plugin.id) {
                    cloudSongs = songs
                    cloudHasMore = api.canLoadMore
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
                        CloudIndexCache.write(ctx, plugin.id, version, songs, api.canLoadMore)
                    }
                }
                loadRemoteFavorites(api, plugin)
            }.onFailure {
                if (cloudPlugin?.id == plugin.id) {
                    cloudLoading = false
                    cloudHasMore = false
                    cloudError = it.message ?: "读取云曲库失败"
                }
            }
        }
    }

    private fun loadRemoteFavorites(api: CloudApi, plugin: CloudPlugin) {
        if (!api.canRemoteFavorites) {
            if (cloudPlugin?.id == plugin.id) {
                cloudRemoteFavorites = emptySet()
                cloudFavoritesRev++
            }
            return
        }
        importScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { api.remoteFavorites() }
            }
            if (cloudPlugin?.id != plugin.id) return@launch
            result.onSuccess {
                cloudRemoteFavorites = it.toSet()
                cloudFavoritesRev++
            }
        }
    }

    /** 分页型曲库（目前是小鱼）继续加载下一页。 */
    fun loadMoreCloud() {
        if (!cloudEnabled || cloudLoading || cloudLoadingMore || !cloudHasMore) return
        val plugin = cloudPlugin ?: return
        val api = cloudApis[plugin.id] ?: return
        cloudLoadingMore = true
        importScope.launch {
            val added = runCatching {
                withContext(Dispatchers.IO) { api.loadMore() }
            }.getOrElse {
                cloudLoadingMore = false
                if (cloudPlugin?.id == plugin.id) toast("加载更多失败：${it.message ?: "未知错误"}")
                return@launch
            }
            cloudLoadingMore = false
            if (cloudPlugin?.id != plugin.id) return@launch
            // 两边本来就有序：归并 O(n)，别每次点击都 distinct()+sorted() 全排
            // （17,399 首 JVM 实测 10ms，主线程上 15–40ms）。
            val merged = if (added.isEmpty()) cloudSongs
            else withContext(Dispatchers.Default) { mergeSorted(cloudSongs, added) }
            cloudSongs = merged
            cloudCache[plugin.id] = merged
            cloudHasMore = api.canLoadMore
            cloudMoreCache[plugin.id] = cloudHasMore
            cloudIndexVersions[plugin.id]?.let { version ->
                // 写盘在主线程以外：以前每次加载更多都在 Main.immediate 里重写整份缓存
                withContext(Dispatchers.IO) { CloudIndexCache.write(ctx, plugin.id, version, merged, cloudHasMore) }
            }
        }
    }

    /**
     * 主界面点一首云端曲：先下载到专用云曲库目录（已存在就复用，不再请求），
     * 然后进入和本地曲库一样的预览页；真正开始弹由用户在预览页点播放。
     */
    fun openCloudSong(name: String) {
        if (cloudBusy != null) return
        val plugin = cloudPlugin ?: CloudPluginStore.installed(ctx).firstOrNull() ?: run {
            toast("还没有安装云曲库插件")
            return
        }
        cloudBusy = name
        importScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val existing = CloudLibrary.existingFile(plugin, name)
                    val file = existing ?: run {
                        val raw = CloudApis.forPlugin(plugin).fetch(name)
                        CloudLibrary.save(ctx, prefs, plugin, name, raw)
                    }
                    val info = repo.reparse(file.absolutePath)
                    info to (existing != null)
                }
            }
            cloudBusy = null
            result.onSuccess { (info, reused) ->
                // 记下云端身份：二级页的收藏要写进 cloud_favorites，列表才看得到
                openedCloud = CloudRef(plugin.id, name)
                opened = info
                toast(
                    if (reused) "已在云曲库，打开预览"
                    else "已下载到云曲库，先预览再点播放"
                )
            }.onFailure {
                toast("云端曲库读取失败：${it.message ?: "未知错误"}")
            }
        }
    }

    /**
     * 在线曲谱下载完成后只打开详情页，停留在「试听/开始演奏」的暂停状态。
     * 不再调用 playCloudSheet()，避免点一首云端曲就立刻把游戏拉到前台。
     */
    suspend fun openDownloadedFile(file: java.io.File, cloud: CloudRef? = null) {
        val info = withContext(Dispatchers.IO) { repo.reparse(file.absolutePath) }
        openedCloud = cloud
        opened = info
    }

    /**
     * 云曲库直接弹奏：不落本地文件，解析完直接交给当前注入引擎并打开游戏/悬浮面板。
     *
     * @return false 表示前置条件不满足（已 toast 提示）
     */
    fun playCloudSheet(sheet: Sheet): Boolean {
        val layout = effectiveLayout()
        if (layout == null) {
            toast("先标定 ${prefs.touchKeyCount()} 个琴键位置")
            return false
        }
        if (keyboardMode) {
            val profile = keyboardProfile
            if (!profile.complete) {
                toast("键盘方案「${profile.name}」还有键没设置")
                return false
            }
            if (sheet.keyCount != profile.keyCount) {
                toast("当前键盘方案是 ${profile.keyCount} 键，和谱面的 ${sheet.keyCount} 键不一致")
                return false
            }
        }
        if (gamepadMode && !GamepadMap.supportsKeyCount(sheet.keyCount)) {
            toast("手柄模式只支持 15 键谱面，这首是 ${sheet.keyCount} 键")
            return false
        }
        val controller = com.skyfire.piano.core.Playback.controller
        if (controller == null) {
            if (shellMode) com.skyfire.piano.core.play.ShellPlayback.warm(ctx)
            toast(if (shellMode) "注入进程还在起，稍等一下再试" else "先开启演奏服务")
            return false
        }
        if (!overlayOk) {
            toast("先授予悬浮窗权限")
            return false
        }
        sheet.warning?.let { toast(it) }
        controller.play(sheet, layout)
        com.skyfire.piano.service.OverlayService.show(ctx)
        launchGame()
        toast("正在弹「${sheet.title}」")
        return true
    }

    /** 尽量把光遇拉到前台；没有安装就留在 App 里，面板仍可操作。 */
    private fun launchGame() {
        val pkg = com.skyfire.piano.core.play.GameDetect.preferredGamePackage(ctx, prefs.gamePackage)
        val intent = pkg?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
        if (intent != null) {
            runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
            }
        }
    }

    suspend fun refreshBad() {
        badFiles = runCatching { repo.badFiles() }.getOrDefault(emptyList())
    }

    /** 挪走一批坏文件（确认弹窗在 UI 层，这里只负责干活） */
    suspend fun moveBad(paths: List<String>) {
        if (paths.isEmpty() || badBusy) return
        badBusy = true
        val res = runCatching { repo.quarantine(paths) }.getOrNull()
        badBusy = false
        refreshBad()
        toast(
            when {
                res == null -> "移动失败"
                res.failed == 0 -> "已挪走 ${res.moved} 个文件到「无法解析」"
                else -> "挪走 ${res.moved} 个，${res.failed} 个失败"
            }
        )
    }

    fun visibleSongs(favoritesOnly: Boolean = tab == 1): List<SongInfo> {
        // prefs.favorites 每次读都会复制一份 Set；别放在 filter/count 的 lambda 里逐条取
        val favs = prefs.favorites
        val base = if (favoritesOnly) songs.filter { favs.contains(it.path) } else songs
        val q = query.trim()
        if (q.isEmpty()) return base
        return base.filter { it.name.contains(q, ignoreCase = true) }
    }

    val favoriteCount: Int
        get() {
            val favs = prefs.favorites
            return songs.count { favs.contains(it.path) }
        }

    /** 收藏/取消收藏：除了写 prefs，还要让列表和底栏角标知道该重算了 */
    fun toggleFavorite(path: String): Boolean {
        val added = prefs.toggleFavorite(path)
        favoritesRev++
        return added
    }

    /** 从本地曲库打开：清掉上一首留下的云端身份 */
    fun openSong(info: SongInfo) {
        openedCloud = null
        opened = info
        previewOpen = false
    }

    /** 二级页返回：两样一起清，避免下一首误用上一首的云端身份 */
    fun closeOpened() {
        opened = null
        openedCloud = null
        previewOpen = false
    }

    /**
     * 二级页右上角星星。
     *
     * 云端下载的谱面按路径收藏没有意义：它不在本地曲库目录里，云曲库列表和「收藏」
     * 筛选读的是 cloud_favorites。以前这里一律写路径收藏，所以点了星星、回到云曲库
     * 还是「收藏 0」。有云端身份就写云端收藏，本地谱面保持原样。
     */
    fun toggleOpenedFavorite(): Boolean {
        val info = opened ?: return false
        val ref = openedCloud
        if (ref != null) {
            val added = toggleCloudFavorite(ref.pluginId, ref.name)
            // 旧版本把云曲库文件按路径收藏过；顺手对齐一下，免得两边星星状态打架
            val favs = prefs.favorites
            if (added && info.path !in favs) {
                prefs.favorites = favs + info.path
                favoritesRev++
            } else if (!added && info.path in favs) {
                prefs.favorites = favs - info.path
                favoritesRev++
            }
            return added
        }
        val added = prefs.toggleFavorite(info.path)
        favoritesRev++
        return added
    }

    fun toast(text: String) {
        message = text
    }
}
