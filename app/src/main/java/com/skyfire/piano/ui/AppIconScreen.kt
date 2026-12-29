package com.skyfire.piano.ui

import android.graphics.BitmapFactory
import com.skyfire.piano.i18n.I18n
import com.skyfire.piano.platform.LauncherIcon
import com.skyfire.piano.platform.LauncherIcons
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.R
import com.skyfire.piano.data.AppIconEntry
import com.skyfire.piano.data.AppIconPack
import com.skyfire.piano.data.AppIconPacks
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.SettingRow
import com.skyfire.piano.ui.kit.Switch
import com.skyfire.piano.ui.kit.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.tapHaptic

/**
 * 应用图标页：内置图标（alias 切换）+ 图标包（固定快捷方式）。
 *
 * 预览一律自己画（渐变 + 前景矢量 / 解码后的 Bitmap），不要用 painterResource 直接吃
 * adaptive-icon，否则会抛 IllegalArgumentException。
 */
@Composable
internal fun AppIconScreen(state: MainState, onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val prefs = state.prefs
    val scope = rememberCoroutineScope()
    // 应用名走 stringResource，跟着 Configuration 变化刷新（LocalContext.getString 不会）
    val appName = stringResource(R.string.app_name)

    var packs by remember { mutableStateOf<List<AppIconPack>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var importing by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<AppIconPack?>(null) }

    var iconId by remember { mutableStateOf(prefs.appIcon) }
    var dynamicColor by remember { mutableStateOf(prefs.appIconDynamic) }

    suspend fun reload() {
        packs = AppIconPacks.load(context)
        loading = false
    }
    LaunchedEffect(Unit) { reload() }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            scope.launch {
                val result = AppIconPacks.import(context, uri)
                importing = false
                result
                    .onSuccess { count ->
                        Toast.makeText(context, I18n.tr("已导入 $count 个图标"), Toast.LENGTH_SHORT).show()
                        reload()
                    }
                    .onFailure {
                        Toast.makeText(context, I18n.tr("没能导入：${it.message ?: "压缩包格式不对"}"), Toast.LENGTH_LONG).show()
                    }
            }
        }
    }

    SubPage(
        state = state,
        key = "appicon",
        title = "应用图标",
        subtitle = "内置图标切 alias；自定义图片走桌面快捷方式",
        onBack = onBack,
    ) { _ ->
        Spacer(Modifier.height(12.dp))

        SectionHeader("动态取色")
        GroupCard {
            SettingRow(
                title = "跟随系统取色",
                subtitle = "Android 13+ 桌面会按壁纸给图标染色；关掉保持原色",
                trailing = {
                    Switch(
                        checked = dynamicColor,
                        onCheckedChange = { value ->
                            dynamicColor = value
                            prefs.appIconDynamic = value
                            LauncherIcons.apply(context, LauncherIcons.find(iconId), value)
                        },
                    )
                },
                onClick = {
                    val value = !dynamicColor
                    dynamicColor = value
                    prefs.appIconDynamic = value
                    LauncherIcons.apply(context, LauncherIcons.find(iconId), value)
                },
            )
        }

        SectionHeader("内置图标")
        GroupCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                BuiltinGrid(
                    selectedId = iconId,
                    onSelect = { icon ->
                        if (icon.id != iconId) {
                            iconId = icon.id
                            prefs.appIcon = icon.id
                            LauncherIcons.apply(context, icon, dynamicColor)
                            Toast.makeText(context, I18n.tr("已切换图标，桌面可能需要片刻刷新"), Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }

        SectionHeader("自定义图标")
        GroupCard {
            SettingRow(
                title = if (importing) "正在导入…" else "导入图标包",
                subtitle = "ZIP 里放 PNG / WebP / JPG，最多 64 张；每张会裁成正方形",
                trailing = {
                    Text(
                        text = if (importing) "请稍候" else "导入",
                        fontSize = 14.sp,
                        color = if (importing) colors.onSurfaceVariantSummary else colors.primary,
                    )
                },
                onClick = {
                    if (!importing) {
                        importLauncher.launch(
                            arrayOf(
                                "application/zip",
                                "application/x-zip",
                                "application/x-zip-compressed",
                                "application/octet-stream",
                            ),
                        )
                    }
                },
            )
        }

        if (loading) {
            Text(
                text = "正在读取图标包…",
                fontSize = 12.sp,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            )
        } else if (packs.isEmpty()) {
            Text(
                text = "还没有图标包。导入一个 ZIP 后，每张图都能单独「添加到桌面」。",
                fontSize = 12.sp,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            )
        } else {
            packs.forEach { pack ->
                Spacer(Modifier.height(12.dp))
                PackCard(
                    pack = pack,
                    onPin = { entry ->
                        scope.launch {
                            val bitmap = AppIconPacks.loadBitmap(context, pack, entry)
                            if (bitmap == null) {
                                Toast.makeText(context, I18n.tr("读不出这张图"), Toast.LENGTH_SHORT).show()
                            } else {
                                AppIconShortcut.pin(
                                    context = context,
                                    key = "${pack.id}_${entry.id}",
                                    label = I18n.tr(appName),
                                    bitmap = bitmap,
                                )
                            }
                        }
                    },
                    onDelete = { pendingDelete = pack },
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "受 Android 限制，应用无法把启动器图标动态替换成任意图片：" +
                "内置图标会切换应用本身的启动器图标，自定义图片会以桌面快捷方式的形式添加。",
            fontSize = 12.sp,
            color = colors.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 8.dp),
        )

        pendingDelete?.let { pack ->
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = { androidx.compose.material3.Text(I18n.tr("删除图标包")) },
                text = { androidx.compose.material3.Text(I18n.tr("「${pack.name}」里的 ${pack.icons.size} 张图会一起删掉；桌面上已经添加的快捷方式不受影响。")) },
                confirmButton = {
                    Text(
                        text = "删除",
                        fontSize = 14.sp,
                        color = colors.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .tapHaptic {
                                pendingDelete = null
                                scope.launch {
                                    AppIconPacks.delete(context, pack.id)
                                        .onSuccess { reload() }
                                        .onFailure { Toast.makeText(context, I18n.tr("删除失败"), Toast.LENGTH_SHORT).show() }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                },
                dismissButton = {
                    Text(
                        text = "取消",
                        fontSize = 14.sp,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .tapHaptic { pendingDelete = null }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                },
            )
        }
    }
}

@Composable
private fun BuiltinGrid(selectedId: String, onSelect: (LauncherIcon) -> Unit) {
    val colors = MiuixTheme.colorScheme
    LauncherIcons.all.chunked(4).forEach { row ->
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            row.forEach { icon ->
                val selected = icon.id == selectedId
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(icon.colorStart), Color(icon.colorEnd)),
                                ),
                            )
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) colors.primary else colors.outline.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(16.dp),
                            )
                            .tapHaptic { onSelect(icon) },
                    ) {
                        Image(
                            painter = painterResource(icon.foregroundRes),
                            contentDescription = I18n.tr(icon.label),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = icon.label,
                        fontSize = 11.sp,
                        color = if (selected) colors.primary else colors.onSurfaceVariantSummary,
                    )
                }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun PackCard(pack: AppIconPack, onPin: (AppIconEntry) -> Unit, onDelete: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    GroupCard {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = pack.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${pack.icons.size} 个图标",
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
                Text(
                    text = "删除",
                    fontSize = 13.sp,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .tapHaptic { onDelete() }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            pack.icons.chunked(4).forEach { row ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    row.forEach { entry ->
                        Box(Modifier.weight(1f)) { PackIcon(pack, entry, onPin) }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun PackIcon(pack: AppIconPack, entry: AppIconEntry, onPin: (AppIconEntry) -> Unit) {
    val context = LocalContext.current
    val file = remember(pack.id, entry.fileName) { AppIconPacks.iconFile(context, pack, entry) }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
        }
    }
    Box {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(MiuixTheme.colorScheme.surface)
                .tapHaptic { onPin(entry) },
        ) {
            val image = bitmap
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = entry.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 4.dp, y = 4.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text("＋", fontSize = 12.sp, color = Color.White)
        }
    }
}
