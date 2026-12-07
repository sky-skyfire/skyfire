package com.skyfire.piano.core.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LeaveGameWatcherTest {

    @Test
    fun `解析 mResumedActivity`() {
        val raw = "mResumedActivity: ActivityRecord{2a3b4c u0 com.netease.sky/com.netease.sky.MainActivity t42}"
        assertEquals("com.netease.sky", parseForegroundPackage(raw))
    }

    @Test
    fun `解析 topResumedActivity 与多段包名`() {
        val raw = "topResumedActivity=ActivityRecord{9f8e7d u0 com.tgc.sky.android.huawei/.MainActivity t7}"
        assertEquals("com.tgc.sky.android.huawei", parseForegroundPackage(raw))
    }

    @Test
    fun `空行和 null Activity 返回空`() {
        assertNull(parseForegroundPackage(""))
        assertNull(parseForegroundPackage("mResumedActivity: null"))
    }
}
