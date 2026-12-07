package com.skyfire.piano

import com.skyfire.piano.data.CloudApi
import com.skyfire.piano.data.CloudHttpPolicy
import com.skyfire.piano.data.CloudPlugin
import com.skyfire.piano.data.CloudPluginStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * 用本地 socket 服务验证通用适配器真的按 manifest 发请求：
 * 分页、搜索 POST、自动 name/id 参数、分请求头和签名占位符。
 */
class CloudGenericRequestTest {

    private data class Captured(
        val path: String,
        val query: String?,
        val method: String,
        val headers: Map<String, String>,
        val body: String,
    )

    private lateinit var serverSocket: ServerSocket
    private lateinit var worker: Thread
    @Volatile private var running = true
    private val captured = CopyOnWriteArrayList<Captured>()

    @Before
    fun setUp() {
        serverSocket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        worker = thread(isDaemon = true, name = "mock-cloud") {
            while (running) {
                val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
                runCatching { handle(socket) }
            }
        }
    }

    @After
    fun tearDown() {
        running = false
        runCatching { serverSocket.close() }
        worker.interrupt()
        CloudHttpPolicy.allowHttp = false
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            val input = BufferedInputStream(s.getInputStream())
            val head = readUntil(input, "\r\n\r\n") ?: return
            val lines = head.split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty().split(" ")
            val target = requestLine.getOrNull(1).orEmpty()
            val method = requestLine.getOrNull(0).orEmpty()
            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "").ifBlank { null }
            val headers = LinkedHashMap<String, String>()
            lines.drop(1).forEach { line ->
                val i = line.indexOf(':')
                if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val bodyBytes = ByteArray(length)
            var off = 0
            while (off < length) {
                val n = input.read(bodyBytes, off, length - off)
                if (n <= 0) break
                off += n
            }
            val body = bodyBytes.copyOf(off).toString(StandardCharsets.UTF_8)
            captured += Captured(path, query, method, headers, body)
            val text = when (path) {
                "/list", "/search", "/favorites" -> """{"data":{"list":[{"name":"Foo","id":"abc123"}]}}"""
                "/version" -> """{"data":{"rev":"42"}}"""
                "/xy" -> """{"code":200,"data":[{"id":1,"music_name":"Alpha"}],"pagination":{"totalRecords":1}}"""
                "/san" -> """[{"bpm":120,"songNotes":[{"time":0,"key":"1Key0"}]}]"""
                "/song" -> """{"data":"[{\"bpm\":120,\"songNotes\":[{\"time\":0,\"key\":\"1Key0\"}]}]"}"""
                else -> "{}"
            }
            val bytes = text.toByteArray(StandardCharsets.UTF_8)
            val header = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n"
            s.getOutputStream().apply {
                write(header.toByteArray(StandardCharsets.US_ASCII))
                write(bytes)
                flush()
            }
        }
    }

    private fun readUntil(input: BufferedInputStream, end: String): String? {
        val out = ByteArrayOutputStream()
        var matched = 0
        val target = end.toByteArray(StandardCharsets.US_ASCII)
        while (true) {
            val b = input.read()
            if (b < 0) return null
            out.write(b)
            if (b.toByte() == target[matched]) {
                matched++
                if (matched == target.size) return out.toString(StandardCharsets.US_ASCII.name())
            } else {
                matched = if (b.toByte() == target[0]) 1 else 0
            }
            if (out.size() > 64 * 1024) return null
        }
    }

    private fun plugin(): CloudPlugin {
        val base = "http://127.0.0.1:${serverSocket.localPort}"
        val json = """
            {
              "id": "mock",
              "name": "Mock",
              "api": "mock",
              "base": "$base",
              "indexPath": "/list",
              "songPath": "/song",
              "indexListPath": "data.list",
              "indexNameField": "name",
              "indexIdField": "id",
              "indexPageParam": "page",
              "indexLimitParam": "limit",
              "indexStartPage": 2,
              "indexPageSize": 50,
              "searchParam": "q",
              "searchPath": "/search",
              "searchMethod": "POST",
              "searchBody": "{\"q\":\"{keyword}\"}",
              "searchContentType": "application/json",
              "searchListPath": "data.list",
              "indexVersionPath": "/version",
              "indexVersionField": "data.rev",
              "favoritesPath": "/favorites",
              "favoritesListPath": "data.list",
              "favoritesSync": "list",
              "favoritesSyncPath": "/favorites",
              "favoritesSyncAddMethod": "POST",
              "favoritesSyncListMethod": "PUT",
              "favoritesSyncAddBody": "{\"add\":{favoriteJson}}",
              "favoritesSyncListBody": "{\"items\":{favorites}}",
              "favoritesSyncContentType": "application/json",
              "indexHeaders": {"X-Index": "yes"},
              "searchHeaders": {"X-Search": "{timestampSec}"},
              "songNameParam": "file",
              "songIdParam": "sid",
              "idPattern": "#([A-Za-z0-9]+)",
              "authScope": "all",
              "authTemplate": "{name}{timestampSec}{key}",
              "authValueTemplate": "Bearer {signature}",
              "authIn": "header",
              "authName": "X-Sign",
              "songField": "data"
            }
        """.trimIndent()
        CloudHttpPolicy.allowHttp = true
        return CloudPluginStore.parse(json, "mock", allowHttp = true)
    }

    private fun api(p: CloudPlugin): CloudApi {
        val cls = Class.forName("com.skyfire.piano.data.GenericHttpCloudApi")
        val ctor = cls.getDeclaredConstructor(CloudPlugin::class.java).also { it.isAccessible = true }
        return ctor.newInstance(p) as CloudApi
    }

    @Test
    fun `索引分页和自定义索引头`() {
        val api = api(plugin())
        assertEquals(listOf("Foo #abc123"), api.list())
        val req = captured.single { it.path == "/list" }
        assertEquals("2", req.query?.let { q -> Regex("(?:^|&)page=([^&]+)").find(q)?.groupValues?.get(1) })
        assertEquals("50", req.query?.let { q -> Regex("(?:^|&)limit=([^&]+)").find(q)?.groupValues?.get(1) })
        assertEquals("yes", req.headers["x-index"])
        assertTrue(req.headers["x-sign"].orEmpty().startsWith("Bearer "))
        assertTrue(api.canLoadMore)
    }

    @Test
    fun `搜索使用独立 POST 方法、body、头和结果路径`() {
        val api = api(plugin())
        assertEquals(listOf("Foo #abc123"), api.search("love", 1, 20))
        val req = captured.single { it.path == "/search" }
        assertEquals("POST", req.method)
        assertEquals("{\"q\":\"love\"}", req.body)
        assertEquals("application/json", req.headers["content-type"])
        assertTrue(req.headers.containsKey("x-search"))
        assertTrue(req.query.orEmpty().contains("q=love"))
    }

    @Test
    fun `索引版本和云端收藏走插件声明的接口`() {
        val api = api(plugin())
        assertEquals("42", api.indexVersion())
        assertTrue(api.canRemoteFavorites)
        assertEquals(listOf("Foo #abc123"), api.remoteFavorites())
        assertTrue(captured.any { it.path == "/version" })
        assertTrue(captured.any { it.path == "/favorites" })
    }

    @Test
    fun `收藏列表按声明写回完整列表`() {
        val api = api(plugin())
        assertTrue(api.canSyncFavorites)
        assertTrue(
            api.syncFavorites(
                "Foo #abc123",
                true,
                setOf("Foo #abc123", "Bar #42"),
            ),
        )
        val req = captured.last { it.path == "/favorites" && it.method == "PUT" }
        assertEquals("""{"items":["42","abc123"]}""", req.body)
        assertEquals("application/json", req.headers["content-type"])
    }

    @Test
    fun `收藏新增只发新加项，取消时发完整列表`() {
        val api = api(plugin().copy(favoritesSync = "add"))
        assertTrue(api.canSyncFavorites)
        assertTrue(api.syncFavorites("Foo #abc123", true, setOf("Foo #abc123")))
        val addReq = captured.last { it.path == "/favorites" && it.method == "POST" }
        assertEquals("""{"add":"abc123"}""", addReq.body)
        assertTrue(api.syncFavorites("Foo #abc123", false, setOf("Foo #abc123")))
        val removeReq = captured.last { it.path == "/favorites" && it.method == "PUT" }
        assertEquals("""{"items":["abc123"]}""", removeReq.body)
    }

    @Test
    fun `手动上传完整收藏列表不受 add 模式限制`() {
        val api = api(plugin().copy(favoritesSync = "add"))
        assertTrue(api.syncFavoritesList(setOf("Foo #abc123", "Bar #42")))
        val req = captured.last { it.path == "/favorites" && it.method == "PUT" }
        assertEquals("""{"items":["42","abc123"]}""", req.body)
        assertEquals("application/json", req.headers["content-type"])
    }

    @Test
    fun `通用引擎支持对象列表、文件后缀、分页和查询签名`() {
        val base = "http://127.0.0.1:${serverSocket.localPort}"
        val json = """
            {
              "id": "xy",
              "name": "XY",
              "api": "http",
              "base": "$base",
              "key": "secret",
              "integrity": "abc",
              "clientVersion": "1.7.8",
              "indexPath": "/xy",
              "indexListPath": "data",
              "indexNameField": "music_name",
              "indexIdField": "id",
              "indexFileSuffix": ".txt",
              "songPath": "/song",
              "indexCodeField": "code",
              "indexCodeValues": "200",
              "indexPageParam": "page",
              "indexLimitParam": "limit",
              "indexPageSize": 200,
              "indexPages": 2,
              "authTemplate": "GET&{path}&{query}&&{timestampSec}&{nonce}&{integrity}&{clientVersion}",
              "authAlgorithm": "hmac-sha256",
              "authIn": "header",
              "authName": "X-Auth-Signature",
              "authScope": "all",
              "headers": {
                "X-Auth-Timestamp": "{timestampSec}",
                "X-Auth-Nonce": "{nonce}",
                "X-App-Integrity": "{integrity}",
                "X-Client-Version": "{clientVersion}"
              }
            }
        """.trimIndent()
        CloudHttpPolicy.allowHttp = true
        val p = CloudPluginStore.parse(json, "xy", allowHttp = true)
        val api = api(p)
        assertEquals(listOf("Alpha #1.txt"), api.list())

        val requests = captured.filter { it.path == "/xy" }
        assertEquals(2, requests.size)
        requests.forEach { req ->
            val q = req.query.orEmpty().split('&').filter { it.isNotBlank() }
                .map { it.substringBefore('=') to it.substringAfter('=') }
                .sortedBy { it.first }
                .joinToString("&") { "${it.first}=${it.second}" }
            val canonical = "GET&/xy&$q&&${req.headers["x-auth-timestamp"]}&" +
                "${req.headers["x-auth-nonce"]}&abc&1.7.8"
            val mac = javax.crypto.Mac.getInstance("HmacSHA256")
            mac.init(javax.crypto.spec.SecretKeySpec("secret".toByteArray(), "HmacSHA256"))
            val expected = mac.doFinal(canonical.toByteArray()).joinToString("") { "%02x".format(it) }
            assertEquals(expected, req.headers["x-auth-signature"])
        }
    }

    @Test
    fun `通用引擎支持三花式 md5 查询签名`() {
        val base = "http://127.0.0.1:${serverSocket.localPort}"
        val json = """
            {
              "id": "san",
              "name": "SAN",
              "api": "http",
              "base": "$base",
              "key": "san-key",
              "indexPath": "/list",
              "songPath": "/san",
              "songParams": {"name": "{name}", "timestamp": "{timestamp}", "nonce": "{nonce}"},
              "songAuthTemplate": "{name}{key}{timestamp}{nonce}",
              "authAlgorithm": "md5",
              "authIn": "query",
              "authName": "signature",
              "authScope": "song"
            }
        """.trimIndent()
        CloudHttpPolicy.allowHttp = true
        val p = CloudPluginStore.parse(json, "san", allowHttp = true)
        val api = api(p)
        assertTrue(api.fetch("Foo.txt").contains("songNotes"))
        val req = captured.single { it.path == "/san" }
        val q = req.query.orEmpty().split('&').map { it.substringBefore('=') to it.substringAfter('=') }.toMap()
        val expected = java.security.MessageDigest.getInstance("MD5")
            .digest(("Foo.txt" + "san-key" + q["timestamp"] + q["nonce"]).toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, q["signature"])
    }

    @Test
    fun `取谱自动带 songNameParam 和 songIdParam`() {
        val api = api(plugin())
        val song = api.fetch("Foo #abc123")
        assertTrue(song.contains("songNotes"))
        val req = captured.single { it.path == "/song" }
        assertTrue(req.query.orEmpty().contains("file=Foo+%23abc123") || req.query.orEmpty().contains("file=Foo%20%23abc123"))
        assertTrue(req.query.orEmpty().contains("sid=abc123"))
    }
}
