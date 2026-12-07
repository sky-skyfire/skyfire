package com.skyfire.piano.core.play

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import com.skyfire.piano.core.Logx
import com.skyfire.piano.core.Playback
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.service.PianoService
import com.skyfire.piano.shizuku.ShellAccess

/**
 * shell/root 后端没有无障碍窗口事件时的「离开游戏」兜底。
 *
 * 只在 shell 引擎就绪后启动；无障碍服务已连接时完全让给 [PianoService]，
 * 避免两套逻辑同时暂停/继续。
 *
 * 用 `dumpsys activity activities` 取当前 resumed Activity（不需要 UsageStats
 * 特殊权限），每 1.2 秒一次，只在播放/暂停中轮询。
 */
object LeaveGameWatcher {

    private const val INTERVAL_MS = 1200L
    private const val MISSES_TO_LEAVE = 2
    private const val CMD =
        "dumpsys activity activities 2>/dev/null | grep -m1 -E 'mResumedActivity|topResumedActivity'"

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var appCtx: Context? = null

    private var inGame = false
    private var pausedByLeave = false
    private var misses = 0

    @Synchronized
    fun start(ctx: Context) {
        if (thread != null) return
        appCtx = ctx.applicationContext
        val t = HandlerThread("skyfire-leave-game").also { it.start() }
        thread = t
        handler = Handler(t.looper).also { h ->
            h.postDelayed({ tick(h) }, 800L)
        }
        Logx.log("演奏", "leave-game watcher started (shell backend)")
    }

    @Synchronized
    fun stop() {
        handler?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        handler = null
        thread = null
        appCtx = null
        inGame = false
        pausedByLeave = false
        misses = 0
    }

    private fun tick(h: Handler) {
        val ctx = appCtx ?: return
        val action = Prefs.get(ctx).leaveGameAction
        val st = Playback.state.value
        val shouldWatch = action != "off" && (st.playing || st.paused)
        // 无障碍服务在线时它自己会处理窗口切换
        if (shouldWatch && PianoService.instance == null) {
            val pkg = foregroundPackage()
            if (pkg != null) handle(ctx, pkg, action)
        } else {
            misses = 0
        }
        if (thread != null) h.postDelayed({ tick(h) }, INTERVAL_MS)
    }

    private fun foregroundPackage(): String? {
        val r = ShellAccess.exec(CMD, timeoutMs = 2000L)
        if (!r.ok) return null
        return parseForegroundPackage(r.output)
    }

    private fun handle(ctx: Context, pkg: String, action: String) {
        val c = Playback.controller ?: return
        if (GameDetect.isIgnored(ctx, pkg)) {
            misses = 0
            return
        }
        if (GameDetect.isGame(ctx, pkg)) {
            misses = 0
            inGame = true
            if (pausedByLeave && action == "pause") {
                pausedByLeave = false
                c.resume()
                Playback.update { it.copy(message = "回到游戏，继续") }
                Logx.log("演奏", "leave-game watcher: back to game -> resume")
            }
            return
        }
        // 分类未知的游戏：第一次看到的非忽略应用先当成游戏，避免刚启动就误暂停；
        // 但桌面/启动器说明用户已经离开，直接进入离开计数。
        if (!inGame) {
            inGame = true
            if (!GameDetect.isHome(ctx, pkg)) {
                misses = 0
                return
            }
        }
        misses++
        if (misses < MISSES_TO_LEAVE) return
        misses = 0
        when (action) {
            "stop" -> {
                inGame = false
                pausedByLeave = false
                c.stop()
                Playback.update { it.copy(message = "离开游戏，已停止") }
                Logx.log("演奏", "leave-game watcher: stop ($pkg)")
            }
            else -> {
                if (!pausedByLeave) {
                    pausedByLeave = true
                    c.pause()
                    Playback.update { it.copy(message = "离开游戏，已暂停（切回游戏自动继续）") }
                    Logx.log("演奏", "leave-game watcher: pause ($pkg)")
                }
            }
        }
    }
}

/** `mResumedActivity: ActivityRecord{... com.netease.sky/.MainActivity ...}` */
internal fun parseForegroundPackage(raw: String): String? {
    if (raw.isBlank()) return null
    val m = Regex("""([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)/""").find(raw)
    return m?.groupValues?.getOrNull(1)
}
