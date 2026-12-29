package com.skyfire.piano.shizuku

import com.skyfire.piano.platform.Logx
import com.skyfire.piano.shizuku.ShellAccess
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream

/**
 * 截图：给「自动识别琴键」用。
 *
 * 走 **原始帧**（screencap 不带 -p），不用 PNG：
 *  - 游戏是广色域/HDR 时 PNG 编码要 3 秒左右，原始帧只要 0.45 秒；
 *  - 原始帧还能边读边下采样，直接产出识别算法要的 IntArray，
 *    省掉一次 14MB 的整屏 Bitmap 和 PNG 解码。
 *
 * 原始帧格式：4 个 uint32 头（w、h、format、colorspace）+ RGBA_8888 像素。
 *
 * 截图命令优先借常驻注入守护进程（它本来就是 root）；没有守护进程再走
 * su/Shizuku，而且都必须带超时 —— 新起 su 可能弹授权框，然后永远不返回。
 */
object ScreenShot {

    private const val DIR = "/sdcard/Download"
    private const val NAME = ".skyfire_shot.raw"

    data class Shot(
        /** 下采样后的像素（ARGB），长度 w*h */
        val px: IntArray,
        /** 下采样后的宽高 */
        val w: Int,
        val h: Int,
        /** 原始整屏宽高，用来把识别出来的点换算回显示坐标 */
        val realW: Int,
        val realH: Int,
    )

    /**
     * 落盘位置选 /sdcard 而不是应用私有目录：shell 用户写不进 data/data，
     * 而 /sdcard/Download 两边都能写，应用这边靠「全部文件访问」读回来。
     */
    @Volatile
    var lastError: String? = null
        private set

    /**
     * @param preferRoot true = 先 root，失败再试 Shizuku
     * @param sample 下采样倍数：2 = 宽高各取一半（识别算法本来也按 2 像素采样）
     */
    fun capture(preferRoot: Boolean = true, sample: Int = 2): Shot? {
        lastError = null
        val path = "$DIR/$NAME"
        val st = sample.coerceAtLeast(1)

        // 1) 先借常驻注入守护进程：它本来就是 root，省掉一次 su 往返
        val viaDaemon = runCatching {
            com.skyfire.piano.shizuku.ShellTapSink.last?.captureTo(path, 8000L) == true
        }.getOrDefault(false)
        var how = "daemon"
        if (!viaDaemon) {
            // 2) 再试 su / Shizuku，必须带超时
            val cmd = "screencap '$path' && chmod 644 '$path' && echo OK"
            val r = ShellAccess.exec(cmd, preferRoot = preferRoot, timeoutMs = 8000L)
            if (!r.ok) {
                lastError = "截图失败：" + (r.output.take(120).ifBlank { r.backend })
                Logx.log("面板", "screencap failed backend=${r.backend} out=${r.output.take(80)}")
                runCatching { File(path).delete() }
                return null
            }
            how = r.backend
        }

        val f = File(path)
        val size = if (f.exists()) f.length() else 0L
        if (size < 64L) {
            lastError = "截图文件没内容（$size B，$how）"
            Logx.log("面板", "screencap empty $size B via $how")
            runCatching { f.delete() }
            return null
        }

        val shot = runCatching { readRaw(f, st) }.getOrNull()
        runCatching { f.delete() }
        if (shot == null) {
            lastError = "截图解码失败（$size B，$how）"
            Logx.log("面板", "screencap parse failed ${size}B via $how")
        } else {
            Logx.log(
                "面板",
                "screencap ok ${shot.realW}x${shot.realH} -> ${shot.w}x${shot.h} (${size}B via $how)",
            )
        }
        return shot
    }

    /** 读原始帧：跳掉不需要的行列，直接产出 ARGB 数组（14MB 的整屏只留 1/4 像素） */
    private fun readRaw(f: File, st: Int): Shot? {
        DataInputStream(BufferedInputStream(FileInputStream(f), 1 shl 16)).use { input ->
            // 头部是小端序；DataInputStream 默认大端，必须反转
            val w = Integer.reverseBytes(input.readInt())
            val h = Integer.reverseBytes(input.readInt())
            val fmt = Integer.reverseBytes(input.readInt()) // 1 = RGBA_8888，2 = RGBX_8888
            input.readInt() // colorspace，用不上
            if (w <= 0 || h <= 0 || w > 20000 || h > 20000) return null
            if (fmt != 1 && fmt != 2) return null
            val ow = (w + st - 1) / st
            val oh = (h + st - 1) / st
            val out = IntArray(ow * oh)
            val rowBytes = w * 4
            val row = ByteArray(rowBytes)
            for (y in 0 until h) {
                var off = 0
                while (off < rowBytes) {
                    val n = input.read(row, off, rowBytes - off)
                    if (n <= 0) return null
                    off += n
                }
                if (y % st != 0) continue
                val base = (y / st) * ow
                var x = 0
                var i = 0
                while (x < ow) {
                    val r = row[i].toInt() and 0xFF
                    val g = row[i + 1].toInt() and 0xFF
                    val b = row[i + 2].toInt() and 0xFF
                    out[base + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    x++
                    i += st * 4
                }
            }
            return Shot(out, ow, oh, w, h)
        }
    }
}
