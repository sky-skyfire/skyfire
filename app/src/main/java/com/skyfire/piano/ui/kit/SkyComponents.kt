package com.skyfire.piano.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults as M3CardDefaults
import androidx.compose.material3.HorizontalDivider as M3HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold as M3Scaffold
import androidx.compose.material3.Slider as M3Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch as M3Switch
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.skyfire.piano.ui.theme.LocalAppleTokens
import com.skyfire.piano.i18n.I18n
import com.itos.coui.shape.CouiShape
import com.itos.coui.sheet.BottomSheet as CouiSheet
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.slider.Slider as CouiSlider
import com.itos.coui.switch.Switch as CouiSwitch
import com.itos.coui.theme.CouiTheme
import com.skyfire.piano.ui.theme.ThemeEngine
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider as MiuixHorizontalDivider
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog as MiuixWindowDialog

/**
 * 界面引擎。
 *
 * 这里包一层和 Miuix 同名同参的基础组件：界面代码只改 import，不用改调用点；
 * Miuix 引擎走原组件，Material 引擎走 Material 3。颜色仍然来自同一套主题，
 * 所以两种引擎混排也不会出现「Miuix 蓝按钮 + Material 紫滑杆」。
 */
val LocalSkyUiEngine = staticCompositionLocalOf { ThemeEngine.MIUIX }

/** 激进 COUI：只在 COUI 引擎下由 SkyTheme 置为 true。 */
val LocalCouiAggressive = staticCompositionLocalOf { false }

@Composable
private fun isMaterial(): Boolean = LocalSkyUiEngine.current == ThemeEngine.MATERIAL

@Composable
private fun isApple(): Boolean = LocalSkyUiEngine.current == ThemeEngine.APPLE

@Composable
private fun isCoui(): Boolean = LocalSkyUiEngine.current == ThemeEngine.COUI

// ---------------- Text ----------------

@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
) {
    val shown = I18n.tr(text)
    if (isApple()) {
        val ink = LocalAppleTokens.current
        M3Text(
            text = shown,
            modifier = modifier,
            color = if (color == Color.Unspecified) ink.ink else color,
            style = MaterialTheme.typography.bodyMedium.copy(
                lineHeight = TextUnit.Unspecified,
                color = Color.Unspecified,
            ),
            fontSize = fontSize,
            fontStyle = fontStyle,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            letterSpacing = letterSpacing,
            textDecoration = textDecoration,
            textAlign = textAlign,
            lineHeight = lineHeight,
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
            minLines = minLines,
        )
        return
    }
    if (isMaterial() || isCoui()) {
        M3Text(
            text = shown,
            modifier = modifier,
            color = color,
            fontSize = fontSize,
            fontStyle = fontStyle,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            letterSpacing = letterSpacing,
            textDecoration = textDecoration,
            textAlign = textAlign,
            lineHeight = lineHeight,
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
            minLines = minLines,
            style = MaterialTheme.typography.bodyMedium.copy(
                lineHeight = TextUnit.Unspecified,
                color = Color.Unspecified,
            ),
        )
    } else {
        MiuixText(
            text = shown,
            modifier = modifier,
            color = color,
            fontSize = fontSize,
            fontStyle = fontStyle,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            letterSpacing = letterSpacing,
            textDecoration = textDecoration,
            textAlign = textAlign,
            lineHeight = lineHeight,
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
            minLines = minLines,
        )
    }
}

// ---------------- Card ----------------

data class SkyCardColors(val color: Color, val contentColor: Color)

object SkyCardDefaults {
    val CornerRadius: Dp = 16.dp
    val InsideMargin: PaddingValues = PaddingValues(0.dp)

    @Composable
    fun defaultColors(
        color: Color = MiuixTheme.colorScheme.surfaceContainer,
        contentColor: Color = MiuixTheme.colorScheme.onSurfaceContainer,
    ): SkyCardColors = SkyCardColors(color, contentColor)
}

@Composable
fun Card(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = SkyCardDefaults.CornerRadius,
    insideMargin: PaddingValues = SkyCardDefaults.InsideMargin,
    colors: SkyCardColors = SkyCardDefaults.defaultColors(),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (isApple()) {
        AppleCard(modifier = modifier, onClick = onClick) {
            Column(Modifier.padding(insideMargin), content = content)
        }
        return
    }
    if (isCoui()) {
        val clickModifier = if (onClick != null) Modifier.tapHaptic { onClick() } else Modifier
        Surface(
            modifier = modifier.then(clickModifier),
            shape = CouiShape(cornerRadius, 3f),
            color = colors.color,
            contentColor = colors.contentColor,
        ) {
            Column(Modifier.padding(insideMargin), content = content)
        }
        return
    }
    if (isMaterial()) {
        val clickModifier = if (onClick != null) Modifier.tapHaptic { onClick() } else Modifier
        Surface(
            modifier = modifier.then(clickModifier),
            shape = RoundedCornerShape(cornerRadius),
            color = colors.color,
            contentColor = colors.contentColor,
        ) {
            Column(Modifier.padding(insideMargin), content = content)
        }
    } else {
        MiuixCard(
            modifier = modifier,
            cornerRadius = cornerRadius,
            insideMargin = insideMargin,
            colors = MiuixCardDefaults.defaultColors(
                color = colors.color,
                contentColor = colors.contentColor,
            ),
            onClick = onClick,
            content = content,
        )
    }
}

// 调用点写的是 CardDefaults.defaultColors(...)，保留这个别名，省得改 20 处
val CardDefaults = SkyCardDefaults

// ---------------- Switch ----------------

@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val change: ((Boolean) -> Unit)? = onCheckedChange?.let { cb ->
        { v ->
            SkyHaptics.tick()
            cb(v)
        }
    }
    if (isApple()) {
        AppleSwitch(checked = checked, onCheckedChange = change, modifier = modifier, enabled = enabled)
        return
    }
    if (isCoui()) {
        CouiSwitch(
            checked = checked,
            onCheckedChange = change,
            modifier = modifier,
            enabled = enabled,
        )
        return
    }
    if (isMaterial()) {
        M3Switch(
            checked = checked,
            onCheckedChange = change,
            modifier = modifier,
            enabled = enabled,
        )
    } else {
        MiuixSwitch(
            checked = checked,
            onCheckedChange = change,
            modifier = modifier,
            enabled = enabled,
        )
    }
}

// ---------------- Slider ----------------

@Composable
fun Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    height: Dp = 26.dp,
) {
    if (isApple()) {
        AppleSlider(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            height = height,
        )
        return
    }
    if (isCoui()) {
        // COUI-Kit 的 Slider 有两处不合用：
        // 1. 只带 defaultMinSize(144dp)，不撑满就停在一条小短轨里，0–80ms 很难拖；
        // 2. 手势要等 touchSlop 才 consume，横滑会先被外面的页面 Pager 抢走而 cancel。
        // 这里让它只负责画，拖动由一层透明手势层接管：按下即取位置，全程 consume。
        var trackWidth by remember { mutableIntStateOf(0) }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .onSizeChanged { trackWidth = it.width },
        ) {
            CouiSlider(
                modifier = Modifier.fillMaxWidth(),
                value = value,
                onValueChange = {},
                valueRange = valueRange,
                steps = steps,
                enabled = enabled,
                onValueChangeFinished = {},
            )
            if (enabled) {
                Box(
                    Modifier
                        .matchParentSize()
                        .progressSemantics(value.coerceIn(valueRange), valueRange, steps)
                        .semantics {
                            if (!enabled) disabled()
                            setProgress { target ->
                                if (!target.isFinite()) false
                                else {
                                    onValueChange(target.coerceIn(valueRange))
                                    true
                                }
                            }
                        }
                        .pointerInput(valueRange, steps, trackWidth) {
                            val pad = 14.dp.toPx()
                            fun setFrom(x: Float) {
                                val usable = (trackWidth - pad * 2f).coerceAtLeast(1f)
                                val t = ((x - pad) / usable).coerceIn(0f, 1f)
                                var v = valueRange.start +
                                    t * (valueRange.endInclusive - valueRange.start)
                                if (steps > 0) {
                                    val step = (valueRange.endInclusive - valueRange.start) /
                                        (steps + 1)
                                    v = valueRange.start +
                                        kotlin.math.round((v - valueRange.start) / step) * step
                                }
                                onValueChange(v.coerceIn(valueRange))
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                setFrom(down.position.x)
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes
                                        .firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    setFrom(change.position.x)
                                    change.consume()
                                }
                                onValueChangeFinished?.invoke()
                            }
                        },
                )
            }
        }
        return
    }
    if (isMaterial()) {
        M3Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
        )
    } else {
        MiuixSlider(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.fillMaxWidth(),
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            height = height,
        )
    }
}

// ---------------- TextField ----------------

@Composable
fun TextField(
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
    val labelText = I18n.tr(label)
    if (isApple()) {
        AppleTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            label = labelText,
            useLabelAsPlaceholder = useLabelAsPlaceholder,
            enabled = enabled,
            singleLine = singleLine,
            textStyle = textStyle,
            keyboardOptions = keyboardOptions,
        )
        return
    }
    if (isCoui()) {
        // COUI 没有独立文本框：这里用 M3 的填充式输入框，圆角、底色和提示语
        // 按 ColorOS 的搜索条观感来配，不用描边。
        androidx.compose.material3.TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            singleLine = singleLine,
            placeholder = if (label.isNotEmpty()) {
                {
                    M3Text(
                        text = labelText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                null
            },
            textStyle = textStyle ?: MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = Color.Unspecified,
            ),
            keyboardOptions = keyboardOptions,
            shape = RoundedCornerShape(18.dp),
            colors = androidx.compose.material3.TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
        )
        return
    }
    if (isMaterial()) {
        val fieldStyle = textStyle ?: MaterialTheme.typography.bodyMedium.copy(
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = Color.Unspecified,
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            singleLine = singleLine,
            label = if (label.isNotEmpty() && !useLabelAsPlaceholder) {
                { M3Text(labelText, style = MaterialTheme.typography.bodySmall) }
            } else {
                null
            },
            placeholder = if (label.isNotEmpty() && useLabelAsPlaceholder) {
                { M3Text(labelText, style = MaterialTheme.typography.bodyMedium) }
            } else {
                null
            },
            textStyle = fieldStyle,
            keyboardOptions = keyboardOptions,
            shape = RoundedCornerShape(12.dp),
        )
    } else {
        if (textStyle != null) {
            MiuixTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = modifier,
                label = labelText,
                useLabelAsPlaceholder = useLabelAsPlaceholder,
                enabled = enabled,
                singleLine = singleLine,
                textStyle = textStyle,
                keyboardOptions = keyboardOptions,
            )
        } else {
            MiuixTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = modifier,
                label = labelText,
                useLabelAsPlaceholder = useLabelAsPlaceholder,
                enabled = enabled,
                singleLine = singleLine,
                keyboardOptions = keyboardOptions,
            )
        }
    }
}

// ---------------- Scaffold ----------------

@Composable
fun Scaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    containerColor: Color = Color.Unspecified,
    content: @Composable (PaddingValues) -> Unit,
) {
    if (isApple()) {
        val ink = LocalAppleTokens.current
        Box(modifier.fillMaxSize().background(ink.paper).appleGrid(ink)) {
            M3Scaffold(
                modifier = Modifier.fillMaxSize(),
                topBar = topBar,
                containerColor = Color.Transparent,
                content = content,
            )
        }
        return
    }
    if (isMaterial() || isCoui()) {
        M3Scaffold(
            modifier = modifier,
            topBar = topBar,
            containerColor = if (containerColor == Color.Unspecified) {
                MaterialTheme.colorScheme.background
            } else {
                containerColor
            },
            content = content,
        )
    } else {
        MiuixScaffold(
            modifier = modifier,
            topBar = topBar,
            containerColor = if (containerColor == Color.Unspecified) {
                MiuixTheme.colorScheme.surface
            } else {
                containerColor
            },
            content = content,
        )
    }
}

// ---------------- Divider ----------------

@Composable
fun HorizontalDivider(
    modifier: Modifier = Modifier,
    thickness: Dp = 0.6.dp,
    color: Color = MiuixTheme.colorScheme.dividerLine,
) {
    if (isApple()) {
        AppleDivider(modifier = modifier, insetStart = 0.dp)
        return
    }
    if (isMaterial() || isCoui()) {
        M3HorizontalDivider(
            modifier = modifier,
            thickness = thickness,
            color = color,
        )
    } else {
        MiuixHorizontalDivider(
            modifier = modifier,
            thickness = thickness,
            color = color,
        )
    }
}

// ---------------- Dialog ----------------

@Composable
fun WindowDialog(
    show: Boolean,
    modifier: Modifier = Modifier,
    title: String? = null,
    summary: String? = null,
    onDismissRequest: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val titleText = title?.let { I18n.tr(it) }
    val summaryText = summary?.let { I18n.tr(it) }
    if (isApple()) {
        AppleDialog(
            show = show,
            modifier = modifier,
            title = titleText,
            summary = summaryText,
            onDismissRequest = onDismissRequest,
            content = content,
        )
        return
    }
    if (isCoui()) {
        // COUI 的弹窗是底部面板：库里的 Dialog 要求 1–4 行动作，而现有调用点把
        // 按钮写在 content 里；BottomSheet 允许任意正文，正好承接这些旧接口。
        val visible = remember { mutableStateOf(show) }
        SideEffect { visible.value = show }
        CouiSheet(
            modifier = modifier,
            visible = visible,
            onDismissRequest = { onDismissRequest?.invoke() },
            titleContent = if (!title.isNullOrBlank()) {
                {
                    CouiText(text = titleText.orEmpty(), kind = CouiTextKind.SheetTitle)
                }
            } else {
                null
            },
            draggable = onDismissRequest != null,
            dismissOnClickOutside = onDismissRequest != null,
            showDragHandle = false,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                if (!summaryText.isNullOrBlank()) {
                    CouiText(
                        text = summaryText,
                        kind = CouiTextKind.ItemSummary,
                        color = CouiTheme.colorScheme.onSurfaceVariant,
                    )
                    androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(10.dp))
                }
                content()
            }
            // 面板内容贴底时给按钮留出呼吸位；导航栏安全区由 BottomSheet 自己处理。
            androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(12.dp))
        }
        return
    }
    if (isMaterial()) {
        if (!show) return
        Dialog(
            onDismissRequest = { onDismissRequest?.invoke() },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Surface(
                    modifier = Modifier
                        .padding(24.dp)
                        .widthIn(max = 420.dp),
                    shape = if (isCoui()) CouiShape(26.dp, 3f) else RoundedCornerShape(26.dp),
                    color = if (isCoui()) CouiTheme.colorScheme.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (isCoui()) CouiTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface,
                    tonalElevation = 6.dp,
                ) {
                    Column(
                        Modifier
                            .padding(horizontal = 22.dp, vertical = 20.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        if (!titleText.isNullOrBlank()) {
                            M3Text(
                                text = titleText,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (!summaryText.isNullOrBlank()) {
                            M3Text(
                                text = summaryText,
                                modifier = Modifier.padding(top = 6.dp),
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box(Modifier.padding(top = 14.dp)) { content() }
                    }
                }
            }
        }
    } else {
        MiuixWindowDialog(
            show = show,
            modifier = modifier,
            title = titleText,
            summary = summaryText,
            onDismissRequest = onDismissRequest,
            content = content,
        )
    }
}
