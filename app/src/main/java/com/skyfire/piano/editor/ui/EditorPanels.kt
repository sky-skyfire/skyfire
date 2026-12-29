package com.skyfire.piano.editor.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.skyfire.piano.editor.core.Codec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.Scaffold
import com.skyfire.piano.ui.kit.Slider
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.WindowDialog
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.PrimaryPill
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.skyfire.piano.ui.kit.tapHaptic

private val ACCENT = Color(0xFF5AC8FA)
private val ROLE_MELODY = Color(0xFF5AC8FA)
private val ROLE_HARMONY = Color(0xFF34C759)
private val ROLE_ACCOMP = Color(0xFFFFB340)

/** 编辑器层号（1/2/3）→ 声部颜色；0 = 没有。 */
@Composable
internal fun Chip(text: String, active: Boolean = false, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) colors.primary else colors.surfaceVariant)
            .tapHaptic(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text,
            fontSize = 12.sp,
            color = if (active) colors.onPrimary else colors.onSurface,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** 半音位移 → 调性显示 */
private val KEY12 = arrayOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")

@Composable
internal fun MetaPanel(state: EditorState) {
    val colors = MiuixTheme.colorScheme
    // bpm / 调性 / 层数都是 Sheet 里的普通字段（不是 snapshot state），
    // 得靠 rev 订阅一下，否则拖完条数字不跟着变
    val rev = state.rev
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(12.dp),
        colors = CardDefaults.defaultColors(color = colors.surface),
    ) {
        // 速度：拖一下就到，右边顺手把「一格多少毫秒」标出来
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("速度", fontSize = 12.sp, color = colors.onSurfaceSecondary)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                Slider(
                    value = (if (rev >= 0) state.sheet.bpm else 240).toFloat(),
                    onValueChange = { state.setBpm(it.toInt()) },
                    valueRange = 40f..400f,
                    height = 22.dp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Text("${if (rev >= 0) state.sheet.bpm else 240}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(3.dp))
            Text("BPM", fontSize = 10.sp, color = colors.onSurfaceSecondary)
            Spacer(Modifier.width(6.dp))
            Text(
                "1 格 ${if (rev >= 0) state.sheet.slotMs else 0}ms",
                fontSize = 10.sp,
                color = colors.onSurfaceVariantSummary,
            )
        }
        Spacer(Modifier.height(4.dp))

        // 调性：12 个调直接点（整首移调，作用在播放和试听上）
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("调性", fontSize = 12.sp, color = colors.onSurfaceSecondary)
            Spacer(Modifier.width(6.dp))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                val cur = if (rev >= 0) ((state.sheet.pitch % 12) + 12) % 12 else 0
                for (k in 0..11) {
                    val sel = cur == k
                    Box(
                        Modifier
                            .weight(1f)
                            .height(26.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (sel) colors.primary else colors.surfaceVariant)
                            .tapHaptic { state.setPitch(k) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            KEY12[k],
                            fontSize = 9.sp,
                            color = if (sel) colors.onPrimary else colors.onSurface,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("每页 ${state.slotsPerPage} 格", fontSize = 12.sp, color = colors.onSurfaceSecondary)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                Slider(
                    value = state.slotsPerPage.toFloat(),
                    onValueChange = { state.slotsPerPage = it.toInt().coerceIn(8, 48) },
                    valueRange = 8f..48f,
                    height = 22.dp,
                )
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (layer in 1..3) {
                    Text(
                        "${roleLabel(layer)} ${if (rev >= 0) state.sheet.layerCount(layer) else 0}",
                        fontSize = 10.sp,
                        color = roleColor(layer),
                    )
                }
            }
        }
    }
}

@Composable
internal fun GridPanel(state: EditorState, modifier: Modifier) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .padding(8.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "第 ${state.page * state.slotsPerPage + 1}–" +
                        "${state.page * state.slotsPerPage + state.slotsPerPage} 格",
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.weight(1f))
                Text("15 键", fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
            }
            Spacer(Modifier.height(4.dp))
            PianoRoll(state, Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@Composable
internal fun KeyboardPanel(state: EditorState) {
    val colors = MiuixTheme.colorScheme
    val rev = state.rev
    val cursor = if (rev >= 0) state.cursor else 0
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("键盘录入", fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
            Spacer(Modifier.width(6.dp))
            Chip("◀") { state.stepCursor(-1) }
            Spacer(Modifier.width(4.dp))
            Text("第 ${cursor + 1} 格", fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(4.dp))
            Chip("▶") { state.stepCursor(1) }
            Spacer(Modifier.width(8.dp))
            Text(
                "%.2fs".format(cursor * state.sheet.slotMs / 1000f),
                fontSize = 11.sp,
                color = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.weight(1f))
            Chip("清格") { state.clearSlot() }
            Spacer(Modifier.width(4.dp))
            Chip("进格", active = state.autoAdvance) { state.autoAdvance = !state.autoAdvance }
        }
        Spacer(Modifier.height(4.dp))
        for (row in 0 until 3) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (col in 0 until 5) {
                    // 和游戏键盘同向：从左到右音高递增，最上行最高
                    val key = (2 - row) * 5 + col
                    KeyButton(state, key, Modifier.weight(1f))
                }
            }
            if (row < 2) Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
internal fun KeyButton(state: EditorState, key: Int, modifier: Modifier) {
    val colors = MiuixTheme.colorScheme
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val layer = if (state.rev >= 0) state.layerAt(key) else 0
    val bg = when (layer) {
        1, 2, 3 -> roleColor(layer).copy(alpha = 0.85f)
        else -> colors.surfaceVariant
    }
    Box(
        modifier
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .tapHaptic {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                state.previewKey(key)
                state.toggleKey(key)
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            keyText(key),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = if (layer == 0) colors.onSurface else colors.onPrimary,
        )
    }
}

/** 音名：0..14 对应游戏里从低到高 */
internal fun keyText(pitch: Int): String {
    val names = arrayOf("C4", "D4", "E4", "F4", "G4", "A4", "B4", "C5", "D5", "E5", "F5", "G5", "A5", "B5", "C6")
    return names.getOrElse(pitch) { "K$pitch" }
}

/** 全曲进度条：拖一下到任意格，左右按钮跳头/尾 */
@Composable
internal fun SeekBar(state: EditorState) {
    val colors = MiuixTheme.colorScheme
    val rev = state.rev
    val total = state.totalSlots()
    val cur = if (rev >= 0) state.cursor.coerceIn(0, total - 1) else 0
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().systemGestureExclusion(),
    ) {
        Chip("⏮") { state.seek(0) }
        Spacer(Modifier.width(8.dp))
        Scrubber(state, Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Chip("⏭") { state.seek(total - 1) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("第 ${cur + 1} / $total 格", fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(8.dp))
        Text(
            "%.2fs".format(cur * state.sheet.slotMs / 1000f),
            fontSize = 11.sp,
            color = colors.onSurfaceSecondary,
        )
        Spacer(Modifier.weight(1f))
        Text(
            "第 ${cur / state.slotsPerPage + 1} 页 · 拖动=跳格",
            fontSize = 10.sp,
            color = colors.onSurfaceVariantSummary,
        )
    }
}

@Composable
internal fun ToolPanel(state: EditorState) {
    val colors = MiuixTheme.colorScheme
    val s: (String) -> String = { com.skyfire.piano.i18n.I18n.tr(it) }
    Column {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            for (layer in 1..3) {
                Chip(roleLabel(layer), active = state.tool == layer) { state.tool = layer }
            }
            Chip(s("选择"), active = state.tool == 4) { state.tool = 4 }
            Chip(s("橡皮"), active = state.tool == 0) { state.tool = 0 }
            Spacer(Modifier.width(4.dp))
            Chip(s("撤销")) { state.undo() }
            Chip(s("重做")) { state.redo() }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            Chip(s("长度 -")) { state.adjustSelectedDuration(-1) }
            val sel = state.selectedNote()
            Text(
                if (sel == null) s("点「选择」后点音符")
                else "${com.skyfire.piano.editor.core.noteName(sel.key)} · " +
                    (if (sel.durationMs == 0) s("自动") else "${sel.durationMs}ms"),
                fontSize = 10.sp,
                color = if (sel == null) colors.onSurfaceVariantSummary else roleColor(sel.layer),
            )
            Chip(s("长度 +")) { state.adjustSelectedDuration(1) }
            Chip(
                "${s("新音长度")} " + when (state.noteLenSlots) {
                    -1 -> s("按声部")
                    0 -> s("自动")
                    else -> "${state.noteLenSlots}${s("格")}"
                },
            ) {
                state.noteLenSlots = when (state.noteLenSlots) {
                    1 -> 2
                    2 -> 4
                    4 -> 8
                    8 -> 0
                    0 -> -1
                    else -> 1
                }
            }
            Spacer(Modifier.width(4.dp))
            Chip(s("＋格")) { state.insertSlot(state.page * state.slotsPerPage) }
            Chip(s("－格")) { state.deleteSlot(state.page * state.slotsPerPage) }
            Chip(s("换层")) { state.swapLayers() }
            Chip(s("合并层")) { state.mergeLayers() }
            Chip(s("试听格")) { state.auditionSlot() }
            Chip(s("复制格")) { state.copySlot() }
            Chip(s("粘贴格"), active = state.hasSlotClipboard) { state.pasteSlot() }
            Chip(s("量化时值")) { state.quantizeDurations() }
        }
    }
}

internal fun displayName(ctx: Context, uri: Uri): String {
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) return c.getString(0) ?: "" }
    }
    return uri.lastPathSegment ?: "sheet.txt"
}
