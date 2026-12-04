package com.skyfire.piano.shizuku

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

    fun isShizukuAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasShizukuPermission(): Boolean =
        isShizukuAlive() && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    fun requestShizukuPermission() {
        runCatching { Shizuku.requestPermission(REQ_CODE) }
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
