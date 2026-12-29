package com.skyfire.piano.platform

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 落盘日志。部分 ROM 的 logcat 内容是加密的，自诊断一律写文件：
 * `run-as com.skyfire.piano cat files/qinxia.log` 就能读。
 */
object Logx {

    /** logcat 里 `adb logcat | grep 琴匣` 一把抓 */
    private const val TAG = "琴匣"
    private const val MAX_BYTES = 256 * 1024L

    @Volatile
    private var file: File? = null

    /** 日志节流：上一条内容与时间（见 [log]） */
    @Volatile
    private var lastKey: String? = null
    @Volatile
    private var lastAt = 0L

    fun init(ctx: Context) {
        if (file != null) return
        synchronized(this) {
            if (file != null) return
            file = File(ctx.filesDir, "qinxia.log").also {
                runCatching {
                    if (it.length() > MAX_BYTES) it.writeText("")
                }
            }
        }
    }

    fun log(tag: String, msg: String) {
        // 同一个 tag+msg 500ms 内只写一次：注入通道断开时 dispatch 每 28ms 重试并打日志，
        // 不节流的话一秒能写 30 多行、一小时 7MB+，还会把主线程拖慢。
        val now = android.os.SystemClock.uptimeMillis()
        val key = tag + "\u0000" + msg
        if (key == lastKey && now - lastAt < 500L) return
        lastKey = key
        lastAt = now
        Log.i(TAG, "[$tag] $msg")
        val f = file ?: return
        runCatching {
            val ts = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            f.appendText("$ts [$tag] $msg\n")
        }
    }

    fun readAll(): String = runCatching { file?.readText().orEmpty() }.getOrDefault("")

    fun clear() {
        runCatching { file?.writeText("") }
    }
}
