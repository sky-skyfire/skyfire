package com.skyfire.piano.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 当前配色（由 SkyTheme 里的 MiuixTheme 提供）。
 *
 * 页面只读 `SkyColors.current.primary` 之类的角色色，不直接 import miuix，
 * 换引擎/裁剪引擎时只改 ui-kit 里的提供方。
 */
object SkyColors {
    val current @Composable @ReadOnlyComposable get() = MiuixTheme.colorScheme
}
