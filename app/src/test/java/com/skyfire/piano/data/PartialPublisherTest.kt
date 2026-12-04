package com.skyfire.piano.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Collator
import java.util.Locale

/**
 * 边扫边出列表的节流器：扫到一批就回调一次已排序的快照。
 *
 * 两个容易出错的地方都在这里钉住：
 * 1. 排序必须和最终结果一致（同一套 CollationKey，中文按拼音）；
 * 2. 节流不能把「最后一批」也节掉，否则列表永远差一截。
 */
class PartialPublisherTest {

    private fun song(name: String) = SongInfo(
        path = "/s/$name.txt",
        name = name,
        bpm = 120.0,
        notes = 1,
        durationMs = 0,
        maxIndex = 0,
        size = 1,
        mtime = 1,
    )

    private fun collator() = Collator.getInstance(Locale.CHINA).apply { strength = Collator.PRIMARY }

    @Test
    fun `回调的快照按名字排序`() {
        val got = ArrayList<List<SongInfo>>()
        val p = PartialPublisher(collator(), { list, _, _ -> got.add(list) }, 10) { 0L }
        p.maybe(listOf(song("zebra"), song("apple"), song("banana")), 3, force = true)
        assertEquals(1, got.size)
        val names = got[0].map { it.name }
        assertEquals(listOf("apple", "banana", "zebra"), names)
    }

    @Test
    fun `中文按拼音排序`() {
        val got = ArrayList<List<SongInfo>>()
        val p = PartialPublisher(collator(), { list, _, _ -> got.add(list) }, 10) { 0L }
        p.maybe(listOf(song("晴天"), song("安静"), song("告白气球")), 3, force = true)
        assertEquals(listOf("安静", "告白气球", "晴天"), got[0].map { it.name })
    }

    @Test
    fun `新增太少不回调`() {
        val got = ArrayList<Int>()
        val p = PartialPublisher(collator(), { _, done, _ -> got.add(done) }, 1000) { 0L }
        p.maybe(listOf(song("a")), 10)
        assertTrue("只新增 10 首不该回调", got.isEmpty())
    }

    @Test
    fun `时间没到不回调 时间到了才回调`() {
        val got = ArrayList<Int>()
        var now = 0L
        val p = PartialPublisher(collator(), { _, done, _ -> got.add(done) }, 5000) { now }
        p.maybe(listOf(song("a")), 200)
        assertEquals(listOf(200), got)
        // 立刻再来一批：数量够了但时间没到
        now = 100
        p.maybe(listOf(song("b")), 400)
        assertEquals(1, got.size)
        // 过了节流窗口
        now = 400
        p.maybe(listOf(song("c")), 600)
        assertEquals(2, got.size)
    }

    @Test
    fun `强制回调不看节流`() {
        val got = ArrayList<Int>()
        var now = 0L
        val p = PartialPublisher(collator(), { _, done, _ -> got.add(done) }, 5000) { now }
        p.maybe(listOf(song("a")), 200)
        p.maybe(listOf(song("b")), 210, force = true)
        assertEquals(listOf(200, 210), got)
    }

    @Test
    fun `反复排序结果稳定 且顺序与完整排序一致`() {
        val items = (1..200).map { song("曲目%03d".format(it)) }
        val p = PartialPublisher(collator(), { _, _, _ -> }, items.size) { 0L }
        val first = p.sorted(items)
        val second = p.sorted(items.reversed())
        assertEquals(first.map { it.name }, second.map { it.name })
        val expected = items.sortedWith(compareBy(collator()) { it.name })
        assertEquals(expected.map { it.name }, first.map { it.name })
    }
}
