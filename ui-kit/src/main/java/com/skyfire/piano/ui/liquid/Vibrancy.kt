// Ported from SukiSU-Ultra manager (ui/component/liquid/Vibrancy.kt) — Apache License 2.0.

package com.skyfire.piano.ui.liquid

import top.yukonga.miuix.kmp.blur.BackdropEffectScope
import top.yukonga.miuix.kmp.blur.colorControls

/** 玻璃后面提一点饱和度：不然磨砂之后整块发灰，看着像脏了一层 */
fun BackdropEffectScope.vibrancy(saturation: Float = 1.5f) {
    colorControls(
        brightness = 0f,
        contrast = 1f,
        saturation = saturation,
    )
}
