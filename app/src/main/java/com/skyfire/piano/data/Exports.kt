package com.skyfire.piano.data

import org.json.JSONObject

/** 导出成给人看的 JSON：设置、键位各一份，方便留档 / 换机。 */
object Exports {

    fun settingsJson(prefs: Prefs): String = JSONObject().apply {
        put("app", "skyfire")
        put("version", 1)
        put("theme", prefs.theme)
        put("themeEngine", prefs.themeEngine)
        put("seedColor", prefs.seedColor)
        put("paletteStyle", prefs.paletteStyle)
        put("keyRows", prefs.keyRows.name)
        put("keyboardMode", prefs.keyboardMode)
        put("gamepadMode", prefs.gamepadMode)
        put("inputMode", prefs.inputMode)
        put("injectBackend", prefs.injectBackend)
        put("speed", prefs.speed.toDouble())
        put("sustain", prefs.sustain.name)
        put("sheetPath", prefs.sheetPath)
        put("appIcon", prefs.appIcon)
        put("appIconDynamic", prefs.appIconDynamic)
        put("homeCardImage", prefs.homeCardImage != null)
        put("backdrop", prefs.backdrop)
    }.toString(2)

    fun keymapJson(prefs: Prefs): String {
        val layout = prefs.layout() ?: return JSONObject().put("keys", "未标定").toString(2)
        return JSONObject(layout.toJson()).put("keyRows", prefs.keyRows.name).toString(2)
    }
}
