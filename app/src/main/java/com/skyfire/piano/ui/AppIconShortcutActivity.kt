package com.skyfire.piano.ui

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.skyfire.piano.MainActivity

/**
 * 自定义图标快捷方式的入口。
 *
 * 快捷方式不能直接指向某个 activity-alias（用户随时会切图标，旧别名会被关掉），
 * 所以统一落到这个常驻 activity：先查当前启用的 MAIN/LAUNCHER 组件再转过去。
 */
class AppIconShortcutActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launcherIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val component = packageManager
            .queryIntentActivities(launcherIntent, 0)
            .firstOrNull()
            ?.activityInfo
            ?.let { ComponentName(packageName, it.name) }
        try {
            if (component != null) {
                startActivity(Intent(launcherIntent).setComponent(component))
            } else {
                startActivity(Intent(this, MainActivity::class.java))
            }
        } catch (_: Throwable) {
            runCatching { startActivity(Intent(this, MainActivity::class.java)) }
        } finally {
            finish()
        }
    }
}
