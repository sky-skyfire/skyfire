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
internal fun CloudBrowserScreen(state: MainState, plugin: CloudPlugin, onBack: () -> Unit) {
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
