package com.skyfire.piano.ui

import com.skyfire.piano.ui.kit.Glyphs
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.data.BadFile
import com.skyfire.piano.data.SongRepo
import com.skyfire.piano.ui.kit.applePage
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.PrimaryPill
import kotlinx.coroutines.launch
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.WindowDialog
import com.skyfire.piano.ui.kit.tapHaptic

/**
 * 行尾的「挪走」：32dp 的圆角图标按钮，比原来那颗 42dp 文字胶囊轻得多，
 * 一行 89 个也不至于满屏都是按钮。
 */
@Composable
private fun MoveButton(enabled: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (enabled) colors.surfaceVariant else colors.disabledPrimary)
            .tapHaptic(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(15.dp)) {
            Glyphs.MoveInto(if (enabled) colors.onSurfaceSecondary else colors.disabledOnSurface)
        }
    }
}

/**
 * 「无法解析」页：把解析不了的文件单独列出来，可以一个个或一次性挪到
 * 乐谱目录下的「无法解析」子目录里，免得它们一直混在曲库里。
 *
 * 挪动是磁盘操作，删除类动作一律先弹确认。
 */
@Composable
fun BadScreen(
    files: List<BadFile>,
    busy: Boolean,
    onBack: () -> Unit,
    onMove: suspend (List<String>) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var confirmAll by remember { mutableStateOf(false) }
    var confirmOne by remember { mutableStateOf<BadFile?>(null) }

    val totalKb = files.sumOf { it.size } / 1024

    Box(Modifier.fillMaxSize().background(applePage(colors.background))) {
        Column(Modifier.fillMaxSize().padding(20.dp)) {
            // 顶部：返回 + 标题
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceVariant)
                        .tapHaptic { onBack() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(16.dp)) { Glyphs.ChevronLeft(colors.onSurfaceSecondary) }
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("无法解析", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                    Text(
                        text = if (files.isEmpty()) "没有解析不了的文件" else "${files.size} 个文件 · ${totalKb}KB",
                        fontSize = 12.sp,
                        color = colors.onSurfaceSecondary,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            if (files.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    colors = CardDefaults.defaultColors(color = colors.surface),
                ) {
                    Text(
                        text = "曲库里每一首都能正常解析。解析不了的文件会出现在这里。",
                        modifier = Modifier.padding(16.dp),
                        fontSize = 13.sp,
                        color = colors.onSurfaceSecondary,
                    )
                }
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    colors = CardDefaults.defaultColors(color = colors.surface),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "全部挪到「${SongRepo.QUARANTINE_DIR}」目录",
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                            color = colors.onSurface,
                        )
                        PrimaryPill(
                            text = if (busy) "移动中…" else "全部挪走",
                            onClick = { if (!busy) confirmAll = true },
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(files, key = { it.path }) { f ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 14.dp,
                            colors = CardDefaults.defaultColors(color = colors.surface),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = f.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = f.reason,
                                        fontSize = 11.sp,
                                        color = colors.onSurfaceSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                MoveButton(enabled = !busy) { confirmOne = f }
                            }
                        }
                    }
                }
            }
        }
    }

    // 确认弹窗：全部
    WindowDialog(
        show = confirmAll,
        title = "挪走全部 ${files.size} 个文件？",
        summary = "会移动到 ${SongRepo.QUARANTINE_DIR} 子目录，曲库列表里不再出现。文件本身不会被删除。",
        onDismissRequest = { confirmAll = false },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostPill("取消", onClick = { confirmAll = false }, modifier = Modifier.weight(1f))
            PrimaryPill(
                text = "挪走",
                modifier = Modifier.weight(1f),
                onClick = {
                    confirmAll = false
                    val all = files.map { it.path }
                    scope.launch { onMove(all) }
                },
            )
        }
    }

    // 确认弹窗：单个
    val one = confirmOne
    WindowDialog(
        show = one != null,
        title = "挪走「${one?.name.orEmpty()}」？",
        summary = "会移动到 ${SongRepo.QUARANTINE_DIR} 子目录，文件本身不会被删除。",
        onDismissRequest = { confirmOne = null },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostPill("取消", onClick = { confirmOne = null }, modifier = Modifier.weight(1f))
            PrimaryPill(
                text = "挪走",
                modifier = Modifier.weight(1f),
                onClick = {
                    val path = one?.path ?: return@PrimaryPill
                    confirmOne = null
                    scope.launch { onMove(listOf(path)) }
                },
            )
        }
    }
}
