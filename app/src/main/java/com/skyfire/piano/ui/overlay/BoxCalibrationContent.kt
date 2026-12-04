package com.skyfire.piano.ui.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.kit.tapHaptic
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/** 方框标定里的一个键：中心点 + 宽高，全部是屏幕像素。 */
data class CalibBox(
    val cx: Float,
    val cy: Float,
    val w: Float,
    val h: Float,
)

/**
 * 方框式手动标定：先给一张可以拖动的格子阵列，把每个格子对到游戏琴键上，
 * 右下角可以改格子大小。保存时取格子中心当键位坐标，同时记录平均键宽/键高，
 * 给拟人化的漂移/按压提供真实尺寸参考。
 *
 * 比「按顺序点 15 下」慢不了多少，但失误可以随时挪，不用撤销重来。
 */
@Composable
fun BoxCalibrationContent(
    keyCount: Int,
    rows: Int,
    cols: Int,
    onSave: (List<CalibBox>) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val density = LocalDensity.current
    val boxes = remember { mutableStateListOf<CalibBox>() }
    var selected by remember { mutableIntStateOf(0) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0x40000000)),
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val safeRows = rows.coerceAtLeast(1)
        val safeCols = cols.coerceAtLeast(1)

        fun buildGrid(): List<CalibBox> {
            if (widthPx <= 0f || heightPx <= 0f) return emptyList()
            val base = min(
                widthPx * 0.88f / safeCols,
                heightPx * 0.52f / safeRows,
            ).coerceAtLeast(44f)
            val gap = base * 0.18f
            val cell = base + gap
            val startX = widthPx / 2f - (safeCols - 1) * cell / 2f
            val topY = heightPx * 0.57f - (safeRows - 1) * cell / 2f
            return List(keyCount) { i ->
                val r = i / safeCols
                val c = i % safeCols
                CalibBox(startX + c * cell, topY + r * cell, base, base)
            }
        }

        LaunchedEffect(widthPx, heightPx, keyCount, safeCols) {
            if (boxes.isEmpty()) boxes.addAll(buildGrid())
        }

        // 格子
        boxes.forEachIndexed { i, b ->
            val isSelected = i == selected
            val shape = RoundedCornerShape(10.dp)
            Box(
                modifier = Modifier
                    .zIndex(if (isSelected) 2f else 1f)
                    .offset {
                        IntOffset(
                            (b.cx - b.w / 2f).roundToInt(),
                            (b.cy - b.h / 2f).roundToInt(),
                        )
                    }
                    .size(
                        with(density) { b.w.toDp() },
                        with(density) { b.h.toDp() },
                    )
                    .clip(shape)
                    .background(colors.primary.copy(alpha = if (isSelected) 0.26f else 0.14f))
                    .border(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = colors.primary.copy(alpha = if (isSelected) 0.95f else 0.55f),
                        shape = shape,
                    )
                    .pointerInput(i, widthPx, heightPx) {
                        detectDragGestures(
                            onDragStart = { selected = i },
                        ) { change, drag ->
                            change.consume()
                            val cur = boxes[i]
                            val nx = (cur.cx + drag.x).coerceIn(cur.w / 2f, widthPx - cur.w / 2f)
                            val ny = (cur.cy + drag.y).coerceIn(cur.h / 2f, heightPx - cur.h / 2f)
                            boxes[i] = cur.copy(cx = nx, cy = ny)
                        }
                    },
            ) {
                Column(
                    Modifier.fillMaxSize().padding(4.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "${i + 1}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                    )
                    Text(
                        text = "${b.w.toInt()}×${b.h.toInt()}",
                        fontSize = 9.sp,
                        color = colors.primary.copy(alpha = 0.75f),
                    )
                }
                // 右下角把手：中心不动，宽高按 2×拖动量变化，角正好跟着手指走
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(22.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(colors.primary)
                        .pointerInput(i, widthPx, heightPx) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                val cur = boxes[i]
                                val nw = (cur.w + drag.x * 2f).coerceIn(40f, widthPx - 8f)
                                val nh = (cur.h + drag.y * 2f).coerceIn(40f, heightPx - 8f)
                                val cx = cur.cx.coerceIn(nw / 2f, widthPx - nw / 2f)
                                val cy = cur.cy.coerceIn(nh / 2f, heightPx - nh / 2f)
                                boxes[i] = cur.copy(cx = cx, cy = cy, w = nw, h = nh)
                            }
                        },
                )
            }
        }

        // 顶部工具条
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                    ),
                )
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Card(
                cornerRadius = 14.dp,
                insideMargin = PaddingValues(0.dp),
                colors = CardDefaults.defaultColors(color = colors.surface.copy(alpha = 0.95f)),
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "方框标定 · ${keyCount} 键",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "重置",
                            fontSize = 12.sp,
                            color = colors.primary,
                            modifier = Modifier
                                .tapHaptic {
                                    boxes.clear()
                                    boxes.addAll(buildGrid())
                                    selected = 0
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                        Text(
                            text = "统一大小",
                            fontSize = 12.sp,
                            color = colors.primary,
                            modifier = Modifier
                                .tapHaptic {
                                    val ref = boxes.getOrNull(selected) ?: boxes.firstOrNull()
                                    if (ref != null) {
                                        for (idx in boxes.indices) {
                                            val cur = boxes[idx]
                                            val w = ref.w.coerceIn(40f, widthPx - 8f)
                                            val h = ref.h.coerceIn(40f, heightPx - 8f)
                                            boxes[idx] = cur.copy(
                                                w = w,
                                                h = h,
                                                cx = cur.cx.coerceIn(w / 2f, widthPx - w / 2f),
                                                cy = cur.cy.coerceIn(h / 2f, heightPx - h / 2f),
                                            )
                                        }
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    val avgW = if (boxes.isEmpty()) 0f else boxes.map { it.w }.average().toFloat()
                    val avgH = if (boxes.isEmpty()) 0f else boxes.map { it.h }.average().toFloat()
                    val spacing = medianSpacing(boxes)
                    Text(
                        text = if (boxes.isEmpty()) {
                            "正在摆放格子…"
                        } else {
                            "键 ${avgW.toInt()}×${avgH.toInt()}px · 间距 ${spacing.toInt()}px · " +
                                "建议漂移 ±${(spacing * 0.005f).coerceIn(0.4f, 2f).let { (it * 10).toInt() / 10f }}px"
                        },
                        fontSize = 10.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
        }

        // 底部操作条
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                    ),
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "拖动格子对齐琴键，右下角改大小",
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.weight(1f),
            )
            Card(
                cornerRadius = 12.dp,
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                colors = CardDefaults.defaultColors(color = colors.surface.copy(alpha = 0.95f)),
            ) {
                Text(
                    text = "取消",
                    fontSize = 13.sp,
                    color = colors.onSurface,
                    modifier = Modifier.tapHaptic { onCancel() },
                )
            }
            Card(
                cornerRadius = 12.dp,
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 7.dp),
                colors = CardDefaults.defaultColors(color = colors.primary),
            ) {
                Text(
                    text = "保存",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.tapHaptic { onSave(boxes.toList()) },
                )
            }
        }
    }
}

/** 最近邻距离的中位数，和 KeyLayout.spacing 同一套算法，给顶部提示用。 */
private fun medianSpacing(boxes: List<CalibBox>): Float {
    if (boxes.size < 2) return 0f
    val nearest = boxes.map { p ->
        var best = Float.MAX_VALUE
        for (q in boxes) {
            if (q === p) continue
            val d = hypot(q.cx - p.cx, q.cy - p.cy)
            if (d > 0f && d < best) best = d
        }
        if (best == Float.MAX_VALUE) 0f else best
    }.filter { it > 0f }.sorted()
    if (nearest.isEmpty()) return 0f
    return nearest[nearest.size / 2]
}
