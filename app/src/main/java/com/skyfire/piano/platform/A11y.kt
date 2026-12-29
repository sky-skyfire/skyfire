package com.skyfire.piano.platform

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import com.skyfire.piano.core.A11yToggle

/** 无障碍服务的组件名与状态查询。 */
object A11y {

    fun component(ctx: Context): String = "${ctx.packageName}/.service.PianoService"

    private const val SERVICE_CLASS = "com.skyfire.piano.service.PianoService"
    fun fullComponent(ctx: Context): ComponentName = ComponentName(ctx.packageName, SERVICE_CLASS)

    fun isEnabled(ctx: Context): Boolean {
        val target = fullComponent(ctx)
        val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val bound = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            ?.any { info ->
                val name = info.resolveInfo?.serviceInfo?.let { "${it.packageName}/${it.name}" }
                name != null && (name.contains(SERVICE_CLASS) || name == target.flattenToString())
            } ?: false
        if (bound) return true
        // AccessibilityManager 在部分 ROM 上对本应用的服务返回空列表，退一步直接读设置项
        val raw = runCatching {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull() ?: return false
        return A11yToggle.split(raw).any { A11yToggle.normalize(it) == A11yToggle.normalize(component(ctx)) }
    }

    fun openSettings(ctx: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { ctx.startActivity(intent) }
    }
}
