package com.skyfire.piano.ui

import com.skyfire.piano.ui.kit.Glyphs
import android.os.SystemClock

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.SettingRow
import com.skyfire.piano.ui.kit.Switch
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 用到的开源组件：名字 / 版本 / 许可 / 干了什么 / 项目主页 */
private data class Lib(
    val name: String,
    val version: String,
    val license: String,
    val use: String,
    val url: String,
)

/** 参考过交互/结构的开源项目：只参考，不复制源码 */
private data class Ref(
    val name: String,
    val use: String,
    val url: String,
)

private val REFS = listOf(
    Ref(
        "InstallerX-Revived",
        "预测性返回动画枚举、主题设置弹窗和二级页转场的交互参考",
        "https://github.com/wxxsfxyzm/InstallerX-Revived",
    ),
    Ref(
        "SukiSU Ultra / Nova",
        "首页激活/未激活状态窗、悬浮底栏与多引擎布局的交互参考",
        "https://github.com/SukiSU-Ultra/SukiSU-Ultra",
    ),
    Ref(
        "KernelSU",
        "SukiSU 的上游项目；root 管理器状态页和模块页的信息架构参考",
        "https://github.com/tiann/KernelSU",
    ),
)

private val LIBS = listOf(
    Lib(
        "Kotlin", "2.4.20", "Apache-2.0",
        "开发语言；协程用于后台解析与采样解码。",
        "https://github.com/JetBrains/kotlin",
    ),
    Lib(
        "Jetpack Compose", "1.12.0", "Apache-2.0",
        "界面框架：排版、动画、手势（Runtime / Foundation / UI）",
        "https://github.com/JetBrains/compose-multiplatform",
    ),
    Lib(
        "AndroidX Activity", "1.13.0", "Apache-2.0",
        "Activity 结果回调、预测性返回（Predictive Back）",
        "https://github.com/androidx/androidx",
    ),
    Lib(
        "AndroidX Core", "1.18.0", "Apache-2.0",
        "系统 API 兼容层",
        "https://github.com/androidx/androidx",
    ),
    Lib(
        "AndroidX Lifecycle", "2.10.0", "Apache-2.0",
        "Compose 里的生命周期感知",
        "https://github.com/androidx/androidx",
    ),
    Lib(
        "Miuix UI", "0.9.4", "Apache-2.0",
        "界面风格：卡片、底栏、弹窗与基础控件。",
        "https://github.com/compose-miuix-ui/miuix",
    ),
    Lib(
        "Miuix Blur", "0.9.4", "Apache-2.0",
        "液态玻璃底栏的 backdrop、模糊和折射",
        "https://github.com/compose-miuix-ui/miuix",
    ),
    Lib(
        "COUI-Kit", "0.0.1-alpha24", "MPL-2.0",
        "ColorOS 17 引擎：分组卡、设置行、开关、滑条、锚点菜单与浮动底栏。",
        "https://github.com/ItosEO/COUI-Kit",
    ),
    Lib(
        "Material 3", "1.5.0-alpha22", "Apache-2.0",
        "可切换的 Material 引擎：开关、滑杆、输入框、弹窗",
        "https://developer.android.com/jetpack/androidx/releases/compose-material3",
    ),
    Lib(
        "material-color-utilities", "5.0.1", "Apache-2.0",
        "HCT 调色盘生成（materialkolor 的 Kotlin 移植）",
        "https://github.com/jordond/materialkolor",
    ),
    Lib(
        "KotlinX Coroutines", "1.9.0", "Apache-2.0",
        "后台扫描、解析、注入的协程调度",
        "https://github.com/Kotlin/kotlinx.coroutines",
    ),
    Lib(
        "Shizuku API / Provider", "13.1.5", "Apache-2.0",
        "在用户授权前提下提供 shell 级调用与权限 Provider。",
        "https://github.com/RikkaApps/Shizuku-API",
    ),
    Lib(
        "Apache Commons Compress", "1.27.1", "Apache-2.0",
        "解压 tar / tar.gz / tgz / gz / bz2 谱面包",
        "https://github.com/apache/commons-compress",
    ),
    Lib(
        "AndroidX Graphics Shapes", "1.1.0", "Apache-2.0",
        "Material 3 的形变与形状（传递依赖）",
        "https://developer.android.com/jetpack/androidx/releases/graphics",
    ),
    Lib(
        "JUnit", "4.13.2", "EPL-1.0",
        "单元测试（仅构建时使用，不随 APK 分发）。",
        "https://github.com/junit-team/junit4",
    ),
)

private const val REPO_URL = "https://github.com/sky-skyfire/skyfire"
private const val ISSUES_URL = "https://github.com/sky-skyfire/skyfire/issues"
private const val LICENSE_URL = "https://github.com/sky-skyfire/skyfire/blob/main/LICENSE"

@Composable
internal fun AboutScreen(state: MainState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val colors = MiuixTheme.colorScheme
    fun openUrl(url: String) {
        runCatching { uriHandler.openUri(url) }
            .onFailure { state.toast("没有能打开链接的应用") }
    }
    val packageInfo = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0)
    }.getOrNull()
    val version = packageInfo?.versionName ?: "-"
    val versionCode = packageInfo?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L
    // 开源列表默认展开；开关关掉只留一句许可说明，截图/演示时页面更短
    var showLibs by rememberSaveable { mutableStateOf(true) }
    // 版本号连点 5 次进调试设置；1.8s 没接着点就重新计数，避免误触积累。
    var versionTaps by remember { mutableIntStateOf(0) }
    var lastVersionTap by remember { mutableLongStateOf(0L) }
    fun tapVersion() {
        val now = SystemClock.uptimeMillis()
        if (now - lastVersionTap > 1800L) versionTaps = 0
        lastVersionTap = now
        versionTaps++
        when {
            versionTaps >= 5 -> {
                versionTaps = 0
                // 长按 5 次：打开调试模式，并进入独立调试页
                state.setDebugVisibility(true)
                state.sub = "debug"
                state.settingsCategory = "调试"
                state.toast("调试模式已开启")
            }
            versionTaps >= 3 -> state.toast("再点 ${5 - versionTaps} 次进入调试设置")
        }
    }

    SubPage(
        state = state,
        key = "about",
        title = "关于",
        subtitle = "萤火琴匣 $version",
        onBack = onBack,
    ) { mod ->
        Column(mod) {
            Spacer(Modifier.height(4.dp))

            SectionHeader("应用信息")
            GroupCard {
                SettingRow(
                    title = "版本号",
                    subtitle = buildString {
                        append("$version ($versionCode)")
                        if (versionTaps >= 3) append(" · 再点 ${5 - versionTaps} 次进入调试设置")
                    },
                    onClick = { tapVersion() },
                )
                DividerLine()
                SettingRow(
                    title = "开源仓库",
                    subtitle = "github.com/sky-skyfire/skyfire",
                    trailing = {
                        Box(Modifier.size(14.dp)) {
                            Glyphs.ArrowUpRight(colors.onSurfaceVariantSummary)
                        }
                    },
                    onClick = { openUrl(REPO_URL) },
                )
                DividerLine()
                SettingRow(
                    title = "问题反馈",
                    subtitle = "提交 issue 或查看已知问题",
                    trailing = {
                        Box(Modifier.size(14.dp)) {
                            Glyphs.ArrowUpRight(colors.onSurfaceVariantSummary)
                        }
                    },
                    onClick = { openUrl(ISSUES_URL) },
                )
                DividerLine()
                SettingRow(
                    title = "许可证",
                    subtitle = "GNU General Public License v3.0",
                    trailing = {
                        Box(Modifier.size(14.dp)) {
                            Glyphs.ArrowUpRight(colors.onSurfaceVariantSummary)
                        }
                    },
                    onClick = { openUrl(LICENSE_URL) },
                )
                DividerLine()
                SettingRow(
                    title = "萤火琴匣",
                    subtitle = "面向 Sky 的本地演奏辅助工具，支持 14 / 15 / 21 键布局、谱面编辑与音色试听。",
                )
                DividerLine()
                SettingRow(
                    title = "运行方式",
                    subtitle = "谱面解析、键位标定、触摸注入与采样播放均在本机完成；源代码以 GPL-3.0 开源。",
                )
                DividerLine()
                SettingRow(
                    title = "默认不联网",
                    subtitle = "除主动安装并启用云曲库插件外，应用不会上传本地谱面、账号信息或使用数据；插件仅访问其声明的第三方服务。",
                )
            }

            SectionHeader("参考的开源项目")
            GroupCard {
                REFS.forEachIndexed { i, ref ->
                    if (i > 0) DividerLine()
                    SettingRow(
                        title = ref.name,
                        subtitle = "${ref.use}\n仅参考交互与结构，未使用其源码。",
                        trailing = {
                            Box(Modifier.size(14.dp)) {
                                Glyphs.ArrowUpRight(colors.onSurfaceVariantSummary)
                            }
                        },
                        onClick = {
                            runCatching { uriHandler.openUri(ref.url) }
                                .onFailure { state.toast("没有能打开链接的应用") }
                        },
                    )
                }
            }

            SectionHeader("使用的开源项目")
            GroupCard {
                SettingRow(
                    title = "显示开源项目",
                    subtitle = "关闭后仅保留许可声明",
                    trailing = {
                        Switch(
                            checked = showLibs,
                            onCheckedChange = { showLibs = it },
                        )
                    },
                )
            }
            if (showLibs) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "点击任一条目可访问项目主页。",
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                Spacer(Modifier.height(6.dp))
                GroupCard {
                    LIBS.forEachIndexed { i, lib ->
                        if (i > 0) DividerLine()
                        SettingRow(
                            title = "${lib.name}  ${lib.version}",
                            subtitle = "${lib.use}\n许可：${lib.license}",
                            trailing = {
                                Box(Modifier.size(14.dp)) {
                                    Glyphs.ArrowUpRight(colors.onSurfaceVariantSummary)
                                }
                            },
                            onClick = {
                                runCatching { uriHandler.openUri(lib.url) }
                                    .onFailure { state.toast("没有能打开链接的应用") }
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "除 JUnit（EPL-1.0，仅用于构建）外，其余组件均以 Apache-2.0 许可发布，" +
                    "版权归各自作者所有。本应用仅调用上述组件，未修改其源码。",
                fontSize = 11.sp,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Spacer(Modifier.height(18.dp))
            SectionHeader("数据与隐私")
            GroupCard {
                SettingRow(
                    title = "文件访问",
                    subtitle = "仅读写用户指定的曲库目录与应用私有目录，不访问其他文件。",
                )
                DividerLine()
                SettingRow(
                    title = "目录结构",
                    subtitle = "应用数据位于 Sky音乐/，分为曲库、乐器插件、转换输出与导入明细；曲库与插件位置均可调整。",
                )
                DividerLine()
                SettingRow(
                    title = "备份",
                    subtitle = "编辑器每次保存前会在「编辑器备份」中生成 .bak 副本，可在编辑器内回退。",
                )
            }

            Spacer(Modifier.height(18.dp))
            SectionHeader("第三方插件")
            GroupCard {
                SettingRow(
                    title = "云曲库插件",
                    subtitle = "插件由第三方提供，应用不审核其内容、合法性与安全性；安装前请确认来源、授权与用途。",
                )
            }

            Spacer(Modifier.height(18.dp))
            SectionHeader("版权与免责")
            GroupCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(
                        "本应用是独立的本地演奏辅助工具，与 Sky 及其官方无关联，也未获得其授权、认可或赞助。",
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "云曲库插件由第三方提供，应用不审核其内容、合法性与安全性；安装前请确认来源、授权与用途。",
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "软件按现状提供，不附带任何明示或暗示的担保；使用产生的账号、设备或数据风险由使用者自行承担。",
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "© 2026 Skyfire contributors。本项目以 GPL-3.0 开源；开源组件版权归各自作者所有，许可证见上。感谢开源社区与云曲库插件作者。",
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        color = colors.onSurface,
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            SectionHeader(Disclaimer.TITLE)
            GroupCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(
                        text = "首次启动需阅读以下条款 ${Disclaimer.READ_SECONDS} 秒；继续使用即视为同意本条款。",
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(10.dp))
                    Disclaimer.paragraphs.forEachIndexed { i, paragraph ->
                        if (i > 0) Spacer(Modifier.height(10.dp))
                        Text(
                            text = paragraph,
                            fontSize = 12.sp,
                            lineHeight = 19.sp,
                            color = colors.onSurface,
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            Text(
                "使用中如遇问题，可在项目仓库提交 issue，或先查阅设置中的帮助信息。",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
