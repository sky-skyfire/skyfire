package com.skyfire.piano

import com.skyfire.piano.data.uniqueQuarantineTarget
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 「无法解析」目录的重名处理。挪走的都是用户自己的文件，覆盖了就找不回来了，
 * 所以这条必须单独测：老老实实加 _2、_3，别动别人的同名谱。
 */
class QuarantineNamingTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `不重名就原样用`() {
        val dir = tmp.newFolder("无法解析")
        assertEquals("a.txt", uniqueQuarantineTarget(dir, "a.txt").name)
    }

    @Test
    fun `重名依次加序号且不动已有文件`() {
        val dir = tmp.newFolder("无法解析")
        File(dir, "a.txt").writeText("原文件")
        assertEquals("a_2.txt", uniqueQuarantineTarget(dir, "a.txt").name)

        File(dir, "a_2.txt").writeText("第二个")
        assertEquals("a_3.txt", uniqueQuarantineTarget(dir, "a.txt").name)

        // 已有文件一个字节都没少
        assertEquals("原文件", File(dir, "a.txt").readText())
        assertEquals("第二个", File(dir, "a_2.txt").readText())
    }

    @Test
    fun `没有扩展名也不会拼出怪名字`() {
        val dir = tmp.newFolder("无法解析")
        File(dir, "谱子").writeText("x")
        assertEquals("谱子_2", uniqueQuarantineTarget(dir, "谱子").name)
    }

    @Test
    fun `多点文件名的序号加在最后一段扩展名前`() {
        val dir = tmp.newFolder("无法解析")
        File(dir, "Alan Walker - Lily (2)(1).txt").writeText("x")
        assertEquals(
            "Alan Walker - Lily (2)(1)_2.txt",
            uniqueQuarantineTarget(dir, "Alan Walker - Lily (2)(1).txt").name,
        )
    }
}
