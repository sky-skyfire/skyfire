package com.skyfire.piano.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.skyfire.piano.ui.kit.Glyphs
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.kit.CouiPopupRow
import com.skyfire.piano.ui.theme.LocalSkyUiEngine
import com.skyfire.piano.ui.theme.ThemeEngine
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt
import com.skyfire.piano.ui.kit.SkyHaptics

/**
 * 选项行：点在哪，圆角卡片就从哪附近弹出来。
 *
 * Miuix 官方的 `WindowDropdownPreference` 弹层是窗口级的，位置固定在屏幕一侧，
 * 不跟触点走；这里保留官方设置行的观感，弹层用 Popup 按触点在窗口里的坐标定位，
 * 越界时自动向屏幕内侧收拢（下方放不下就翻到触点上方）。
 */
@Composable
fun OptionPreference(
    title: String,
    subtitle: String? = null,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        CouiPopupRow(
            title = title,
            value = options.getOrElse(selectedIndex) { "" },
            options = options,
            selectedIndex = selectedIndex,
            onSelect = { i ->
                SkyHaptics.tick()
                onSelect(i)
            },
            subtitle = subtitle,
        )
        return
    }
    val colors = MiuixTheme.colorScheme
    // 自由小窗/分屏下改用窗口中央的固定位置，别跟着触点乱跑；全屏保留原来的触点弹层
    val smallWindow = LocalContext.current.findActivity()?.isInMultiWindowMode == true
    var open by remember { mutableStateOf(false) }
    var rowOrigin by remember { mutableStateOf(Offset.Zero) }
    var pressAt by remember { mutableStateOf(Offset.Zero) }

    Box(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { rowOrigin = it.positionInWindow() }
            // Initial 阶段只记录触点，不消费事件，行本身的点击和涟漪照常
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) {
                            event.changes.firstOrNull()?.let { pressAt = rowOrigin + it.position }
                        }
                    }
                }
            },
    ) {
        // 大按钮按下时整块往里收一点，底色也收成圆角，和 SukiSU-Nova 的 BasicComponent 手感一致
        val rowInteraction = remember { MutableInteractionSource() }
        val rowPressed by rowInteraction.collectIsPressedAsState()
        val rowScale by animateFloatAsState(if (rowPressed) 0.982f else 1f, label = "optionRowScale")
        val separated = LocalSeparatedCards.current
        val rowShape = if (separated) RoundedCornerShape(20.dp) else RoundedCornerShape(16.dp)
        val rowBg = when {
            rowPressed -> colors.primary.copy(alpha = 0.08f)
            // 一卡一行只在 Material 下开启，卡片底色跟 M3 Card 一致
            separated -> androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow
            else -> Color.Transparent
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (separated) Modifier else Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                .graphicsLayer { scaleX = rowScale; scaleY = rowScale }
                .clip(rowShape)
                .background(rowBg)
                .clickable(interactionSource = rowInteraction, indication = null) { SkyHaptics.tick(); open = true }
                .padding(horizontal = 12.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = options.getOrElse(selectedIndex) { "" },
                    fontSize = 12.sp,
                    color = colors.primary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    text = "›",
                    fontSize = 17.sp,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }

        if (!open) return@Box

        val density = LocalDensity.current
        val marginPx = with(density) { 12.dp.toPx() }
        Popup(
            popupPositionProvider = remember(pressAt, marginPx) {
                object : androidx.compose.ui.window.PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize,
                    ): IntOffset {
                        if (smallWindow) {
                            return IntOffset(
                                ((windowSize.width - popupContentSize.width) / 2)
                                    .coerceAtLeast(marginPx.toInt()),
                                ((windowSize.height - popupContentSize.height) / 2)
                                    .coerceAtLeast(marginPx.toInt()),
                            )
                        }
                        var x = pressAt.x.roundToInt()
                        var y = pressAt.y.roundToInt() + marginPx.toInt()
                        if (x + popupContentSize.width > windowSize.width - marginPx) {
                            x = windowSize.width - popupContentSize.width - marginPx.toInt()
                        }
                        if (y + popupContentSize.height > windowSize.height - marginPx) {
                            y = pressAt.y.roundToInt() - popupContentSize.height - marginPx.toInt()
                        }
                        return IntOffset(
                            x.coerceAtLeast(marginPx.toInt()),
                            y.coerceAtLeast(marginPx.toInt()),
                        )
                    }
                }
            },
            onDismissRequest = { open = false },
            properties = PopupProperties(focusable = true),
        ) {
            // 宽度跟着选项长度走：之前的 42% 在平板上会拉到 460dp，短选项右边空一大片
            val cfg = LocalConfiguration.current
            val screenWidth = cfg.screenWidthDp
            val screenHeight = cfg.screenHeightDp
            // 小窗里 screenWidthDp 可能已经是窗口宽度；再兜一层，别让弹层比窗口还宽
            val cardWidth = if (smallWindow) {
                260.dp
            } else {
                (screenWidth * 0.32f).coerceIn(188f, 300f)
                    .coerceAtMost((screenWidth - 20).coerceAtLeast(150).toFloat()).dp
            }
            val maxCardHeight = (screenHeight - 20).coerceAtLeast(120).dp
            val cardShape = RoundedCornerShape(22.dp)
            // Miuix 下弹层只用细边框，不要投影像素风；其他引擎保留一点浮层阴影
            val popupShadow = LocalSkyUiEngine.current != ThemeEngine.MIUIX
            // 从触点方向轻微放大淡入，弹层不再「啪」地出现
            val appear = remember { Animatable(0.94f) }
            LaunchedEffect(Unit) { appear.animateTo(1f, tween(130)) }
            Column(
                Modifier
                    .width(cardWidth)
                    .heightIn(max = maxCardHeight)
                    .verticalScroll(rememberScrollState())
                    .graphicsLayer {
                        scaleX = appear.value
                        scaleY = appear.value
                        alpha = ((appear.value - 0.94f) / 0.06f).coerceIn(0f, 1f)
                        transformOrigin = TransformOrigin(0f, 0f)
                    }
                    .then(
                        if (popupShadow) {
                            Modifier.shadow(22.dp, cardShape, clip = false)
                        } else {
                            Modifier
                        }
                    )
                    .clip(cardShape)
                    .background(colors.surface)
                    .border(0.5.dp, colors.outline.copy(alpha = 0.16f), cardShape)
                    .padding(6.dp),
            ) {
                options.forEachIndexed { index, label ->
                    val selected = index == selectedIndex
                    // 首/尾项的圆角跟着卡片走，选中底色不会把卡片圆角顶出直角
                    val itemShape = when {
                        options.size == 1 -> RoundedCornerShape(16.dp)
                        index == 0 -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 12.dp, bottomEnd = 12.dp)
                        index == options.lastIndex -> RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 16.dp, bottomEnd = 16.dp)
                        else -> RoundedCornerShape(12.dp)
                    }
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "optionItemScale")
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .clip(itemShape)
                            .background(
                                when {
                                    selected -> colors.primary.copy(alpha = 0.16f)
                                    pressed -> colors.primary.copy(alpha = 0.10f)
                                    else -> Color.Transparent
                                },
                            )
                            .clickable(interactionSource = interaction, indication = null) {
                                SkyHaptics.tick()
                                open = false
                                onSelect(index)
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            fontSize = 15.sp,
                            color = if (selected) colors.primary else colors.onSurface,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Spacer(Modifier.width(10.dp))
                            Box(Modifier.size(16.dp)) {
                                Glyphs.Check(colors.primary)
                            }
                        }
                    }
                    if (index != options.lastIndex) {
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
        }
    }
}

/** Compose 里拿到的 Context 可能是 ContextWrapper，往上找到 Activity 再问窗口模式 */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
