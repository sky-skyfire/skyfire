package com.skyfire.piano.platform

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.annotation.DrawableRes
import com.skyfire.piano.R

/**
 * 桌面图标：4 套设计 × 2 种形态，一共 8 个 activity-alias。
 *
 * Android 不允许 App 运行时改自己的 launcher 图标，标准做法就是给 MainActivity 挂
 * 一组 alias，每个 alias 自带 icon，再由 PackageManager 决定启用哪一个。
 *
 * 每套设计都有两份：
 *  - 动态取色版（adaptive icon 里带 <monochrome>），Android 13+ 桌面会按壁纸染色；
 *  - 静态版（同图但不带 monochrome），保持原色。
 * 开不开「动态取色」只是换启用哪个 alias，不是运行时改图片。
 */
data class LauncherIcon(
    val id: String,
    val label: String,
    @param:DrawableRes val dynamicIconRes: Int,
    @param:DrawableRes val staticIconRes: Int,
    @param:DrawableRes val foregroundRes: Int,
    /** alias 类名后缀：MainActivityAlias<Suffix> / MainActivityAlias<Suffix>Static */
    val aliasSuffix: String,
    /** 预览用的底色渐变，和对应 adaptive icon 的背景一致 */
    val colorStart: Long,
    val colorEnd: Long,
)

object LauncherIcons {

    private const val TAG = "LauncherIcons"
    private const val PKG = "com.skyfire.piano"
    private const val MAIN = "$PKG.MainActivity"

    val all: List<LauncherIcon> = listOf(
        LauncherIcon(
            "default", "默认",
            R.mipmap.ic_launcher, R.mipmap.ic_launcher_static,
            R.drawable.ic_launcher_foreground, "Default",
            0xFF6AA6FF, 0xFF7C63F2,
        ),
        LauncherIcon(
            "aurora", "极光",
            R.mipmap.ic_launcher_aurora, R.mipmap.ic_launcher_aurora_static,
            R.drawable.ic_launcher_foreground, "Aurora",
            0xFF3ED6C4, 0xFF2C7BE5,
        ),
        LauncherIcon(
            "night", "夜色",
            R.mipmap.ic_launcher_night, R.mipmap.ic_launcher_night_static,
            R.drawable.ic_launcher_foreground, "Night",
            0xFF2B2F3C, 0xFF12141C,
        ),
        LauncherIcon(
            "sakura", "樱",
            R.mipmap.ic_launcher_sakura, R.mipmap.ic_launcher_sakura_static,
            R.drawable.ic_launcher_foreground, "Sakura",
            0xFFFFB6D2, 0xFFEE6FA6,
        ),
    )

    fun find(id: String?): LauncherIcon = all.firstOrNull { it.id == id } ?: all.first()

    internal fun aliasFor(iconId: String, dynamicColor: Boolean): String {
        val icon = find(iconId)
        return "$MAIN" + "Alias" + icon.aliasSuffix + if (dynamicColor) "" else "Static"
    }

    internal fun allAliasClasses(): List<String> = all.flatMap { icon ->
        listOf("$MAIN" + "Alias" + icon.aliasSuffix, "$MAIN" + "Alias" + icon.aliasSuffix + "Static")
    }

    /** 只留选中的别名启用；DONT_KILL_APP，切换时应用不会被系统杀掉。 */
    fun apply(context: Context, icon: LauncherIcon, dynamicColor: Boolean) {
        val pm = context.packageManager
        val target = aliasFor(icon.id, dynamicColor)
        // MainActivity 本身不再挂 LAUNCHER，但保持启用：快捷方式/通知还要能直接起它
        setEnabled(pm, ComponentName(context.packageName, MAIN), true)
        setEnabled(pm, ComponentName(context.packageName, target), true)
        allAliasClasses()
            .filter { it != target }
            .forEach { setEnabled(pm, ComponentName(context.packageName, it), false) }
    }

    fun isApplied(context: Context, icon: LauncherIcon, dynamicColor: Boolean): Boolean {
        val pm = context.packageManager
        if (!isEnabled(pm, ComponentName(context.packageName, MAIN))) return false
        val target = aliasFor(icon.id, dynamicColor)
        return isEnabled(pm, ComponentName(context.packageName, target)) &&
            allAliasClasses()
                .filter { it != target }
                .none { isEnabled(pm, ComponentName(context.packageName, it)) }
    }

    /**
     * 只在组件状态和设置不一致时才动组件。
     *
     * 切组件可能让部分 ROM 重启进程；所以不要在这个任务正在启动/前台时调用，
     * 放到退到后台或升级广播里做。
     */
    fun applyIfNeeded(context: Context, icon: LauncherIcon, dynamicColor: Boolean) {
        if (!isApplied(context, icon, dynamicColor)) {
            runCatching { apply(context, icon, dynamicColor) }
                .onFailure { Log.w(TAG, "cannot apply the launcher icon", it) }
        }
    }

    /** 当前实际启用的别名对应的图标和形态。 */
    fun current(context: Context, storedId: String?, storedDynamic: Boolean): Pair<LauncherIcon, Boolean> {
        val pm = context.packageManager
        all.forEach { icon ->
            if (isEnabled(pm, ComponentName(context.packageName, "$MAIN" + "Alias" + icon.aliasSuffix))) {
                return icon to true
            }
            if (isEnabled(pm, ComponentName(context.packageName, "$MAIN" + "Alias" + icon.aliasSuffix + "Static"))) {
                return icon to false
            }
        }
        return find(storedId) to storedDynamic
    }

    private fun isEnabled(pm: PackageManager, component: ComponentName): Boolean {
        val state = runCatching { pm.getComponentEnabledSetting(component) }.getOrDefault(
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
        )
        return when (state) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED,
            -> false
            else -> runCatching { pm.getActivityInfo(component, 0).enabled }.getOrDefault(false)
        }
    }

    private fun setEnabled(pm: PackageManager, component: ComponentName, enabled: Boolean) {
        runCatching {
            pm.setComponentEnabledSetting(
                component,
                if (enabled) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                },
                PackageManager.DONT_KILL_APP,
            )
        }.onFailure { Log.w(TAG, "cannot set $component", it) }
    }
}
