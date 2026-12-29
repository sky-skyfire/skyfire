package com.skyfire.piano.platform

import android.content.Context
import android.content.Intent

/** 从服务/通知里拉起主界面：用类名字符串，避免 back-end 依赖 app 根包。 */
object AppLaunch {
    const val MAIN_ACTIVITY = "com.skyfire.piano.MainActivity"

    fun mainIntent(ctx: Context): Intent = Intent().setClassName(ctx.packageName, MAIN_ACTIVITY)
}
