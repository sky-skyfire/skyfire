package com.skyfire.piano

import com.skyfire.piano.data.SongRepo
import com.skyfire.piano.data.Storage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 「无法解析」目录不能被当成曲库再扫一遍。
 *
 * 那里面全是确认过解析不了的文件，重新读一遍、再试着转换一遍，最后还是失败 ——
 * 用户挪它们的本意就是让曲库干净点、刷新快点，别又给捞回来。
 */
class QuarantineScanTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `曲库只列当前层的谱面文件`() {
        val root = tmp.newFolder("本地乐谱")
        File(root, "晴天.txt").writeText("x")
        File(root, "共舞.json").writeText("x")
        File(root, "说明.md").writeText("x")          // 不是谱面扩展名
        File(root, ".hidden.txt").writeText("x")      // 隐藏文件

        val names = Storage.listSheets(root.absolutePath).map { it.name }.sorted()
        assertEquals(listOf("共舞.json", "晴天.txt"), names)
    }

    @Test
    fun `无法解析目录里的文件认成隔离区`() {
        val root = tmp.newFolder("本地乐谱")
        val badDir = File(root, SongRepo.QUARANTINE_DIR).apply { mkdirs() }
        val direct = File(badDir, "坏谱.txt").apply { writeText("x") }
        val nestedDir = File(badDir, "更里面").apply { mkdirs() }
        val nested = File(nestedDir, "也是坏谱.txt").apply { writeText("x") }

        assertTrue(Storage.inQuarantine(root.absoluteFile, direct))
        assertTrue("递归下去也得认出来", Storage.inQuarantine(root.absoluteFile, nested))
        assertFalse(Storage.inQuarantine(root.absoluteFile, File(root, "晴天.txt")))
    }

    @Test
    fun `名字像但不是那个目录的不算`() {
        val root = tmp.newFolder("本地乐谱")
        val similar = File(root, "${SongRepo.QUARANTINE_DIR}2").apply { mkdirs() }
        val f = File(similar, "晴天.txt").apply { writeText("x") }
        assertFalse(Storage.inQuarantine(root.absoluteFile, f))
    }

    @Test
    fun `曲库目录本身就叫无法解析时照常解析`() {
        // 用户真把曲库指到这个名字的目录上，那就是普通目录，不该整个被跳过
        val root = tmp.newFolder(SongRepo.QUARANTINE_DIR)
        File(root, "晴天.txt").writeText("x")
        assertFalse(Storage.inQuarantine(root.absoluteFile, File(root, "晴天.txt")))
        assertEquals(1, Storage.listSheets(root.absolutePath).size)
    }
}
