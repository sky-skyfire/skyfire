package com.skyfire.piano.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Density
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.ui.theme.LocalCouiAggressive
import com.skyfire.piano.ui.theme.LocalSkyUiEngine
import com.skyfire.piano.ui.theme.AppleThemeTokens
import com.skyfire.piano.ui.theme.LocalAppleTokens
import com.skyfire.piano.ui.theme.ColorSpecMode
import com.skyfire.piano.ui.theme.PaletteStyle
import com.skyfire.piano.ui.theme.SkyPalette
import com.skyfire.piano.ui.theme.ThemeConfig
import com.skyfire.piano.ui.theme.ThemeEngine
import com.skyfire.piano.ui.theme.ThemeMode
import com.skyfire.piano.ui.theme.ThemeSeeds
import top.yukonga.miuix.kmp.theme.MiuixTheme

const val THEME_SYSTEM = "system"
const val THEME_LIGHT = "light"
const val THEME_DARK = "dark"

fun isDarkMode(mode: String): Boolean = when (mode) {
    THEME_DARK -> true
    THEME_LIGHT -> false
    else -> false
}

@Composable
fun skyIsDark(mode: String): Boolean = when (mode) {
    THEME_DARK -> true
    THEME_LIGHT -> false
    else -> isSystemInDarkTheme()
}

@Composable
fun skyIsDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

/** 预设的 Material 排版。字号都由调用点显式给，这里只是给 Material 组件一个默认。 */
private val SkyMaterialTypography = Typography()

/**
 * 主题入口：先算种子色，再按引擎生成两套颜色——
 * Material 组件读 [MaterialTheme]，Miuix 组件读 [MiuixTheme]；两套颜色来自同一个 HCT 方案，
 * 所以混用两种组件也不会撞色。
 */
@Composable
fun SkyTheme(config: ThemeConfig, content: @Composable () -> Unit) {
    val dark = skyIsDark(config.mode)
    val resources = LocalResources.current
    // 壁纸强调色：Android 12+ 的 system_accent1_500 就是 Material You 的种子色
    val wallpaperSeed = remember(resources) {
        runCatching { resources.getColor(android.R.color.system_accent1_500, null) }
            .getOrDefault(ThemeSeeds.defaultSeed(config.engine))
    }
    val seed = when {
        config.dynamicColor -> wallpaperSeed
        config.seedColor != 0 -> config.seedColor
        else -> ThemeSeeds.defaultSeed(config.engine)
    }
    val scheme = remember(seed, dark, config.paletteStyle, config.colorSpec) {
        SkyPalette.dynamicScheme(seed, dark, config.paletteStyle, config.colorSpec)
    }
    // 没开动态取色也没选自定义色时，Miuix 引擎用原生那套蓝，别被 HCT 的染色带跑
    val stockMiuix = config.engine == ThemeEngine.MIUIX && !config.dynamicColor && config.seedColor == 0
    val apple = config.engine == ThemeEngine.APPLE
    val colors = remember(scheme, config.engine, config.amoled, stockMiuix, dark) {
        when {
            apple -> SkyPalette.appleMiuixColors(dark, config.amoled)
            stockMiuix -> SkyPalette.defaultMiuixColors(dark, config.amoled)
            else -> SkyPalette.miuixColors(scheme, config.engine, config.amoled)
        }
    }
    val material = remember(scheme, config.amoled, apple) {
        when {
            apple -> SkyPalette.appleMaterialColorScheme(dark, config.amoled)
            config.engine == ThemeEngine.COUI -> SkyPalette.couiMaterialColorScheme(scheme, config.amoled)
            else -> SkyPalette.materialColorScheme(scheme, config.amoled)
        }
    }
    val draftInk = remember(dark, config.amoled) { AppleThemeTokens.of(dark, config.amoled) }
    // 全局字体缩放：只动 fontScale，不动 density —— dp 布局不跟着放大，行高/间距保持原样。
    // 0.9 小 / 1.0 标准 / 1.15 大，取值在外观页。
    val ambientDensity = LocalDensity.current
    val scaledDensity = remember(ambientDensity, config.fontScale) {
        // 夹一层上下限：系统字体 1.3 × 应用 1.15 = 1.5 时，个别 30sp 的标题会顶穿固定高度
        val f = (ambientDensity.fontScale * config.fontScale).coerceIn(0.8f, 1.45f)
        Density(ambientDensity.density, f)
    }

    CompositionLocalProvider(
        LocalSkyUiEngine provides config.engine,
        LocalCouiAggressive provides (config.engine == ThemeEngine.COUI && config.couiAggressive),
        LocalAppleTokens provides draftInk,
        LocalDensity provides scaledDensity,
    ) {
        MaterialTheme(colorScheme = material, typography = SkyMaterialTypography) {
            // COUI 组件不读 MaterialTheme，需要自己的一套色板和深浅色；
            // 色板从同一个 HCT 方案生成，所以动态取色/主题色在这里也生效。
            com.itos.coui.theme.CouiTheme(
                darkTheme = dark,
                colorScheme = remember(material, dark) { SkyPalette.couiScheme(material, dark) },
            ) {
                MiuixTheme(colors = colors, content = content)
            }
        }
    }
}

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
