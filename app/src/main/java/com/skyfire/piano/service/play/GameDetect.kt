package com.skyfire.piano.service.play

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/**
 * 判断前台包是不是 Sky、是不是应该忽略。
 *
 * 不绑定固定渠道包名：已知包名 > 设置里手动选择的包名 > CATEGORY_GAME /
 * 应用名像 Sky；启动器、输入法、系统 UI、设置、权限弹窗都忽略。
 * 自动学习/启动的包名由 Prefs.gamePackage 保存。
 */
object GameDetect {

    val SKY_PACKAGES = linkedSetOf(
        "com.netease.sky",                    // 网易官服
        "com.netease.sky.bili",               // B 服
        "com.netease.sky.bilibili",           // B 服（部分下载站写法）
        "com.netease.sky.aligames",           // 九游/阿里渠道
        "com.netease.sky.vivo",               // vivo 渠道
        "com.netease.sky.nearme.gamecenter",  // OPPO 渠道
        "com.tencent.tmgp.eyou.eygy",         // 应用宝渠道
        "com.tgc.sky.android",                // 国际服
        "com.tgc.sky.android.huawei",         // 国际服华为
        "pw.skygy.app",                       // MuMu 里的第三方 Sky 客户端
    )

    /** 设置页里给用户选的应用；likely=true 的排在前面。 */
    data class LaunchableApp(
        val packageName: String,
        val label: String,
        val likely: Boolean,
    )

    val IGNORED_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.hihonor.systemui",
        "com.huawei.systemui",
        "com.android.settings",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.google.android.inputmethod.latin",
        "com.sohu.inputmethod.sogou",
        "com.baidu.input",
        "com.iflytek.inputmethod",
    )

    /**
     * @param custom 用户在设置里手动指定的游戏包名；渠道服/改包名客户端靠这个兜底。
     */
    fun isGame(ctx: Context, pkg: String, custom: String = ""): Boolean {
        if (pkg.isBlank()) return false
        if (custom.isNotBlank() && pkg == custom.trim()) return true
        if (pkg in SKY_PACKAGES) return true
        if (looksLikeSkyPackage(pkg)) return true
        return runCatching {
            val pm = ctx.packageManager
            val info = pm.getApplicationInfo(pkg, 0)
            info.category == ApplicationInfo.CATEGORY_GAME ||
                looksLikeSkyLabel(pm.getApplicationLabel(info).toString())
        }.getOrDefault(false)
    }

    /** 渠道包常见前缀；只做辅助，最终仍可用设置里的手动包名覆盖。 */
    private fun looksLikeSkyPackage(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p.contains("skygy") || p.contains("tgc.sky") || p.contains("netease.sky")
    }

    /** 渠道服/改包名后应用名通常还是「光遇」或 Sky，用来减少手动选择的次数。 */
    private fun looksLikeSkyLabel(label: String): Boolean {
        val l = label.trim().lowercase()
        if (l.isEmpty()) return false
        return l.contains("光遇") ||
            l == "sky" ||
            l.startsWith("sky ") ||
            l.contains("sky: children") ||
            l.contains("children of the light")
    }

    /**
     * 设置页的「选择游戏」列表：可启动应用按「像 Sky」优先，再按名称排序。
     * 不在这里过滤成只显示游戏，渠道服/改包名客户端可能没有 CATEGORY_GAME。
     */
    fun launchableApps(ctx: Context, custom: String = ""): List<LaunchableApp> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching {
            pm.queryIntentActivities(intent, 0)
                .asSequence()
                .mapNotNull { ri ->
                    val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == ctx.packageName) return@mapNotNull null
                    val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                    LaunchableApp(
                        packageName = pkg,
                        label = label,
                        likely = isGame(ctx, pkg, custom),
                    )
                }
                .distinctBy { it.packageName }
                .sortedWith(compareByDescending<LaunchableApp> { it.likely }.thenBy { it.label.lowercase() })
                .toList()
        }.getOrDefault(emptyList())
    }

    /**
     * 启动游戏时选包：用户手动指定 > 已知官方包 > 已安装且像 Sky 的应用。
     * 这样第一次遇到渠道服/改包名客户端也能尽量直接拉起来。
     */
    fun preferredGamePackage(ctx: Context, custom: String = ""): String? {
        val manual = custom.trim()
        if (manual.isNotBlank() && ctx.packageManager.getLaunchIntentForPackage(manual) != null) {
            return manual
        }
        SKY_PACKAGES.firstOrNull { ctx.packageManager.getLaunchIntentForPackage(it) != null }
            ?.let { return it }
        return launchableApps(ctx, manual)
            .firstOrNull { it.likely }
            ?.packageName
    }

    /** 设置页显示用；找不到时回退包名。 */
    fun appLabel(ctx: Context, pkg: String): String = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** 选择游戏列表统一显示「Sky」，不把第三方应用名里的中文游戏名露出来。 */
    fun displayLabel(label: String): String = label
        .replace("Sky光·遇", "Sky")
        .replace("Sky 光·遇", "Sky")
        .replace("光·遇", "Sky")
        .replace("光遇", "Sky")

    /**
     * 自动学习游戏包名时的候选：用户自己安装、有启动入口、不是桌面的普通应用。
     * 渠道服/改包名客户端通常没有 CATEGORY_GAME，所以这里不要求 isGame。
     */
    fun isCandidateGame(ctx: Context, pkg: String): Boolean {
        if (pkg.isBlank() || isIgnored(ctx, pkg) || isHome(ctx, pkg)) return false
        return runCatching {
            val pm = ctx.packageManager
            val info = pm.getApplicationInfo(pkg, 0)
            val system = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            !system && pm.getLaunchIntentForPackage(pkg) != null
        }.getOrDefault(false)
    }

    fun isIgnored(ctx: Context, pkg: String): Boolean {
        if (pkg.isBlank() || pkg == ctx.packageName || pkg in IGNORED_PACKAGES) return true
        return false
    }

    fun isHome(ctx: Context, pkg: String): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = ctx.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        resolved?.activityInfo?.packageName == pkg
    }.getOrDefault(false)
}
