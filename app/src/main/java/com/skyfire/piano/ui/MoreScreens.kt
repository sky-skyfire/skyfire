package com.skyfire.piano.ui

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.data.InstrumentStore
import com.skyfire.piano.data.SongRepo
import com.skyfire.piano.ui.kit.applePage
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.HeaderSpacer
import com.skyfire.piano.ui.components.TabHeader
import com.skyfire.piano.ui.components.rememberCollapse
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.SettingRow
import com.skyfire.piano.ui.components.TabHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.WindowDialog
import java.io.File

/**
 * 二级页通用外壳：和主界面一样 —— 大标题贴在左上角，往上滑就收小；
 * 返回箭头挂在标题左边，一起收但仍可点。滚动位置按 [key] 记住。
 */
@Composable
internal fun SubPage(
    state: MainState,
    key: String,
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scroll = state.subScroll(key)
    Box(
        Modifier
            .fillMaxSize()
            .background(applePage(colors.background)),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
        ) {
            HeaderSpacer()
            content(Modifier)
        }
        TabHeader(
            title = title,
            subtitle = subtitle,
            collapse = rememberCollapse(scroll),
            modifier = Modifier.align(Alignment.TopStart),
            onBack = onBack,
        )
    }
}

/** 乐器管理（从设置点进来的二级页） */
@Composable
internal fun InstrumentsScreen(state: MainState, onBack: () -> Unit) {
    SubPage(
        state = state,
        key = "instruments",
        title = "乐器音色",
        subtitle = "内置 + 导入的采样，插件包 = zip",
        onBack = onBack,
    ) { mod ->
        Column(mod) {
            Spacer(Modifier.height(4.dp))
            GroupCard {
                InstrumentSection(state)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** 内存管理：看占了多少、能清掉的都在这儿清 */
@Composable
internal fun MemoryScreen(state: MainState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    var running by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var sizes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }

    // 目录大小要遍历，别在组合里做
    LaunchedEffect(tick) {
        running = true
        sizes = withContext(Dispatchers.IO) {
            mapOf(
                "编辑器备份" to dirSize(backupDir(state)),
                "转换缓存" to dirSize(File(ctx.filesDir, "converted")),
                "导入音色" to dirSize(InstrumentStore.root(ctx)),
                "曲库索引" to File(ctx.filesDir, "sheet_index.json").length(),
                "日志" to File(ctx.filesDir, "qinxia.log").length(),
            )
        }
        running = false
    }

    val rt = Runtime.getRuntime()
    val usedMb = (rt.totalMemory() - rt.freeMemory()) / 1024 / 1024
    val maxMb = rt.maxMemory() / 1024 / 1024
    val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val sysAvail = mi.availMem / 1024 / 1024
    val sysTotal = mi.totalMem / 1024 / 1024
    val lowMem = mi.lowMemory

    SubPage(
        state = state,
        key = "memory",
        title = "内存",
        subtitle = "应用堆 ${usedMb}MB / ${maxMb}MB · 系统可用 ${sysAvail}MB",
        onBack = onBack,
    ) { mod ->
        Column(mod) {
            SectionHeader("运行内存")
            GroupCard {
                SettingRow(title = "应用堆", subtitle = "JVM 已用 / 上限", trailing = {
                    Text("$usedMb / $maxMb MB", fontSize = 12.sp, color = colors.primary)
                })
                DividerLine()
                SettingRow(title = "系统内存", subtitle = if (lowMem) "系统已经吃紧" else "够用", trailing = {
                    Text("可用 ${sysAvail} / ${sysTotal} MB", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                })
            }

            SectionHeader("占用明细")
            GroupCard {
                sizes.forEach { (name, bytes) ->
                    SettingRow(
                        title = name,
                        subtitle = when (name) {
                            "编辑器备份" -> backupDir(state).path
                            "转换缓存" -> "非 txt 谱面转换出来的临时 txt"
                            "导入音色" -> "导入的采样文件"
                            "曲库索引" -> "扫描结果的缓存"
                            "日志" -> "运行日志（超过 256KB 自动清）"
                            else -> null
                        },
                        trailing = { Text(mbText(bytes), fontSize = 12.sp, color = colors.onSurfaceVariantSummary) },
                    )
                    DividerLine()
                }
                SettingRow(
                    title = if (running) "正在统计…" else "刷新",
                    subtitle = "目录大小要遍历一遍",
                    onClick = { tick++ },
                )
            }

            SectionHeader("清理")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill(
                    "清理备份",
                    modifier = Modifier.weight(1f),
                    onClick = { confirm = "编辑器备份" },
                )
                GhostPill(
                    "清理转换缓存",
                    modifier = Modifier.weight(1f),
                    onClick = { confirm = "转换缓存" },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill(
                    "清理日志",
                    modifier = Modifier.weight(1f),
                    onClick = { confirm = "日志" },
                )
                PrimaryPill(
                    "全部清理",
                    modifier = Modifier.weight(1f),
                    onClick = { confirm = "全部" },
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "清的是缓存和备份，曲库里的谱面文件一个都不动。导入的音色也不会被清掉。",
                fontSize = 11.sp,
                color = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(20.dp))
        }

        val what = confirm
        WindowDialog(
            show = what != null,
            title = "清理${what.orEmpty()}？",
            summary = when (what) {
                "全部" -> "备份、转换缓存、日志都会清掉，曲库和音色不动。"
                "编辑器备份" -> "回退用的 .bak 会全部删除，删了就没法回退了。"
                else -> "清掉之后会重新生成，不影响曲库。"
            },
            onDismissRequest = { confirm = null },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("取消", onClick = { confirm = null }, modifier = Modifier.weight(1f))
                PrimaryPill(
                    text = "清理",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val target = what ?: return@PrimaryPill
                        confirm = null
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                when (target) {
                                    "编辑器备份" -> backupDir(state).deleteRecursively()
                                    "转换缓存" -> File(ctx.filesDir, "converted").deleteRecursively()
                                    "日志" -> File(ctx.filesDir, "qinxia.log").delete()
                                    "全部" -> {
                                        backupDir(state).deleteRecursively()
                                        File(ctx.filesDir, "converted").deleteRecursively()
                                        File(ctx.filesDir, "qinxia.log").delete()
                                    }
                                }
                            }
                            state.toast("已清理$target")
                            tick++
                        }
                    },
                )
            }
        }
    }
}

/** 编辑器的 .bak 放哪儿：曲库目录下的「编辑器备份」 */
internal fun backupDir(state: MainState): File =
    File(state.prefs.sheetPath, "编辑器备份")

private fun dirSize(dir: File): Long {
    if (!dir.exists()) return 0
    var sum = 0L
    dir.walkTopDown().forEach { if (it.isFile) sum += it.length() }
    return sum
}

private fun mbText(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
