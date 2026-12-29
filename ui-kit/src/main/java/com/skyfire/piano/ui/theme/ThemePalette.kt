package com.skyfire.piano.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme as m3DarkColorScheme
import androidx.compose.material3.lightColorScheme as m3LightColorScheme
import androidx.compose.ui.graphics.Color
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.DynamicScheme
import com.materialkolor.scheme.SchemeContent
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.scheme.SchemeFidelity
import com.materialkolor.scheme.SchemeFruitSalad
import com.materialkolor.scheme.SchemeMonochrome
import com.materialkolor.scheme.SchemeNeutral
import com.materialkolor.scheme.SchemeRainbow
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * 调色盘生成。
 *
 * 两个引擎共用同一份 Material Color Utilities 的 HCT 算法（Miuix 运行时本来就依赖它），
 * 区别只在「怎么分角色」：
 *  - Miuix 引擎：按 Miuix 自己的映射，强调色只落在按钮/开关，底色更素；
 *  - Material 引擎：按 Material 3 的分层，卡片用 surfaceContainer，标题用 onSurfaceVariant，
 *    整体会带一点主题色的染色。
 *
 * 这样切引擎不只是换一个名字：默认的蓝（Miuix）和默认的紫（Material）就不一样，
 * 选「鲜艳 / 表现力」时两边的表面分层也不一样。
 */
object SkyPalette {

    /** 纯黑背景下的卡片、浮层。纯黑只给页面底色，卡片留一点点亮度，不然全糊成一片。 */
    private val AmoledSurface = Color(0xFF0A0A0A)
    private val AmoledSurfaceVariant = Color(0xFF151515)
    private val AmoledSurfaceHighest = Color(0xFF1F1F1F)
    private val AmoledDivider = Color(0xFF262626)
    private val AmoledOutline = Color(0xFF3A3A3A)

    fun dynamicScheme(
        seedArgb: Int,
        dark: Boolean,
        style: PaletteStyle,
        spec: ColorSpecMode,
    ): DynamicScheme {
        val specVersion = if (spec == ColorSpecMode.SPEC_2025 && style.supports2025) {
            ColorSpec.SpecVersion.SPEC_2025
        } else {
            ColorSpec.SpecVersion.SPEC_2021
        }
        val hct = Hct.fromInt(seedArgb)
        val platform = DynamicScheme.Platform.PHONE
        return when (style) {
            PaletteStyle.TONAL_SPOT -> SchemeTonalSpot(hct, dark, 0.0, specVersion, platform)
            PaletteStyle.NEUTRAL -> SchemeNeutral(hct, dark, 0.0, specVersion, platform)
            PaletteStyle.VIBRANT -> SchemeVibrant(hct, dark, 0.0, specVersion, platform)
            PaletteStyle.EXPRESSIVE -> SchemeExpressive(hct, dark, 0.0, specVersion, platform)
            PaletteStyle.RAINBOW -> SchemeRainbow(hct, dark, 0.0, specVersion, platform)
            PaletteStyle.FRUIT_SALAD -> SchemeFruitSalad(hct, dark, 0.0, specVersion, platform)
            PaletteStyle.MONOCHROME -> SchemeMonochrome(hct, dark, 0.0, specVersion, platform)
            PaletteStyle.FIDELITY -> SchemeFidelity(hct, dark, 0.0, specVersion, platform)
            PaletteStyle.CONTENT -> SchemeContent(hct, dark, 0.0, specVersion, platform)
        }
    }

    // ---------------- Material 3 ----------------

    fun materialColorScheme(scheme: DynamicScheme, amoled: Boolean): ColorScheme {
        val c = if (scheme.isDark) m3DarkColorScheme(
            primary = Color(scheme.primary),
            onPrimary = Color(scheme.onPrimary),
            primaryContainer = Color(scheme.primaryContainer),
            onPrimaryContainer = Color(scheme.onPrimaryContainer),
            inversePrimary = Color(scheme.inversePrimary),
            secondary = Color(scheme.secondary),
            onSecondary = Color(scheme.onSecondary),
            secondaryContainer = Color(scheme.secondaryContainer),
            onSecondaryContainer = Color(scheme.onSecondaryContainer),
            tertiary = Color(scheme.tertiary),
            onTertiary = Color(scheme.onTertiary),
            tertiaryContainer = Color(scheme.tertiaryContainer),
            onTertiaryContainer = Color(scheme.onTertiaryContainer),
            background = Color(scheme.background),
            onBackground = Color(scheme.onBackground),
            surface = Color(scheme.surface),
            onSurface = Color(scheme.onSurface),
            surfaceVariant = Color(scheme.surfaceVariant),
            onSurfaceVariant = Color(scheme.onSurfaceVariant),
            surfaceTint = Color(scheme.surfaceTint),
            inverseSurface = Color(scheme.inverseSurface),
            inverseOnSurface = Color(scheme.inverseOnSurface),
            error = Color(scheme.error),
            onError = Color(scheme.onError),
            errorContainer = Color(scheme.errorContainer),
            onErrorContainer = Color(scheme.onErrorContainer),
            outline = Color(scheme.outline),
            outlineVariant = Color(scheme.outlineVariant),
            scrim = Color(scheme.scrim),
            surfaceBright = Color(scheme.surfaceBright),
            surfaceDim = Color(scheme.surfaceDim),
            surfaceContainer = Color(scheme.surfaceContainer),
            surfaceContainerHigh = Color(scheme.surfaceContainerHigh),
            surfaceContainerHighest = Color(scheme.surfaceContainerHighest),
            surfaceContainerLow = Color(scheme.surfaceContainerLow),
            surfaceContainerLowest = Color(scheme.surfaceContainerLowest),
            primaryFixed = Color(scheme.primaryFixed),
            primaryFixedDim = Color(scheme.primaryFixedDim),
            onPrimaryFixed = Color(scheme.onPrimaryFixed),
            onPrimaryFixedVariant = Color(scheme.onPrimaryFixedVariant),
            secondaryFixed = Color(scheme.secondaryFixed),
            secondaryFixedDim = Color(scheme.secondaryFixedDim),
            onSecondaryFixed = Color(scheme.onSecondaryFixed),
            onSecondaryFixedVariant = Color(scheme.onSecondaryFixedVariant),
            tertiaryFixed = Color(scheme.tertiaryFixed),
            tertiaryFixedDim = Color(scheme.tertiaryFixedDim),
            onTertiaryFixed = Color(scheme.onTertiaryFixed),
            onTertiaryFixedVariant = Color(scheme.onTertiaryFixedVariant),
        ) else m3LightColorScheme(
            primary = Color(scheme.primary),
            onPrimary = Color(scheme.onPrimary),
            primaryContainer = Color(scheme.primaryContainer),
            onPrimaryContainer = Color(scheme.onPrimaryContainer),
            inversePrimary = Color(scheme.inversePrimary),
            secondary = Color(scheme.secondary),
            onSecondary = Color(scheme.onSecondary),
            secondaryContainer = Color(scheme.secondaryContainer),
            onSecondaryContainer = Color(scheme.onSecondaryContainer),
            tertiary = Color(scheme.tertiary),
            onTertiary = Color(scheme.onTertiary),
            tertiaryContainer = Color(scheme.tertiaryContainer),
            onTertiaryContainer = Color(scheme.onTertiaryContainer),
            background = Color(scheme.background),
            onBackground = Color(scheme.onBackground),
            surface = Color(scheme.surface),
            onSurface = Color(scheme.onSurface),
            surfaceVariant = Color(scheme.surfaceVariant),
            onSurfaceVariant = Color(scheme.onSurfaceVariant),
            surfaceTint = Color(scheme.surfaceTint),
            inverseSurface = Color(scheme.inverseSurface),
            inverseOnSurface = Color(scheme.inverseOnSurface),
            error = Color(scheme.error),
            onError = Color(scheme.onError),
            errorContainer = Color(scheme.errorContainer),
            onErrorContainer = Color(scheme.onErrorContainer),
            outline = Color(scheme.outline),
            outlineVariant = Color(scheme.outlineVariant),
            scrim = Color(scheme.scrim),
            surfaceBright = Color(scheme.surfaceBright),
            surfaceDim = Color(scheme.surfaceDim),
            surfaceContainer = Color(scheme.surfaceContainer),
            surfaceContainerHigh = Color(scheme.surfaceContainerHigh),
            surfaceContainerHighest = Color(scheme.surfaceContainerHighest),
            surfaceContainerLow = Color(scheme.surfaceContainerLow),
            surfaceContainerLowest = Color(scheme.surfaceContainerLowest),
            primaryFixed = Color(scheme.primaryFixed),
            primaryFixedDim = Color(scheme.primaryFixedDim),
            onPrimaryFixed = Color(scheme.onPrimaryFixed),
            onPrimaryFixedVariant = Color(scheme.onPrimaryFixedVariant),
            secondaryFixed = Color(scheme.secondaryFixed),
            secondaryFixedDim = Color(scheme.secondaryFixedDim),
            onSecondaryFixed = Color(scheme.onSecondaryFixed),
            onSecondaryFixedVariant = Color(scheme.onSecondaryFixedVariant),
            tertiaryFixed = Color(scheme.tertiaryFixed),
            tertiaryFixedDim = Color(scheme.tertiaryFixedDim),
            onTertiaryFixed = Color(scheme.onTertiaryFixed),
            onTertiaryFixedVariant = Color(scheme.onTertiaryFixedVariant),
        )
        if (!amoled || !scheme.isDark) return c
        return c.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF080808),
            surfaceContainer = AmoledSurface,
            surfaceContainerHigh = AmoledSurfaceVariant,
            surfaceContainerHighest = AmoledSurfaceHighest,
            surfaceBright = AmoledSurfaceHighest,
            outlineVariant = AmoledDivider,
            outline = AmoledOutline,
        )
    }

    // ---------------- Miuix ----------------

    /** 没开动态取色、也没选自定义色时的 Miuix 原生配色（就是换引擎之前那套蓝）。 */
    fun defaultMiuixColors(dark: Boolean, amoled: Boolean): Colors {
        val c: Colors = if (dark) darkColorScheme() else lightColorScheme()
        return if (amoled && dark) c.amoled() else c
    }

    fun miuixColors(
        scheme: DynamicScheme,
        engine: ThemeEngine,
        amoled: Boolean,
    ): Colors {
        val c: Colors = when (engine) {
            ThemeEngine.MATERIAL -> materialMappedMiuixColors(scheme)
            ThemeEngine.COUI -> couiMappedMiuixColors(scheme)
            else -> miuixMappedColors(scheme)
        }
        return if (amoled && scheme.isDark) c.amoled() else c
    }

    // ---------------- COUI（ColorOS 17） ----------------

    /**
     * COUI 引擎在 Miuix 组件上的映射：沿用 Material 的角色分层，但把中性面换成
     * ColorOS 17 的「浅灰底 + 纯白卡」/「纯黑底 + 深灰卡」。强调色仍然来自 HCT，
     * 所以动态取色、主题色和取色风格在这一套里照样生效。
     */
    private fun couiMappedMiuixColors(roles: DynamicScheme): Colors {
        val base = materialMappedMiuixColors(roles)
        val dark = roles.isDark
        return base.copy(
            background = if (dark) Color.Black else Color(0xFFF0F1F2),
            surface = if (dark) Color(0xFF1A1A1A) else Color.White,
            surfaceVariant = if (dark) Color(0xFF202022) else Color(0xFFF5F5F6),
            surfaceContainer = if (dark) Color(0xFF1A1A1A) else Color.White,
            surfaceContainerHigh = if (dark) Color(0xFF242426) else Color.White,
            surfaceContainerHighest = if (dark) Color(0xFF2E2E30) else Color(0xFFFAFAFB),
            dividerLine = if (dark) Color(0xFF2A2A2C) else Color(0xFFE4E5E7),
            outline = if (dark) Color(0xFF3A3A3C) else Color(0xFFC8C9CC),
        )
    }

    /** COUI 的 MaterialTheme 映射：给 M3 文本框、按钮和弹窗一个和页面一致的底色。 */
    fun couiMaterialColorScheme(roles: DynamicScheme, amoled: Boolean): ColorScheme {
        val base = materialColorScheme(roles, amoled)
        val dark = roles.isDark
        return base.copy(
            background = if (dark) Color.Black else Color(0xFFF0F1F2),
            surface = if (dark) Color(0xFF1A1A1A) else Color.White,
            surfaceVariant = if (dark) Color(0xFF202022) else Color(0xFFF5F5F6),
            surfaceContainerLowest = if (dark) Color(0xFF121214) else Color(0xFFF7F7F8),
            surfaceContainerLow = if (dark) Color(0xFF1A1A1C) else Color.White,
            surfaceContainer = if (dark) Color(0xFF1E1E20) else Color.White,
            surfaceContainerHigh = if (dark) Color(0xFF242426) else Color.White,
            surfaceContainerHighest = if (dark) Color(0xFF2E2E30) else Color(0xFFFAFAFB),
            outlineVariant = if (dark) Color(0xFF2A2A2C) else Color(0xFFE4E5E7),
        )
    }

    /** COUI 组件自己的色板：卡片用半透明白/深灰，页面底色跟 M3 一致。 */
    fun couiScheme(m3: ColorScheme, dark: Boolean): com.itos.coui.theme.CouiColorScheme =
        com.itos.coui.theme.CouiColorScheme(
            accent = m3.primary,
            onAccent = m3.onPrimary,
            surface = m3.surfaceContainerHigh,
            container = m3.surfaceContainerHigh,
            onSurface = m3.onSurface,
            onSurfaceVariant = m3.onSurfaceVariant,
            outlineVariant = m3.outlineVariant,
            accentOnSurface = m3.primary,
            menuSurface = m3.surfaceContainerHigh,
            checkboxAccent = m3.primary,
            menuCheckboxAccent = m3.primary,
            background = m3.background,
            card = if (dark) Color.White.copy(alpha = 0.10f) else Color.White,
        )

    // ---------------- 图纸 ----------------

    /**
     * 图纸引擎不取色：单色方案，色相整个不参与（chroma = 0）。
     *
     * 纸上真正的墨色在 AppleThemeTokens 里，这里只是保证还在读 MaterialTheme / MiuixTheme
     * 的老组件跟着一起变灰，不会在图纸里冒出一块紫。
     */
    fun appleScheme(dark: Boolean): DynamicScheme = SchemeTonalSpot(
        // 种子取 systemBlue：这样还在读 MaterialTheme / MiuixTheme 的老组件
        // 拿到的也是偏蓝的强调色和接近 #F2F2F7 的中性面，不会在 iOS 界面里冒出一块紫。
        Hct.fromInt(0xFF007AFF.toInt()),
        dark,
        0.0,
        ColorSpec.SpecVersion.SPEC_2021,
        DynamicScheme.Platform.PHONE,
    )

    fun appleMaterialColorScheme(dark: Boolean, amoled: Boolean): ColorScheme =
        materialColorScheme(appleScheme(dark), amoled)

    fun appleMiuixColors(dark: Boolean, amoled: Boolean): Colors {
        val c: Colors = miuixMappedColors(appleScheme(dark))
        return if (amoled && dark) c.amoled() else c
    }

    /**
     * Miuix 自己的角色映射（照抄 Miuix 的 MonetMapping，保持和它原生 Monet 一致）。
     * 强调色只在 primary 系列，secondary 拿 outlineVariant，所以看起来更「素」。
     */
    private fun miuixMappedColors(roles: DynamicScheme): Colors {
        // 卡片色用 surfaceContainer：Material 的 background 和 surface 在 Monet 下几乎同色，
        // 直接照抄会让 GroupCard 融进背景里（这个 App 的卡片全靠 surface 和 background 的差值分层）
        val baseSurface = Color(roles.surfaceContainer)
        val baseSurfaceContainerHigh = Color(roles.surfaceContainerHigh)
        val onSurface = Color(roles.onSurface)
        val onSurfaceSecondaryOpaque = ensureOpaqueOver(onSurface.copy(alpha = 0.8f), baseSurface)
        val onSurfaceContainerHighOpaque = ensureOpaqueOver(onSurface.copy(alpha = 0.8f), baseSurfaceContainerHigh)
        val primary = Color(roles.primary)
        val onPrimary = Color(roles.onPrimary)
        val sliderBackground = ensureOpaqueOver(primary.copy(alpha = 0.2f), baseSurface)
        val disabledPrimaryOpaque = ensureOpaqueOver(primary.copy(alpha = 0.38f), baseSurface)
        val disabledOnPrimaryOpaque = ensureOpaqueOver(onPrimary.copy(alpha = 0.38f), disabledPrimaryOpaque)
        val disabledPrimaryButtonOpaque = ensureOpaqueOver(primary.copy(alpha = 0.38f), baseSurface)
        val disabledOnPrimaryButtonOpaque = ensureOpaqueOver(onPrimary.copy(alpha = 0.6f), disabledPrimaryButtonOpaque)
        val disabledPrimarySliderOpaque = ensureOpaqueOver(primary.copy(alpha = 0.38f), baseSurface)
        val disabledSecondaryOpaque = ensureOpaqueOver(Color(roles.outlineVariant).copy(alpha = 0.5f), baseSurface)
        val disabledOnSecondaryOpaque = ensureOpaqueOver(onSurface.copy(alpha = 0.38f), disabledSecondaryOpaque)
        val disabledSecondaryVariantOpaque =
            ensureOpaqueOver(Color(roles.surfaceContainerHigh).copy(alpha = 0.6f), baseSurface)
        val disabledOnSecondaryVariantOpaque =
            ensureOpaqueOver(onSurface.copy(alpha = 0.38f), disabledSecondaryVariantOpaque)

        return Colors(
            primary = primary,
            onPrimary = onPrimary,
            primaryVariant = Color(roles.primaryFixed),
            onPrimaryVariant = Color(roles.onPrimaryFixed),
            error = Color(roles.error),
            onError = Color(roles.onError),
            errorContainer = Color(roles.errorContainer),
            onErrorContainer = Color(roles.onErrorContainer),
            disabledPrimary = disabledPrimaryOpaque,
            disabledOnPrimary = disabledOnPrimaryOpaque,
            disabledPrimaryButton = disabledPrimaryButtonOpaque,
            disabledOnPrimaryButton = disabledOnPrimaryButtonOpaque,
            disabledPrimarySlider = disabledPrimarySliderOpaque,
            primaryContainer = Color(roles.primaryContainer),
            onPrimaryContainer = Color(roles.onPrimaryContainer),
            secondary = Color(roles.outlineVariant),
            onSecondary = Color(roles.outline),
            secondaryVariant = Color(roles.surfaceContainerHigh),
            onSecondaryVariant = onSurface,
            disabledSecondary = disabledSecondaryOpaque,
            disabledOnSecondary = disabledOnSecondaryOpaque,
            disabledSecondaryVariant = disabledSecondaryVariantOpaque,
            disabledOnSecondaryVariant = disabledOnSecondaryVariantOpaque,
            secondaryContainer = Color(roles.secondaryContainer),
            onSecondaryContainer = Color(roles.onSecondaryContainer),
            secondaryContainerVariant = Color(roles.surfaceContainerHighest),
            onSecondaryContainerVariant = Color(roles.onSurfaceVariant),
            tertiaryContainer = Color(roles.tertiaryContainer),
            onTertiaryContainer = Color(roles.onTertiaryContainer),
            tertiaryContainerVariant = Color(roles.onTertiaryContainer),
            background = Color(roles.background),
            onBackground = Color(roles.onBackground),
            onBackgroundVariant = primary,
            surface = baseSurface,
            onSurface = onSurface,
            surfaceVariant = Color(roles.surfaceVariant),
            onSurfaceSecondary = onSurfaceSecondaryOpaque,
            onSurfaceVariantSummary = Color(roles.onSurfaceVariant),
            onSurfaceVariantActions = Color(roles.onSurfaceVariant),
            disabledOnSurface = onSurface,
            surfaceContainer = Color(roles.surfaceContainer),
            onSurfaceContainer = onSurface,
            onSurfaceContainerVariant = Color(roles.onSurfaceVariant),
            surfaceContainerHigh = Color(roles.surfaceContainerHigh),
            onSurfaceContainerHigh = onSurfaceContainerHighOpaque,
            surfaceContainerHighest = Color(roles.surfaceContainerHighest),
            onSurfaceContainerHighest = onSurface,
            outline = Color(roles.outline),
            dividerLine = Color(roles.outlineVariant),
            windowDimming = if (roles.isDark) Color.Black.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.3f),
            sliderKeyPoint = primary,
            sliderKeyPointForeground = Color(roles.surfaceContainerHigh),
            sliderBackground = sliderBackground,
        )
    }

    /**
     * Material 引擎在 Miuix 组件上的映射：卡片用 surfaceContainer，标题/说明用 onSurfaceVariant，
     * 强调色会同时出现在 primary 和 primaryContainer 上 —— 更接近 Material 3 的层次。
     */
    private fun materialMappedMiuixColors(roles: DynamicScheme): Colors {
        val baseSurface = Color(roles.surfaceContainer)
        val onSurface = Color(roles.onSurface)
        val onSurfaceVariant = Color(roles.onSurfaceVariant)
        val primary = Color(roles.primary)
        val onPrimary = Color(roles.onPrimary)
        val disabledPrimaryOpaque = ensureOpaqueOver(primary.copy(alpha = 0.38f), baseSurface)
        val disabledOnPrimaryOpaque = ensureOpaqueOver(onPrimary.copy(alpha = 0.38f), disabledPrimaryOpaque)
        val disabledSecondaryOpaque = ensureOpaqueOver(Color(roles.outlineVariant).copy(alpha = 0.5f), baseSurface)
        val disabledOnSecondaryOpaque = ensureOpaqueOver(onSurface.copy(alpha = 0.38f), disabledSecondaryOpaque)

        return Colors(
            primary = primary,
            onPrimary = onPrimary,
            primaryVariant = Color(roles.primaryContainer),
            onPrimaryVariant = Color(roles.onPrimaryContainer),
            error = Color(roles.error),
            onError = Color(roles.onError),
            errorContainer = Color(roles.errorContainer),
            onErrorContainer = Color(roles.onErrorContainer),
            disabledPrimary = disabledPrimaryOpaque,
            disabledOnPrimary = disabledOnPrimaryOpaque,
            disabledPrimaryButton = disabledPrimaryOpaque,
            disabledOnPrimaryButton = ensureOpaqueOver(onPrimary.copy(alpha = 0.6f), disabledPrimaryOpaque),
            disabledPrimarySlider = disabledPrimaryOpaque,
            primaryContainer = Color(roles.primaryContainer),
            onPrimaryContainer = Color(roles.onPrimaryContainer),
            secondary = Color(roles.secondary),
            onSecondary = Color(roles.onSecondary),
            secondaryVariant = Color(roles.secondaryContainer),
            onSecondaryVariant = Color(roles.onSecondaryContainer),
            disabledSecondary = disabledSecondaryOpaque,
            disabledOnSecondary = disabledOnSecondaryOpaque,
            disabledSecondaryVariant = ensureOpaqueOver(Color(roles.surfaceContainerHigh), baseSurface),
            disabledOnSecondaryVariant = ensureOpaqueOver(onSurface.copy(alpha = 0.38f), baseSurface),
            secondaryContainer = Color(roles.secondaryContainer),
            onSecondaryContainer = Color(roles.onSecondaryContainer),
            secondaryContainerVariant = Color(roles.surfaceContainerHighest),
            onSecondaryContainerVariant = onSurfaceVariant,
            tertiaryContainer = Color(roles.tertiaryContainer),
            onTertiaryContainer = Color(roles.onTertiaryContainer),
            tertiaryContainerVariant = Color(roles.surfaceContainerHigh),
            background = Color(roles.background),
            onBackground = Color(roles.onBackground),
            onBackgroundVariant = onSurfaceVariant,
            surface = baseSurface,
            onSurface = onSurface,
            surfaceVariant = Color(roles.surfaceContainerHigh),
            onSurfaceSecondary = ensureOpaqueOver(onSurface.copy(alpha = 0.8f), baseSurface),
            onSurfaceVariantSummary = onSurfaceVariant,
            onSurfaceVariantActions = primary,
            disabledOnSurface = ensureOpaqueOver(onSurface.copy(alpha = 0.38f), baseSurface),
            surfaceContainer = baseSurface,
            onSurfaceContainer = onSurface,
            onSurfaceContainerVariant = onSurfaceVariant,
            surfaceContainerHigh = Color(roles.surfaceContainerHigh),
            onSurfaceContainerHigh = onSurface,
            surfaceContainerHighest = Color(roles.surfaceContainerHighest),
            onSurfaceContainerHighest = onSurface,
            outline = Color(roles.outline),
            dividerLine = Color(roles.outlineVariant),
            windowDimming = if (roles.isDark) Color.Black.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.3f),
            sliderKeyPoint = primary,
            sliderKeyPointForeground = onSurfaceVariant,
            sliderBackground = ensureOpaqueOver(primary.copy(alpha = 0.18f), baseSurface),
        )
    }

    /** 深色 + AMOLED：只把页面底色和卡片压黑，文字颜色不动，保证对比度。 */
    private fun Colors.amoled(): Colors = copy(
        background = Color.Black,
        surface = AmoledSurface,
        surfaceVariant = AmoledSurfaceVariant,
        surfaceContainer = AmoledSurface,
        surfaceContainerHigh = AmoledSurfaceVariant,
        surfaceContainerHighest = AmoledSurfaceHighest,
        dividerLine = AmoledDivider,
        outline = AmoledOutline,
    )

    // ---------------- alpha 合成（Miuix 的 Colors 要求不透明） ----------------

    private fun compositeOver(fg: Color, bg: Color): Color {
        val fa = fg.alpha
        val ba = bg.alpha
        val outA = fa + ba * (1f - fa)
        if (outA == 0f) return Color(0f, 0f, 0f, 0f)
        val r = (fg.red * fa + bg.red * ba * (1f - fa)) / outA
        val g = (fg.green * fa + bg.green * ba * (1f - fa)) / outA
        val b = (fg.blue * fa + bg.blue * ba * (1f - fa)) / outA
        return Color(r, g, b, outA)
    }

    private fun opaqueOver(fg: Color, bg: Color): Color {
        val c = compositeOver(fg, bg)
        return Color(c.red, c.green, c.blue, 1f)
    }

    private fun ensureOpaqueOver(fg: Color, bg: Color): Color =
        if (fg.alpha >= 1f) fg else opaqueOver(fg, bg)
}
