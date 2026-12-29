package com.skyfire.piano.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Apple（iOS）引擎的语义色。
 *
 * 数值按 Apple Human Interface Guidelines 的系统色来：分组列表用
 * systemGroupedBackground 打底、cell 是白的 secondarySystemGroupedBackground，
 * 强调色是 systemBlue，开关是 systemGreen，危险操作是 systemRed。
 *
 * 深色不是反色，是 iOS 自己的 dark 那一套（页面纯黑、cell #1C1C1E）。
 */
data class AppleThemeTokens(
    /** 页面底：systemGroupedBackground */
    val paper: Color,
    /** cell / 卡片：secondarySystemGroupedBackground */
    val sheet: Color,
    /** 主文字：label */
    val ink: Color,
    /** 次要文字：secondaryLabel */
    val inkSoft: Color,
    /** 三级文字 / 占位：tertiaryLabel */
    val inkFaint: Color,
    /** 分隔线：separator */
    val line: Color,
    /** 浅分隔线：opaqueSeparator */
    val lineSoft: Color,
    /** 填充块：tertiarySystemFill（输入框、分段控件轨道、次按钮） */
    val fill: Color,
    /** 更实的填充：systemFill（开关关闭态、进度槽） */
    val grid: Color,
    /** 压在强调色上的文字 */
    val onInk: Color,
    /** 危险 / 红笔：systemRed */
    val pencil: Color,
    /** 强调色：systemBlue */
    val tint: Color,
    /** 成功 / 开关打开：systemGreen */
    val green: Color,
) {
    companion object {
        val Light = AppleThemeTokens(
            paper = Color(0xFFF2F2F7),
            sheet = Color(0xFFFFFFFF),
            ink = Color(0xFF000000),
            inkSoft = Color(0xFF8A8A8E),
            inkFaint = Color(0xFFC4C4C8),
            line = Color(0xFFC6C6C8),
            lineSoft = Color(0xFFE5E5EA),
            fill = Color(0xFFE9E9EE),
            grid = Color(0xFFDCDCE1),
            onInk = Color(0xFFFFFFFF),
            pencil = Color(0xFFFF3B30),
            tint = Color(0xFF007AFF),
            green = Color(0xFF34C759),
        )

        val Dark = AppleThemeTokens(
            paper = Color(0xFF000000),
            sheet = Color(0xFF1C1C1E),
            ink = Color(0xFFFFFFFF),
            inkSoft = Color(0xFF8E8E93),
            inkFaint = Color(0xFF48484A),
            line = Color(0xFF38383A),
            lineSoft = Color(0xFF2C2C2E),
            fill = Color(0xFF2C2C2E),
            grid = Color(0xFF3A3A3C),
            onInk = Color(0xFFFFFFFF),
            pencil = Color(0xFFFF453A),
            tint = Color(0xFF0A84FF),
            green = Color(0xFF30D158),
        )

        fun of(dark: Boolean, amoled: Boolean): AppleThemeTokens = when {
            !dark -> Light
            amoled -> Dark
            else -> Dark
        }
    }
}

/** Apple 引擎的语义色局部值，只有 ui.kit 里的 Apple 组件读它。 */
val LocalAppleTokens = staticCompositionLocalOf { AppleThemeTokens.Light }

/**
 * Apple 引擎的尺寸。前三个跟 HIG 的硬指标对齐：
 * 44 是最小触控边长，17 是 iOS 正文pt，16 是分组列表的页边距。
 */
object AppleMetrics {
    /** 页面左右边距（inset grouped list 的边距） */
    const val MARGIN = 16
    /** 卡片圆角（iOS inset grouped 是 10pt） */
    const val R1 = 10
    /** 控件圆角（输入框 / 分段 / 按钮） */
    const val R2 = 10
    /** 行内边距 */
    const val S1 = 16
    /** 行上下留白 */
    const val S2 = 11
    /** 元素间距 */
    const val S3 = 8
    /** 标题与副标题 */
    const val S4 = 2
    /** 行最小高度：HIG 的 44×44 触控下限 */
    const val H1 = 44
    /** 控件高度（分段控件 32，输入框 36，按钮 50） */
    const val H3 = 36
    /** 分隔线粗细（0.5pt 发丝线） */
    const val B = 1
    /** 大标题字号（iOS large title 34pt） */
    const val TITLE = 34
    /** 正文字号（iOS body 17pt） */
    const val BODY = 17
    /** 次要字号（footnote 13pt） */
    const val FOOTNOTE = 13
}
