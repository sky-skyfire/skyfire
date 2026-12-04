package com.skyfire.piano.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.ui.kit.Slider
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.SettingRow

/**
 * 拟人化的二级页面。
 *
 * 从设置里点进来，参数用滑杆调：漂移倍率、时间抖动、按压抖动。
 * 「键位尺寸 / 当前漂移」是只读的实时值 —— 自动标定换了一组点之后，
 * 间距重算，这两个数字会自己跟着变（[MainState.keySpacing] 依赖 layoutRev）。
 */
@Composable
fun HumanizeScreen(
    state: MainState,
    onBack: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val prefs = state.prefs
    SubPage(
        state = state,
        key = "humanize",
        title = "拟人化",
        subtitle = "让注入的节奏和落点更像手弹",
        onBack = onBack,
    ) { mod ->
        Column(mod) {

        SectionHeader("开关")
        GroupCard {
            SettingRow(
                title = "拟人化",
                subtitle = if (state.humanize) "开着：下面的参数生效" else "关着：精确对齐，参数不生效",
                trailing = {
                    com.skyfire.piano.ui.kit.Switch(
                        checked = state.humanize,
                        onCheckedChange = { onToggle(it) },
                    )
                },
                onClick = { onToggle(!state.humanize) },
            )
        }

        SectionHeader("参数")
        GroupCard {
            if (state.keyboardMode) {
                SettingRow(
                    title = "键盘模式",
                    subtitle = "不注入触摸，落点漂移没有意义；下面的时间/按压抖动仍然生效",
                )
                DividerLine()
            } else {
                // 只读：这两个数由标定结果算出来，不是手调的
                SettingRow(
                    title = "键位尺寸",
                    subtitle = if (state.keySpacing > 0f) {
                        buildString {
                            append("间距 ${state.keySpacing.toInt()}px")
                            if (state.keyWidth > 0f && state.keyHeight > 0f) {
                                append(" · 键 ${state.keyWidth.toInt()}×${state.keyHeight.toInt()}px")
                            }
                            append("（标定后自动重算）")
                        }
                    } else {
                        "还没标定"
                    },
                )
                DividerLine()
                SettingRow(
                    title = "当前漂移",
                    subtitle = if (state.keySpacing > 0f) {
                        "±${(state.driftPx * 10).toInt() / 10f}px ＝ 间距 × 0.5% × 倍率"
                    } else {
                        "标定琴键后才有尺寸可算"
                    },
                )
                DividerLine()
                SliderRow(
                    title = "漂移倍率",
                    valueText = if (state.humanDrift <= 0f) "关" else "${(state.humanDrift * 10).toInt() / 10f}×",
                    value = state.humanDrift,
                    range = 0f..2f,
                    onChange = {
                        state.humanDrift = it
                        prefs.humanDrift = it
                    },
                )
                DividerLine()
            }
            SliderRow(
                title = "时间抖动",
                valueText = if (state.humanTimeMs == 0) "关" else "±${state.humanTimeMs}ms",
                value = state.humanTimeMs.toFloat(),
                range = 0f..12f,
                onChange = {
                    val v = it.toInt()
                    state.humanTimeMs = v
                    prefs.humanTimeMs = v
                },
            )
            DividerLine()
            SliderRow(
                title = "按压抖动",
                valueText = if (state.humanPressMs == 0) "关" else "±${state.humanPressMs}ms",
                value = state.humanPressMs.toFloat(),
                range = 0f..8f,
                onChange = {
                    val v = it.toInt()
                    state.humanPressMs = v
                    prefs.humanPressMs = v
                },
            )
            DividerLine()
            SliderRow(
                title = "和弦散开",
                valueText = if (state.humanChordSpreadMs == 0) "关" else "±${state.humanChordSpreadMs}ms",
                value = state.humanChordSpreadMs.toFloat(),
                range = 0f..12f,
                onChange = {
                    val v = it.toInt()
                    state.humanChordSpreadMs = v
                    prefs.humanChordSpreadMs = v
                },
            )
            DividerLine()
            SliderRow(
                title = "节奏呼吸",
                valueText = if (state.humanBreathMs == 0) "关" else "±${state.humanBreathMs}ms",
                value = state.humanBreathMs.toFloat(),
                range = 0f..12f,
                onChange = {
                    val v = it.toInt()
                    state.humanBreathMs = v
                    prefs.humanBreathMs = v
                },
            )
            DividerLine()
            SliderRow(
                title = "长音尾巴",
                valueText = if (state.humanTailMs == 0) "关" else "+0..${state.humanTailMs}ms",
                value = state.humanTailMs.toFloat(),
                range = 0f..20f,
                onChange = {
                    val v = it.toInt()
                    state.humanTailMs = v
                    prefs.humanTailMs = v
                },
            )
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = "漂移半径按「键间距」自动定：键越大越敢抖，但永远小于半个键距，" +
                "不会把点击抖到隔壁键上。方框标定会记录键宽/键高，可据此微调漂移倍率。",
            fontSize = 12.sp,
            color = colors.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
        Spacer(Modifier.height(120.dp))
        }
    }
}

@Composable
private fun SliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, fontSize = 15.sp, color = colors.onSurface)
            Text(valueText, fontSize = 13.sp, color = colors.primary)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            height = 26.dp,
        )
        Spacer(Modifier.height(4.dp))
    }
}
