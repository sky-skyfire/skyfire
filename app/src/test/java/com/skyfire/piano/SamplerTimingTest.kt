package com.skyfire.piano

import com.skyfire.piano.editor.audio.Sampler
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 混音块的落点换算。
 *
 * 1024 帧 = 23.2ms，以前 Voice 一律从块首起音，音符会被吸到网格上；
 * 现在按「音符时间 - 块起点」算偏移，这组用例钉住换算和边界。
 */
class SamplerTimingTest {

    @Test
    fun `块起点起音是第 0 帧`() {
        assertEquals(0, Sampler.startFrameFor(1_000, 1_000))
    }

    @Test
    fun `1 毫秒对应 44 帧`() {
        assertEquals(44, Sampler.startFrameFor(1_001, 1_000))
        assertEquals(882, Sampler.startFrameFor(1_020, 1_000))
    }

    @Test
    fun `接近块尾的音符落在最后一帧内`() {
        // 22ms = 970 帧，仍在块内
        assertEquals(970, Sampler.startFrameFor(1_022, 1_000))
        // 23ms = 1014 帧：换算本身不夹，实际调度里 23ms 已经归下一块（blockEnd = ms+23）
        assertEquals(1014, Sampler.startFrameFor(1_023, 1_000))
        // 超过块长才夹到最后一帧
        assertEquals(1023, Sampler.startFrameFor(1_030, 1_000))
    }

    @Test
    fun `早于块起点的音符夹到 0`() {
        assertEquals(0, Sampler.startFrameFor(999, 1_000))
        assertEquals(0, Sampler.startFrameFor(0, 1_000))
    }

    @Test
    fun `每个块都能覆盖 23 毫秒`() {
        // 块长 1024/44100 ≈ 23.2ms：0..22ms 归本块，23ms 归下一块
        assertEquals(0, Sampler.startFrameFor(1_000, 1_000))
        assertEquals(970, Sampler.startFrameFor(1_022, 1_000))
        assertEquals(0, Sampler.startFrameFor(1_023, 1_023))
    }
}
