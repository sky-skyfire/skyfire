package com.skyfire.piano.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import android.util.Log
import com.skyfire.piano.platform.LauncherIcons

/**
 * App 更新后把桌面图标恢复成用户选的那一个。
 *
 * 组件启用状态在包被替换时可能回落到 manifest 默认值（DefaultStatic），
 * 如果不补一刀，用户升级完看到的会是默认图标，直到自己再进设置页。
 */
class AppIconUpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (context.getSystemService(UserManager::class.java)?.isUserUnlocked != true) return
        runCatching {
            val prefs = Prefs.get(context)
            LauncherIcons.applyIfNeeded(
                context = context.applicationContext,
                icon = LauncherIcons.find(prefs.appIcon),
                dynamicColor = prefs.appIconDynamic,
            )
        }.onFailure { Log.w("AppIconUpdateReceiver", "cannot restore the launcher icon", it) }
    }
}
