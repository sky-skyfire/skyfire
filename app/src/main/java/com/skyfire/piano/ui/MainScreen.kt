package com.skyfire.piano.ui

import com.skyfire.piano.ui.overlay.formatMs
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.HorizontalPager
import top.yukonga.miuix.kmp.blur.layerBackdrop
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import androidx.compose.ui.graphics.graphicsLayer
import com.skyfire.piano.ui.kit.Glyphs
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.data.SongInfo
import com.skyfire.piano.i18n.I18n
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.EmptyBlock
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.StatusHero
import com.skyfire.piano.ui.theme.LocalSkyUiEngine
import com.skyfire.piano.ui.kit.CouiNavigationBar
import com.skyfire.piano.ui.kit.CouiRow
import com.skyfire.piano.ui.kit.CouiSearchField
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.theme.CouiTheme
import com.skyfire.piano.ui.kit.appleSurface
import com.skyfire.piano.ui.kit.Scaffold
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.theme.ThemeEngine
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.SkyHaptics
import com.skyfire.piano.ui.kit.tapHaptic
import androidx.compose.ui.semantics.Role

@Composable
fun MainScreen(
    state: MainState,
    onToggleA11y: () -> Unit,
    onCalibrate: () -> Unit,
    onRequestOverlay: () -> Unit,
    onOpenPanel: () -> Unit,
    onOpenSong: (SongInfo) -> Unit,
    onPlayOpened: () -> Unit,
    onOpenFileAccess: () -> Unit,
    onOpenFolder: () -> Unit,
    onOpenProbe: () -> Unit,
    onShellTapChange: (Boolean) -> Unit,
    onInputModeChange: (String) -> Unit,
    onKeyboardBackendChange: (String) -> Unit,
    onKeyboardProfileChanged: () -> Unit,
    onInjectBackendChange: (String) -> Unit,
    onHumanizeChange: (Boolean) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val material = LocalSkyUiEngine.current == ThemeEngine.MATERIAL
    val pageBackground = if (material) MaterialTheme.colorScheme.background else com.skyfire.piano.ui.kit.applePage(colors.background)
    // 角标：曲库数量 / 收藏数量；设置页没什么可数的就不挂。
    // 收藏数要遍历两万首，别在每帧重组时算 —— 用它和 songsRev 做 key。
    val favoriteCount = remember(state.songsRev, state.favoritesRev) {
        val favs = state.prefs.favorites
        state.songs.count { favs.contains(it.path) }
    }
    val badges = remember(state.songs.size, favoriteCount, state.editorTab, state.cloudEnabled) {
        buildList {
            add(state.songs.size)
            add(favoriteCount)
            if (state.editorTab) add(null)
            if (state.cloudEnabled) add(null)
            add(null)
        }
    }
    // Miuix Navigation3：主界面和二级页都是 back stack 里的 entry。
    // 预测性返回、左滑返回、圆角裁切、压暗交给 NavDisplay，
    // 转场期间上一页仍在组合树里，滑开不会露黑。
    val navStack = remember { navBackStackOf(MainRoute) }
    // 二级页可以叠：外观 → 应用图标，返回先回外观。
    // state.sub 只是栈顶的镜像，真正的位置由 navStack 决定。
    LaunchedEffect(navStack) {
        snapshotFlow { navStack.toList() }.collect { list ->
            val id = (list.lastOrNull() as? SubRoute)?.id
            if (state.sub != id) state.sub = id
        }
    }
    LaunchedEffect(state.sub) {
        val want = state.sub
        val topId = (navStack.lastOrNull() as? SubRoute)?.id
        if (want == null) {
            while (navStack.size > 1) navStack.removeAt(navStack.lastIndex)
        } else if (want != topId) {
            val existing = navStack.indexOfFirst { it is SubRoute && it.id == want }
            if (existing >= 0) {
                while (navStack.size > existing + 1) navStack.removeAt(navStack.lastIndex)
            } else {
                navStack.add(SubRoute(want))
            }
        }
    }
    LaunchedEffect(state.opened) {
        if (state.opened == null) return@LaunchedEffect
        val topId = (navStack.lastOrNull() as? SubRoute)?.id
        if (topId == null || (topId != "player" && topId != "preview")) {
            state.sub = "player"
        }
    }
    // 返回一层。手势返回/NavDisplay 的返回键都走这里，state.sub 由上面的镜像同步。
    val goBack: () -> Unit = {
        val topId = (navStack.lastOrNull() as? SubRoute)?.id
        when (topId) {
            "preview" -> state.previewOpen = false
            "player" -> state.closeOpened()
            else -> Unit
        }
        if (navStack.size > 1) navStack.removeAt(navStack.lastIndex)
    }
    val swipeDir = if (state.predictiveBack) NavSwipeDirection.LeftToRight else NavSwipeDirection.None

    Scaffold(
        // 不再用居中的 TopAppBar：标题挪到每页内容左上角（TabHeader），
        // 上滑时自己收小。二级页本来就有自己的标题栏。
        topBar = {},
        containerColor = pageBackground,
    ) { padding ->
        val scope = rememberCoroutineScope()

        val mainContent: @Composable () -> Unit = {
            // 编辑页签默认不显示：页数、页签标签都跟着开关走
            NavTabs.showEditor = state.editorTab
            NavTabs.showCloud = state.cloudEnabled
            val tabCount = 3 + (if (state.editorTab) 1 else 0) + (if (state.cloudEnabled) 1 else 0)
            val settingsPage = tabCount - 1
            val editorPage = if (state.editorTab) 2 else -1
            val cloudPage = when {
                !state.cloudEnabled -> -1
                state.editorTab -> 3
                else -> 2
            }
            val pager = rememberPagerState(initialPage = state.tab.coerceIn(0, tabCount - 1)) { tabCount }
            // 点页签触发的程序化滚动：中途路过的页不算切换，否则从乐谱点「设置」会先闪一下收藏
            var navTarget by remember { mutableStateOf<Int?>(null) }
            // 系统返回只改 state.tab，不会碰 pager；这里把外部改的页签补成真正的翻页。
            // 手指拖动时 pager 自己会更新 state.tab，此时 currentPage 已经跟上了，不会打架。
            LaunchedEffect(state.tab) {
                val target = state.tab.coerceIn(0, tabCount - 1)
                if (pager.currentPage != target && navTarget != target && (navTarget != null || !pager.isScrollInProgress)) {
                    navTarget = target
                    pager.animateScrollToPage(
                        page = target,
                        animationSpec = tween(320, easing = FastOutSlowInEasing),
                    )
                    navTarget = null
                }
            }
            // 手指滑动的页要立刻跟：以前只在「完全停稳」后更新，
            // 猛划一下 pager 自己的回弹要一秒多，底栏胶囊就一直停在旧页上（就是那个「慢两秒」）。
            LaunchedEffect(pager) {
                snapshotFlow { Triple(pager.currentPage, pager.isScrollInProgress, navTarget) }
                    .collect { (page, scrolling, target) ->
                        if (target != null) {
                            if (!scrolling && page == target) navTarget = null
                        } else if (state.tab != page) {
                            com.skyfire.piano.platform.Logx.log("界面", "tab ${state.tab}→$page scrolling=$scrolling")
                            state.tab = page
                        }
                    }
            }
            // 设置 → 云曲库也走 pager 的位移动画，而不是直接跳页
            val goCloud: () -> Unit = {
                if (cloudPage >= 0 && pager.currentPage != cloudPage) {
                    navTarget = cloudPage
                    scope.launch {
                        pager.animateScrollToPage(
                            page = cloudPage,
                            animationSpec = tween(320, easing = FastOutSlowInEasing),
                        )
                        state.tab = cloudPage
                        navTarget = null
                    }
                }
            }
            val backdrop = top.yukonga.miuix.kmp.blur.rememberLayerBackdrop()
            // COUI 引擎：底栏用 COUI 的 NavigationBar，需要一张正文采样源。
            // 只在 COUI 下录，别的引擎不为它多付一张全屏图层。
            val couiEngine = LocalSkyUiEngine.current == ThemeEngine.COUI
            val couiBackdrop = if (couiEngine) rememberCouiBackdrop() else null
            val couiRenderer = remember(couiEngine) {
                if (couiEngine && Build.VERSION.SDK_INT >= 34) {
                    runCatching { CouiFloatingRenderer() }.getOrNull()
                } else {
                    null
                }
            }
            // 只有悬浮 + 液态玻璃才会真的采样这张 backdrop（FloatingBar 的 canGlass）。
            // 默认 docked 时以前也把整屏 pager 包进 layerBackdrop，每帧多录一屏、
            // 常驻一张全屏 GraphicsLayer（1080x2400 ≈ 10MB）却没人用。
            val glassOn = state.navFloating && state.navGlass
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(if (couiBackdrop != null) Modifier.couiBackdrop(couiBackdrop) else Modifier)
                        .then(if (glassOn) Modifier.layerBackdrop(backdrop) else Modifier)
                ) {
                    // 背景图/渐变必须画在 layerBackdrop 里面，玻璃采样才不会采到空像素
                    PageBackdrop(state, Modifier.fillMaxSize())
                    HorizontalPager(
                        state = pager,
                        // 云曲库/设置页自己消费横滑切分类，避免父 pager 抢先翻主页
                        userScrollEnabled = pager.currentPage != settingsPage,
                        // 预组合相邻页：点底栏切页时目标页已经量好了，不会第一帧才 inflate
                        beyondViewportPageCount = 1,
                        // 背景必须画在 layerBackdrop 里面：画在外面的话图层里是透明的，
                        // 玻璃采样到空像素 → 糊出来一片黑
                        modifier = Modifier.fillMaxSize().then(
                            if (state.backdrop == "none") Modifier.background(pageBackground) else Modifier,
                        ),
                        // 一次滑动最多翻一页，划太猛也不会从乐谱直接蹦到设置
                        flingBehavior = PagerDefaults.flingBehavior(
                            state = pager,
                            pagerSnapDistance = PagerSnapDistance.atMost(1),
                        ),
                    ) { page ->
                        when (page) {
                            editorPage -> EditorTab(
                                state = state,
                                bottomInset = state.navContentInset,
                            )
                            cloudPage -> CloudTab(
                                state = state,
                                bottomInset = state.navContentInset,
                            )
                            settingsPage -> SettingsTab(
                                state = state,
                                onToggleA11y = onToggleA11y,
                                onCalibrate = onCalibrate,
                                onRequestOverlay = onRequestOverlay,
                                onOpenFileAccess = onOpenFileAccess,
                                onRescan = onOpenFolder,
                                onOpenProbe = onOpenProbe,
                                bottomInset = state.navContentInset,
                                onShellTapChange = onShellTapChange,
                                onInputModeChange = onInputModeChange,
                                onKeyboardBackendChange = onKeyboardBackendChange,
                                onOpenKeyboard = { state.sub = "keyboard" },
                                onInjectBackendChange = onInjectBackendChange,
                                onHumanizeChange = onHumanizeChange,
                                onOpenHumanize = { state.sub = "humanize" },
                                onOpenImport = { state.sub = "import" },
                                onGoCloud = goCloud,
                                onCloudPull = { drag ->
                                    if (cloudPage >= 0) {
                                        if (navTarget == null) navTarget = cloudPage
                                        scope.launch { pager.scrollBy(-drag) }
                                    }
                                },
                                onCloudRelease = {
                                    if (cloudPage >= 0) {
                                        scope.launch {
                                            val toCloud = pager.currentPage == cloudPage ||
                                                pager.currentPageOffsetFraction <= -0.3f
                                            val target = if (toCloud) cloudPage else settingsPage
                                            pager.animateScrollToPage(
                                                page = target,
                                                animationSpec = tween(220, easing = FastOutSlowInEasing),
                                            )
                                            state.tab = target
                                            navTarget = null
                                        }
                                    }
                                },
                            )
                            else -> SongListTab(
                                state = state,
                                onOpenSong = onOpenSong,
                                onToggleA11y = onToggleA11y,
                                onCalibrate = onCalibrate,
                                onRequestOverlay = onRequestOverlay,
                                onOpenPanel = onOpenPanel,
                                onOpenFolder = onOpenFolder,
                                listState = if (page == 1) state.favoritesScroll else state.songsScroll,
                                favoritesOnly = page == 1,
                                bottomInset = state.navContentInset,
                            )
                        }
                    }
                }
                // 悬浮态要能压在列表上，所以不用 Scaffold 的 bottomBar，直接叠在底部
                val selectTab: (Int) -> Unit = { i ->
                    // 不判 i != state.tab：页签状态和 pager 万一不同步，
                    // 这句就是唯一能把它拉回来的地方
                    state.tab = i
                    if (i != pager.currentPage) {
                        navTarget = i
                        scope.launch {
                            pager.animateScrollToPage(
                                page = i,
                                animationSpec = tween(320, easing = FastOutSlowInEasing),
                            )
                        }
                    } else {
                        navTarget = null
                    }
                }
                if (state.sub == null) {
                    if (Build.VERSION.SDK_INT >= 34 && couiBackdrop != null && couiRenderer != null) {
                        CouiNavigationBar(
                            items = NavTabs.labels.mapIndexed { i, label ->
                                CouiNavigationItem(
                                    title = I18n.tr(label),
                                    icon = NavTabs.glyphs[i],
                                    selectedIcon = NavTabs.glyphs[i],
                                )
                            },
                            selectedIndex = state.tab.coerceIn(0, NavTabs.labels.lastIndex),
                            onSelection = { i -> SkyHaptics.tick(); selectTab(i) },
                            backdrop = couiBackdrop,
                            renderer = couiRenderer,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth(),
                        )
                    } else {
                        SkyBottomBar(
                            selected = state.tab,
                            floating = state.navFloating,
                            glass = state.navGlass,
                            blur = state.navBlur,
                            onSelect = selectTab,
                            modifier = Modifier.align(Alignment.BottomCenter),
                            badges = badges,
                            backdrop = backdrop,
                            // Scaffold 已经给底部 inset 留过白就不再叠一层，否则会多一条缝
                            navInset = padding.calculateBottomPadding() == 0.dp,
                        )
                    }
                }
            }
        }

        val subContent: @Composable (String) -> Unit = { id ->
            when (id) {
                "humanize" -> HumanizeScreen(
                    state = state,
                    onBack = goBack,
                    onToggle = onHumanizeChange,
                )
                "keyboard" -> KeyboardScreen(
                    state = state,
                    onBack = goBack,
                    onBackendChange = onKeyboardBackendChange,
                    onProfileChanged = onKeyboardProfileChanged,
                )
                "appicon" -> AppIconScreen(
                    state = state,
                    onBack = goBack,
                )
                "appearance" -> AppearanceScreen(
                    state = state,
                    onBack = goBack,
                )
                "instruments" -> InstrumentsScreen(state, onBack = goBack)
                "cloud" -> CloudPluginsScreen(state, onBack = goBack)
                "cloudview" -> CloudPreviewScreen(state, onBack = goBack)
                "bad" -> {
                    // 「无法解析」页走 NavDisplay，右滑/返回键才有预测性返回转场
                    LaunchedEffect(Unit) { state.refreshBad() }
                    com.skyfire.piano.ui.BadScreen(
                        files = state.badFiles,
                        busy = state.badBusy,
                        onBack = goBack,
                        onMove = { paths -> state.moveBad(paths) },
                    )
                }
                "tools" -> ToolsScreen(state, onBack = goBack)
                "import" -> ImportScreen(state, onBack = goBack)
                "about" -> AboutScreen(state, onBack = goBack)
                "debug" -> DebugScreen(state, onBack = goBack)
                "memory" -> MemoryScreen(state, onBack = goBack)
                "player" -> {
                    val song = state.opened
                    if (song == null) {
                        LaunchedEffect(Unit) { goBack() }
                    } else {
                        val cloudRef = state.openedCloud
                        PlayerScreen(
                            song = song,
                            favorite = remember(song.path, state.favoritesRev, state.openedCloud, state.cloudFavoritesRev) {
                                if (cloudRef != null) {
                                    state.cloudFavoritesFor(cloudRef.pluginId).contains(cloudRef.name)
                                } else {
                                    state.prefs.favorites.contains(song.path)
                                }
                            },
                            keyCount = when {
                                state.gamepadMode -> 15
                                state.keyboardMode -> state.keyboardProfile.keyCount
                                else -> state.prefs.touchKeyCount()
                            },
                            calibrated = state.layoutComplete,
                            serviceReady = state.serviceOk,
                            overlayOk = state.overlayOk,
                            busy = state.busy,
                            allowFavorite = true,
                            onBack = goBack,
                            onPlay = onPlayOpened,
                            onFavorite = {
                                val added = state.toggleOpenedFavorite()
                                state.toast(
                                    when {
                                        cloudRef != null && added -> "已收藏云端曲"
                                        cloudRef != null -> "已取消收藏"
                                        added -> "已收藏"
                                        else -> "已取消收藏"
                                    }
                                )
                            },
                            onCalibrate = onCalibrate,
                            onPreview = {
                                state.previewOpen = true
                                state.sub = "preview"
                            },
                        )
                    }
                }
                "preview" -> {
                    val song = state.opened
                    if (song == null) {
                        LaunchedEffect(Unit) { goBack() }
                    } else {
                        ScorePreviewScreen(
                            song = song,
                            keyRows = state.prefs.keyRows,
                            keyCount = when {
                                state.gamepadMode -> 15
                                state.keyboardMode -> state.keyboardProfile.keyCount
                                else -> state.prefs.touchKeyCount()
                            },
                            cols = when {
                                state.gamepadMode -> 5
                                state.keyboardMode -> state.keyboardProfile.cols
                                else -> state.prefs.touchCols()
                            },
                            outOfRange = state.prefs.outOfRangeMode,
                            onBack = goBack,
                        )
                    }
                }
                "editor" -> com.skyfire.piano.editor.ui.EditorScreen(
                    sourceFile = state.editorFile,
                    saveDir = state.editorSaveDir,
                    saveBase = state.editorSaveBase,
                    onBack = goBack,
                    // 存完直接重扫，回乐谱页就能看见刚改的那首
                    onSaved = {
                        scope.launch { state.refreshSongs() }
                    },
                )
            }
        }

        val topSubId = (navStack.lastOrNull() as? SubRoute)?.id
        val subSwipe = if (topSubId == "editor") NavSwipeDirection.None else swipeDir
        NavDisplay(
            backStack = navStack,
            modifier = Modifier.padding(padding).fillMaxSize(),
            onBack = goBack,
            transition = NavTransitions.MiuixDefault,
            effects = NavDisplayEffects(
                cornerClipRadius = rememberNavSystemCornerRadius(),
                dimAmount = 0.5f,
            ),
        ) {
            entry<MainRoute>(swipeDismiss = NavSwipeDirection.None) { mainContent() }
            entry<SubRoute>(swipeDismiss = subSwipe) { key -> subContent(key.id) }
        }
    }
}

private sealed interface SkyRoute : NavKey
private data object MainRoute : SkyRoute
private data class SubRoute(val id: String) : SkyRoute

@Composable
private fun SongListTab(
    state: MainState,
    onOpenSong: (SongInfo) -> Unit,
    onToggleA11y: () -> Unit,
    onCalibrate: () -> Unit,
    onRequestOverlay: () -> Unit,
    onOpenPanel: () -> Unit,
    onOpenFolder: () -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState,
    favoritesOnly: Boolean = false,
    bottomInset: androidx.compose.ui.unit.Dp = 76.dp,
) {
    val colors = MiuixTheme.colorScheme
    // pager 滑动时 page 内容每帧都会重组；两万首的过滤 + chunk 不能每帧重做
    val list = remember(state.songsRev, state.query, favoritesOnly, state.favoritesRev) {
        state.visibleSongs(favoritesOnly)
    }
    val groups = remember(list) { list.chunked(20) }
    val favorites = remember(state.favoritesRev) { state.prefs.favorites }
    val title = if (favoritesOnly) "收藏" else "乐谱"
    val subtitle = if (favoritesOnly) {
        "${list.size} 首收藏"
    } else {
        "${if (state.keyboardMode) state.keyboardProfile.keyCount else state.prefs.keyRows.keyCount} 键 · ${state.songs.size} 首 · " +
            if (state.keyboardMode) "键盘模式" else if (state.layoutComplete) "键位已标定" else "键位未标定"
    }

    Box(Modifier.fillMaxSize()) {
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
            // 顶上给大标题让位；滚过去之后标题就收成一行
            item(key = "head") { com.skyfire.piano.ui.components.HeaderSpacer() }
            item(key = "status") {
                StatusHero(state, onToggleA11y, onCalibrate, onRequestOverlay, onOpenPanel)
            }
            item(key = "search") {
                Spacer(Modifier.height(12.dp))
                CouiSearchField(
                    query = state.query,
                    onQueryChange = { state.query = it },
                    placeholder = "搜索乐谱",
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
            }
            // 扫描中也能看到已经扫出来的部分：进度块钉在顶上，下面的列表边扫边长
            if (state.loading) {
                item(key = "loading") {
                    com.skyfire.piano.ui.components.ScanBlock(state.prefs.sheetPath)
                }
            }
            if (list.isEmpty()) {
                if (!state.loading) {
                    item(key = "empty") {
                        EmptyBlock(
                            when {
                                favoritesOnly -> "还没有收藏的乐谱"
                                state.songs.isEmpty() -> "这个目录里没有可用的乐谱文件"
                                else -> "没有匹配的乐谱"
                            },
                            when {
                                favoritesOnly -> "在乐谱页点右边的星星收藏几首"
                                state.songs.isEmpty() -> "把 Sky Studio 谱面放进上面的目录，或到设置里换路径"
                                else -> "换个关键词试试"
                            },
                            actionLabel = if (favoritesOnly) null else if (state.songs.isEmpty()) "重新扫描曲库" else "清除搜索",
                            onAction = if (favoritesOnly) null else if (state.songs.isEmpty()) onOpenFolder else ({ state.query = "" }),
                        )
                    }
                }
            } else {
                items(groups.size, key = { "g$it" }) { gi ->
                    val group = groups[gi]
                    Column {
                        if (gi == 0) SectionHeader("共 ${list.size} 首")
                        GroupCard {
                            group.forEachIndexed { i, song ->
                                SongRow(
                                    song = song,
                                    favorite = favorites.contains(song.path),
                                    onClick = { onOpenSong(song) },
                                    onFavorite = {
                                        val added = state.toggleFavorite(song.path)
                                        state.toast(if (added) "已收藏" else "已取消收藏")
                                    },
                                )
                                if (i != group.lastIndex) DividerLine()
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }

        com.skyfire.piano.ui.components.TabHeader(
            title = title,
            subtitle = subtitle,
            collapse = com.skyfire.piano.ui.components.rememberCollapse(listState),
            modifier = Modifier.align(Alignment.TopStart),
        )
    }
}

@Composable
private fun SongRow(
    song: SongInfo,
    favorite: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
) {
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        SongRowCoui(song, favorite, onClick, onFavorite)
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.MATERIAL) {
        SongRowMaterial(song, favorite, onClick, onFavorite)
        return
    }
    val colors = MiuixTheme.colorScheme
    val apple = LocalSkyUiEngine.current == ThemeEngine.APPLE
    val ink = com.skyfire.piano.ui.theme.LocalAppleTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tapHaptic { onClick() }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .then(
                    if (apple) Modifier.background(ink.fill)
                    else Modifier.background(colors.primary.copy(alpha = 0.10f)),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(16.dp)) { Glyphs.Note(if (apple) ink.ink else colors.primary) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = song.displayName,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (song.playable) {
                    "${song.notes} 音 · ${formatMs(song.durationMs)} · BPM ${kotlin.math.round(song.bpm).toInt()}"
                } else {
                    "无法解析：${song.error ?: "未知原因"}"
                },
                fontSize = 10.5.sp,
                color = if (song.playable) colors.onSurfaceVariantSummary else colors.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .tapHaptic(role = Role.Button, onClickLabel = if (favorite) "取消收藏" else "收藏") { onFavorite() },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(16.dp)) {
                Glyphs.Star(if (favorite) colors.primary else colors.onSurfaceVariantSummary, favorite)
            }
        }
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (apple) ink.tint else colors.primary)
                .tapHaptic(role = Role.Button, onClickLabel = "播放") { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(12.dp)) { Glyphs.Play(if (apple) ink.onInk else colors.onPrimary) }
        }
    }
}


@Composable
private fun SongRowCoui(
    song: SongInfo,
    favorite: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
) {
    val scheme = CouiTheme.colorScheme
    val meta = if (song.playable) {
        "${song.notes} 音 · ${formatMs(song.durationMs)} · BPM ${kotlin.math.round(song.bpm).toInt()}"
    } else {
        "无法解析：${song.error ?: "未知原因"}"
    }
    CouiRow(
        title = song.displayName,
        subtitle = meta,
        onClick = onClick,
        icon = {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(20.dp)) { Glyphs.Note(scheme.accent) }
            }
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape)
                        .tapHaptic(role = Role.Button, onClickLabel = if (favorite) "取消收藏" else "收藏") { onFavorite() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(18.dp)) {
                        Glyphs.Star(if (favorite) scheme.accent else scheme.onSurfaceVariant, favorite)
                    }
                }
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(scheme.accent)
                        .tapHaptic(role = Role.Button, onClickLabel = "播放") { onClick() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(12.dp)) { Glyphs.Play(scheme.onAccent) }
                }
            }
        },
    )
}

@Composable
private fun SongRowMaterial(
    song: SongInfo,
    favorite: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
) {
    val colors = androidx.compose.material3.MaterialTheme.colorScheme
    androidx.compose.material3.ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .tapHaptic { onClick() },
        colors = androidx.compose.material3.ListItemDefaults.colors(
            containerColor = Color.Transparent,
        ),
        headlineContent = {
            androidx.compose.material3.Text(
                text = song.displayName,
                style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            androidx.compose.material3.Text(
                text = I18n.tr(
                    if (song.playable) {
                        "${song.notes} 音 · ${formatMs(song.durationMs)} · BPM ${kotlin.math.round(song.bpm).toInt()}"
                    } else {
                        "无法解析：${song.error ?: "未知原因"}"
                    },
                ),
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = if (song.playable) colors.onSurfaceVariant else colors.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .tapHaptic { onFavorite() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(17.dp)) {
                        Glyphs.Star(if (favorite) colors.primary else colors.onSurfaceVariant, favorite)
                    }
                }
                Spacer(Modifier.width(4.dp))
                androidx.compose.material3.Surface(
                    onClick = onClick,
                    modifier = Modifier.size(34.dp),
                    shape = CircleShape,
                    color = colors.primary,
                    contentColor = colors.onPrimary,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(Modifier.size(12.dp)) { Glyphs.Play(colors.onPrimary) }
                    }
                }
            }
        },
    )
}
