package com.skyfire.piano.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.data.CloudApi
import com.skyfire.piano.data.mergeSorted
import com.skyfire.piano.data.CloudApis
import com.skyfire.piano.data.CloudLibrary
import com.skyfire.piano.data.CloudIndexCache
import com.skyfire.piano.data.CloudPlugin
import com.skyfire.piano.data.CloudPluginCheck
import com.skyfire.piano.data.CloudPluginStore
import com.skyfire.piano.data.CloudSearch
import com.skyfire.piano.data.CloudSync
import com.skyfire.piano.data.CloudTls
import com.skyfire.piano.data.KeyCheck
import com.skyfire.piano.core.Logx
import com.skyfire.piano.core.sheet.SheetParser
import com.skyfire.piano.ui.kit.applePage
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.edgeFade
import com.skyfire.piano.ui.components.EmptyBlock
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.HeaderSpacer
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.SettingRow
import com.skyfire.piano.ui.components.TabHeader
import com.skyfire.piano.ui.components.rememberCollapse
import com.skyfire.piano.ui.kit.AppleChip
import com.skyfire.piano.ui.kit.AppleText
import com.skyfire.piano.ui.kit.LocalSkyUiEngine
import com.itos.coui.backdrop.couiBackdrop
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.kit.TextField
import com.skyfire.piano.ui.kit.appleSurface
import com.skyfire.piano.ui.theme.LocalAppleTokens
import com.skyfire.piano.ui.theme.ThemeEngine
import com.skyfire.piano.ui.kit.WindowDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.tapHaptic
import com.skyfire.piano.ui.kit.SkyHaptics

/**
 * 二级页/全屏页的根节点用它兜底：子控件没消费的点击和拖动到这里就截断，
 * 不再穿透到下面的 HorizontalPager / 底栏。否则点搜索框旁边的提示文字时，
 * 事件会落到下层的分类 chip 上，看起来像“随机跳到了别的界面”。
 */
internal fun Modifier.consumeUnhandledPointers(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            event.changes.forEach { if (!it.isConsumed) it.consume() }
        }
    }
}

/**
 * 云曲库插件：安装 zip、管理密钥、浏览/下载云曲库。
 *
 * 插件不执行代码；本页只是把插件声明的 API 交给内置的两种客户端。
 * 下载的谱面会落到当前曲库目录，之后照常走本地扫描/播放。
 */
@Composable
internal fun CloudPluginsScreen(state: MainState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MiuixTheme.colorScheme

    // 插件列表与安装包目录都缓存到 MainState：进入本页不再重复读盘/解密；
    // 安装、删除、改密钥等操作后由 refresh() 主动失效。
    val plugins = state.cloudPlugins
    val packs = state.cloudPacks
    val loadingPlugins = state.cloudPluginsLoading && plugins.isEmpty()
    LaunchedEffect(Unit) {
        state.ensureCloudPluginList()
        state.ensureCloudPacks()
    }
    var busy by remember { mutableStateOf(false) }
    var keyTarget by remember { mutableStateOf<CloudPlugin?>(null) }
    var keyDraft by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<CloudPlugin?>(null) }
    var tlsTarget by remember { mutableStateOf<CloudPlugin?>(null) }
    var tlsStatus by remember { mutableStateOf<CloudTls.Status?>(null) }
    var tlsPassword by remember { mutableStateOf("") }
    var pendingTls by remember { mutableStateOf<CloudPluginStore.InstallResult?>(null) }
    var pendingTlsPassword by remember { mutableStateOf("") }
    var checkBusy by remember { mutableStateOf(false) }
    var checkTarget by remember { mutableStateOf<CloudPlugin?>(null) }
    var checkReport by remember { mutableStateOf<CloudPluginCheck.Report?>(null) }

    fun refresh() {
        state.reloadCloudPluginList()
        state.ensureCloudPacks(force = true)
    }

    fun keyCheckSuffix(check: KeyCheck): String = when (check) {
        is KeyCheck.Verified -> "，密钥已验证"
        is KeyCheck.Unreachable -> "，密钥暂无法验证"
        is KeyCheck.Rejected -> "，密钥校验失败"
        is KeyCheck.NotUsed -> ""
        KeyCheck.NoKey -> ""
    }

    fun runCheck(plugin: CloudPlugin) {
        if (checkBusy) return
        checkBusy = true
        checkTarget = plugin
        state.toast("正在自检「${plugin.name}」…")
        scope.launch {
            val report = withContext(Dispatchers.IO) { CloudPluginCheck.run(ctx, plugin) }
            checkBusy = false
            checkReport = report
        }
    }

    fun openTls(plugin: CloudPlugin) {
        tlsTarget = plugin
        tlsStatus = CloudTls.status(ctx, plugin.id)
        tlsPassword = ""
    }

    fun importTlsCa(plugin: CloudPlugin, uri: android.net.Uri) {
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("文件打不开")
                    CloudTls.installCa(ctx, plugin.id, bytes)
                }
            }
            result.onSuccess {
                tlsStatus = CloudTls.status(ctx, plugin.id)
                state.toast("CA 已导入，仅对这个插件生效")
            }.onFailure {
                state.toast("CA 导入失败：${it.message ?: "不是有效证书"}")
            }
        }
    }

    fun importTlsClient(plugin: CloudPlugin, uri: android.net.Uri) {
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("文件打不开")
                    CloudTls.installClientCert(ctx, plugin.id, bytes, tlsPassword)
                }
            }
            result.onSuccess {
                tlsStatus = CloudTls.status(ctx, plugin.id)
                state.toast("客户端证书已导入")
            }.onFailure {
                state.toast("客户端证书导入失败：${it.message ?: "口令或 p12 不正确"}")
            }
        }
    }

    val tlsCaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = tlsTarget
        if (uri != null && target != null) importTlsCa(target, uri)
    }
    val tlsClientPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = tlsTarget
        if (uri != null && target != null) importTlsClient(target, uri)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        ctx.contentResolver.openInputStream(uri)?.use {
                            CloudPluginStore.install(ctx, it, uri.lastPathSegment ?: "云曲库插件")
                        } ?: throw IllegalStateException("文件打不开")
                    }
                }
                busy = false
                result.onSuccess { installed ->
                    refresh()
                    state.toast("已安装「${installed.plugin.name}」" + keyCheckSuffix(installed.keyCheck))
                    if (installed.bundledClientCert != null) {
                        pendingTlsPassword = ""
                        pendingTls = installed
                    }
                }.onFailure {
                    Logx.log("云曲库", "安装失败：${it.message}")
                    state.toast("安装失败：${it.message ?: "不是有效的云曲库插件"}")
                }
            }
        }
    }

    fun installPack(file: java.io.File) {
        scope.launch {
            busy = true
            val result = runCatching {
                withContext(Dispatchers.IO) { CloudPluginStore.installFile(ctx, file) }
            }
            busy = false
            result.onSuccess { installed ->
                refresh()
                state.toast("已安装「${installed.plugin.name}」" + keyCheckSuffix(installed.keyCheck))
                if (installed.bundledClientCert != null) {
                    pendingTlsPassword = ""
                    pendingTls = installed
                }
            }.onFailure {
                Logx.log("云曲库", "安装失败：${it.message}")
                state.toast("安装失败：${it.message ?: "不是有效的云曲库插件"}")
            }
        }
    }

    SubPage(
        state = state,
        key = "cloud",
        title = "云曲库",
        subtitle = "安装插件后可读取云端曲谱",
        onBack = onBack,
    ) { mod ->
        Column(mod) {
            Spacer(Modifier.height(4.dp))

            SectionHeader("已安装插件")
            GroupCard {
                if (loadingPlugins) {
                    SettingRow(
                        title = "正在读取插件列表…",
                    )
                } else if (plugins.isEmpty()) {
                    SettingRow(
                        title = "尚未安装插件",
                        subtitle = "支持从 ZIP 安装插件",
                    )
                } else {
                    plugins.forEachIndexed { index, plugin ->
                        if (index > 0) DividerLine()
                        SettingRow(
                            title = plugin.name,
                            // 插件自带的 description 太长，列表里只留主机和密钥状态
                            subtitle = buildString {
                                append(plugin.host)
                                append(" · ")
                                append(plugin.scheme)
                                if (plugin.key.isNotBlank()) {
                                    append(" · 密钥")
                                    append(if (plugin.keyVerifiedAt > 0) "已验证" else "未验证")
                                }
                            },
                            trailing = {
                                Text(
                                    "打开",
                                    fontSize = 12.sp,
                                    color = colors.primary,
                                    fontWeight = FontWeight.Medium,
                                )
                            },
                            onClick = {
                                state.cloudViewPlugin = plugin
                                state.sub = "cloudview"
                            },
                        )
                        DividerLine()
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                GhostPill(
                                    "自检",
                                    onClick = { runCheck(plugin) },
                                    modifier = Modifier.weight(1f),
                                )
                                GhostPill(
                                    "TLS",
                                    onClick = { openTls(plugin) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                GhostPill(
                                    "密钥",
                                    onClick = {
                                        keyTarget = plugin
                                        keyDraft = plugin.key
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                GhostPill(
                                    "删除",
                                    onClick = { deleteTarget = plugin },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            SectionHeader("安装")
            GroupCard {
                SettingRow(
                    title = if (busy) "正在安装…" else "从 zip 安装",
                    subtitle = "插件仅包含声明式配置，不执行代码",
                    trailing = {
                        Text("选择", fontSize = 12.sp, color = colors.primary)
                    },
                    onClick = {
                        if (!busy) picker.launch(arrayOf("application/zip", "application/octet-stream"))
                    },
                )
                DividerLine()
                SettingRow(
                    title = "导出插件模板",
                    subtitle = "生成 cloud-plugin.template.json 到插件目录",
                    trailing = { Text("导出", fontSize = 12.sp, color = colors.primary) },
                    onClick = {
                        val file = runCatching { CloudPluginStore.exportTemplate() }.getOrNull()
                        state.toast(if (file != null) "已导出到 ${file.absolutePath}" else "导出失败")
                    },
                )
                if (packs.isNotEmpty()) {
                    DividerLine()
                    packs.forEachIndexed { index, file ->
                        if (index > 0) DividerLine()
                        SettingRow(
                            title = file.name,
                            subtitle = "插件目录里的包，点一下直接安装",
                            trailing = { Text("安装", fontSize = 12.sp, color = colors.primary) },
                            onClick = { if (!busy) installPack(file) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "插件目录：${CloudPluginStore.packDir().absolutePath}\n" +
                    "也可将 ZIP 文件放入该目录。",
                fontSize = 11.sp,
                color = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(20.dp))
        }
    }

    val target = keyTarget
    if (target != null) {
        WindowDialog(
            show = true,
            title = "更新鉴权密钥",
            summary = "${target.name} 取谱签名用；换了 Key 在这里改",
            onDismissRequest = { keyTarget = null },
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                TextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it },
                    label = "鉴权密钥",
                    useLabelAsPlaceholder = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "密钥仅保存在本机；留空表示不使用签名。",
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostPill("取消", onClick = { keyTarget = null }, modifier = Modifier.weight(1f))
                    PrimaryPill(
                        text = "保存",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val id = target.id
                            keyTarget = null
                            scope.launch {
                                busy = true
                                // 校验要访问插件声明的服务器，必须离开主线程
                                val result = runCatching {
                                    withContext(Dispatchers.IO) {
                                        CloudPluginStore.updateKey(ctx, id, keyDraft)
                                    }
                                }
                                busy = false
                                val update = result.getOrNull()
                                when {
                                    result.isFailure -> state.toast(
                                        "密钥保存失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
                                    )
                                    update == null || update.plugin == null -> state.toast(
                                        when (val c = update?.check) {
                                            is KeyCheck.Rejected -> "密钥未保存：${c.message.take(80)}"
                                            else -> "插件已不存在"
                                        }
                                    )
                                    else -> {
                                        refresh()
                                        state.toast(
                                            when (val c = update.check) {
                                                is KeyCheck.Verified -> "密钥已更新，并已通过服务器验证"
                                                is KeyCheck.Unreachable -> "密钥已保存，但暂时无法验证：${c.message.take(60)}"
                                                is KeyCheck.NotUsed -> "密钥已保存（插件声明里没有使用 {key}）"
                                                KeyCheck.NoKey -> "密钥已清空"
                                                is KeyCheck.Rejected -> "密钥未保存"
                                            }
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    val report = checkReport
    if (report != null) {
        WindowDialog(
            show = true,
            title = "插件自检",
            summary = "${report.pluginName} · ${report.errors} 个错误 / ${report.warnings} 项注意",
            onDismissRequest = { checkReport = null },
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                report.items.forEach { item ->
                    val tone = when (item.level) {
                        CloudPluginCheck.Level.ERROR -> androidx.compose.ui.graphics.Color(0xFFB3261E)
                        CloudPluginCheck.Level.WARN -> androidx.compose.ui.graphics.Color(0xFFB26A00)
                        CloudPluginCheck.Level.OK -> colors.primary
                        CloudPluginCheck.Level.INFO -> colors.onSurfaceVariantSummary
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(
                            item.level.label,
                            fontSize = 11.sp,
                            color = tone,
                            modifier = Modifier.width(40.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                item.detail,
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariantSummary,
                                lineHeight = 17.sp,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("关闭", onClick = { checkReport = null }, modifier = Modifier.weight(1f))
                PrimaryPill(
                    text = if (checkBusy) "自检中…" else "重新自检",
                    modifier = Modifier.weight(1f),
                    onClick = { checkTarget?.let { runCheck(it) } },
                )
            }
        }
    }

    val toDelete = deleteTarget
    if (toDelete != null) {
        WindowDialog(
            show = true,
            title = "删除「${toDelete.name}」？",
            summary = "仅删除插件配置，已下载的谱面会保留。",
            onDismissRequest = { deleteTarget = null },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("取消", onClick = { deleteTarget = null }, modifier = Modifier.weight(1f))
                PrimaryPill(
                    text = "删除",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        CloudPluginStore.delete(ctx, toDelete.id)
                        deleteTarget = null
                        refresh()
                        state.toast("插件已删除")
                    },
                )
            }
        }
    }

    val installPending = pendingTls
    if (installPending != null) {
        WindowDialog(
            show = true,
            title = "写入客户端证书密钥",
            summary = "${installPending.plugin.name} 自带 client.p12；现在输入口令，避免之后忘记导致 TLS 不生效。",
            onDismissRequest = { pendingTls = null },
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text(
                    "插件内的证书不会明文写日志；口令只保存到 App 私有目录。",
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(10.dp))
                TextField(
                    value = pendingTlsPassword,
                    onValueChange = { pendingTlsPassword = it },
                    label = "p12 口令 / 证书密钥",
                    useLabelAsPlaceholder = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostPill(
                        "稍后（不推荐）",
                        onClick = {
                            pendingTls = null
                            state.toast("插件已安装；TLS 客户端证书未启用")
                        },
                        modifier = Modifier.weight(1f),
                    )
                    PrimaryPill(
                        text = "写入",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val bytes = installPending.bundledClientCert ?: return@PrimaryPill
                            scope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) {
                                        CloudTls.installClientCert(
                                            ctx,
                                            installPending.plugin.id,
                                            bytes,
                                            pendingTlsPassword,
                                        )
                                    }
                                }
                                result.onSuccess {
                                    pendingTls = null
                                    tlsStatus = CloudTls.status(ctx, installPending.plugin.id)
                                    state.toast("客户端证书已启用")
                                }.onFailure {
                                    state.toast("写入失败：${it.message ?: "口令或 p12 不正确"}")
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    val tls = tlsTarget
    if (tls != null) {
        val current = tlsStatus ?: CloudTls.status(ctx, tls.id)
        WindowDialog(
            show = true,
            title = "TLS 证书 · ${tls.name}",
            summary = "仅对该插件生效；证书保存在应用私有目录，不写入系统证书库。",
            onDismissRequest = { tlsTarget = null },
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text(
                    "CA：" + if (current.hasCa) "已导入" else "未导入（继续使用系统 CA）",
                    fontSize = 12.sp,
                    color = colors.onSurface,
                )
                Text(
                    "客户端证书：" + if (current.hasClientCert) "已导入" else "未导入",
                    fontSize = 12.sp,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "自签服务器需要导入 CA；服务端要求 mTLS 时再导入 client.p12。",
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(8.dp))
                TextField(
                    value = tlsPassword,
                    onValueChange = { tlsPassword = it },
                    label = "p12 口令（导入客户端证书时用）",
                    useLabelAsPlaceholder = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostPill(
                        "导入 CA",
                        onClick = {
                            tlsCaPicker.launch(
                                arrayOf(
                                    "application/x-x509-ca-cert",
                                    "application/x-pem-file",
                                    "application/octet-stream",
                                    "*/*",
                                ),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                    GhostPill(
                        "导入客户端证书",
                        onClick = {
                            tlsClientPicker.launch(
                                arrayOf(
                                    "application/x-pkcs12",
                                    "application/octet-stream",
                                    "*/*",
                                ),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostPill(
                        "清除",
                        onClick = {
                            CloudTls.clear(ctx, tls.id)
                            tlsStatus = CloudTls.status(ctx, tls.id)
                            state.toast("已清除该插件的 TLS 证书")
                        },
                        modifier = Modifier.weight(1f),
                    )
                    PrimaryPill(
                        text = "完成",
                        onClick = { tlsTarget = null },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CloudBrowserScreen(state: MainState, plugin: CloudPlugin, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MiuixTheme.colorScheme
    val listState = rememberLazyListState()
    val collapse = rememberCollapse(listState)
    val api = remember(plugin) { CloudApis.forPlugin(plugin) }

    var songs by remember { mutableStateOf<List<String>>(emptyList()) }
    // 6 万条列表的过滤折表；只在 songs 变化时算一次，按键过滤走 CloudSearch.filter。
    val songsFold = remember(songs) { CloudSearch.fold(songs) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var downloading by remember { mutableStateOf<String?>(null) }
    var playingName by remember { mutableStateOf<String?>(null) }
    var hasMore by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<String>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchHasMore by remember { mutableStateOf(false) }
    var searchLoadingMore by remember { mutableStateOf(false) }
    var searchPage by remember { mutableIntStateOf(1) }
    var favoriteOnly by remember { mutableStateOf(false) }
    val localFavorites = remember(plugin.id, state.cloudFavoritesRev) {
        state.localCloudFavoritesFor(plugin.id)
    }
    val remoteFavorites = remember(plugin.id, state.cloudFavoritesRev) {
        state.remoteCloudFavoritesFor(plugin.id)
    }
    val favorites = localFavorites + remoteFavorites

    LaunchedEffect(plugin.id, plugin.key) {
        loading = true
        error = null
        // 有本地索引就先亮出来，再后台刷新；不要为了一次网络请求整页空白。
        val cached = withContext(Dispatchers.IO) { CloudIndexCache.read(ctx, plugin.id) }
        if (cached != null) {
            songs = cached.songs
            hasMore = cached.hasMore
            loading = false
        }
        // 和主界面/悬浮窗一致：声明了版本接口就先比版本，一样就不再拉全量索引。
        // 以前这里无条件 api.list()，每次进插件预览都重下 1.14 MB + 重写缓存。
        val hasVersionPath = plugin.indexVersionPath.isNotBlank()
        val remoteVersion = if (cached != null && hasVersionPath) {
            withContext(Dispatchers.IO) {
                runCatching { api.indexVersion() }.getOrNull()
            }
        } else null
        var versionHint: String? = null
        when (val plan = CloudSync.plan(cached != null, hasVersionPath, cached?.version, remoteVersion)) {
            CloudSync.Plan.UseCache -> {
                loading = false
                return@LaunchedEffect
            }
            is CloudSync.Plan.Fetch -> versionHint = plan.versionHint
        }
        val result = runCatching {
            withContext(Dispatchers.IO) {
                api.list { partial ->
                    // 分页插件第一页到了就先显示；回调在 IO 线程，切回主线程。
                    scope.launch {
                        songs = partial
                        loading = false
                    }
                }
            }
        }
        result.onSuccess { all ->
            songs = all
            hasMore = api.canLoadMore
            loading = false
            val version = versionHint ?: if (plugin.indexVersionPath.isNotBlank()) {
                runCatching { withContext(Dispatchers.IO) { api.indexVersion() } }.getOrNull()
            } else null
            withContext(Dispatchers.IO) {
                CloudIndexCache.write(ctx, plugin.id, version ?: "static", all, api.canLoadMore)
            }
        }.onFailure {
            loading = false
            // 有缓存时不要用错误遮住已经能看的列表
            if (songs.isEmpty()) error = it.message ?: "读取云曲库失败"
        }
    }

    LaunchedEffect(query, plugin.id, plugin.key) {
        val q = query.trim()
        searchError = null
        if (q.isBlank() || !api.canSearch) {
            searchResults = null
            searching = false
            searchHasMore = false
            searchLoadingMore = false
            searchPage = 1
            return@LaunchedEffect
        }
        searching = true
        searchHasMore = false
        searchLoadingMore = false
        searchPage = 1
        delay(350)
        val result = runCatching { withContext(Dispatchers.IO) { api.search(q, 1, 200) } }
        searching = false
        result.onSuccess {
            searchResults = it
            searchHasMore = it.size >= 200
        }.onFailure {
            searchResults = null
            searchHasMore = false
            searchError = it.message ?: "搜索失败"
        }
    }

    val filtered = remember(songs, songsFold, query, searchResults, favoriteOnly, favorites) {
        if (favoriteOnly) {
            favorites.sorted()
        } else {
            val remote = searchResults
            if (remote != null) {
                remote
            } else {
                CloudSearch.filter(songs, songsFold, query)
            }
        }
    }

    fun download(name: String) {
        if (downloading != null || playingName != null) return
        scope.launch {
            downloading = name
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val raw = api.fetch(name)
                    CloudLibrary.save(ctx, state.prefs, plugin, name, raw)
                }
            }
            downloading = null
            result.onSuccess { file ->
                // 下载完只进详情页，保持暂停；播放必须由用户自己点。
                // 带上云端身份：二级页的星星写的是 cloud_favorites，回到这个列表才亮。
                val opened = runCatching { state.openDownloadedFile(file, CloudRef(plugin.id, name)) }
                opened.onSuccess {
                    state.toast("已下载到云曲库，进入暂停预览")
                }.onFailure {
                    state.toast("已下载，但打开预览失败：${it.message ?: "未知错误"}")
                }
                // 云曲库文件不进本地曲库目录，别为此重扫两万首本地谱面。
            }.onFailure {
                state.toast("下载失败：${it.message ?: "未知错误"}")
            }
        }
    }

    fun play(name: String) {
        // 「点曲名」也走下载/复用 + 打开详情页，避免云端谱面直接开弹。
        download(name)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(applePage(colors.background))
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            HeaderSpacer()
            TextField(
                value = query,
                onValueChange = { query = it },
                label = "搜索云端曲名",
                useLabelAsPlaceholder = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CloudCategoryChip(
                    text = "收藏 ${favorites.size}",
                    selected = favoriteOnly,
                    onClick = { favoriteOnly = !favoriteOnly },
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = when {
                        loading -> "正在读取云曲库…"
                        searchError != null -> "搜索失败"
                        searching -> "正在搜索云端…"
                        error != null -> "读取失败"
                        searchResults != null -> "搜索到 ${filtered.size} 首"
                        query.isBlank() -> "共 ${songs.size} 首"
                        else -> "匹配 ${filtered.size} / ${songs.size} 首"
                    },
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "通用引擎 · ${plugin.scheme}",
                    fontSize = 11.sp,
                    color = colors.primary,
                )
            }
            Text(
                "点击曲名保存并进入预览；右侧「下载」仅保存到云曲库",
                fontSize = 10.5.sp,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp, bottom = 2.dp),
            )
            val err = error
            val searchErr = searchError
            if (searchErr != null && query.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                GroupCard {
                    Column(Modifier.padding(16.dp)) {
                        Text("搜索失败", fontSize = 14.sp, color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(searchErr, fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                    }
                }
            } else if (err != null) {
                Spacer(Modifier.height(12.dp))
                GroupCard {
                    Column(Modifier.padding(16.dp)) {
                        Text("读取失败", fontSize = 14.sp, color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(err, fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                        Spacer(Modifier.height(12.dp))
                        PrimaryPill(
                            text = "重试",
                            onClick = {
                                loading = true
                                error = null
                                scope.launch {
                                    runCatching { withContext(Dispatchers.IO) { api.list() } }
                                        .onSuccess { songs = it; loading = false }
                                        .onFailure { loading = false; error = it.message ?: "读取失败" }
                                }
                            },
                        )
                    }
                }
            } else if (!loading && filtered.isEmpty()) {
                Spacer(Modifier.height(20.dp))
                Text(
                    when {
                        favoriteOnly -> "这个云曲库还没有收藏"
                        songs.isEmpty() -> "云端曲库是空的"
                        else -> "没有匹配「${query.trim()}」的曲名"
                    },
                    fontSize = 13.sp,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                lazyItems(filtered, key = { it }) { name ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .tapHaptic(enabled = playingName == null && downloading == null) { play(name) }
                            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = cloudDisplayName(name),
                            fontSize = 13.sp,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .tapHaptic {
                                    if (remoteFavorites.contains(name) && !localFavorites.contains(name)) {
                                        state.toast("这是插件提供的云端收藏")
                                    } else {
                                        val added = state.toggleCloudFavorite(plugin.id, name)
                                        state.toast(if (added) "已收藏云端曲" else "已取消收藏")
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(17.dp)) {
                                Glyphs.Star(
                                    if (favorites.contains(name)) colors.primary else colors.onSurfaceVariantSummary,
                                    favorites.contains(name),
                                )
                            }
                        }
                        Text(
                            text = when {
                                playingName == name -> "读取中…"
                                downloading == name -> "下载中…"
                                else -> "下载"
                            },
                            fontSize = 12.sp,
                            color = if (playingName == null && downloading == null) colors.primary else colors.onSurfaceVariantSummary,
                            modifier = Modifier
                                .tapHaptic(enabled = playingName == null && downloading == null) { download(name) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
                if (hasMore && searchResults == null && query.isBlank()) {
                    item(key = "browser_more") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .tapHaptic(enabled = !loadingMore) {
                                    if (loadingMore) return@tapHaptic
                                    loadingMore = true
                                    scope.launch {
                                        val result = runCatching {
                                            withContext(Dispatchers.IO) { api.loadMore() }
                                        }
                                        loadingMore = false
                                        result.onSuccess { added ->
                                            val merged = if (added.isEmpty()) songs
                                            else withContext(Dispatchers.Default) { mergeSorted(songs, added) }
                                            songs = merged
                                            hasMore = api.canLoadMore
                                        }.onFailure {
                                            state.toast("加载更多失败：${it.message ?: "未知错误"}")
                                        }
                                    }
                                }
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (loadingMore) "正在加载更多…" else "加载更多（已显示 ${songs.size} 首）",
                                fontSize = 12.sp,
                                color = if (loadingMore) colors.onSurfaceVariantSummary else colors.primary,
                            )
                        }
                    }
                }
                if (searchResults != null && searchHasMore) {
                    item(key = "browser_search_more") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .tapHaptic(enabled = !searchLoadingMore) {
                                    if (searchLoadingMore) return@tapHaptic
                                    val keyword = query.trim()
                                    if (keyword.isEmpty()) return@tapHaptic
                                    val next = searchPage + 1
                                    searchLoadingMore = true
                                    scope.launch {
                                        val result = runCatching {
                                            withContext(Dispatchers.IO) { api.search(keyword, next, 200) }
                                        }
                                        searchLoadingMore = false
                                        result.onSuccess { added ->
                                            if (query.trim() == keyword) {
                                                searchResults = (searchResults.orEmpty() + added).distinct().sorted()
                                                searchPage = next
                                                searchHasMore = added.size >= 200
                                            }
                                        }.onFailure {
                                            if (query.trim() == keyword) {
                                                searchError = it.message ?: "加载更多搜索结果失败"
                                            }
                                        }
                                    }
                                }
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (searchLoadingMore) {
                                    "正在加载更多搜索结果…"
                                } else {
                                    "加载更多搜索结果（已显示 ${searchResults?.size ?: 0} 首）"
                                },
                                fontSize = 12.sp,
                                color = if (searchLoadingMore) colors.onSurfaceVariantSummary else colors.primary,
                            )
                        }
                    }
                }

            }
        }
        TabHeader(
            title = plugin.name,
            subtitle = "通用引擎 · ${plugin.scheme} · ${songs.size} 首",
            collapse = collapse,
            modifier = Modifier.align(Alignment.TopStart),
            onBack = onBack,
        )
    }
}


/** 云曲库管理页 → 某个插件的预览；作为独立二级页，预测性返回能正确回到插件列表。 */
@Composable
internal fun CloudPreviewScreen(state: MainState, onBack: () -> Unit) {
    val plugin = state.cloudViewPlugin
    if (plugin == null) {
        androidx.compose.runtime.LaunchedEffect(Unit) { onBack() }
        return
    }
    CloudBrowserScreen(state = state, plugin = plugin, onBack = onBack)
}

/**
 * 主界面独立的「云曲库」tab 页。
 *
 * 插件列表就是分类：几个云曲库几个 chip；点曲名下载到 Sky音乐/云曲库/<插件>/
 * 并进入和本地曲库相同的预览页，不自动开弹。已下载的同名文件直接复用。
 */
@Composable
internal fun CloudTab(state: MainState, bottomInset: Dp = 76.dp) {
    val colors = MiuixTheme.colorScheme
    val engineNow = LocalSkyUiEngine.current
    val listState = rememberLazyListState()
    val collapse = rememberCollapse(listState)
    val plugins = state.cloudPlugins
    val selected = state.cloudPlugin
    val remoteSearch = state.cloudSearchResults
    var favoriteOnly by remember { mutableStateOf(false) }
    val localCloudFavorites = remember(selected?.id, state.cloudFavoritesRev) {
        selected?.let { state.localCloudFavoritesFor(it.id) } ?: emptySet()
    }
    val remoteCloudFavorites = remember(selected?.id, state.cloudFavoritesRev) {
        selected?.let { state.remoteCloudFavoritesFor(it.id) } ?: emptySet()
    }
    val cloudFavorites = localCloudFavorites + remoteCloudFavorites
    // 6 万条列表的过滤折表；只在曲库变化时算一次，按键过滤不再走 ignoreCase 扫描。
    val cloudSongsFold = remember(state.cloudSongs) { CloudSearch.fold(state.cloudSongs) }
    val filtered = remember(state.cloudSongs, cloudSongsFold, state.query, remoteSearch, favoriteOnly, cloudFavorites) {
        if (favoriteOnly) {
            cloudFavorites.sorted()
        } else if (remoteSearch != null) {
            remoteSearch
        } else {
            CloudSearch.filter(state.cloudSongs, cloudSongsFold, state.query)
        }
    }
    val groups = remember(filtered) { filtered.chunked(20) }

    LaunchedEffect(state.cloudEnabled, state.sub) {
        if (state.cloudEnabled && state.sub == null) state.ensureCloudLoaded()
    }

    LaunchedEffect(state.query, selected?.id, state.cloudLoading) {
        if (state.cloudEnabled) state.searchCloud(state.query)
    }

    Box(
        Modifier.fillMaxSize().background(
            if (state.backdrop == "none") applePage(colors.background) else androidx.compose.ui.graphics.Color.Transparent,
        ),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 0.dp,
                bottom = bottomInset + 16.dp,
            ),
        ) {
            item(key = "head") { HeaderSpacer() }
            item(key = "cats") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    CloudFixedTab(
                        text = "收藏 ${cloudFavorites.size}",
                        selected = favoriteOnly,
                        onClick = {
                            SkyHaptics.tick()
                            favoriteOnly = !favoriteOnly
                        },
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f)) {
                        CloudTabsBar(
                            labels = plugins.map { cloudChipLabel(it.name) },
                            selectedIndex = selected?.let { plugins.indexOf(it) } ?: -1,
                            onSelect = { i -> plugins.getOrNull(i)?.let { state.selectCloudPlugin(it) } },
                            fadeColor = if (state.backdrop == "none") applePage(colors.background) else androidx.compose.ui.graphics.Color.Transparent,
                        )
                    }
                }
                if (plugins.isEmpty()) {
                    Text(
                        "尚未安装云曲库插件",
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
            item(key = "search") {
                TextField(
                    value = state.query,
                    onValueChange = { state.query = it },
                    label = "搜索云端曲名",
                    useLabelAsPlaceholder = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
            }
            if (!state.cloudEnabled) {
                item(key = "off") {
                    EmptyBlock("云曲库未开启", "到设置里打开云曲库并阅读联网提示")
                }
            } else if ((state.cloudLoading || state.cloudPluginsLoading) && filtered.isEmpty()) {
                item(key = "loading") {
                    EmptyBlock(
                        if (state.cloudPluginsLoading) "正在读取插件列表…" else "正在读取云端曲库…",
                        "点选曲目后才会下载",
                    )
                }
            } else {
                val err = state.cloudError
                val searchErr = state.cloudSearchError
                if (searchErr != null && state.query.isNotBlank()) {
                    item(key = "search_error") {
                        EmptyBlock("云端搜索失败", searchErr)
                    }
                } else if (state.cloudSearching && state.query.isNotBlank() && remoteSearch == null) {
                    item(key = "search_loading") {
                        EmptyBlock("正在搜索云端曲库…", "搜索全部云端曲目")
                    }
                } else if (err != null) {
                    item(key = "error") {
                        EmptyBlock("云曲库读取失败", err)
                    }
                } else if (filtered.isEmpty()) {
                    item(key = "empty") {
                        EmptyBlock(
                            if (favoriteOnly) "这个云曲库还没有收藏" else if (state.cloudSongs.isEmpty()) "云端曲库是空的" else "没有匹配的云曲名",
                            if (plugins.isEmpty()) "请先安装云曲库插件" else if (favoriteOnly) "点击右侧星标收藏" else "请尝试其他关键词",
                        )
                    }
                } else {
                    items(groups.size, key = { "cg$it" }) { gi ->
                        val group = groups[gi]
                        Column {
                            if (gi == 0) {
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    SectionHeader(
                                        if (remoteSearch != null) {
                                            "搜索到 ${filtered.size} 首"
                                        } else {
                                            "共 ${filtered.size} 首"
                                        },
                                        Modifier.weight(1f),
                                    )
                                    Text(
                                        if (state.cloudSearching) "搜索中…" else "刷新",
                                        fontSize = 11.sp,
                                        color = colors.primary,
                                        modifier = Modifier
                                            .tapHaptic { state.refreshCloud() }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            GroupCard {
                                group.forEachIndexed { i, name ->
                                    CloudTabRow(
                                        name = name,
                                        busy = state.cloudBusy == name,
                                        favorite = cloudFavorites.contains(name),
                                        onFavorite = {
                                            if (remoteCloudFavorites.contains(name) &&
                                                !localCloudFavorites.contains(name)
                                            ) {
                                                state.toast("这是插件提供的云端收藏")
                                            } else {
                                                val added = state.toggleCloudFavorite(name)
                                                state.toast(if (added) "已收藏云端曲" else "已取消收藏")
                                            }
                                        },
                                        onClick = { state.openCloudSong(name) },
                                    )
                                    if (i != group.lastIndex) DividerLine()
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                    if (remoteSearch == null && (state.cloudHasMore || state.cloudLoadingMore)) {
                        item(key = "more") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .tapHaptic(enabled = !state.cloudLoadingMore) {
                                        state.loadMoreCloud()
                                    }
                                    .padding(vertical = 13.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (state.cloudLoadingMore) {
                                        "正在加载更多…"
                                    } else {
                                        "加载更多"
                                    },
                                    fontSize = 12.sp,
                                    color = if (state.cloudLoadingMore) {
                                        colors.onSurfaceVariantSummary
                                    } else {
                                        colors.primary
                                    },
                                )
                            }
                        }
                    }
                    if (remoteSearch != null && (state.cloudSearchHasMore || state.cloudSearchLoadingMore)) {
                        item(key = "search_more") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .tapHaptic(enabled = !state.cloudSearchLoadingMore) {
                                        state.loadMoreCloudSearch()
                                    }
                                    .padding(vertical = 13.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (state.cloudSearchLoadingMore) {
                                        "正在加载更多搜索结果…"
                                    } else {
                                        "加载更多"
                                    },
                                    fontSize = 12.sp,
                                    color = if (state.cloudSearchLoadingMore) {
                                        colors.onSurfaceVariantSummary
                                    } else {
                                        colors.primary
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        TabHeader(
            title = "云曲库",
            subtitle = when {
                !state.cloudEnabled -> "未开启"
                state.cloudPluginsLoading -> "正在读取插件列表…"
                state.cloudLoading -> "正在读取…"
                favoriteOnly && selected != null -> "${selected.name} · 收藏 ${cloudFavorites.size} 首"
                favoriteOnly -> "收藏 ${cloudFavorites.size} 首"
                selected != null -> "${selected.name} · ${state.cloudSongs.size} 首"
                else -> "安装插件后可读取云端谱面"
            },
            collapse = collapse,
            modifier = Modifier.align(Alignment.TopStart),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp, end = 16.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val canUploadFavorites = selected?.let {
                it.favoritesSync.isNotBlank() &&
                    (it.favoritesSyncPath.isNotBlank() || it.favoritesPath.isNotBlank())
            } == true
            if (canUploadFavorites) {
                val label = if (state.cloudFavoritesUploading) "上传中…" else "上传收藏"
                if (engineNow == ThemeEngine.MATERIAL) {
                    androidx.compose.material3.TextButton(
                        onClick = { state.syncCloudFavoritesNow() },
                    ) {
                        Text(label, fontSize = 13.sp)
                    }
                } else {
                    top.yukonga.miuix.kmp.basic.TextButton(
                        com.skyfire.piano.i18n.I18n.tr(label),
                        onClick = { state.syncCloudFavoritesNow() },
                        insideMargin = PaddingValues(horizontal = 10.dp),
                        colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColors(
                            color = androidx.compose.ui.graphics.Color.Transparent,
                            textColor = colors.primary,
                        ),
                    )
                }
            }
            if (engineNow == ThemeEngine.MATERIAL) {
                androidx.compose.material3.TextButton(onClick = { state.sub = "cloud" }) {
                    Text("管理插件", fontSize = 13.sp)
                }
            } else {
                top.yukonga.miuix.kmp.basic.TextButton(
                    com.skyfire.piano.i18n.I18n.tr("管理插件"),
                    onClick = { state.sub = "cloud" },
                    insideMargin = PaddingValues(horizontal = 10.dp),
                    colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColors(
                        color = androidx.compose.ui.graphics.Color.Transparent,
                        textColor = colors.primary,
                    ),
                )
            }
        }
    }
}

@Composable
private fun CloudTabsBar(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    fadeColor: androidx.compose.ui.graphics.Color,
) {
    if (labels.isEmpty()) return
    val engine = LocalSkyUiEngine.current
    val miuix = MiuixTheme.colorScheme
    if (engine == ThemeEngine.COUI && android.os.Build.VERSION.SDK_INT >= 34) {
        CouiCloudTabs(
            labels = labels,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            pageColor = miuix.background,
        )
        return
    }
    val scrollIndex = selectedIndex.coerceIn(0, labels.lastIndex)
    when (engine) {
        ThemeEngine.MATERIAL -> {
            val scroll = rememberScrollState()
            androidx.compose.material3.PrimaryScrollableTabRow(
                selectedTabIndex = scrollIndex,
                modifier = Modifier
                    .fillMaxWidth()
                    .edgeFade(scroll.value > 0, scroll.value < scroll.maxValue, fadeColor),
                scrollState = scroll,
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                edgePadding = 0.dp,
                divider = {},
            ) {
                labels.forEachIndexed { i, label ->
                    androidx.compose.material3.Tab(
                        selected = selectedIndex == i,
                        onClick = { SkyHaptics.tick(); onSelect(i) },
                        text = { Text(label, fontSize = 13.sp, maxLines = 1) },
                    )
                }
            }
        }
        ThemeEngine.APPLE -> {
            val scroll = rememberScrollState()
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scroll)
                    .edgeFade(scroll.value > 0, scroll.value < scroll.maxValue, fadeColor),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                labels.forEachIndexed { i, label ->
                    AppleChip(
                        text = label,
                        onClick = { onSelect(i) },
                        selected = selectedIndex == i,
                    )
                }
            }
        }
        else -> {
            val listState = rememberLazyListState()
            androidx.compose.foundation.lazy.LazyRow(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .edgeFade(listState.canScrollBackward, listState.canScrollForward, fadeColor),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(labels.size, key = { "ct$it" }) { i ->
                    CloudPill(
                        text = labels[i],
                        selected = selectedIndex == i,
                        onClick = { onSelect(i) },
                    )
                }
            }
        }
    }
}

/**
 * COUI 引擎的分类条：收藏固定在最左，插件标签用 COUI 的 ChipTab 横向排。
 *
 * ChipTab 需要一块不透明的兄弟背景源。这里只录一块与页面同色的平铺层做采样，
 * 不额外绘制背景（分类条本身仍然透出页面/背景图），采样节点和 ChipTab 是兄弟关系。
 */
@androidx.annotation.RequiresApi(34)
@Composable
private fun CouiCloudTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    pageColor: androidx.compose.ui.graphics.Color,
) {
    val source = com.itos.coui.backdrop.rememberCouiBackdrop(
        drawSource = { drawRect(pageColor) },
    )
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .matchParentSize()
                .couiBackdrop(source),
        )
        androidx.compose.foundation.lazy.LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(labels.size, key = { "coui-chip$it" }) { i ->
                com.itos.coui.chip.ChipTab(
                    modifier = Modifier.height(40.dp),
                    selected = selectedIndex == i,
                    onClick = { onSelect(i) },
                    label = labels[i],
                    backdrop = source,
                    textStyle = com.itos.coui.chip.CouiChipTabDefaults.textStyle.copy(
                        fontSize = 15.sp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun CloudPill(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    top.yukonga.miuix.kmp.basic.Button(
        onClick = onClick,
        cornerRadius = 12.dp,
        minWidth = 0.dp,
        minHeight = 38.dp,
        insideMargin = PaddingValues(horizontal = 17.dp),
        colors = if (selected) {
            top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColorsPrimary()
        } else {
            top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColors(
                color = colors.surfaceVariant,
                contentColor = colors.onSurfaceSecondary,
            )
        },
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun CloudFixedTab(text: String, selected: Boolean, onClick: () -> Unit) {
    when (LocalSkyUiEngine.current) {
        ThemeEngine.MATERIAL -> androidx.compose.material3.FilterChip(
            selected = selected,
            onClick = onClick,
            label = { Text(text, fontSize = 13.sp, maxLines = 1) },
        )
        ThemeEngine.APPLE -> AppleChip(text = text, onClick = onClick, selected = selected)
        else -> CloudPill(text = text, selected = selected, onClick = onClick)
    }
}

@Composable
private fun CloudCategoryChip(
    text: String,
    selected: Boolean,
    subtle: Boolean = false,
    onClick: () -> Unit,
) {
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        AppleChip(text = text, onClick = onClick, selected = selected, subtle = subtle)
        return
    }
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(
                when {
                    selected -> colors.primary
                    subtle -> colors.surfaceVariant.copy(alpha = 0.55f)
                    else -> colors.surfaceVariant
                }
            )
            .tapHaptic { onClick() }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) colors.onPrimary else colors.onSurfaceSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun CloudTabRow(
    name: String,
    busy: Boolean,
    favorite: Boolean,
    onFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        val ink = LocalAppleTokens.current
        Row(
            Modifier
                .fillMaxWidth()
                .tapHaptic(enabled = !busy) { onClick() }
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ink.fill),
                contentAlignment = Alignment.Center,
            ) {
                Text("♫", fontSize = 16.sp, color = ink.tint)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                AppleText(
                    cloudDisplayName(name),
                    fontSize = 13,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                AppleText(
                    if (busy) "正在下载并解析…" else "云端谱面",
                    color = ink.inkSoft,
                    fontSize = 10,
                    maxLines = 1,
                )
            }
            Box(
                Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .tapHaptic { onFavorite() },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(17.dp)) {
                    Glyphs.Star(if (favorite) ink.tint else ink.inkSoft, favorite)
                }
            }
            Text(
                text = if (busy) "处理中…" else "预览",
                fontSize = 15.sp,
                color = if (busy) ink.inkFaint else ink.tint,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        return
    }
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .tapHaptic(enabled = !busy) { onClick() }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.primary.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            Text("♫", fontSize = 16.sp, color = colors.primary)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = cloudDisplayName(name),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (busy) "正在下载并解析…" else "云端谱面",
                fontSize = 10.5.sp,
                color = colors.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .tapHaptic { onFavorite() },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(17.dp)) {
                Glyphs.Star(
                    if (favorite) colors.primary else colors.onSurfaceVariantSummary,
                    favorite,
                )
            }
        }
        Text(
            text = if (busy) "处理中…" else "预览",
            fontSize = 12.sp,
            color = if (busy) colors.onSurfaceVariantSummary else colors.primary,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

private fun cloudChipLabel(name: String): String =
    name.removeSuffix("云曲库").removeSuffix("曲库").ifBlank { name }.take(6)

/** 小鱼索引名形如「曲名 #123.txt」，界面只显示曲名；文件名由 CloudLibrary 再剥一次。 */
private val CLOUD_ID_SUFFIX = Regex("""\s*#\d+\s*$""")

fun cloudDisplayName(name: String): String =
    name.substringBeforeLast('.').replace(CLOUD_ID_SUFFIX, "").trim().ifBlank { "云端谱面" }
