package com.skyfire.piano.ui

import com.skyfire.piano.ui.kit.Glyphs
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
import com.skyfire.piano.platform.Logx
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
import com.skyfire.piano.ui.theme.LocalSkyUiEngine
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

