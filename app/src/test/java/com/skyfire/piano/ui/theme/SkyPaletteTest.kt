package com.skyfire.piano.ui.theme

import androidx.compose.ui.graphics.Color
import com.materialkolor.hct.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class SkyPaletteTest {

    private val seed = 0xFF6750A4.toInt()

    private fun scheme(dark: Boolean, style: PaletteStyle = PaletteStyle.TONAL_SPOT) =
        SkyPalette.dynamicScheme(seed, dark, style, ColorSpecMode.SPEC_2021)

    @Test
    fun `AMOLED 纯黑只作用于深色背景`() {
        val dark = SkyPalette.materialColorScheme(scheme(dark = true), amoled = true)
        assertEquals(Color.Black, dark.background)
        // 卡片不能也是纯黑，不然和背景糊成一片
        assertNotEquals(Color.Black, dark.surfaceContainer)

        val light = SkyPalette.materialColorScheme(scheme(dark = false), amoled = true)
        assertNotEquals(Color.Black, light.background)
    }

    @Test
    fun `Material 的表面分层来自 surfaceContainer`() {
        val s = scheme(dark = false)
        val m3 = SkyPalette.materialColorScheme(s, amoled = false)
        assertEquals(Color(s.surfaceContainer), m3.surfaceContainer)
        assertNotEquals(m3.surface, m3.surfaceContainer)
        assertNotEquals(m3.surface, m3.surfaceContainerHigh)
    }

    @Test
    fun `Material 主色和文字对比度至少 4_5`() {
        listOf(true, false).forEach { dark ->
            val m3 = SkyPalette.materialColorScheme(scheme(dark), amoled = false)
            val ratio = contrast(m3.primary, m3.onPrimary)
            assertTrue("dark=$dark ratio=$ratio", ratio >= 4.5)
        }
    }

    @Test
    fun `AMOLED 的 Material 配色背景是纯黑`() {
        val m3 = SkyPalette.materialColorScheme(scheme(dark = true), amoled = true)
        assertEquals(Color.Black, m3.background)
        assertEquals(Color.Black, m3.surface)
    }

    @Test
    fun `TonalSpot 保留种子色的色相`() {
        val hct = Hct.fromInt(seed)
        val primary = Hct.fromInt(SkyPalette.dynamicScheme(seed, false, PaletteStyle.TONAL_SPOT, ColorSpecMode.SPEC_2021).primary)
        val delta = kotlin.math.abs(hct.hue - primary.hue)
        assertTrue("seed hue=${hct.hue} primary hue=${primary.hue}", min(delta, 360 - delta) < 25.0)
    }

    @Test
    fun `不同取色风格得到不同的主色`() {
        val vibrant = SkyPalette.dynamicScheme(seed, false, PaletteStyle.VIBRANT, ColorSpecMode.SPEC_2021).primary
        val mono = SkyPalette.dynamicScheme(seed, false, PaletteStyle.MONOCHROME, ColorSpecMode.SPEC_2021).primary
        assertNotEquals(vibrant, mono)
    }

    @Test
    fun `两个引擎的默认种子色不同`() {
        assertNotEquals(
            ThemeSeeds.defaultSeed(ThemeEngine.MIUIX),
            ThemeSeeds.defaultSeed(ThemeEngine.MATERIAL),
        )
    }

    @Test
    fun `2025 规范只在支持的风格上生效`() {
        assertTrue(PaletteStyle.TONAL_SPOT.supports2025)
        assertTrue(PaletteStyle.EXPRESSIVE.supports2025)
        assertTrue(!PaletteStyle.MONOCHROME.supports2025)
        // 不支持时会被降级，不应该抛异常
        val c = SkyPalette.dynamicScheme(seed, false, PaletteStyle.MONOCHROME, ColorSpecMode.SPEC_2025)
        assertEquals(c.primary, SkyPalette.dynamicScheme(seed, false, PaletteStyle.MONOCHROME, ColorSpecMode.SPEC_2021).primary)
    }

    private fun contrast(a: Color, b: Color): Double {
        val l1 = luminance(a)
        val l2 = luminance(b)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun luminance(c: Color): Double {
        fun lin(v: Double) = if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * lin(c.red.toDouble()) + 0.7152 * lin(c.green.toDouble()) + 0.0722 * lin(c.blue.toDouble())
    }
}
