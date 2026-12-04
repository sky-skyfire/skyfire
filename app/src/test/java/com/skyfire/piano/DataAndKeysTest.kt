package com.skyfire.piano

import com.skyfire.piano.core.A11yToggle
import com.skyfire.piano.core.keys.Calibration
import com.skyfire.piano.core.keys.KeyLayout
import com.skyfire.piano.core.keys.KeyPoint
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.core.sheet.TextDecode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class DataAndKeysTest {

    // ---------- 键位布局 ----------

    private fun layout15() = KeyLayout(
        rows = KeyRows.K15,
        points = (0 until 15).map { KeyPoint(100f + it * 50f, 800f + it * 20f) },
        screenW = 1080,
        screenH = 2400,
    )

    @Test
    fun `坐标 JSON 往返不丢精度`() {
        val l = layout15()
        val back = KeyLayout.fromJson(l.toJson())
        assertNotNull(back)
        assertEquals(15, back!!.points.size)
        assertEquals(l.points[0].x, back.points[0].x, 0.01f)
        assertEquals(l.points[14].y, back.points[14].y, 0.01f)
        assertEquals(1080, back.screenW)
        assertTrue(back.complete)
    }

    @Test
    fun `换分辨率时按比例缩放`() {
        val scaled = layout15().scaledTo(2160, 4800)
        assertEquals(200f, scaled.points[0].x, 0.01f)
        assertEquals(1600f, scaled.points[0].y, 0.01f)
        assertEquals(2160, scaled.screenW)
    }

    @Test
    fun `坐标没记屏幕尺寸时按基准使用不再缩放`() {
        val raw = KeyLayout(KeyRows.K15, layout15().points, 0, 0)
        val used = raw.scaledTo(1080, 2400)
        assertEquals(100f, used.points[0].x, 0.01f)
        assertEquals(1080, used.screenW)
    }

    @Test
    fun `缺点的布局不算标定完成`() {
        val l = KeyLayout(KeyRows.K21, layout15().points, 1080, 2400)
        assertFalse(l.complete)
    }

    // ---------- 标定状态机 ----------

    @Test
    fun `点满目标数量即完成`() {
        var pts = emptyList<KeyPoint>()
        for (i in 0 until 3) {
            val step = Calibration.add(pts, 3, KeyPoint(i * 100f, i * 100f))
            assertTrue(step is Calibration.Step.Added)
            pts = (step as Calibration.Step.Added).points
        }
        assertTrue((Calibration.add(pts, 3, KeyPoint(999f, 999f)) as Calibration.Step.Rejected).reason.contains("点满"))
    }

    @Test
    fun `离上一个点太近会被拒绝`() {
        val first = KeyPoint(100f, 100f)
        val step = Calibration.add(listOf(first), 15, KeyPoint(105f, 100f))
        assertTrue(step is Calibration.Step.Rejected)
    }

    @Test
    fun `撤销回到上一个点`() {
        val pts = listOf(KeyPoint(1f, 1f), KeyPoint(50f, 50f))
        assertEquals(1, Calibration.undo(pts).size)
        assertTrue(Calibration.undo(emptyList()).isEmpty())
    }

    // ---------- 编码识别 ----------

    @Test
    fun `UTF-8 BOM 被剥掉`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "中文".toByteArray(Charsets.UTF_8)
        val r = TextDecode.decode(bytes)
        assertEquals("中文", r.text)
        assertEquals("UTF-8-BOM", r.charset)
    }

    @Test
    fun `UTF-16LE BOM`() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "hi".toByteArray(Charsets.UTF_16LE)
        val r = TextDecode.decode(bytes)
        assertEquals("hi", r.text)
        assertEquals("UTF-16LE", r.charset)
    }

    @Test
    fun `GBK 谱面不会读成乱码`() {
        val bytes = "中文乐谱".toByteArray(Charset.forName("GB18030"))
        val r = TextDecode.decode(bytes)
        assertEquals("中文乐谱", r.text)
        assertEquals("GB18030", r.charset)
    }

    @Test
    fun `纯 ASCII 走 UTF-8`() {
        val r = TextDecode.decode("""{"a":1}""".toByteArray(Charsets.UTF_8))
        assertEquals("UTF-8", r.charset)
        assertEquals("""{"a":1}""", r.text)
    }

    // ---------- 无障碍开关命令 ----------

    private val comp = "com.skyfire.piano/.service.PianoService"

    @Test
    fun `组件名规范化两种写法等价`() {
        assertEquals(
            A11yToggle.normalize("com.skyfire.piano/.service.PianoService"),
            A11yToggle.normalize("com.skyfire.piano/com.skyfire.piano.service.PianoService"),
        )
    }

    @Test
    fun `开启时保留其它无障碍服务`() {
        val raw = "com.a/.SvcA:com.b/com.b.SvcB"
        val list = A11yToggle.enabledList(raw, comp)
        assertEquals(3, list.size)
        assertTrue(A11yToggle.isEnabled(list.joinToString(":"), comp))
    }

    @Test
    fun `重复开启不会写两条自己`() {
        val raw = comp
        assertEquals(1, A11yToggle.enabledList(raw, comp).size)
    }

    @Test
    fun `关闭时只移除自己`() {
        val raw = "com.a/.SvcA:$comp"
        val cmds = A11yToggle.commands(raw, comp, enable = false)
        assertEquals(1, cmds.size)
        assertTrue(cmds[0].contains("com.a/.SvcA"))
        assertFalse(cmds[0].contains("skyfire.piano"))
    }

    @Test
    fun `列表被删空时用 settings delete`() {
        val cmds = A11yToggle.commands(comp, comp, enable = false)
        assertEquals("settings delete secure enabled_accessibility_services", cmds[0])
        assertTrue(cmds.any { it.contains("accessibility_enabled 0") })
    }

    @Test
    fun `开启时同时打开总开关`() {
        val cmds = A11yToggle.commands("", comp, enable = true)
        assertEquals(2, cmds.size)
        assertTrue(cmds[0].startsWith("settings put secure enabled_accessibility_services"))
        assertEquals("settings put secure accessibility_enabled 1", cmds[1])
    }
}
