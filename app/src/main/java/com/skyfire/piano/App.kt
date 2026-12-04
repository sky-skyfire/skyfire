package com.skyfire.piano

import android.app.Application
import com.skyfire.piano.core.Logx
import com.skyfire.piano.data.CloudTls
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.i18n.I18n
import com.skyfire.piano.ui.kit.SkyHaptics
import com.skyfire.piano.ui.theme.ThemeEngine

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Logx.init(this)
        // 提前把 prefs 读进单例，Activity 首帧就不必再等一次磁盘 IO
        val prefs = Prefs.get(this)
        // 界面语言：字典在首帧前就位，切语言不用等 IO
        I18n.init(this, prefs.lang)
        // 振动和「显示隐藏引擎」都要在首帧前就位
        SkyHaptics.init(this)
        ThemeEngine.allowHidden = prefs.revealHiddenEngines
        // 可选的自签 CA 只在云曲库请求里生效，默认 system 不改变系统 TLS
        CloudTls.init(this)
        // 用户开了后台保护：进程一起来就把常驻服务补上（START_STICKY 被系统重启时也走这里）
        if (prefs.keepAlive) {
            com.skyfire.piano.service.KeepAliveService.start(this)
        }
        val ver = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull().orEmpty()
        Logx.log("启动", "start v$ver (${packageName})")
    }
}
