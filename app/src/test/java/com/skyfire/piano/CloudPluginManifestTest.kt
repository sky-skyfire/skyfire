package com.skyfire.piano

import com.skyfire.piano.data.CloudPluginStore
import com.skyfire.piano.data.withGenericDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudPluginManifestTest {

    private val json = """
        {
          "id": "mycloud",
          "name": "我的云曲库",
          "api": "mycloud",
          "base": "https://cloud.example.com",
          "indexPath": "/api/list",
          "songPath": "/api/song",
          "searchHeaders": {"X-Time": "{timestampSec}", "X-Device": "{uuid}"},
          "searchParams": {"q": "{name}"},
          "searchMethod": "POST",
          "searchBody": "{\"q\":\"{name}\"}",
          "searchContentType": "application/json",
          "searchListPath": "data.list",
          "songNameParam": "filename",
          "songIdParam": "sid",
          "idPattern": "#([A-Za-z0-9]+)",
          "authScope": "all",
          "authValueTemplate": "Bearer {signature}",
          "indexAuthTemplate": "{path}{timestampSec}",
          "songAuthTemplate": "{name}{key}",
          "searchAuthTemplate": "{name}",
          "indexResponseCharset": "gbk",
          "songResponseCharset": "utf16le",
          "searchResponseCharset": "auto",
          "indexPageParam": "p",
          "indexLimitParam": "n",
          "indexStartPage": 2,
          "indexPageSize": 50,
          "indexVersionPath": "/api/version",
          "indexVersionField": "data.rev",
          "indexVersionHeaders": {"X-Index-Version": "1"},
          "indexVersionParams": {"t": "{timestampSec}"},
          "favoritesPath": "/api/favorites",
          "favoritesListPath": "data.items",
          "favoritesNameField": "title",
          "favoritesIdField": "id",
          "favoritesMethod": "POST",
          "favoritesBody": "{\"k\":\"{key}\"}",
          "favoritesContentType": "application/json",
          "favoritesResponseCharset": "gbk",
          "favoritesAuthTemplate": "{path}{timestampSec}",
          "favoritesSync": "list",
          "favoritesSyncPath": "/api/favorites/write",
          "favoritesSyncAddMethod": "POST",
          "favoritesSyncListMethod": "PUT",
          "favoritesSyncAddBody": "{\"add\":{favoriteJson}}",
          "favoritesSyncListBody": "{\"items\":{favorites}}",
          "favoritesSyncContentType": "application/json"
        }
    """.trimIndent()

    @Test
    fun `v1_2 请求字段能解析`() {
        val p = CloudPluginStore.parse(json, "mycloud", allowHttp = false)
        assertEquals("post", p.searchMethod)
        assertEquals("application/json", p.searchContentType)
        assertEquals("data.list", p.searchListPath)
        assertEquals("filename", p.songNameParam)
        assertEquals("sid", p.songIdParam)
        assertEquals("#([A-Za-z0-9]+)", p.idPattern)
        assertEquals("all", p.authScope)
        assertEquals("Bearer {signature}", p.authValueTemplate)
        assertEquals("{path}{timestampSec}", p.indexAuthTemplate)
        assertEquals("{name}{key}", p.songAuthTemplate)
        assertEquals("{name}", p.searchAuthTemplate)
        assertEquals("gbk", p.indexResponseCharset)
        assertEquals("utf16le", p.songResponseCharset)
        assertEquals("auto", p.searchResponseCharset)
        assertEquals("p", p.indexPageParam)
        assertEquals("n", p.indexLimitParam)
        assertEquals(2, p.indexStartPage)
        assertEquals(50, p.indexPageSize)
        assertEquals("{timestampSec}", p.searchHeaders["X-Time"])
        assertEquals("{uuid}", p.searchHeaders["X-Device"])
        assertEquals("{name}", p.searchParams["q"])
        assertEquals("{\"q\":\"{name}\"}", p.searchBody)
        assertEquals("/api/version", p.indexVersionPath)
        assertEquals("data.rev", p.indexVersionField)
        assertEquals("1", p.indexVersionHeaders["X-Index-Version"])
        assertEquals("/api/favorites", p.favoritesPath)
        assertEquals("data.items", p.favoritesListPath)
        assertEquals("title", p.favoritesNameField)
        assertEquals("id", p.favoritesIdField)
        assertEquals("post", p.favoritesMethod)
        assertEquals("application/json", p.favoritesContentType)
        assertEquals("gbk", p.favoritesResponseCharset)
        assertEquals("{path}{timestampSec}", p.favoritesAuthTemplate)
        assertEquals("list", p.favoritesSync)
        assertEquals("/api/favorites/write", p.favoritesSyncPath)
        assertEquals("post", p.favoritesSyncAddMethod)
        assertEquals("put", p.favoritesSyncListMethod)
        assertEquals("{\"add\":{favoriteJson}}", p.favoritesSyncAddBody)
        assertEquals("{\"items\":{favorites}}", p.favoritesSyncListBody)
        assertEquals("application/json", p.favoritesSyncContentType)
    }

    @Test
    fun `旧内置插件补成通用字段`() {
        val p = CloudPluginStore.parse(
            """{"id":"xiaoyu","name":"小鱼","api":"xiaoyu","base":"https://server.example.com"}""",
            "xiaoyu",
            allowHttp = false,
        )
        val g = p.withGenericDefaults()
        assertEquals("/api/v2/app/music/{id}/score", g.songPath)
        assertEquals("data", g.indexListPath)
        assertEquals("music_name", g.indexNameField)
        assertEquals("page", g.indexPageParam)
        assertEquals("obscure_search", g.searchParam)
        assertEquals("aes-128-ctr", g.scoreEncoding)
        assertEquals("v1:", g.scorePrefix)
        assertEquals("X-Auth-Signature", g.authName)
        assertEquals("all", g.authScope)
        assertEquals("1.7.8", g.clientVersion)
        assertTrue(g.scoreAllowPlain)
    }

    @Test
    fun `旧三花插件补齐签名和查询参数`() {
        val p = CloudPluginStore.parse(
            """{"id":"sanhua","api":"sanhua","base":"https://tqxaz.example.com","key":"secret"}""",
            "sanhua",
            allowHttp = false,
        )
        val g = p.withGenericDefaults()
        assertEquals("data|list", g.indexListPath)
        assertEquals(".txt", g.indexFileSuffix)
        assertEquals("{timestamp}", g.songParams["timestamp"])
        assertEquals("{nonce}", g.songParams["nonce"])
        assertEquals("{name}{key}{timestamp}{nonce}", g.songAuthTemplate)
        assertEquals("md5", g.authAlgorithm)
        assertEquals("signature", g.authName)
        assertEquals("query", g.authIn)
    }

    @Test
    fun `插件页面区分 http 和 https`() {
        val secure = CloudPluginStore.parse(
            """{"id":"h","api":"http","base":"https://cloud.example.com","indexPath":"/list","songPath":"/song"}""",
            "h",
        )
        assertEquals("HTTPS", secure.scheme)
        val plain = CloudPluginStore.parse(
            """{"id":"p","api":"http","base":"http://127.0.0.1:8765","indexPath":"/list","songPath":"/song"}""",
            "p",
            allowHttp = true,
        )
        assertEquals("HTTP", plain.scheme)
    }

    @Test
    fun `旧插件不写新字段时保持原行为`() {
        val p = CloudPluginStore.parse(
            """{"id":"old","api":"http","base":"https://cloud.example.com","indexPath":"/list","songPath":"/song"}""",
            "old",
            allowHttp = false,
        )
        assertEquals("song", p.authScope)
        assertEquals("{signature}", p.authValueTemplate)
        assertEquals("", p.indexPageParam)
        assertEquals(1, p.indexStartPage)
        assertTrue(p.searchHeaders.isEmpty())
        assertTrue(p.searchParams.isEmpty())
    }

    @Test
    fun `indexParser 默认 json，stream 保留，未知值回落`() {
        val base = """{"id":"x","api":"http","base":"https://cloud.example.com","indexPath":"/list","songPath":"/song"}"""
        fun parse(extra: String) =
            CloudPluginStore.parse(base.dropLast(1) + extra + "}", "x")

        assertEquals("json", parse("").indexParser)
        assertEquals("stream", parse(""","indexParser":"stream"""").indexParser)
        assertEquals("json", parse(""","indexParser":"whatever"""").indexParser)
        assertEquals("json", parse(""","indexParser":"JSON"""").indexParser)
    }
}
