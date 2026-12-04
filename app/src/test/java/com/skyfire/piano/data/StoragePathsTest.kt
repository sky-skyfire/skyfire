package com.skyfire.piano.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class StoragePathsTest {

    @Test
    fun `默认曲库换成了 Sky音乐`() {
        assertEquals("/storage/emulated/0/Sky音乐/曲库/", StoragePaths.DEFAULT_SHEET_PATH)
    }

    @Test
    fun `旧默认路径只用于迁移判断`() {
        assertEquals("/storage/emulated/0/SkyTunes音乐/本地乐谱/", StoragePaths.LEGACY_DEFAULT_SHEET_PATH)
        assertEquals("/storage/emulated/0/Sky音乐/本地乐谱/", StoragePaths.PREVIOUS_DEFAULT_SHEET_PATH)
        assertNotEquals(StoragePaths.LEGACY_DEFAULT_SHEET_PATH, StoragePaths.DEFAULT_SHEET_PATH)
    }
}
