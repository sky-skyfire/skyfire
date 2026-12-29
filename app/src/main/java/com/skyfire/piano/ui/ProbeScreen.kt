package com.skyfire.piano.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.shape.CouiShape
import com.itos.coui.theme.CouiTheme
import com.skyfire.piano.ui.theme.LocalSkyUiEngine
import com.skyfire.piano.ui.kit.applePage
import com.skyfire.piano.ui.theme.ThemeEngine
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.PrimaryPill
import kotlinx.coroutines.flow.MutableStateFlow
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.tapHaptic

/** 收到的注入次数（按 15 键序号）。用来验证「触摸真的落地了」。 */
object TapProbe {
    val counts = MutableStateFlow(IntArray(15))

    fun hit(index: Int) {
        if (index !in 0..14) return
        val next = counts.value.copyOf()
        next[index] = next[index] + 1
        counts.value = next
    }

    fun reset() {
        counts.value = IntArray(15)
    }
}

/**
 * 注入测试页：显示 15 个格子。
 * 把键位标定到这些格子上，再放测试音阶，格子会跟着亮起来 —— 这是「触摸真的送达」的直接证据，
 * 也方便用户在没有进游戏时先确认服务是通的。
 */
@Composable
fun ProbeScreen(
    calibrated: Boolean,
    playing: Boolean,
    onBack: () -> Unit,
    onCalibrate: () -> Unit,
    onPlayTest: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val coui = LocalSkyUiEngine.current == ThemeEngine.COUI
    // 格子是这张页面的主要视觉；COUI 下换成连续曲率圆角和卡片色，
    // 其它引擎保持原来的 14dp 圆角。文字/按钮已经走 ui.kit，无需另接。
    val cellShape = if (coui) CouiShape(18.dp, 3f) else RoundedCornerShape(14.dp)
    val cellIdle = if (coui) CouiTheme.colorScheme.card else colors.surface
    val cellLine = if (coui) CouiTheme.colorScheme.outlineVariant else colors.dividerLine
    val cellAccent = if (coui) CouiTheme.colorScheme.accent else colors.primary
    val cellIdleText = if (coui) CouiTheme.colorScheme.onSurfaceVariant else colors.onSurfaceVariantSummary
    val counts by TapProbe.counts.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .background(applePage(colors.background))
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "← 返回",
                fontSize = 13.sp,
                color = colors.primary,
                modifier = Modifier.tapHaptic { onBack() },
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "注入测试",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "把 15 个键位标定到这 15 个格子上：点「标定到网格」，然后按顺序点格子中心。" +
                "标定完点「播放测试音阶」，格子会记录收到的次数。",
            fontSize = 11.sp,
            color = colors.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(14.dp))

        for (row in 0 until 3) {
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (col in 0 until 5) {
                    val index = row * 5 + col
                    val n = counts.getOrElse(index) { 0 }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .padding(vertical = 6.dp)
                            .clip(cellShape)
                            .background(if (n > 0) cellAccent.copy(alpha = 0.18f) else cellIdle)
                            .border(
                                width = if (n > 0) 1.5.dp else 0.6.dp,
                                color = if (n > 0) cellAccent else cellLine,
                                shape = cellShape,
                            )
                            .pointerInput(index) {
                                detectTapGestures { TapProbe.hit(index) }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${index + 1}",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (n > 0) cellAccent else cellIdleText,
                            )
                            Text(
                                text = if (n > 0) "$n 次" else "—",
                                fontSize = 10.sp,
                                color = colors.onSurfaceVariantSummary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostPill("清空计数", onClick = { TapProbe.reset() }, modifier = Modifier.weight(1f))
            GhostPill("标定到网格", onClick = onCalibrate, modifier = Modifier.weight(1f))
            PrimaryPill(
                text = if (playing) "播放中…" else "播放测试音阶",
                onClick = onPlayTest,
                enabled = calibrated && !playing,
                modifier = Modifier.weight(1.3f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (calibrated) "键位已就绪，可以直接试。" else "还没有完整标定，先点「标定到网格」。",
            fontSize = 11.sp,
            color = if (calibrated) colors.onSurfaceVariantSummary else colors.error,
        )
    }
}
