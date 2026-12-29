package com.skyfire.piano.ui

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.data.SheetImport
import com.skyfire.piano.data.Storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.kit.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

/**
 * 「编辑」页签：先在曲库里挑一首，再进二级页改。
 *
 * 和乐谱页不一样 —— 这里**不预先解析任何东西**。一万多首全解析一遍要十来秒，
 * 进来只是想找一首改的话完全没必要；所以只列文件名，点哪首才解析哪首。
 * 非 txt（js / json / zip）先转成 txt 再进编辑器。
 */
@Composable
internal fun EditorTab(
    state: MainState,
    bottomInset: Dp = 76.dp,
) {
    val ctx = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    // 正在转换哪个文件（非 txt 要先转）
    var busy by remember { mutableStateOf<String?>(null) }
    // 只看收藏：常用谱子一般就那么几首，翻一万个文件太累
    var favOnly by remember { mutableStateOf(false) }

    LaunchedEffect(state.prefs.sheetPath) {
        loading = true
        files = withContext(Dispatchers.IO) { Storage.listSheets(state.prefs.sheetPath) }
        loading = false
        Logx.log("编辑", "可选文件 ${files.size} 个")
    }

    fun open(f: File) {
        if (busy != null) return
        if (f.extension.lowercase() == "txt") {
            state.editorFile = f
            state.editorSaveDir = f.parentFile
            state.editorSaveBase = f.nameWithoutExtension
            state.sub = "editor"
            return
        }
        scope.launch {
            busy = f.name
            val made = withContext(Dispatchers.IO) { SheetImport.convert(ctx, f) }
            busy = null
            val first = made.firstOrNull()
            if (first == null) {
                state.toast("认不出 ${f.name}，转不成 txt")
            } else {
                state.editorFile = first
                // 转换产物在缓存里，存的时候要回到曲库目录、用源文件名
                state.editorSaveDir = f.parentFile
                state.editorSaveBase = f.nameWithoutExtension
                state.sub = "editor"
            }
        }
    }

    val favorites = state.prefs.favorites
    val shown = remember(files, query, favOnly, favorites) {
        val q = query.trim()
        files.asSequence()
            .filter { !favOnly || favorites.contains(it.absolutePath) }
            .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
            .toList()
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = bottomInset + 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "head") { com.skyfire.piano.ui.components.HeaderSpacer() }
        item(key = "intro") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(14.dp),
                colors = CardDefaults.defaultColors(color = colors.surface),
            ) {
                Text("挑一首来改", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "只解析你点的那一首。js / json / zip 会先转成 txt 再打开。",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    state.prefs.sheetPath,
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }

        item(key = "search") {
            TextField(
                value = query,
                onValueChange = { query = it },
                label = "搜索文件名",
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item(key = "fav") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 14.dp,
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                colors = CardDefaults.defaultColors(color = colors.surface),
                onClick = { favOnly = !favOnly },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("只看收藏", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (favorites.isEmpty()) "还没收藏过谱子" else "已收藏 ${favorites.size} 首",
                            fontSize = 11.sp,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                    com.skyfire.piano.ui.kit.Switch(checked = favOnly, onCheckedChange = { favOnly = it })
                }
            }
        }

        if (busy != null) {
            item(key = "busy") {
                Text(
                    "正在转换 $busy …",
                    fontSize = 12.sp,
                    color = colors.primary,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
        }

        when {
            loading -> item(key = "loading") {
                Text(
                    "正在列目录…",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
            }

            shown.isEmpty() -> item(key = "empty") {
                Text(
                    if (files.isEmpty()) "这个目录里没有可编辑的文件" else "没有匹配的文件",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
            }

            else -> {
                item(key = "count") {
                    Text(
                        "共 ${shown.size} 个文件",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
                items(shown, key = { it.absolutePath }) { f ->
                    FileRow(
                        file = f,
                        enabled = busy == null,
                        onClick = { open(f) },
                    )
                }
            }
        }
    }

        com.skyfire.piano.ui.components.TabHeader(
            title = "编辑",
            subtitle = "挑一首来改 · ${files.size} 个文件",
            collapse = com.skyfire.piano.ui.components.rememberCollapse(listState),
            modifier = Modifier.align(Alignment.TopStart),
        )
    }
}

@Composable
private fun FileRow(file: File, enabled: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val ext = file.extension.lowercase()
    val tag = when (ext) {
        "txt" -> ""
        "js" -> "脚本"
        "json" -> "JSON"
        "zip" -> "压缩包"
        else -> ext.uppercase()
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 14.dp,
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        colors = CardDefaults.defaultColors(color = colors.surface),
        onClick = if (enabled) onClick else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(file.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text(
                    buildString {
                        append(sizeText(file.length()))
                        if (tag.isNotEmpty()) append(" · ").append(tag)
                    },
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            Box(Modifier.padding(start = 8.dp)) {
                Text("改 ›", fontSize = 12.sp, color = colors.primary)
            }
        }
    }
}

private fun sizeText(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
