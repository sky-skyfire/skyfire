package com.skyfire.piano.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自检规则回归：静态 Key 写进 headers 不能被误报「密钥未使用」；total/hasMore 不是分页开关。 */
class CloudPluginCheckTest {

    private fun warnings(json: String): List<String> {
        val plugin = CloudPluginStore.parse(json, "test", allowHttp = true)
        return CloudPluginCheck.validate(plugin)
            .filter { it.level == CloudPluginCheck.Level.WARN }
            .map { it.title }
    }

    private val base = """
        "id":"k","name":"K","api":"http","base":"https://cloud.example.com",
        "indexPath":"/api/list","songPath":"/api/song/{id}"
    """.trimIndent()

    @Test
    fun `key 在 headers 里不算未使用`() {
        val w = warnings("""{$base,"key":"secret","headers":{"X-Api-Key":"{key}"}}""")
        assertFalse("headers 里的 {key} 应被识别", "密钥未使用" in w)
    }

    @Test
    fun `key 完全没用到才提示`() {
        val w = warnings("""{$base,"key":"secret"}""")
        assertTrue("没有任何 {key} 时应提示", "密钥未使用" in w)
    }

    @Test
    fun `total 和 hasMore 单独出现不算分页`() {
        val w = warnings(
            """{$base,"indexTotalField":"data.total","indexHasMoreField":"data.has_more"}"""
        )
        assertFalse("total/hasMore 只是元数据", "分页未启用" in w)
    }

    @Test
    fun `声明多页但没有 page 参数仍要提示`() {
        val w = warnings("""{$base,"indexPages":2}""")
        assertTrue("indexPages>1 且无 indexPageParam", "分页未启用" in w)
    }
}
