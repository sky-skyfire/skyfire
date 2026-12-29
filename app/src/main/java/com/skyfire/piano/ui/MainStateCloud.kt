package com.skyfire.piano.ui

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.skyfire.piano.platform.A11y
import com.skyfire.piano.core.Playback
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.core.keys.KeyLayout
import com.skyfire.piano.core.keys.GamepadMap
import com.skyfire.piano.core.keys.KeyboardProfile
import com.skyfire.piano.core.keys.KeyboardProfiles
import com.skyfire.piano.data.BadFile
import com.skyfire.piano.data.ImportReport
import com.skyfire.piano.data.ScoreImporter
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.data.SongInfo
import com.skyfire.piano.data.mergeSorted
import com.skyfire.piano.data.SongRepo
import com.skyfire.piano.core.sheet.SheetParser
import com.skyfire.piano.data.CloudPluginStore
import com.skyfire.piano.data.CloudPlugin
import com.skyfire.piano.data.CloudLibrary
import com.skyfire.piano.data.CloudApis
import com.skyfire.piano.data.CloudApi
import com.skyfire.piano.data.CloudIndexCache
import com.skyfire.piano.core.sheet.Sheet
import com.skyfire.piano.data.Storage
import com.skyfire.piano.data.StoragePaths
import com.skyfire.piano.ui.theme.ColorSpecMode
import com.skyfire.piano.ui.theme.PaletteStyle
import com.skyfire.piano.ui.theme.ThemeConfig
import com.skyfire.piano.ui.theme.ThemeEngine
import com.skyfire.piano.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun MainState.ensureCloudPluginList(force: Boolean = false) {
    if (!force && cloudPluginsLoaded) return
    cloudPluginsLoading = true
    importScope.launch {
        val list = withContext(Dispatchers.IO) { CloudPluginStore.installed(ctx) }
        cloudPlugins = list
        cloudPluginsLoaded = true
        cloudPluginsLoading = false
    }
}

internal fun MainState.reloadCloudPluginList() {
    cloudPluginsLoaded = false
    ensureCloudPluginList(force = true)
}

internal fun MainState.ensureCloudPacks(force: Boolean = false) {
    if (!force && cloudPacksLoaded) return
    importScope.launch {
        cloudPacks = withContext(Dispatchers.IO) { CloudPluginStore.packsIn() }
        cloudPacksLoaded = true
    }
}

internal fun MainState.applyCloudEnabled(enabled: Boolean) {
    if (cloudEnabled == enabled) return
    cloudEnabled = enabled
    prefs.cloudEnabled = enabled
    if (!enabled) {
        cloudPlugins = emptyList()
        cloudPluginsLoading = false
        cloudPlugin = null
        cloudSongs = emptyList()
        cloudError = null
        cloudLoading = false
        cloudLoadingMore = false
        cloudHasMore = false
        cloudBusy = null
        cloudSearchJob?.cancel()
        cloudSearchJob = null
        cloudSearchSeq++
        cloudSearchResults = null
        cloudSearching = false
        cloudSearchError = null
        cloudSearchHasMore = false
        cloudSearchLoadingMore = false
        cloudSearchPage = 1
        cloudRemoteFavorites = emptySet()
        cloudFavoritesRev++
        cloudFavoritesUploading = false
        cloudIndexVersions.clear()
        cloudCache.clear()
        cloudMoreCache.clear()
        cloudApis.clear()
    }
}

internal fun MainState.localCloudFavoritesFor(pluginId: String): Set<String> = prefs.cloudFavoritesFor(pluginId)

internal fun MainState.remoteCloudFavoritesFor(pluginId: String): Set<String> =
    if (pluginId == cloudPlugin?.id) cloudRemoteFavorites else emptySet()

internal fun MainState.cloudFavoritesFor(pluginId: String): Set<String> =
    localCloudFavoritesFor(pluginId) + remoteCloudFavoritesFor(pluginId)

internal fun MainState.toggleCloudFavorite(pluginId: String, name: String): Boolean {
    val added = prefs.toggleCloudFavorite(pluginId, name)
    cloudFavoritesRev++
    pushCloudFavorite(pluginId, name, added)
    return added
}

/**
 * 只有插件声明 favoritesSync 时才写回；失败只记日志，不影响本地收藏。
 * list 模式发送本地收藏 + 已读到的远端收藏，避免把服务器原有收藏覆盖掉。
 */
internal fun MainState.pushCloudFavorite(pluginId: String, name: String, added: Boolean) {
    val plugin = cloudPlugin?.takeIf { it.id == pluginId }
        ?: cloudPlugins.firstOrNull { it.id == pluginId }
        ?: return
    val api = cloudApis.getOrPut(plugin.id) { CloudApis.forPlugin(plugin) }
    if (!api.canSyncFavorites) return
    val remote = if (pluginId == cloudPlugin?.id) cloudRemoteFavorites else emptySet()
    val all = prefs.cloudFavoritesFor(pluginId) + remote
    importScope.launch {
        runCatching {
            withContext(Dispatchers.IO) { api.syncFavorites(name, added, all) }
        }.onFailure {
            Logx.log("云曲库", "收藏写回失败（${plugin.id}）：${it.message}")
        }
    }
}

internal fun MainState.toggleCloudFavorite(name: String): Boolean {
    val plugin = cloudPlugin ?: return false
    return toggleCloudFavorite(plugin.id, name)
}

/**
 * 手动把当前插件的完整收藏列表上传一次。
 * 不受 add/list 模式限制；add 插件也能在服务端已有数据时做一次全量校准。
 */
internal fun MainState.syncCloudFavoritesNow() {
    val plugin = cloudPlugin ?: run {
        toast("请先安装云曲库插件")
        return
    }
    val api = cloudApis.getOrPut(plugin.id) { CloudApis.forPlugin(plugin) }
    if (!api.canSyncFavorites) {
        toast("当前插件未启用收藏写回")
        return
    }
    if (cloudFavoritesUploading) return
    val remote = if (plugin.id == cloudPlugin?.id) cloudRemoteFavorites else emptySet()
    val all = prefs.cloudFavoritesFor(plugin.id) + remote
    cloudFavoritesUploading = true
    importScope.launch {
        val result = runCatching {
            withContext(Dispatchers.IO) { api.syncFavoritesList(all) }
        }
        cloudFavoritesUploading = false
        result.onSuccess { sent ->
            if (sent) toast("收藏列表已上传")
            else toast("收藏接口未启用")
        }.onFailure {
            Logx.log("云曲库", "收藏列表上传失败（${plugin.id}）：${it.message}")
            toast("收藏列表上传失败：${it.message ?: "未知错误"}")
        }
    }
}

/** 云曲库 tab 每次进入时调用：刷新插件列表，并加载当前分类。 */
internal fun MainState.ensureCloudLoaded(force: Boolean = false) {
    if (!cloudEnabled) return
    cloudEnsureJob?.cancel()
    cloudPluginsLoading = true
    cloudEnsureJob = importScope.launch {
        // 插件 JSON + Keystore 解密不要放主线程；只有首次或强制刷新才读盘，
        // 之后 tab 切换直接复用 cloudPlugins。
        val list = if (!force && cloudPluginsLoaded) {
            cloudPlugins
        } else {
            withContext(Dispatchers.IO) { CloudPluginStore.installed(ctx) }.also {
                cloudPluginsLoaded = true
            }
        }
        cloudPluginsLoading = false
        if (!cloudEnabled) return@launch
        cloudPlugins = list
        if (list.isEmpty()) {
            cloudPlugin = null
            cloudSongs = emptyList()
            cloudError = "尚未安装云曲库插件，请前往「云曲库 → 管理插件」安装"
            return@launch
        }
        val current = list.firstOrNull { it.id == prefs.lastCloudPlugin }
            ?: cloudPlugin?.let { old -> list.firstOrNull { it.id == old.id } }
            ?: list.first()
        cloudPlugin = current
        prefs.lastCloudPlugin = current.id
        loadCloud(current, force)
    }
}

internal fun MainState.selectCloudPlugin(plugin: CloudPlugin) {
    if (!cloudEnabled) return
    cloudPlugin = plugin
    prefs.lastCloudPlugin = plugin.id
    cloudRemoteFavorites = emptySet()
    cloudFavoritesRev++
    cloudFavoritesUploading = false
    resetCloudSearch()
    loadCloud(plugin, false)
}

internal fun MainState.refreshCloud() {
    if (!cloudEnabled) return
    val plugin = cloudPlugin ?: run { ensureCloudLoaded(force = true); return }
    cloudCache.remove(plugin.id)
    cloudMoreCache.remove(plugin.id)
    cloudApis.remove(plugin.id)
    resetCloudSearch()
    loadCloud(plugin, force = true)
}

internal fun MainState.resetCloudSearch() {
    cloudSearchJob?.cancel()
    cloudSearchJob = null
    cloudSearchSeq++
    cloudSearchResults = null
    cloudSearching = false
    cloudSearchError = null
    cloudSearchHasMore = false
    cloudSearchLoadingMore = false
    cloudSearchPage = 1
}

/**
 * 搜索框变化时调用。支持服务端搜索的曲库（目前是小鱼）走 `obscure_search`，
 * 不支持的仍在界面本地过滤已加载列表。防抖 350ms，避免每敲一个字发请求。
 */
internal fun MainState.searchCloud(raw: String) {
    if (!cloudEnabled) return
    val query = raw.trim()
    val plugin = cloudPlugin ?: return
    val api = cloudApis[plugin.id] ?: return
    cloudSearchJob?.cancel()
    cloudSearchJob = null
    cloudSearchSeq++
    val seq = cloudSearchSeq
    if (query.isEmpty() || !api.canSearch) {
        cloudSearchResults = null
        cloudSearching = false
        cloudSearchError = null
        cloudSearchHasMore = false
        cloudSearchLoadingMore = false
        cloudSearchPage = 1
        return
    }
    cloudSearching = true
    cloudSearchError = null
    cloudSearchHasMore = false
    cloudSearchLoadingMore = false
    cloudSearchPage = 1
    cloudSearchJob = importScope.launch {
        delay(350)
        val result = runCatching {
            withContext(Dispatchers.IO) { api.search(query, 1, searchPageSize) }
        }
        if (seq != cloudSearchSeq) return@launch
        cloudSearching = false
        result.onSuccess {
            cloudSearchResults = it
            cloudSearchHasMore = it.size >= searchPageSize
            cloudSearchError = null
        }.onFailure {
            cloudSearchResults = null
            cloudSearchHasMore = false
            cloudSearchError = it.message ?: "搜索失败"
        }
    }
}

/** 搜索结果超过 200 首时继续翻页；和列表的「加载更多」分开。 */
internal fun MainState.loadMoreCloudSearch() {
    if (!cloudEnabled || cloudSearchLoadingMore || !cloudSearchHasMore) return
    val plugin = cloudPlugin ?: return
    val api = cloudApis[plugin.id] ?: return
    val keyword = query.trim()
    if (keyword.isEmpty()) return
    val next = cloudSearchPage + 1
    val seq = cloudSearchSeq
    cloudSearchLoadingMore = true
    importScope.launch {
        val result = runCatching {
            withContext(Dispatchers.IO) { api.search(keyword, next, searchPageSize) }
        }
        cloudSearchLoadingMore = false
        if (seq != cloudSearchSeq || cloudPlugin?.id != plugin.id) return@launch
        result.onSuccess { added ->
            if (added.isNotEmpty()) {
                cloudSearchResults = (cloudSearchResults.orEmpty() + added).distinct().sorted()
            }
            cloudSearchPage = next
            cloudSearchHasMore = added.size >= searchPageSize
        }.onFailure {
            cloudSearchError = it.message ?: "加载更多搜索结果失败"
        }
    }
}

internal fun MainState.loadCloud(plugin: CloudPlugin, force: Boolean) {
    if (!force) {
        cloudCache[plugin.id]?.let {
            if (cloudPlugin?.id == plugin.id) {
                cloudSongs = it
                cloudHasMore = cloudMoreCache[plugin.id] == true
                cloudError = null
                cloudLoading = false
                cloudLoadingMore = false
                val api = cloudApis[plugin.id] ?: CloudApis.forPlugin(plugin).also { api ->
                    cloudApis[plugin.id] = api
                }
                loadRemoteFavorites(api, plugin)
            }
            return
        }
    }
    resetCloudSearch()
    cloudLoading = true
    cloudLoadingMore = false
    cloudError = null
    importScope.launch {
        val api = cloudApis[plugin.id] ?: CloudApis.forPlugin(plugin).also {
            cloudApis[plugin.id] = it
        }
        // 有缓存就先亮出来（没有版本接口的插件也缓存），再去后台刷新。
        val cached = withContext(Dispatchers.IO) { CloudIndexCache.read(ctx, plugin.id) }
        // 先把本地索引亮出来，再去校验版本；不要为了一个很小的版本接口
        // 让整页停在「正在读取云端曲库」。版本不同再后台替换。
        if (cached != null) {
            cloudCache[plugin.id] = cached.songs
            cloudMoreCache[plugin.id] = cached.hasMore
            cloudIndexVersions[plugin.id] = cached.version
            if (cloudPlugin?.id == plugin.id) {
                cloudSongs = cached.songs
                cloudHasMore = cached.hasMore
                cloudLoading = false
                cloudLoadingMore = false
                cloudError = null
            }
        }
        var versionHint: String? = null
        if (cached != null && plugin.indexVersionPath.isNotBlank()) {
            val remoteVersion = runCatching {
                withContext(Dispatchers.IO) { api.indexVersion() }
            }.getOrNull()
            if (remoteVersion != null && remoteVersion == cached.version) {
                loadRemoteFavorites(api, plugin)
                return@launch
            }
            if (remoteVersion == null) {
                // 版本接口暂时不可用：按本地缓存显示，避免整库重新拉一遍。
                if (cloudPlugin?.id == plugin.id) {
                    toast("索引版本校验失败，先显示本地缓存")
                }
                loadRemoteFavorites(api, plugin)
                return@launch
            }
            versionHint = remoteVersion
            if (cloudPlugin?.id == plugin.id) {
                toast("云曲库有新版本，正在更新…")
            }
        }

        val result = runCatching {
            withContext(Dispatchers.IO) {
                api.list { partial ->
                    // 分页插件第一页先显示；回调在 IO 线程，切回主线程。
                    importScope.launch {
                        if (cloudPlugin?.id == plugin.id) {
                            cloudSongs = partial
                            cloudLoading = false
                            cloudError = null
                        }
                    }
                }
            }
        }
        result.onSuccess { songs ->
            cloudCache[plugin.id] = songs
            cloudMoreCache[plugin.id] = api.canLoadMore
            if (cloudPlugin?.id == plugin.id) {
                cloudSongs = songs
                cloudHasMore = api.canLoadMore
                cloudLoading = false
                cloudError = null
            }
            val version = versionHint ?: if (plugin.indexVersionPath.isNotBlank()) {
                runCatching {
                    withContext(Dispatchers.IO) { api.indexVersion() }
                }.getOrNull()
            } else "static"
            if (version != null) {
                cloudIndexVersions[plugin.id] = version
                withContext(Dispatchers.IO) {
                    CloudIndexCache.write(ctx, plugin.id, version, songs, api.canLoadMore)
                }
            }
            loadRemoteFavorites(api, plugin)
        }.onFailure {
            if (cloudPlugin?.id == plugin.id) {
                cloudLoading = false
                cloudHasMore = false
                cloudError = it.message ?: "读取云曲库失败"
            }
        }
    }
}

internal fun MainState.loadRemoteFavorites(api: CloudApi, plugin: CloudPlugin) {
    if (!api.canRemoteFavorites) {
        if (cloudPlugin?.id == plugin.id) {
            cloudRemoteFavorites = emptySet()
            cloudFavoritesRev++
        }
        return
    }
    importScope.launch {
        val result = runCatching {
            withContext(Dispatchers.IO) { api.remoteFavorites() }
        }
        if (cloudPlugin?.id != plugin.id) return@launch
        result.onSuccess {
            cloudRemoteFavorites = it.toSet()
            cloudFavoritesRev++
        }
    }
}

/** 分页型曲库（目前是小鱼）继续加载下一页。 */
internal fun MainState.loadMoreCloud() {
    if (!cloudEnabled || cloudLoading || cloudLoadingMore || !cloudHasMore) return
    val plugin = cloudPlugin ?: return
    val api = cloudApis[plugin.id] ?: return
    cloudLoadingMore = true
    importScope.launch {
        val added = runCatching {
            withContext(Dispatchers.IO) { api.loadMore() }
        }.getOrElse {
            cloudLoadingMore = false
            if (cloudPlugin?.id == plugin.id) toast("加载更多失败：${it.message ?: "未知错误"}")
            return@launch
        }
        cloudLoadingMore = false
        if (cloudPlugin?.id != plugin.id) return@launch
        // 两边本来就有序：归并 O(n)，别每次点击都 distinct()+sorted() 全排
        // （17,399 首 JVM 实测 10ms，主线程上 15–40ms）。
        val merged = if (added.isEmpty()) cloudSongs
        else withContext(Dispatchers.Default) { mergeSorted(cloudSongs, added) }
        cloudSongs = merged
        cloudCache[plugin.id] = merged
        cloudHasMore = api.canLoadMore
        cloudMoreCache[plugin.id] = cloudHasMore
        cloudIndexVersions[plugin.id]?.let { version ->
            // 写盘在主线程以外：以前每次加载更多都在 Main.immediate 里重写整份缓存
            withContext(Dispatchers.IO) { CloudIndexCache.write(ctx, plugin.id, version, merged, cloudHasMore) }
        }
    }
}

/**
 * 主界面点一首云端曲：先下载到专用云曲库目录（已存在就复用，不再请求），
 * 然后进入和本地曲库一样的预览页；真正开始弹由用户在预览页点播放。
 */
internal fun MainState.openCloudSong(name: String) {
    if (cloudBusy != null) return
    val plugin = cloudPlugin ?: CloudPluginStore.installed(ctx).firstOrNull() ?: run {
        toast("还没有安装云曲库插件")
        return
    }
    cloudBusy = name
    importScope.launch {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val existing = CloudLibrary.existingFile(plugin, name)
                val file = existing ?: run {
                    val raw = CloudApis.forPlugin(plugin).fetch(name)
                    CloudLibrary.save(ctx, prefs, plugin, name, raw)
                }
                val info = repo.reparse(file.absolutePath)
                info to (existing != null)
            }
        }
        cloudBusy = null
        result.onSuccess { (info, reused) ->
            // 记下云端身份：二级页的收藏要写进 cloud_favorites，列表才看得到
            openedCloud = CloudRef(plugin.id, name)
            opened = info
            toast(
                if (reused) "已在云曲库，打开预览"
                else "已下载到云曲库，先预览再点播放"
            )
        }.onFailure {
            toast("云端曲库读取失败：${it.message ?: "未知错误"}")
        }
    }
}

/**
 * 在线曲谱下载完成后只打开详情页，停留在「试听/开始演奏」的暂停状态。
 * 不再调用 playCloudSheet()，避免点一首云端曲就立刻把游戏拉到前台。
 */
internal suspend fun MainState.openDownloadedFile(file: java.io.File, cloud: CloudRef? = null) {
    val info = withContext(Dispatchers.IO) { repo.reparse(file.absolutePath) }
    openedCloud = cloud
    opened = info
}

/**
 * 云曲库直接弹奏：不落本地文件，解析完直接交给当前注入引擎并打开游戏/悬浮面板。
 *
 * @return false 表示前置条件不满足（已 toast 提示）
 */
internal fun MainState.playCloudSheet(sheet: Sheet): Boolean {
    val layout = effectiveLayout()
    if (layout == null) {
        toast("先标定 ${prefs.touchKeyCount()} 个琴键位置")
        return false
    }
    if (keyboardMode) {
        val profile = keyboardProfile
        if (!profile.complete) {
            toast("键盘方案「${profile.name}」还有键没设置")
            return false
        }
        if (sheet.keyCount != profile.keyCount) {
            toast("当前键盘方案是 ${profile.keyCount} 键，和谱面的 ${sheet.keyCount} 键不一致")
            return false
        }
    }
    if (gamepadMode && !GamepadMap.supportsKeyCount(sheet.keyCount)) {
        toast("手柄模式只支持 15 键谱面，这首是 ${sheet.keyCount} 键")
        return false
    }
    val controller = com.skyfire.piano.core.Playback.controller
    if (controller == null) {
        if (shellMode) com.skyfire.piano.service.play.ShellPlayback.warm(ctx)
        toast(if (shellMode) "注入进程还在起，稍等一下再试" else "先开启演奏服务")
        return false
    }
    if (!overlayOk) {
        toast("先授予悬浮窗权限")
        return false
    }
    sheet.warning?.let { toast(it) }
    controller.play(sheet, layout)
    com.skyfire.piano.ui.overlay.OverlayService.show(ctx)
    launchGame()
    toast("正在弹「${sheet.title}」")
    return true
}

/** 尽量把光遇拉到前台；没有安装就留在 App 里，面板仍可操作。 */
