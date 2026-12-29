package com.skyfire.piano.ui.components

import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import com.skyfire.piano.i18n.I18n
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.ui.theme.LocalCouiAggressive
import com.skyfire.piano.ui.theme.LocalSkyUiEngine
import com.skyfire.piano.ui.kit.couiPageColors
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.theme.ThemeEngine
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.tapHaptic

/**
 * 页签大标题：贴在内容左上角，往上滑的时候字号收小、副标题淡出。
 *
 * 不是居中的 TopAppBar —— 顶栏挪到「上面的侧边」之后，标题跟内容一样靠左排，
 * 每页显示各自的名字（乐谱 / 收藏 / 编辑 / 设置）。
 */
@Composable
fun TabHeader(
    title: String,
    subtitle: String?,
    // 传 State 而不是 Float：滚动时只让 TabHeader 自己重组，不要把整页 tab 拖下水
    collapse: State<Float>,
    modifier: Modifier = Modifier,
    /** 紧凑版：标题 18sp、副标题 10.5sp、上下留白收到最小（编辑器里用，把高度让给网格） */
    compact: Boolean = false,
    /** 二级页：标题左边挂一个「‹」，跟着标题一起收小，但一直在 */
    onBack: (() -> Unit)? = null,
) {
    if (LocalCouiAggressive.current) {
        CouiTabHeader(title, subtitle, collapse, modifier, compact, onBack)
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.MATERIAL) {
        MaterialTabHeader(title, subtitle, collapse, modifier, compact, onBack)
        return
    }
    val colors = MiuixTheme.colorScheme
    val apple = LocalSkyUiEngine.current == ThemeEngine.APPLE
    val t = collapse.value.coerceIn(0f, 1f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            // 滚动之后补一层底色，列表从下面穿过去也不会和标题糊在一起
            // 一开始滚就要压成不透明：只留 3% 的过渡，别让卡片从标题底下透出来
            .background(colors.background.copy(alpha = (t / 0.03f).coerceIn(0f, 1f)))
            .padding(horizontal = if (compact) 12.dp else 16.dp)
            .padding(
                // 图纸引擎的标题整体收一档：大标题 30sp 会把 68dp 的占位顶穿，
                // 副标题就被下面的卡片压住了
                top = if (compact) 2.dp else if (apple) (8f - 4f * t).dp else (10f - 4f * t).dp,
                bottom = if (compact) 1.dp else (4f + 2f * t).dp,
            ),
    ) {
        androidx.compose.foundation.layout.Row(
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                Text(
                    text = "‹",
                    fontSize = if (compact) 20.sp else (30f - 8f * t).sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.primary,
                    modifier = Modifier
                        .tapHaptic(onClick = onBack)
                        .padding(end = if (compact) 6.dp else 8.dp),
                )
            }
            Text(
                text = I18n.tr(title),
                // 30sp → 19sp：滑动前四分之一就基本收小了
                fontSize = if (compact) 18.sp else if (apple) (34f - 17f * t).sp else (30f - 26f * t).coerceAtLeast(19f).sp,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
                maxLines = 1,
            )
        }
        if (!subtitle.isNullOrBlank() && t < 0.3f) {
            Text(
                text = I18n.tr(subtitle),
                fontSize = if (compact) 10.5.sp else if (apple) 13.sp else 12.sp,
                color = colors.onSurfaceVariantSummary,
                maxLines = 1,
                modifier = Modifier
                    .padding(top = if (compact) 0.dp else 2.dp)
                    .alpha((1f - t * 3.3f).coerceIn(0f, 1f)),
            )
        }
    }
}

/**
 * 激进 COUI 的页标题：HomeTitle 与 TopBar 交叉淡出，跟着列表滚动收小；
 * 字号和颜色都来自 COUI-Kit，不自己写 30sp→19sp。
 */
@Composable
private fun CouiTabHeader(
    title: String,
    subtitle: String?,
    collapse: State<Float>,
    modifier: Modifier,
    compact: Boolean,
    onBack: (() -> Unit)?,
) {
    val colors = couiPageColors()
    val t = collapse.value.coerceIn(0f, 1f)
    val titleHeight = if (compact) 24.dp else lerp(40.dp, 24.dp, t)
    Column(
        modifier = modifier
            .fillMaxWidth()
            // 滚动后补一层底色，列表从下面穿过去不会和标题糊在一起
            .background(colors.background.copy(alpha = (t / 0.03f).coerceIn(0f, 1f)))
            .padding(horizontal = 16.dp)
            .padding(
                top = if (compact) 4.dp else (10f - 4f * t).dp,
                bottom = if (compact) 2.dp else (6f + 2f * t).dp,
            ),
    ) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                CouiText(
                    text = "‹",
                    kind = CouiTextKind.TopBar,
                    color = colors.accent,
                    modifier = Modifier
                        .tapHaptic(onClick = onBack)
                        .padding(end = 8.dp),
                )
            }
            Box(
                modifier = Modifier.height(titleHeight),
                contentAlignment = Alignment.CenterStart,
            ) {
                CouiText(
                    text = I18n.tr(title),
                    kind = CouiTextKind.HomeTitle,
                    color = colors.title,
                    maxLines = 1,
                    modifier = Modifier.alpha((1f - t * 1.6f).coerceIn(0f, 1f)),
                )
                CouiText(
                    text = I18n.tr(title),
                    kind = CouiTextKind.TopBar,
                    color = colors.title,
                    maxLines = 1,
                    modifier = Modifier.alpha(((t - 0.3f) / 0.7f).coerceIn(0f, 1f)),
                )
            }
        }
        if (!subtitle.isNullOrBlank() && t < 0.3f) {
            CouiText(
                text = I18n.tr(subtitle),
                kind = CouiTextKind.ItemSummary,
                color = colors.summary,
                maxLines = 1,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .alpha((1f - t * 3.3f).coerceIn(0f, 1f)),
            )
        }
    }
}

@Composable
private fun MaterialTabHeader(
    title: String,
    subtitle: String?,
    collapse: State<Float>,
    modifier: Modifier,
    compact: Boolean,
    onBack: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val t = collapse.value.coerceIn(0f, 1f)
    val titleSize = if (compact) 20f else (30f - 24f * t).coerceAtLeast(20f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surface.copy(alpha = (t / 0.03f).coerceIn(0f, 1f)))
            .padding(horizontal = if (compact) 12.dp else 16.dp)
            .padding(
                top = if (compact) 4.dp else (10f - 4f * t).dp,
                bottom = if (compact) 2.dp else (6f + 2f * t).dp,
            ),
    ) {
        androidx.compose.foundation.layout.Row(
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                M3Text(
                    text = "‹",
                    fontSize = if (compact) 22.sp else (32f - 8f * t).sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.primary,
                    modifier = Modifier
                        .tapHaptic(onClick = onBack)
                        .padding(end = if (compact) 6.dp else 8.dp),
                )
            }
            M3Text(
                text = I18n.tr(title),
                fontSize = titleSize.sp,
                lineHeight = (titleSize * 1.12f).sp,
                fontWeight = FontWeight.Black,
                color = colors.onSurface,
                maxLines = 1,
            )
        }
        if (!subtitle.isNullOrBlank() && t < 0.3f) {
            M3Text(
                text = I18n.tr(subtitle),
                modifier = Modifier
                    .padding(top = if (compact) 0.dp else 2.dp)
                    .alpha((1f - t * 3.3f).coerceIn(0f, 1f)),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** 列表滚了多少（像素）→ 0..1 的收缩进度。列表第一项是等高的占位，滚满它就算收完了 */
@Composable
fun rememberCollapse(listState: LazyListState, headerHeight: Dp = HEADER_HEIGHT): State<Float> {
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { headerHeight.toPx() }
    return remember(listState, px) {
        derivedStateOf {
            if (px <= 0f) {
                1f
            } else {
                val scrolled = listState.firstVisibleItemIndex * px + listState.firstVisibleItemScrollOffset
                (scrolled / px).coerceIn(0f, 1f)
            }
        }
    }
}

@Composable
fun rememberCollapse(scrollState: ScrollState, headerHeight: Dp = HEADER_HEIGHT): State<Float> {
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { headerHeight.toPx() }
    return remember(scrollState, px) {
        derivedStateOf {
            if (px <= 0f) 1f else (scrollState.value / px).coerceIn(0f, 1f)
        }
    }
}

/** 大标题占的高度：列表顶上塞一个这么高的空位，滚过去之后就只剩小标题 */
val HEADER_HEIGHT: Dp = 72.dp

/** 列表顶部的占位 */
@Composable
fun HeaderSpacer(height: Dp = HEADER_HEIGHT) {
    // iOS 的大标题那一块比 68dp 高，多留一截，不然第一个卡片会压住副标题
    val apple = LocalSkyUiEngine.current == ThemeEngine.APPLE
    androidx.compose.foundation.layout.Spacer(Modifier.height(if (apple) height + 26.dp else height))
}
