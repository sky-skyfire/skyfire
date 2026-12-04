package com.skyfire.piano

import com.skyfire.piano.core.keys.KeyLayout
import com.skyfire.piano.core.keys.KeyPoint
import com.skyfire.piano.core.sheet.KeyRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchCustomLayoutTest {

    @Test
    fun `自定义触摸键数可以序列化往返`() {
        val points = (0 until 18).map { KeyPoint(it * 10f, it * 5f) }
        val layout = KeyLayout(
            rows = KeyRows.K15,
            points = points,
            screenW = 2400,
            screenH = 1080,
            keyCount = 18,
            cols = 7,
        )
        assertTrue(layout.complete)
        val decoded = KeyLayout.fromJson(layout.toJson())!!
        assertEquals(18, decoded.keyCount)
        assertEquals(7, decoded.cols)
        assertEquals(points, decoded.points)
        assertEquals(2400, decoded.screenW)
        assertEquals(1080, decoded.screenH)
    }

    @Test
    fun `旧版布局 JSON 仍按预设键数读取`() {
        val json = """{"rows":15,"screenW":100,"screenH":200,"points":[[1,2],[3,4]]}"""
        val layout = KeyLayout.fromJson(json)!!
        assertEquals(15, layout.keyCount)
        assertEquals(5, layout.cols)
        assertEquals(2, layout.points.size)
    }
}
