package com.skyfire.piano.ui.kit

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.skyfire.piano.data.Prefs

/**
 * 全局按键振动：走系统 Vibrator 的短促轻振，不再依赖具体控件是否带 haptic 语义。
 *
 * 为什么不用 Compose 的 LocalHapticFeedback：这个应用大量按钮是自绘的
 * （SettingRow、PrimaryPill、ChipTab、注入测试格子…），逐个接 HapticFeedback
 * 会漏；统一在 [tapHaptic] 里振一次最省心。
 *
 * 振幅 70 / 12ms：比键盘敲击略轻，连续点设置不会麻手；没有振幅控制的机型
 * 会退化成默认强度的短振。
 */
object SkyHaptics {

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var vibrator: Vibrator? = null

    fun init(ctx: Context) {
        appContext = ctx.applicationContext
    }

    fun tick() {
        val ctx = appContext ?: return
        if (!Prefs.get(ctx).haptics) return
        val v = vibrator ?: run {
            val svc = if (Build.VERSION.SDK_INT >= 31) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            svc?.also { vibrator = it }
        } ?: return
        if (!v.hasVibrator()) return
        runCatching {
            v.vibrate(VibrationEffect.createOneShot(12L, 70))
        }
    }
}

/** 带一次轻振的 clickable；参数与基础 clickable 对齐，够大多数调用点直接替换。 */
fun Modifier.tapHaptic(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier = this.clickable(
    enabled = enabled,
    onClickLabel = onClickLabel,
    role = role,
) {
    SkyHaptics.tick()
    onClick()
}
