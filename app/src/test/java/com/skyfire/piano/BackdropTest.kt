package com.skyfire.piano

import com.skyfire.piano.ui.theme.Backdrops
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackdropTest {

    @Test
    fun `未知 id 回退 none`() {
        assertNull(Backdrops.byId("nope"))
        assertNull(Backdrops.byId(""))
    }

    @Test
    fun `每个预设都能按 id 查回`() {
        Backdrops.presets.forEach { preset ->
            assertEquals(preset, Backdrops.byId(preset.id))
        }
        assertEquals(Backdrops.presets.size, Backdrops.presets.map { it.id }.distinct().size)
    }

    @Test
    fun `模糊映射夹在 0 到 36dp`() {
        assertEquals(0f, Backdrops.blurDp(-1f), 0.001f)
        assertEquals(18f, Backdrops.blurDp(0.5f), 0.001f)
        assertEquals(36f, Backdrops.blurDp(2f), 0.001f)
    }

    @Test
    fun `遮罩透明度夹在 0 到 0_72`() {
        assertEquals(0f, Backdrops.veilAlpha(-0.2f), 0.001f)
        assertEquals(0.36f, Backdrops.veilAlpha(0.5f), 0.001f)
        assertEquals(0.72f, Backdrops.veilAlpha(5f), 0.001f)
    }
}
