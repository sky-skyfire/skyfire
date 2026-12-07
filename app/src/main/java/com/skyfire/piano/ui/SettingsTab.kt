package com.skyfire.piano.ui

import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import com.skyfire.piano.core.A11y
import com.skyfire.piano.core.volume.VolumeKeyDaemon
import com.skyfire.piano.service.KeepAliveService
import com.skyfire.piano.core.keys.GamepadInput
import com.skyfire.piano.core.keys.GamepadMap
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.play.GameDetect
import com.skyfire.piano.data.StoragePaths
import com.skyfire.piano.core.sheet.SustainMode
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.CardBlock
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.SeparatedGroupCard
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.components.OptionPreference
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.SegmentedRow
import com.skyfire.piano.ui.components.SettingRow
import com.skyfire.piano.ui.components.StatusPill
import com.skyfire.piano.ui.kit.tapHaptic
import com.skyfire.piano.ui.kit.Slider
import com.skyfire.piano.ui.kit.Switch
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.kit.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.WindowDialog

private val SETTINGS_CATEGORIES = listOf("常用", "注入", "曲库", "界面", "后台", "关于")

@Composable
private fun SettingsCategoryChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(if (selected) colors.primary else colors.surfaceVariant)
            .tapHaptic { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) colors.onPrimary else colors.onSurfaceSecondary,
            fontSize = 15.sp,
            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold
            else androidx.compose.ui.text.font.FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
fun SettingsTab(
    state: MainState,
    onToggleA11y: () -> Unit,
    onCalibrate: () -> Unit,
    onRequestOverlay: () -> Unit,
    onOpenFileAccess: () -> Unit,
    onRescan: () -> Unit,
    onOpenProbe: () -> Unit,
    bottomInset: androidx.compose.ui.unit.Dp = 76.dp,
    onShellTapChange: (Boolean) -> Unit = {},
    onInputModeChange: (String) -> Unit = {},
    onKeyboardBackendChange: (String) -> Unit = {},
    onOpenKeyboard: () -> Unit = {},
    onInjectBackendChange: (String) -> Unit = {},
    onHumanizeChange: (Boolean) -> Unit = {},
    onOpenHumanize: () -> Unit = {},
    onOpenImport: () -> Unit = {},
    onGoCloud: () -> Unit = {},
    onCloudPull: (Float) -> Unit = {},
    onCloudRelease: (Float) -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val prefs = state.prefs
    val category = state.settingsCategory
    // 调试模式开启后才在「关于」右边多一个「调试」页；关掉立刻消失
    val categories = remember(state.debugVisible) {
        if (state.debugVisible) SETTINGS_CATEGORIES + "调试" else SETTINGS_CATEGORIES
    }
    val categoryScroll = rememberScrollState()
    LaunchedEffect(state.debugVisible) {
        if (!state.debugVisible && state.settingsCategory == "调试") {
            state.settingsCategory = "关于"
        }
    }
    LaunchedEffect(category, categories.size) {
        if (category == "调试") categoryScroll.animateScrollTo(categoryScroll.maxValue)
    }

    val exportContext = LocalContext.current
    val exportScope = rememberCoroutineScope()
    fun writeExport(uri: android.net.Uri?, build: () -> String, done: String) {
        if (uri == null) return
        exportScope.launch {
            runCatching {
                exportContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(build().toByteArray())
                }
            }.onSuccess { state.toast(done) }
                .onFailure { state.toast("导出失败") }
        }
    }
    val exportSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> writeExport(uri, { com.skyfire.piano.data.Exports.settingsJson(prefs) }, "设置已导出") }
    val exportKeysLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> writeExport(uri, { com.skyfire.piano.data.Exports.keymapJson(prefs) }, "键位已导出") }

    // 设置项本身不是 Compose State，先收成局部 state 再回写 prefs，改动才会立刻重绘
    var rows by remember { mutableStateOf(prefs.keyRows) }
    var touchCustom by remember { mutableStateOf(prefs.touchKeyCount > 0) }
    var showTouchCustom by remember { mutableStateOf(false) }
    var touchCountDraft by remember { mutableStateOf("") }
    var touchColsDraft by remember { mutableStateOf("") }
    var touchError by remember { mutableStateOf<String?>(null) }

    // 手柄身份编辑
    var showGamepadEditor by remember { mutableStateOf(false) }
    var gpNameDraft by remember { mutableStateOf("") }
    var gpVendorDraft by remember { mutableStateOf("") }
    var gpProductDraft by remember { mutableStateOf("") }
    var gpVersionDraft by remember { mutableStateOf("") }
    var gpPhysDraft by remember { mutableStateOf("") }
    var gpError by remember { mutableStateOf<String?>(null) }

    // 自定义手柄的 15 键映射
    var showPadMapEditor by remember { mutableStateOf(false) }
    var padMapSlot by remember { mutableStateOf<Int?>(null) }

    fun openGamepadEditor() {
        val p = state.gamepadProfile
        gpNameDraft = p.name
        gpVendorDraft = com.skyfire.piano.core.keys.GamepadProfiles.formatId(p.vendorId)
        gpProductDraft = com.skyfire.piano.core.keys.GamepadProfiles.formatId(p.productId)
        gpVersionDraft = com.skyfire.piano.core.keys.GamepadProfiles.formatId(p.deviceVersion)
        gpPhysDraft = p.phys
        gpError = null
        showGamepadEditor = true
    }
    fun removeTouchCustomError() { touchError = null }
    var sustain by remember { mutableStateOf(prefs.sustain) }
    var volUp by remember { mutableStateOf(prefs.volumeUpAction) }
    var volSource by remember { mutableStateOf(prefs.volumeKeySource) }
    var volEnabled by remember { mutableStateOf(prefs.volumeKeysEnabled) }
    var keepAlive by remember { mutableStateOf(prefs.keepAlive) }
    var volBlock by remember { mutableStateOf(prefs.volumeBlock) }
    // 守护进程在后台起/停，状态不是 Compose State；设置页开着时定时刷新一下
    var volTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1200)
            volTick++
        }
    }
    val volStatus = remember(volTick) { VolumeKeyDaemon.status }
    var volDown by remember { mutableStateOf(prefs.volumeDownAction) }
    var pressFloor by remember { mutableIntStateOf(prefs.pressFloorMs) }
    var absTimeline by remember { mutableStateOf(prefs.absoluteTimeline) }
    var leaveGameAction by remember { mutableStateOf(prefs.leaveGameAction) }
    var gamePackage by remember { mutableStateOf(prefs.gamePackage) }
    var showGamePicker by remember { mutableStateOf(false) }
    var gameApps by remember { mutableStateOf<List<GameDetect.LaunchableApp>>(emptyList()) }
    val selectedGameLabel = remember(gamePackage) {
        if (gamePackage.isBlank()) "" else {
            GameDetect.displayLabel(GameDetect.appLabel(state.ctx, gamePackage))
        }
    }
    LaunchedEffect(showGamePicker) {
        if (showGamePicker) {
            gameApps = withContext(Dispatchers.IO) {
                GameDetect.launchableApps(state.ctx, prefs.gamePackage)
            }
        }
    }
    var voiceMode by remember { mutableStateOf(prefs.voiceMode) }
    var outOfRange by remember { mutableStateOf(prefs.outOfRangeMode) }
    var overlayAlpha by remember { mutableIntStateOf(prefs.overlayAlpha) }
    var showPath by remember { mutableStateOf(false) }
    var showA11y by remember { mutableStateOf(false) }
    var pathDraft by remember { mutableStateOf(prefs.sheetPath) }
    var showCloudWarning by remember { mutableStateOf(false) }
    // 导入键位：和导出同一套 JSON；读进来后按屏幕比例由 KeyLayout.scaledTo 自动适配
    val importKeysLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        exportScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    exportContext.contentResolver.openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                }.getOrNull()
            }
            val layout = com.skyfire.piano.core.keys.KeyLayout.fromJson(text)
            if (layout == null || layout.points.isEmpty()) {
                state.toast("不是有效的键位文件")
                return@launch
            }
            prefs.saveLayout(layout)
            rows = prefs.keyRows
            touchCustom = prefs.touchKeyCount > 0
            state.layoutRev++
            com.skyfire.piano.core.Playback.update {
                it.copy(layoutVersion = it.layoutVersion + 1)
            }
            state.toast("键位已导入（${layout.keyCount} 键）")
        }
    }
    // 插件目录里有 Keystore 解密，别在每次重组时读盘；先进设置页显示「…」，读完再刷新。
    var installedCount by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) {
        installedCount = withContext(Dispatchers.IO) {
            com.skyfire.piano.data.CloudPluginStore.installed(state.ctx).size
        }
    }
    val scrollState = state.settingsScroll
    val density = androidx.compose.ui.platform.LocalDensity.current
    val topPx = with(density) { 48.dp.toPx() }
    val swipePx = with(density) { 56.dp.toPx() }
    Box(Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(state.settingsCategory) {
                var total = 0f
                var startY = 0f
                var pullingCloud = false
                detectHorizontalDragGestures(
                    onDragStart = { off -> total = 0f; startY = off.y; pullingCloud = false },
                    onHorizontalDrag = { change, drag ->
                        total += drag
                        change.consume()
                        val i = categories.indexOf(state.settingsCategory)
                        // 在「常用」继续往右拖时，直接把父 pager 往外拉，手指跟手，和云曲库滑回设置一致
                        if (!pullingCloud && startY >= topPx && i <= 0 && total > 0f) {
                            pullingCloud = true
                        }
                        if (pullingCloud) onCloudPull(drag)
                    },
                    onDragCancel = {
                        if (pullingCloud) onCloudRelease(0f)
                        pullingCloud = false
                    },
                    onDragEnd = {
                        if (pullingCloud) {
                            onCloudRelease(total)
                            pullingCloud = false
                        } else if (abs(total) > swipePx) {
                            if (startY < topPx) {
                                onGoCloud()
                            } else if (total > 0f) {
                                val i = categories.indexOf(state.settingsCategory)
                                if (i <= 0) onGoCloud() else {
                                    state.settingsCategory = categories[i - 1]
                                    exportScope.launch { scrollState.animateScrollTo(0) }
                                }
                            } else {
                                val i = categories.indexOf(state.settingsCategory)
                                if (i in 0 until categories.lastIndex) {
                                    state.settingsCategory = categories[i + 1]
                                    exportScope.launch { scrollState.animateScrollTo(0) }
                                }
                            }
                        }
                    },
                )
            }
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp)
            .padding(bottom = bottomInset + 16.dp),
    ) {
        com.skyfire.piano.ui.components.HeaderSpacer()
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(categoryScroll)
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            categories.forEach { c ->
                SettingsCategoryChip(
                    text = c,
                    selected = category == c,
                    onClick = {
                        if (category != c) {
                            state.settingsCategory = c
                            exportScope.launch { scrollState.animateScrollTo(0) }
                        }
                    },
                )
            }
        }

        AnimatedContent(
            targetState = category,
            transitionSpec = {
                val from = categories.indexOf(initialState)
                val to = categories.indexOf(targetState)
                val forward = to > from
                val slideSpec = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(300)
                val fadeSpec = androidx.compose.animation.core.tween<Float>(300)
                ((slideInHorizontally(slideSpec) { w -> if (forward) w else -w } + fadeIn(fadeSpec)) togetherWith
                    (slideOutHorizontally(slideSpec) { w -> if (forward) -w / 3 else w / 3 } + fadeOut(fadeSpec)))
                    .using(androidx.compose.animation.SizeTransform(clip = false))
            },
            label = "settings-cat",
        ) { cat ->
            Column {
        if (cat == "常用") {
        SectionHeader("演奏")
        SeparatedGroupCard {
            if (state.keyMode) {
                // 键盘/手柄都不点屏幕，触摸键位方案不适用；留一行说明，避免用户以为坏了
                SettingRow(
                    title = "键位方案",
                    subtitle = if (state.gamepadMode) {
                        "手柄模式固定 15 键，不使用触摸标定"
                    } else {
                        "键盘模式不使用触摸键位；换键数请到「键盘方案」"
                    },
                    trailing = { Text("已停用", fontSize = 12.sp, color = colors.onSurfaceVariantSummary) },
                )
            } else {
                        OptionPreference(
                title = "键位方案",
                subtitle = "14 / 15 / 21 键预设，或自定义 1–32 键",
                options = listOf("14 键", "15 键", "21 键", "自定义"),
                selectedIndex = if (touchCustom) 3 else rows.ordinal,
                onSelect = { i ->
                    if (i == 3) {
                        removeTouchCustomError()
                        touchCountDraft = prefs.touchKeyCount().toString()
                        touchColsDraft = prefs.touchCols().toString()
                        showTouchCustom = true
                    } else {
                        val target = KeyRows.entries[i]
                        rows = target
                        touchCustom = false
                        prefs.touchKeyCount = 0
                        prefs.touchCols = 0
                        prefs.keyRows = rows
                        // 每个键数各有一份标定；切换只换当前读取的槽位，不能清空旧方案。
                        state.layoutRev++
                    }
                },
            )
            }
            DividerLine()
            SettingRow(
                title = "重新标定琴键",
                subtitle = when {
                    state.gamepadMode -> "手柄模式不需要标定，按键由虚拟手柄发出"
                    state.keyboardMode -> "键盘模式不需要标定，按键由虚拟键盘发出"
                    state.layoutComplete -> if (touchCustom) {
                        "自定义 ${prefs.touchKeyCount(rows)} 键，已保存 ${prefs.touchKeyCount(rows)} 个坐标"
                    } else {
                        "已保存 ${rows.keyCount} 个坐标"
                    }
                    else -> "还没有完整标定"
                },
                trailing = {
                    Text(
                        if (state.keyMode) "无需" else "开始",
                        fontSize = 12.sp,
                        color = colors.primary,
                        fontWeight = FontWeight.Medium,
                    )
                },
                onClick = if (state.keyMode) null else onCalibrate,
            )
            DividerLine()
                        OptionPreference(
                title = "默认延音",
                subtitle = "小提琴 / 电吉他会把主旋律按住更久，换气更自然",
                options = SustainMode.entries.map { it.label },
                selectedIndex = sustain.ordinal,
                onSelect = { i ->
                    sustain = SustainMode.entries[i]
                    prefs.sustain = sustain
                },
            )
            DividerLine()
            SettingRow(
                title = "最短按压时长",
                subtitle = if (pressFloor == 0) {
                    "自动：按屏幕刷新率取一帧，防止游戏吞掉极短点击"
                } else {
                    "$pressFloor ms：比这更短的音都按这个时长按下"
                },
                trailing = {
                    Text(
                        if (pressFloor == 0) "自动" else "${pressFloor}ms",
                        fontSize = 12.sp,
                        color = colors.primary,
                    )
                },
                footer = {
                    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                        Slider(
                            value = pressFloor.toFloat(),
                            onValueChange = {
                                pressFloor = it.toInt()
                                prefs.pressFloorMs = pressFloor
                            },
                            valueRange = 0f..80f,
                            height = 26.dp,
                        )
                    }
                },
            )
            DividerLine()
            OptionPreference(
                title = "声部筛选",
                subtitle = "按推断/编辑器写入的声部过滤，只弹需要的层",
                options = listOf("全部", "主旋律 + 和声", "仅主旋律"),
                selectedIndex = when (voiceMode) {
                    "melody_harmony" -> 1
                    "melody" -> 2
                    else -> 0
                },
                onSelect = { i ->
                    voiceMode = when (i) {
                        1 -> "melody_harmony"
                        2 -> "melody"
                        else -> "full"
                    }
                    prefs.voiceMode = voiceMode
                },
            )
            DividerLine()
            OptionPreference(
                title = "超范围音符",
                subtitle = "谱面超过当前键数时：折八度最接近原调；跳过会少音；最近键可能走音",
                options = listOf("折叠八度", "跳过", "夹到最近键"),
                selectedIndex = when (outOfRange) {
                    "skip" -> 1
                    "nearest" -> 2
                    else -> 0
                },
                onSelect = { i ->
                    outOfRange = when (i) {
                        1 -> com.skyfire.piano.core.sheet.OutOfRangeMode.SKIP
                        2 -> com.skyfire.piano.core.sheet.OutOfRangeMode.NEAREST
                        else -> com.skyfire.piano.core.sheet.OutOfRangeMode.FOLD
                    }
                    prefs.outOfRangeMode = outOfRange
                },
            )
            DividerLine()
            SettingRow(
                title = "游戏应用",
                subtitle = if (gamePackage.isBlank()) {
                    "自动识别国服 / 国际服 / 华为服和已知第三方包；播放时会记住前台应用，也可在这里手动选择"
                } else {
                    "$selectedGameLabel · $gamePackage"
                },
                trailing = {
                    Text(
                        if (gamePackage.isBlank()) "自动" else "已选",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                },
                onClick = { showGamePicker = true },
            )
            DividerLine()
            OptionPreference(
                title = "离开游戏",
                subtitle = "切出游戏后自动暂停、停止，或不做；停止后回游戏不会自动继续",
                options = listOf("暂停（可继续）", "停止", "不做"),
                selectedIndex = when (leaveGameAction) {
                    "stop" -> 1
                    "off" -> 2
                    else -> 0
                },
                onSelect = { i ->
                    leaveGameAction = when (i) {
                        1 -> "stop"
                        2 -> "off"
                        else -> "pause"
                    }
                    prefs.leaveGameAction = leaveGameAction
                },
            )
            DividerLine()
            SettingRow(
                title = "绝对时间轴（实验）",
                subtitle = if (absTimeline) {
                    "shell/root 一次排完整首，长音可跨键、暂停立即释放；出问题可关掉退回窗口派发"
                } else {
                    "已关闭：退回旧窗口派发；无障碍始终使用窗口"
                },
                trailing = {
                    Switch(
                        checked = absTimeline,
                        onCheckedChange = {
                            absTimeline = it
                            prefs.absoluteTimeline = it
                        },
                    )
                },
                onClick = {
                    absTimeline = !absTimeline
                    prefs.absoluteTimeline = absTimeline
                },
            )
        }

        }

        if (cat == "常用") {
        SectionHeader("音量键")
        GroupCard {
            SettingRow(
                title = "启用音量键",
                subtitle = if (volEnabled) {
                    "按下面的映射执行；关闭后音量键完全交还系统"
                } else {
                    "已关闭，音量键只调系统音量"
                },
                trailing = {
                    Switch(
                        checked = volEnabled,
                        onCheckedChange = { on ->
                            volEnabled = on
                            prefs.volumeKeysEnabled = on
                            VolumeKeyDaemon.reconfigure(state.ctx)
                        },
                    )
                },
                onClick = {
                    volEnabled = !volEnabled
                    prefs.volumeKeysEnabled = volEnabled
                    VolumeKeyDaemon.reconfigure(state.ctx)
                },
            )
            if (volEnabled) {
            DividerLine()
            OptionPreference(
                title = "实现方式",
                subtitle = "当前：$volStatus",
                options = listOf("自动（无障碍优先）", "只走无障碍", "Root", "Shizuku"),
                selectedIndex = when (volSource) {
                    "a11y" -> 1
                    "root" -> 2
                    "shizuku" -> 3
                    else -> 0
                },
                onSelect = { i ->
                    volSource = when (i) {
                        1 -> "a11y"
                        2 -> "root"
                        3 -> "shizuku"
                        else -> "auto"
                    }
                    prefs.volumeKeySource = volSource
                    VolumeKeyDaemon.reconfigure(state.ctx)
                },
            )
            DividerLine()
            OptionPreference(
                title = "系统音量",
                subtitle = "只对 Root / Shizuku 生效；无障碍始终拦截。",
                options = listOf("拦截（不调音量）", "放行（继续调音量）"),
                selectedIndex = if (volBlock) 0 else 1,
                onSelect = { i ->
                    volBlock = i == 0
                    prefs.volumeBlock = volBlock
                    VolumeKeyDaemon.reconfigure(state.ctx)
                },
            )
            DividerLine()
            // 走无障碍（或自动且没起守护进程）时才提示；Root/Shizuku 成功了就不需要这条
            val needA11y = (volSource == "a11y" || volSource == "auto") &&
                !VolumeKeyDaemon.active &&
                !(state.a11yOn && state.serviceConnected)
            if (needA11y) {
                SettingRow(
                    title = "拦截音量键需要无障碍",
                    subtitle = if (!state.a11yOn) {
                        "当前未开启，按音量键仍会调系统音量。"
                    } else {
                        "服务已启用但没有连接，点一下重连。"
                    },
                    trailing = {
                        Text(
                            if (!state.a11yOn) "去开启" else "重连",
                            fontSize = 12.sp,
                            color = colors.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    },
                    onClick = { showA11y = true },
                )
                DividerLine()
            }
            OptionPreference(
                title = "音量上键",
                subtitle = "演奏时按音量上键执行的动作；选「不拦截」继续调系统音量。需要开启无障碍服务。",
                options = com.skyfire.piano.data.VolumeAction.entries.map { it.label },
                selectedIndex = com.skyfire.piano.data.VolumeAction.of(volUp).ordinal,
                onSelect = { i ->
                    val a = com.skyfire.piano.data.VolumeAction.entries[i]
                    volUp = a.id
                    prefs.volumeUpAction = a.id
                    if (a.id != com.skyfire.piano.data.VolumeAction.NONE.id &&
                        !(state.a11yOn && state.serviceConnected) &&
                        !VolumeKeyDaemon.active
                    ) showA11y = true
                },
            )
            DividerLine()
            OptionPreference(
                title = "音量下键",
                subtitle = "同上；只按一次，按住不会连发。",
                options = com.skyfire.piano.data.VolumeAction.entries.map { it.label },
                selectedIndex = com.skyfire.piano.data.VolumeAction.of(volDown).ordinal,
                onSelect = { i ->
                    val a = com.skyfire.piano.data.VolumeAction.entries[i]
                    volDown = a.id
                    prefs.volumeDownAction = a.id
                    if (a.id != com.skyfire.piano.data.VolumeAction.NONE.id &&
                        !(state.a11yOn && state.serviceConnected) &&
                        !VolumeKeyDaemon.active
                    ) showA11y = true
                },
            )
            }
        }

        }

        if (cat == "注入") {
        SectionHeader("无障碍")
        SeparatedGroupCard {
            SettingRow(
                title = "无障碍状态",
                subtitle = a11ySummary(state),
                trailing = {
                    Text(
                        "查看",
                        fontSize = 12.sp,
                        color = colors.primary,
                        fontWeight = FontWeight.Medium,
                    )
                },
                onClick = { showA11y = true },
            )
            DividerLine()
            SettingRow(
                title = "演奏服务（${state.injectLabel}）",
                subtitle = when {
                    state.shellMode -> com.skyfire.piano.core.play.ShellPlayback.detail
                    !state.a11yOn -> AppBackendHint.text
                    !state.serviceConnected -> "已启用但没有绑定，点一下重连"
                    else -> "已连接，可以注入触摸"
                },
                trailing = {
                    StatusPill(
                        when {
                            state.shellMode -> "已就绪"
                            !state.a11yOn -> "去开启"
                            !state.serviceConnected -> "重连"
                            else -> "已开启"
                        },
                        state.serviceOk,
                    )
                },
                onClick = onToggleA11y,
            )
        }

        }

        if (cat == "注入") {
        SectionHeader("权限")
        SeparatedGroupCard {
            SettingRow(
                title = "悬浮窗",
                subtitle = if (state.overlayOk) "已授权" else "演奏面板需要显示在游戏上层",
                trailing = { StatusPill(if (state.overlayOk) "已授权" else "去授权", state.overlayOk) },
                onClick = onRequestOverlay,
            )
            DividerLine()
            SettingRow(
                title = "全部文件访问",
                subtitle = if (state.allFiles) "已授权，可以读任意目录的乐谱" else "未授权时只能读应用专属目录",
                trailing = { StatusPill(if (state.allFiles) "已授权" else "去授权", state.allFiles) },
                onClick = onOpenFileAccess,
            )
        }

        }

        if (cat == "曲库") {
        SectionHeader("乐谱")
        SeparatedGroupCard {
            SettingRow(
                title = "乐谱目录",
                subtitle = prefs.sheetPath,
                trailing = { Text("修改", fontSize = 12.sp, color = colors.primary) },
                onClick = {
                    pathDraft = prefs.sheetPath
                    showPath = true
                },
            )
            DividerLine()
            SettingRow(
                title = "导入乐谱",
                subtitle = "单个文件或压缩包（zip / tar / gz / bz2），导入时就解析",
                trailing = { Text("打开", fontSize = 12.sp, color = colors.primary) },
                onClick = onOpenImport,
            )
            DividerLine()
            SettingRow(
                title = "注入测试",
                subtitle = when {
                    state.gamepadMode -> "手柄模式不注入触摸；播放 15 键谱面确认游戏收到虚拟手柄"
                    state.keyboardMode -> "键盘模式不注入触摸；播放时会直接发 15 键按键，不需要测试网格"
                    else -> "把 15 个键位标到测试网格上，播放音阶看格子计数 —— 确认触摸真的送达"
                },
                trailing = {
                    Text(
                        if (state.keyMode) "无需" else "打开",
                        fontSize = 12.sp,
                        color = colors.primary,
                    )
                },
                onClick = if (state.keyMode) null else onOpenProbe,
            )
            DividerLine()
            SettingRow(
                title = "无法解析的谱面",
                subtitle = if (state.badFiles.isEmpty()) "没有解析不了的文件"
                else "${state.badFiles.size} 个文件解析不了，可以挪到单独目录",
                trailing = {
                    Text(
                        text = if (state.badFiles.isEmpty()) "查看" else "${state.badFiles.size}",
                        fontSize = 12.sp,
                        color = colors.primary,
                    )
                },
                onClick = { state.sub = "bad" },
            )
            DividerLine()
            SettingRow(
                title = "重新扫描",
                subtitle = "文件改动后手动刷新；索引会记住每首的 BPM / 时长",
                trailing = { Text("扫描", fontSize = 12.sp, color = colors.primary) },
                onClick = onRescan,
            )
        }

        }

        if (cat == "曲库") {
        SectionHeader("云曲库")
        SeparatedGroupCard {
            SettingRow(
                title = "云曲库",
                subtitle = if (state.cloudEnabled) {
                    "已开启：主界面和悬浮窗会显示云曲库分类，下载的谱面单独存放"
                } else {
                    "默认关闭；开启后会联网读取第三方插件曲库，请先确认插件来源"
                },
                trailing = {
                    Switch(
                        checked = state.cloudEnabled,
                        onCheckedChange = { on ->
                            if (on) showCloudWarning = true else state.applyCloudEnabled(false)
                        },
                    )
                },
                onClick = {
                    if (state.cloudEnabled) state.applyCloudEnabled(false) else showCloudWarning = true
                },
            )
            if (state.cloudEnabled) {
                DividerLine()
                SettingRow(
                    title = "允许 HTTP 插件",
                    subtitle = if (state.cloudAllowHttp) {
                        "已允许 http://。流量不加密，只建议给可信内网或自建服务使用"
                    } else {
                        "默认只允许 HTTPS；打开后才能安装和使用 http:// 插件"
                    },
                    trailing = {
                        Switch(
                            checked = state.cloudAllowHttp,
                            onCheckedChange = { state.applyCloudAllowHttp(it) },
                        )
                    },
                    onClick = { state.applyCloudAllowHttp(!state.cloudAllowHttp) },
                )
                DividerLine()
                SettingRow(
                    title = "云曲库插件",
                    subtitle = if (installedCount >= 0) {
                        "已安装 $installedCount 个；按需下载到 Sky音乐/云曲库/"
                    } else {
                        "正在读取插件列表…"
                    },
                    trailing = {
                        Text("›", fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    },
                    onClick = { state.sub = "cloud" },
                )
            }
        }

        }

        if (cat == "界面") {
        SectionHeader("语言")
        SeparatedGroupCard {
            val i18n = com.skyfire.piano.i18n.I18n
            // 语言列表来自 assets/i18n/：新丢一个 json 进来就会自动多一项
            val langOptions = listOf("跟随系统") + i18n.languages.map { it.nativeName }
            val langIndex = if (i18n.setting == "auto") {
                0
            } else {
                (1 + i18n.languages.indexOfFirst { it.code == i18n.setting }).coerceAtLeast(0)
            }
            OptionPreference(
                title = "界面语言",
                subtitle = "切换后立即生效，不需要重启",
                options = langOptions,
                selectedIndex = langIndex.coerceIn(0, langOptions.lastIndex),
                onSelect = { i ->
                    val id = if (i == 0) "auto" else i18n.languages.getOrNull(i - 1)?.code ?: "auto"
                    prefs.lang = id
                    i18n.setLang(id)
                },
            )
        }

        }

        if (cat == "界面") {
        SectionHeader("外观")
        SeparatedGroupCard {
            SettingRow(
                title = "主题与外观",
                subtitle = appearanceSummary(state),
                trailing = {
                    Text(
                        "›",
                        fontSize = 18.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                },
                onClick = { state.sub = "appearance" },
            )
            DividerLine()
            SettingRow(
                title = "悬浮窗透明度",
                subtitle = "$overlayAlpha% · 只调面板背景，文字和按钮保持不透明",
                trailing = {
                    Text("$overlayAlpha%", fontSize = 12.sp, color = colors.primary)
                },
                footer = {
                    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                        Slider(
                            value = overlayAlpha.toFloat(),
                            onValueChange = {
                                overlayAlpha = it.toInt().coerceIn(40, 100)
                                prefs.overlayAlpha = overlayAlpha
                                com.skyfire.piano.ui.overlay.OverlayUi.panelAlpha = overlayAlpha / 100f
                            },
                            valueRange = 40f..100f,
                            height = 26.dp,
                        )
                    }
                },
            )
        }

        }

        if (cat == "界面") {
        SectionHeader("编辑器")
        SeparatedGroupCard {
            CardBlock { EditorTabRow(state) }
        }

        }

        if (cat == "界面") {
        SectionHeader("乐器")
        SeparatedGroupCard {
            SettingRow(
                title = "乐器音色",
                subtitle = com.skyfire.piano.data.InstrumentStore.summary(state.ctx),
                trailing = {
                    Text("›", fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                },
                onClick = { state.sub = "instruments" },
            )
        }

        }

        if (cat == "界面") {
        SectionHeader("小工具")
        SeparatedGroupCard {
            SettingRow(
                title = "格式转换",
                subtitle = "把 js / json / zip 谱面转成 txt，放进 Sky音乐/转换输出",
                trailing = {
                    Text("›", fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                },
                onClick = { state.sub = "tools" },
            )
        }

        }

        if (cat == "后台") {
        SectionHeader("内存")
        SeparatedGroupCard {
            SettingRow(
                title = "内存管理",
                subtitle = "运行内存、缓存占用、清理",
                trailing = {
                    Text("›", fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                },
                onClick = { state.sub = "memory" },
            )
        }

        }

        if (cat == "后台") {
        SectionHeader("后台")
        SeparatedGroupCard {
            SettingRow(
                title = "后台保护",
                subtitle = if (keepAlive) {
                    "已开启：常驻通知 + 电池优化白名单，切到游戏后更不容易被回收"
                } else {
                    "默认关闭；用音量键隐藏面板后建议开启，会显示一条常驻通知"
                },
                trailing = {
                    Switch(
                        checked = keepAlive,
                        onCheckedChange = { on ->
                            keepAlive = on
                            prefs.keepAlive = on
                            if (on) {
                                KeepAliveService.start(state.ctx)
                                if (android.os.Build.VERSION.SDK_INT >= 33 &&
                                    androidx.core.content.ContextCompat.checkSelfPermission(
                                        exportContext,
                                        android.Manifest.permission.POST_NOTIFICATIONS,
                                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                ) {
                                    (exportContext as? android.app.Activity)
                                        ?.requestPermissions(
                                            arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                                            1003,
                                        )
                                }
                            } else {
                                KeepAliveService.stop(state.ctx)
                            }
                        },
                    )
                },
                onClick = {
                    keepAlive = !keepAlive
                    prefs.keepAlive = keepAlive
                    if (keepAlive) KeepAliveService.start(state.ctx) else KeepAliveService.stop(state.ctx)
                },
            )
            DividerLine()
            SettingRow(
                title = "电池优化",
                subtitle = "系统可能仍会清理后台；到电池设置里允许本应用后台运行",
                trailing = {
                    Text("去设置", fontSize = 12.sp, color = colors.primary, fontWeight = FontWeight.Medium)
                },
                onClick = { KeepAliveService.requestIgnoreBattery(state.ctx) },
            )
        }

        // 两条特权通道的状态常显；没授权时开关置灰，但界面还是能看到缺什么
        }

        if (cat == "注入") {
        SectionHeader("高级")
        SeparatedGroupCard {
            SettingRow(
                title = "Shizuku",
                subtitle = if (state.shizukuOk) {
                    com.skyfire.piano.i18n.I18n.tr("${state.shizukuImpl} · 走 InputManager 注入")
                } else {
                    com.skyfire.piano.i18n.I18n.tr("未授权 —— 到 Shizuku / Stellr 里给本应用授权")
                },
                trailing = { StatusPill(if (state.shizukuOk) "已授权" else "未授权", state.shizukuOk) },
            )
            DividerLine()
            SettingRow(
                title = "root",
                subtitle = if (state.rootOk) {
                    com.skyfire.piano.i18n.I18n.tr("${state.rootImpl} · 可走 evdev 直写触摸屏")
                } else {
                    com.skyfire.piano.i18n.I18n.tr("未授权 —— su 不可用或授权弹窗被拒")
                },
                trailing = { StatusPill(if (state.rootOk) "已授权" else "未授权", state.rootOk) },
            )
            DividerLine()
            OptionPreference(
                title = "注入方式",
                subtitle = when {
                    state.gamepadMode && state.injectBackend == "shizuku" ->
                        "手柄走 Shizuku（uid 2000）"
                    state.gamepadMode && state.injectBackend == "root" ->
                        "手柄走 root"
                    state.gamepadMode ->
                        "自动：有 Shizuku 用 Shizuku，否则用 root"
                    state.injectBackend == "shizuku" -> "只用 Shizuku（uid 2000 → InputManager）"
                    state.injectBackend == "root" -> "只用 root（优先 evdev 直写，失败才退回 InputManager）"
                    else -> "自动：有 Shizuku 用 Shizuku，否则用 root"
                },
                options = listOf("自动", "Shizuku", "root"),
                selectedIndex = when (state.injectBackend) {
                    "shizuku" -> 1
                    "root" -> 2
                    else -> 0
                },
                onSelect = { i ->
                    onInjectBackendChange(when (i) { 1 -> "shizuku"; 2 -> "root"; else -> "auto" })
                },
            )
            DividerLine()
            OptionPreference(
                title = "演奏方式",
                subtitle = when (state.inputMode) {
                    "keyboard" -> "虚拟键盘发 Y U I O P…；不点屏幕，也不需要标定"
                    "gamepad" -> "虚拟手柄发 15 个音；只支持 15 键谱面，需要 Shizuku 或 root"
                    else -> "点按屏幕琴键；需要先标定（默认）"
                },
                options = if (state.gamepadVisible) {
                    listOf("触摸", "键盘", "手柄")
                } else {
                    listOf("触摸", "键盘")
                },
                selectedIndex = when (state.inputMode) {
                    "keyboard" -> 1
                    "gamepad" -> if (state.gamepadVisible) 2 else 0
                    else -> 0
                },
                onSelect = { i ->
                    val mode = when (i) {
                        1 -> "keyboard"
                        2 -> if (state.gamepadVisible) "gamepad" else "touch"
                        else -> "touch"
                    }
                    when {
                        mode == "keyboard" && !state.anyBackend ->
                            state.toast("键盘模式需要 Shizuku 或 root")
                        mode == "gamepad" && !state.rootOk ->
                            state.toast("手柄模式需要 root 创建虚拟手柄")
                        else -> onInputModeChange(mode)
                    }
                },
            )
            DividerLine()
            if (state.keyboardMode) {
                SettingRow(
                    title = "键盘方案",
                    subtitle = "${state.keyboardProfile.name} · ${state.keyboardProfile.keyCount} 键 · " +
                        if (state.keyboardProfile.complete) "已完整" else "还有键没设置",
                    trailing = { Text("管理", fontSize = 12.sp, color = colors.primary) },
                    onClick = onOpenKeyboard,
                )
                DividerLine()
                                OptionPreference(
                    title = "键盘后端",
                    subtitle = if (state.keyboardBackend == "uhid") {
                        "UHID：真实 HID 键盘（无 6KRO 限制）；需要 /dev/uhid"
                    } else {
                        "uinput：直接写输入事件，兼容性最好（默认）"
                    },
                    options = listOf("uinput", "UHID"),
                    selectedIndex = if (state.keyboardBackend == "uhid") 1 else 0,
                    onSelect = { i ->
                        onKeyboardBackendChange(if (i == 1) "uhid" else "uinput")
                    },
                )
                DividerLine()
                SettingRow(
                    title = "键盘键位",
                    subtitle = state.keyboardProfile.bindings.take(8).joinToString(" ") { it.label } + "…",
                )
                DividerLine()
            }
            if (state.gamepadMode && state.gamepadVisible) {
                val gp = state.gamepadProfile
                SettingRow(
                    title = "手柄布局",
                    subtitle = "只适配光遇第0套方框；弹琴时点悬浮面板「布局 R3」逐次切换",
                    trailing = { Text("固定", fontSize = 12.sp, color = colors.onSurfaceVariantSummary) },
                )
                DividerLine()
                SettingRow(
                    title = "手柄预设",
                    subtitle = "Xbox 360（唯一预设，已验证）",
                    trailing = { Text("固定", fontSize = 12.sp, color = colors.onSurfaceVariantSummary) },
                )
                DividerLine()
                SettingRow(
                    title = "手柄身份",
                    subtitle = "${gp.name} · ${com.skyfire.piano.core.keys.GamepadProfiles.formatId(gp.vendorId)}" +
                        ":${com.skyfire.piano.core.keys.GamepadProfiles.formatId(gp.productId)} · ${gp.phys}",
                    trailing = { Text("内置 · 只读", fontSize = 12.sp, color = colors.onSurfaceVariantSummary) },
                )
                DividerLine()
                SettingRow(
                    title = "手柄后端",
                    subtitle = "UHID · ${gp.name}（${com.skyfire.piano.core.keys.GamepadProfiles.formatId(gp.vendorId)}" +
                        ":${com.skyfire.piano.core.keys.GamepadProfiles.formatId(gp.productId)}）· " +
                        "需要 /dev/uhid（Shizuku 或 root）",
                    trailing = { Text("UHID", fontSize = 12.sp, color = colors.onSurfaceVariantSummary) },
                )
                DividerLine()
                SettingRow(
                    title = "手柄模式说明",
                    subtitle = "开启后游戏会识别成 ${gp.name}；进游戏要重新打开乐器，琴键才会显示手柄提示。",
                    footer = {
                        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                            Text(
                                "只支持 15 键谱面。十字键上/下、左/右和左摇杆左/右不能同时按，遇到这类和弦建议改用键盘或触摸。手柄模式走 Shizuku 或 root，不需要标定，也不会调用无障碍。",
                                fontSize = 12.sp,
                                color = colors.onSurfaceVariantSummary,
                            )
                        }
                    },
                )
                DividerLine()
                SettingRow(
                    title = "手柄自检",
                    subtitle = "进游戏打开乐器，播放一首 15 键谱面；15 个音都能响就说明可用。",
                )
                DividerLine()
                if (showGamepadEditor) {
                    WindowDialog(
                        show = true,
                        title = "手柄身份",
                        summary = "只改虚拟设备名称 / VID / PID / phys，不改 15 键映射。Xbox 360 是已验证预设。",
                        onDismissRequest = { showGamepadEditor = false },
                    ) {
                        Column(Modifier.padding(horizontal = 4.dp)) {
                            TextField(
                                value = gpNameDraft,
                                onValueChange = {
                                    gpNameDraft = it
                                    gpError = null
                                },
                                label = "设备名称（Xbox 360 Controller）",
                                useLabelAsPlaceholder = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TextField(
                                    value = gpVendorDraft,
                                    onValueChange = {
                                        gpVendorDraft = it
                                        gpError = null
                                    },
                                    label = "Vendor 0x045E",
                                    useLabelAsPlaceholder = true,
                                    modifier = Modifier.weight(1f),
                                )
                                TextField(
                                    value = gpProductDraft,
                                    onValueChange = {
                                        gpProductDraft = it
                                        gpError = null
                                    },
                                    label = "Product 0x028E",
                                    useLabelAsPlaceholder = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            TextField(
                                value = gpVersionDraft,
                                onValueChange = {
                                    gpVersionDraft = it
                                    gpError = null
                                },
                                label = "设备版本 0x0001",
                                useLabelAsPlaceholder = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(10.dp))
                            TextField(
                                value = gpPhysDraft,
                                onValueChange = {
                                    gpPhysDraft = it
                                    gpError = null
                                },
                                label = "phys（usb-0000:00:14.0-1/input0）",
                                useLabelAsPlaceholder = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (gpError != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(gpError!!, fontSize = 11.sp, color = colors.error)
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                GhostPill("取消", onClick = { showGamepadEditor = false }, modifier = Modifier.weight(1f))
                                PrimaryPill(
                                    text = "保存",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        val vendor = com.skyfire.piano.core.keys.GamepadProfiles.parseId(gpVendorDraft)
                                        val product = com.skyfire.piano.core.keys.GamepadProfiles.parseId(gpProductDraft)
                                        val version = com.skyfire.piano.core.keys.GamepadProfiles.parseId(gpVersionDraft)
                                        when {
                                            gpNameDraft.trim().isEmpty() -> gpError = "设备名称不能为空"
                                            vendor == null -> gpError = "Vendor ID 要是 0..65535，支持 0x 前缀"
                                            product == null -> gpError = "Product ID 要是 0..65535，支持 0x 前缀"
                                            version == null -> gpError = "设备版本要是 0..65535"
                                            gpPhysDraft.trim().isEmpty() -> gpError = "phys 不能为空"
                                            else -> {
                                                state.selectGamepadProfile(
                                                    com.skyfire.piano.core.keys.GamepadProfile(
                                                        id = com.skyfire.piano.core.keys.GamepadProfiles.CUSTOM,
                                                        name = com.skyfire.piano.core.keys.GamepadProfiles.normalizeName(gpNameDraft),
                                                        vendorId = vendor,
                                                        productId = product,
                                                        deviceVersion = version,
                                                        phys = com.skyfire.piano.core.keys.GamepadProfiles.normalizePhys(gpPhysDraft),
                                                    ),
                                                )
                                                showGamepadEditor = false
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                if (showPadMapEditor) {
                    val slot = padMapSlot
                    val current = slot?.let { state.gamepadMapping.getOrNull(it) }
                    WindowDialog(
                        show = true,
                        title = if (slot == null) "自定义 15 键" else "第 ${slot + 1} 音",
                        summary = if (slot == null) {
                            "按你手柄实际的 15 个音逐个点开修改；同一物理键被占用时会和当前音对调。"
                        } else {
                            "当前：${current?.label ?: "未设置"}。选另一个物理键；重复目标会和当前音对调。"
                        },
                        onDismissRequest = {
                            showPadMapEditor = false
                            padMapSlot = null
                        },
                    ) {
                        Column(
                            Modifier
                                .heightIn(max = 460.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            if (slot == null) {
                                state.gamepadMapping.forEachIndexed { i, input ->
                                    SettingRow(
                                        title = "第 ${i + 1} 音",
                                        subtitle = input.label,
                                        trailing = { Text("更换", fontSize = 12.sp, color = colors.primary) },
                                        onClick = { padMapSlot = i },
                                    )
                                    DividerLine()
                                }
                            } else {
                                GamepadMap.catalog.forEach { input ->
                                    SettingRow(
                                        title = input.label,
                                        subtitle = when (input.kind) {
                                            com.skyfire.piano.core.keys.PadKind.KEY -> "按键"
                                            com.skyfire.piano.core.keys.PadKind.ABS -> "摇杆/十字轴"
                                        },
                                        trailing = if (current?.label == input.label) {
                                            { Text("当前", fontSize = 12.sp, color = colors.primary) }
                                        } else {
                                            null
                                        },
                                        onClick = {
                                            state.selectGamepadNote(slot, input)
                                            padMapSlot = null
                                        },
                                    )
                                    DividerLine()
                                }
                                Spacer(Modifier.height(8.dp))
                                GhostPill("返回", onClick = { padMapSlot = null })
                            }
                        }
                    }
                }
            }
            SettingRow(
                title = "拟人化",
                subtitle = if (state.keyMode) {
                    "键盘/手柄模式：落点漂移无效；时间 ±${state.humanTimeMs}ms、按压 ±${state.humanPressMs}ms 仍生效"
                } else if (state.humanize) {
                    "时间轴 ±${state.humanTimeMs}ms、按压 ±${state.humanPressMs}ms、落点 ±${
                        (state.driftPx * 10).toInt() / 10f
                    }px 随机"
                } else {
                    "每个音都精确对齐、长短一致；想更像真人就打开"
                },
                trailing = {
                    Switch(
                        checked = state.humanize,
                        onCheckedChange = { onHumanizeChange(it) },
                    )
                },
                onClick = { onHumanizeChange(!state.humanize) },
            )
            DividerLine()
            SettingRow(
                title = "拟人化参数",
                subtitle = if (state.keySpacing > 0f) {
                    "间距 ${state.keySpacing.toInt()}px · 漂移 ±${(state.driftPx * 10).toInt() / 10f}px " +
                        "· 时间 ±${state.humanTimeMs}ms · 按压 ±${state.humanPressMs}ms"
                } else {
                    "漂移 / 时间 / 按压，滑杆调"
                },
                trailing = {
                    Text("›", fontSize = 18.sp, color = colors.onSurfaceVariantSummary)
                },
                onClick = onOpenHumanize,
            )
            DividerLine()
            if (state.keyMode) {
                SettingRow(
                    title = "特权点击",
                    subtitle = "键盘/手柄模式不走触摸注入，此项已停用",
                    trailing = { Text("已停用", fontSize = 12.sp, color = colors.onSurfaceVariantSummary) },
                )
            } else {
            SettingRow(
                title = "${state.privilegedLabel}点击",
                subtitle = when {
                    state.shellTap -> "${state.shellDetail} · 不开无障碍也能弹"
                    !state.anyBackend -> "需要先连上 Shizuku 或 root"
                    else -> "改用特权后端注入触摸，绕开无障碍服务"
                },
                trailing = {
                    Switch(
                        checked = state.shellTap,
                        enabled = state.anyBackend,
                        onCheckedChange = { onShellTapChange(it) },
                    )
                },
                onClick = if (state.anyBackend) {
                    { onShellTapChange(!state.shellTap) }
                } else {
                    null
                },
            )
            }
        }

        }

        if (cat == "曲库") {
        SectionHeader("数据")
        SeparatedGroupCard {
            SettingRow(
                title = "导出设置",
                subtitle = "将当前主题、键位与注入方式导出为 JSON 文件。",
                onClick = { exportSettingsLauncher.launch("skyfire-settings.json") },
            )
            DividerLine()
            SettingRow(
                title = "导出键位",
                subtitle = "导出当前方案的键位坐标，可用于存档或更换设备。",
                onClick = { exportKeysLauncher.launch("skyfire-keymap.json") },
            )
            DividerLine()
            SettingRow(
                title = "导入键位",
                subtitle = "选择之前导出的 skyfire-keymap.json，按当前屏幕比例套用。",
                onClick = {
                    importKeysLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
            )
        }

        }

        if (cat == "调试") {
        DebugContent(
            state = state,
            onMasterOff = { state.settingsCategory = "关于" },
        )
        }

        if (cat == "关于") {
        SectionHeader("关于")
        SeparatedGroupCard {
            SettingRow(
                title = "萤火琴匣",
                subtitle = "${state.versionName} · 本地自动演奏；云曲库插件需主动联网。",
                trailing = {
                    Text("›", fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                },
                onClick = { state.sub = "about" },
            )
            DividerLine()
            SettingRow(
                title = "运行方式",
                subtitle = "谱面解析、键位标定与触摸注入均在本机完成，仅云曲库联网。",
            )
            DividerLine()
            SettingRow(
                title = "数据位置",
                subtitle = "数据存放于应用私有目录，不修改原有曲库。",
            )
            DividerLine()
            SettingRow(
                title = "开源许可",
                subtitle = "Kotlin、Compose、Miuix、COUI 等组件及各自许可证",
                trailing = {
                    Text("›", fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                },
                onClick = { state.sub = "about" },
            )
            DividerLine()
            SettingRow(
                title = "第三方云曲库",
                subtitle = "插件由第三方提供，应用只读取其声明的接口；请自行确认来源与授权。",
            )
            DividerLine()
            SettingRow(
                title = "版权与免责",
                subtitle = "© 2026 萤火琴匣 · 与任何游戏官方无关；软件按现状提供。",
            )
        }

        }
            }
        }

        Spacer(Modifier.height(18.dp))
        Text(
            text = "标定琴键后，悬浮面板会出现在游戏上层，按播放即开始注入触摸。",
            fontSize = 11.sp,
            color = colors.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 6.dp),
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GhostPill(
                text = if (state.serviceOk) "关闭演奏服务" else "一键开启演奏服务",
                onClick = onToggleA11y,
                modifier = Modifier.weight(1f),
            )
            PrimaryPill(
                text = "标定琴键",
                onClick = onCalibrate,
                modifier = Modifier.weight(1f),
            )
        }
    }

    WindowDialog(
        show = showTouchCustom,
        title = "自定义触摸键数",
        summary = "只影响触摸模式；键盘模式请在「键盘方案」里设置。键数决定要标定多少个点，列数只影响 2Key4 这种行列式谱面。",
        onDismissRequest = { showTouchCustom = false },
    ) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "键数（标定点数）",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(4.dp))
                    TextField(
                        value = touchCountDraft,
                        onValueChange = { touchCountDraft = it; removeTouchCustomError() },
                        label = "1..32",
                        useLabelAsPlaceholder = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "列数（每行几个键）",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(4.dp))
                    TextField(
                        value = touchColsDraft,
                        onValueChange = { touchColsDraft = it; removeTouchCustomError() },
                        label = "1..32",
                        useLabelAsPlaceholder = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "键数就是标定时要依次点的琴键数量；列数不能大于键数，扁平 1KeyN 谱面用不到列数。",
                fontSize = 11.sp,
                color = colors.onSurfaceVariantSummary,
            )
            if (touchError != null) {
                Spacer(Modifier.height(6.dp))
                Text(touchError!!, fontSize = 11.sp, color = colors.error)
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("取消", onClick = { showTouchCustom = false }, modifier = Modifier.weight(1f))
                PrimaryPill(
                    text = "保存",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val n = touchCountDraft.trim().toIntOrNull()
                        val c = touchColsDraft.trim().toIntOrNull()
                        when {
                            n == null || n !in 1..32 -> touchError = "键数要是 1..32"
                            c == null || c !in 1..32 -> touchError = "列数要是 1..32"
                            c > n -> touchError = "列数不能大于键数"
                            else -> {
                                prefs.touchKeyCount = n
                                prefs.touchCols = c
                                touchCustom = true
                                showTouchCustom = false
                                state.layoutRev++
                            }
                        }
                    },
                )
            }
        }
    }

    WindowDialog(
        show = showA11y,
        title = "无障碍状态",
        summary = "查看系统里的服务开关、连接情况和当前注入方式",
        onDismissRequest = { showA11y = false },
    ) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            A11yStatusLine("服务开关", if (state.a11yOn) "已开启" else "未开启", state.a11yOn)
            A11yStatusLine("服务连接", if (state.serviceConnected) "已连接" else "未连接", state.serviceConnected)
            A11yStatusLine("当前注入", state.injectLabel, state.serviceOk)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "服务组件：${A11y.component(state.ctx)}",
                fontSize = 11.sp,
                color = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill(
                    "打开系统设置",
                    onClick = { A11y.openSettings(state.ctx) },
                    modifier = Modifier.weight(1f),
                )
                if (!state.shellMode) {
                    val a11yReady = state.a11yOn && state.serviceConnected
                    PrimaryPill(
                        text = when {
                            a11yReady -> "已连接"
                            state.a11yOn -> "重新连接"
                            else -> "一键开启"
                        },
                        onClick = {
                            onToggleA11y()
                            showA11y = false
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !a11yReady,
                    )
                }
            }
        }
    }

    WindowDialog(
        show = showPath,
        title = "乐谱目录",
        summary = "填绝对路径，例如 ${StoragePaths.DEFAULT_SHEET_PATH}",
        onDismissRequest = { showPath = false },
    ) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            TextField(
                value = pathDraft,
                onValueChange = { pathDraft = it },
                label = "绝对路径",
                useLabelAsPlaceholder = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("取消", onClick = { showPath = false }, modifier = Modifier.weight(1f))
                PrimaryPill(
                    text = "保存",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val p = pathDraft.trim()
                        if (p.isNotBlank()) {
                            prefs.sheetPath = if (p.endsWith("/")) p else "$p/"
                            state.toast("目录已更新，正在重新扫描")
                            showPath = false
                            onRescan()
                        }
                    },
                )
            }
        }
    }

    WindowDialog(
        show = showCloudWarning,
        title = "开启云曲库？",
        summary = "云曲库是联网功能，开启前请确认你信任将要安装的插件。",
        onDismissRequest = { showCloudWarning = false },
    ) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            Text(
                "开启后，主界面和悬浮窗会出现云曲库分类。读取曲名、下载谱面时会连接插件声明的第三方服务器；" +
                    "插件可能来自网络，应用无法验证其安全性，请只安装你信任来源的插件，并自行承担联网与插件风险。",
                fontSize = 12.sp,
                color = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("取消", onClick = { showCloudWarning = false }, modifier = Modifier.weight(1f))
                PrimaryPill(
                    text = "确认开启",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        state.applyCloudEnabled(true)
                        showCloudWarning = false
                        state.toast("云曲库已开启")
                    },
                )
            }
        }
    }

    WindowDialog(
        show = showGamePicker,
        title = "选择游戏",
        summary = "渠道服或改过包名的客户端会在播放时自动记住当前前台应用；也可以在这里手动选择。列表按「像 Sky」优先排序，选错可以在同页改回自动。",
        onDismissRequest = { showGamePicker = false },
    ) {
        Column(
            Modifier
                .padding(horizontal = 4.dp)
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            SettingRow(
                title = "自动识别",
                subtitle = "国服 / 国际服 / 华为服和已知第三方包；清除手动选择",
                trailing = {
                    if (gamePackage.isBlank()) {
                        Text("当前", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                    }
                },
                onClick = {
                    gamePackage = ""
                    prefs.gamePackage = ""
                    showGamePicker = false
                    state.toast("已改为自动识别游戏")
                },
            )
            if (gameApps.isEmpty()) {
                DividerLine()
                Text(
                    "没有读到可启动的应用；先安装游戏，或把游戏包名填进设置后再试。",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                gameApps.forEach { app ->
                    DividerLine()
                    SettingRow(
                        title = GameDetect.displayLabel(app.label),
                        subtitle = app.packageName + if (app.likely) " · 可能是 Sky" else "",
                        trailing = {
                            if (gamePackage == app.packageName) {
                                Text("已选", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                            }
                        },
                        onClick = {
                            gamePackage = app.packageName
                            prefs.gamePackage = app.packageName
                            showGamePicker = false
                            state.toast("游戏应用已设为 ${GameDetect.displayLabel(app.label)}")
                        },
                    )
                }
            }
        }
    }

        com.skyfire.piano.ui.components.TabHeader(
            title = "设置",
            subtitle = "注入 · 键位 · 曲库 · 关于",
            collapse = com.skyfire.piano.ui.components.rememberCollapse(scrollState),
            modifier = Modifier.align(Alignment.TopStart),
        )
    }
}

private fun a11ySummary(state: MainState): String = when {
    state.shellMode -> "当前走 ${state.injectLabel}，无障碍服务未参与"
    !state.a11yOn -> "未开启；开启后不用 root / Shizuku 也能注入触摸"
    !state.serviceConnected -> "已开启，但服务没有连上；点「查看」重新绑定"
    else -> "已开启并连接，可以注入触摸"
}

@Composable
private fun A11yStatusLine(label: String, value: String, ok: Boolean) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
        StatusPill(value, ok)
    }
}

/** 「一键开启」按钮上显示当前可用的后端，避免点进去才发现没有 Shizuku/root。 */
object AppBackendHint {
    @Volatile
    var text: String = "Shizuku / root 不可用时，会跳转系统设置页"

    fun update(backend: String) {
        text = when (backend) {
            "Shizuku" -> "Shizuku 已就绪，可一键开启"
            "root" -> "root 已就绪，可一键开启"
            else -> "Shizuku / root 不可用时，会跳转系统设置页"
        }
    }
}

/** 设置页那行「主题与外观」的摘要，别让人点进去才知道现在是什么配置。 */
@androidx.compose.runtime.Composable
private fun appearanceSummary(state: MainState): String {
    val engine = com.skyfire.piano.ui.theme.ThemeEngine.from(state.themeEngine).label
    val mode = com.skyfire.piano.i18n.I18n.tr(
        when (state.theme) {
            THEME_LIGHT -> "浅色"
            THEME_DARK -> "深色"
            else -> "跟随系统"
        },
    )
    val color = com.skyfire.piano.i18n.I18n.tr(
        when {
            state.dynamicColor -> "壁纸取色"
            state.seedColor != 0 -> "自定义色"
            else -> "默认色"
        },
    )
    val amoled = if (state.amoled) " · AMOLED" else ""
    return "$engine · $mode · $color$amoled"
}
