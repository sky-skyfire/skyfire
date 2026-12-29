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
internal fun roleColor(layer: Int): Color = when (layer) {
    1 -> ROLE_MELODY
    2 -> ROLE_HARMONY
    3 -> ROLE_ACCOMP
    else -> Color.Transparent
}

/** 层号 → 声部名（用于图例/统计）。 */
internal fun roleLabel(layer: Int): String = when (layer) {
    1 -> com.skyfire.piano.i18n.I18n.tr("主旋律")
    2 -> com.skyfire.piano.i18n.I18n.tr("和声")
    3 -> com.skyfire.piano.i18n.I18n.tr("伴奏")
    else -> ""
}

@Composable
internal fun EditorScreen(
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

