package com.skyfire.piano.ui

import android.app.AppOpsManager
import com.skyfire.piano.i18n.I18n
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import com.skyfire.piano.MainActivity
import com.skyfire.piano.shizuku.ShellAccess

/**
 * 自定义图标：Android 不允许 App 改自己的 launcher 图标，只能把用户选的图做成
 * 一个「固定快捷方式」丢到桌面上；点它进的是主界面。
 *
 * 流程和 Nova 一致：先发一个动态快捷方式（长按图标能看到），已经固定过就只更新；
 * 小米/OPPO 系还要先过「固定快捷方式」权限，不然 requestPinShortcut 会静默失败。
 */
object AppIconShortcut {

    private const val TAG = "AppIconShortcut"

    fun pin(context: Context, key: String, label: String, bitmap: android.graphics.Bitmap) {
        val shortcutId = "app_icon_$key"
        val shortcut = ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithAdaptiveBitmap(bitmap))
            .setIntent(
                Intent(context, AppIconShortcutActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER),
            )
            .build()

        // 先更新动态快捷方式，让长按菜单里的图标也跟着变
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) }
            .onFailure { Log.w(TAG, "pushDynamicShortcut failed", it) }

        if (hasPinned(context, shortcutId)) {
            toast(context, "桌面图标已更新")
            return
        }

        when {
            isMiuiLike() || isHyperOs() -> {
                if (miuiShortcutPermission(context) != Permission.GRANTED) {
                    val granted = grantMiuiShortcutPermissionByRoot(context)
                    if (!granted && miuiShortcutPermission(context) != Permission.GRANTED) {
                        showPermissionHint(context)
                        return
                    }
                }
            }
            isColorOs() -> {
                val state = colorOsShortcutPermission(context)
                if (state == Permission.DENIED || state == Permission.ASK) {
                    showPermissionHint(context)
                    return
                }
            }
        }

        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            toast(context, "当前桌面不支持固定快捷方式")
            return
        }
        val pinned = runCatching {
            ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
        }.getOrDefault(false)
        if (pinned) {
            toast(context, "已添加到桌面")
        } else {
            showPermissionHint(context)
        }
    }

    private fun hasPinned(context: Context, id: String): Boolean = runCatching {
        ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
            .any { it.id == id && it.isEnabled }
    }.getOrDefault(false)

    private enum class Permission { GRANTED, DENIED, ASK, UNKNOWN }

    private fun isMiuiLike(): Boolean {
        val brand = Build.BRAND.lowercase()
        val manufacturer = Build.MANUFACTURER.lowercase()
        return brand == "xiaomi" || brand == "redmi" || brand == "poco" ||
            manufacturer == "xiaomi" || manufacturer.contains("miui")
    }

    private fun isHyperOs(): Boolean =
        runCatching { Build.VERSION.INCREMENTAL.contains("hyperos", ignoreCase = true) }
            .getOrDefault(false) ||
            runCatching { (Build.DISPLAY ?: "").contains("hyperos", ignoreCase = true) }.getOrDefault(false)

    private fun isColorOs(): Boolean {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()
        return manufacturer == "oppo" || manufacturer == "realme" || manufacturer == "oneplus" ||
            brand == "oppo" || brand == "realme" || brand == "oneplus" ||
            brand == "coloros"
    }

    private fun miuiShortcutPermission(context: Context): Permission = runCatching {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return Permission.UNKNOWN
        val method = AppOpsManager::class.java.getDeclaredMethod(
            "checkOpNoThrow",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            String::class.java,
        )
        when (method.invoke(ops, 10017, context.applicationInfo.uid, context.packageName)?.toString()) {
            "0" -> Permission.GRANTED
            "1" -> Permission.DENIED
            "5" -> Permission.ASK
            else -> Permission.UNKNOWN
        }
    }.getOrDefault(Permission.UNKNOWN)

    private fun colorOsShortcutPermission(context: Context): Permission = runCatching {
        val uri = "content://settings/secure/launcher_shortcut_permission_settings".toUri()
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex("value")
            if (index < 0) return Permission.UNKNOWN
            while (cursor.moveToNext()) {
                val value = cursor.getString(index) ?: continue
                if (value.contains("${context.packageName}, 1")) return Permission.GRANTED
                if (value.contains("${context.packageName}, 0")) return Permission.DENIED
            }
        }
        Permission.UNKNOWN
    }.getOrDefault(Permission.UNKNOWN)

    /** MIUI/HyperOS 可以用 root 直接把固定快捷方式权限点掉。 */
    private fun grantMiuiShortcutPermissionByRoot(context: Context): Boolean = runCatching {
        val result = ShellAccess.exec(
            "appops set ${context.packageName} 10017 allow",
            preferRoot = true,
        )
        result.ok
    }.getOrDefault(false)

    private fun showPermissionHint(context: Context) {
        val text = when {
            isMiuiLike() || isHyperOs() -> "系统拦住了固定快捷方式：到「应用信息 → 权限」里允许桌面快捷方式，再试一次"
            isColorOs() -> "系统拦住了固定快捷方式：到桌面设置里打开「允许创建快捷方式」，再试一次"
            else -> "没能添加到桌面：当前桌面可能不允许固定快捷方式"
        }
        toast(context, text)
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun toast(context: Context, text: String) {
        Toast.makeText(context, I18n.tr(text), Toast.LENGTH_LONG).show()
    }
}
