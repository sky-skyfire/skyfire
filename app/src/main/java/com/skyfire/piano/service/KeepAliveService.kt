package com.skyfire.piano.service

import android.app.Notification
import com.skyfire.piano.i18n.I18n
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.skyfire.piano.MainActivity
import com.skyfire.piano.R
import com.skyfire.piano.core.Logx
import com.skyfire.piano.core.volume.VolumeKeyDaemon
import com.skyfire.piano.data.Prefs

/**
 * 后台保护：一个常驻前台服务 + 通知，让系统不要把进程回收掉。
 *
 * Android 不允许没有通知的前台服务，所以「常驻通知」就是保护的代价；
 * 用户可以在设置里整体关掉。真正的保活还要配合电池优化白名单。
 */
class KeepAliveService : Service() {

    override fun onCreate() {
        super.onCreate()
        // 进程被系统重启后，root/Shizuku 的音量键守护进程也要跟着回来
        runCatching { VolumeKeyDaemon.reconfigure(this) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.get(this).keepAlive = false
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return START_NOT_STICKY
        }
        ensureForeground()
        running = true
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, I18n.tr(getString(R.string.notif_channel_keepalive)), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, KeepAliveService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(I18n.tr(getString(R.string.notif_keepalive_title)))
            .setContentText(I18n.tr(getString(R.string.notif_keepalive_text)))
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, I18n.tr(getString(R.string.notif_keepalive_stop)), stop)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    companion object {
        private const val CHANNEL = "skyfire_keepalive"
        private const val NOTIF_ID = 1002
        const val ACTION_STOP = "com.skyfire.piano.KEEPALIVE_STOP"

        @Volatile
        var running: Boolean = false
            private set

        fun start(ctx: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    ctx,
                    Intent(ctx, KeepAliveService::class.java),
                )
            }.onFailure { Logx.log("保活", "start failed: ${it.message}") }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, KeepAliveService::class.java)) }
            running = false
        }

        /** 电池优化白名单；没有权限时退回列表页 */
        fun requestIgnoreBattery(ctx: Context) {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
                Toast.makeText(ctx, I18n.tr("已在电池优化白名单里"), Toast.LENGTH_SHORT).show()
                return
            }
            val direct = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                "package:${ctx.packageName}".toUri(),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { ctx.startActivity(direct) }.isSuccess
            if (!ok) {
                runCatching {
                    ctx.startActivity(
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }
    }
}
