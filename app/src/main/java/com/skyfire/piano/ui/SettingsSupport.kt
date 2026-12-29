package com.skyfire.piano.ui

import com.skyfire.piano.ui.theme.SkyColors
import com.skyfire.piano.ui.theme.THEME_DARK
import com.skyfire.piano.ui.theme.THEME_LIGHT
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import com.skyfire.piano.platform.A11y
import com.skyfire.piano.service.VolumeKeyDaemon
import com.skyfire.piano.service.KeepAliveService
import com.skyfire.piano.core.keys.GamepadInput
import com.skyfire.piano.core.keys.GamepadMap
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.service.play.GameDetect
import com.skyfire.piano.data.StoragePaths
import com.skyfire.piano.core.sheet.SustainMode
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.CardBlock
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.SeparatedGroupCard
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.components.OptionPreference
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.SegmentedRow
import com.skyfire.piano.ui.components.SettingRow
import com.skyfire.piano.ui.components.StatusPill
import com.skyfire.piano.ui.kit.tapHaptic
import com.skyfire.piano.ui.kit.Slider
import com.skyfire.piano.ui.kit.Switch
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.kit.TextField
import com.skyfire.piano.ui.kit.WindowDialog
@Composable
internal fun SettingsCategoryChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = SkyColors.current
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(if (selected) colors.primary else colors.surfaceVariant)
            .tapHaptic { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) colors.onPrimary else colors.onSurfaceSecondary,
            fontSize = 15.sp,
            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold
            else androidx.compose.ui.text.font.FontWeight.Normal,
            maxLines = 1,
        )
    }
}


internal fun a11ySummary(state: MainState): String = when {
    state.shellMode -> "当前走 ${state.injectLabel}，无障碍服务未参与"
    !state.a11yOn -> "未开启；开启后不用 root / Shizuku 也能注入触摸"
    !state.serviceConnected -> "已开启，但服务没有连上；点「查看」重新绑定"
    else -> "已开启并连接，可以注入触摸"
}

@Composable
internal fun A11yStatusLine(label: String, value: String, ok: Boolean) {
    val colors = SkyColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
        StatusPill(value, ok)
    }
}

/** 「一键开启」按钮上显示当前可用的后端，避免点进去才发现没有 Shizuku/root。 */
object AppBackendHint {
    @Volatile
    var text: String = "Shizuku / root 不可用时，会跳转系统设置页"

    fun update(backend: String) {
        text = when (backend) {
            "Shizuku" -> "Shizuku 已就绪，可一键开启"
            "root" -> "root 已就绪，可一键开启"
            else -> "Shizuku / root 不可用时，会跳转系统设置页"
        }
    }
}

/** 设置页那行「主题与外观」的摘要，别让人点进去才知道现在是什么配置。 */
@androidx.compose.runtime.Composable
internal fun appearanceSummary(state: MainState): String {
    val engine = com.skyfire.piano.ui.theme.ThemeEngine.from(state.themeEngine).label
    val mode = com.skyfire.piano.i18n.I18n.tr(
        when (state.theme) {
            THEME_LIGHT -> "浅色"
            THEME_DARK -> "深色"
            else -> "跟随系统"
        },
    )
    val color = com.skyfire.piano.i18n.I18n.tr(
        when {
            state.dynamicColor -> "壁纸取色"
            state.seedColor != 0 -> "自定义色"
            else -> "默认色"
        },
    )
    val amoled = if (state.amoled) " · AMOLED" else ""
    return "$engine · $mode · $color$amoled"
}


/** 设置 → 曲库 → 数据：导出/导入设置与键位。 */
@Composable
internal fun SettingsDataSection(
    onExportSettings: () -> Unit,
    onExportKeys: () -> Unit,
    onImportKeys: () -> Unit,
) {
    SectionHeader("数据")
    SeparatedGroupCard {
        SettingRow(
            title = "导出设置",
            subtitle = "将当前主题、键位与注入方式导出为 JSON 文件。",
            onClick = onExportSettings,
        )
        DividerLine()
        SettingRow(
            title = "导出键位",
            subtitle = "导出当前方案的键位坐标，可用于存档或更换设备。",
            onClick = onExportKeys,
        )
        DividerLine()
        SettingRow(
            title = "导入键位",
            subtitle = "选择之前导出的 skyfire-keymap.json，按当前屏幕比例套用。",
            onClick = onImportKeys,
        )
    }
}

/** 设置 → 关于。 */
@Composable
internal fun SettingsAboutSection(state: MainState) {
    SectionHeader("关于")
    SeparatedGroupCard {
        SettingRow(
            title = "萤火琴匣",
            subtitle = "${state.versionName} · 本地自动演奏；云曲库插件需主动联网。",
            trailing = {
                Text("›", fontSize = 16.sp, color = SkyColors.current.onSurfaceVariantSummary)
            },
            onClick = { state.sub = "about" },
        )
        DividerLine()
        SettingRow(
            title = "运行方式",
            subtitle = "谱面解析、键位标定与触摸注入均在本机完成，仅云曲库联网。",
        )
        DividerLine()
        SettingRow(
            title = "数据位置",
            subtitle = "数据存放于应用私有目录，不修改原有曲库。",
        )
        DividerLine()
        SettingRow(
            title = "开源许可",
            subtitle = "Kotlin、Compose、Miuix、COUI 等组件及各自许可证",
            trailing = {
                Text("›", fontSize = 16.sp, color = SkyColors.current.onSurfaceVariantSummary)
            },
            onClick = { state.sub = "about" },
        )
        DividerLine()
        SettingRow(
            title = "第三方云曲库",
            subtitle = "插件由第三方提供，应用只读取其声明的接口；请自行确认来源与授权。",
        )
        DividerLine()
        SettingRow(
            title = "版权与免责",
            subtitle = "© 2026 萤火琴匣 · 与任何游戏官方无关；软件按现状提供。",
        )
    }
}
