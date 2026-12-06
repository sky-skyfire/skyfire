package com.skyfire.piano.core.volume

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.skyfire.piano.core.Logx

/**
 * Shizuku/root 下「设备不能安全 grab」时的音量钉住。
 *
 * 行为取自小邓-弹琴的 Shizuku 通道：shell 读 evdev 只能「看见」按键，吞不掉系统音量；
 * 所以按一下音量键后，把 STREAM_MUSIC 静默拨回按下前的值。18ms / 55ms 拨两次，
 * 是因为系统写音量是异步的，一次可能被后续写入覆盖。
 *
 * 650ms 守卫窗区分「热键副作用」和「用户自己调音量」：窗口内收到的
 * VOLUME_CHANGED_ACTION 视为我们按出来的，恢复 pin；窗口外更新 pin 基准。
 */
object VolumePin {

    private const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
    private const val EXTRA_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
    private const val HARDWARE_KEY_GUARD_MS = 650L
    private const val RESTORE_DELAY_1_MS = 18L
    private const val RESTORE_DELAY_2_MS = 55L

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var audio: AudioManager? = null
    private var receiver: BroadcastReceiver? = null
    @Volatile private var pinned: Int = -1
    @Volatile private var lastKeyAt: Long = 0L

    private val restoreRunnable = Runnable { restore() }

    @Synchronized
    fun start(ctx: Context) {
        if (receiver != null) return
        val app = ctx.applicationContext
        val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        appCtx = app
        audio = am
        pinned = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(-1)
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != ACTION_VOLUME_CHANGED) return
                val stream = intent.getIntExtra(EXTRA_STREAM_TYPE, -1)
                if (stream != -1 && stream != AudioManager.STREAM_MUSIC) return
                val am2 = audio ?: return
                val now = SystemClock.uptimeMillis()
                if (now - lastKeyAt <= HARDWARE_KEY_GUARD_MS) {
                    restore()
                } else {
                    pinned = runCatching { am2.getStreamVolume(AudioManager.STREAM_MUSIC) }
                        .getOrDefault(pinned)
                }
            }
        }
        val ok = runCatching {
            ContextCompat.registerReceiver(
                app,
                r,
                IntentFilter(ACTION_VOLUME_CHANGED),
                // 系统音量广播是 protected broadcast，用 EXPORTED 确保能收到；
                // 普通 App 发不了这个 action。
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
        if (ok.isFailure) {
            Logx.log("音量", "pin 注册音量广播失败：${ok.exceptionOrNull()?.message}")
            audio = null
            appCtx = null
            return
        }
        receiver = r
        Logx.log("音量", "pin start volume=$pinned")
    }

    /** shell 读到一次音量键「按下」时调用；只处理按下，不处理抬起。 */
    fun onVolumeKey() {
        lastKeyAt = SystemClock.uptimeMillis()
        main.removeCallbacks(restoreRunnable)
        main.postDelayed(restoreRunnable, RESTORE_DELAY_1_MS)
        main.postDelayed(restoreRunnable, RESTORE_DELAY_2_MS)
    }

    @Synchronized
    fun stop() {
        main.removeCallbacks(restoreRunnable)
        val c = appCtx
        receiver?.let { r ->
            runCatching { c?.unregisterReceiver(r) }
        }
        receiver = null
        appCtx = null
        audio = null
        pinned = -1
        lastKeyAt = 0L
    }

    private var appCtx: Context? = null

    private fun restore() {
        val am = audio ?: return
        val v = pinned
        if (v < 0) return
        runCatching {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
        }.onFailure {
            Logx.log("音量", "pin restore 失败：${it.message}")
        }
    }
}
