package com.skyfire.piano.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.core.sheet.Note
import com.skyfire.piano.core.sheet.VoiceRole
import com.skyfire.piano.i18n.I18n
import com.skyfire.piano.ui.components.PrimaryPill
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToLong

/** 一行谱面：4 拍（4/4 的一小节）。整首谱按行纵向滚动。 */
internal const val SCORE_BEATS_PER_SYSTEM = 4

internal data class ScoreSystem(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val notes: List<Note>,
)

internal fun scoreBeatMs(bpm: Float): Float = 60_000f / bpm.coerceIn(20f, 400f)

internal fun scoreSystemMs(bpm: Float): Long =
    (scoreBeatMs(bpm) * SCORE_BEATS_PER_SYSTEM).roundToLong().coerceAtLeast(1L)

internal fun scoreSystemCount(notes: List<Note>, bpm: Float): Int {
    val last = notes.maxOfOrNull { it.timeMs }?.coerceAtLeast(0L) ?: 0L
    val ms = scoreSystemMs(bpm)
    return (((last + 1L) + ms - 1L) / ms).toInt().coerceAtLeast(1)
}

internal fun scoreSystemIndex(positionMs: Long, bpm: Float, count: Int): Int {
    val ms = scoreSystemMs(bpm)
    return (positionMs.coerceAtLeast(0L) / ms).toInt().coerceIn(0, (count - 1).coerceAtLeast(0))
}

/** 按 4 拍一行分桶，避免每行都全量扫音符。 */
internal fun scoreSystems(notes: List<Note>, bpm: Float): List<ScoreSystem> {
    val ms = scoreSystemMs(bpm)
    val count = scoreSystemCount(notes, bpm)
    val buckets = notes.groupBy { (it.timeMs.coerceAtLeast(0L) / ms).toInt() }
    return (0 until count).map { i ->
        val start = i.toLong() * ms
        ScoreSystem(
            index = i,
            startMs = start,
            endMs = start + ms,
            notes = buckets[i].orEmpty().sortedBy { it.timeMs },
        )
    }
}

/** key 是音阶级数（0=C），不是半音 MIDI。 */
internal fun scoreKeyStep(key: Int): Int = key.coerceAtLeast(0)

internal fun scoreNumber(key: Int): Int = key.coerceAtLeast(0) % 7 + 1

internal fun scoreOctave(key: Int): Int = 4 + key.coerceAtLeast(0) / 7

/** 简谱声部：伴奏单独一条低音行，主旋律/和声共用高音行。 */
internal fun numberedLane(note: Note): Int =
    if (note.role == VoiceRole.ACCOMPANIMENT) 1 else 0

internal fun numberedHasLower(notes: List<Note>): Boolean =
    notes.any { numberedLane(it) == 1 }

/**
 * 同一拍里的多个数字横向展开，而不是纵向上叠。
 * 返回相对拍中心的 x 偏移，保证相邻数字至少隔开 minSpacing。
 */
internal fun numberedXOffsets(
    count: Int,
    cellWidth: Float,
    minSpacing: Float,
    maxSpacing: Float,
): List<Float> {
    if (count <= 0) return emptyList()
    if (count == 1) return listOf(0f)
    val spacing = (cellWidth * 0.62f / (count - 1))
        .coerceIn(minSpacing, maxSpacing.coerceAtLeast(minSpacing))
    val start = -(count - 1) * spacing / 2f
    return List(count) { start + it * spacing }
}

/**
 * 五线谱的低音谱表：伴奏固定走低音；没有伴奏标记时按音高分成两谱表，
 * 让低音区（key < 7）落在低音谱表，避免整首谱都挤在一行。
 */
internal fun staffLane(note: Note): Int {
    if (note.role == VoiceRole.ACCOMPANIMENT) return 1
    return if (note.key.coerceAtLeast(0) < 7) 1 else 0
}

private fun scoreColor(role: Int): Color = when (role) {
    VoiceRole.ACCOMPANIMENT -> Color(0xFFE08A2E)
    VoiceRole.HARMONY -> Color(0xFF2E9E5B)
    else -> Color(0xFF2F86E0)
}

private fun activeMs(note: Note, beatMs: Float): Long =
    if (note.durationMs > 0) note.durationMs.toLong()
    else (beatMs * 0.75f).toLong().coerceAtLeast(120L)

private fun beatIndex(timeMs: Long, startMs: Long, beatMs: Float): Int =
    ((timeMs - startMs) / beatMs).toInt().coerceIn(0, SCORE_BEATS_PER_SYSTEM - 1)

private fun durationSlots(note: Note, beatMs: Float): Float =
    if (note.durationMs <= 0) 1f
    else (note.durationMs.toFloat() / beatMs).coerceAtLeast(0.01f)

/**
 * 预览里的整首谱面：五线谱/简谱都按 4 拍一行纵向排列，LazyColumn 上下滑。
 * 播放时自动跟随当前行；暂停后用户可以自己翻，底部「回到当前播放拍」可手动回跳。
 */
@Composable
internal fun NotationScoreView(
    notes: List<Note>,
    bpm: Float,
    positionMs: Long,
    staff: Boolean,
    playing: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val systems = remember(notes, bpm) { scoreSystems(notes, bpm) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val current = scoreSystemIndex(positionMs, bpm, systems.size)
    // 首次打开时定位到当前拍所在行。
    LaunchedEffect(Unit) {
        if (current > 0) listState.scrollToItem(current)
    }
    // 播放时随当前小节自动下滑；只在小节变化时触发，不在每 40ms 的位置更新里抢滚动。
    LaunchedEffect(playing, current) {
        if (playing) listState.animateScrollToItem(current)
    }

    Box(modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 58.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(systems, key = { it.index }) { system ->
                val hasLower = numberedHasLower(system.notes)
                val rowModifier = Modifier
                    .fillMaxWidth()
                    .height(
                        when {
                            staff -> 168.dp
                            hasLower -> 144.dp
                            else -> 96.dp
                        },
                    )
                if (staff) {
                    GrandStaffSystemRow(
                        system = system,
                        bpm = bpm,
                        positionMs = positionMs,
                        modifier = rowModifier,
                    )
                } else {
                    NumberedSystemRow(
                        system = system,
                        bpm = bpm,
                        positionMs = positionMs,
                        hasLower = hasLower,
                        modifier = rowModifier,
                    )
                }
            }
        }
        PrimaryPill(
            text = I18n.tr("回到当前播放拍"),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp),
            onClick = { scope.launch { listState.animateScrollToItem(current) } },
        )
    }
}

private fun DrawScope.drawSystemFrame(
    system: ScoreSystem,
    bpm: Float,
    positionMs: Long,
    top: Float,
    bottom: Float,
    left: Float,
    right: Float,
    paint: android.graphics.Paint,
    lineColor: Color,
    primary: Color,
    drawRests: Boolean,
) {
    val chartW = (right - left).coerceAtLeast(1f)
    val beatW = chartW / SCORE_BEATS_PER_SYSTEM
    val beatMs = scoreBeatMs(bpm)
    val activeBeat = if (positionMs in system.startMs until system.endMs) {
        beatIndex(positionMs, system.startMs, beatMs)
    } else -1

    if (activeBeat >= 0) {
        drawLine(
            primary.copy(alpha = 0.38f),
            Offset(left + activeBeat * beatW, top),
            Offset(left + activeBeat * beatW, bottom),
            1.4f,
        )
    }

    // 小节号放在左上，和参考图一样不挤占拍位。
    paint.textAlign = android.graphics.Paint.Align.LEFT
    paint.textSize = 10.sp.toPx()
    paint.color = lineColor.copy(alpha = 0.9f).toArgb()
    drawContext.canvas.nativeCanvas.drawText("${system.index + 1}", 3.dp.toPx(), top + 10.dp.toPx(), paint)

    for (b in 0..SCORE_BEATS_PER_SYSTEM) {
        val x = left + b * beatW
        val strong = b == 0 || b == SCORE_BEATS_PER_SYSTEM
        drawLine(
            lineColor.copy(alpha = if (strong) 0.65f else 0.26f),
            Offset(x, top),
            Offset(x, bottom),
            if (strong) 1.3f else 0.9f,
        )
    }

    if (drawRests) {
        val occupied = system.notes.map {
            beatIndex(it.timeMs, system.startMs, beatMs)
        }.toSet()
        paint.textAlign = android.graphics.Paint.Align.CENTER
        paint.textSize = 12.sp.toPx()
        paint.color = lineColor.copy(alpha = 0.55f).toArgb()
        for (b in 0 until SCORE_BEATS_PER_SYSTEM) {
            if (b !in occupied) {
                drawContext.canvas.nativeCanvas.drawText(
                    "—", left + (b + 0.5f) * beatW, (top + bottom) / 2f + 4.dp.toPx(), paint,
                )
            }
        }
    }
}

@Composable
private fun NumberedSystemRow(
    system: ScoreSystem,
    bpm: Float,
    positionMs: Long,
    hasLower: Boolean,
    modifier: Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val paint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = android.graphics.Typeface.DEFAULT
        }
    }
    Canvas(modifier) {
        val left = 20.dp.toPx()
        val right = size.width - 12.dp.toPx()
        val top = 8.dp.toPx()
        val bottom = size.height - 6.dp.toPx()
        val chartW = (right - left).coerceAtLeast(1f)
        val beatW = chartW / SCORE_BEATS_PER_SYSTEM
        val lineColor = colors.onSurface.copy(alpha = 0.56f)
        val systemMs = (system.endMs - system.startMs).coerceAtLeast(1L)

        drawSystemFrame(
            system, bpm, positionMs, top, bottom, left, right, paint, lineColor,
            colors.primary, false,
        )

        val upperCenter = if (hasLower) {
            top + (bottom - top) * 0.30f
        } else {
            top + (bottom - top) * 0.54f
        }
        val lowerCenter = top + (bottom - top) * 0.72f

        drawNumberedLane(
            notes = system.notes,
            lane = 0,
            center = upperCenter,
            beatMs = scoreBeatMs(bpm),
            startMs = system.startMs,
            systemMs = systemMs,
            left = left,
            beatW = beatW,
            paint = paint,
            lineColor = lineColor,
            positionMs = positionMs,
        )
        if (hasLower) {
            drawNumberedLane(
                notes = system.notes,
                lane = 1,
                center = lowerCenter,
                beatMs = scoreBeatMs(bpm),
                startMs = system.startMs,
                systemMs = systemMs,
                left = left,
                beatW = beatW,
                paint = paint,
                lineColor = lineColor,
                positionMs = positionMs,
            )
        }

        if (positionMs in system.startMs until system.endMs) {
            val px = left + chartW * ((positionMs - system.startMs).toFloat() / systemMs)
            drawLine(colors.primary, Offset(px, top), Offset(px, bottom), 2f)
            drawCircle(colors.primary, 3.dp.toPx(), Offset(px, top))
        }
    }
}

private fun DrawScope.drawNumberedLane(
    notes: List<Note>,
    lane: Int,
    center: Float,
    beatMs: Float,
    startMs: Long,
    systemMs: Long,
    left: Float,
    beatW: Float,
    paint: android.graphics.Paint,
    lineColor: Color,
    positionMs: Long,
) {
    val byBeat = notes
        .filter { numberedLane(it) == lane }
        .groupBy { beatIndex(it.timeMs, startMs, beatMs) }

    paint.textAlign = android.graphics.Paint.Align.CENTER
    paint.textSize = 20.sp.toPx()

    for (beat in 0 until SCORE_BEATS_PER_SYSTEM) {
        val group = byBeat[beat].orEmpty()
            .distinctBy { it.key to it.role }
            .sortedWith(compareBy<Note> { it.timeMs }.thenBy { it.key })
        val cellX = left + beat * beatW

        if (group.isEmpty()) {
            paint.color = lineColor.copy(alpha = 0.45f).toArgb()
            paint.textSize = 12.sp.toPx()
            drawContext.canvas.nativeCanvas.drawText(
                "—", cellX + beatW / 2f, center + 4.dp.toPx(), paint,
            )
            paint.textSize = 20.sp.toPx()
            continue
        }

        val offsets = numberedXOffsets(
            count = group.size,
            cellWidth = beatW,
            minSpacing = 13.dp.toPx(),
            maxSpacing = 30.dp.toPx(),
        )
        val textY = center + 7.dp.toPx()
        val xs = group.indices.map { cellX + beatW / 2f + offsets[it] }
        val shortNotes = group.map { durationSlots(it, beatMs) < 0.8f }

        group.forEachIndexed { index, note ->
            val x = xs[index]
            val color = scoreColor(note.role)
            val active = positionMs >= note.timeMs &&
                positionMs < note.timeMs + activeMs(note, beatMs)
            if (active) {
                drawRoundRect(
                    color = color.copy(alpha = 0.15f),
                    topLeft = Offset(x - 12.dp.toPx(), textY - 19.dp.toPx()),
                    size = Size(24.dp.toPx(), 30.dp.toPx()),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                )
            }

            paint.color = color.toArgb()
            paint.textSize = 20.sp.toPx()
            drawContext.canvas.nativeCanvas.drawText(
                "${scoreNumber(note.key)}", x, textY, paint,
            )

            // 八度点：中音区 4 不点，高八度点在上方、低八度在下方。
            val octave = scoreOctave(note.key)
            val dots = abs(octave - 4).coerceAtMost(3)
            val dotY = if (octave >= 4) textY - 14.dp.toPx() else textY + 9.dp.toPx()
            for (d in 0 until dots) {
                drawCircle(
                    color,
                    1.8.dp.toPx(),
                    Offset(x + (d - (dots - 1) / 2f) * 5.5.dp.toPx(), dotY),
                )
            }
        }

        // 同一拍里的短音符共用一条减时线，避免两条线互相盖住；
        // 单个短音符仍各自画线。
        if (group.size > 1 && shortNotes.all { it }) {
            drawLine(
                lineColor.copy(alpha = 0.85f),
                Offset(xs.first() - 7.dp.toPx(), textY + 5.dp.toPx()),
                Offset(xs.last() + 7.dp.toPx(), textY + 5.dp.toPx()),
                1.2f,
            )
        } else {
            group.forEachIndexed { index, note ->
                val slots = durationSlots(note, beatMs)
                val underlines = when {
                    slots < 0.4f -> 2
                    slots < 0.8f -> 1
                    else -> 0
                }
                for (u in 0 until underlines) {
                    drawLine(
                        lineColor.copy(alpha = 0.85f),
                        Offset(xs[index] - 7.dp.toPx(), textY + 5.dp.toPx() + u * 3.dp.toPx()),
                        Offset(xs[index] + 7.dp.toPx(), textY + 5.dp.toPx() + u * 3.dp.toPx()),
                        1.2f,
                    )
                }
            }
        }
    }
}

@Composable
private fun GrandStaffSystemRow(
    system: ScoreSystem,
    bpm: Float,
    positionMs: Long,
    modifier: Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val paint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL)
        }
    }
    Canvas(modifier) {
        val left = 50.dp.toPx()
        val right = size.width - 12.dp.toPx()
        val top = 8.dp.toPx()
        val bottom = size.height - 6.dp.toPx()
        val chartW = (right - left).coerceAtLeast(1f)
        val beatW = chartW / SCORE_BEATS_PER_SYSTEM
        val gap = ((bottom - top) / 24f).coerceIn(6.dp.toPx(), 8.dp.toPx())
        val trebleCenter = top + (bottom - top) * 0.27f
        val bassCenter = top + (bottom - top) * 0.73f
        val trebleTop = trebleCenter - 2 * gap
        val trebleBottom = trebleCenter + 2 * gap
        val bassTop = bassCenter - 2 * gap
        val bassBottom = bassCenter + 2 * gap
        val lineColor = colors.onSurface.copy(alpha = 0.72f)
        val strongLine = colors.onSurface.copy(alpha = 0.88f)
        val softLine = colors.onSurface.copy(alpha = 0.38f)

        // 系统号
        paint.textAlign = android.graphics.Paint.Align.LEFT
        paint.textSize = 10.sp.toPx()
        paint.color = lineColor.toArgb()
        drawContext.canvas.nativeCanvas.drawText(
            "${system.index + 1}", 3.dp.toPx(), 12.dp.toPx(), paint,
        )

        // 大谱表左侧的括号
        val braceX = 8.dp.toPx()
        val midY = (trebleTop + bassBottom) / 2f
        val brace = Path().apply {
            moveTo(braceX + 2.dp.toPx(), trebleTop)
            quadraticBezierTo(braceX - 4.dp.toPx(), trebleTop + 9.dp.toPx(), braceX + 1.dp.toPx(), midY)
            quadraticBezierTo(braceX - 4.dp.toPx(), bassBottom - 9.dp.toPx(), braceX + 2.dp.toPx(), bassBottom)
        }
        drawPath(brace, lineColor, style = Stroke(width = 1.5.dp.toPx()))

        // 谱号 + 4/4；Android 的 Noto Music 字体在 MuMu 上已确认能显示这两个谱号。
        paint.textAlign = android.graphics.Paint.Align.CENTER
        paint.textSize = 27.sp.toPx()
        paint.color = lineColor.toArgb()
        drawContext.canvas.nativeCanvas.drawText(
            "\uD834\uDD1E", 23.dp.toPx(), trebleCenter + 9.dp.toPx(), paint,
        )
        drawContext.canvas.nativeCanvas.drawText(
            "\uD834\uDD22", 23.dp.toPx(), bassCenter + 9.dp.toPx(), paint,
        )
        paint.textSize = 9.sp.toPx()
        for (center in intArrayOf(0, 1)) {
            val cy = if (center == 0) trebleCenter else bassCenter
            drawContext.canvas.nativeCanvas.drawText(
                "4", 39.dp.toPx(), cy - gap * 0.35f, paint,
            )
            drawContext.canvas.nativeCanvas.drawText(
                "4", 39.dp.toPx(), cy + gap * 0.95f, paint,
            )
        }

        // 五条线（两个谱表）
        for (step in intArrayOf(2, 4, 6, 8, 10)) {
            val dy = (step - 6) * (gap / 2f)
            drawLine(lineColor, Offset(left, trebleCenter - dy), Offset(right, trebleCenter - dy), 1.2f)
            drawLine(lineColor, Offset(left, bassCenter - dy), Offset(right, bassCenter - dy), 1.2f)
        }

        // 拍线；强拍/小节线在小节两端贯穿两个谱表，弱拍只在各自谱表内。
        for (b in 0..SCORE_BEATS_PER_SYSTEM) {
            val x = left + b * beatW
            val strong = b == 0 || b == SCORE_BEATS_PER_SYSTEM
            if (strong) {
                drawLine(strongLine, Offset(x, trebleTop), Offset(x, bassBottom), 1.5f)
            } else {
                drawLine(softLine, Offset(x, trebleTop), Offset(x, trebleBottom), 1f)
                drawLine(softLine, Offset(x, bassTop), Offset(x, bassBottom), 1f)
            }
        }

        val systemMs = (system.endMs - system.startMs).coerceAtLeast(1L)
        val beatMs = scoreBeatMs(bpm)
        if (system.notes.none { staffLane(it) == 0 }) {
            drawStaffRest(left + beatW * 0.5f, trebleCenter, lineColor)
        }
        if (system.notes.none { staffLane(it) == 1 }) {
            drawStaffRest(left + beatW * 0.5f, bassCenter, lineColor)
        }

        val byTime = system.notes
            .groupBy { it.timeMs }
            .toSortedMap()
        for ((time, group) in byTime) {
            val fraction = ((time - system.startMs).toFloat() / systemMs).coerceIn(0f, 1f)
            val x = (left + chartW * fraction).coerceIn(left + 8.dp.toPx(), right - 8.dp.toPx())
            val notesHere = group.distinctBy { it.key to it.role }
            for (note in notesHere) {
                val lane = staffLane(note)
                val center = if (lane == 0) trebleCenter else bassCenter
                val step = scoreKeyStep(note.key)
                val y = (center - (step - 6) * (gap / 2f))
                    .coerceIn(top + 12.dp.toPx(), bottom - 12.dp.toPx())
                val color = scoreColor(note.role)
                val active = positionMs >= note.timeMs &&
                    positionMs < note.timeMs + activeMs(note, beatMs)
                if (active) {
                    drawCircle(color.copy(alpha = 0.18f), 13.dp.toPx(), Offset(x, y))
                }

                if (step < 2) {
                    var s = 0
                    while (s >= step) {
                        drawLine(
                            lineColor,
                            Offset(x - 9.dp.toPx(), center - (s - 6) * (gap / 2f)),
                            Offset(x + 9.dp.toPx(), center - (s - 6) * (gap / 2f)),
                            1.1f,
                        )
                        s -= 2
                    }
                } else if (step > 10) {
                    var s = 12
                    while (s <= step) {
                        drawLine(
                            lineColor,
                            Offset(x - 9.dp.toPx(), center - (s - 6) * (gap / 2f)),
                            Offset(x + 9.dp.toPx(), center - (s - 6) * (gap / 2f)),
                            1.1f,
                        )
                        s += 2
                    }
                }

                val headW = 9.dp.toPx()
                val headH = 6.dp.toPx()
                rotate(-18f, Offset(x, y)) {
                    drawOval(color, Offset(x - headW / 2f, y - headH / 2f), Size(headW, headH))
                }
                val stemX = x + headW / 2f
                val stem = 24.dp.toPx()
                if (step < 6) {
                    drawLine(color, Offset(stemX, y), Offset(stemX, y - stem), 1.6f)
                } else {
                    drawLine(color, Offset(stemX, y), Offset(stemX, y + stem), 1.6f)
                }
            }
        }

        if (positionMs in system.startMs until system.endMs) {
            val px = left + chartW * ((positionMs - system.startMs).toFloat() / systemMs)
            drawLine(strongLine, Offset(px, top), Offset(px, trebleTop), 1f)
            drawLine(colors.primary, Offset(px, trebleTop - 4.dp.toPx()), Offset(px, bassBottom + 4.dp.toPx()), 2f)
            drawCircle(colors.primary, 3.dp.toPx(), Offset(px, trebleTop - 4.dp.toPx()))
        }
    }
}

private fun DrawScope.drawStaffRest(x: Float, center: Float, color: Color) {
    drawRoundRect(
        color = color.copy(alpha = 0.75f),
        topLeft = Offset(x - 7.dp.toPx(), center - 2.dp.toPx()),
        size = Size(14.dp.toPx(), 4.dp.toPx()),
        cornerRadius = CornerRadius(1.dp.toPx()),
    )
}
