package com.skyfire.piano.ui

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.data.InstrumentStore
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.components.SettingRow
import com.skyfire.piano.ui.components.StatusPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.skyfire.piano.ui.kit.Switch
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.WindowDialog
import java.io.File
import java.util.zip.ZipInputStream
import com.skyfire.piano.ui.kit.tapHaptic

/** 设置里的「编辑器」一行：决定底栏出不出现编辑页签 */
@Composable
internal fun EditorTabRow(state: MainState) {
    val colors = MiuixTheme.colorScheme
    SettingRow(
        title = "显示编辑页签",
        subtitle = if (state.editorTab) {
            "底栏有「编辑」，可以改谱、导入音色"
        } else {
            "默认关掉：编辑器不常用的就不用占一个页签"
        },
        trailing = {
            Switch(
                checked = state.editorTab,
                onCheckedChange = { on ->
                    state.editorTab = on
                    state.prefs.editorTab = on
                    // 关掉时人可能正站在编辑页上，退回乐谱
                    if (!on && state.tab >= 2) state.tab = 0
                },
            )
        },
        onClick = {
            val on = !state.editorTab
            state.editorTab = on
            state.prefs.editorTab = on
            if (!on && state.tab >= 2) state.tab = 0
        },
    )
}

/**
 * 乐器管理：内置的（assets）和导入的（filesDir）一起列出来。
 *
 * 插件包就是 zip：instrument.json（可选）+ 0..14.wav。
 */
@Composable
internal fun InstrumentSection(state: MainState) {
    val ctx = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    var instruments by remember { mutableStateOf(InstrumentStore.all(ctx)) }
    var busy by remember { mutableStateOf<String?>(null) }
    var askDelete by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "正在导入…"
        scope.launch {
            val name = queryZipName(ctx, uri)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)!!.use { input ->
                        InstrumentStore.import(ctx, ZipInputStream(input), name)
                    }
                }
            }
            busy = null
            instruments = InstrumentStore.all(ctx)
            result.onSuccess { list ->
                state.toast(
                    if (list.size == 1)
                        "已导入 ${InstrumentStore.display(list[0].name)}（${list[0].keys} 个采样）"
                    else "已导入 ${list.size} 套音色"
                )
            }.onFailure {
                state.toast("导入失败：${it.message ?: "这个 zip 认不出来"}")
            }
        }
    }

    var packs by remember { mutableStateOf(InstrumentStore.packsIn()) }
    var packBusy by remember { mutableStateOf(false) }

    SettingRow(
        title = "乐器音色",
        subtitle = busy ?: InstrumentStore.summary(ctx),
        trailing = {
            PrimaryPill(
                text = "导入插件包",
                onClick = { picker.launch(arrayOf("application/zip")) },
            )
        },
        onClick = { picker.launch(arrayOf("application/zip")) },
    )

    // 插件目录（曲库旁边的「乐器插件」）里有 zip 就给个一键导入
    if (packs.isNotEmpty()) {
        DividerLine()
        SettingRow(
            title = "插件目录里有 ${packs.size} 个包",
            subtitle = if (packBusy) "正在导入…" else packs.take(3).joinToString("、") { it.nameWithoutExtension } +
                if (packs.size > 3) " 等" else "",
            trailing = {
                PrimaryPill(
                    text = if (packBusy) "导入中" else "全部导入",
                    enabled = !packBusy,
                    onClick = {
                        packBusy = true
                        scope.launch {
                            var ok = 0
                            var fail = 0
                            for (f in packs) {
                                val r = withContext(Dispatchers.IO) {
                                    runCatching { InstrumentStore.importFile(ctx, f) }
                                }
                                ok += r.getOrNull()?.size ?: 0
                                if (r.isFailure) fail++
                            }
                            packBusy = false
                            instruments = InstrumentStore.all(ctx)
                            packs = InstrumentStore.packsIn()
                            state.toast(
                                if (fail == 0) "导入完成：$ok 套音色（含大包里的一次多套）"
                                else "导入 $ok 套，失败 $fail 个"
                            )
                        }
                    },
                )
            },
        )
    }

    instruments.forEach { name ->
        DividerLine()
        val builtin = InstrumentStore.isBuiltin(ctx, name)
        val count = InstrumentStore.sampleCount(
            if (builtin) File(ctx.filesDir, "instruments/$name") else File(InstrumentStore.root(ctx), name)
        ).let { n -> if (builtin && n == 0) InstrumentStore.KEY_COUNT else n }
        val size = if (builtin) 0L else InstrumentStore.sizeBytes(ctx, name)
        SettingRow(
            title = InstrumentStore.display(name),
            subtitle = buildString {
                append(if (builtin) "内置" else "已导入")
                append(" · $count 个采样")
                if (size > 0) append(" · ${"%.1f".format(size / 1024.0 / 1024.0)} MB")
            },
            trailing = {
                if (!builtin) {
                    Text(
                        "删除",
                        fontSize = 12.sp,
                        color = colors.primary,
                        modifier = Modifier.tapHaptic { askDelete = name },
                    )
                } else {
                    StatusPill("随包", ok = true)
                }
            },
            onClick = if (builtin) null else ({ askDelete = name }),
        )
    }

    DividerLine()
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            "插件包 = zip（instrument.json + 0.wav…14.wav），" +
                "放到 ${InstrumentStore.PACK_DIR}/ 里从上面导入。导入后的采样只在本机，不联网。",
            fontSize = 11.sp,
            color = colors.onSurfaceVariantSummary,
        )
    }

    val deleting = askDelete
    WindowDialog(
        show = deleting != null,
        title = "删除「${deleting.orEmpty()}」？",
        summary = "只删本机导入的这套采样，谱面文件不受影响。",
        onDismissRequest = { askDelete = null },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostPill("取消", onClick = { askDelete = null }, modifier = Modifier.weight(1f))
            PrimaryPill(
                text = "删除",
                modifier = Modifier.weight(1f),
                onClick = {
                    val n = deleting ?: return@PrimaryPill
                    askDelete = null
                    InstrumentStore.delete(ctx, n)
                    instruments = InstrumentStore.all(ctx)
                    state.toast("已删除 $n")
                },
            )
        }
    }
}

/** 从 SAF 的 uri 里抠文件名，取不到就用时间戳兜底 */
private fun queryZipName(ctx: android.content.Context, uri: android.net.Uri): String {
    val fallback = "乐器_${System.currentTimeMillis() / 1000}"
    return runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
    }.getOrNull()
        ?.substringBeforeLast('.')
        ?.ifBlank { null }
        ?: fallback
}
