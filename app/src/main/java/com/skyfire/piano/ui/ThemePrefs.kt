package com.skyfire.piano.ui.theme

import com.skyfire.piano.data.Prefs

/** 从 SharedPreferences 读出完整外观配置（悬浮窗在非 Compose 上下文里也要用）。 */
fun Prefs.themeConfig(): ThemeConfig = ThemeConfig(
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
