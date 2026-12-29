package com.skyfire.piano.service

import android.content.Context
import com.skyfire.piano.i18n.I18n
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.skyfire.piano.platform.A11y
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.shizuku.ShellAccess
import com.skyfire.piano.shizuku.ShellProcess
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * 解析守护进程的 `V up|down 1|0` 行：返回 (是否音量加键, 是否按下)。
 * 放在对象外，避免 JVM 单测初始化 VolumeKeyDaemon 时碰到 Android Handler/Looper。
 */
internal fun parseVolumeKeyLine(line: String): Pair<Boolean, Boolean>? {
    if (!line.startsWith("V ")) return null
    val parts = line.split(' ')
    val upKey = parts.getOrNull(1) == "up"
    val value = parts.getOrNull(2)?.toIntOrNull() ?: return null
    return upKey to (value == 1)
}

/**
 * root / Shizuku 下的音量键后端：起一个 `InjectDaemon --mode=keys`。
 *
 * 安全策略：
 *  - 只抓「按键集合里除了音量键没有别的键」的设备；和电源/鼠标共用的设备拒绝 grab，
 *    退回只读监听（系统音量照常变化），并告诉用户；
 *  - 起不来 / 没有权限就回退无障碍；无障碍也没开就只提示，不反复重试。
 */
object VolumeKeyDaemon {

    @Volatile
    var status: String = "未启动"
        private set

    /** 守护进程已经就绪，音量键归它处理（无障碍 onKeyEvent 要让路） */
    @Volatile
    var active: Boolean = false
        private set

    /** 当前是否真的把系统音量变化拦掉了 */
    @Volatile
    var grabbed: Boolean = false
        private set

    @Volatile
    var lastNote: String? = null
        private set

    /** 给界面用的 Toast 回调；由 Activity 在主线程设置 */
    @Volatile
    var onUserNote: ((String) -> Unit)? = null

    private var proc: ShellProcess? = null
    private var reader: Thread? = null
    private var signature: String = ""
    @Volatile
    private var pinRequested: Boolean = false
    @Volatile
    private var startingSig: String? = null
    private val main = Handler(Looper.getMainLooper())

    @Synchronized
    fun reconfigure(ctx: Context) {
        val app = ctx.applicationContext
        val p = Prefs.get(app)
        val source = p.volumeKeySource
        val block = p.volumeBlock

        if (!p.volumeKeysEnabled) {
            stop()
            status = "已关闭"
            return
        }
        if (source == "a11y" || (source == "auto" && A11y.isEnabled(app))) {
            stop()
            status = "无障碍"
            return
        }
        val sig = "$source/$block"
        if (active && signature == sig) return
        if (startingSig == sig) return
        startingSig = sig
        appCtx = app
        Thread {
            try {
                startBlocking(app, source, block, sig)
            } finally {
                startingSig = null
            }
        }.start()
    }

    private fun startBlocking(ctx: Context, source: String, block: Boolean, sig: String) {
        stop()
        appCtx = ctx

        val candidates: List<Boolean> = when (source) {
            "root" -> {
                if (!ShellAccess.rootReady()) return fail("root 未授权")
                listOf(true)
            }
            "shizuku" -> {
                if (!ShellAccess.shizukuReady()) return fail("Shizuku 未授权")
                listOf(false)
            }
            else -> {
                val list = ArrayList<Boolean>(2)
                if (ShellAccess.shizukuReady()) list.add(false)
                if (ShellAccess.rootReady()) list.add(true)
                if (list.isEmpty()) return fail("没有可用的 root / Shizuku")
                list
            }
        }

        var last = "启动失败"
        for (wantRoot in candidates) {
            val why = attempt(ctx, wantRoot, block, sig)
            if (why == null) return
            last = why
            Logx.log("音量", "${if (wantRoot) "root" else "Shizuku"} 失败：$why")
        }
        fail(last)
    }

    /** 成功返回 null；失败返回原因，由调用方决定试下一个后端还是回退无障碍 */
    private fun attempt(ctx: Context, wantRoot: Boolean, block: Boolean, sig: String): String? {
        val wantName = if (wantRoot) "root" else "Shizuku"
        pinRequested = block
        val apk = runCatching {
            ctx.packageManager.getApplicationInfo(ctx.packageName, 0).sourceDir
        }.getOrNull() ?: return "拿不到 APK 路径"
        val libs = runCatching {
            ctx.packageManager.getApplicationInfo(ctx.packageName, 0).nativeLibraryDir
        }.getOrNull().orEmpty()

        // stderr 用每次启动独立的文件：/data/local/tmp 里旧的 skyfire_keys.log 可能是
        // root 模式留下的 600 文件，Shizuku（shell uid）无法追加，shell 会直接退出，
        // 表现为 READY 之前就 EOF。独立文件让 Shizuku 自己创建，避开权限残留。
        val logPath = "/data/local/tmp/skyfire_keys_${android.os.Process.myPid()}_${System.currentTimeMillis()}.log"
        Logx.log("音量", "stderr -> $logPath")
        val cmd =
            "CLASSPATH='$apk' exec app_process /system/bin --nice-name=skyfire-keys " +
                "com.skyfire.piano.inject.InjectDaemon --mode=keys " +
                "--grab=${if (block) 1 else 0} --libs='$libs' " +
                "2>>'$logPath'"
        val p = ShellAccess.startShell(cmd, preferRoot = wantRoot)
            ?: return "$wantName 起不来"
        proc = p
        // startShell 可能从 Shizuku 兜底到 su，实际后端以进程上报的为准
        val backendName = p.backend

        val ready = LinkedBlockingQueue<String>()
        val r = BufferedReader(InputStreamReader(p.input, Charsets.UTF_8))
        val t = Thread({
            var first = true
            try {
                r.forEachLine { line ->
                    if (first) {
                        first = false
                        ready.put(line)
                    }
                    handle(line, ctx)
                }
            } catch (th: Throwable) {
                Logx.log("音量", "keys reader: ${th.message}")
            } finally {
                if (first) runCatching { ready.put("EOF") }
                markDead()
            }
        }, "skyfire-keys-reader").apply { isDaemon = true }
        reader = t
        t.start()

        val first = runCatching { ready.poll(4, TimeUnit.SECONDS) }.getOrNull()
        if (first == null) {
            stop()
            return "$backendName 启动超时"
        }
        if (!first.startsWith("READY") || !first.contains("ok=1")) {
            stop()
            return first.substringAfter("keys", first).trim().ifBlank { first }
        }

        signature = sig
        if (block && !grabbed) VolumePin.start(ctx) else VolumePin.stop()
        status = when {
            grabbed -> "$backendName · 已拦截"
            block -> "$backendName · 音量钉住"
            else -> "$backendName · 放行音量"
        }
        when {
            !block -> note("音量键：$backendName 放行音量（系统音量照常变化）")
            !grabbed -> note("音量键：该设备的音量键与其它按键共用，未能拦截；已改为按下后静默拨回音量")
            else -> note("音量键：$backendName 已拦截音量变化")
        }
        Logx.log("音量", "daemon ready: $status")
        return null
    }

    private fun handle(line: String, ctx: Context) {
        when {
            line.startsWith("READY") -> {
                active = line.contains("ok=1")
                grabbed = line.contains("grab=1")
                // 展示文案由 attempt 统一写，避免和 READY 的先后顺序打架
            }
            line.startsWith("V ") -> {
                // 协议是 V up|down 1|0：1=按下，0=抬起；只处理按下，否则一次按键会执行两遍。
                val (upKey, pressed) = parseVolumeKeyLine(line) ?: return
                if (!pressed) return
                if (pinRequested && !grabbed) VolumePin.onVolumeKey()
                main.post { VolumeActions.dispatch(ctx, upKey) }
            }
            line.startsWith("E ") -> {
                val why = line.removePrefix("E keys").trim().ifBlank { line }
                stop()
                fail(why)
            }
        }
    }

    private fun fail(reason: String) {
        val ctx = appCtx
        val a11y = ctx != null && A11y.isEnabled(ctx)
        status = if (a11y) "回退无障碍：$reason" else "不可用：$reason"
        active = false
        grabbed = false
        note(if (a11y) "音量键改用无障碍：$reason" else "音量键不可用：$reason")
        Logx.log("音量", "daemon failed: $reason")
    }

    private var appCtx: Context? = null

    private fun note(msg: String) {
        lastNote = msg
        main.post { onUserNote?.invoke(msg) }
    }

    private fun markDead() {
        active = false
        grabbed = false
        VolumePin.stop()
    }

    @Synchronized
    fun stop() {
        VolumePin.stop()
        pinRequested = false
        val p = proc
        proc = null
        reader = null
        signature = ""
        active = false
        grabbed = false
        if (p != null) {
            runCatching {
                p.out.write("Q\n".toByteArray())
                p.out.flush()
            }
            runCatching { p.destroy() }
        }
    }

    /** 供 Toast 用；重复的提示不刷屏 */
    fun toast(ctx: Context, msg: String) {
        runCatching { Toast.makeText(ctx, I18n.tr(msg), Toast.LENGTH_SHORT).show() }
    }
}
