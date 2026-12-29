package com.skyfire.piano.ui.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.core.PlayState
import com.skyfire.piano.core.sheet.SustainMode
import com.skyfire.piano.data.CloudPlugin
import com.skyfire.piano.data.CloudSearch
import com.skyfire.piano.data.SongInfo
import com.skyfire.piano.ui.kit.Glyphs
import com.skyfire.piano.ui.overlay.formatMs
import com.skyfire.piano.ui.overlay.speedLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.Slider
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.kit.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.max
import com.skyfire.piano.ui.components.edgeFade
import com.skyfire.piano.ui.kit.tapHaptic

/**
 * 悬浮面板，两级：
 *  - 一级「选谱」：搜索 + 全部/收藏筛选 + 列表，点一首就开弹并跳二级；
 *  - 二级「控制」：窄条竖向排布（不挡琴键），进度/播放/停止/速度/延音，左上角返回一级。
 *
 * 没加载过曲子时从一级开，已加载则直接进二级。标题行整条是拖动区。
 * 搜索框要弹输入法，所以窗口焦点由 [onFocusChange] 通知 Service 切换（平时保持不可聚焦，避免抢游戏的焦点）。
 */
@Composable
fun PanelContent(
    screenHDp: Float,
    panelTopDp: Float,
    state: PlayState,
    songs: List<SongInfo>,
    favorites: Set<String>,
    loadingSongs: Boolean,
    cloudEnabled: Boolean,
    cloudPlugins: List<CloudPlugin>,
    cloudPluginId: String?,
    cloudMode: Boolean,
    cloudSongs: List<String>,
    cloudSongsFold: List<String>,
    cloudLoading: Boolean,
    cloudError: String?,
    cloudBusy: String?,
    cloudSearchResults: List<String>? = null,
    cloudSearching: Boolean = false,
    cloudSearchError: String? = null,
    cloudLocalFavorites: Set<String>,
    cloudRemoteFavorites: Set<String>,
    cloudDownloaded: Set<String> = emptySet(),
    onToggleCloudFavorite: (String) -> Unit,
    onDrag: (Float, Float) -> Unit,
    onCollapse: () -> Unit,
    onClose: () -> Unit,
    onToggle: () -> Unit,
    onStop: () -> Unit,
    onSeek: (Long) -> Unit,
    onSpeed: (Float) -> Unit,
    onSustain: (SustainMode) -> Unit,
    onLayoutR3: () -> Unit,
    showLayoutR3: Boolean,
    onFavorite: () -> Unit,
    onPick: (SongInfo) -> Unit,
    onSelectCloud: (CloudPlugin) -> Unit,
    onLocalCloud: () -> Unit,
    onPickCloud: (String) -> Unit,
    onRefreshCloud: () -> Unit,
    onCloudSearch: (String) -> Unit,
    onCalibrate: () -> Unit,
    onAutoCalibrate: () -> Unit,
    onRefreshSongs: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    level: Int,
    onLevelChange: (Int) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    // 一级里收藏过滤：默认全部
    var onlyFavorites by rememberSaveable { mutableStateOf(false) }
    val cloudOn = cloudEnabled && cloudMode
    // 退出云端时把「只看收藏」一起清掉：否则从云端收藏切回本地会只剩本地收藏（多半为空），
    // 抽屉里看起来就像曲库显示异常。
    LaunchedEffect(cloudOn) {
        if (!cloudOn) onlyFavorites = false
    }
    val cloudFavorites = remember(cloudLocalFavorites, cloudRemoteFavorites) {
        cloudLocalFavorites + cloudRemoteFavorites
    }
    // 播放中 PlayState 每 ~250ms 更新一次，会重组整个面板；20k 首曲库如果每次
    // 都重新 filter/count，滚动和开面板都会掉帧。按输入缓存，只在真的变化时重算。
    val localFavoriteCount = remember(songs, favorites) {
        songs.count { it.path in favorites }
    }
    val localSongs = remember(songs, favorites, onlyFavorites, searchQuery) {
        songs.filter { s ->
            (!onlyFavorites || s.path in favorites) && queryMatcher(s)
        }
    }
    val shownCloud = remember(onlyFavorites, cloudFavorites, cloudSearchResults, cloudSongs, cloudSongsFold, searchQuery) {
        if (onlyFavorites) {
            cloudFavorites.sorted()
        } else {
            cloudSearchResults ?: CloudSearch.filter(cloudSongs, cloudSongsFold, searchQuery)
        }
    }

    // 切换插件后把当前关键词重新交给服务端搜一次（小鱼不能只过滤前两页）。
    LaunchedEffect(cloudOn, cloudPluginId) {
        if (cloudOn) onCloudSearch(searchQuery)
    }

    // 屏高由 Service 用 currentWindowMetrics 传进来：悬浮窗里的 LocalConfiguration
    // 横屏时可能还报竖屏的值，按它算面板会整个超出屏幕，底部按钮被裁掉
    // 面板是浮在 y 处的，可用高度得把这段让出去，不然卡片底部会伸到屏幕外面，
    // 标定/刷新两个按钮就只剩一条边
    val cardMaxH = (screenHDp - panelTopDp - 16f).coerceAtLeast(180f)
    val listMaxH = (cardMaxH * 0.55f).coerceIn(96f, 320f).dp
    Card(
        modifier = Modifier
            .width(if (level == 0) 300.dp else 180.dp)
            .heightIn(max = cardMaxH.dp),
        cornerRadius = 22.dp,
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(
            color = colors.surface.copy(alpha = OverlayUi.panelAlpha.coerceIn(0.40f, 1f)),
        ),
    ) {
        // heightIn 让 Column 有上界，列表用 weight 吃掉剩余空间，底部按钮不会被挤掉
        Column(
            Modifier
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .heightIn(max = (cardMaxH - 20f).dp)
        ) {
            if (level == 0) {
                LibraryHeader(
                    count = if (cloudOn) (cloudSearchResults?.size ?: cloudSongs.size) else songs.size,
                    title = if (cloudOn) {
                        cloudPlugins.firstOrNull { it.id == cloudPluginId }?.name ?: "云曲库"
                    } else "选谱",
                    favoriteCount = if (cloudOn) cloudFavorites.size else localFavoriteCount,
                    favoritesOnly = onlyFavorites,
                    onToggleFavorites = { onlyFavorites = !onlyFavorites },
                    onDrag = onDrag,
                    onCollapse = {
                        onFocusChange(false)
                        onCollapse()
                    },
                    onClose = {
                        onFocusChange(false)
                        onClose()
                    },
                )
                Spacer(Modifier.height(8.dp))
                SearchRow(
                    onFocusChange = onFocusChange,
                    onQueryChange = onCloudSearch,
                )
                Spacer(Modifier.height(8.dp))
                FilterChips(
                    total = songs.size,
                    cloudEnabled = cloudEnabled,
                    cloudPlugins = cloudPlugins,
                    cloudPluginId = cloudPluginId,
                    cloudMode = cloudOn,
                    onSelectCloud = onSelectCloud,
                    onLocal = onLocalCloud,
                )
                Spacer(Modifier.height(6.dp))
                val cloudAvailable = cloudEnabled && cloudPlugins.isNotEmpty()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .pointerInput(cloudOn, cloudAvailable, cloudPluginId, cloudPlugins) {
                            var totalX = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { totalX = 0f },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    totalX += dragAmount
                                },
                                onDragCancel = { totalX = 0f },
                                onDragEnd = {
                                    val threshold = 48.dp.toPx()
                                    if (totalX <= -threshold && !cloudOn && cloudAvailable) {
                                        val plugin = cloudPlugins.firstOrNull { it.id == cloudPluginId }
                                            ?: cloudPlugins.firstOrNull()
                                        if (plugin != null) onSelectCloud(plugin)
                                    } else if (totalX >= threshold && cloudOn) {
                                        onLocalCloud()
                                    }
                                    totalX = 0f
                                },
                            )
                        }
                ) {
                    if (!cloudOn) {
                        SongList(
                            modifier = Modifier.fillMaxWidth(),
                            listMaxH = listMaxH,
                            songs = localSongs,
                            loading = loadingSongs,
                            currentPath = state.sheetPath,
                            onlyFavorites = onlyFavorites,
                            onPick = {
                                onFocusChange(false)
                                onPick(it)
                                onLevelChange(1)
                            },
                        )
                    } else {
                        CloudSongList(
                            modifier = Modifier.fillMaxWidth(),
                            listMaxH = listMaxH,
                            songs = shownCloud,
                            loading = cloudLoading || cloudSearching,
                            error = cloudSearchError ?: cloudError,
                            busy = cloudBusy,
                            pluginName = cloudPlugins.firstOrNull { it.id == cloudPluginId }?.name,
                            favorites = cloudFavorites,
                            remoteFavorites = cloudRemoteFavorites,
                            downloaded = cloudDownloaded,
                            onlyFavorites = onlyFavorites,
                            onFavorite = onToggleCloudFavorite,
                            onPick = {
                                onFocusChange(false)
                                onPickCloud(it)
                            },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (cloudOn) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostMini("本地曲库", Modifier.weight(1f)) {
                            onFocusChange(false)
                            // 云端收藏和本地收藏不是同一份，回本地时恢复「全部」
                            onlyFavorites = false
                            onLocalCloud()
                        }
                        GhostMini("刷新云库", Modifier.weight(1f)) {
                            onFocusChange(false)
                            onRefreshCloud()
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // 自动优先：点一下就用截图认出 15 个键，手动那条留给识别不出来的时候
                        GhostMini("自动识别", Modifier.weight(1f)) {
                            onFocusChange(false)
                            onAutoCalibrate()
                        }
                        GhostMini("手动标定", Modifier.weight(1f)) {
                            onFocusChange(false)
                            onCalibrate()
                        }
                        val scanTotal = com.skyfire.piano.platform.ScanProgress.total
                        val scanDone = com.skyfire.piano.platform.ScanProgress.done
                        GhostMini(
                            when {
                                !loadingSongs -> "刷新"
                                scanTotal > 0 -> "读取中 $scanDone/$scanTotal"
                                else -> "读取中…"
                            },
                            Modifier.weight(1f),
                            onRefreshSongs,
                        )
                    }
                }
            } else {
                PlayerHeader(
                    state = state,
                    onDrag = onDrag,
                    onBack = {
                        onFocusChange(false)
                        // 只有真的在弹的时候才收成小球：那会儿面板压着琴键，注入的触摸
                        // 会落在面板上，被盖住的那排就弹不响。暂停/没播都直接回选谱页换曲子
                        if (state.playing) onCollapse() else onLevelChange(0)
                    },
                    onFavorite = onFavorite,
                )
                Spacer(Modifier.height(2.dp))
                PlayerControls(
                    state = state,
                    onToggle = onToggle,
                    onStop = onStop,
                    onSeek = onSeek,
                    onSpeed = onSpeed,
                    onSustain = onSustain,
                    onLayoutR3 = onLayoutR3,
                    showLayoutR3 = showLayoutR3,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GhostMini("收起", Modifier.weight(1f), onCollapse)
                    GhostMini("关闭", Modifier.weight(1f), onClose)
                }
            }
        }
    }
}

/** 搜索词放在文件级（面板重建后仍可用），用 Compose 状态驱动过滤。 */
private var searchQuery by mutableStateOf("")

private fun queryMatcher(song: SongInfo): Boolean {
    val q = searchQuery.trim()
    if (q.isEmpty()) return true
    return song.name.contains(q, ignoreCase = true)
}

// ---------------- 一级：选谱 ----------------

@Composable
private fun LibraryHeader(
    count: Int,
    title: String = "选谱",
    favoriteCount: Int,
    favoritesOnly: Boolean,
    onToggleFavorites: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onCollapse: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .dragArea(onDrag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(16.dp)) { Glyphs.Note(colors.primary) }
        Spacer(Modifier.width(6.dp))
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (count > 0) "$count 首" else "",
            fontSize = 11.sp,
            color = colors.onSurfaceVariantSummary,
        )
        Spacer(Modifier.width(5.dp))
        FilterChip("收藏 $favoriteCount", favoritesOnly, onToggleFavorites)
        Spacer(Modifier.weight(1f))
        RoundIcon(onClick = onCollapse) { Glyphs.ChevronDown(colors.onSurfaceSecondary) }
        RoundIcon(onClick = onClose) { Glyphs.Close(colors.onSurfaceSecondary) }
    }
}

@Composable
private fun SearchRow(
    onFocusChange: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    val kb = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }

    TextField(
        value = searchQuery,
        onValueChange = {
            searchQuery = it
            onQueryChange(it)
        },
        label = "搜索曲名",
        useLabelAsPlaceholder = true,
        singleLine = true,
        textStyle = TextStyle(fontSize = 13.sp, color = colors.onSurface),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { st ->
                if (st.isFocused == focused) return@onFocusChanged
                focused = st.isFocused
                onFocusChange(st.isFocused)
                if (st.isFocused) {
                    // 窗口刚从「不可聚焦」切过来，输入法要等一下才肯弹
                    scope.launch {
                        delay(150)
                        kb?.show()
                    }
                }
            },
    )
}

@Composable
private fun FilterChips(
    total: Int,
    cloudEnabled: Boolean,
    cloudPlugins: List<CloudPlugin>,
    cloudPluginId: String?,
    cloudMode: Boolean,
    onSelectCloud: (CloudPlugin) -> Unit,
    onLocal: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 收藏已经移到标题行；这里只负责本地/云端曲库切换。
        FilterChip("本地 $total", !cloudMode) { onLocal() }
        if (cloudEnabled && cloudPlugins.isNotEmpty()) {
            if (cloudPlugins.size == 1) {
                val plugin = cloudPlugins.first()
                FilterChip(
                    cloudChipLabel(plugin.name),
                    cloudMode && plugin.id == cloudPluginId,
                ) { onSelectCloud(plugin) }
            } else {
                val listState = rememberLazyListState()
                androidx.compose.foundation.lazy.LazyRow(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .edgeFade(listState.canScrollBackward, listState.canScrollForward, MiuixTheme.colorScheme.surface),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(cloudPlugins.size, key = { it }) { i ->
                        val plugin = cloudPlugins[i]
                        FilterChip(
                            cloudChipLabel(plugin.name),
                            cloudMode && plugin.id == cloudPluginId,
                        ) {
                            onSelectCloud(plugin)
                        }
                    }
                }
            }
        }
    }
}

private fun cloudChipLabel(name: String): String =
    name.removeSuffix("云曲库").removeSuffix("曲库").ifBlank { name }.take(6)

/** 小鱼索引名形如「曲名 #123.txt」，面板只显示曲名。 */
private val CLOUD_ID_SUFFIX = Regex("""\s*#\d+\s*$""")

fun cloudDisplayName(name: String): String =
    name.substringBeforeLast('.').replace(CLOUD_ID_SUFFIX, "").trim().ifBlank { "云端谱面" }

@Composable
private fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    top.yukonga.miuix.kmp.basic.Button(
        onClick = onClick,
        modifier = Modifier.height(34.dp),
        cornerRadius = 10.dp,
        minWidth = 0.dp,
        minHeight = 34.dp,
        insideMargin = PaddingValues(horizontal = 12.dp),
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
            fontSize = 12.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun CloudSongList(
    modifier: Modifier = Modifier,
    listMaxH: Dp,
    songs: List<String>,
    loading: Boolean,
    error: String?,
    busy: String?,
    pluginName: String?,
    favorites: Set<String>,
    remoteFavorites: Set<String>,
    downloaded: Set<String>,
    onlyFavorites: Boolean,
    onFavorite: (String) -> Unit,
    onPick: (String) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    when {
        loading && songs.isEmpty() -> Hint("正在读取云端曲库…")
        error != null -> Hint(error)
        songs.isEmpty() -> Hint(
            when {
                pluginName == null -> "尚未安装云曲库插件，请前往「云曲库 → 管理插件」安装"
                onlyFavorites -> "这个云曲库还没有收藏"
                else -> "没有匹配的云端曲名"
            }
        )
        else -> LazyColumn(
            modifier = modifier.heightIn(max = listMaxH),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(songs, key = { it }) { name ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .tapHaptic(enabled = busy == null) { onPick(name) }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = cloudDisplayName(name),
                        fontSize = 12.sp,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .tapHaptic { onFavorite(name) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyphs.Star(
                            if (name in favorites) colors.primary else colors.onSurfaceSecondary,
                            name in favorites,
                        )
                    }
                    Text(
                        text = when {
                            busy == name -> "下载中…"
                            busy != null -> ""
                            // 已下载的曲目点「预览」不会重新请求，标出来省得用户以为要联网
                            com.skyfire.piano.data.CloudLibrary.stemOf(name) in downloaded -> "已下载"
                            else -> "预览"
                        },
                        fontSize = 10.5.sp,
                        color = if (busy == null) colors.primary else colors.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SongList(
    modifier: Modifier = Modifier,
    listMaxH: Dp,
    songs: List<SongInfo>,
    loading: Boolean,
    currentPath: String,
    onlyFavorites: Boolean,
    onPick: (SongInfo) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    when {
        songs.isEmpty() && loading -> Hint(
            when (val t = com.skyfire.piano.platform.ScanProgress.total) {
                0 -> "正在读取乐谱目录…"
                else -> "正在读取乐谱目录… ${com.skyfire.piano.platform.ScanProgress.done} / $t"
            },
        )
        songs.isEmpty() && onlyFavorites -> Hint("暂无收藏，可在二级面板点击星标收藏")
        searchQuery.isNotBlank() && songs.isEmpty() -> Hint("没有匹配「${searchQuery.trim()}」的谱面")
        songs.isEmpty() -> Hint("这个目录里还没有谱面")
        else -> LazyColumn(
            modifier = modifier.heightIn(max = listMaxH),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(songs, key = { it.path }) { song ->
                val current = song.path == currentPath
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (current) colors.primary.copy(alpha = 0.10f) else colors.surface.copy(alpha = 0f))
                        .tapHaptic(enabled = song.playable) { onPick(song) }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = song.name,
                            fontSize = 13.sp,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (song.playable) colors.onSurface else colors.onSurfaceSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = song.error
                                ?: "${song.notes} 音 · ${formatMs(song.durationMs)} · BPM ${formatBpm(song.bpm)}",
                            fontSize = 10.sp,
                            color = if (song.error != null) colors.error else colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(Modifier.size(14.dp)) { Glyphs.ChevronRight(colors.onSurfaceVariantSummary) }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.primary.copy(alpha = 0.06f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, fontSize = 11.sp, color = colors.onSurfaceVariantSummary, textAlign = TextAlign.Center)
    }
}

// ---------------- 二级：控制（窄条） ----------------

@Composable
private fun PlayerHeader(
    state: PlayState,
    onDrag: (Float, Float) -> Unit,
    onBack: () -> Unit,
    onFavorite: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .dragArea(onDrag),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIcon(onClick = onBack) { Glyphs.ChevronLeft(colors.onSurfaceSecondary) }
            Text(
                text = state.title.ifBlank { "未在播放" },
                modifier = Modifier.weight(1f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            RoundIcon(onClick = onFavorite) {
                Glyphs.Star(if (state.favorite) colors.primary else colors.onSurfaceSecondary, state.favorite)
            }
        }
        Text(
            text = "${formatMs(state.progressMs)} / ${formatMs(state.totalMs)}",
            modifier = Modifier.padding(start = 4.dp),
            fontSize = 10.sp,
            color = colors.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun PlayerControls(
    state: PlayState,
    onToggle: () -> Unit,
    onStop: () -> Unit,
    onSeek: (Long) -> Unit,
    onSpeed: (Float) -> Unit,
    onSustain: (SustainMode) -> Unit,
    onLayoutR3: () -> Unit,
    showLayoutR3: Boolean,
) {
    val colors = MiuixTheme.colorScheme
    var dragging by remember { mutableStateOf(false) }
    var localProgress by remember { mutableFloatStateOf(0f) }
    val maxMs = max(1L, state.totalMs)
    val progress = if (dragging) localProgress else state.progressMs.toFloat()

    Slider(
        value = progress,
        onValueChange = {
            dragging = true
            localProgress = it
        },
        onValueChangeFinished = {
            dragging = false
            onSeek(localProgress.toLong())
        },
        valueRange = 0f..maxMs.toFloat(),
        height = 18.dp,
    )

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(colors.primary)
                .tapHaptic { onToggle() },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(16.dp)) {
                if (state.playing) Glyphs.Pause(colors.onPrimary) else Glyphs.Play(colors.onPrimary)
            }
        }
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(colors.secondaryContainer)
                .tapHaptic { onStop() },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(12.dp)) { Glyphs.Stop(colors.onSecondaryContainer) }
        }
        Spacer(Modifier.width(6.dp))
        if (showLayoutR3) {
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(colors.surfaceVariant)
                    .tapHaptic { onLayoutR3() }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("布局\nR3", fontSize = 9.sp, color = colors.onSurfaceSecondary, maxLines = 2)
            }
        }
    }

    Spacer(Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpeedStep(label = "−", onClick = { onSpeed(state.speed - 0.1f) })
        Box(
            modifier = Modifier
                .weight(1f)
                .height(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceVariant)
                .tapHaptic { onSpeed(1f) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = speedLabel(state.speed),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
        }
        SpeedStep(label = "+", onClick = { onSpeed(state.speed + 0.1f) })
    }

    Spacer(Modifier.height(6.dp))

    // 三档延音挤成一行：竖排要吃掉 86dp，横屏时面板高度很金贵
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SustainMode.entries.forEach { m ->
            val selected = m == state.sustain
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(24.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) colors.primary else colors.surfaceVariant)
                    .tapHaptic { onSustain(m) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = m.label,
                    fontSize = 10.sp,
                    color = if (selected) colors.onPrimary else colors.onSurfaceSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

// ---------------- 小零件 ----------------

private fun Modifier.dragArea(onDrag: (Float, Float) -> Unit): Modifier = pointerInput(Unit) {
    detectDragGestures { change, drag ->
        change.consume()
        onDrag(drag.x, drag.y)
    }
}

@Composable
private fun GhostMini(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = modifier
            .height(26.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.surfaceVariant)
            .tapHaptic { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, fontSize = 10.5.sp, color = colors.onSurfaceSecondary, maxLines = 1)
    }
}

@Composable
private fun RoundIcon(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .tapHaptic { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(16.dp)) { content() }
    }
}

@Composable
private fun SpeedStep(label: String, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.surfaceVariant)
            .tapHaptic { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, fontSize = 13.sp, color = colors.onSurfaceSecondary)
    }
}

private fun formatBpm(bpm: Double): String =
    if (bpm <= 0.0) "—" else if (bpm % 1.0 == 0.0) bpm.toInt().toString() else String.format("%.1f", bpm)

/** 悬浮面板的实时外观状态；设置页改了透明度，已打开的面板立即重绘。 */
object OverlayUi {
    var panelAlpha by androidx.compose.runtime.mutableFloatStateOf(0.995f)
}
