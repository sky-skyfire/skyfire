package com.skyfire.piano.ui

import com.skyfire.piano.ui.overlay.formatMs
import com.skyfire.piano.ui.kit.Glyphs
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.data.SongInfo
import com.skyfire.piano.ui.kit.applePage
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.skyfire.piano.ui.kit.WindowDialog
import java.io.File
import kotlinx.coroutines.launch
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.skyfire.piano.ui.kit.tapHaptic

/** 单曲页：确认信息后再交给悬浮面板演奏。 */
@Composable
fun PlayerScreen(
    song: SongInfo,
    favorite: Boolean,
    keyCount: Int,
    calibrated: Boolean,
    serviceReady: Boolean,
    overlayOk: Boolean,
    busy: Boolean,
    allowFavorite: Boolean = true,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onFavorite: () -> Unit,
    onCalibrate: () -> Unit,
    onPreview: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(applePage(colors.background))
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 整块「‹ 返回」都能点：以前只有 36dp 圆钮可点，文字是死的
                Row(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .tapHaptic(role = Role.Button, onClickLabel = "返回") { onBack() }
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(16.dp)) { Glyphs.ChevronLeft(colors.onSurfaceSecondary) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("返回", fontSize = 13.sp, color = colors.onSurfaceSecondary)
                }
                Spacer(Modifier.weight(1f))
                if (allowFavorite) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceVariant)
                            .tapHaptic(role = Role.Button, onClickLabel = if (favorite) "取消收藏" else "收藏") { onFavorite() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(18.dp)) {
                            Glyphs.Star(if (favorite) colors.primary else colors.onSurfaceSecondary, favorite)
                        }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Text(
                text = song.displayName,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "BPM ${kotlin.math.round(song.bpm).toInt()} · ${song.notes} 个音 · ${formatMs(song.durationMs)}",
                fontSize = 12.sp,
                color = colors.onSurfaceVariantSummary,
            )

            Spacer(Modifier.height(16.dp))
            PreviewSection(song)

            Spacer(Modifier.height(14.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 20.dp,
                insideMargin = PaddingValues(0.dp),
                colors = CardDefaults.defaultColors(color = colors.surface),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(colors.primary.copy(alpha = 0.20f), colors.primary.copy(alpha = 0.02f))
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column {
                        Text(
                            text = if (calibrated && serviceReady) "可以开始" else "开始前还要准备",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(8.dp))
                        CheckLine("演奏服务", serviceReady)
                        CheckLine("悬浮窗权限", overlayOk)
                        CheckLine("$keyCount 键标定", calibrated)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = "开始后游戏切到前台，悬浮面板会停在上层：进度条可拖动跳转，±0.1x 调速度，点数字回到 1.0x。",
                fontSize = 11.sp,
                color = colors.onSurfaceVariantSummary,
            )

            Spacer(Modifier.height(24.dp))

            GhostPill("谱面预览", onClick = onPreview, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!calibrated) {
                    GhostPill("先标定键位", onClick = onCalibrate, modifier = Modifier.weight(1f))
                }
                PrimaryPill(
                    text = if (busy) "正在载入谱面…" else if (serviceReady && calibrated) "开始演奏" else "检查权限",
                    onClick = onPlay,
                    enabled = !busy,
                    modifier = Modifier.weight(if (calibrated) 1f else 1.2f),
                )
            }
        }
    }
}

/**
 * 详情页里的试听：选音色、播放/暂停、拖动进度。
 *
 * 用的是编辑器同一套 Sampler（AudioTrack + 采样），跟注入演奏无关，
 * 所以没标定键位、没开服务也能先听一遍。
 */
@Composable
private fun PreviewSection(song: com.skyfire.piano.data.SongInfo) {
    val ctx = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    val sampler = remember { com.skyfire.piano.editor.audio.Sampler(
        com.skyfire.piano.data.InstrumentStore.loader(ctx)
    ) }
    var instruments by remember { mutableStateOf(com.skyfire.piano.data.InstrumentStore.all(ctx)) }
    // 默认钢琴（内置那套），别按字母序落到 Bassoon 上
    var instrument by remember {
        mutableStateOf(if (instruments.contains("Piano")) "Piano" else instruments.firstOrNull() ?: "Piano")
    }
    var askInstrument by remember { mutableStateOf(false) }

    var sheet by remember { mutableStateOf<com.skyfire.piano.editor.core.Sheet?>(null) }
    var loading by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var posMs by remember { mutableIntStateOf(0) }
    var drag by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(song.path) {
        loading = true
        sheet = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val f = File(song.path)
                com.skyfire.piano.editor.core.Codec.parse(
                    com.skyfire.piano.editor.core.Codec.decodeText(f.readBytes()),
                    f.name,
                )
            }.getOrNull()
        }
        loading = false
    }

    // 播放时轮询位置；引擎自己停了就把按钮复位
    LaunchedEffect(playing) {
        while (playing) {
            posMs = sampler.positionMs
            if (!sampler.isPlaying) playing = false
            kotlinx.coroutines.delay(50)
        }
    }

    // 离开页面就停掉，别在后台一直占着音频
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { sampler.stop() }
    }

    // 拖动停止 300ms 后跳到那个位置（播放中就重新从那儿放）
    LaunchedEffect(drag) {
        val d = drag ?: return@LaunchedEffect
        kotlinx.coroutines.delay(300)
        posMs = d.toInt()
        if (playing) {
            sheet?.let {
                // 同上：换音色/跳转要重新解码采样，别堵主线程
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    sampler.setInstrument(instrument)
                    sampler.play(it, instrument, posMs)
                }
            }
        }
        drag = null
    }

    val total = maxOf(song.durationMs, 1)
    val shown = (drag ?: posMs.toFloat()).coerceIn(0f, total.toFloat())
    // 小文件几十毫秒就解析完，直接显示「正在载入谱面…」会闪一帧；延迟 150ms 再出现
    var showLoading by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (loading) {
            kotlinx.coroutines.delay(150)
            showLoading = true
        } else {
            showLoading = false
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        insideMargin = PaddingValues(14.dp),
        colors = CardDefaults.defaultColors(color = colors.surface),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("试听", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                Spacer(Modifier.weight(1f))
                com.skyfire.piano.ui.components.GhostPill(
                    text = com.skyfire.piano.data.InstrumentStore.display(instrument),
                    modifier = Modifier.width(150.dp),
                    onClick = { askInstrument = true },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.skyfire.piano.ui.components.PrimaryPill(
                    text = if (playing) "■" else "▶",
                    modifier = Modifier.width(64.dp),
                    enabled = !loading && sheet != null,
                    onClick = {
                        val sh = sheet ?: return@PrimaryPill
                        if (playing) {
                            sampler.stop()
                            playing = false
                        } else {
                            // Sampler.play 里 preload 要解码 15 个 wav（几十毫秒），
                            // 之前直接在 Main 上跑，点播放会卡一下；挪到 IO。
                            // 和 EditorState.play() 的处理保持一致。
                            playing = true
                            scope.launch {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    sampler.setInstrument(instrument)
                                    sampler.play(sh, instrument, posMs)
                                }
                            }
                        }
                    },
                )
                Spacer(Modifier.width(10.dp))
                com.skyfire.piano.ui.kit.Slider(
                    value = shown,
                    onValueChange = { drag = it },
                    valueRange = 0f..total.toFloat(),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = when {
                    showLoading -> "正在载入谱面…"
                    sheet == null -> "谱面无法解析，暂不能试听"
                    else -> "${formatMs(shown.toInt().toLong())} / ${formatMs(total.toLong())}"
                },
                fontSize = 11.sp,
                color = if (sheet == null && !showLoading) colors.error else colors.onSurfaceVariantSummary,
            )
        }
    }

    if (askInstrument) {
        com.skyfire.piano.ui.kit.WindowDialog(
            show = true,
            title = "选音色",
            summary = "共 ${instruments.size} 套",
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
                            "${com.skyfire.piano.data.InstrumentStore.display(name)} ✓"
                        } else {
                            com.skyfire.piano.data.InstrumentStore.display(name)
                        },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        onClick = {
                            instrument = name
                            askInstrument = false
                            if (playing) {
                                sheet?.let { current ->
                                    scope.launch {
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            sampler.setInstrument(name)
                                            sampler.play(current, name, posMs)
                                        }
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckLine(text: String, ok: Boolean) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (ok) colors.primary else colors.error)
        )
        Spacer(Modifier.width(8.dp))
        Text(text = text, fontSize = 12.sp, color = colors.onSurfaceSecondary)
        Spacer(Modifier.weight(1f))
        Text(
            text = if (ok) "就绪" else "待处理",
            fontSize = 11.sp,
            color = if (ok) colors.primary else colors.error,
            textAlign = TextAlign.End,
        )
    }
}
