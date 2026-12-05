package com.skyfire.piano

import com.skyfire.piano.data.Storage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 曲库列目录：只按扩展名收文件，目录和隐藏文件不能混进来；已知路径可跳过逐个 isFile。 */
class StorageListTest {

    @Test
    fun `列目录不会把同名目录当成谱面`() {
        val dir = Files.createTempDirectory("skyfire-storage-").toFile()
        try {
            File(dir, "a.txt").writeText("0 0 0 0\n")
            File(dir, "b.JSON").writeText("[]")
            File(dir, "ignore.mid").writeText("x")
            File(dir, ".hidden.txt").writeText("x")
            File(dir, "folder.txt").mkdir()
            val all = Storage.listSheets(dir.absolutePath)
            assertEquals(setOf("a.txt", "b.JSON"), all.map { it.name }.toSet())
            val withKnown = Storage.listSheets(dir.absolutePath, setOf(File(dir, "a.txt").absolutePath))
            assertEquals(setOf("a.txt", "b.JSON"), withKnown.map { it.name }.toSet())
            assertTrue(all.all { it.isFile })
        } finally {
            dir.deleteRecursively()
        }
    }
}
