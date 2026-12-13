package com.skyfire.piano.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.skyfire.piano.data.SheetImport
import com.skyfire.piano.data.StoragePaths
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.SettingRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import android.content.Intent

/** 小工具：把别的格式转成 txt，默认放进 Sky音乐/转换输出 */
@Composable
internal fun ToolsScreen(state: MainState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    // 默认输出到 Sky音乐/转换输出，不再直接塞进曲库
    val defaultOutDir = remember { StoragePaths.convertDir() }

    var busy by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf<List<String>>(emptyList()) }
    // 加密包：拿着包名和这批 uri 等用户输密码
    var askPwd by remember { mutableStateOf<String?>(null) }
    var pwdDraft by remember { mutableStateOf("") }
    var pendingUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var outTree by remember { mutableStateOf(state.prefs.toolOutTree) }
    var outName by remember {
        mutableStateOf(state.prefs.toolOutName ?: StoragePaths.CONVERT_DIR_NAME)
    }

    val dirPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // 拿到长期读写了，免得重启后就失效
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        outTree = uri.toString()
        outName = treeDisplayName(ctx, uri)
        state.prefs.toolOutTree = uri.toString()
        state.prefs.toolOutName = outName
        state.toast("转换结果会放到「$outName」")
    }

    // 转换一批：password 非空时用来解加密 zip
    val convertAll: (List<Uri>, String?) -> Unit = { uris, password ->
        if (uris.isNotEmpty()) {
            busy = true
            log = emptyList()
            scope.launch {
                val lines = ArrayList<String>()
                var okSongs = 0
                var okFiles = 0
                var failed = 0
                var lockedName: String? = null
                var fellBackAny = false
                withContext(Dispatchers.IO) {
                    for (uri in uris) {
                        val name = displayName(ctx, uri) ?: "未命名"
                        val tmp = File(ctx.cacheDir, "tool_" + name.replace(Regex("[\\\\/:*?\"<>|]"), "_"))
                        val copied = runCatching {
                            ctx.contentResolver.openInputStream(uri)?.use { input ->
                                tmp.outputStream().use { input.copyTo(it) }
                            } != null
                        }.getOrDefault(false)
                        if (!copied) {
                            failed++
                            lines.add("$name → 读不出来")
                            continue
                        }
                        // 带密码的压缩包：先问密码，别硬解
                        val zipBytes = if (name.lowercase().let { n ->
                                com.skysheet.Archive.EXT.any { n.endsWith(it) }
                            }
                        ) runCatching { tmp.readBytes() }.getOrNull() else null
                        if (zipBytes != null && password == null && com.skysheet.Archive.isEncrypted(zipBytes)) {
                            lockedName = name
                            tmp.delete()
                            break
                        }
                        var reason = ""
                        val made = SheetImport.convert(ctx, tmp, onError = { reason = it }, password = password)
                        tmp.delete()
                        if (made.isEmpty()) {
                            failed++
                            lines.add("$name → 认不出来${if (reason.isBlank()) "" else "（$reason）"}")
                            continue
                        }
                        var saved = 0
                        var why = ""
                        var fellBack = false
                        val tree = outTree?.let { runCatching { it.toUri() }.getOrNull() }
                        made.forEach { src ->
                            // 自定义目录优先，写不进去就退回转换输出 —— 别让转出来的东西白扔
                            var done = tree != null && runCatching { writeIntoSaf(ctx, tree, src) }
                                .onFailure { why = it.message ?: it.toString() }
                                .getOrDefault(false)
                            if (!done) {
                                if (tree != null) {
                                    fellBack = true
                                    fellBackAny = true
                                }
                                done = runCatching {
                                    val target = uniqueTarget(defaultOutDir.apply { mkdirs() }, src.name)
                                    target.parentFile?.mkdirs()
                                    src.copyTo(target, overwrite = true).length() > 0
                                }.onFailure { if (why.isBlank()) why = it.message ?: it.toString() }
                                    .getOrDefault(false)
                            }
                            if (done) saved++
                        }
                        okFiles++
                        okSongs += saved
                        lines.add(
                            when {
                                saved == 0 -> "$name → 转出 ${made.size} 首，一个都没存进去" +
                                    if (why.isBlank()) "" else "（$why）"
                                fellBack -> "$name → $saved 首（自定义目录写不进去，改存转换输出）"
                                else -> "$name → $saved 首"
                            }
                        )
                    }
                }
                log = lines
                busy = false
                if (fellBackAny) {
                    // 那个目录已经写不进去了（文件夹被删/权限丢了），别一直挂着失效的
                    outTree = null
                    state.prefs.toolOutTree = null
                    state.prefs.toolOutName = null
                    outName = StoragePaths.CONVERT_DIR_NAME
                    state.toast("自定义输出目录失效了，已改回转换输出")
                }
                if (lockedName != null) {
                    pendingUris = uris
                    askPwd = lockedName
                    return@launch
                }
                state.toast(
                    when {
                        okSongs == 0 && failed > 0 -> "都没转成功，看看下面的原因"
                        failed > 0 -> "转了 $okSongs 首，$failed 个没认出来"
                        else -> "转了 $okSongs 首，已放进转换输出"
                    }
                )
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        convertAll(uris, null)
    }

    SubPage(
        state = state,
        key = "tools",
        title = "格式转换",
        subtitle = "js / json / zip / 其他谱面 → txt",
        onBack = onBack,
    ) { mod ->
        Column(mod) {
            Spacer(Modifier.height(4.dp))
            GroupCard {
                SettingRow(
                    title = "输出目录",
                    subtitle = if (outTree == null) "默认：${defaultOutDir.absolutePath}" else outName,
                    trailing = {
                        Text(
                            if (outTree == null) "改 ›" else "换 ›",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    },
                    onClick = { dirPicker.launch(null) },
                )
                DividerLine()
                if (outTree != null) {
                    SettingRow(
                        title = "改回转换输出",
                        subtitle = "转换结果重新放进 ${StoragePaths.CONVERT_DIR_NAME}",
                        onClick = {
                            outTree = null
                            outName = StoragePaths.CONVERT_DIR_NAME
                            state.prefs.toolOutTree = null
                            state.prefs.toolOutName = null
                            state.toast("已改回转换输出")
                        },
                    )
                    DividerLine()
                }
                SettingRow(
                    title = "选文件转换",
                    subtitle = "可以多选；转好的 txt 放进上面那个目录",
                )
                DividerLine()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PrimaryPill(
                        text = if (busy) "转换中…" else "选择文件",
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                        onClick = { picker.launch(arrayOf("*/*")) },
                    )
                    GhostPill(
                        text = "清空记录",
                        modifier = Modifier.weight(0.6f),
                        onClick = { log = emptyList() },
                    )
                }
            }

            if (log.isNotEmpty()) {
                SectionHeader("结果")
                GroupCard {
                    log.forEachIndexed { i, line ->
                        if (i > 0) DividerLine()
                        Text(
                            text = line,
                            fontSize = 12.sp,
                            fontWeight = if (line.contains("→") && !line.contains("认不出来") && !line.contains("读不出来"))
                                FontWeight.Medium else FontWeight.Normal,
                            color = if (line.contains("→") && !line.contains("认不出来") && !line.contains("读不出来"))
                                colors.onSurface else colors.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        )
                    }
                }
            }

            SectionHeader("说明")
            GroupText(
                "· 认得 txt / json / js（AutoJS 脚本）/ zip（整包谱面）\n" +
                    "· zip 里有多首会拆成多个 txt\n" +
                    "· 同名不覆盖：自动加 (2)、(3)\n" +
                    "· 转换全在本机做，不联网"
            )
            Spacer(Modifier.height(20.dp))
        }
    }
    com.skyfire.piano.ui.kit.WindowDialog(
        show = askPwd != null,
        title = "压缩包有密码",
        summary = "「${askPwd.orEmpty()}」加了密码。密码只在本机解包时用，不会上传。",
        onDismissRequest = {
            askPwd = null
            pwdDraft = ""
            pendingUris = emptyList()
            state.toast("没输密码，这个包先跳过了")
        },
    ) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            com.skyfire.piano.ui.kit.TextField(
                value = pwdDraft,
                onValueChange = { pwdDraft = it },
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
                        askPwd = null
                        pwdDraft = ""
                        pendingUris = emptyList()
                    },
                    modifier = Modifier.weight(1f),
                )
                PrimaryPill(
                    text = "解密并转换",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val p = pwdDraft
                        val uris = pendingUris
                        pwdDraft = ""
                        askPwd = null
                        pendingUris = emptyList()
                        if (p.isNotBlank()) convertAll(uris, p)
                    },
                )
            }
        }
    }
}

@Composable
private fun GroupText(text: String) {
    val colors = MiuixTheme.colorScheme
    GroupCard {
        Text(
            text = text,
            fontSize = 12.sp,
            color = colors.onSurfaceVariantSummary,
            modifier = Modifier.padding(16.dp),
        )
    }
}

private fun displayName(ctx: Context, uri: Uri): String? = runCatching {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

/** 往 SAF 选中的目录里写一个文件；同名就加 (2)、(3) */
private fun writeIntoSaf(ctx: Context, tree: Uri, src: File): Boolean {
    val bytes = runCatching { src.readBytes() }.getOrNull() ?: return false
    var name = src.name
    // 选目录拿到的是 tree URI（/tree/<treeId>），createDocument 要的是「文档」URI。
    // 直接把 tree 丢进去，DocumentsContract.getDocumentId() 会抛 Invalid URI —— 以前就这么错的。
    val parent = if (android.provider.DocumentsContract.isTreeUri(tree)) {
        val docId = runCatching {
            android.provider.DocumentsContract.getTreeDocumentId(tree)
        }.getOrNull() ?: return false
        android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, docId)
    } else {
        tree
    }
    var doc = android.provider.DocumentsContract.createDocument(
        ctx.contentResolver, parent, "text/plain", name,
    )
    // createDocument 会自己处理重名（生成 "名字 (1).txt"），这里不用额外循环
    if (doc == null) {
        name = src.name.substringBeforeLast('.') + "_" + System.currentTimeMillis() + ".txt"
        doc = android.provider.DocumentsContract.createDocument(
            ctx.contentResolver, parent, "text/plain", name,
        )
    }
    val target = doc ?: return false
    return runCatching {
        ctx.contentResolver.openOutputStream(target)?.use { it.write(bytes) } != null
    }.getOrDefault(false)
}

private fun treeDisplayName(ctx: Context, uri: Uri): String = runCatching {
    val docId = android.provider.DocumentsContract.getTreeDocumentId(uri)
    val docUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(uri, docId)
    ctx.contentResolver.query(docUri, null, null, null, null)?.use { c ->
        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
    }
}.getOrNull() ?: "自定义目录"

private fun uniqueTarget(dir: File, name: String): File {
    val base = name.substringBeforeLast('.')
    val ext = name.substringAfterLast('.', "txt")
    var f = File(dir, name)
    var i = 2
    while (f.exists()) {
        f = File(dir, "$base($i).$ext")
        i++
    }
    return f

}
