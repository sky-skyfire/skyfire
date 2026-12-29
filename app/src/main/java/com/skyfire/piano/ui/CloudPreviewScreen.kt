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
