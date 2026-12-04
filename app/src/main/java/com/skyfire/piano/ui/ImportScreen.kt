package com.skyfire.piano.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.skyfire.piano.data.ImportStatus
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.SettingRow
import kotlinx.coroutines.launch
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 设置 → 导入乐谱。
 *
 * 选一批文件（或者直接选个 zip），当场解析、当场落进曲库目录，
 * 完事以后按「进库 / 跳过 / 没进来」三档列出来，每条都带原因。
 */
@Composable
internal fun ImportScreen(state: MainState, onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    // 进度和结果都存在 MainState 里：这页一返回就被销毁，remember 的东西会跟着没，
    // 再进来就看不到上次导了什么。现在只有点「清空结果」才清。
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        state.startImport(uris)
    }

    SubPage(
        state = state,
        key = "import",
        title = "导入乐谱",
        subtitle = "单个文件或压缩包都可以 · 导入时就解析",
        onBack = onBack,
    ) { mod ->
        Column(mod) {
            SectionHeader("选文件")
            GroupCard {
                SettingRow(
                    title = "从文件管理器选",
                    subtitle = "可以一次多选，几个包会一个接一个导；包很大时会问一句要不要整包导入",
                    trailing = {
                        Text(
                            if (state.importBusy) "导入中…" else "选择",
                            fontSize = 12.sp,
                            color = if (state.importBusy) colors.disabledPrimary else colors.primary,
                        )
                    },
                    onClick = if (state.importBusy) null else ({ picker.launch(arrayOf("*/*")) }),
                )
                DividerLine()
                SettingRow(
                    title = "存到",
                    subtitle = state.prefs.sheetPath,
                    trailing = {
                        Text("曲库目录", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                    },
                )
            }

            if (state.importBusy || state.importTotal > 0) {
                SectionHeader("进度")
                GroupCard {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        val ratio =
                            if (state.importTotal <= 0) {
                                if (state.importBusy) 0.8f else 1f
                            } else {
                                state.importDone.toFloat() / state.importTotal
                            }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(colors.dividerLine)
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(
                                        if (state.importBusy) ratio.coerceIn(0f, 1f) else 1f
                                    )
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(colors.primary)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = when {
                                state.importBusy && state.importTotal > 0 && state.importLabel.isNotEmpty() ->
                                    "正在导入 ${state.importDone + 1}/${state.importTotal} · ${state.importLabel}"
                                state.importBusy && state.importTotal > 0 ->
                                    "正在导入 ${state.importDone}/${state.importTotal}"
                                state.importBusy && state.importLabel.isNotEmpty() ->
                                    "正在导入 · 已处理 ${state.importDone} 首 · ${state.importLabel}"
                                state.importBusy -> "正在导入 · 已处理 ${state.importDone} 首"
                                state.importTotal > 0 -> "完成 ${state.importTotal} 首"
                                else -> "还没有开始"
                            },
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            state.importReport?.let { rep ->
                SectionHeader(if (state.importBusy) "结果" else "结果（上次导入）")
                GroupCard {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Count("进库", rep.ok, colors.primary)
                        Spacer(Modifier.width(18.dp))
                        Count("跳过", rep.skip, colors.onSurfaceVariantSummary)
                        Spacer(Modifier.width(18.dp))
                        Count("没进来", rep.fail, colors.error)
                    }
                    DividerLine()
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(
                            "存到 ${rep.dir}",
                            fontSize = 11.sp,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        rep.logPath?.let { p ->
                            Text(
                                "明细：${p.substringAfterLast('/')}（就在曲库目录旁边，每条都带原因）",
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariantSummary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    if (rep.lines.isNotEmpty()) {
                        DividerLine()
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            if (rep.more > 0) {
                                Text(
                                    "下面只列前 ${rep.lines.size} 条，还有 ${rep.more} 条没列出（数字见上面）",
                                    fontSize = 11.sp,
                                    color = colors.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(bottom = 6.dp),
                                )
                            }
                            rep.lines.take(60).forEach { line ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        Modifier
                                            .padding(top = 5.dp)
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when (line.status) {
                                                    ImportStatus.OK -> colors.primary
                                                    ImportStatus.SKIP -> colors.onSurfaceVariantSummary
                                                    ImportStatus.FAIL -> colors.error
                                                }
                                            )
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.fillMaxWidth()) {
                                        if (line.source.isNotEmpty()) {
                                            Text(
                                                line.source,
                                                fontSize = 12.sp,
                                                color = colors.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            line.detail,
                                            fontSize = 11.sp,
                                            color = colors.onSurfaceVariantSummary,
                                        )
                                    }
                                }
                            }
                            if (rep.lines.size > 60) {
                                Text(
                                    "……还有 ${rep.lines.size - 60} 条没列",
                                    fontSize = 11.sp,
                                    color = colors.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                    DividerLine()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (rep.ok > 0) {
                            GhostPill("回乐谱页刷新", onClick = {
                                scope.launch { state.refreshSongs() }
                                state.toast("重新扫描中，列表会边扫边出来")
                            })
                            Spacer(Modifier.width(10.dp))
                        }
                        GhostPill("清空结果", onClick = { state.clearImport() })
                    }
                }
            }

            SectionHeader("支持什么")
            GroupCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    listOf(
                        "Sky Studio 明文 / 加密 JSON（.json、.txt、.skystudio）",
                        "ABC 文本谱、纯方格谱（.txt、.abc）",
                        "AutoJs 弹琴脚本（.js）",
                        "zip / tar / tar.gz（tgz）/ gz / tar.bz2 / bz2 合集：里面每个谱都拆出来单独存",
                    ).forEach {
                        Text(
                            "· $it",
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariantSummary,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "每份文件先过一遍安全判定：可执行文件改后缀、网页脚本片段、压缩炸弹、" +
                            "压缩包里的路径穿越，这些都不会进曲库。认得出格式但内容坏了的，" +
                            "原件放进「无法解析」，原因在下面这条里也能看到。",
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "7z 和 rar 解不开（缺解压库），先解压或转成 zip 再导。",
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(10.dp))
                    PrimaryPill("看看无法解析的谱", onClick = {
                        state.sub = "bad"
                    })
                }
            }
        }
    }

    // 包超过默认上限：问一句再整包导（这是唯一会绕开「2000 条 / 256MB」的口子）
    val tooBig = state.importTooBig
    com.skyfire.piano.ui.kit.WindowDialog(
        show = tooBig != null,
        title = "这个包有点大",
        summary = buildString {
            when {
                // tar.bz2 数不出一共几条，只能说「数到 2001 还没完」
                tooBig != null && tooBig.bytes <= 0L && tooBig.entries > 0 ->
                    append("已经数到 ${tooBig.entries} 条还没数完，超过了默认上限 ${tooBig.limits.maxEntries} 条。")
                tooBig != null && tooBig.bytes > 0L && tooBig.entries > 0 ->
                    append("包里有 ${tooBig.entries} 条、解开约 ${tooBig.bytes / 1048576}MB，")
                tooBig != null && tooBig.bytes > 0L ->
                    append("这个包 ${tooBig.bytes / 1048576}MB，")
                else -> append("这个包比默认上限大，")
            }
            append("确认来源可信就整包导入 —— 边解边导，不会把整包一次读进内存。")
        },
        onDismissRequest = { state.cancelBigImport() },
    ) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill(
                    "取消",
                    onClick = { state.cancelBigImport() },
                    modifier = Modifier.weight(1f),
                )
                PrimaryPill(
                    text = "整包导入",
                    modifier = Modifier.weight(1f),
                    onClick = { state.confirmBigImport() },
                )
            }
        }
    }

    // 压缩包带密码：直接在这儿输，不用先自己解压
    val locked = state.importPasswordFor
    var pwd by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    com.skyfire.piano.ui.kit.WindowDialog(
        show = locked != null,
        title = "压缩包有密码",
        summary = "「${locked.orEmpty()}」加了密码。密码只在本机解包时用，不会上传。",
        onDismissRequest = {
            pwd = ""
            state.cancelImportPassword()
        },
    ) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            com.skyfire.piano.ui.kit.TextField(
                value = pwd,
                onValueChange = { pwd = it },
                label = "密码",
                useLabelAsPlaceholder = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill(
                    "取消",
                    onClick = {
                        pwd = ""
                        state.cancelImportPassword()
                    },
                    modifier = Modifier.weight(1f),
                )
                PrimaryPill(
                    text = "解密并导入",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val p = pwd
                        pwd = ""
                        state.submitImportPassword(p)
                    },
                )
            }
        }
    }
}

@Composable
private fun Count(label: String, value: Int, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            value.toString(),
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}
