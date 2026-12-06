package com.skyfire.piano.shizuku

import android.content.Context
import android.content.pm.PackageManager
import com.skyfire.piano.core.A11yToggle
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess

data class ShellResult(val ok: Boolean, val output: String, val backend: String)

/**
 * 一条常驻的 shell 进程：stdin 写命令，stdout 读协议。
 * Shizuku 与 root 的进程对象没有公共父类，这里统一包一层。
 */
class ShellProcess(
    val backend: String,
    val out: java.io.OutputStream,
    val input: java.io.InputStream,
    private val kill: () -> Unit,
) {
    fun destroy() {
        runCatching { kill() }
    }
}

/**
 * 走 Shizuku（优先）或 root `su` 执行 shell，用来免进设置页直接开/关无障碍服务。
 *
 * Shizuku 的 `newProcess` 是 @RestrictTo 的，只能反射拿；拿不到再退回 su。
 * 注意：Shizuku 子进程的 uid 跟服务端走（shell/2000），`settings` 命令对它可用。
 */
object ShellAccess {

    const val REQ_CODE = 4321

    /** 同一进程里两次申请的最小间隔：Stellr 双 server 时结果会丢，避免连点刷屏。 */
    private const val REQUEST_COOLDOWN_MS = 30_000L

    private var lastRequestAt = 0L

    enum class ShizukuRequestResult {
        /** 已经授权，不需要再申请 */
        GRANTED,

        /** 已发出申请，等待弹窗/结果 */
        REQUESTED,

        /** 刚申请过，冷却中 */
        COOLDOWN,

        /** Shizuku binder 不可用，或 requestPermission 抛异常 */
        UNAVAILABLE,
    }

    fun isShizukuAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasShizukuPermission(): Boolean =
        isShizukuAlive() && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    @Synchronized
    fun requestShizukuPermission(): ShizukuRequestResult {
        if (hasShizukuPermission()) return ShizukuRequestResult.GRANTED
        if (!isShizukuAlive()) return ShizukuRequestResult.UNAVAILABLE
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastRequestAt < REQUEST_COOLDOWN_MS) {
            return ShizukuRequestResult.COOLDOWN
        }
        lastRequestAt = now
        return runCatching {
            Shizuku.requestPermission(REQ_CODE)
            ShizukuRequestResult.REQUESTED
        }.getOrDefault(ShizukuRequestResult.UNAVAILABLE)
    }

    /**
     * 申请后短暂轮询。Stellr 的授权结果可能发给另一个 stellar_server 进程，
     * 应用侧永远收不到回调；这里只等有限时间，超时就交给 root/无障碍兜底，
     * 不要无限重试。
     */
    fun awaitShizukuPermission(timeoutMs: Long = 2500L): Boolean {
        val deadline = android.os.SystemClock.elapsedRealtime() + timeoutMs
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            if (hasShizukuPermission()) return true
            runCatching { Thread.sleep(150) }
        }
        return hasShizukuPermission()
    }

    fun rootAvailable(): Boolean = runCatching {
        val p = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
        // 有 root 管理器在弹授权框时 su 会一直不返回，不能无限等
        if (!p.waitFor(1500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
            runCatching { p.destroy() }
            return@runCatching false
        }
        val out = p.inputStream.bufferedReader().use { it.readText() }
        p.exitValue() == 0 && out.contains("uid=0")
    }.getOrDefault(false)

    /** Shizuku 活着且本应用已授权 */
    fun shizukuReady(): Boolean = hasShizukuPermission()

    fun rootReady(): Boolean = rootAvailable()

    private val SHIZUKU_MANAGERS = listOf(
        "moe.shizuku.privileged.api" to "Shizuku",
        "roro.stellar.manager" to "Stellr",
        "com.rosan.dhizuku" to "Dhizuku",
        "com.rosan.sui" to "Sui",
    )

    private val ROOT_MANAGERS = listOf(
        "me.weishu.kernelsu" to "KernelSU",
        "com.bvlansu.shell" to "KernelSU（BVL 管理器）",
        "com.topjohnwu.magisk" to "Magisk",
        "me.bmax.apatch" to "APatch",
        "eu.chainfire.supersu" to "SuperSU",
    )

    private fun installed(ctx: Context, pkg: String): Boolean = runCatching {
        ctx.packageManager.getPackageInfo(pkg, 0) != null
    }.getOrDefault(false)

    private fun installedNames(ctx: Context, table: List<Pair<String, String>>): List<String> =
        table.filter { installed(ctx, it.first) }.map { it.second }

    /**
     * 当前连到的是哪套 Shizuku 实现。
     *
     * 优先看正在运行的 server 进程名（stellar_server / shizuku_server）；
     * 没有 shell 后端时，再看已安装的管理器包名。Stellr 的 attach 回复版本
     * 也伪装成 13，所以不能只靠 getVersion() 区分。
     */
    fun describeShizuku(ctx: Context, rootOk: Boolean = false): String {
        val alive = isShizukuAlive()
        val managers = installedNames(ctx, SHIZUKU_MANAGERS)
        if (!alive) return "未连接"
        val active = if (rootOk || hasShizukuPermission()) activeShizukuProcess() else null
        val version = runCatching { Shizuku.getVersion() }.getOrDefault(-1)
        val patch = runCatching { Shizuku.getServerPatchVersion() }.getOrDefault(-1)
        val uid = runCatching { Shizuku.getUid() }.getOrDefault(-1)
        val se = runCatching { Shizuku.getSELinuxContext() }.getOrNull()
        val name = when {
            !active.isNullOrBlank() -> active
            version >= 100 -> "Stellr"
            managers.contains("Shizuku") -> "Shizuku"
            managers.size == 1 -> managers[0]
            managers.isNotEmpty() -> managers.joinToString(" / ")
            else -> "未知实现"
        }
        return buildString {
            append(name)
            if (version > 0) append(" · v").append(version)
            if (patch >= 0) append(" · patch ").append(patch)
            if (uid >= 0) append(" · uid ").append(uid)
            if (!se.isNullOrBlank()) append(" · ").append(se)
        }
    }

    /** 用 shell/root 看活跃的 server 进程名；两个都看不到就返回 null。 */
    private fun activeShizukuProcess(): String? = runCatching {
        val out = exec(
            "if pidof stellar_server >/dev/null 2>&1; then echo Stellr; fi; " +
                "if pidof shizuku_server >/dev/null 2>&1; then echo Shizuku; fi",
            timeoutMs = 3000L,
        ).output
        out.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .joinToString(" / ").ifBlank { null }
    }.getOrNull()

    /**
     * 当前 root 是哪套实现：优先看 /data/adb 标记目录，其次看管理器包名，
     * 最后回退到 su 路径。调用方应在 IO 线程执行（会 spawn su）。
     */
    fun describeRoot(ctx: Context, ready: Boolean = rootAvailable()): String {
        val managers = installedNames(ctx, ROOT_MANAGERS)
        if (!ready) {
            return if (managers.isEmpty()) "未检测到"
            else managers.joinToString(" / ")
        }
        val raw = runCatching {
            execRoot(
                "[ -d /data/adb/ksu ] && echo KernelSU; " +
                    "[ -d /data/adb/magisk ] && echo Magisk; " +
                    "[ -d /data/adb/ap ] && echo APatch; " +
                    "command -v su 2>/dev/null || which su 2>/dev/null",
                timeoutMs = 4000L,
            )
        }.getOrDefault("")
        val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val dirs = lines.filter { it == "KernelSU" || it == "Magisk" || it == "APatch" }
        val suPath = lines.firstOrNull { it.startsWith("/") }
        val name = when {
            dirs.isNotEmpty() -> dirs.joinToString(" / ")
            managers.isNotEmpty() -> managers.joinToString(" / ")
            else -> "su（未知实现）"
        }
        return buildString {
            append(name)
            if (suPath != null) append(" · ").append(suPath)
        }
    }

    fun backend(): String = when {
        hasShizukuPermission() -> "Shizuku"
        rootAvailable() -> "root"
        else -> "none"
    }

    /** 依次尝试 Shizuku → su。 */
    fun exec(command: String, preferRoot: Boolean = false, timeoutMs: Long = 8000L): ShellResult {
        if (preferRoot) {
            val r0 = runCatching { execRoot(command, timeoutMs) }
            if (r0.isSuccess) return ShellResult(true, r0.getOrThrow(), "root")
        }
        if (hasShizukuPermission()) {
            val r = runCatching { execShizuku(command) }
            if (r.isSuccess) return ShellResult(true, r.getOrThrow(), "Shizuku")
        }
        val r = runCatching { execRoot(command, timeoutMs) }
        return if (r.isSuccess) {
            ShellResult(true, r.getOrThrow(), "root")
        } else {
            ShellResult(false, r.exceptionOrNull()?.message ?: "没有可用的 shell 后端", "none")
        }
    }

    fun readEnabledServices(): String {
        val raw = exec("settings get secure enabled_accessibility_services").output.trim()
        return if (raw == "null") "" else raw
    }

    fun setEnabled(component: String, enable: Boolean): ShellResult {
        val raw = readEnabledServices()
        val cmds = A11yToggle.commands(raw, component, enable)
        return exec(cmds.joinToString(" && "))
    }

    /**
     * 起一条常驻 shell（脚本从 stdin 收命令）。
     * 优先 Shizuku（uid 2000 = shell），没有就 su。
     */
    fun startShell(command: String, preferRoot: Boolean = false): ShellProcess? {
        if (!preferRoot && hasShizukuPermission()) {
            val r = runCatching {
                val method = Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java,
                )
                method.isAccessible = true
                val p = method.invoke(null, arrayOf("sh", "-c", command), null, null) as ShizukuRemoteProcess
                ShellProcess("Shizuku", p.outputStream, p.inputStream) { runCatching { p.destroy() } }
            }
            if (r.isSuccess) return r.getOrNull()
        }
        val r = runCatching {
            val p = ProcessBuilder("su", "-c", command).start()
            ShellProcess("root", p.outputStream, p.inputStream) { runCatching { p.destroy() } }
        }
        if (r.isSuccess) return r.getOrNull()
        // preferRoot 但 su 起不来时，退回 Shizuku（有就用）
        if (preferRoot && hasShizukuPermission()) {
            return runCatching {
                val method = Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java,
                )
                method.isAccessible = true
                val p = method.invoke(null, arrayOf("sh", "-c", command), null, null) as ShizukuRemoteProcess
                ShellProcess("Shizuku", p.outputStream, p.inputStream) { runCatching { p.destroy() } }
            }.getOrNull()
        }
        return null
    }

    private fun execShizuku(command: String): String {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java,
        )
        method.isAccessible = true
        val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as ShizukuRemoteProcess
        val out = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        process.destroy()
        return out.trim()
    }

    /**
     * 必须带超时：su 被授权框拦住、或者命令本身卡住时，readText() 会永远等下去，
     * 自动标定就会「什么都不显示」。超时就把进程杀掉并抛出去，让上层给用户提示。
     */
    private fun execRoot(command: String, timeoutMs: Long = 8000L): String {
        val p = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        val sb = StringBuilder()
        val pump = Thread {
            runCatching {
                p.inputStream.bufferedReader().forEachLine { sb.appendLine(it) }
            }
        }
        pump.isDaemon = true
        pump.start()
        val done = p.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        if (!done) {
            runCatching { p.destroyForcibly() }
            throw IllegalStateException("su 超时 ${timeoutMs}ms（授权框没点？）")
        }
        runCatching { pump.join(800) }
        return sb.toString().trim()
    }
}
