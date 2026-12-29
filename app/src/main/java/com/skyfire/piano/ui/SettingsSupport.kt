package com.skyfire.piano.ui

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
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.WindowDialog
@Composable
internal fun SettingsCategoryChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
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
    val colors = MiuixTheme.colorScheme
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
