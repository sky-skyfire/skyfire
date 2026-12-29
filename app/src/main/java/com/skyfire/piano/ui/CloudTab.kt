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
internal fun CloudTabsBar(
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
internal fun CouiCloudTabs(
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
internal fun CloudPill(text: String, selected: Boolean, onClick: () -> Unit) {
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
internal fun CloudFixedTab(text: String, selected: Boolean, onClick: () -> Unit) {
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
internal fun CloudCategoryChip(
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
internal fun CloudTabRow(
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

