package com.skyfire.piano.core.play

import com.skyfire.piano.service.play.GameDetect
import com.skyfire.piano.service.play.parseForegroundPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `MuMu 的 Sky 客户端包名也算游戏`() {
        assertEquals(true, "pw.skygy.app" in GameDetect.SKY_PACKAGES)
    }

    @Test
    fun `常见渠道服包名都算 Sky`() {
        val channels = listOf(
            "com.netease.sky.bili",
            "com.netease.sky.aligames",
            "com.netease.sky.vivo",
            "com.netease.sky.nearme.gamecenter",
            "com.tencent.tmgp.eyou.eygy",
        )
        channels.forEach { assertTrue(it, it in GameDetect.SKY_PACKAGES) }
    }

    @Test
    fun `选择游戏列表把应用名里的光遇显示成 Sky`() {
        assertEquals("Sky", GameDetect.displayLabel("光遇"))
        assertEquals("Sky乐谱", GameDetect.displayLabel("光遇乐谱"))
        assertEquals("Sky", GameDetect.displayLabel("Sky 光·遇"))
    }
}
