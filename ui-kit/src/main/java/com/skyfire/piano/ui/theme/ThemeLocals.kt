package com.skyfire.piano.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf

/** 当前界面引擎；SkyComponents / SkyTheme 都读它。 */
val LocalSkyUiEngine = staticCompositionLocalOf { ThemeEngine.MIUIX }

/** 激进 COUI：只在 COUI 引擎下由 SkyTheme 置为 true。 */
val LocalCouiAggressive = staticCompositionLocalOf { false }
