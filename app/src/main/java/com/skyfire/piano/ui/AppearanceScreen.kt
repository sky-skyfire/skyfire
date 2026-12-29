package com.skyfire.piano.ui

import com.skyfire.piano.ui.theme.THEME_SYSTEM
import com.skyfire.piano.ui.theme.THEME_DARK
import com.skyfire.piano.ui.theme.THEME_LIGHT
import android.content.Intent
import android.graphics.Color as AndroidColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.rememberCoroutineScope
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.platform.LauncherIcons
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.Sticker
import com.skyfire.piano.ui.components.StickerEditorDialog
import com.skyfire.piano.ui.components.decodeStickers
import com.skyfire.piano.ui.components.encodeStickers
import com.skyfire.piano.ui.components.OptionPreference
import com.skyfire.piano.ui.components.SegmentedRow
import com.skyfire.piano.ui.components.SettingRow
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.Slider
import com.skyfire.piano.ui.kit.AppleButtonSecondary
import com.skyfire.piano.ui.theme.LocalSkyUiEngine
import com.skyfire.piano.ui.kit.Switch
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.kit.WindowDialog
import com.skyfire.piano.ui.theme.Backdrops
import com.skyfire.piano.ui.theme.ColorSpecMode
import com.skyfire.piano.ui.theme.PaletteStyle
import com.skyfire.piano.ui.theme.APPLE_ENGINE_ENABLED
import com.skyfire.piano.ui.theme.ThemeEngine
import com.skyfire.piano.ui.theme.ThemeMode
import com.skyfire.piano.ui.theme.ThemeSeeds
import com.itos.coui.radiobutton.CouiRadioButtonDefaults
import com.itos.coui.radiobutton.RadioButton as CouiRadioButton
import com.itos.coui.theme.CouiTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.tapHaptic

/**
 * 外观二级页：主题引擎、明暗、AMOLED、动态取色、自定义主题色、取色风格，外加底栏样式。
 *
 * 和 InstallerX Revived / SukiSU-Nova 的主题页同一套结构：上面先给一块实时预览，
 * 下面按「引擎 → 明暗 → 颜色 → 细节」排；所有改动即时生效（走 MainState 的 mutableStateOf）。
 */
@Composable
fun AppearanceScreen(state: MainState, onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val prefs = state.prefs
    var showCustomColor by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // 相册选图：拿持久读权限，进程被杀后重开还能显示
    var stickers by remember { mutableStateOf(decodeStickers(prefs.heroStickers)) }
    var editingSticker by remember { mutableStateOf<Int?>(null) }
    val pickSticker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            if (stickers.size < Sticker.MAX_COUNT) {
                stickers = stickers + Sticker(uri.toString())
                prefs.heroStickers = encodeStickers(stickers)
                state.stickerRev++
            }
        }
    }

    var hapticsOn by remember { mutableStateOf(prefs.haptics) }

    var heroCard by remember { mutableStateOf(prefs.homeCardImage) }
    val pickHero = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val target = java.io.File(context.filesDir, "home_card.img")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                prefs.homeCardImage = target.absolutePath
                heroCard = target.absolutePath
                state.heroCardRev++
            }
        }
    }

    val pickBackdrop = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            state.backdrop = "custom"
            prefs.backdrop = "custom"
            state.backdropUri = uri.toString()
            prefs.backdropUri = uri.toString()
        }
    }

    SubPage(
        state = state,
        key = "appearance",
        title = "外观",
        subtitle = "主题、颜色与背景",
        onBack = onBack,
    ) { mod ->
        Column(mod) {
            Spacer(Modifier.height(4.dp))
            PalettePreview(state)

            SectionHeader("界面引擎")
            GroupCard {
                ThemeEngineRow(
                    engine = ThemeEngine.MIUIX,
                    selected = state.themeEngine == ThemeEngine.MIUIX.id,
                    onClick = {
                        state.themeEngine = ThemeEngine.MIUIX.id
                        prefs.themeEngine = ThemeEngine.MIUIX.id
                    },
                )
                DividerLine()
                if (state.revealHiddenEngines || state.themeEngine == ThemeEngine.MATERIAL.id) {
                    ThemeEngineRow(
                        engine = ThemeEngine.MATERIAL,
                        selected = state.themeEngine == ThemeEngine.MATERIAL.id,
                        onClick = {
                            state.themeEngine = ThemeEngine.MATERIAL.id
                            prefs.themeEngine = ThemeEngine.MATERIAL.id
                        },
                    )
                    DividerLine()
                }
                ThemeEngineRow(
                    engine = ThemeEngine.COUI,
                    selected = state.themeEngine == ThemeEngine.COUI.id,
                    onClick = {
                        state.themeEngine = ThemeEngine.COUI.id
                        prefs.themeEngine = ThemeEngine.COUI.id
                    },
                )
                if (state.themeEngine == ThemeEngine.COUI.id) {
                    DividerLine()
                    SettingRow(
                        title = "激进 COUI",
                        subtitle = if (state.couiAggressive) {
                            "全部优先使用 COUI 组件，关闭自定义状态卡/标题"
                        } else {
                            "保留自定义绘制的状态卡和标题"
                        },
                        trailing = {
                            Switch(
                                checked = state.couiAggressive,
                                onCheckedChange = {
                                    state.couiAggressive = it
                                    prefs.couiAggressive = it
                                },
                            )
                        },
                        onClick = {
                            state.couiAggressive = !state.couiAggressive
                            prefs.couiAggressive = state.couiAggressive
                        },
                    )
                }
                if (APPLE_ENGINE_ENABLED || state.revealHiddenEngines || state.themeEngine == ThemeEngine.APPLE.id) {
                    DividerLine()
                    ThemeEngineRow(
                        engine = ThemeEngine.APPLE,
                        selected = state.themeEngine == ThemeEngine.APPLE.id,
                        onClick = {
                            state.themeEngine = ThemeEngine.APPLE.id
                            prefs.themeEngine = ThemeEngine.APPLE.id
                        },
                    )
                }
            }

            SectionHeader("明暗")
            GroupCard {
                                OptionPreference(
                    title = "主题",
                    subtitle = null,
                    options = listOf("跟随系统", "浅色", "深色"),
                    selectedIndex = when (state.theme) {
                        THEME_LIGHT -> 1
                        THEME_DARK -> 2
                        else -> 0
                    },
                    onSelect = { i ->
                        state.theme = when (i) {
                            1 -> THEME_LIGHT
                            2 -> THEME_DARK
                            else -> THEME_SYSTEM
                        }
                        prefs.theme = state.theme
                    },
                )
                DividerLine()
                SettingRow(
                    title = "AMOLED 纯黑背景",
                    subtitle = when {
                        !state.amoled -> "关闭"
                        state.theme == THEME_LIGHT -> "仅在深色模式生效"
                        else -> "纯黑背景"
                    },
                    trailing = {
                        Switch(
                            checked = state.amoled,
                            onCheckedChange = {
                                state.amoled = it
                                prefs.amoled = it
                            },
                        )
                    },
                    onClick = {
                        state.amoled = !state.amoled
                        prefs.amoled = state.amoled
                    },
                )
            }

            SectionHeader("应用图标")
            GroupCard {
                SettingRow(
                    title = "应用图标",
                    subtitle = iconSummary(prefs),
                    trailing = {
                        Text(
                            text = "›",
                            fontSize = 18.sp,
                            color = colors.onSurfaceVariantSummary,
                        )
                    },
                    onClick = { state.sub = "appicon" },
                )
            }

            SectionHeader("主题色")
            GroupCard {
                SettingRow(
                    title = "动态取色",
                    subtitle = if (state.dynamicColor) "跟随壁纸取色" else "使用下方主题色",
                    trailing = {
                        Switch(
                            checked = state.dynamicColor,
                            onCheckedChange = {
                                state.dynamicColor = it
                                prefs.dynamicColor = it
                            },
                        )
                    },
                    onClick = {
                        state.dynamicColor = !state.dynamicColor
                        prefs.dynamicColor = state.dynamicColor
                    },
                )
                DividerLine()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        text = "主题色",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (state.dynamicColor) colors.disabledOnSurface else colors.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            state.dynamicColor -> "由动态取色接管"
                            state.seedColor == 0 -> "${ThemeEngine.from(state.themeEngine).label} 默认色"
                            else -> hexOf(state.seedColor)
                        },
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(12.dp))
                    ColorSwatchGrid(
                        selected = if (state.dynamicColor) Int.MIN_VALUE else state.seedColor,
                        enabled = !state.dynamicColor,
                        onPick = { argb ->
                            state.seedColor = argb
                            prefs.seedColor = argb
                        },
                        onCustom = { showCustomColor = true },
                    )
                    if (!state.dynamicColor && state.seedColor != 0) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "恢复引擎默认色",
                                fontSize = 12.sp,
                                color = colors.primary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .tapHaptic {
                                        state.seedColor = 0
                                        prefs.seedColor = 0
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            SectionHeader("背景")
            GroupCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        text = "渐变或相册图片",
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(10.dp))
                    BackdropSwatchRow(
                        selected = state.backdrop,
                        onPick = { id ->
                            state.backdrop = id
                            prefs.backdrop = id
                        },
                        onPickImage = { pickBackdrop.launch(arrayOf("image/*")) },
                    )
                }
                if (state.backdrop != "none") {
                    DividerLine()
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        if (state.backdrop == "custom") {
                            ColorSlider(
                                "图片模糊",
                                state.backdropBlur * 100f,
                                0f..100f,
                                "${(state.backdropBlur * 100).toInt()}%",
                            ) { v ->
                                state.backdropBlur = v / 100f
                                prefs.backdropBlur = v / 100f
                            }
                        }
                        ColorSlider(
                            "压暗",
                            state.backdropDim * 100f,
                            0f..100f,
                            "${(state.backdropDim * 100).toInt()}%",
                        ) { v ->
                            state.backdropDim = v / 100f
                            prefs.backdropDim = v / 100f
                        }
                    }
                }
            }

            SectionHeader("首页卡片")
            GroupCard {
                SettingRow(
                    title = "背景图",
                    subtitle = if (heroCard == null) "更换首页卡片图片" else "已设置",
                    trailing = {
                        Text(
                            text = if (heroCard == null) "选择" else "更换",
                            fontSize = 14.sp,
                            color = colors.primary,
                        )
                    },
                    onClick = { pickHero.launch(arrayOf("image/*")) },
                )
                if (heroCard != null) {
                    DividerLine()
                    SettingRow(
                        title = "清除背景图",
                        subtitle = "恢复主题色",
                        onClick = {
                            runCatching { java.io.File(heroCard!!).delete() }
                            prefs.homeCardImage = null
                            heroCard = null
                            state.heroCardRev++
                        },
                    )
                }
            }

            SectionHeader("主页卡片贴纸")
            GroupCard {
                SettingRow(
                    title = "添加图片",
                    subtitle = "最多 ${Sticker.MAX_COUNT} 张",
                    trailing = {
                        Text(
                            text = if (stickers.size < Sticker.MAX_COUNT) "＋" else "已满",
                            fontSize = 16.sp,
                            color = if (stickers.size < Sticker.MAX_COUNT) colors.primary else colors.onSurfaceVariantSummary,
                        )
                    },
                    onClick = {
                        if (stickers.size < Sticker.MAX_COUNT) pickSticker.launch(arrayOf("image/*"))
                    },
                )
                stickers.forEachIndexed { index, _ ->
                    DividerLine()
                    SettingRow(
                        title = "贴纸 ${index + 1}",
                        subtitle = "调整位置与大小",
                        onClick = { editingSticker = index },
                    )
                }
            }

            editingSticker?.let { index ->
                if (index in stickers.indices) {
                    StickerEditorDialog(
                        initial = stickers[index],
                        onDismiss = { editingSticker = null },
                        onSave = { s ->
                            stickers = stickers.toMutableList().also { it[index] = s }
                            prefs.heroStickers = encodeStickers(stickers)
                            state.stickerRev++
                            editingSticker = null
                        },
                        onDelete = {
                            stickers = stickers.filterIndexed { j, _ -> j != index }
                            prefs.heroStickers = encodeStickers(stickers)
                            state.stickerRev++
                            editingSticker = null
                        },
                    )
                }
            }

            SectionHeader("取色细节")
            GroupCard {
                SettingRow(
                    title = "取色风格",
                    subtitle = "明度与饱和度",
                )
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                    PaletteStyleChips(
                        selected = PaletteStyle.from(state.paletteStyle),
                        onSelect = {
                            state.paletteStyle = it.id
                            prefs.paletteStyle = it.id
                        },
                    )
                }
                DividerLine()
                                OptionPreference(
                    title = "取色规范",
                    subtitle = when {
                        ColorSpecMode.from(state.colorSpec) == ColorSpecMode.SPEC_2025 &&
                            !PaletteStyle.from(state.paletteStyle).supports2025 ->
                            "当前风格不支持 2025，按 2021 计算"
                        ColorSpecMode.from(state.colorSpec) == ColorSpecMode.SPEC_2025 ->
                            "色调更亮"
                        else -> "兼容性最好"
                    },
                    options = listOf("Material 3 (2021)", "Expressive (2025)"),
                    selectedIndex = if (ColorSpecMode.from(state.colorSpec) == ColorSpecMode.SPEC_2025) 1 else 0,
                    onSelect = { i ->
                        val spec = if (i == 1) ColorSpecMode.SPEC_2025 else ColorSpecMode.SPEC_2021
                        state.colorSpec = spec.id
                        prefs.colorSpec = spec.id
                    },
                )
            }

            SectionHeader("文字大小")
            GroupCard {
                                OptionPreference(
                    title = "字体缩放",
                    subtitle = "仅调整文字大小",
                    options = listOf("小", "标准", "大"),
                    selectedIndex = when {
                        state.fontScale < 0.96f -> 0
                        state.fontScale > 1.06f -> 2
                        else -> 1
                    },
                    onSelect = { i ->
                        val v = when (i) {
                            0 -> 0.9f
                            2 -> 1.15f
                            else -> 1f
                        }
                        state.fontScale = v
                        prefs.fontScale = v
                    },
                )
            }

            if (state.themeEngine != ThemeEngine.COUI.id) {
            SectionHeader("底栏")
            GroupCard {
                                OptionPreference(
                    title = "样式",
                    subtitle = null,
                    options = listOf("贴底", "悬浮"),
                    selectedIndex = if (state.navFloating) 1 else 0,
                    onSelect = { i ->
                        state.navStyle = if (i == 1) NAV_FLOATING else NAV_DOCKED
                        prefs.navStyle = state.navStyle
                    },
                )
                DividerLine()
                SettingRow(
                    title = "液态玻璃",
                    subtitle = when {
                        !state.navFloating -> "仅悬浮样式可用"
                        state.navGlass -> "折射与边缘高光"
                        else -> "实心胶囊"
                    },
                    trailing = {
                        Switch(
                            checked = state.navFloating && state.navGlass,
                            enabled = state.navFloating,
                            onCheckedChange = {
                                state.navGlass = it
                                prefs.navGlass = it
                            },
                        )
                    },
                    onClick = if (state.navFloating) {
                        {
                            state.navGlass = !state.navGlass
                            prefs.navGlass = state.navGlass
                        }
                    } else {
                        null
                    },
                )
                DividerLine()
                SettingRow(
                    title = "背景模糊",
                    subtitle = when {
                        !state.navFloating -> "仅悬浮样式可用"
                        state.navBlur -> "模糊后方内容"
                        else -> "半透明底色"
                    },
                    trailing = {
                        Switch(
                            checked = state.navFloating && state.navBlur,
                            enabled = state.navFloating && state.navGlass,
                            onCheckedChange = {
                                state.navBlur = it
                                prefs.navBlur = it
                            },
                        )
                    },
                    onClick = if (state.navFloating && state.navGlass) {
                        {
                            state.navBlur = !state.navBlur
                            prefs.navBlur = state.navBlur
                        }
                    } else {
                        null
                    },
                )
            }

            } else {
                SectionHeader("底栏")
                GroupCard {
                    SettingRow(
                        title = "COUI 胶囊底栏",
                        subtitle = "ColorOS 引擎使用 COUI 自带的浮动底栏，样式由组件库控制",
                    )
                }
            }

            SectionHeader("交互")
            GroupCard {
                SettingRow(
                    title = "预测性返回",
                    subtitle = if (state.predictiveBack) {
                        "页面跟手，松手弹回（Android 13+）"
                    } else {
                        "已关闭"
                    },
                    trailing = {
                        Switch(
                            checked = state.predictiveBack,
                            onCheckedChange = {
                                state.predictiveBack = it
                                prefs.predictiveBack = it
                            },
                        )
                    },
                    onClick = {
                        state.predictiveBack = !state.predictiveBack
                        prefs.predictiveBack = state.predictiveBack
                    },
                )
                DividerLine()
                SettingRow(
                    title = "按键振动",
                    subtitle = if (hapticsOn) "点按按钮、设置行、底栏时轻振一下" else "已关闭",
                    trailing = {
                        Switch(
                            checked = hapticsOn,
                            onCheckedChange = {
                                hapticsOn = it
                                prefs.haptics = it
                            },
                        )
                    },
                    onClick = {
                        hapticsOn = !hapticsOn
                        prefs.haptics = hapticsOn
                    },
                )
            }

            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill(
                    text = "恢复默认外观",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        state.themeEngine = ThemeEngine.MIUIX.id
                        state.theme = THEME_SYSTEM
                        state.dynamicColor = true
                        state.seedColor = 0
                        state.paletteStyle = PaletteStyle.TONAL_SPOT.id
                        state.colorSpec = ColorSpecMode.SPEC_2021.id
                        state.amoled = false
                        state.fontScale = 1f
                        state.predictiveBack = true
                        prefs.themeEngine = state.themeEngine
                        prefs.theme = state.theme
                        prefs.dynamicColor = state.dynamicColor
                        prefs.seedColor = 0
                        prefs.paletteStyle = state.paletteStyle
                        prefs.colorSpec = state.colorSpec
                        prefs.amoled = false
                        prefs.fontScale = 1f
                        prefs.predictiveBack = true
                        state.toast("外观已恢复默认")
                    },
                )
            }
            Text(
                text = "仅影响界面配色。",
                fontSize = 11.sp,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showCustomColor) {
        CustomColorDialog(
            initial = state.seedColor.takeIf { it != 0 }
                ?: ThemeSeeds.defaultSeed(ThemeEngine.from(state.themeEngine)),
            onDismiss = { showCustomColor = false },
            onConfirm = { argb ->
                state.seedColor = argb
                prefs.seedColor = argb
                // 手动选了颜色，就把动态取色让开，不然选了也看不到
                if (state.dynamicColor) {
                    state.dynamicColor = false
                    prefs.dynamicColor = false
                }
                showCustomColor = false
            },
        )
    }
}

// ---------------- 预览 ----------------

@Composable
private fun PalettePreview(state: MainState) {
    val colors = MiuixTheme.colorScheme
    val engine = ThemeEngine.from(state.themeEngine)
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        colors = CardDefaults.defaultColors(color = colors.surface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "预览",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${engine.label} · ${ThemeMode.from(state.theme).label} · " +
                            when {
                                state.dynamicColor -> "壁纸取色"
                                state.seedColor != 0 -> hexOf(state.seedColor)
                                else -> "默认色"
                            },
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(if (LocalSkyUiEngine.current == ThemeEngine.APPLE) 2.dp else 10.dp))
                        .background(colors.primary.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "Aa 主题色",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.primary,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            val apple = LocalSkyUiEngine.current == ThemeEngine.APPLE
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryPill("开始演奏", onClick = {}, modifier = Modifier.weight(1f))
                if (apple) {
                    AppleButtonSecondary("次要按钮", onClick = {}, modifier = Modifier.weight(1f))
                } else {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(colors.secondaryContainer)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = "次要按钮",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSecondaryContainer,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("开关", fontSize = 13.sp, color = colors.onSurface, modifier = Modifier.weight(1f))
                Switch(checked = true, onCheckedChange = {})
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                PreviewSwatch(colors.primary, "主色", Modifier.weight(1f))
                PreviewSwatch(colors.secondary, "次色", Modifier.weight(1f))
                PreviewSwatch(colors.tertiaryContainer, "第三", Modifier.weight(1f))
                PreviewSwatch(colors.error, "错误", Modifier.weight(1f))
                PreviewSwatch(colors.surfaceContainerHigh, "卡片", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PreviewSwatch(color: Color, label: String, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    val r = 10.dp
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(r))
                .background(color)
                .border(1.dp, colors.dividerLine, RoundedCornerShape(r)),
        )
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 9.sp, color = colors.onSurfaceVariantSummary)
    }
}

// ---------------- 引擎 ----------------

@Composable
private fun ThemeEngineRow(engine: ThemeEngine, selected: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    // 引擎单选：COUI 引擎下用 COUI 的 RadioButton（连续曲率圆环 + 主题色），
    // 其它引擎保留原来手画的 20dp 圆环，保证 Miuix / Material / Apple 观感不变。
    val coui = LocalSkyUiEngine.current == ThemeEngine.COUI
    val couiAccent = CouiTheme.colorScheme.accent
    val couiDark = CouiTheme.isDark
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tapHaptic { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (coui) {
            CouiRadioButton(
                modifier = Modifier.size(22.dp),
                selected = selected,
                enabled = true,
                colors = CouiRadioButtonDefaults.colors(couiAccent, couiDark),
            )
        } else {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (selected) 6.dp else 1.5.dp,
                        color = if (selected) colors.primary else colors.outline,
                        shape = CircleShape,
                    ),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = engine.label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
        }
        Spacer(Modifier.width(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf(colors.primary, colors.secondaryContainer, colors.tertiaryContainer).forEach {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(it),
                )
            }
        }
    }
}

// ---------------- 主题色 ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorSwatchGrid(
    selected: Int,
    enabled: Boolean,
    onPick: (Int) -> Unit,
    onCustom: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        maxItemsInEachRow = 7,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 「引擎默认」：不是某个具体颜色，而是一颗 0
        SwatchCell(
            selected = selected == 0,
            enabled = enabled,
            onClick = { onPick(0) },
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text("自动", fontSize = 8.5.sp, color = colors.onSurfaceSecondary)
            }
        }
        ThemeSeeds.presets.forEach { seed ->
            SwatchCell(
                selected = selected == seed.argb,
                enabled = enabled,
                onClick = { onPick(seed.argb) },
            ) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(seed.argb)),
                )
            }
        }
        SwatchCell(selected = false, enabled = enabled, onClick = onCustom) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.sweepGradient(
                            listOf(
                                Color(0xFFE57373), Color(0xFFFFB74D), Color(0xFFFFF176),
                                Color(0xFF81C784), Color(0xFF4FC3F7), Color(0xFF9575CD),
                                Color(0xFFF06292), Color(0xFFE57373),
                            )
                        )
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text("+", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

@Composable
private fun SwatchCell(
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .then(
                if (selected) {
                    Modifier.border(2.dp, colors.primary, CircleShape)
                } else {
                    Modifier.border(1.dp, colors.dividerLine, CircleShape)
                }
            )
            .tapHaptic(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaletteStyleChips(
    selected: PaletteStyle,
    onSelect: (PaletteStyle) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PaletteStyle.entries.forEach { style ->
            val active = style == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (active) colors.primary else colors.surfaceVariant)
                    .tapHaptic { onSelect(style) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = style.label,
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    color = if (active) colors.onPrimary else colors.onSurfaceSecondary,
                )
            }
        }
    }
}

// ---------------- 自定义颜色 ----------------

@Composable
private fun CustomColorDialog(
    initial: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val initialHsv = remember(initial) { FloatArray(3).also { AndroidColor.colorToHSV(initial, it) } }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember { mutableFloatStateOf(initialHsv[2]) }
    var hexDraft by remember { mutableStateOf(hexOf(initial)) }
    val current = AndroidColor.HSVToColor(floatArrayOf(hue, saturation, brightness))
    val currentColor = Color(current)

    WindowDialog(
        show = true,
        title = "自定义主题色",
        summary = "拖动滑杆或输入 #RRGGBB。",
        onDismissRequest = onDismiss,
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(currentColor),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(hexOf(current), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "色相 ${hue.toInt()}° · 饱和 ${(saturation * 100).toInt()}% · 明度 ${(brightness * 100).toInt()}%",
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            com.skyfire.piano.ui.kit.TextField(
                value = hexDraft,
                onValueChange = { raw ->
                    hexDraft = raw
                    parseHex(raw)?.let { argb ->
                        val hsv = FloatArray(3).also { AndroidColor.colorToHSV(argb, it) }
                        hue = hsv[0]
                        saturation = hsv[1]
                        brightness = hsv[2]
                    }
                },
                label = "十六进制（#RRGGBB）",
                useLabelAsPlaceholder = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            ColorSlider("色相", hue, 0f..360f, "${hue.toInt()}°") {
                hue = it
                hexDraft = hexOf(AndroidColor.HSVToColor(floatArrayOf(hue, saturation, brightness)))
            }
            ColorSlider("饱和度", saturation, 0f..1f, "${(saturation * 100).toInt()}%") {
                saturation = it
                hexDraft = hexOf(AndroidColor.HSVToColor(floatArrayOf(hue, saturation, brightness)))
            }
            ColorSlider("明度", brightness, 0.05f..1f, "${(brightness * 100).toInt()}%") {
                brightness = it
                hexDraft = hexOf(AndroidColor.HSVToColor(floatArrayOf(hue, saturation, brightness)))
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                PrimaryPill(
                    text = "使用这个颜色",
                    modifier = Modifier.weight(1f),
                    onClick = { onConfirm(current) },
                )
            }
        }
    }
}

@Composable
private fun ColorSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onChange: (Float) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, fontSize = 12.sp, color = colors.onSurface)
            Text(valueText, fontSize = 12.sp, color = colors.primary)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            height = 24.dp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------- 小工具 ----------------

private fun hexOf(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)

private fun parseHex(text: String): Int? {
    val t = text.trim().removePrefix("#").removePrefix("0x").removePrefix("0X")
    if (t.length != 6) return null
    if (t.any { it !in "0123456789abcdefABCDEF" }) return null
    return (0xFF000000.toInt()) or t.toLong(16).toInt()
}

/** 背景选择：无 / 六套渐变 / 相册图片；选中项用主题色描边 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackdropSwatchRow(
    selected: String,
    onPick: (String) -> Unit,
    onPickImage: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BackdropTile(
            label = "无",
            selected = selected == "none",
            brush = null,
            onClick = { onPick("none") },
        )
        Backdrops.presets.forEach { preset ->
            BackdropTile(
                label = preset.label,
                selected = selected == preset.id,
                brush = Brush.verticalGradient(preset.colors.map { Color(it) }),
                onClick = { onPick(preset.id) },
            )
        }
        BackdropTile(
            label = "图片",
            selected = selected == "custom",
            brush = null,
            isImageAction = true,
            onClick = onPickImage,
        )
    }
}

@Composable
private fun BackdropTile(
    label: String,
    selected: Boolean,
    brush: Brush?,
    isImageAction: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .tapHaptic(onClick = onClick)
            .padding(4.dp),
    ) {
        Box(
            Modifier
                .size(52.dp, 34.dp)
                .clip(RoundedCornerShape(10.dp))
                .then(
                    when {
                        brush != null -> Modifier.background(brush)
                        isImageAction -> Modifier.background(colors.primary.copy(alpha = 0.10f))
                        else -> Modifier.background(colors.surfaceVariant)
                    },
                )
                .then(
                    if (selected) Modifier.border(2.dp, colors.primary, RoundedCornerShape(10.dp))
                    else Modifier.border(1.dp, colors.dividerLine, RoundedCornerShape(10.dp)),
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isImageAction -> Text("＋", fontSize = 15.sp, color = colors.primary, fontWeight = FontWeight.Medium)
                brush == null -> Text("无", fontSize = 10.sp, color = colors.onSurfaceVariantSummary)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            fontSize = 10.5.sp,
            color = if (selected) colors.primary else colors.onSurfaceVariantSummary,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

private fun iconSummary(prefs: Prefs): String {
    val icon = LauncherIcons.find(prefs.appIcon)
    return icon.label + if (prefs.appIconDynamic) " · 跟随系统取色" else " · 固定颜色"
}
