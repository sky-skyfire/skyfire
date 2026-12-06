package com.skyfire.piano

import com.skyfire.piano.data.CloudSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CloudSearchTest {

    private val names = listOf(
        "起风了 #1001",
        "Love Story #1002",
        "LOVE STORY #1003",
        "小星星 #1004",
        "晴天.txt #1005",
        "a #1006",
    )

    private fun legacy(raw: String): List<String> {
        val q = raw.trim()
        return if (q.isEmpty()) names else names.filter { it.contains(q, ignoreCase = true) }
    }

    @Test
    fun `和原来的 ignoreCase 过滤结果一致`() {
        val fold = CloudSearch.fold(names)
        for (q in listOf("起风", "love", "LOVE", "小星星", "a", "A", "#100", "晴天", "  ")) {
            assertEquals("q=$q", legacy(q), CloudSearch.filter(names, fold, q))
        }
    }

    @Test
    fun `空关键词原样返回同一个列表`() {
        val fold = CloudSearch.fold(names)
        assertSame(names, CloudSearch.filter(names, fold, ""))
    }

    @Test
    fun `折表还没跟上时回退慢路径`() {
        assertEquals(legacy("love"), CloudSearch.filter(names, emptyList(), "love"))
    }
}
