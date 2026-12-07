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
    private var learnPkg: String? = null
    private var learnHits = 0
    private var targetPkg: String? = null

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
        learnPkg = null
        learnHits = 0
        targetPkg = null
    }

    private fun tick(h: Handler) {
        val ctx = appCtx ?: return
        val action = Prefs.get(ctx).leaveGameAction
        val custom = Prefs.get(ctx).gamePackage
        if (targetPkg == null && custom.isNotBlank()) targetPkg = custom
        val st = Playback.state.value
        val shouldWatch = action != "off" && (st.playing || st.paused)
        // 无障碍服务在线时它自己会处理窗口切换
        if (PianoService.instance == null && (st.playing || st.paused)) {
            val pkg = foregroundPackage()
            if (pkg != null) {
                // 只在播放时学习包名；leaveGameAction=off 也要能学习，供下次自动拉起游戏。
                if (st.playing) learnGamePackage(ctx, pkg)
                if (shouldWatch) handle(ctx, pkg, action)
            }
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

    /**
     * 播放时前台是用户安装的应用，就把它记成游戏包名。
     * 渠道服/改包名客户端通常没有 CATEGORY_GAME，因此不能只靠 [GameDetect.isGame]；
     * 连续两帧都是同一个包名才落库，避免把启动器/瞬时弹窗学进去。
     */
    private fun learnGamePackage(ctx: Context, pkg: String) {
        if (Prefs.get(ctx).gamePackage.isNotBlank()) {
            learnPkg = null
            learnHits = 0
            return
        }
        if (!Playback.state.value.playing || !GameDetect.isCandidateGame(ctx, pkg)) {
            learnPkg = null
            learnHits = 0
            return
        }
        if (pkg == learnPkg) {
            learnHits++
        } else {
            learnPkg = pkg
            learnHits = 1
        }
        if (learnHits < 2) return
        Prefs.get(ctx).gamePackage = pkg
        targetPkg = pkg
        inGame = true
        Logx.log("演奏", "learned game package: $pkg")
        learnPkg = null
        learnHits = 0
    }

    private fun handle(ctx: Context, pkg: String, action: String) {
        val c = Playback.controller ?: return
        if (GameDetect.isIgnored(ctx, pkg) && (pkg != ctx.packageName || targetPkg == null)) {
            misses = 0
            return
        }
        if (GameDetect.isHome(ctx, pkg) && targetPkg == null) {
            // 播放页点开始后、游戏还没切到前台时，桌面不是「离开」；目标包名还没定格。
            misses = 0
            return
        }
        val target = targetPkg
        if (target == null) {
            // 只要第一次看到的用户应用/已知游戏就是本次演奏的目标；没有目标前绝不暂停。
            if (GameDetect.isCandidateGame(ctx, pkg) || GameDetect.isGame(ctx, pkg)) {
                targetPkg = pkg
                inGame = true
                misses = 0
                if (Prefs.get(ctx).gamePackage.isBlank()) {
                    Prefs.get(ctx).gamePackage = pkg
                    Logx.log("演奏", "learned game package: $pkg")
                }
            }
            return
        }
        if (pkg == target) {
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
        // 目标包名已在设置里指定但还没真正看到游戏（例如从播放页点开始、游戏
        // 正在启动），这段时间不按离开处理；第一次看到目标后 inGame 才为真。
        if (!inGame) return
        // 已经从目标游戏切到别的包，连续两帧确认后执行离开动作。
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
