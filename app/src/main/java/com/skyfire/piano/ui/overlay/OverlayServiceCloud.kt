package com.skyfire.piano.ui.overlay

import android.app.Notification
import com.skyfire.piano.i18n.I18n
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import com.skyfire.piano.platform.A11y
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import com.skyfire.piano.ui.theme.ThemeEngine
import androidx.core.content.ContextCompat
import com.skyfire.piano.service.PianoService
import com.skyfire.piano.platform.AppLaunch
import com.skyfire.piano.R
import com.skyfire.piano.core.keys.AutoKeys
import com.skyfire.piano.core.keys.Calibration
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.core.Playback
import com.skyfire.piano.core.keys.KeyLayout
import com.skyfire.piano.core.keys.KeyPoint
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.data.CloudApis
import com.skyfire.piano.data.CloudApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import com.skyfire.piano.data.CloudIndexCache
import com.skyfire.piano.data.CloudLibrary
import com.skyfire.piano.data.CloudPlugin
import com.skyfire.piano.data.CloudPluginStore
import com.skyfire.piano.data.CloudSearch
import com.skyfire.piano.core.sheet.SheetParser
import com.skyfire.piano.ui.overlay.OverlayLifecycleOwner
import com.skyfire.piano.ui.theme.SkyTheme
import com.skyfire.piano.ui.theme.themeConfig
import com.skyfire.piano.ui.overlay.attachOwners
import com.skyfire.piano.ui.overlay.detachCompose
import com.skyfire.piano.ui.overlay.BoxCalibrationContent
import com.skyfire.piano.ui.overlay.BubbleContent
import com.skyfire.piano.ui.overlay.CalibrationContent
import com.skyfire.piano.ui.overlay.PanelContent
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal fun OverlayService.refreshDownloaded(plugin: CloudPlugin?) {
        if (plugin == null) {
            cloudDownloaded = emptySet()
            return
        }
        // 目录扫描放到 IO：云端曲库下载过几百首时 listFiles 不该卡住宅面板
        scope.launch(Dispatchers.IO) {
            val found = runCatching {
                com.skyfire.piano.data.CloudLibrary.downloadedStems(plugin)
            }.getOrDefault(emptySet())
            withContext(Dispatchers.Main) {
                if (cloudPlugin?.id == plugin.id) cloudDownloaded = found
            }
        }
    }

internal fun OverlayService.syncLastCloudPlugin() {
        val id = prefs.lastCloudPlugin ?: return
        val plugin = cloudPlugins.firstOrNull { it.id == id } ?: return
        if (cloudPlugin?.id == plugin.id) return
        if (cloudMode) {
            selectCloud(plugin)
        } else {
            cloudPlugin = plugin
            cloudLocalFavorites = prefs.cloudFavoritesFor(plugin.id)
            cloudRemoteFavorites = emptySet()
        }
    }

internal fun OverlayService.publishCloudSongs(list: List<String>) {
        cloudSongs = list
        cloudSongsFold = if (list.isEmpty()) emptyList() else CloudSearch.fold(list)
    }

internal fun OverlayService.loadCloudPlugins() {
        if (!prefs.cloudEnabled) {
            cloudPlugins = emptyList()
            return
        }
        if (loadingCloudPlugins) return
        loadingCloudPlugins = true
        scope.launch {
            val list = withContext(Dispatchers.IO) { CloudPluginStore.installed(this@loadCloudPlugins) }
            cloudPlugins = list
            if (list.isEmpty()) {
                cloudPlugin = null
                cloudError = "还没有安装云曲库插件，去「云曲库 → 管理插件」安装"
            } else if (cloudPlugin?.id !in list.map { it.id }) {
                cloudPlugin = list.first()
            }
            loadingCloudPlugins = false
        }
    }

internal fun OverlayService.refreshCloud(force: Boolean = false) {
        if (!prefs.cloudEnabled) {
            cloudMode = false
            cloudPlugins = emptyList()
            cloudPlugin = null
            publishCloudSongs(emptyList())
            cloudLocalFavorites = emptySet()
            cloudRemoteFavorites = emptySet()
            cloudDownloaded = emptySet()
            resetCloudSearch()
            cloudError = null
            return
        }
        if (refreshingCloud) return
        refreshingCloud = true
        scope.launch {
            val list = withContext(Dispatchers.IO) { CloudPluginStore.installed(this@refreshCloud) }
            cloudPlugins = list
            refreshingCloud = false
            if (list.isEmpty()) {
                cloudPlugin = null
                publishCloudSongs(emptyList())
                cloudLocalFavorites = emptySet()
                cloudRemoteFavorites = emptySet()
                cloudError = "还没有安装云曲库插件，去「云曲库 → 管理插件」安装"
                cloudLoading = false
                return@launch
            }
            val plugin = list.firstOrNull { it.id == prefs.lastCloudPlugin }
                ?: cloudPlugin?.let { old -> list.firstOrNull { it.id == old.id } }
                ?: list.first()
            selectCloud(plugin, force)
        }
    }

internal fun OverlayService.selectCloud(plugin: CloudPlugin, force: Boolean = false) {
        if (!prefs.cloudEnabled) return
        cloudMode = true
        cloudPlugin = plugin
        prefs.lastCloudPlugin = plugin.id
        cloudLocalFavorites = prefs.cloudFavoritesFor(plugin.id)
        cloudRemoteFavorites = emptySet()
        resetCloudSearch()
        val api = cloudApis.getOrPut(plugin.id) { CloudApis.forPlugin(plugin) }
        val cached = cloudCache[plugin.id]
        if (cached != null && !force) {
            publishCloudSongs(cached)
            cloudLoading = false
            cloudError = null
            loadRemoteFavorites(api, plugin)
            refreshDownloaded(plugin)
            return
        }
        cloudLoading = true
        cloudError = null
        scope.launch {
            var versionHint: String? = null
            // 有缓存就先显示；没有版本接口的插件也用静态缓存，避免每次进来都等整库。
            val snapshot = withContext(Dispatchers.IO) {
                CloudIndexCache.read(this@selectCloud, plugin.id)
            }
            if (snapshot != null) {
                cloudCache[plugin.id] = snapshot.songs
                cloudIndexVersions[plugin.id] = snapshot.version
                if (cloudPlugin?.id == plugin.id) {
                    publishCloudSongs(snapshot.songs)
                    cloudLoading = false
                    cloudError = null
                }
                if (plugin.indexVersionPath.isNotBlank()) {
                    val remoteVersion = runCatching {
                        withContext(Dispatchers.IO) { api.indexVersion() }
                    }.getOrNull()
                    if (remoteVersion != null && remoteVersion == snapshot.version) {
                        loadRemoteFavorites(api, plugin)
                        runCatching { refreshDownloaded(plugin) }
                        return@launch
                    }
                    if (remoteVersion == null) {
                        if (cloudPlugin?.id == plugin.id) {
                            Playback.update { it.copy(message = "索引版本校验失败，先读本地缓存") }
                        }
                        loadRemoteFavorites(api, plugin)
                        runCatching { refreshDownloaded(plugin) }
                        return@launch
                    }
                    versionHint = remoteVersion
                }
            }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    api.list { partial ->
                        // 第一页先到就先亮；回调在 IO 线程，切回主线程更新状态。
                        scope.launch {
                            if (cloudPlugin?.id == plugin.id) {
                                publishCloudSongs(partial)
                                cloudLoading = false
                                cloudError = null
                            }
                        }
                    }
                }
            }
            result.onSuccess { songs ->
                cloudCache[plugin.id] = songs
                if (cloudPlugin?.id == plugin.id) {
                    publishCloudSongs(songs)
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
                        CloudIndexCache.write(
                            this@selectCloud,
                            plugin.id,
                            version,
                            songs,
                            api.canLoadMore,
                        )
                    }
                }
                loadRemoteFavorites(api, plugin)
                refreshDownloaded(plugin)
            }.onFailure {
                if (cloudPlugin?.id == plugin.id) {
                    cloudLoading = false
                    cloudError = it.message ?: "读取云曲库失败"
                }
            }
        }
    }

internal fun OverlayService.loadRemoteFavorites(api: CloudApi, plugin: CloudPlugin) {
        if (!api.canRemoteFavorites) return
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { api.remoteFavorites() }
            }
            if (cloudPlugin?.id != plugin.id) return@launch
            result.onSuccess { cloudRemoteFavorites = it.toSet() }
        }
    }

internal fun OverlayService.toggleCloudFavorite(name: String) {
        val plugin = cloudPlugin ?: return
        if (name in cloudRemoteFavorites && name !in cloudLocalFavorites) {
            Playback.update { it.copy(message = "这是插件提供的云端收藏") }
            return
        }
        val added = prefs.toggleCloudFavorite(plugin.id, name)
        cloudLocalFavorites = prefs.cloudFavoritesFor(plugin.id)
        pushCloudFavorite(plugin, name, added)
        Playback.update { it.copy(message = if (added) "已收藏云端曲" else "已取消收藏") }
    }

internal fun OverlayService.pushCloudFavorite(plugin: CloudPlugin, name: String, added: Boolean) {
        val api = cloudApis.getOrPut(plugin.id) { CloudApis.forPlugin(plugin) }
        if (!api.canSyncFavorites) return
        val all = cloudLocalFavorites + cloudRemoteFavorites
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { api.syncFavorites(name, added, all) }
            }.onFailure {
                Logx.log("云曲库", "收藏写回失败（${plugin.id}）：${it.message}")
            }
        }
    }

internal fun OverlayService.resetCloudSearch() {
        cloudSearchJob?.cancel()
        cloudSearchJob = null
        cloudSearchSeq++
        cloudSearchResults = null
        cloudSearching = false
        cloudSearchError = null
    }

internal fun OverlayService.searchCloud(raw: String) {
        if (!prefs.cloudEnabled || !cloudMode) return
        val plugin = cloudPlugin ?: return
        val query = raw.trim()
        val api = cloudApis.getOrPut(plugin.id) { CloudApis.forPlugin(plugin) }
        cloudSearchJob?.cancel()
        cloudSearchJob = null
        cloudSearchSeq++
        val seq = cloudSearchSeq
        if (query.isEmpty() || !api.canSearch) {
            cloudSearchResults = null
            cloudSearching = false
            cloudSearchError = null
            return
        }
        cloudSearching = true
        cloudSearchError = null
        cloudSearchJob = scope.launch {
            delay(350)
            val result = runCatching {
                withContext(Dispatchers.IO) { api.search(query, 1, 200) }
            }
            if (seq != cloudSearchSeq || cloudPlugin?.id != plugin.id) return@launch
            cloudSearching = false
            result.onSuccess {
                cloudSearchResults = it
                cloudSearchError = null
            }.onFailure {
                cloudSearchResults = null
                cloudSearchError = it.message ?: "搜索失败"
            }
        }
    }

internal fun OverlayService.pickCloud(name: String) {
        if (cloudBusy != null) return
        if (!prefs.cloudEnabled) {
            toast("云曲库未开启，到设置里打开")
            return
        }
        val plugin = cloudPlugin ?: CloudPluginStore.installed(this).firstOrNull() ?: run {
            Playback.update { it.copy(message = "还没有安装云曲库插件") }
            return
        }
        val layout = if (prefs.keyboardMode) {
            KeyLayout.empty(
                prefs.activeKeyboardProfile().keyRows,
                prefs.activeKeyboardProfile().keyCount,
                prefs.activeKeyboardProfile().cols,
            )
        } else {
            prefs.layout()?.takeIf { it.complete }
        }
        if (layout == null) {
            toast("先标定琴键，再弹云端曲")
            return
        }
        val controller = Playback.controller
        if (controller == null) {
            Playback.update { it.copy(message = "演奏服务没连上，先回主界面开启") }
            return
        }
        cloudBusy = name
        Playback.update { it.copy(message = "正在下载「${name.substringBeforeLast('.')}」…") }
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val existing = CloudLibrary.existingFile(plugin, name)
                    val raw = if (existing == null) CloudApis.forPlugin(plugin).fetch(name) else null
                    val file = existing ?: CloudLibrary.save(this@pickCloud, prefs, plugin, name, raw!!)
                    val text = raw ?: com.skyfire.piano.core.sheet.TextDecode.decode(file.readBytes()).text
                    val profile = if (prefs.keyboardMode) prefs.activeKeyboardProfile() else null
                    val targetCount = profile?.keyCount ?: prefs.touchKeyCount()
                    val targetCols = profile?.cols ?: prefs.touchCols()
                    // 先用最大键数解析；超出当前方案只提示，不阻止下载/预览。
                    val probe = SheetParser.parse(
                        text = text,
                        layout = profile?.keyRows ?: prefs.keyRows,
                        mapping = prefs.sheetKeyMapping,
                        title = name.substringBeforeLast('.'),
                        path = file.absolutePath,
                        keyCount = 32,
                        cols = targetCols,
                    )
                    probe.fitToKeys(targetCount, targetCols, prefs.outOfRangeMode)
                }
            }
            cloudBusy = null
            // 刚下载完的文件已经落盘，重算「已下载」集合，返回列表时立刻能看出来
            refreshDownloaded(plugin)
            result.onSuccess { sheet ->
                // 和主界面保持一致：下载完只装谱并打开二级控制条，停在那里等用户点播放。
                controller.prepare(sheet, layout)
                panelLevel = 1
                panelFocusable(false)
                val warning = sheet.warning
                if (warning != null) toast(warning)
                else Playback.update { it.copy(message = "已下载，点播放开始「${sheet.title}」") }
                // 云曲库文件不在本地曲库目录里，不必重扫面板列表
            }.onFailure {
                toast("云曲库读取失败：${it.message ?: "未知错误"}")
            }
        }
    }

