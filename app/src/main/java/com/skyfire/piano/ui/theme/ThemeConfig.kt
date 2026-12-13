package com.skyfire.piano.ui.theme

/**
 * 外观设置的全部状态。
 *
 * 这里的值都是「用户选了什么」，不是「当前屏幕多亮」——
 * 真正算出来的颜色在 [SkyPalette] 里，按引擎 / 亮暗 / 种子色现算。
 */
data class ThemeConfig(
    /** 界面引擎：Miuix（HyperOS 风格）或 Material 3（Google 风格） */
    val engine: ThemeEngine = ThemeEngine.MIUIX,
    /** 激进 COUI：开启后 COUI 引擎优先用组件库，不自己画状态卡/标题 */
    val couiAggressive: Boolean = false,
    val mode: ThemeMode = ThemeMode.SYSTEM,
    /** 从壁纸取强调色；打开时忽略 [seedColor] */
    val dynamicColor: Boolean = true,
    /** 自定义主题色（ARGB）；0 = 用引擎自带的那套 */
    val seedColor: Int = 0,
    val paletteStyle: PaletteStyle = PaletteStyle.TONAL_SPOT,
    val colorSpec: ColorSpecMode = ColorSpecMode.SPEC_2021,
    /** 深色模式下把背景压成纯黑（AMOLED） */
    val amoled: Boolean = false,
    /** 全局字体缩放：1 = 跟随系统，0.9 小 / 1.15 大 */
    val fontScale: Float = 1f,
    /** 全局背景：none / Backdrops 预设 id / custom（相册图片） */
    val backdrop: String = "none",
    val backdropUri: String = "",
    /** 图片背景的模糊强度 0..1，映射到 0..36dp */
    val backdropBlur: Float = 0.35f,
    /** 背景压暗遮罩 0..1，浅色主题下压成柔和的白纱 */
    val backdropDim: Float = 0.25f,
)

/**
 * 界面引擎：同一套界面代码，三种组件方案。
 *
 * 界面里的组件都从 `ui.kit` 拿，切引擎只换渲染方式——所以三个方案能即时互切，
 * 不用改任何一个界面的调用点。
 */
/**
 * Apple 引擎的总开关。
 *
 * 现在先藏起来：外观页不出这一行，存过 "apple" 的机器也会退回 Miuix。
 * 要放出来只改这一处，别在界面里写死。
 */
const val APPLE_ENGINE_ENABLED = false

enum class ThemeEngine(val id: String, val label: String, val description: String) {
    MIUIX("miuix", "Miuix", "小米 HyperOS 风格"),
    MATERIAL("material", "Material 3", "Google Material 3 风格"),
    COUI("coui", "COUI", "OPPO ColorOS 17 风格"),
    APPLE("apple", "Apple", "iOS 风格"),
    ;

    companion object {
        /** 调试设置里的「显示隐藏的界面引擎」；由 App 启动时从 Prefs 同步。 */
        @Volatile
        var allowHidden: Boolean = false

        fun from(id: String?): ThemeEngine {
            val engine = entries.firstOrNull { it.id == id } ?: MIUIX
            // 藏起来的引擎不给用：老配置里存着 "apple" 时退回 Miuix，别把人卡在一个进不去的方案里。
            // 调试开关打开后按原样保留，方便试用没放出来的方案。
            return if (!APPLE_ENGINE_ENABLED && !allowHidden && engine == APPLE) MIUIX else engine
        }
    }
}

enum class ThemeMode(val id: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色"),
    ;

    companion object {
        fun from(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/**
 * Material 的九种取色风格。名字沿用 Material Color Utilities，
 * 界面上给中文短名，避免一排英文看不懂。
 */
enum class PaletteStyle(val id: String, val label: String) {
    TONAL_SPOT("TonalSpot", "标准"),
    NEUTRAL("Neutral", "中性"),
    VIBRANT("Vibrant", "鲜艳"),
    EXPRESSIVE("Expressive", "表现力"),
    RAINBOW("Rainbow", "彩虹"),
    FRUIT_SALAD("FruitSalad", "水果沙拉"),
    MONOCHROME("Monochrome", "单色"),
    FIDELITY("Fidelity", "忠实"),
    CONTENT("Content", "内容"),
    ;

    /** 只有这几种支持 2025 规范，其余会被自动降级到 2021 —— 和 Material 官方一致 */
    val supports2025: Boolean
        get() = this == TONAL_SPOT || this == NEUTRAL || this == VIBRANT || this == EXPRESSIVE

    companion object {
        fun from(id: String?): PaletteStyle = entries.firstOrNull { it.id == id } ?: TONAL_SPOT
    }
}

enum class ColorSpecMode(val id: String, val label: String) {
    SPEC_2021("Spec2021", "Material 3 (2021)"),
    SPEC_2025("Spec2025", "Expressive (2025)"),
    ;

    companion object {
        fun from(id: String?): ColorSpecMode = entries.firstOrNull { it.id == id } ?: SPEC_2021
    }
}

/** 预设主题色：Material 官方调色板里挑的 18 个种子，够用又不至于挑花眼。 */
object ThemeSeeds {
    data class Seed(val name: String, val argb: Int)

    val presets: List<Seed> = listOf(
        Seed("青竹", 0xFF4A672D.toInt()),
        Seed("玫红", 0xFFB94073.toInt()),
        Seed("朱红", 0xFFBA1A1A.toInt()),
        Seed("橙", 0xFF944A00.toInt()),
        Seed("琥珀", 0xFF8C5300.toInt()),
        Seed("黄", 0xFF795900.toInt()),
        Seed("青柠", 0xFF5E6400.toInt()),
        Seed("绿", 0xFF006D39.toInt()),
        Seed("青", 0xFF006A64.toInt()),
        Seed("蓝绿", 0xFF006874.toInt()),
        Seed("天蓝", 0xFF00639B.toInt()),
        Seed("蓝", 0xFF335BBC.toInt()),
        Seed("靛蓝", 0xFF5355A9.toInt()),
        Seed("紫", 0xFF6750A4.toInt()),
        Seed("深紫", 0xFF7E42A4.toInt()),
        Seed("蓝灰", 0xFF575D7E.toInt()),
        Seed("棕", 0xFF7D524A.toInt()),
        Seed("灰", 0xFF5F6162.toInt()),
    )

    /** 没选自定义色时，两个引擎各自的默认种子 */
    fun defaultSeed(engine: ThemeEngine): Int = when (engine) {
        ThemeEngine.MIUIX -> 0xFF3482FF.toInt()
        ThemeEngine.MATERIAL -> 0xFF6750A4.toInt()
        // ColorOS 17 的原生强调蓝
        ThemeEngine.COUI -> 0xFF0080FF.toInt()
        // Apple 引擎不取色，强调色固定 systemBlue
        ThemeEngine.APPLE -> 0xFF007AFF.toInt()
    }
}
