package com.skyfire.piano.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import com.skyfire.piano.ui.liquid.lens
import com.skyfire.piano.ui.liquid.vibrancy
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch
import com.skyfire.piano.ui.kit.HorizontalDivider
import com.skyfire.piano.ui.theme.LocalSkyUiEngine
import com.skyfire.piano.ui.kit.appleSurface
import com.skyfire.piano.ui.theme.LocalAppleTokens
import com.skyfire.piano.ui.theme.ThemeEngine
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.highlight.Highlight
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.time.TimeSource
import com.skyfire.piano.ui.kit.tapHaptic

const val NAV_DOCKED = "docked"
const val NAV_FLOATING = "floating"

/** 三个页签，顺序和 pager 的页序一致 */
/**
 * 底栏页签。编辑页签默认不显示，设置里打开才出现 ——
 * 所以标签表得跟着状态走，不能是写死的常量。
 */
internal object NavTabs {
    private val _showEditor = androidx.compose.runtime.mutableStateOf(false)
    var showEditor: Boolean
        get() = _showEditor.value
        set(v) { _showEditor.value = v }

    private val _showCloud = androidx.compose.runtime.mutableStateOf(false)
    var showCloud: Boolean
        get() = _showCloud.value
        set(v) { _showCloud.value = v }

    val labels: List<String>
        get() = buildList {
            add("乐谱")
            add("收藏")
            if (showEditor) add("编辑")
            if (showCloud) add("云曲库")
            add("设置")
        }

    val glyphs: List<androidx.compose.ui.graphics.vector.ImageVector>
        get() = buildList {
            add(NavIcons.Sheet)
            add(NavIcons.Star)
            if (showEditor) add(NavIcons.Brush)
            if (showCloud) add(NavIcons.Cloud)
            add(NavIcons.Tune)
        }
}

private val BAR_H = 64.dp
private val BAR_RADIUS = 32.dp
private val SIDE_PAD = 4.dp

/** 按压时滑块放大到多少（SukiSU 用 78/56） */
private const val PRESSED_SCALE = 78f / 56f

@Composable
fun SkyBottomBar(
    selected: Int,
    floating: Boolean,
    glass: Boolean,
    blur: Boolean = true,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    badges: List<Int?> = emptyList(),
    backdrop: Backdrop? = null,
    navInset: Boolean = true,
) {
    if (floating) {
        FloatingBar(selected, glass, blur, badges, backdrop, onSelect, modifier, navInset)
    } else {
        DockedBar(selected, badges, onSelect, modifier, navInset)
    }
}

@Composable
private fun DockedBar(
    selected: Int,
    badges: List<Int?>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    navInset: Boolean = true,
) {
    val colors = MiuixTheme.colorScheme
    val material = LocalSkyUiEngine.current == ThemeEngine.MATERIAL
    val barColor = if (material) MaterialTheme.colorScheme.surfaceContainer else colors.surface
    Column(
        modifier
            .fillMaxWidth()
            .background(barColor)
            .then(if (navInset) Modifier.windowInsetsPadding(WindowInsets.navigationBars) else Modifier),
    ) {
        HorizontalDivider(
            thickness = 0.6.dp,
            color = if (material) MaterialTheme.colorScheme.outlineVariant else colors.dividerLine,
        )
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavTabs.labels.forEachIndexed { i, label ->
                NavCell(
                    selected = i == selected,
                    icon = NavTabs.glyphs[i],
                    label = label,
                    badge = badges.getOrNull(i),
                    onClick = { onSelect(i) },
                    highlight = true,
                )
            }
        }
    }
}

/**
 * 悬浮胶囊：拖动模型逐条对照 SukiSU 的 DampedDragAnimation / FloatingBottomBar。
 *
 * 四条动画各自独立，SpringSpec 照抄：
 * - value          浮点页码 spring(1f, 1000f, 0.001f)
 * - velocity       拖动速度（归一化到整条范围）spring(0.5f, 300f, 0.01f)
 * - pressProgress  按压进度 spring(1f, 1000f, 0.001f)；scaleX 0.6/250、scaleY 0.7/250
 * - offset         整条内容跟手的弹性位移 spring(1f, 300f, 0.5f)，再折算成 ±4dp 橡皮筋
 *
 * 松手流程一致：先等 value 追到目标附近，再让按压回落。
 */
@Composable
private fun FloatingBar(
    selected: Int,
    glass: Boolean,
    blurOn: Boolean,
    badges: List<Int?>,
    backdrop: Backdrop?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    navInset: Boolean = true,
) {
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        // 图纸引擎不悬浮：投影和胶囊都是「实心」的语言，和细线框打架，改成贴底直条
        DockedBar(selected = selected, badges = badges, onSelect = onSelect, modifier = modifier, navInset = navInset)
        return
    }
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(BAR_RADIUS)
    val surface = if (LocalSkyUiEngine.current == ThemeEngine.MATERIAL) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        colors.surface
    }
    val canGlass = glass && backdrop != null && top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported()
    val container = if (canGlass) surface.copy(alpha = 0.40f) else surface

    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val tabs = NavTabs.labels.size
    val maxIndex = (tabs - 1).toFloat()
    // 液态玻璃关掉时不做按压放大：没有玻璃水滴，硬放大只是把图标顶歪
    val scaleOnPress = canGlass

    val page = remember { Animatable(selected.toFloat(), 0.001f) }
    val velocity = remember { Animatable(0f, 5f) }
    val press = remember { Animatable(0f, 0.001f) }
    val scaleXAnim = remember { Animatable(1f, 0.001f) }
    val scaleYAnim = remember { Animatable(1f, 0.001f) }
    val offset = remember { Animatable(0f) }
    val tracker = remember { VelocityTracker() }
    val startMark = remember { TimeSource.Monotonic.markNow() }

    val valueSpec = spring<Float>(1f, 1000f, 0.001f)
    val velocitySpec = spring<Float>(0.5f, 300f, 0.01f)
    val pressSpec = spring<Float>(1f, 1000f, 0.001f)
    val scaleXSpec = spring<Float>(0.6f, 250f, 0.001f)
    val scaleYSpec = spring<Float>(0.7f, 250f, 0.001f)
    val offsetSpec = spring<Float>(1f, 300f, 0.5f)

    fun trackVelocity() {
        tracker.addPosition(
            startMark.elapsedNow().inWholeMilliseconds,
            Offset(page.value, 0f),
        )
        val span = maxIndex.coerceAtLeast(1e-6f)
        val v = tracker.calculateVelocity().x / span
        scope.launch(start = CoroutineStart.UNDISPATCHED) { velocity.snapTo(v) }
    }

    fun animateTo(target: Float) {
        scope.launch {
            page.animateTo(target.coerceIn(0f, maxIndex), valueSpec) { trackVelocity() }
        }
    }

    fun pressDown() {
        tracker.resetTracking()
        scope.launch {
            launch { press.animateTo(1f, pressSpec) }
            if (scaleOnPress) {
                launch { scaleXAnim.animateTo(PRESSED_SCALE, scaleXSpec) }
                launch { scaleYAnim.animateTo(PRESSED_SCALE, scaleYSpec) }
            }
        }
    }

    fun releaseUp() {
        scope.launch {
            awaitFrame()
            // 等 value 大致追到目标，再收按压：免得滑块还在滑就被"放开"
            if (page.value != page.targetValue) {
                val threshold = maxIndex * 0.025f
                // 最多等 ~330ms：万一动画被外部重置，也不能把按压卡在 1
                var guard = 0
                while (abs(page.value - page.targetValue) > threshold && guard < 20) {
                    awaitFrame()
                    guard++
                }
            }
            launch { press.animateTo(0f, pressSpec) }
            if (scaleOnPress) {
                launch { scaleXAnim.animateTo(1f, scaleXSpec) }
                launch { scaleYAnim.animateTo(1f, scaleYSpec) }
            }
            launch { velocity.animateTo(0f, velocitySpec) }
        }
    }

    LaunchedEffect(selected) {
        if (page.targetValue != selected.toFloat()) {
            pressDown()
            animateTo(selected.toFloat())
            releaseUp()
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .then(if (navInset) Modifier.windowInsetsPadding(WindowInsets.navigationBars) else Modifier)
            .padding(start = 8.dp, end = 8.dp, bottom = 16.dp),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = if (tabs >= 5) 720.dp else 560.dp)
                .fillMaxWidth()
                .height(BAR_H)
                // 不裁剪：滑块按压时会鼓出胶囊（SukiSU 也是溢出的）
                .shadow(
                    elevation = if (canGlass) 20.dp else 12.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.30f),
                    spotColor = Color.Black.copy(alpha = 0.30f),
                ),
        ) {
            // 背景玻璃单独一层并裁剪，前景（滑块/文字）不受限
            Box(
                Modifier
                    .matchParentSize()
                    .clip(shape)
                    .then(
                        if (canGlass) {
                            Modifier.drawBackdrop(
                                backdrop = backdrop,
                                shape = { shape },
                                effects = {
                                    padding = maxOf(padding, 40.dp.toPx())
                                    vibrancy()
                                    if (blurOn) blur(6.dp.toPx(), 6.dp.toPx())
                                    lens(
                                        refractionHeight = 22.dp.toPx(),
                                        refractionAmount = 20.dp.toPx(),
                                        chromaticAberration = 0.12f,
                                    )
                                },
                                highlight = {
                                    Highlight.GlassStrokeMiddleLight.copy(alpha = 0.75f)
                                },
                                onDrawSurface = { drawRect(container) },
                            )
                        } else {
                            Modifier.background(container, shape)
                        },
                    ),
            )

            BoxWithConstraints(Modifier.matchParentSize()) {
                val barWpx = with(density) { maxWidth.toPx() }
                val sidePadPx = with(density) { SIDE_PAD.toPx() }
                val tabWpx = (barWpx - 2 * sidePadPx) / tabs
                // 橡皮筋：整条跟手位移折算成最多 4dp（EaseOut 收敛）
                val panelOffset by remember(barWpx) {
                    derivedStateOf {
                        if (barWpx == 0f) 0f else {
                            val fraction = (offset.value / barWpx).fastCoerceIn(-1f, 1f)
                            with(density) { 4.dp.toPx() } * fraction.sign * EaseOut.transform(abs(fraction))
                        }
                    }
                }

                val p = press.value
                val vel = velocity.value / 10f
                // 速度拉伸：拖得越快，滑块横向越长、竖向越扁（SukiSU 的 0.75 / 0.25）
                val sx = scaleXAnim.value / (1f - (vel * 0.75f).fastCoerceIn(-0.2f, 0.2f))
                val sy = scaleYAnim.value * (1f - (vel * 0.25f).fastCoerceIn(-0.2f, 0.2f))
                val tint = colors.onSurface.copy(alpha = 0.07f)

                val indicatorBase = Modifier
                    .graphicsLayer {
                        translationX = page.value * tabWpx + sidePadPx + panelOffset
                        scaleX = sx
                        scaleY = sy
                    }
                    .width(with(density) { tabWpx.toDp() })
                    .height(BAR_H)

                if (canGlass && p > 0.01f) {
                    // 按压态：滑块变成一枚玻璃水滴（折射 + 色散 + 亮边），跟 SukiSU 一样
                    Box(
                        indicatorBase
                            .graphicsLayer { translationX -= 0f }
                            .padding(0.dp)
                            .drawBackdrop(
                                backdrop = backdrop,
                                shape = { RoundedCornerShape(BAR_RADIUS) },
                                effects = {
                                    lens(
                                        refractionHeight = 10.dp.toPx() * p,
                                        refractionAmount = 14.dp.toPx() * p,
                                        depthEffect = true,
                                        chromaticAberration = 0.5f,
                                    )
                                },
                                highlight = { Highlight.GlassStrokeMiddleLight.copy(alpha = p) },
                                onDrawSurface = {
                                    drawRect(tint, alpha = 1f - p)
                                    drawRect(Color.Black.copy(alpha = 0.03f * p))
                                },
                            ),
                    )
                } else {
                    Box(
                        indicatorBase
                            .clip(RoundedCornerShape(BAR_RADIUS))
                            .background(tint),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationX = panelOffset }
                        .pointerInput(tabs, tabWpx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Initial,
                                )
                                val startIndex = ((down.position.x - sidePadPx) / tabWpx)
                                    .toInt().coerceIn(0, tabs - 1)
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                pressDown()
                                animateTo(startIndex.toFloat())

                                var moved = false
                                var pointer = down.id
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == pointer }
                                        ?: event.changes.firstOrNull { it.pressed }
                                        ?: break
                                    pointer = change.id
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    val dx = change.positionChange().x
                                    if (dx != 0f) {
                                        moved = true
                                        // 基于 targetValue 累加：弹簧才有追赶余地
                                        animateTo(page.targetValue + dx / tabWpx)
                                        // 整条内容跟手位移，松手回弹到 0
                                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                            offset.snapTo(offset.value + dx)
                                        }
                                        change.consume()
                                    }
                                }

                                val target = if (moved) page.targetValue.roundToInt() else startIndex
                                val finalIndex = target.coerceIn(0, tabs - 1)
                                animateTo(finalIndex.toFloat())
                                scope.launch { offset.animateTo(0f, offsetSpec) }
                                releaseUp()
                                onSelect(finalIndex)
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NavTabs.labels.forEachIndexed { i, label ->
                        val near = (1f - abs(page.value - i)).coerceIn(0f, 1f)
                        NavCell(
                            selected = i == selected,
                            icon = NavTabs.glyphs[i],
                            label = label,
                            badge = badges.getOrNull(i),
                            onClick = null,
                            compact = true,
                            highlight = false,
                            emphasis = near,
                            pressed = press.value,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.NavCell(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    badge: Int? = null,
    onClick: (() -> Unit)? = null,
    compact: Boolean = false,
    highlight: Boolean = true,
    emphasis: Float = if (selected) 1f else 0f,
    pressed: Float = 0f,
) {
    val colors = MiuixTheme.colorScheme
    val material = LocalSkyUiEngine.current == ThemeEngine.MATERIAL
    val apple = LocalSkyUiEngine.current == ThemeEngine.APPLE
    val ink = LocalAppleTokens.current
    val accent = when {
        apple -> ink.ink
        material -> MaterialTheme.colorScheme.primary
        else -> colors.primary
    }
    val muted = when {
        apple -> ink.inkFaint
        material -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> colors.onSurfaceVariantSummary
    }
    val tint = if (selected) accent else muted
    // SukiSU：按住的页签内容放大到 1.2；这里只放大离手指最近那个
    val scale = 1f + 0.20f * pressed * emphasis
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .then(if (onClick != null) Modifier.tapHaptic(onClick = onClick) else Modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 46.dp, height = 27.dp)
                .clip(RoundedCornerShape(14.dp))
                .then(
                    if (apple) Modifier else Modifier.background(
                            if (highlight && selected) accent.copy(alpha = 0.12f) else Color.Transparent,
                        ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            NavIcons.Icon(icon, tint, if (compact) 21 else 22)
            if (badge != null && badge > 0) {
                Badge(
                    count = badge,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(if (compact) 2.dp else 3.dp))
        Text(
            text = label,
            fontSize = if (NavTabs.labels.size >= 5) 9.sp else 10.sp,
            maxLines = 1,
            softWrap = false,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = tint,
        )
    }
}

@Composable
private fun Badge(count: Int, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    val material = LocalSkyUiEngine.current == ThemeEngine.MATERIAL
    val accent = if (material) MaterialTheme.colorScheme.primary else colors.primary
    val onAccent = if (material) MaterialTheme.colorScheme.onPrimary else colors.onPrimary
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(accent)
            .padding(horizontal = 4.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            color = onAccent,
        )
    }
}
