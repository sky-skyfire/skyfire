package com.skyfire.piano

import com.skyfire.piano.inject.EvdevMap
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * evdev 坐标映射：横屏是「轴互换 + X 轴翻转」。
 * 下面的数都是真机量的（MuMu 触摸屏 1440×2560，窗口 2560×1440，rotation=1）。
 */
class EvdevMapTest {

    private val maxX = 1440
    private val maxY = 2560

    @Test
    fun `竖屏是一一对应`() {
        val (x, y) = EvdevMap.toDev(360f, 640f, 1440, 2560, maxX, maxY, 0)
        assertEquals(360, x)
        assertEquals(640, y)
    }

    @Test
    fun `横屏中心还是中心`() {
        val (x, y) = EvdevMap.toDev(1280f, 720f, 2560, 1440, maxX, maxY, 1)
        assertEquals(720, x)
        assertEquals(1280, y)
    }

    @Test
    fun `横屏左上角 → 原始坐标在 X 轴最大值`() {
        // 屏幕左上 (0,0) 要写 rawX=1440、rawY=0
        val (x, y) = EvdevMap.toDev(0f, 0f, 2560, 1440, maxX, maxY, 1)
        assertEquals(maxX, x)
        assertEquals(0, y)
    }

    @Test
    fun `横屏左下角 —— 真机实测点`() {
        // 原始 (200,400) 落到了屏幕 (400,1240)
        val (x, y) = EvdevMap.toDev(400f, 1240f, 2560, 1440, maxX, maxY, 1)
        assertEquals(200, x)
        assertEquals(400, y)
    }

    @Test
    fun `横屏右上角 —— 真机实测点`() {
        // 原始 (1200,2200) 落到了屏幕 (2200,240)
        val (x, y) = EvdevMap.toDev(2200f, 240f, 2560, 1440, maxX, maxY, 1)
        assertEquals(1200, x)
        assertEquals(2200, y)
    }

    @Test
    fun `横屏右下角`() {
        val (x, y) = EvdevMap.toDev(2560f, 1440f, 2560, 1440, maxX, maxY, 1)
        assertEquals(0, x)
        assertEquals(maxY, y)
    }

    @Test
    fun `倒竖屏双轴翻转`() {
        val (x, y) = EvdevMap.toDev(0f, 0f, 1440, 2560, maxX, maxY, 2)
        assertEquals(maxX, x)
        assertEquals(maxY, y)
    }

    @Test
    fun `越界会被夹住`() {
        val (x, y) = EvdevMap.toDev(-50f, 99999f, 2560, 1440, maxX, maxY, 1)
        assertEquals(0, x)
        assertEquals(0, y)
    }
}
