package com.skyfire.piano.ui.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.core.keys.KeyPoint
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.tapHaptic

/**
 * 全屏标定浮层：按顺序点琴键。
 * 坐标就是屏幕像素（窗口铺满屏幕且原点在 0,0），和注入时用的坐标系一致。
 */
@Composable
fun CalibrationContent(
    points: List<KeyPoint>,
    target: Int,
    rows: Int,
    cols: Int,
    onTap: (Float, Float) -> Unit,
    onUndo: () -> Unit,
    onCancel: () -> Unit,
    /** 自动识别出来的预览：只展示 15 个点，让人确认或放弃，不接点击 */
    preview: Boolean = false,
    onSave: () -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val density = LocalDensity.current
    val index = points.size.coerceAtMost(target - 1)
    val row = index / cols + 1
    val col = index % cols + 1

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color(0x59000000))
            .pointerInput(preview) {
                if (!preview) detectTapGestures { offset -> onTap(offset.x, offset.y) }
            },
    ) {
        // 已标记的点
        points.forEachIndexed { i, p ->
            val x = with(density) { p.x.toDp() } - 14.dp
            val y = with(density) { p.y.toDp() } - 14.dp
            Box(
                modifier = Modifier
                    .offset(x = x, y = y)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(colors.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${i + 1}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onPrimary,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // 顶部一条：进度 + 撤销 / 取消。
        // 整条压在最上面，别挡住下面的琴键；落在这一条上的点击直接吞掉，不算标定点。
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
                .padding(horizontal = 10.dp, vertical = 4.dp)
                .pointerInput(Unit) { detectTapGestures { } },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Card(
                cornerRadius = 14.dp,
                insideMargin = PaddingValues(0.dp),
                colors = CardDefaults.defaultColors(color = colors.surface.copy(alpha = 0.94f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (preview) "识别到 ${points.size}" else "${points.size + 1}/$target",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (preview) "个琴键，对得上就保存" else "第 $row 排第 $col 个琴键",
                        fontSize = 12.sp,
                        color = colors.onSurfaceSecondary,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (preview) {
                PillButton(
                    text = "保存",
                    enabled = points.size == target,
                    modifier = Modifier.width(58.dp),
                    onClick = onSave,
                )
            } else {
                PillButton(
                    text = "撤销",
                    enabled = points.isNotEmpty(),
                    modifier = Modifier.width(58.dp),
                    onClick = onUndo,
                )
            }
            Spacer(Modifier.width(6.dp))
            PillButton(
                text = "取消",
                enabled = true,
                modifier = Modifier.width(58.dp),
                danger = true,
                onClick = onCancel,
            )
        }
    }
}

@Composable
private fun PillButton(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val bg = when {
        !enabled -> colors.surfaceVariant
        danger -> colors.error.copy(alpha = 0.12f)
        else -> colors.primary
    }
    val fg = when {
        !enabled -> colors.onSurfaceVariantSummary
        danger -> colors.error
        else -> colors.onPrimary
    }
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .tapHaptic(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = fg)
    }
}
