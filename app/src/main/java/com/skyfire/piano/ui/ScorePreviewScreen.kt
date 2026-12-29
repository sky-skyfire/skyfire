package com.skyfire.piano.ui

import com.skyfire.piano.ui.overlay.formatMs
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.Sheet
import com.skyfire.piano.core.sheet.SheetParser
import com.skyfire.piano.core.sheet.TextDecode
import com.skyfire.piano.core.sheet.VoiceRole
import com.skyfire.piano.data.InstrumentStore
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.data.SongInfo
import com.skyfire.piano.editor.audio.Sampler
import com.skyfire.piano.i18n.I18n
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.Slider
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.kit.tapHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val PREVIEW_MELODY = Color(0xFF5AC8FA)
private val PREVIEW_HARMONY = Color(0xFF34C759)
private val PREVIEW_ACCOMP = Color(0xFFFFB340)
private val PREVIEW_ACCENT = Color(0xFF5AC8FA)
private const val PREVIEW_WINDOW_MS = 6_000L
/** 光阵网格占卡片下方的比例上限；实际值按卡片宽高比与行数自动收窄。 */
private const val PREVIEW_GRID_TOP_LANDSCAPE = 0.56f

/**
 * 光阵上方下落区的比例。
 *
 * 竖屏固定 0.66 在长屏上会留下半张卡片高的大空白；这里按卡片的宽高比和键位行数
 * 自动调整：卡片越修长，上方留白占比越小；横屏仍沿用原来的 0.56。
 */
internal fun previewGridTopFraction(width: Float, height: Float, rows: Int): Float {
    if (width <= 0f || height <= 0f) return PREVIEW_GRID_TOP_LANDSCAPE
    if (width >= height) return PREVIEW_GRID_TOP_LANDSCAPE
    val aspect = (height / width).coerceIn(0.8f, 2.4f)
    val rowBias = (rows.coerceAtLeast(2) - 2) * 0.02f
    return (0.68f - aspect * 0.20f - rowBias).coerceIn(0.38f, 0.56f)
}

private fun previewRoleColor(role: Int): Color = when (role) {
    VoiceRole.ACCOMPANIMENT -> PREVIEW_ACCOMP
    VoiceRole.HARMONY -> PREVIEW_HARMONY
    else -> PREVIEW_MELODY
}

private fun previewRoleLabel(role: Int): String = I18n.tr(
    when (role) {
        VoiceRole.ACCOMPANIMENT -> "伴奏"
        VoiceRole.HARMONY -> "和声"
        else -> "主旋律"
    }
)

private fun keyLabel(key: Int, keyCount: Int): String =
    if (keyCount <= 21) {
        val names = arrayOf("C", "D", "E", "F", "G", "A", "B")
        val k = key.coerceAtLeast(0)
        "${names[k % 7]}${4 + k / 7}"
    } else {
        "K${key + 1}"
    }

private fun rolePriority(role: Int): Int = when (role) {
    VoiceRole.MELODY -> 3
    VoiceRole.HARMONY -> 2
    VoiceRole.ACCOMPANIMENT -> 1
    else -> 0
}

/**
 * 只读谱面预览：横向时间轴 + 15 键行，按声部着色。
 *
 * 这不是小邓那套 1744 行的自绘谱面 View；它只复用本项目编辑器钢琴卷帘的
 * 「时间 × 键位」画法，用 Compose Canvas 画一个只读窗口，配色/圆角/字体都走主题。
 * 支持播放/暂停、拖动进度、点击画布跳转，以及主旋律/和声/伴奏三档显隐。
 */
@Composable
fun ScorePreviewScreen(
    song: SongInfo,
    keyRows: KeyRows,
    keyCount: Int,
    cols: Int,
    outOfRange: String = com.skyfire.piano.core.sheet.OutOfRangeMode.FOLD,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val colors = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var showMelody by remember { mutableStateOf(true) }
    var showHarmony by remember { mutableStateOf(true) }
    var showAccompaniment by remember { mutableStateOf(true) }
    /** 0=光阵（键位网格+下落），1=卷帘（横向时间轴），2=五线谱，3=简谱 */
    var viewMode by remember { mutableIntStateOf(0) }

    val sampler = remember { Sampler(InstrumentStore.loader(ctx)) }
    var playing by remember { mutableStateOf(false) }
    var posMs by remember { mutableLongStateOf(0L) }
    var dragMs by remember { mutableStateOf<Float?>(null) }
    val prefs = remember { Prefs.get(ctx) }
    val instruments = remember { InstrumentStore.all(ctx).ifEmpty { listOf("Piano") } }
    // 和单曲页试听共用 Prefs.instrument：外面换完再进预览，声音保持一致；
    // 当前设备没有这套采样时回退内置 Piano。
    var instrument by remember {
        val saved = prefs.instrument
        mutableStateOf(
            if (instruments.contains(saved)) saved
            else if (instruments.contains("Piano")) "Piano"
            else instruments.first()
        )
    }
    var askInstrument by remember { mutableStateOf(false) }

    fun visibleNotes(s: Sheet): List<com.skyfire.piano.core.sheet.Note> =
        s.notes.filter {
            when (it.role) {
                VoiceRole.MELODY -> showMelody
                VoiceRole.HARMONY -> showHarmony
                else -> showAccompaniment
            }
        }

    fun editorSheet(s: Sheet): com.skyfire.piano.editor.core.Sheet {
        val notes = visibleNotes(s).map {
            com.skyfire.piano.editor.core.Note(
                time = it.timeMs.toInt(),
                key = it.key,
                layer = 1,
                durationMs = it.durationMs,
            )
        }
        return com.skyfire.piano.editor.core.Sheet(
            name = s.title,
            bpm = s.bpm.roundToInt().coerceIn(20, 400),
            notes = notes.toMutableList(),
            instrument = instrument,
        )
    }

    fun startAudio(s: Sheet, fromMs: Int) {
        playing = true
        val es = editorSheet(s)
        val start = fromMs.coerceIn(0, max(0, es.durationMs()))
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    sampler.setInstrument(instrument)
                    sampler.play(es, instrument, start)
                }
            }.onFailure {
                playing = false
                error = it.message
            }
        }
    }

    LaunchedEffect(song.path, keyRows, keyCount, cols, outOfRange) {
        val parsed = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = File(song.path).readBytes()
                val raw = SheetParser.parse(
                    TextDecode.decode(bytes).text,
                    keyRows,
                    title = song.displayName,
                    path = song.path,
                    keyCount = 32,
                    cols = cols,
                )
                raw.fitToKeys(keyCount, cols, outOfRange)
            }
        }
        parsed.onSuccess { sheet = it }.onFailure { error = it.message ?: "解析失败" }
    }

    LaunchedEffect(playing) {
        while (playing) {
            posMs = sampler.positionMs.toLong()
            if (!sampler.isPlaying) playing = false
            delay(40)
        }
    }

    DisposableEffect(Unit) {
        onDispose { sampler.stop() }
    }

    // 拖动停止 260ms 再跳，避免每拖一格都重建 AudioTrack。
    LaunchedEffect(dragMs) {
        val d = dragMs ?: return@LaunchedEffect
        delay(260)
        val at = d.toLong()
        posMs = at
        val s = sheet
        if (playing && s != null) startAudio(s, at.toInt())
        dragMs = null
    }

    fun toggleRole(role: Int) {
        when (role) {
            VoiceRole.MELODY -> showMelody = !showMelody
            VoiceRole.HARMONY -> showHarmony = !showHarmony
            else -> showAccompaniment = !showAccompaniment
        }
        // 显隐变了就停一下，避免画面上看到的和听到的不一致
        if (playing) {
            sampler.stop()
            playing = false
        }
    }

    val s = sheet
    val total = s?.durationMs?.coerceAtLeast(1) ?: 1
    val shown = (dragMs ?: posMs.toFloat()).coerceIn(0f, total.toFloat())
    val activeKeys = s?.let { sh ->
        visibleNotes(sh).filter { shown >= it.timeMs && shown < it.timeMs + noteDrawDuration(it) }
            .map { it.key }.distinct().sortedDescending()
    }.orEmpty()

    val headerCollapse = remember { mutableFloatStateOf(0f) }
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            // 页面在 NavDisplay 里，状态栏由外层 Scaffold 处理；底栏自己吃导航栏 inset。
            .statusBarsPadding(),
    ) {
        com.skyfire.piano.ui.components.TabHeader(
            title = song.displayName,
            subtitle = "BPM ${s?.bpm?.roundToInt() ?: 0} · ${s?.noteCount ?: 0} 音符 · ${formatMs(total)}",
            collapse = headerCollapse,
            compact = true,
            onBack = onBack,
        )

        // 顶部标题固定，下面整块可上下滚动：小屏/横屏也能摸到播放条；
        // 卡片高度按当前可用空间算，短屏保留最小 220dp，不把键位压没。
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val cardHeight = (maxHeight - 150.dp).coerceAtLeast(220.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ModeChip("光阵", active = viewMode == 0) { viewMode = 0 }
                    ModeChip("卷帘", active = viewMode == 1) { viewMode = 1 }
                    Spacer(Modifier.weight(1f))
                    com.skyfire.piano.ui.components.GhostPill(
                        text = InstrumentStore.display(instrument),
                        modifier = Modifier.width(120.dp),
                        onClick = { askInstrument = true },
                    )
                    val sh = s
                    if (sh != null && sh.folded > 0) {
                        Text(
                            "折叠 ${sh.folded}",
                            fontSize = 10.sp,
                            color = PREVIEW_ACCOMP,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RoleChip(
                        label = previewRoleLabel(VoiceRole.MELODY),
                        color = PREVIEW_MELODY,
                        checked = showMelody,
                        onClick = { toggleRole(VoiceRole.MELODY) },
                    )
                    RoleChip(
                        label = previewRoleLabel(VoiceRole.HARMONY),
                        color = PREVIEW_HARMONY,
                        checked = showHarmony,
                        onClick = { toggleRole(VoiceRole.HARMONY) },
                    )
                    RoleChip(
                        label = previewRoleLabel(VoiceRole.ACCOMPANIMENT),
                        color = PREVIEW_ACCOMP,
                        checked = showAccompaniment,
                        onClick = { toggleRole(VoiceRole.ACCOMPANIMENT) },
                    )
                    ModeChip("五线谱", active = viewMode == 2) { viewMode = 2 }
                    ModeChip("简谱", active = viewMode == 3) { viewMode = 3 }
                }

                Spacer(Modifier.height(10.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(cardHeight),
                    cornerRadius = 18.dp,
                    insideMargin = PaddingValues(8.dp),
                    colors = CardDefaults.defaultColors(color = colors.surface),
                ) {
                    if (s == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                error ?: "正在解析谱面…",
                                fontSize = 12.sp,
                                color = if (error == null) colors.onSurfaceVariantSummary else colors.error,
                            )
                        }
                    } else {
                        when (viewMode) {
                            0 -> KeyGridPreviewCanvas(
                                sheet = s,
                                notes = visibleNotes(s),
                                keyCount = s.keyCount,
                                cols = s.cols,
                                positionMs = shown.toLong(),
                                onSeek = { at ->
                                    posMs = at
                                    if (playing) startAudio(s, at.toInt())
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                            1 -> ScorePreviewCanvas(
                                sheet = s,
                                notes = visibleNotes(s),
                                keyCount = s.keyCount,
                                positionMs = shown.toLong(),
                                playing = playing,
                                onSeek = { at ->
                                    posMs = at
                                    if (playing) startAudio(s, at.toInt())
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                            2 -> NotationScoreView(
                                notes = visibleNotes(s),
                                bpm = s.bpm.toFloat(),
                                positionMs = shown.toLong(),
                                staff = true,
                                playing = playing,
                                modifier = Modifier.fillMaxSize(),
                            )
                            else -> NotationScoreView(
                                notes = visibleNotes(s),
                                bpm = s.bpm.toFloat(),
                                positionMs = shown.toLong(),
                                staff = false,
                                playing = playing,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("当前按键", fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (activeKeys.isEmpty()) "—"
                        else activeKeys.joinToString(" / ") { keyLabel(it, s?.keyCount ?: keyCount) },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.primary,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        // 标准二级页的固定底栏：播放/进度用 COUI 组件，不跟正文一起滚。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.background.copy(alpha = 0.96f))
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrimaryPill(
                text = if (playing) "暂停" else "播放",
                modifier = Modifier.width(88.dp),
                enabled = s != null && s.notes.isNotEmpty(),
                onClick = {
                    val sh = s ?: return@PrimaryPill
                    if (playing) {
                        sampler.stop()
                        playing = false
                    } else {
                        startAudio(sh, posMs.toInt())
                    }
                },
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Slider(
                    value = shown,
                    onValueChange = { dragMs = it },
                    onValueChangeFinished = { /* dragMs 的 LaunchedEffect 负责跳转 */ },
                    valueRange = 0f..total.toFloat(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "${formatMs(shown.toLong())} / ${formatMs(total)}",
                    fontSize = 10.sp,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }
    }

    if (askInstrument) {
        com.skyfire.piano.ui.kit.WindowDialog(
            show = true,
            title = "选音色",
            summary = "共 ${instruments.size} 套 · 和单曲页共用",
            onDismissRequest = { askInstrument = false },
        ) {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                instruments.forEach { name ->
                    com.skyfire.piano.ui.components.GhostPill(
                        text = if (name == instrument) {
                            "${InstrumentStore.display(name)} ✓"
                        } else {
                            InstrumentStore.display(name)
                        },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        onClick = {
                            instrument = name
                            prefs.instrument = name
                            askInstrument = false
                            if (playing) {
                                sheet?.let { current -> startAudio(current, posMs.toInt()) }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeChip(text: String, active: Boolean, onClick: () -> Unit) {
    val colors = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) colors.primary else colors.surfaceVariant)
            .tapHaptic(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            fontSize = 11.sp,
            color = if (active) colors.onPrimary else colors.onSurface,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

@Composable
private fun RoleChip(label: String, color: Color, checked: Boolean, onClick: () -> Unit) {
    val colors = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (checked) color.copy(alpha = 0.22f) else colors.surfaceVariant)
            .tapHaptic(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (checked) color else colors.onSurfaceVariantSummary),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                label,
                fontSize = 11.sp,
                color = if (checked) colors.onSurface else colors.onSurfaceSecondary,
                fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
            )
        }
    }
}

/**
 * 光阵：底部按真实键位排成 rows × cols 的琴键格子，音符从格子上方往对应键落。
 * 当前按下的键整格高亮，正在逼近的音符用同色小块表示；点键位可跳到该键的下一个音。
 */
@Composable
private fun KeyGridPreviewCanvas(
    sheet: Sheet,
    notes: List<com.skyfire.piano.core.sheet.Note>,
    keyCount: Int,
    cols: Int,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
    val labelPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val colsSafe = cols.coerceAtLeast(1)
    val rows = ((keyCount + colsSafe - 1) / colsSafe).coerceAtLeast(1)
    val lookahead = 1_800L
    val gridCount = min(keyCount, rows * colsSafe)

    Box(modifier.fillMaxSize()) {
        val labelW = 36.dp
        val topH = 22.dp
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(sheet, positionMs, keyCount, colsSafe) {
                    detectTapGestures { offset ->
                        val lwPx = labelW.toPx()
                        val topPx = topH.toPx()
                        val minTop = topPx + 80.dp.toPx()
                        val maxTop = (size.height - rows * 30.dp.toPx()).coerceAtLeast(minTop)
                        val gridTop = (size.height * previewGridTopFraction(size.width.toFloat(), size.height.toFloat(), rows))
                            .coerceIn(minTop, maxTop)
                        val gw = (size.width - lwPx).coerceAtLeast(1f)
                        val gh = (size.height - gridTop).coerceAtLeast(1f)
                        val cw = gw / colsSafe
                        val rh = gh / rows
                        if (offset.x < lwPx || offset.y < topPx) return@detectTapGestures
                        val col = ((offset.x - lwPx) / cw).toInt().coerceIn(0, colsSafe - 1)
                        val rowTop = ((offset.y - gridTop) / rh).toInt().coerceIn(0, rows - 1)
                        val rowBottom = rows - 1 - rowTop
                        val key = rowBottom * colsSafe + col
                        if (key !in 0 until gridCount) return@detectTapGestures
                        val next = notes.filter { it.key == key && it.timeMs >= positionMs }
                            .minByOrNull { it.timeMs } ?: return@detectTapGestures
                        onSeek(next.timeMs)
                    }
                },
        ) {
            val lw = labelW.toPx()
            val th = topH.toPx()
            val minTop = th + 80.dp.toPx()
            val maxTop = (size.height - rows * 30.dp.toPx()).coerceAtLeast(minTop)
            val gridTop = (size.height * previewGridTopFraction(size.width, size.height, rows))
                .coerceIn(minTop, maxTop)
            val gw = (size.width - lw).coerceAtLeast(1f)
            val gh = (size.height - gridTop).coerceAtLeast(1f)
            val cw = gw / colsSafe
            val rh = gh / rows
            val cellInset = 2.5.dp.toPx()

            // 顶部下落区：淡淡铺一层
            drawRect(Color(0x06FFFFFF), Offset(lw, th), Size(gw, gridTop - th))

            // 键位格子
            for (key in 0 until gridCount) {
                val col = key % colsSafe
                val rowBottom = key / colsSafe
                val rowTop = rows - 1 - rowBottom
                val x = lw + col * cw + cellInset
                val y = gridTop + rowTop * rh + cellInset
                val w = (cw - cellInset * 2).coerceAtLeast(1f)
                val h = (rh - cellInset * 2).coerceAtLeast(1f)
                val active = notes
                    .filter { it.key == key && positionMs >= it.timeMs && positionMs < it.timeMs + noteDrawDuration(it) }
                    .maxByOrNull { rolePriority(it.role) }
                drawRoundRect(
                    color = if (active != null) previewRoleColor(active.role).copy(alpha = 0.9f) else colors.surfaceVariant,
                    topLeft = Offset(x, y),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(min(w, h) / 4f),
                )
                drawRoundRect(
                    color = if (active != null) Color.White.copy(alpha = 0.55f) else colors.outline.copy(alpha = 0.18f),
                    topLeft = Offset(x, y),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(min(w, h) / 4f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = if (active != null) 1.6f else 1f),
                )
                labelPaint.textAlign = android.graphics.Paint.Align.CENTER
                labelPaint.textSize = 10.sp.toPx()
                labelPaint.color = if (active != null) Color.White.toArgb() else colors.onSurfaceSecondary.toArgb()
                drawContext.canvas.nativeCanvas.drawText(
                    keyLabel(key, keyCount),
                    x + w / 2f,
                    y + h / 2f + labelPaint.textSize / 3f,
                    labelPaint,
                )
            }

            // 列号 / 行名
            labelPaint.textAlign = android.graphics.Paint.Align.CENTER
            labelPaint.textSize = 9.sp.toPx()
            for (c in 0 until colsSafe) {
                labelPaint.color = colors.onSurfaceVariantSummary.toArgb()
                drawContext.canvas.nativeCanvas.drawText(
                    "${c + 1}",
                    lw + c * cw + cw / 2f,
                    gridTop - 7.dp.toPx(),
                    labelPaint,
                )
            }
            for (r in 0 until rows) {
                val label = I18n.tr(
                    when {
                        rows == 3 && r == 0 -> "高"
                        rows == 3 && r == 1 -> "中音"
                        rows == 3 && r == 2 -> "低"
                        r == 0 -> "高"
                        r == rows - 1 -> "低"
                        else -> "${rows - r}"
                    },
                )
                labelPaint.color = colors.onSurfaceSecondary.toArgb()
                drawContext.canvas.nativeCanvas.drawText(
                    label,
                    lw / 2f,
                    gridTop + r * rh + rh / 2f + labelPaint.textSize / 3f,
                    labelPaint,
                )
            }

            // 车道线：让“音符从键位上方落下来”这件事一眼能看出来。
            val laneKeys = notes.asSequence()
                .filter { it.key in 0 until gridCount && it.timeMs + noteDrawDuration(it) >= positionMs && it.timeMs <= positionMs + lookahead }
                .map { it.key }
                .distinct()
            for (key in laneKeys) {
                val col = key % colsSafe
                val rowBottom = key / colsSafe
                val rowTop = rows - 1 - rowBottom
                val cellX = lw + col * cw
                val laneCenter = cellX + cw * (0.5f + (rowTop - (rows - 1) / 2f) * 0.18f)
                val cellTop = gridTop + rowTop * rh
                val role = notes.firstOrNull { it.key == key }?.role ?: VoiceRole.MELODY
                drawLine(
                    previewRoleColor(role).copy(alpha = 0.13f),
                    Offset(laneCenter, th),
                    Offset(laneCenter, cellTop),
                    1.5.dp.toPx(),
                )
            }

            // 下落中的音符：每个键一条细车道，按行在列内轻微错开，避免三行同列完全重叠。
            for (n in notes) {
                if (n.key !in 0 until gridCount) continue
                val dur = noteDrawDuration(n)
                if (n.timeMs + dur < positionMs) continue
                if (n.timeMs > positionMs + lookahead) continue
                val col = n.key % colsSafe
                val rowBottom = n.key / colsSafe
                val rowTop = rows - 1 - rowBottom
                val cellX = lw + col * cw
                val laneCenter = cellX + cw * (0.5f + (rowTop - (rows - 1) / 2f) * 0.18f)
                val laneW = (cw * 0.24f).coerceIn(10.dp.toPx(), 22.dp.toPx())
                val cellTop = gridTop + rowTop * rh
                val t = ((n.timeMs - positionMs).toFloat() / lookahead).coerceIn(0f, 1f)
                val blockH = (rh * 0.32f).coerceIn(16.dp.toPx(), 30.dp.toPx())
                val y = (th + (cellTop - th) * t - blockH).coerceAtLeast(th)
                val alpha = if (n.timeMs <= positionMs) 1f else 0.5f + 0.5f * (1f - t)
                drawRoundRect(
                    color = previewRoleColor(n.role).copy(alpha = alpha),
                    topLeft = Offset(laneCenter - laneW / 2f, y),
                    size = Size(laneW, blockH),
                    cornerRadius = CornerRadius(laneW / 3f),
                )
                if (n.timeMs - positionMs in 0..120) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.75f),
                        topLeft = Offset(laneCenter - laneW / 2f, y),
                        size = Size(laneW, blockH),
                        cornerRadius = CornerRadius(laneW / 3f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.4f),
                    )
                }
            }

            // 命中线
            drawLine(
                PREVIEW_ACCENT.copy(alpha = 0.55f),
                Offset(lw, gridTop),
                Offset(size.width, gridTop),
                1.6f,
            )
        }
    }
}

@Composable
private fun ScorePreviewCanvas(
    sheet: Sheet,
    notes: List<com.skyfire.piano.core.sheet.Note>,
    keyCount: Int,
    positionMs: Long,
    playing: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
    val labelPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val beatMs = (60_000.0 / sheet.bpm.coerceAtLeast(1.0)).coerceAtLeast(40.0)
    val total = sheet.durationMs.coerceAtLeast(1L)
    val window = min(PREVIEW_WINDOW_MS, max(3_000L, total))
    val scroll = if (total <= window) 0L else (positionMs - (window * 0.35).toLong())
        .coerceIn(0L, total - window)
    val rows = keyCount.coerceAtLeast(1)

    Box(modifier) {
        Box(Modifier.fillMaxSize()) {
            val labelW = 42.dp
            val rulerH = 24.dp
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(sheet, window, scroll, total) {
                        detectTapGestures { offset ->
                            val lw = labelW.toPx()
                            val gw = (size.width - lw).coerceAtLeast(1f)
                            if (offset.x < lw) return@detectTapGestures
                            val t = scroll + ((offset.x - lw) / gw * window).toLong()
                            onSeek(t.coerceIn(0L, total))
                        }
                    },
            ) {
                val lw = labelW.toPx()
                val rh = rulerH.toPx()
                val gw = (size.width - lw).coerceAtLeast(1f)
                val gh = (size.height - rh).coerceAtLeast(1f)
                val rowH = gh / rows
                val weak = Color(0x12FFFFFF)
                val beatLine = Color(0x22FFFFFF)
                val barLine = Color(0x44FFFFFF)

                // 行底色/分隔线
                for (r in 0 until rows) {
                    if (r % 2 == 1) {
                        drawRect(Color(0x08FFFFFF), Offset(lw, rh + r * rowH), Size(gw, rowH))
                    }
                }
                for (r in 0..rows) {
                    drawLine(weak, Offset(lw, rh + r * rowH), Offset(size.width, rh + r * rowH), 1f)
                }

                // 拍线 / 小节线
                val firstBeat = (scroll / beatMs).toLong() * beatMs.toLong()
                var t = firstBeat
                while (t <= scroll + window) {
                    val x = lw + ((t - scroll).toDouble() / window * gw).toFloat()
                    val isBar = ((t / beatMs).roundToInt() % 4) == 0
                    drawLine(
                        if (isBar) barLine else beatLine,
                        Offset(x, rh),
                        Offset(x, size.height),
                        if (isBar) 1.4f else 1f,
                    )
                    t += beatMs.toLong()
                }

                // 当前时间附近的键行淡高亮
                for (n in notes) {
                    val end = n.timeMs + noteDrawDuration(n)
                    if (positionMs < n.timeMs || positionMs >= end) continue
                    val row = (rows - 1) - n.key.coerceIn(0, rows - 1)
                    drawRect(
                        previewRoleColor(n.role).copy(alpha = 0.10f),
                        Offset(lw, rh + row * rowH),
                        Size(gw, rowH),
                    )
                }

                // 音符块
                for (n in notes) {
                    val drawDur = noteDrawDuration(n)
                    val end = n.timeMs + drawDur
                    if (end < scroll || n.timeMs > scroll + window) continue
                    val x = lw + ((n.timeMs - scroll).toDouble() / window * gw).toFloat()
                    val row = (rows - 1) - n.key.coerceIn(0, rows - 1)
                    val y = rh + row * rowH + 2f
                    val w = max(3.dp.toPx(), (drawDur.toDouble() / window * gw).toFloat())
                    val h = max(3.dp.toPx(), rowH - 4f)
                    val active = positionMs >= n.timeMs && positionMs < end
                    drawRoundRect(
                        color = previewRoleColor(n.role).copy(alpha = if (active) 1f else 0.72f),
                        topLeft = Offset(x, y),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(min(w, h) / 3f),
                    )
                    if (active) {
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.9f),
                            topLeft = Offset(x, y),
                            size = Size(w, h),
                            cornerRadius = CornerRadius(min(w, h) / 3f),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f),
                        )
                    }
                }

                // 播放头
                val px = lw + ((positionMs - scroll).toDouble() / window * gw).toFloat()
                if (px in lw..size.width) {
                    drawLine(PREVIEW_ACCENT, Offset(px, rh), Offset(px, size.height), 2f)
                    drawCircle(PREVIEW_ACCENT, 3.5.dp.toPx(), Offset(px, rh))
                }

                // 左侧键名
                drawRect(colors.surfaceVariant, Offset(0f, 0f), Size(lw, size.height))
                labelPaint.textAlign = android.graphics.Paint.Align.CENTER
                labelPaint.textSize = 9.sp.toPx()
                for (r in 0 until rows) {
                    val key = (rows - 1) - r
                    labelPaint.color = (if (key == 7 || key == 14) colors.primary else colors.onSurfaceSecondary).toArgb()
                    drawContext.canvas.nativeCanvas.drawText(
                        keyLabel(key, keyCount),
                        lw / 2f,
                        rh + r * rowH + rowH / 2f + labelPaint.textSize / 3f,
                        labelPaint,
                    )
                }
                drawLine(Color(0x30FFFFFF), Offset(lw - 1f, 0f), Offset(lw - 1f, size.height), 1f)

                // 顶部标尺：拍号
                drawRect(colors.surfaceVariant, Offset(lw, 0f), Size(gw, rh))
                labelPaint.textAlign = android.graphics.Paint.Align.CENTER
                labelPaint.textSize = 8.5.sp.toPx()
                var tb = firstBeat
                while (tb <= scroll + window) {
                    val x = lw + ((tb - scroll).toDouble() / window * gw).toFloat()
                    val beatNo = (tb / beatMs).roundToInt()
                    if (beatNo % 4 == 0) {
                        labelPaint.color = colors.primary.toArgb()
                        drawContext.canvas.nativeCanvas.drawText(
                            "${beatNo / 4 + 1}", x, rh - 8.dp.toPx(), labelPaint,
                        )
                    }
                    tb += beatMs.toLong()
                }
                drawLine(Color(0x30FFFFFF), Offset(lw, rh - 1f), Offset(size.width, rh - 1f), 1f)
            }
        }
    }
}

private fun noteDrawDuration(n: com.skyfire.piano.core.sheet.Note): Long =
    if (n.durationMs > 0) n.durationMs.toLong() else 240L
