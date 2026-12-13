package com.skyfire.piano.data

import android.content.Context
import android.content.SharedPreferences
import com.skyfire.piano.core.keys.GamepadInput
import com.skyfire.piano.core.keys.GamepadMap
import com.skyfire.piano.core.keys.GamepadProfile
import com.skyfire.piano.core.keys.GamepadProfiles
import com.skyfire.piano.core.keys.KeyLayout
import com.skyfire.piano.core.keys.KeyboardProfile
import com.skyfire.piano.core.keys.KeyboardProfiles
import com.skyfire.piano.core.sheet.KeyMapping
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.SustainMode

/**
 * 全部设置都落 SharedPreferences：没有数据库、没有网络、启动只读一次。
 * 键位布局按 14/15/21 键分别存 JSON（旧版单段 `key_layout` 会迁移），切换方案不会互相覆盖。
 */
class Prefs private constructor(private val sp: SharedPreferences) {

    var sheetPath: String
        get() = sp.getString(K_SHEET_PATH, null) ?: DEFAULT_SHEET_PATH
        set(v) = sp.edit().putString(K_SHEET_PATH, v).apply()

    /** 磁盘上真实存着的曲库路径；null = 用户从没改过，走默认值。 */
    val storedSheetPath: String?
        get() = sp.getString(K_SHEET_PATH, null)

    /** 格式转换的输出目录（SAF 树 URI）；空 = 就用曲库目录 */
    var toolOutTree: String?
        get() = sp.getString(K_TOOL_OUT_TREE, null)
        set(v) = sp.edit().putString(K_TOOL_OUT_TREE, v).apply()

    /** 上面那个目录显示用的名字 */
    var toolOutName: String?
        get() = sp.getString(K_TOOL_OUT_NAME, null)
        set(v) = sp.edit().putString(K_TOOL_OUT_NAME, v).apply()

    var keyRows: KeyRows
        get() = KeyRows.byName(sp.getString(K_ROWS, null)) ?: KeyRows.K15
        set(v) = sp.edit().putString(K_ROWS, v.keyCount.toString()).apply()

    /** 触摸模式自定义键数；0 表示沿用 [keyRows] 预设。 */
    var touchKeyCount: Int
        get() = sp.getInt(K_TOUCH_KEY_COUNT, 0).coerceIn(0, 32)
        set(v) = sp.edit().putInt(K_TOUCH_KEY_COUNT, v.coerceIn(0, 32)).apply()

    /** 触摸模式自定义列数；0 表示沿用 [keyRows] 预设。 */
    var touchCols: Int
        get() = sp.getInt(K_TOUCH_COLS, 0).coerceIn(0, 32)
        set(v) = sp.edit().putInt(K_TOUCH_COLS, v.coerceIn(0, 32)).apply()

    fun touchKeyCount(rows: KeyRows = keyRows): Int =
        touchKeyCount.takeIf { it in 1..32 } ?: rows.keyCount

    fun touchCols(rows: KeyRows = keyRows): Int =
        touchCols.takeIf { it in 1..32 } ?: rows.cols

    var speed: Float
        get() = sp.getFloat(K_SPEED, 1f).coerceIn(0.1f, 3f)
        set(v) = sp.edit().putFloat(K_SPEED, v.coerceIn(0.1f, 3f)).apply()

    var sustain: SustainMode
        get() = SustainMode.byName(sp.getString(K_SUSTAIN, null))
        set(v) = sp.edit().putString(K_SUSTAIN, v.name).apply()

    /** 最短按压时长（ms）；0 = 按屏幕刷新率自动（一帧）。 */
    var pressFloorMs: Int
        get() = sp.getInt(K_PRESS_FLOOR, 0)
        set(v) = sp.edit().putInt(K_PRESS_FLOOR, v.coerceIn(0, 200)).apply()

    /**
     * shell/root 注入是否使用整首绝对时间轴。
     * 关掉就退回旧窗口派发，作为兼容/排障开关；无障碍始终走窗口。
     */
    var absoluteTimeline: Boolean
        get() = sp.getBoolean(K_ABS_TIMELINE, true)
        set(v) = sp.edit().putBoolean(K_ABS_TIMELINE, v).apply()

    /** 演奏声部：full / melody_harmony / melody。 */
    var voiceMode: String
        get() = sp.getString(K_VOICE_MODE, "full") ?: "full"
        set(v) = sp.edit().putString(K_VOICE_MODE, v).apply()

    /** 超出当前键数：fold（折八度）/ skip（跳过）/ nearest（夹到最近键）。 */
    var outOfRangeMode: String
        get() = sp.getString(K_OUT_OF_RANGE, com.skyfire.piano.core.sheet.OutOfRangeMode.FOLD)
            ?: com.skyfire.piano.core.sheet.OutOfRangeMode.FOLD
        set(v) = sp.edit().putString(K_OUT_OF_RANGE, v).apply()

    /** 悬浮面板背景不透明度（40-100），文字本身不透明 */
    var overlayAlpha: Int
        get() = sp.getInt(K_OVERLAY_ALPHA, 100).coerceIn(40, 100)
        set(v) = sp.edit().putInt(K_OVERLAY_ALPHA, v.coerceIn(40, 100)).apply()

    var antiMistouch: Boolean
        get() = sp.getBoolean(K_ANTI_MISTOUCH, true)
        set(v) = sp.edit().putBoolean(K_ANTI_MISTOUCH, v).apply()

    /** 离开游戏时：pause=暂停可继续 / stop=停止 / off=不处理。 */
    var leaveGameAction: String
        get() = sp.getString(K_LEAVE_GAME_ACTION, "pause") ?: "pause"
        set(v) = sp.edit().putString(K_LEAVE_GAME_ACTION, v).apply()

    /**
     * 用户手动指定的游戏包名。空 = 自动识别已知服/渠道包；
     * 渠道服或改包名的客户端放进这个字段后，启动、离开判定都以它为准。
     */
    var gamePackage: String
        get() = sp.getString(K_GAME_PACKAGE, "") ?: ""
        set(v) = sp.edit().putString(K_GAME_PACKAGE, v.trim()).apply()

    var volumeKey: Boolean
        get() = sp.getBoolean(K_VOLUME_KEY, false)
        set(v) = sp.edit().putBoolean(K_VOLUME_KEY, v).apply()

    /** 演奏时音量上键的动作；旧版 volumeKey=true 时迁移成「播放 / 暂停」。 */
    var volumeUpAction: String
        get() = sp.getString(K_VOL_UP_ACTION, null)
            ?: if (volumeKey) VolumeAction.TOGGLE.id else VolumeAction.NONE.id
        set(v) = sp.edit().putString(K_VOL_UP_ACTION, v).apply()

    var volumeDownAction: String
        get() = sp.getString(K_VOL_DOWN_ACTION, null)
            ?: if (volumeKey) VolumeAction.TOGGLE.id else VolumeAction.NONE.id
        set(v) = sp.edit().putString(K_VOL_DOWN_ACTION, v).apply()

    /** 后台保护：常驻前台服务 + 通知，降低被系统回收的概率 */
    var keepAlive: Boolean
        get() = sp.getBoolean(K_KEEP_ALIVE, false)
        set(v) = sp.edit().putBoolean(K_KEEP_ALIVE, v).apply()

    /** 音量键功能总开关；关掉后按键完全交还系统 */
    var volumeKeysEnabled: Boolean
        get() = sp.getBoolean(K_VOL_ENABLED, false)
        set(v) = sp.edit().putBoolean(K_VOL_ENABLED, v).apply()

    /** 音量键实现：auto（无障碍优先）/ a11y / root / shizuku */
    var volumeKeySource: String
        get() = sp.getString(K_VOL_SOURCE, "auto") ?: "auto"
        set(v) = sp.edit().putString(K_VOL_SOURCE, v).apply()

    /** root/Shizuku 下是否拦掉系统音量变化；无障碍始终拦截 */
    var volumeBlock: Boolean
        get() = sp.getBoolean(K_VOL_BLOCK, true)
        set(v) = sp.edit().putBoolean(K_VOL_BLOCK, v).apply()

    var theme: String
        get() = sp.getString(K_THEME, "system") ?: "system"
        set(v) = sp.edit().putString(K_THEME, v).apply()

    /** 界面语言：auto 跟随系统 / zh 简体中文 / en English */
    var lang: String
        get() = sp.getString(K_LANG, "auto") ?: "auto"
        set(v) = sp.edit().putString(K_LANG, v).apply()

    /** 界面引擎：miuix / material */
    var themeEngine: String
        get() = sp.getString(K_THEME_ENGINE, "coui") ?: "coui"
        set(v) = sp.edit().putString(K_THEME_ENGINE, v).apply()

    /** 激进 COUI：COUI 引擎下优先用组件库，关闭自定义绘制的状态卡/标题 */
    var couiAggressive: Boolean
        get() = sp.getBoolean(K_COUI_AGGRESSIVE, false)
        set(v) = sp.edit().putBoolean(K_COUI_AGGRESSIVE, v).apply()

    /** 桌面图标样式（alias 的 id）：default / aurora / night / sakura */
    var appIcon: String
        get() = sp.getString(K_APP_ICON, "default") ?: "default"
        set(v) = sp.edit().putString(K_APP_ICON, v).apply()

    /** 桌面图标是否跟随系统取色（Android 13+ 主题化图标） */
    var appIconDynamic: Boolean
        get() = sp.getBoolean(K_APP_ICON_DYNAMIC, false)
        set(v) = sp.edit().putBoolean(K_APP_ICON_DYNAMIC, v).apply()

    /** 自定义主题色（ARGB）；0 = 用引擎默认色 */
    var seedColor: Int
        get() = sp.getInt(K_SEED_COLOR, 0)
        set(v) = sp.edit().putInt(K_SEED_COLOR, v).apply()

    /** 取色风格：TonalSpot / Vibrant / ... */
    var paletteStyle: String
        get() = sp.getString(K_PALETTE_STYLE, "TonalSpot") ?: "TonalSpot"
        set(v) = sp.edit().putString(K_PALETTE_STYLE, v).apply()

    /** 取色规范：Spec2021 / Spec2025 */
    var colorSpec: String
        get() = sp.getString(K_COLOR_SPEC, "Spec2021") ?: "Spec2021"
        set(v) = sp.edit().putString(K_COLOR_SPEC, v).apply()

    /** 预测性返回：手势拖动时二级页跟手（Android 13+） */
    var predictiveBack: Boolean
        get() = sp.getBoolean(K_PREDICTIVE_BACK, true)
        set(v) = sp.edit().putBoolean(K_PREDICTIVE_BACK, v).apply()

    /** 点按按钮、设置行、底栏时的轻振动；关掉后全局不再触发。 */
    var haptics: Boolean
        get() = sp.getBoolean(K_HAPTICS, true)
        set(v) = sp.edit().putBoolean(K_HAPTICS, v).apply()

    /** 调试开关：外观页里显示默认藏起来的 Material 3 / Apple 引擎。 */
    var revealHiddenEngines: Boolean
        get() = sp.getBoolean(K_REVEAL_ENGINES, false)
        set(v) = sp.edit().putBoolean(K_REVEAL_ENGINES, v).apply()

    /** 深色模式下用纯黑背景（AMOLED） */
    var amoled: Boolean
        get() = sp.getBoolean(K_AMOLED, false)
        set(v) = sp.edit().putBoolean(K_AMOLED, v).apply()

    /** 底栏形态：docked 贴底 / floating 悬浮胶囊 */
    var navStyle: String
        get() = sp.getString(K_NAV_STYLE, "docked") ?: "docked"
        set(v) = sp.edit().putString(K_NAV_STYLE, v).apply()

    /** 悬浮底栏的液态玻璃效果 */
    /** 液态玻璃总开关（折射 + 高光）；模糊另有开关，两个可以各开各的 */
    var navGlass: Boolean
        get() = sp.getBoolean(K_NAV_GLASS, true)
        set(v) = sp.edit().putBoolean(K_NAV_GLASS, v).apply()

    /** 背景模糊：关掉就只剩半透明底色（省电，低端机也稳） */
    var navBlur: Boolean
        get() = sp.getBoolean(K_NAV_BLUR, true)
        set(v) = sp.edit().putBoolean(K_NAV_BLUR, v).apply()

    /** 试听/预览共用音色；默认钢琴。 */
    var instrument: String
        get() = sp.getString("instrument", "Piano") ?: "Piano"
        set(v) = sp.edit().putString("instrument", v).apply()

    /** 拟人化：时间抖动幅度（ms，0 = 不抖） */
    var humanTimeMs: Int
        get() = sp.getInt(K_HUMAN_TIME, 6)
        set(v) = sp.edit().putInt(K_HUMAN_TIME, v).apply()

    /** 拟人化：按压时长抖动（ms） */
    var humanPressMs: Int
        get() = sp.getInt(K_HUMAN_PRESS, 4)
        set(v) = sp.edit().putInt(K_HUMAN_PRESS, v).apply()

    /** 拟人化：同一和弦内各音的散开幅度（ms，0=完全不散） */
    var humanChordSpreadMs: Int
        get() = sp.getInt(K_HUMAN_CHORD_SPREAD, 0).coerceIn(0, 12)
        set(v) = sp.edit().putInt(K_HUMAN_CHORD_SPREAD, v.coerceIn(0, 12)).apply()

    /** 拟人化：整首曲子的慢速节奏呼吸（ms，0=关） */
    var humanBreathMs: Int
        get() = sp.getInt(K_HUMAN_BREATH, 0).coerceIn(0, 12)
        set(v) = sp.edit().putInt(K_HUMAN_BREATH, v.coerceIn(0, 12)).apply()

    /** 拟人化：长音尾音随机延长（ms，0=关） */
    var humanTailMs: Int
        get() = sp.getInt(K_HUMAN_TAIL, 0).coerceIn(0, 20)
        set(v) = sp.edit().putInt(K_HUMAN_TAIL, v.coerceIn(0, 20)).apply()

    /** 拟人化：落点漂移倍率，0=关 0.5=小 1=中 1.5=大 */
    var humanDrift: Float
        get() = sp.getFloat(K_HUMAN_DRIFT, 1f)
        set(v) = sp.edit().putFloat(K_HUMAN_DRIFT, v).apply()

    /** 全局字体缩放：0.9 小 / 1.0 标准 / 1.15 大（外观 → 文字大小） */
    var fontScale: Float
        get() = sp.getFloat(K_FONT_SCALE, 1f).coerceIn(0.85f, 1.3f)
        set(v) = sp.edit().putFloat(K_FONT_SCALE, v.coerceIn(0.85f, 1.3f)).apply()

    /** 全局背景：none / Backdrops 预设 id / custom（相册图片） */
    var backdrop: String
        get() = sp.getString(K_BACKDROP, "none") ?: "none"
        set(v) = sp.edit().putString(K_BACKDROP, v).apply()

    /** custom 背景的图片 URI（持久授权） */
    var backdropUri: String
        get() = sp.getString(K_BACKDROP_URI, "") ?: ""
        set(v) = sp.edit().putString(K_BACKDROP_URI, v).apply()

    var backdropBlur: Float
        get() = sp.getFloat(K_BACKDROP_BLUR, 0.35f).coerceIn(0f, 1f)
        set(v) = sp.edit().putFloat(K_BACKDROP_BLUR, v.coerceIn(0f, 1f)).apply()

    var backdropDim: Float
        get() = sp.getFloat(K_BACKDROP_DIM, 0.25f).coerceIn(0f, 1f)
        set(v) = sp.edit().putFloat(K_BACKDROP_DIM, v.coerceIn(0f, 1f)).apply()

    /** 主页状态卡贴纸：JSON 数组，坐标/尺寸都是卡片比例，换屏幕不跑位。 */
    /** 首页状态卡的自定义背景图（filesDir 下的绝对路径；null = 用主题色） */
    var homeCardImage: String?
        get() = sp.getString(K_HOME_CARD_IMAGE, null)
        set(v) = sp.edit().putString(K_HOME_CARD_IMAGE, v).apply()

    var heroStickers: String
        get() = sp.getString(K_HERO_STICKERS, "[]") ?: "[]"
        set(v) = sp.edit().putString(K_HERO_STICKERS, v).apply()

    /** 动态取色：从系统壁纸（Monet）推整套配色 */
    var dynamicColor: Boolean
        get() = sp.getBoolean(K_DYNAMIC_COLOR, true)
        set(v) = sp.edit().putBoolean(K_DYNAMIC_COLOR, v).apply()

    /** 底栏要不要显示「编辑」页签（默认关，开了才出现） */
    var editorTab: Boolean
        get() = sp.getBoolean(K_EDITOR_TAB, false)
        set(v) = sp.edit().putBoolean(K_EDITOR_TAB, v).apply()

    /**
     * 高级功能：用 Shizuku / root 直接注入触摸，不依赖无障碍服务。
     * 开关只在有特权后端时才会显示（见 SettingsTab）。
     */
    var shellTap: Boolean
        get() = sp.getBoolean(K_SHELL_TAP, false)
        set(v) = sp.edit().putBoolean(K_SHELL_TAP, v).apply()

    /** 拟人化：时间轴轻微抖动 + 按压缩放 + 落点微噪，别每个音都一模一样 */
    var humanize: Boolean
        get() = sp.getBoolean(K_HUMANIZE, false)
        set(v) = sp.edit().putBoolean(K_HUMANIZE, v).apply()

    /**
     * 键盘模式：用 Shizuku/root 起一个虚拟键盘，按 15 键布局发按键，
     * 不注入触摸、不需要键位标定。落点漂移在这种模式下没有意义。
     */
    var keyboardMode: Boolean
        get() = sp.getBoolean(K_KEYBOARD_MODE, false)
        set(v) {
            val e = sp.edit().putBoolean(K_KEYBOARD_MODE, v)
            if (v) e.putBoolean(K_GAMEPAD_MODE, false)
            e.apply()
        }

    /**
     * 手柄模式：起一个虚拟手柄（uinput），按光遇默认手柄布局发 15 个音。
     * 和键盘模式互斥；只支持 15 键谱面，需要 root（/dev/uinput）。
     */
    var gamepadMode: Boolean
        get() = gamepadVisible && sp.getBoolean(K_GAMEPAD_MODE, false)
        set(v) {
            val e = sp.edit().putBoolean(K_GAMEPAD_MODE, v && gamepadVisible)
            if (v) e.putBoolean(K_KEYBOARD_MODE, false)
            e.apply()
        }

    /** 手柄模式默认隐藏；只有调试页开关打开后才显示相关入口。 */
    var gamepadVisible: Boolean
        get() = sp.getBoolean(K_GAMEPAD_VISIBLE, false)
        set(v) = sp.edit()
            .putBoolean(K_GAMEPAD_VISIBLE, v)
            .putBoolean(K_GAMEPAD_MODE, false)
            .apply()

    /** 调试页默认隐藏；只有关于页版本号连点 5 次打开。和手柄开关分开。 */
    var debugVisible: Boolean
        get() = sp.getBoolean(K_DEBUG_VISIBLE, false)
        set(v) = sp.edit().putBoolean(K_DEBUG_VISIBLE, v).apply()

    /** 当前演奏方式：touch / keyboard / gamepad。 */
    val inputMode: String
        get() = when {
            keyboardMode -> "keyboard"
            gamepadMode -> "gamepad"
            else -> "touch"
        }

    /** 只保留 Xbox 360 一套身份；旧版本选的 DS4/自定义都归一到 Xbox 360。 */
    val gamepadPreset: String
        get() = GamepadProfiles.XBOX360

    private var gamepadName: String
        get() = sp.getString(K_GAMEPAD_NAME, GamepadProfiles.default.name) ?: GamepadProfiles.default.name
        set(v) = sp.edit().putString(K_GAMEPAD_NAME, GamepadProfiles.normalizeName(v)).apply()

    private var gamepadVendor: Int
        get() = sp.getInt(K_GAMEPAD_VENDOR, GamepadProfiles.default.vendorId)
        set(v) = sp.edit().putInt(K_GAMEPAD_VENDOR, v.coerceIn(0, 0xFFFF)).apply()

    private var gamepadProduct: Int
        get() = sp.getInt(K_GAMEPAD_PRODUCT, GamepadProfiles.default.productId)
        set(v) = sp.edit().putInt(K_GAMEPAD_PRODUCT, v.coerceIn(0, 0xFFFF)).apply()

    private var gamepadVersion: Int
        get() = sp.getInt(K_GAMEPAD_VER, GamepadProfiles.default.deviceVersion)
        set(v) = sp.edit().putInt(K_GAMEPAD_VER, v.coerceIn(0, 0xFFFF)).apply()

    private var gamepadPhys: String
        get() = sp.getString(K_GAMEPAD_PHYS, GamepadProfiles.DEFAULT_PHYS) ?: GamepadProfiles.DEFAULT_PHYS
        set(v) = sp.edit().putString(K_GAMEPAD_PHYS, GamepadProfiles.normalizePhys(v)).apply()

    private var gamepadDescriptor: String
        get() = sp.getString(K_GAMEPAD_DESC, "generic") ?: "generic"
        set(v) = sp.edit().putString(K_GAMEPAD_DESC, if (v == "ds4") "ds4" else "generic").apply()

    /** 手柄模式开始弹奏前等多久，留给用户拖动光遇的手柄布局；0 = 立即开始。 */
    var gamepadStartDelayMs: Int
        get() = sp.getInt(K_GAMEPAD_START_DELAY, 5_000).coerceIn(0, 15_000)
        set(v) = sp.edit().putInt(K_GAMEPAD_START_DELAY, v.coerceIn(0, 15_000)).apply()

    /**
     * 光遇里 B/Circle 在非乐器界面常被当作「返回」；开着时跳过第 10 个音（B），
     * 避免自动弹奏把乐器顶回世界。关掉才弹 B。
     */
    var gamepadSkipBack: Boolean
        get() = sp.getBoolean(K_GAMEPAD_SKIP_BACK, true)
        set(v) = sp.edit().putBoolean(K_GAMEPAD_SKIP_BACK, v).apply()

    /** 开始前长按 R3；实测 R3 会循环光遇的多套布局方案，默认关闭。 */
    var gamepadPressR3: Boolean
        get() = sp.getBoolean(K_GAMEPAD_PRESS_R3, false)
        set(v) = sp.edit().putBoolean(K_GAMEPAD_PRESS_R3, v).apply()

    /** 自定义手柄的 15 音 → 物理输入映射；内置预设不读它。 */
    var gamepadCustomMap: List<GamepadInput>
        get() = GamepadMap.decode(sp.getString(K_GAMEPAD_CUSTOM_MAP, ""))
        set(v) = sp.edit().putString(K_GAMEPAD_CUSTOM_MAP, GamepadMap.encode(v)).apply()

    /** 现在只提供 Xbox 360；自定义映射已移除，固定用默认 15 键。 */
    val activeGamepadMapping: List<GamepadInput>
        get() = GamepadMap.notes15

    /** 现在只提供 Xbox 360 一套身份。 */
    val activeGamepadProfile: GamepadProfile
        get() = GamepadProfiles.xbox360

    /** 只接受 Xbox 360；其他预设/自定义一律归一到 Xbox 360。 */
    fun setGamepadProfile(profile: GamepadProfile) {
        sp.edit().putString(K_GAMEPAD_PRESET, GamepadProfiles.XBOX360).apply()
    }

    /** 一次写入两个开关，避免两次 apply 之间出现「两个都开」的中间态。 */
    fun setInputMode(mode: String) {
        val m = when (mode) {
            "keyboard" -> "keyboard"
            "gamepad" -> if (gamepadVisible) "gamepad" else "touch"
            else -> "touch"
        }
        sp.edit()
            .putBoolean(K_KEYBOARD_MODE, m == "keyboard")
            .putBoolean(K_GAMEPAD_MODE, m == "gamepad")
            .apply()
    }

    /** 键盘后端：uinput（默认，直接 input 事件）或 uhid（HID 描述符/bitmap） */
    var keyboardBackend: String
        get() = when (sp.getString(K_KEYBOARD_BACKEND, "uinput")) {
            "uhid" -> "uhid"
            else -> "uinput"
        }
        set(v) = sp.edit().putString(K_KEYBOARD_BACKEND, if (v == "uhid") "uhid" else "uinput").apply()

    /** 当前键盘方案 id；空/失效时回到内置 15 键。 */
    var keyboardProfileId: String
        get() = sp.getString(K_KEYBOARD_PROFILE_ID, "") ?: ""
        set(v) = sp.edit().putString(K_KEYBOARD_PROFILE_ID, v).apply()

    fun userKeyboardProfiles(): List<KeyboardProfile> =
        KeyboardProfiles.decode(sp.getString(K_KEYBOARD_PROFILES, "") ?: "")

    fun saveKeyboardProfiles(profiles: List<KeyboardProfile>) {
        sp.edit().putString(K_KEYBOARD_PROFILES, KeyboardProfiles.encode(profiles)).apply()
    }

    fun allKeyboardProfiles(): List<KeyboardProfile> =
        KeyboardProfiles.withBuiltin(userKeyboardProfiles())

    fun activeKeyboardProfile(): KeyboardProfile =
        KeyboardProfiles.find(allKeyboardProfiles(), keyboardProfileId)

    /** 注入走哪条路：auto / shizuku / root（root 优先 evdev） */
    var injectBackend: String
        get() = sp.getString(K_INJECT_BACKEND, "auto") ?: "auto"
        set(v) = sp.edit().putString(K_INJECT_BACKEND, v).apply()

    var lastSheet: String?
        get() = sp.getString(K_LAST_SHEET, null)
        set(v) = sp.edit().putString(K_LAST_SHEET, v).apply()

    var migrated: Boolean
        get() = sp.getBoolean(K_MIGRATED, false)
        set(v) = sp.edit().putBoolean(K_MIGRATED, v).apply()

    /** 首次启动的免责协议：读完 5 秒并点同意后才置 true */
    var disclaimerAccepted: Boolean
        get() = sp.getBoolean(K_DISCLAIMER, false)
        set(v) = sp.edit().putBoolean(K_DISCLAIMER, v).apply()

    /** 云曲库总开关：默认关闭，开启时才显示入口并允许联网。 */
    var cloudEnabled: Boolean
        get() = sp.getBoolean(K_CLOUD_ENABLED, false)
        set(v) = sp.edit().putBoolean(K_CLOUD_ENABLED, v).apply()

    /** 上一次选中的云曲库插件 id；主界面和悬浮窗共用，收藏才能落到同一家。 */
    var lastCloudPlugin: String?
        get() = sp.getString(K_LAST_CLOUD_PLUGIN, null)
        set(v) = sp.edit().putString(K_LAST_CLOUD_PLUGIN, v).apply()

    /**
     * 是否允许 http:// 插件。
     *
     * 默认 false，只接受 HTTPS；打开后仍会提示流量不加密，只建议给可信内网/自建服务用。
     * 同步写 [CloudHttpPolicy]，让已经加载到内存里的插件也立即受开关约束。
     */
    var cloudAllowHttp: Boolean
        get() = sp.getBoolean(K_CLOUD_ALLOW_HTTP, false).also { CloudHttpPolicy.allowHttp = it }
        set(v) {
            sp.edit().putBoolean(K_CLOUD_ALLOW_HTTP, v).apply()
            CloudHttpPolicy.allowHttp = v
        }

    var favorites: Set<String>
        get() = sp.getStringSet(K_FAVORITES, emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet(K_FAVORITES, v).apply()

    /** 云曲库收藏：key 为 `<pluginId>\u0000<cloudName>`，与本地路径收藏分开。 */
    var cloudFavorites: Set<String>
        get() = sp.getStringSet(K_CLOUD_FAVORITES, emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet(K_CLOUD_FAVORITES, v).apply()

    fun cloudFavoritesFor(pluginId: String): Set<String> {
        val prefix = "$pluginId\u0000"
        return cloudFavorites.asSequence()
            .filter { it.startsWith(prefix) }
            .map { it.substring(prefix.length) }
            .toSet()
    }

    fun toggleCloudFavorite(pluginId: String, name: String): Boolean {
        val key = "$pluginId\u0000$name"
        val now = cloudFavorites.toMutableSet()
        val added = if (now.contains(key)) {
            now.remove(key); false
        } else {
            now.add(key); true
        }
        cloudFavorites = now
        return added
    }

    /**
     * 监听云端收藏变化。主界面和悬浮窗是两个 Compose 状态树，靠这个把
     * 「在 App 里点星」同步到已经创建好的悬浮面板。
     */
    fun watchCloudFavorites(onChange: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == K_CLOUD_FAVORITES) onChange()
        }
        sp.registerOnSharedPreferenceChangeListener(listener)
        return listener
    }

    fun unwatch(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        sp.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun removeCloudFavorites(pluginId: String) {
        val prefix = "$pluginId\u0000"
        val now = cloudFavorites.filterNot { it.startsWith(prefix) }.toSet()
        if (now.size != cloudFavorites.size) cloudFavorites = now
    }

    var layoutJson: String?
        get() = sp.getString(layoutKey(touchKeyCount(keyRows)), null)
        set(v) {
            sp.edit().putString(layoutKey(touchKeyCount(keyRows)), v).apply()
        }

    /** 谱面 key 字段的映射方式：自动 / 扁平索引 / 行列。 */
    var sheetKeyMapping: KeyMapping
        get() = runCatching { KeyMapping.valueOf(sp.getString(K_MAPPING, null) ?: "AUTO") }
            .getOrDefault(KeyMapping.AUTO)
        set(v) = sp.edit().putString(K_MAPPING, v.name).apply()

    /**
     * 读取指定方案的键位。
     *
     * 每个键数（14/15/21）单独存一份，切换方案不会互相覆盖；旧版只有一个
     * `key_layout`，第一次读到时会迁移到对应键数的槽位，之后仍可切回旧方案。
     */
    fun layout(
        rows: KeyRows = keyRows,
        keyCount: Int = touchKeyCount(rows),
        cols: Int = touchCols(rows),
    ): KeyLayout? {
        val text = sp.getString(layoutKey(keyCount), null)
        if (text != null) {
            val parsed = KeyLayout.fromJson(text)
            if (parsed?.keyCount == keyCount) return parsed
        }
        val legacy = sp.getString(K_LAYOUT, null) ?: return null
        val parsed = KeyLayout.fromJson(legacy) ?: return null
        if (parsed.keyCount != keyCount) return null
        // 只有键数匹配才迁移，避免把 15 键坐标塞进 21 键方案。
        sp.edit().putString(layoutKey(keyCount), legacy).apply()
        return parsed
    }

    fun saveLayout(layout: KeyLayout) {
        // 自定义键数写进独立字段；预设布局则清掉自定义覆盖。
        val custom = layout.keyCount != layout.rows.keyCount || layout.cols != layout.rows.cols
        val edit = sp.edit().putString(K_ROWS, layout.rows.keyCount.toString())
        if (custom) {
            edit.putInt(K_TOUCH_KEY_COUNT, layout.keyCount)
            edit.putInt(K_TOUCH_COLS, layout.cols)
        } else {
            edit.remove(K_TOUCH_KEY_COUNT)
            edit.remove(K_TOUCH_COLS)
        }
        edit.putString(layoutKey(layout.keyCount), layout.toJson()).apply()
    }

    fun toggleFavorite(name: String): Boolean {
        val now = favorites.toMutableSet()
        val added = if (now.contains(name)) {
            now.remove(name); false
        } else {
            now.add(name); true
        }
        favorites = now
        return added
    }

    companion object {
        const val DEFAULT_SHEET_PATH = StoragePaths.DEFAULT_SHEET_PATH

        private const val K_SHEET_PATH = "sheet_path"
        private const val K_TOOL_OUT_TREE = "tool_out_tree"
        private const val K_TOOL_OUT_NAME = "tool_out_name"
        private const val K_ROWS = "key_rows"
        private const val K_SPEED = "speed"
        private const val K_SUSTAIN = "sustain"
        private const val K_PRESS_FLOOR = "press_floor"
        private const val K_ABS_TIMELINE = "absolute_timeline"
        private const val K_VOICE_MODE = "voice_mode"
        private const val K_OUT_OF_RANGE = "out_of_range_mode"
        private const val K_OVERLAY_ALPHA = "overlay_alpha"
        private const val K_ANTI_MISTOUCH = "anti_mistouch"
        private const val K_LEAVE_GAME_ACTION = "leave_game_action"
        private const val K_GAME_PACKAGE = "game_package"
        private const val K_VOLUME_KEY = "volume_key"
        private const val K_VOL_UP_ACTION = "volume_up_action"
        private const val K_VOL_DOWN_ACTION = "volume_down_action"
        private const val K_KEEP_ALIVE = "keep_alive"
        private const val K_VOL_ENABLED = "volume_enabled"
        private const val K_VOL_SOURCE = "volume_source"
        private const val K_VOL_BLOCK = "volume_block"
        private const val K_THEME = "theme"
        private const val K_LANG = "app_lang"
        private const val K_HOME_CARD_IMAGE = "home_card_image"
        private const val K_THEME_ENGINE = "theme_engine"
        private const val K_APP_ICON = "app_icon"
        private const val K_APP_ICON_DYNAMIC = "app_icon_dynamic"
        private const val K_SEED_COLOR = "theme_seed_color"
        private const val K_PALETTE_STYLE = "theme_palette_style"
        private const val K_COLOR_SPEC = "theme_color_spec"
        private const val K_AMOLED = "theme_amoled"
        private const val K_BACKDROP = "theme_backdrop"
        private const val K_BACKDROP_URI = "theme_backdrop_uri"
        private const val K_BACKDROP_BLUR = "theme_backdrop_blur"
        private const val K_BACKDROP_DIM = "theme_backdrop_dim"
        private const val K_HERO_STICKERS = "hero_stickers"
        private const val K_PREDICTIVE_BACK = "predictive_back"
        private const val K_NAV_STYLE = "nav_style"
        private const val K_NAV_GLASS = "nav_glass"
        private const val K_NAV_BLUR = "nav_blur"
        private const val K_HUMAN_TIME = "human_time_ms"
        private const val K_HUMAN_PRESS = "human_press_ms"
        private const val K_HUMAN_DRIFT = "human_drift"
        private const val K_HUMAN_CHORD_SPREAD = "human_chord_spread_ms"
        private const val K_HUMAN_BREATH = "human_breath_ms"
        private const val K_HUMAN_TAIL = "human_tail_ms"
        private const val K_DYNAMIC_COLOR = "dynamic_color"
        private const val K_FONT_SCALE = "font_scale"
        private const val K_EDITOR_TAB = "editor_tab"
        private const val K_SHELL_TAP = "shell_tap"
        private const val K_KEYBOARD_MODE = "keyboard_mode"
        private const val K_GAMEPAD_MODE = "gamepad_mode"
        private const val K_GAMEPAD_VISIBLE = "gamepad_visible"
        private const val K_DEBUG_VISIBLE = "debug_visible"
        private const val K_GAMEPAD_PRESET = "gamepad_preset"
        private const val K_GAMEPAD_NAME = "gamepad_name"
        private const val K_GAMEPAD_VENDOR = "gamepad_vendor"
        private const val K_GAMEPAD_PRODUCT = "gamepad_product"
        private const val K_GAMEPAD_VER = "gamepad_ver"
        private const val K_GAMEPAD_PHYS = "gamepad_phys"
        private const val K_GAMEPAD_DESC = "gamepad_desc"
        private const val K_GAMEPAD_START_DELAY = "gamepad_start_delay"
        private const val K_GAMEPAD_SKIP_BACK = "gamepad_skip_back"
        private const val K_GAMEPAD_PRESS_R3 = "gamepad_press_r3_auto"
        private const val K_GAMEPAD_CUSTOM_MAP = "gamepad_custom_map"
        private const val K_KEYBOARD_BACKEND = "keyboard_backend"
        private const val K_KEYBOARD_PROFILE_ID = "keyboard_profile_id"
        private const val K_KEYBOARD_PROFILES = "keyboard_profiles"
        private const val K_INJECT_BACKEND = "inject_backend"
        private const val K_HUMANIZE = "humanize"
        private const val K_LAST_SHEET = "last_sheet"
        private const val K_MIGRATED = "migrated_v1"
        private const val K_DISCLAIMER = "disclaimer_accepted"
        private const val K_HAPTICS = "haptics"
        private const val K_REVEAL_ENGINES = "reveal_hidden_engines"
        private const val K_COUI_AGGRESSIVE = "coui_aggressive"
        private const val K_CLOUD_ENABLED = "cloud_enabled"
        private const val K_CLOUD_ALLOW_HTTP = "cloud_allow_http"
        private const val K_FAVORITES = "favorites"
        private const val K_CLOUD_FAVORITES = "cloud_favorites"
        private const val K_LAST_CLOUD_PLUGIN = "last_cloud_plugin"
        private const val K_LAYOUT = "key_layout"
        private const val K_LAYOUT_PREFIX = "key_layout_"
        private const val K_TOUCH_KEY_COUNT = "touch_key_count"
        private const val K_TOUCH_COLS = "touch_cols"
        private const val K_MAPPING = "key_mapping"

        private fun layoutKey(keyCount: Int): String = "$K_LAYOUT_PREFIX$keyCount"

        @Volatile
        private var instance: Prefs? = null

        fun get(ctx: Context): Prefs = instance ?: synchronized(this) {
            instance ?: Prefs(ctx.applicationContext.getSharedPreferences("skyfire", Context.MODE_PRIVATE))
                .also { instance = it }
        }
    }
}
