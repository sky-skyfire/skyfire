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
private fun roleColor(layer: Int): Color = when (layer) {
    1 -> ROLE_MELODY
    2 -> ROLE_HARMONY
    3 -> ROLE_ACCOMP
    else -> Color.Transparent
}

/** 层号 → 声部名（用于图例/统计）。 */
private fun roleLabel(layer: Int): String = when (layer) {
    1 -> com.skyfire.piano.i18n.I18n.tr("主旋律")
    2 -> com.skyfire.piano.i18n.I18n.tr("和声")
    3 -> com.skyfire.piano.i18n.I18n.tr("伴奏")
    else -> ""
}

@Composable
fun EditorScreen(
    sourceFile: java.io.File? = null,
    saveDir: java.io.File? = null,
    saveBase: String? = null,
    onBack: () -> Unit = {},
    onSaved: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val state = remember { EditorState(ctx) }
    val scope = rememberCoroutineScope()
    val colors = MiuixTheme.colorScheme
    // 读一下 rev：任何编辑都会让它 +1，整屏跟着重组（音符数、层2 计数、网格）
    val rev = state.rev
    var saveMime by remember { mutableStateOf("txt") }
    // 有改动时按返回：先问要不要存
    var askSave by remember { mutableStateOf(false) }
    // 走系统「另存为」时，保存完再退出
    var exitAfterSave by remember { mutableStateOf(false) }

    /**
     * 存回曲库，直接落成一个 .txt：
     * - 来源本来就是曲库里的 txt → 覆盖它（就是「保存」该有的意思）
     * - 来源是 js / json / zip（转换产物）→ 在曲库目录新建 <原名>.txt
     */
    // 备份：曲库目录下的「编辑器备份」，只留最近 10 份
    fun bakDir(): java.io.File? = saveDir?.let { java.io.File(it, "编辑器备份") }

    fun backupsOf(): List<java.io.File> {
        val base = saveBase ?: sourceFile?.nameWithoutExtension ?: return emptyList()
        val dir = bakDir() ?: return emptyList()
        return dir.listFiles { f -> f.isFile && f.name.startsWith("${base}__") }
            ?.sortedByDescending { it.name }?.toList().orEmpty()
    }

    suspend fun saveToLibrary(): Boolean {
        val dir = saveDir ?: return false
        val base = saveBase ?: sourceFile?.nameWithoutExtension ?: "sheet"
        val out = java.io.File(dir, "$base.txt")
        // 存 JSON 而不是 ABC15：萤火琴匣自己的解析器只认 JSON，
        // 存 ABC 的话列表里还要走一遍格式转换才看得见
        val payload = state.toJson()
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                // 覆盖之前先留一份：编辑器的撤销栈出了这个页面就没了
                if (out.isFile && out.length() > 0) {
                    val dir = bakDir()
                    if (dir != null) {
                        dir.mkdirs()
                        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
                            .format(java.util.Date())
                        out.copyTo(java.io.File(dir, "${base}__$stamp.bak"), overwrite = true)
                        // 只留最近 10 份，别把曲库目录塞满
                        dir.listFiles { f -> f.isFile && f.name.startsWith("${base}__") }
                            ?.sortedByDescending { it.name }
                            ?.drop(10)
                            ?.forEach { it.delete() }
                    }
                }
                // 原子写：先写同目录 .tmp，fsync 后再 rename。
                // 直接覆盖时掉电/被杀会留下半截 txt，撤销栈出了页面就没了。
                val tmp = java.io.File(dir, ".$base.txt.tmp")
                java.io.FileOutputStream(tmp).use { stream ->
                    stream.write(payload)
                    runCatching { stream.fd.sync() }
                }
                if (!tmp.renameTo(out)) {
                    out.delete()
                    if (!tmp.renameTo(out)) {
                        tmp.delete()
                        error("rename 失败")
                    }
                }
            }.isSuccess
        }
        state.message = if (ok) "已保存 ${out.name}" else "保存失败：${out.name}"
        if (ok) {
            state.markSaved()
            // 曲库列表刷新（主界面的 scope 里跑）
            withContext(Dispatchers.Main) { onSaved() }
        }
        return ok
    }

    fun requestBack() {
        // 离开编辑器前先把播放停掉：Sampler 是页面级对象，退出页面后 AudioTrack
        // 不会因为 composable 被移除自动停，必须在返回动作里收尾。
        if (state.playing) state.stop()
        if (state.dirty) askSave = true else onBack()
    }

    BackHandler { requestBack() }

    // 兜底：被父导航直接移除（不经过 requestBack）或 App 退到后台时也要停掉 AudioTrack。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) state.stop()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { state.stop() }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                val name = displayName(ctx, uri)
                Codec.parse(Codec.decodeText(bytes), name) to name
            }
            withContext(Dispatchers.Main) {
                result.onSuccess { (sheet, name) -> state.load(sheet, name) }
                    .onFailure { state.message = "打开失败：${it.message}" }
            }
        }
    }

    // 编辑器里也能直接导入音色插件包（和设置里那个是同一套逻辑）
    var importing by remember { mutableStateOf(false) }
    // 音色选择弹窗（导入之后可能有十来套，一个个点太累）
    var askInstrument by remember { mutableStateOf(false) }
    // 回退：列这份谱面以前的 .bak
    var askRestore by remember { mutableStateOf(false) }
    var bakList by remember { mutableStateOf<List<java.io.File>>(emptyList()) }
    val zipLauncher = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "乐器"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)!!.use { input ->
                        com.skyfire.piano.data.InstrumentStore.import(
                            ctx,
                            java.util.zip.ZipInputStream(input),
                            name,
                        )
                    }
                }
            }
            importing = false
            result.onSuccess { list ->
                state.reloadInstruments()
                state.message = if (list.size == 1) {
                    "已导入音色 ${list[0].name}（${list[0].keys} 个采样）"
                } else {
                    "已导入 ${list.size} 套：" + list.joinToString("、") { it.name }
                }
            }.onFailure {
                state.message = "导入失败：${it.message ?: "这个 zip 认不出来"}"
            }
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val payload = if (saveMime == "json") state.toJson() else state.toAbc()
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                ctx.contentResolver.openOutputStream(uri)!!.use { it.write(payload) }
            }
            withContext(Dispatchers.Main) {
                state.message = result.fold(
                    { "已保存 ${if (saveMime == "json") "JSON" else "TXT"}（UTF-16LE）" },
                    { "保存失败：${it.message}" },
                )
                if (result.isSuccess) state.markSaved()
                if (exitAfterSave) {
                    exitAfterSave = false
                    onBack()
                }
            }
        }
    }

    // 曲库点进来：只解析这一首，别的文件一概不碰
    LaunchedEffect(sourceFile) {
        val f = sourceFile ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val parsed = runCatching {
                val bytes = f.readBytes()
                Codec.parse(Codec.decodeText(bytes), f.name) to f.name
            }
            withContext(Dispatchers.Main) {
                parsed.onSuccess { (sheet, name) -> state.load(sheet, name) }
                    .onFailure { state.message = "打开失败：${it.message}" }
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            if (state.playing) {
                state.position = state.sampler.positionMs
                val warmup = android.os.SystemClock.elapsedRealtime() - state.lastPlayAt < 1500
                if (!state.sampler.isPlaying && !warmup) {
                    state.playing = false
                    // 把停止原因留在界面上：真机上没 logcat 也能看出是演完了还是断了
                    state.message = "播放结束：${state.sampler.positionMs}ms" +
                        (state.sampler.stopReason?.let { " · $it" } ?: "")
                }
                state.followPlayhead()
            }
            delay(40)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        // 和首页同一套：标题贴左上角，字号大一点；副标题放谱面信息
        // 编辑页标题不跟随滚动（外面是固定网格），给 TabHeader 一个恒为 0 的 State
        val noCollapse = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0f) }
        com.skyfire.piano.ui.components.TabHeader(
            title = "琴谱工坊",
            subtitle = "${state.fileLabel} · ${state.sheet.bpm}bpm · " +
                "${if (rev >= 0) state.sheet.notes.size else 0} 音符",
            collapse = noCollapse,
            compact = true,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                Chip("‹ 返回", onClick = { requestBack() })
                Chip("打开谱", onClick = { openLauncher.launch(arrayOf("*/*")) })
                Chip("存 TXT") { saveMime = "txt"; saveLauncher.launch(state.suggestedName()) }
                Chip("存 JSON") { saveMime = "json"; saveLauncher.launch(state.suggestedName()) }
                Chip("保存") {
                    scope.launch {
                        if (saveDir != null) {
                            saveToLibrary()
                        } else {
                            // 从「打开谱」进来、没有曲库来源：退回系统另存为
                            exitAfterSave = false
                            saveLauncher.launch(state.suggestedName())
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Chip("回退") {
                    bakList = backupsOf()
                    if (bakList.isEmpty()) {
                        state.message = "还没有备份（保存前会自动留一份）"
                    } else {
                        askRestore = true
                    }
                }
                Chip("音色 ${com.skyfire.piano.data.InstrumentStore.display(state.sheet.instrument)}") {
                    askInstrument = true
                }
                Chip(if (importing) "导入中…" else "导入音色") {
                    zipLauncher.launch(arrayOf("application/zip"))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(
                    if (state.playing) "■ 停止" else "▶ 播放",
                    active = state.playing,
                ) { if (state.playing) state.stop() else state.play() }
                Chip("‹ 页") { state.page = max(0, state.page - 1) }
                Chip("页 ›") { state.page = min(state.pageCount() - 1, state.page + 1) }
                Text(
                    "第 ${state.page + 1}/${state.pageCount()} 页",
                    fontSize = 12.sp,
                    color = colors.onSurfaceSecondary,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "%.1fs".format(state.position / 1000f),
                    fontSize = 12.sp,
                    color = colors.onSurfaceSecondary,
                )
            }
        }
        Spacer(Modifier.height(6.dp))

        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
        ) {
            val landscape = maxWidth > maxHeight
            if (landscape) {
                // 横屏：控制区在左、谱面网格占满右侧，避免整页滚动时拖动谱面变成画音符
                val leftW = minOf(360.dp, maxWidth * 0.46f)
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .width(leftW)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        MetaPanel(state)
                        Spacer(Modifier.height(8.dp))
                        KeyboardPanel(state)
                        Spacer(Modifier.height(8.dp))
                        ToolPanel(state)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            state.message,
                            fontSize = 11.sp,
                            color = colors.onSurfaceVariantSummary,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        GridPanel(state, Modifier.fillMaxWidth().weight(1f))
                        Spacer(Modifier.height(6.dp))
                        SeekBar(state)
                        Spacer(Modifier.height(4.dp))
                    }
                }
            } else {
                // 竖屏：单列滚动，网格给固定高度，保证画得下
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    MetaPanel(state)
                    Spacer(Modifier.height(8.dp))
                    KeyboardPanel(state)
                    Spacer(Modifier.height(8.dp))
                    GridPanel(state, Modifier.fillMaxWidth().height(340.dp))
                    Spacer(Modifier.height(6.dp))
                    SeekBar(state)
                    Spacer(Modifier.height(8.dp))
                    ToolPanel(state)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        state.message,
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
            }
        }
    }

    // 回退到某个备份
    WindowDialog(
        show = askRestore,
        title = "回退到备份",
        summary = "共 ${bakList.size} 份，越靠上越新",
        onDismissRequest = { askRestore = false },
    ) {
        androidx.compose.foundation.layout.Column(
            Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            bakList.forEach { bak ->
                val label = bak.name.substringAfter("__").removeSuffix(".bak")
                GhostPill(
                    text = "$label · ${"%.0f".format(bak.length() / 1024.0)}KB",
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    onClick = {
                        askRestore = false
                        scope.launch {
                            val done = withContext(Dispatchers.IO) {
                                runCatching {
                                    val out = java.io.File(saveDir, "${saveBase ?: sourceFile?.nameWithoutExtension ?: "sheet"}.txt")
                                    bak.copyTo(out, overwrite = true)
                                    val parsed = Codec.parse(Codec.decodeText(out.readBytes()), out.name)
                                    withContext(Dispatchers.Main) {
                                        state.load(parsed, out.name)
                                        state.markSaved()
                                        onSaved()
                                    }
                                }.isSuccess
                            }
                            state.message = if (done) "已回退到 $label" else "回退失败"
                        }
                    },
                )
            }
        }
    }

    // 选音色：竖着列出来，当前那套打勾
    WindowDialog(
        show = askInstrument,
        title = "选音色",
        summary = "共 ${state.instruments.size} 套 · 可在设置里导入更多",
        onDismissRequest = { askInstrument = false },
    ) {
        androidx.compose.foundation.layout.Column(
            Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            state.instruments.forEach { name ->
                val on = name == state.sheet.instrument
                GhostPill(
                    text = if (on) "$name ✓" else name,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    onClick = {
                        state.sheet.instrument = name
                        state.sampler.setInstrument(name)
                        state.markDirty()
                        askInstrument = false
                    },
                )
            }
        }
    }

    // 有改动时按返回：保存并返回 / 不保存 / 取消
    WindowDialog(
        show = askSave,
        title = "保存改动？",
        summary = "「${state.fileLabel}」有未保存的修改",
        onDismissRequest = { askSave = false },
    ) {
        androidx.compose.foundation.layout.Column {
            PrimaryPill(
                text = "保存并返回",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    askSave = false
                    scope.launch {
                        if (saveDir != null) {
                            if (saveToLibrary()) onBack()
                        } else {
                            exitAfterSave = true
                            saveLauncher.launch(state.suggestedName())
                        }
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("不保存", modifier = Modifier.weight(1f), onClick = {
                    askSave = false
                    onBack()
                })
                GhostPill("取消", modifier = Modifier.weight(1f), onClick = { askSave = false })
            }
        }
    }
}

// ------------------------------------------------------------------ 组件

@Composable
private fun Chip(text: String, active: Boolean = false, onClick: () -> Unit) {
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
private fun MetaPanel(state: EditorState) {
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
private fun GridPanel(state: EditorState, modifier: Modifier) {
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
private fun PianoRoll(state: EditorState, modifier: Modifier) {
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

    BoxWithConstraints(modifier) {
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
private fun KeyboardPanel(state: EditorState) {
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
private fun KeyButton(state: EditorState, key: Int, modifier: Modifier) {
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
private fun keyText(pitch: Int): String {
    val names = arrayOf("C4", "D4", "E4", "F4", "G4", "A4", "B4", "C5", "D5", "E5", "F5", "G5", "A5", "B5", "C6")
    return names.getOrElse(pitch) { "K$pitch" }
}

/** 全曲进度条：拖一下到任意格，左右按钮跳头/尾 */
@Composable
private fun SeekBar(state: EditorState) {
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
private fun Scrubber(state: EditorState, modifier: Modifier) {
    val colors = MiuixTheme.colorScheme
    val rev = state.rev
    val total = state.totalSlots()
    val cur = if (rev >= 0) state.cursor.coerceIn(0, total - 1) else 0
    val perPage = state.slotsPerPage
    BoxWithConstraints(modifier.height(26.dp)) {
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

@Composable
private fun ToolPanel(state: EditorState) {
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

private fun displayName(ctx: Context, uri: Uri): String {
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) return c.getString(0) ?: "" }
    }
    return uri.lastPathSegment ?: "sheet.txt"
}
