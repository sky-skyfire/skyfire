package com.skyfire.piano

import android.app.Application
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.data.CloudEnv
import com.skyfire.piano.data.CloudLog
import com.skyfire.piano.data.CloudTls
import com.skyfire.piano.data.CloudTlsHook
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.i18n.I18n
import com.skyfire.piano.ui.kit.SkyHaptics
import com.skyfire.piano.ui.theme.ThemeEngine
import com.skyfire.piano.platform.OverlayPanel
import com.skyfire.piano.platform.OverlayPanelControl
import com.skyfire.piano.ui.overlay.OverlayService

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
        SkyHaptics.enabledProvider = { prefs.haptics }
        ThemeEngine.allowHidden = prefs.revealHiddenEngines
        // 音量键动作通过 platform 门面控面板，service 层不反向依赖 ui.overlay
        OverlayPanel.control = object : OverlayPanelControl {
            override fun show(ctx: android.content.Context) = OverlayService.show(ctx)
            override fun hidePanelOnly(ctx: android.content.Context) = OverlayService.hidePanelOnly(ctx)
        }
        // 云引擎（纯 JVM 模块）通过挂点接回 Android 的日志与按插件 TLS
        CloudLog.sink = { tag, msg -> Logx.log(tag, msg) }
        CloudEnv.deviceName = android.os.Build.MODEL ?: "android"
        CloudTlsHook.applier = { conn, url, plugin -> CloudTls.applyIfHttps(conn, url, plugin) }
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
