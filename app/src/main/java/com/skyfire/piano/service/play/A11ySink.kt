package com.skyfire.piano.service.play

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PointF
import android.os.Handler
import com.skyfire.piano.platform.Logx
import com.skyfire.piano.platform.TapSink
import com.skyfire.piano.core.sheet.GestureWindow

/** 无障碍手势后端：把一窗 strokes 塞进同一个 GestureDescription */
class A11ySink(private val service: AccessibilityService) : TapSink {

    override val label: String = "无障碍"

    private val handler = Handler(service.mainLooper)

    override fun dispatch(
        window: GestureWindow,
        point: (Int) -> PointF?,
        pressFloorMs: Int,
        onDone: (accepted: Boolean) -> Unit,
    ): Boolean {
        val builder = GestureDescription.Builder()
        for (st in window.strokes) {
            val p = point(st.key) ?: continue
            val path = Path()
            path.reset()
            path.moveTo(p.x, p.y)
            // 单点 Path 在部分 ROM 上不产生 DOWN/UP，补一条极小的位移更稳
            path.lineTo(p.x + 0.6f, p.y)
            runCatching {
                builder.addStroke(
                    GestureDescription.StrokeDescription(path, st.offsetMs.toLong(), st.pressMs.toLong())
                )
            }.onFailure { Logx.log("演奏", "addStroke 失败 key=${st.key} ${it.message}") }
        }
        val gesture = runCatching { builder.build() }.getOrNull() ?: return false

        return runCatching {
            service.dispatchGesture(
                gesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) = onDone(true)

                    override fun onCancelled(gestureDescription: GestureDescription?) = onDone(false)
                },
                handler,
            )
        }.getOrDefault(false)
    }

    override fun release() {
        handler.removeCallbacksAndMessages(null)
    }
}
