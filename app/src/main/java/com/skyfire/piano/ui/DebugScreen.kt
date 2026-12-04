package com.skyfire.piano.ui

import android.content.ClipData
import com.skyfire.piano.i18n.I18n
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.SettingRow
import com.skyfire.piano.ui.kit.Switch
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.theme.ThemeEngine
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 调试设置：只能从「关于 → 版本号」连续点 5 次进入。
 *
 * 这里放的是「默认不给人看、但排障/尝鲜有用」的开关，不堆假数据：
 * 隐藏引擎、按键振动、注入测试、重新免责声明、曲库重扫、设备信息复制。
 */
@Composable
internal fun DebugScreen(state: MainState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    val pkg = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
    }
    val versionName = pkg?.versionName ?: state.versionName
    val versionCode = pkg?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L
    var hapticsOn by remember { mutableStateOf(state.prefs.haptics) }

    fun setReveal(on: Boolean) {
        state.revealHiddenEngines = on
        state.prefs.revealHiddenEngines = on
        ThemeEngine.allowHidden = on
        // 关掉时正停在 Apple 上：先退回 Miuix，避免下次启动被门禁打回而界面还是 Apple。
        if (!on && state.themeEngine == ThemeEngine.APPLE.id) {
            state.themeEngine = ThemeEngine.MIUIX.id
            state.prefs.themeEngine = ThemeEngine.MIUIX.id
        }
    }

    fun debugInfo(): String = buildString {
        appendLine("萤火琴匣 $versionName ($versionCode)")
        appendLine("引擎：${ThemeEngine.from(state.themeEngine).label} (${state.themeEngine})")
        appendLine("Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        appendLine("设备：${Build.MANUFACTURER} ${Build.MODEL}")
        append("注入：${state.injectBackend} · Shizuku=${state.shizukuOk} · root=${state.rootOk}")
    }

    SubPage(
        state = state,
        key = "debug",
        title = "调试设置",
        subtitle = "默认隐藏 · 关于页连点版本号进入",
        onBack = onBack,
    ) { mod ->
        Column(mod) {
            Spacer(Modifier.height(4.dp))

            SectionHeader("调试开关")
            GroupCard {
                SettingRow(
                    title = "调试模式",
                    subtitle = if (state.debugVisible) {
                        "关闭后整个调试页消失；手柄开关保持原状，再次长按版本号 5 次可重新打开"
                    } else {
                        "已关闭；长按版本号 5 次打开这个页面"
                    },
                    trailing = {
                        Switch(
                            checked = state.debugVisible,
                            onCheckedChange = {
                                state.setDebugVisibility(it)
                                if (!it) onBack()
                            },
                        )
                    },
                    onClick = {
                        val next = !state.debugVisible
                        state.setDebugVisibility(next)
                        if (!next) onBack()
                    },
                )
                DividerLine()
                SettingRow(
                    title = "手柄模式",
                    subtitle = if (state.gamepadVisible) {
                        "设置已显示「手柄」演奏方式；不同布局方案的按键分配不同，当前只适配第 0 套"
                    } else {
                        "关闭后隐藏手柄入口，并停止正在运行的手柄模式"
                    },
                    trailing = {
                        Switch(
                            checked = state.gamepadVisible,
                            onCheckedChange = { state.setGamepadVisibility(it) },
                        )
                    },
                    onClick = { state.setGamepadVisibility(!state.gamepadVisible) },
                )
            }

            SectionHeader("界面")
            GroupCard {
                SettingRow(
                    title = "显示隐藏的界面引擎",
                    subtitle = if (state.revealHiddenEngines) {
                        "外观页已显示 Material 3 与 Apple"
                    } else {
                        "外观页只留 Miuix / COUI；打开后可试用 Material 3、Apple"
                    },
                    trailing = {
                        Switch(
                            checked = state.revealHiddenEngines,
                            onCheckedChange = { setReveal(it) },
                        )
                    },
                    onClick = { setReveal(!state.revealHiddenEngines) },
                )
                DividerLine()
                SettingRow(
                    title = "按键振动",
                    subtitle = if (hapticsOn) "点按按钮、设置行、底栏时轻振一下" else "已关闭",
                    trailing = {
                        Switch(
                            checked = hapticsOn,
                            onCheckedChange = {
                                hapticsOn = it
                                state.prefs.haptics = it
                            },
                        )
                    },
                    onClick = {
                        hapticsOn = !hapticsOn
                        state.prefs.haptics = hapticsOn
                    },
                )
            }

            SectionHeader("诊断")
            GroupCard {
                SettingRow(
                    title = "注入测试",
                    subtitle = if (state.keyboardMode) {
                        "键盘模式不注入触摸，切回触摸模式再用"
                    } else {
                        "把 15 个键位标到测试网格，播放音阶看格子计数"
                    },
                    trailing = {
                        Text(
                            if (state.keyboardMode) "无需" else "打开",
                            fontSize = 12.sp,
                            color = colors.primary,
                        )
                    },
                    onClick = if (state.keyboardMode) {
                        null
                    } else {
                        {
                            TapProbe.reset()
                            state.probe = true
                        }
                    },
                )
                DividerLine()
                SettingRow(
                    title = "重新扫描曲库",
                    subtitle = "改过曲库目录或用外部工具增删谱面后，立即重建索引",
                    trailing = {
                        Text("重扫", fontSize = 12.sp, color = colors.primary)
                    },
                    onClick = {
                        scope.launch {
                            state.toast("正在重新扫描曲库")
                            state.refreshSongs()
                            state.toast("曲库已刷新：${state.songs.size} 首")
                        }
                    },
                )
                DividerLine()
                SettingRow(
                    title = "重新显示免责声明",
                    subtitle = "下次启动回到首次启动状态，方便演示/截图",
                    trailing = {
                        Text("重置", fontSize = 12.sp, color = colors.primary)
                    },
                    onClick = {
                        state.prefs.disclaimerAccepted = false
                        state.toast("已重置，下次启动会重新显示免责声明")
                    },
                )
            }

            SectionHeader("环境")
            GroupCard {
                SettingRow(
                    title = "版本号",
                    subtitle = "$versionName ($versionCode)",
                )
                DividerLine()
                SettingRow(
                    title = "界面引擎",
                    subtitle = "${ThemeEngine.from(state.themeEngine).label} · ${state.themeEngine}",
                )
                DividerLine()
                SettingRow(
                    title = "系统",
                    subtitle = "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT} · ${Build.MODEL}",
                )
                DividerLine()
                SettingRow(
                    title = "复制调试信息",
                    subtitle = "版本、引擎、设备、注入状态，粘贴到反馈里",
                    trailing = {
                        Text("复制", fontSize = 12.sp, color = colors.primary)
                    },
                    onClick = {
                        val clip = ctx.getSystemService(ClipboardManager::class.java)
                        clip?.setPrimaryClip(ClipData.newPlainText(I18n.tr("萤火琴匣调试信息"), debugInfo()))
                        state.toast("调试信息已复制")
                    },
                )
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "这些开关只在本机生效，不会上传，也不会改变线上默认值。",
                fontSize = 11.sp,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}
