package com.skyfire.piano.core.play

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/**
 * 判断前台包是不是 Sky、是不是应该忽略。
 *
 * 不绑定具体管理器/渠道包名：Sky 已知包名之外，再看系统给的应用分类
 * （CATEGORY_GAME）；启动器、输入法、系统 UI、设置、权限弹窗都忽略。
 */
object GameDetect {

    val SKY_PACKAGES = setOf(
        "com.netease.sky",              // 国服
        "com.tgc.sky.android",          // 国际服
        "com.tgc.sky.android.huawei",   // 华为服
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

    fun isGame(ctx: Context, pkg: String): Boolean {
        if (pkg.isBlank()) return false
        if (pkg in SKY_PACKAGES) return true
        return runCatching {
            val info = ctx.packageManager.getApplicationInfo(pkg, 0)
            info.category == ApplicationInfo.CATEGORY_GAME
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
