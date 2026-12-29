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
internal fun PianoRoll(state: EditorState, modifier: Modifier) {
    val colors = MiuixTheme.colorScheme
    val rev = state.rev
    val slots = state.slotsPerPage
    val slotMs = state.sheet.slotMs
    val page = state.page
    val notes = state.sheet.notes
    val bits = max(1, state.sheet.bits)
    val labelW = 38.dp          // 左侧音名列
    val rulerH = 30.dp          // 顶部标尺：上排列号，下排这一列要按的键
    val labelPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val rulerPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }

    Box(modifier) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(state.tool, page, slots, slotMs) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val lw = labelW.toPx()
                        val rh = rulerH.toPx()
                        val cw = (size.width - lw) / slots
                        val ch = (size.height - rh) / 15f
                        fun cellAt(x: Float, y: Float): Pair<Int, Int>? {
                            if (x < lw || y < rh || cw <= 0f || ch <= 0f) return null
                            val s = ((x - lw) / cw).toInt()
                            val row = ((y - rh) / ch).toInt()
                            if (s !in 0 until slots || row !in 0..14) return null
                            return (page * slots + s) to (14 - row)
                        }
                        // 点标尺：直接跳到那一格（不用去下面拖进度条）
                        if (down.position.y < rh && down.position.x >= lw) {
                            val c = ((down.position.x - lw) / cw).toInt().coerceIn(0, slots - 1)
                            state.seek(page * slots + c)
                        }
                        cellAt(down.position.x, down.position.y)?.let { (slot, key) ->
                            if (state.tool == 4) {
                                state.select(slot, key)
                            } else {
                                state.beginStroke()
                                state.paint(slot, key, state.tool == 0)
                                if (state.tool != 0) state.previewKey(key)
                            }
                        }
                        var last: Pair<Int, Int>? = cellAt(down.position.x, down.position.y)
                        if (state.tool == 4) return@awaitEachGesture
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.none { it.pressed }) break
                            val change = event.changes.firstOrNull { it.pressed } ?: break
                            val cell = cellAt(change.position.x, change.position.y)
                            if (cell != null && cell != last) {
                                last = cell
                                state.paint(cell.first, cell.second, state.tool == 0)
                            }
                        }
                    }
                },
        ) {
            if (rev >= 0) {
                val lw = labelW.toPx()
                val rh = rulerH.toPx()
                val gw = size.width - lw
                val gh = size.height - rh
                val cw = gw / slots
                val ch = gh / 15f
                val weak = Color(0x10FFFFFF)
                val beat = Color(0x22FFFFFF)
                val pageLine = Color(0x4DFFFFFF)
                val dim = colors.onSurfaceSecondary

                // 行底色：B 行（5..9）稍微亮一点，A/B/C 三组一眼能分清
                for (row in 5..9) {
                    drawRect(Color(0x0AFFFFFF), Offset(lw, rh + row * ch), Size(gw, ch))
                }

                // 横线
                for (r in 0..15) {
                    drawLine(weak, Offset(lw, rh + r * ch), Offset(size.width, rh + r * ch), 1f)
                }
                // 竖线：每格细、每 4 格一拍、每页粗
                for (c in 0..slots) {
                    val global = page * slots + c
                    val isPage = global % bits == 0
                    val color = when {
                        isPage -> pageLine
                        global % 4 == 0 -> beat
                        else -> weak
                    }
                    drawLine(color, Offset(lw + c * cw, rh), Offset(lw + c * cw, size.height),
                        if (isPage) 1.6f else 1f)
                }
                // A/B、B/C 分组分隔线
                for (r in intArrayOf(5, 10)) {
                    drawLine(Color(0x33FFFFFF), Offset(lw, rh + r * ch), Offset(size.width, rh + r * ch), 1.4f)
                }

                // 音符
                for (n in notes) {
                    val s = (n.time.toFloat() / slotMs).toInt() - page * slots
                    if (s !in 0 until slots) continue
                    val row = 14 - n.key
                    val x = lw + s * cw + 1.5f
                    val y = rh + row * ch + 2f
                    // 显式时长跨格显示；没写时长就按一格画。
                    val durSlots = if (n.durationMs > 0) {
                        max(1, ((n.durationMs + slotMs - 1) / slotMs))
                    } else 1
                    val w = max(2f, cw * durSlots - 3f)
                    val h = max(2f, ch - 4f)
                    drawRoundRect(
                        color = roleColor(n.layer),
                        topLeft = Offset(x, y),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(min(w, h) / 3f),
                    )
                    if (n.time == state.selectedTime && n.key == state.selectedKey) {
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(x, y),
                            size = Size(w, h),
                            cornerRadius = CornerRadius(min(w, h) / 3f),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.8f),
                        )
                    }
                }

                // 播放头
                if (state.playing) {
                    val ps = (state.position.toFloat() / slotMs).toInt() - page * slots
                    if (ps in 0..slots) {
                        drawLine(ACCENT, Offset(lw + ps * cw, rh), Offset(lw + ps * cw, size.height), 2.5f)
                    }
                }

                // 左侧音名列：只有音名（C4..C6），八度之间画分隔线
                drawRect(colors.surfaceVariant, Offset(0f, 0f), Size(lw, size.height))
                labelPaint.textAlign = android.graphics.Paint.Align.CENTER
                labelPaint.textSize = 10.sp.toPx()
                for (row in 0..14) {
                    val key = 14 - row
                    val cy = rh + row * ch + ch / 2f + labelPaint.textSize / 3f
                    // 每个八度的 C 用强调色，其余用普通色
                    labelPaint.color = (if (key == 7 || key == 14) colors.primary else colors.onSurface).toArgb()
                    drawContext.canvas.nativeCanvas.drawText(
                        com.skyfire.piano.editor.core.noteName(key), lw / 2f, cy, labelPaint,
                    )
                }
                // 八度分隔：B4|C5、B5|C6 两条线
                for (row in intArrayOf(7, 14)) {
                    drawLine(Color(0x40FFFFFF), Offset(0f, rh + row * ch), Offset(size.width, rh + row * ch), 1.2f)
                }
                drawLine(pageLine, Offset(lw - 1f, 0f), Offset(lw - 1f, size.height), 1f)

                // 顶部标尺两行：
                //   上排 = 每列的格号（页首标 P1/P2…）
                //   下排 = 这一列要按的琴键（最多两个，用 / 连；三个以上显示「N键」）
                drawRect(colors.surfaceVariant, Offset(lw, 0f), Size(gw, rh))

                // 光标列：整列淡淡铺一层，标尺格里也标出来
                val curSlot = state.cursor - page * slots
                if (curSlot in 0 until slots) {
                    drawRect(
                        colors.primary.copy(alpha = 0.10f),
                        Offset(lw + curSlot * cw, rh),
                        Size(cw, size.height - rh),
                    )
                    drawRect(
                        colors.primary.copy(alpha = 0.22f),
                        Offset(lw + curSlot * cw, 0f),
                        Size(cw, rh),
                    )
                }

                // 每列有哪些键
                val keysInSlot = HashMap<Int, MutableList<Int>>()
                for (n in notes) {
                    val s = (n.time.toFloat() / slotMs).toInt() - page * slots
                    if (s in 0 until slots) keysInSlot.getOrPut(s) { ArrayList() }.add(n.key)
                }

                val numSize = 8.5f.sp.toPx()
                val keySize = 7f.sp.toPx()
                // 列太窄就隔几列标一次（列号），键名只标有音的
                var step = 1
                while (cw * step < 16f && step < 64) step *= 2
                val numY = rh - 17.dp.toPx()
                val keyY = rh - 4.dp.toPx()
                for (c in 0 until slots) {
                    val global = page * slots + c
                    val isPage = global % bits == 0
                    val cx = lw + c * cw + cw / 2f
                    val nc = drawContext.canvas.nativeCanvas

                    // 上排：格号
                    if (isPage || global % step == 0) {
                        rulerPaint.textAlign = android.graphics.Paint.Align.CENTER
                        rulerPaint.textSize = numSize
                        rulerPaint.color = (if (isPage) colors.primary else dim).toArgb()
                        val label = if (isPage) "P${global / bits + 1}" else "${global + 1}"
                        nc.drawText(label, cx, numY, rulerPaint)
                    }

                    // 下排：这一列按哪些键
                    val ks = keysInSlot[c]
                    if (!ks.isNullOrEmpty()) {
                        rulerPaint.textAlign = android.graphics.Paint.Align.CENTER
                        rulerPaint.textSize = keySize
                        rulerPaint.color = colors.primary.toArgb()
                        val text = when {
                            ks.size >= 3 -> com.skyfire.piano.i18n.I18n.tr("${ks.size} 键")
                            else -> ks.sortedDescending()
                                .joinToString("/") { com.skyfire.piano.editor.core.noteName(it) }
                        }
                        nc.drawText(text, cx, keyY, rulerPaint)
                    }

                    // 每列一根细刻度线，页首用强调色
                    if (isPage || global % 4 == 0) {
                        drawLine(
                            if (isPage) colors.primary else beat,
                            Offset(lw + c * cw, rh - 8.dp.toPx()),
                            Offset(lw + c * cw, rh),
                            if (isPage) 1.4f else 1f,
                        )
                    }
                }

                // 光标列的竖线用强调色画实
                if (curSlot in 0 until slots) {
                    drawLine(
                        colors.primary.copy(alpha = 0.9f),
                        Offset(lw + (curSlot + 0.5f) * cw, rh),
                        Offset(lw + (curSlot + 0.5f) * cw, size.height),
                        1.6f,
                    )
                }
                drawLine(pageLine, Offset(lw, rh - 1f), Offset(size.width, rh - 1f), 1f)
            }
        }
    }
}

/** 15 键录入：点一下就把音写到当前格，同格连点 = 和弦 */
@Composable
internal fun Scrubber(state: EditorState, modifier: Modifier) {
    val colors = MiuixTheme.colorScheme
    val rev = state.rev
    val total = state.totalSlots()
    val cur = if (rev >= 0) state.cursor.coerceIn(0, total - 1) else 0
    val perPage = state.slotsPerPage
    Box(modifier.height(26.dp)) {
        Canvas(
            Modifier
                .fillMaxSize()
                // 进度条横向拖动和边缘返回是同一方向：声明给系统手势的排除区，
                // 避免从最左/最右起手时被系统当成返回；同时消费事件，别让 NavDisplay 的 swipeDismiss 接管。
                .systemGestureExclusion()
                .pointerInput(total, perPage) {
                    fun pick(x: Float) {
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val p = (x / w).coerceIn(0f, 1f)
                        state.seek((p * (total - 1)).roundToInt())
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        pick(down.position.x)
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.pressed } ?: break
                            c.consume()
                            pick(c.position.x)
                        }
                    }
                },
        ) {
            val w = size.width
            val cy = size.height / 2f
            val th = 6.dp.toPx()
            val prog = if (total <= 1) 0f else cur.toFloat() / (total - 1)
            drawRoundRect(
                colors.surfaceVariant, Offset(0f, cy - th / 2), Size(w, th), CornerRadius(th / 2),
            )
            if (prog > 0f) {
                drawRoundRect(
                    colors.primary, Offset(0f, cy - th / 2), Size(w * prog, th), CornerRadius(th / 2),
                )
            }
            // 每页一个刻度
            val pages = (total + perPage - 1) / perPage
            for (i in 1 until pages) {
                val x = w * (i * perPage).toFloat() / total
                drawLine(Color(0x33000000), Offset(x, cy - th * 1.2f), Offset(x, cy + th * 1.2f), 1.4f)
            }
            val tx = (w * prog).coerceIn(7.dp.toPx(), w - 7.dp.toPx())
            drawCircle(colors.primary, 8.dp.toPx(), Offset(tx, cy))
            drawCircle(colors.surface, 4.dp.toPx(), Offset(tx, cy))
        }
    }
}

