package com.skyfire.piano.ui.kit

import com.skyfire.piano.ui.theme.LocalSkyUiEngine
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.skyfire.piano.ui.theme.AppleMetrics
import com.skyfire.piano.ui.theme.AppleThemeTokens
import com.skyfire.piano.ui.theme.LocalAppleTokens
import com.skyfire.piano.i18n.I18n
import com.skyfire.piano.ui.theme.ThemeEngine

/**
 * Apple（iOS）引擎的组件。
 *
 * 照 HIG 来：inset grouped 列表（页面 #F2F2F7、cell 白、圆角 10、分隔线从文字处开始缩进）、
 * 44pt 触控下限、systemBlue 做强调、开关用 systemGreen、
 * 分段控件是灰轨道 + 白色药丸、输入框是圆角填充块。
 * 一屏只留一个 prominent 按钮（AppleButtonPrimary）。
 */

// ---------------- 基础 ----------------

/** 让 M3Text 按字号自然算行高，避免套用 bodyLarge 的 24sp 把副标题顶乱。 */
@Composable
private fun appleTextStyle() = MaterialTheme.typography.bodyMedium.copy(
    lineHeight = TextUnit.Unspecified,
    color = Color.Unspecified,
)

/** 卡片 / 控件底板。cornerMarks、dashed 是为了和旧调用点兼容，Apple 这边不用。 */
fun Modifier.appleSurface(
    tokens: AppleThemeTokens,
    radius: Dp = AppleMetrics.R1.dp,
    cornerMarks: Boolean = false,
    dashed: Boolean = false,
    color: Color = Color.Unspecified,
): Modifier = this

/** 页面底纹：iOS 分组页是纯色，不加网格。 */
fun Modifier.appleGrid(
    tokens: AppleThemeTokens,
    step: Dp = 14.dp,
    dot: Dp = 0.7.dp,
): Modifier = this

/** 旧调用点用的填充；Apple 引擎里空状态不铺剖面线，直接忽略。 */
fun Modifier.appleHatch(
    tokens: AppleThemeTokens,
    spacing: Dp = 6.dp,
    strokeWidth: Dp = 1.dp,
    color: Color = tokens.lineSoft,
): Modifier = this

// ---------------- 文字 ----------------

@Composable
fun AppleText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color? = null,
    fontSize: Int = AppleMetrics.BODY,
    fontFamily: FontFamily? = null,
    fontWeight: FontWeight? = null,
    letterSpacing: Float = 0f,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) {
    val t = LocalAppleTokens.current
    M3Text(
        text = I18n.tr(text),
        modifier = modifier,
        color = color ?: t.ink,
        style = appleTextStyle(),
        fontSize = fontSize.sp,
        fontFamily = fontFamily,
        fontWeight = fontWeight,
        letterSpacing = letterSpacing.sp,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = overflow,
    )
}

/** 分组列表的组标题：13pt、次要色，和 cell 左边对齐。 */
@Composable
fun AppleSectionHeader(text: String, modifier: Modifier = Modifier) {
    val t = LocalAppleTokens.current
    M3Text(
        text = I18n.tr(text),
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 2.dp, top = 22.dp, bottom = 7.dp),
        color = t.inkSoft,
        style = appleTextStyle(),
        fontSize = AppleMetrics.FOOTNOTE.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

// ---------------- 容器 ----------------

/** inset grouped 卡片：白底、10pt 圆角、没有描边——靠页面底色分层。 */
@Composable
fun AppleCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalAppleTokens.current
    val click = if (onClick != null) Modifier.tapHaptic { onClick() } else Modifier
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppleMetrics.R1.dp))
            .background(t.sheet)
            .then(click),
        content = content,
    )
}

/** 分隔线：0.5pt，默认从 cell 文字处（left 16）开始，不是整条通到底。 */
@Composable
fun AppleDivider(modifier: Modifier = Modifier, insetStart: Dp = AppleMetrics.S1.dp) {
    val t = LocalAppleTokens.current
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = insetStart)
            .height(0.5.dp)
            .background(t.line),
    )
}

/** 一行：标题 17pt + 说明 13pt + 右侧内容，行高不小于 44。 */
@Composable
fun AppleRow(
    title: String,
    subtitle: String? = null,
    value: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val t = LocalAppleTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.tapHaptic { onClick() } else Modifier)
            .heightIn(min = AppleMetrics.H1.dp)
            .padding(horizontal = AppleMetrics.S1.dp, vertical = AppleMetrics.S2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            AppleText(title, fontSize = AppleMetrics.BODY)
            if (subtitle != null) {
                Spacer(Modifier.height(AppleMetrics.S4.dp))
                AppleText(
                    subtitle,
                    color = t.inkSoft,
                    fontSize = AppleMetrics.FOOTNOTE,
                    maxLines = 2,
                )
            }
        }
        if (value != null) {
            Spacer(Modifier.width(10.dp))
            AppleText(value, color = t.inkSoft, fontSize = AppleMetrics.BODY, maxLines = 1)
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        }
    }
}

// ---------------- 控件 ----------------

/**
 * 开关：51×31 的药丸，打开是 systemGreen，关掉是 systemFill；
 * 白色圆钮带一点投影，按 HIG 用整块轨道表示状态，不靠文字。
 */
@Composable
fun AppleSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val t = LocalAppleTokens.current
    val trackW = 51.dp
    val trackH = 31.dp
    val knob = 27.dp
    val offset by animateDpAsState(if (checked) trackW - knob - 2.dp else 2.dp)
    Box(
        modifier = modifier
            .size(width = trackW, height = trackH)
            .clip(RoundedCornerShape(trackH / 2))
            .background(
                when {
                    !enabled -> t.fill
                    checked -> t.green
                    else -> t.grid
                },
            )
            .then(
                if (onCheckedChange != null && enabled) {
                    Modifier.tapHaptic { onCheckedChange(!checked) }
                } else {
                    Modifier
                },
            ),
    ) {
        Box(
            Modifier
                .padding(start = offset, top = 2.dp)
                .size(knob)
                .shadow(2.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Box(Modifier.size(2.dp))
            }
        }
    }
}

/** 滑杆：4pt 灰轨 + 蓝色已选段 + 白色圆钮。 */
@Composable
fun AppleSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    height: Dp = 32.dp,
) {
    val t = LocalAppleTokens.current
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it != 0f } ?: 1f
    val frac = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(enabled, valueRange, steps) {
                if (!enabled) return@pointerInput
                val w = size.width.toFloat().coerceAtLeast(1f)
                fun at(x: Float) {
                    val f = (x / w).coerceIn(0f, 1f)
                    onValueChange(valueRange.start + f * span)
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    at(down.position.x)
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        at(change.position.x)
                        change.consume()
                    }
                    onValueChangeFinished?.invoke()
                }
            }
            .drawBehind {
                val cy = size.height / 2f
                val h = 4.dp.toPx()
                val knobR = 13.dp.toPx()
                val usable = (size.width - knobR * 2f).coerceAtLeast(1f)
                val cx = knobR + usable * frac
                // 轨道
                drawRoundRect(
                    color = if (enabled) t.grid else t.fill,
                    topLeft = Offset(knobR, cy - h / 2f),
                    size = Size(usable, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f),
                )
                // 已选段
                if (enabled) {
                    drawRoundRect(
                        color = t.tint,
                        topLeft = Offset(knobR, cy - h / 2f),
                        size = Size(usable * frac, h),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f),
                    )
                }
                // 圆钮
                drawCircle(Color.White, knobR, Offset(cx, cy))
                drawCircle(
                    Color.Black.copy(alpha = 0.14f),
                    knobR,
                    Offset(cx, cy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
                )
            },
    )
}

/** 输入框：圆角填充块，17pt，占位文字用次要色。 */
@Composable
fun AppleTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    useLabelAsPlaceholder: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    textStyle: TextStyle? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val t = LocalAppleTokens.current
    Column(modifier) {
        if (label.isNotEmpty() && !useLabelAsPlaceholder) {
            AppleText(
                label,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                color = t.inkSoft,
                fontSize = AppleMetrics.FOOTNOTE,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = AppleMetrics.H3.dp)
                .clip(RoundedCornerShape(AppleMetrics.R2.dp))
                .background(if (enabled) t.fill else t.lineSoft)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val style = textStyle ?: TextStyle(
                color = t.ink,
                fontSize = AppleMetrics.BODY.sp,
            )
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                singleLine = singleLine,
                textStyle = style,
                cursorBrush = androidx.compose.ui.graphics.SolidColor(t.tint),
                keyboardOptions = keyboardOptions,
            )
            if (value.isEmpty() && label.isNotEmpty()) {
                M3Text(
                    text = I18n.tr(label),
                    color = t.inkSoft,
                    style = appleTextStyle(),
                    fontSize = AppleMetrics.BODY.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 分段控件：灰轨道 + 白色药丸，32pt 高。 */
@Composable
fun AppleSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalAppleTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(t.fill)
            .padding(2.dp),
    ) {
        options.forEachIndexed { i, label ->
            val selected = i == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(7.dp))
                    .then(if (selected) Modifier.shadow(1.dp, RoundedCornerShape(7.dp)) else Modifier)
                    .background(if (selected) t.sheet else Color.Transparent)
                    .tapHaptic { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                M3Text(
                    text = I18n.tr(label),
                    color = if (selected) t.ink else t.inkSoft,
                    style = appleTextStyle(),
                    fontSize = AppleMetrics.FOOTNOTE.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 状态小标签：状态色 15% 底 + 状态色字。 */
@Composable
fun AppleTag(
    text: String,
    modifier: Modifier = Modifier,
    ok: Boolean = true,
    solid: Boolean = false,
) {
    val t = LocalAppleTokens.current
    val tintColor = if (ok) t.green else t.pencil
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (solid) tintColor else tintColor.copy(alpha = 0.15f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        M3Text(
            text = I18n.tr(text),
            color = if (solid) t.onInk else tintColor,
            style = appleTextStyle(),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** 主按钮：systemBlue 实心，一屏最多一个。 */
@Composable
fun AppleButtonPrimary(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val t = LocalAppleTokens.current
    Box(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) t.tint else t.fill)
            .tapHaptic(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        M3Text(
            text = I18n.tr(text),
            modifier = Modifier.padding(horizontal = 16.dp),
            color = if (enabled) t.onInk else t.inkSoft,
            style = appleTextStyle(),
            fontSize = AppleMetrics.BODY.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** 次按钮：填充块 + 蓝色字。 */
@Composable
fun AppleButtonSecondary(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val t = LocalAppleTokens.current
    Box(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(t.fill)
            .tapHaptic(enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        M3Text(
            text = I18n.tr(text),
            color = if (enabled) t.tint else t.inkFaint,
            style = appleTextStyle(),
            fontSize = AppleMetrics.BODY.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** 分类小标签（胶囊）：选中是蓝底白字，未选是灰填充。 */
@Composable
fun AppleChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    subtle: Boolean = false,
) {
    val t = LocalAppleTokens.current
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(
                when {
                    selected -> t.tint
                    subtle -> t.paper
                    else -> t.fill
                },
            )
            .tapHaptic { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        M3Text(
            text = I18n.tr(text),
            color = when {
                selected -> t.onInk
                subtle -> t.tint
                else -> t.ink
            },
            style = appleTextStyle(),
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 空状态：居中两行字，不画框——iOS 的空页就是留白。 */
@Composable
fun AppleEmpty(
    text: String,
    hint: String? = null,
    modifier: Modifier = Modifier,
) {
    val t = LocalAppleTokens.current
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppleText(
            text,
            modifier = Modifier.fillMaxWidth(),
            color = t.inkSoft,
            fontSize = 15,
            textAlign = TextAlign.Center,
        )
        if (hint != null) {
            Spacer(Modifier.height(6.dp))
            AppleText(
                hint,
                modifier = Modifier.fillMaxWidth(),
                color = t.inkFaint,
                fontSize = AppleMetrics.FOOTNOTE,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 读取进度：卡片 + 4pt 进度条 + 计数。 */
@Composable
fun AppleProgress(
    text: String,
    progress: Float?,
    countText: String?,
    path: String? = null,
    modifier: Modifier = Modifier,
) {
    val t = LocalAppleTokens.current
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppleMetrics.R1.dp))
            .background(t.sheet),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = AppleMetrics.S1.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppleText(text, modifier = Modifier.weight(1f), fontSize = 15)
            if (progress != null) {
                AppleText("${(progress * 100).toInt()}%", color = t.inkSoft, fontSize = AppleMetrics.FOOTNOTE)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = AppleMetrics.S1.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .drawWithCache {
                    val f = (progress ?: 0f).coerceIn(0f, 1f)
                    onDrawBehind {
                        drawRect(t.grid)
                        drawRect(t.tint, size = Size(size.width * f, size.height))
                    }
                },
        )
        if (countText != null || path != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppleMetrics.S1.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (countText != null) {
                    AppleText(countText, color = t.inkSoft, fontSize = AppleMetrics.FOOTNOTE)
                }
                Spacer(Modifier.weight(1f))
                if (path != null) {
                    AppleText(path, color = t.inkFaint, fontSize = 11, maxLines = 1)
                }
            }
        }
    }
}

// ---------------- 弹窗 ----------------

/** iOS 弹窗：14pt 圆角、白底、标题居中、13pt 说明。 */
@Composable
fun AppleDialog(
    show: Boolean,
    modifier: Modifier = Modifier,
    title: String? = null,
    summary: String? = null,
    onDismissRequest: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (!show) return
    val t = LocalAppleTokens.current
    Dialog(
        onDismissRequest = { onDismissRequest?.invoke() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.30f))
                .clickable(
                    interactionSource = androidx.compose.runtime.remember {
                        androidx.compose.foundation.interaction.MutableInteractionSource()
                    },
                    indication = null,
                ) { onDismissRequest?.invoke() },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = modifier
                    .padding(24.dp)
                    .widthIn(min = 270.dp, max = 420.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(t.sheet)
                    .padding(horizontal = 18.dp, vertical = 18.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!title.isNullOrBlank()) {
                    AppleText(
                        title,
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = AppleMetrics.BODY,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                }
                if (!summary.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    AppleText(
                        summary,
                        modifier = Modifier.fillMaxWidth(),
                        color = t.inkSoft,
                        fontSize = AppleMetrics.FOOTNOTE,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(14.dp))
                content()
            }
        }
    }
}

/** 页面底色：Apple 引擎用 systemGroupedBackground，其它引擎保持原值。 */
@Composable
fun applePage(fallback: Color): Color =
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) LocalAppleTokens.current.paper else fallback
