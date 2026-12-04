package com.skyfire.piano

import com.skyfire.piano.data.CloudNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 流式曲名解析与旧 org.json `parseNames` 的逐条对齐。
 * 只有插件清单声明 `indexParser: "stream"` 时才走这条路径。
 */
class CloudNamesTest {

    private fun names(
        text: String,
        listPath: String,
        nameField: String = "",
        idField: String = "",
        suffix: String = "",
    ): List<String>? =
        CloudNames.parse(text, listPath, nameField, idField, suffix)?.names

    @Test
    fun `示例曲库 A 字符串数组补后缀并去重排序`() {
        val text = """
            {"code":1,"msg":"success","data":["晴天.txt","起风了.txt","晴天.txt","A.TXT"]}
        """.trimIndent()
        val r = CloudNames.parse(text, "data", "", "", ".txt")
        assertEquals(listOf("A.TXT", "晴天.txt", "起风了.txt"), r!!.names)
        assertEquals("1", r.scalars["code"])
        assertEquals("success", r.scalars["msg"])
    }

    @Test
    fun `对象项 name 拼 id 再补后缀`() {
        val text = """{"data":[{"name":"晴天","id":11},{"name":"起风了.txt","id":12}]}"""
        // name 先拼 #id，再补后缀 —— 和旧 itemName + parseNames 的顺序一致
        assertEquals(
            listOf("晴天 #11.txt", "起风了.txt #12.txt"),
            names(text, "data", idField = "id", suffix = ".txt"),
        )
    }

    @Test
    fun `示例曲库 C list 无后缀不过滤`() {
        val text = """{"code":1,"list":["Normal No More-Aurora酱","B"]}"""
        assertEquals(
            listOf("B", "Normal No More-Aurora酱"),
            names(text, "list"),
        )
    }

    @Test
    fun `根数组直接读且按后缀过滤`() {
        val text = """["a.txt","b.mp3","c.TXT"]"""
        assertEquals(listOf("a.txt", "c.TXT"), names(text, "data|list", suffix = ".txt"))
    }

    @Test
    fun `点路径 result list`() {
        val text = """{"result":{"list":["A.txt","B.txt"]}}"""
        assertEquals(listOf("A.txt", "B.txt"), names(text, "result.list", suffix = ".txt"))
    }

    @Test
    fun `字符串转义不破坏曲名`() {
        val text = """{"data":["a\"b.txt","c\\d.txt"]}"""
        assertEquals(listOf("a\"b.txt", "c\\d.txt"), names(text, "data"))
    }

    @Test
    fun `unicode 转义按字符还原`() {
        val text = """{"data":["\u6674\u5929.txt"]}"""
        assertEquals(listOf("晴天.txt"), names(text, "data"))
    }

    @Test
    fun `没有 nameField 时按候选键取名`() {
        val text = """{"data":[{"title":"T"},{"music_name":"M"},{"id":1},{"name":null}]}"""
        assertEquals(listOf("M.txt", "T.txt"), names(text, "data", suffix = ".txt"))
    }

    @Test
    fun `候选字段是 null 时继续看下一个`() {
        val text = """{"data":[{"name":null,"title":"T"}]}"""
        assertEquals(listOf("T.txt"), names(text, "data", suffix = ".txt"))
    }

    @Test
    fun `空数组返回空列表而不是 null`() {
        assertEquals(emptyList<String>(), names("""{"data":[]}""", "data"))
    }

    @Test
    fun `目标字段不是数组返回 null 走回退`() {
        assertNull(names("""{"data":{"list":["a.txt"]}}""", "data"))
    }

    @Test
    fun `目标字段不存在返回 null 走回退`() {
        assertNull(names("""{"code":1}""", "data"))
    }

    @Test
    fun `语法错误返回 null 走回退`() {
        assertNull(names("""{"data":["a.txt" """, "data"))
    }

    @Test
    fun `嵌套数组项被跳过 不误当曲名`() {
        val text = """{"data":[["x"],{"name":"ok"},null]}"""
        assertEquals(listOf("ok.txt"), names(text, "data", suffix = ".txt"))
    }

    @Test
    fun `布尔和数字项按字符串处理`() {
        val text = """{"data":[1,true]}"""
        assertEquals(listOf("1", "true"), names(text, "data"))
    }

    @Test
    fun `三千项数量与首尾正确`() {
        val arr = (0 until 3000).joinToString(",") { "\"曲目$it.txt\"" }
        val r = names("""{"data":[$arr]}""", "data", suffix = ".txt")!!
        assertEquals(3000, r.size)
        assertTrue(r.first().endsWith(".txt"))
        assertTrue(r.last().endsWith(".txt"))
    }
}
