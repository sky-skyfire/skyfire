package com.skyfire.piano

import com.skyfire.piano.core.json.MiniJson
import com.skyfire.piano.core.keys.KeyLayout
import com.skyfire.piano.core.keys.KeyPoint
import com.skyfire.piano.core.sheet.KeyRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 键间距 / 漂移半径：拟人化抖动要跟着键的大小走，大键抖得多、小键抖得少，
 * 而且永远远小于半个键距 —— 抖出键外就成了错音。
 */
class KeySpacingTest {

    private fun grid(cols: Int, rows: Int, dx: Float, dy: Float): KeyLayout {
        val pts = ArrayList<KeyPoint>()
        for (r in 0 until rows) for (c in 0 until cols) pts.add(KeyPoint(100f + c * dx, 200f + r * dy))
        return KeyLayout(KeyRows.of(pts.size)!!, pts)
    }

    @Test
    fun `5x3 网格的间距等于列距`() {
        val l = grid(5, 3, 120f, 220f)
        assertEquals(120f, l.spacing, 1f)
    }

    @Test
    fun `大键间距给到上限 2px`() {
        val l = grid(5, 3, 400f, 420f)
        assertEquals(2f, l.humanizeRadius, 0.001f)
    }

    @Test
    fun `小键间距只抖亚像素到 0_4px`() {
        val l = grid(5, 3, 40f, 40f)
        assertEquals(0.4f, l.humanizeRadius, 0.001f)
    }

    @Test
    fun `Sky实际尺寸大概 1_5px`() {
        // 2560x1440 上 5 列铺开，列距约 300px
        val l = grid(5, 3, 300f, 300f)
        assertEquals(1.5f, l.humanizeRadius, 0.05f)
    }

    @Test
    fun `漂移永远小于半个键距`() {
        for (d in listOf(20f, 60f, 120f, 300f, 600f)) {
            val l = grid(5, 3, d, d)
            assertTrue("dx=$d", l.humanizeRadius < d / 2f)
        }
    }

    @Test
    fun `只有一个点时不抖`() {
        val l = KeyLayout(KeyRows.of(15)!!, listOf(KeyPoint(10f, 10f)))
        assertEquals(0f, l.spacing, 0.001f)
        assertEquals(1f, l.humanizeRadius, 0.001f)
    }

    @Test
    fun `间距能存能读 不影响旧配置`() {
        val l = grid(5, 3, 150f, 150f).copy(screenW = 2560, screenH = 1440)
        val back = KeyLayout.fromJson(l.toJson())
        assertEquals(15, back!!.points.size)
        assertEquals(150f, back.spacing, 1f)
        assertTrue(MiniJson.parseObject(l.toJson()).containsKey("points"))
    }
}
