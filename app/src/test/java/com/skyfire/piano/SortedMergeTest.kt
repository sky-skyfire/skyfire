package com.skyfire.piano

import com.skyfire.piano.data.mergeSorted
import org.junit.Assert.assertEquals
import org.junit.Test

/** 云曲库分页归并：结果必须和「合并后再 distinct+sorted」完全一致。 */
class SortedMergeTest {

    @Test
    fun `归并结果与全排一致`() {
        val a = listOf("a.txt#1", "c.txt#3", "e.txt#5")
        val b = listOf("b.txt#2", "c.txt#3", "f.txt#6")
        assertEquals((a + b).distinct().sorted(), mergeSorted(a, b))
    }

    @Test
    fun `空列表与重复项`() {
        assertEquals(listOf("x"), mergeSorted(emptyList(), listOf("x")))
        assertEquals(listOf("x"), mergeSorted(listOf("x"), emptyList()))
        assertEquals(listOf("x"), mergeSorted(listOf("x"), listOf("x")))
        assertEquals(emptyList<String>(), mergeSorted(emptyList(), emptyList()))
    }

    @Test
    fun `中文与大小写按自然序`() {
        val a = listOf("A.txt", "Sky.txt", "晴天.txt")
        val b = listOf("a.txt", "Ура.txt", "夏夜.txt")
        assertEquals((a + b).distinct().sorted(), mergeSorted(a, b))
    }
}
