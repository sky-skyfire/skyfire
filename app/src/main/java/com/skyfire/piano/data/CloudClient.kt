package com.skyfire.piano.data

import android.content.Context
import com.skyfire.piano.core.Logx
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Random

/**
 * 云曲库客户端。
 *
 * 统一走声明式通用引擎：路径、响应字段、签名模板、分页、谱面编码都由插件
 * manifest 声明；旧版 chumeng/sanhua/xiaoyu 插件由 withGenericDefaults() 补齐字段。
 * 所有网络调用都在 Dispatchers.IO 上发生，这里不碰 UI。
 */
class CloudException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 插件密钥校验结果。
 *
 * 安装/改密钥时拿插件声明的服务器实际请求一次：401/403 视为密钥不匹配（Rejected，
 * 禁止保存）；网络不通/超时/其它错误视为「暂时无法验证」（Unreachable，允许保存但
 * 标记未验证）；插件根本没在请求里用 `{key}` 时是 NotUsed。
 */
sealed class KeyCheck {
    val canSave: Boolean get() = this !is Rejected
    data object NoKey : KeyCheck()
    data class Verified(val via: String) : KeyCheck()
    data class NotUsed(val message: String) : KeyCheck()
    data class Rejected(val message: String) : KeyCheck()
    data class Unreachable(val message: String) : KeyCheck()
}

/**
 * 把解密后的字节转成谱面文本。
 *
 * 默认 `utf8` 与旧版完全一致；`auto` 用于同一曲库里 UTF-8/UTF-16LE 混排：
 * 先跳过损坏的 BOM/替换字符，定位到 JSON 的 `{` / `[`，再看下一个字节是否为 0
 * 判断 UTF-16LE；UTF-16BE 则表现为 `0 + {`。插件自己传 [charset]，宿主不写死。
 */
internal fun decodeScoreText(bytes: ByteArray, charset: String): String {
    val name = charset.trim().lowercase().replace("_", "-")
    when (name) {
        "auto" -> return decodeAutoText(bytes)
        "utf16", "utf-16", "utf16le", "utf-16le" -> return String(bytes, Charsets.UTF_16LE)
        "utf16be", "utf-16be" -> return String(bytes, Charsets.UTF_16BE)
        "gbk", "gb18030" -> return runCatching { String(bytes, charset("GBK")) }.getOrElse { String(bytes, Charsets.UTF_8) }
        "utf8", "utf-8", "" -> return String(bytes, Charsets.UTF_8)
        else -> return runCatching { String(bytes, charset(name)) }.getOrElse { String(bytes, Charsets.UTF_8) }
    }
}

private fun decodeAutoText(bytes: ByteArray): String {
    if (bytes.isEmpty()) return ""
    if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
        return String(bytes.copyOfRange(3, bytes.size), Charsets.UTF_8)
    }
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
        return String(bytes.copyOfRange(2, bytes.size), Charsets.UTF_16LE)
    }
    if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
        return String(bytes.copyOfRange(2, bytes.size), Charsets.UTF_16BE)
    }
    var start = 0
    while (start < bytes.size && bytes[start] != '{'.code.toByte() && bytes[start] != '['.code.toByte()) {
        start++
    }
    if (start >= bytes.size) return String(bytes, Charsets.UTF_8)
    // UTF-16BE 的 JSON 开头是 00 7B / 00 5B，扫描会先命中后面的 { / [；
    // 把前面的 00 一起保留，才能让下面的 BE/LE 判断不误判。
    val be = start > 0 && bytes[start - 1] == 0.toByte()
    if (be) start--
    val sliced = bytes.copyOfRange(start, bytes.size)
    val utf16le = sliced.size >= 2 && sliced[1] == 0.toByte()
    val utf16be = sliced.size >= 2 && sliced[0] == 0.toByte() && sliced[1] != 0.toByte()
    return when {
        utf16le -> String(sliced, Charsets.UTF_16LE)
        utf16be -> String(sliced, Charsets.UTF_16BE)
        else -> String(sliced, Charsets.UTF_8)
    }
}

interface CloudApi {
    /**
     * 读取索引。分页型插件每拿到一页就回调一次 [onProgress]，
     * 界面可以先把第一页亮出来，不必等整库下载完。
     */
    fun list(onProgress: ((List<String>) -> Unit)? = null): List<String>
    fun fetch(name: String): String

    /** 分页型曲库是否还能继续加载；不支持分页的适配器保持 false。 */
    val canLoadMore: Boolean get() = false

    /** 加载下一页，返回新增的曲名（含列表项里用于回查的 id）；没有更多返回空。 */
    fun loadMore(): List<String> = emptyList()

    /** 是否支持服务端搜索；不支持时由界面做本地过滤。 */
    val canSearch: Boolean get() = false

    /** 服务端搜索，返回曲名列表（包含 `#id`）；不支持返回空。 */
    fun search(keyword: String, page: Int = 1, limit: Int = 200): List<String> = emptyList()

    /**
     * 可选索引版本；null 表示插件没有声明版本接口。
     * 只有版本和本地缓存不同才重新拉完整索引。
     */
    fun indexVersion(): String? = null

    /** 用插件声明的服务器验证一次密钥；默认不校验（没有密钥用途）。 */
    fun probeKey(): KeyCheck = KeyCheck.NoKey

    /** 插件是否声明了云端收藏接口。 */
    val canRemoteFavorites: Boolean get() = false

    /** 读取插件声明的云端收藏；不支持返回空。 */
    fun remoteFavorites(): List<String> = emptyList()

    /** 插件是否声明了收藏写回（favoritesSync）。 */
    val canSyncFavorites: Boolean get() = false

    /**
     * 把用户新加的收藏或完整收藏列表写回插件声明的接口。
     * add 模式只在新加时发送一条；list 模式在每次收藏变化后发送完整列表。
     * 没有声明或当前变化不需要发送时返回 false；网络错误由调用方处理。
     */
    fun syncFavorites(name: String, added: Boolean, all: Set<String>): Boolean = false

    /**
     * 手动上传当前插件的完整收藏列表；add 模式也可以用它做一次全量同步。
     * 没有声明或写入失败时返回 false；网络错误由调用方处理。
     */
    fun syncFavoritesList(all: Set<String>): Boolean = false
}

object CloudApis {
    /** 所有云曲库统一走声明式通用引擎；旧插件的缺省字段由 withGenericDefaults() 补齐。 */
    fun forPlugin(plugin: CloudPlugin): CloudApi = GenericHttpCloudApi(plugin.withGenericDefaults())
}

private abstract class BaseCloudApi(protected val plugin: CloudPlugin) : CloudApi {

    enum class Kind { INDEX, SONG, OTHER }

    protected fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        kind: Kind = Kind.OTHER,
        follow: Boolean = plugin.followRedirects,
    ): String = request(url, "GET", null, null, headers, kind, follow)

    protected fun request(
        url: String,
        method: String,
        body: String?,
        contentType: String?,
        headers: Map<String, String> = emptyMap(),
        kind: Kind = Kind.OTHER,
        follow: Boolean = plugin.followRedirects,
        responseCharset: String = "utf8",
        allowEmpty: Boolean = false,
    ): String {
        CloudHttpPolicy.ensure(plugin)
        var attempt = 0
        while (true) {
            try {
                return execute(url, method, body, contentType, headers, kind, follow, responseCharset, allowEmpty)
            } catch (e: CloudException) {
                val message = e.message.orEmpty()
                val status = Regex("HTTP (\\d{3})").find(message)?.groupValues?.get(1)?.toIntOrNull()
                val retryable = status == 429 || (status != null && status in 500..599)
                if (!retryable || attempt >= plugin.retryCount) throw e
                val base = plugin.retryDelayMs
                val wait = when (plugin.retryBackoff) {
                    "linear" -> base * (attempt + 1)
                    "quadratic" -> base * (attempt + 1) * (attempt + 1)
                    else -> base
                }
                if (wait > 0) Thread.sleep(wait)
                attempt++
            }
        }
    }

    private fun execute(
        url: String,
        method: String,
        body: String?,
        contentType: String?,
        headers: Map<String, String>,
        kind: Kind,
        follow: Boolean,
        responseCharset: String,
        allowEmpty: Boolean = false,
    ): String {
        val requestHeaders = LinkedHashMap<String, String>()
        requestHeaders.putAll(plugin.headers)
        when (kind) {
            Kind.INDEX -> requestHeaders.putAll(plugin.indexHeaders)
            Kind.SONG -> requestHeaders.putAll(plugin.songHeaders)
            Kind.OTHER -> Unit
        }
        requestHeaders.putAll(headers)
        // 曲库索引是几十万到上百万字的 JSON，服务器普遍支持 gzip：初梦 820KB→315KB、
        // 三花 1.06MB→257KB（curl 实测）。插件自己在 manifest 里声明了 Accept-Encoding
        // 的（初梦写了 identity）以插件为准，不覆盖。
        if (requestHeaders.keys.none { it.equals("Accept-Encoding", ignoreCase = true) }) {
            requestHeaders["Accept-Encoding"] = "gzip"
        }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = plugin.connectTimeoutMs
            readTimeout = plugin.readTimeoutMs
            requestMethod = method.uppercase()
            instanceFollowRedirects = follow
            setRequestProperty("User-Agent", plugin.userAgent)
            requestHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                if (!contentType.isNullOrBlank()) setRequestProperty("Content-Type", contentType)
            }
        }
        // 可选自签 CA：按插件配置，只影响云曲库、只对匹配的 host 生效
        CloudTls.applyIfHttps(conn, url, plugin)
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val encoding = conn.getHeaderField("Content-Encoding")
            val bodyBytes = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { raw ->
                // 解压 + 上限都在 HttpBody 里（按解压后的字节数算，压缩炸弹挡住）
                HttpBody.read(raw, encoding)
            } ?: ByteArray(0)
            val bodyText = decodeScoreText(bodyBytes, responseCharset)
            if (code !in 200..299) {
                if (code == 403 && plugin.forbiddenHint.isNotBlank()) {
                    throw CloudException(plugin.forbiddenHint)
                }
                throw CloudException("HTTP $code：${bodyText.take(120)}")
            }
            if (bodyText.isBlank() && !allowEmpty) throw CloudException("服务器返回空内容")
            return bodyText
        } finally {
            conn.disconnect()
        }
    }

    protected fun resolve(path: String): String = plugin.base.trimEnd('/') + path
}

/**
 * 通用声明式 HTTP 适配器。
 *
 * 让新增云曲库不必等应用发版：插件只声明路径、响应字段路径、请求方法/参数、
 * 可选签名和可选谱面编码。所有 api 都走这里，不再有内置适配器或白名单。
 */
private class GenericHttpCloudApi(plugin: CloudPlugin) : BaseCloudApi(plugin) {

    private data class Built(
        val url: String,
        val headers: Map<String, String>,
        val method: String,
        val body: String?,
        val contentType: String?,
    )

    private enum class ReqKind { INDEX, SONG, SEARCH, VERSION, FAVORITES }

    private var indexLoaded = false
    private var indexPage = plugin.indexStartPage
    private var indexNoMore = false
    private var indexTotal: Int? = null
    private val indexSeen = LinkedHashSet<String>()

    override fun list(onProgress: ((List<String>) -> Unit)?): List<String> {
        indexSeen.clear()
        indexPage = plugin.indexStartPage
        indexNoMore = false
        indexTotal = null
        indexLoaded = true
        val pages = plugin.indexPages.coerceIn(1, 200)
        for (i in 0 until pages) {
            if (indexNoMore) break
            val added = loadIndexPage(indexPage)
            indexPage++
            if (added.isEmpty()) indexNoMore = true
            // 每页都回调整理后的列表；第一页先到就先显示，后面的页继续补。
            onProgress?.invoke(indexSeen.toList().sorted())
            if (i + 1 < pages && !indexNoMore && plugin.indexPageDelayMs > 0) {
                Thread.sleep(plugin.indexPageDelayMs)
            }
        }
        return indexSeen.toList().sorted()
    }

    override val canLoadMore: Boolean
        get() = indexLoaded && !indexNoMore && plugin.indexPageParam.isNotBlank()

    override fun loadMore(): List<String> {
        if (!canLoadMore) return emptyList()
        val added = ArrayList<String>()
        var tries = 0
        while (tries < 2 && canLoadMore && added.isEmpty()) {
            val pageAdded = loadIndexPage(indexPage)
            indexPage++
            if (pageAdded.isEmpty()) indexNoMore = true
            added.addAll(pageAdded)
            tries++
            if (tries < 2 && !indexNoMore && added.isEmpty() && plugin.indexPageDelayMs > 0) {
                Thread.sleep(plugin.indexPageDelayMs)
            }
        }
        return added.distinct().sorted()
    }

    private fun loadIndexPage(page: Int): List<String> {
        val req = build(plugin.indexPath, null, plugin.indexParams, kind = ReqKind.INDEX, page = page)
        val text = request(
            req.url, req.method, req.body, req.contentType,
            headers = req.headers, kind = Kind.INDEX, follow = plugin.followRedirects,
            responseCharset = plugin.indexResponseCharset,
        )
        val streamed = parseNamesStreamed(text, plugin.indexListPath)
        if (streamed != null) {
            checkCodeMap(streamed.scalars, plugin.indexCodeField, plugin.indexCodeValues, "索引")
            val added = streamed.names.filter { indexSeen.add(it) }
            applyIndexMeta(
                streamed.scalars[plugin.indexTotalField],
                streamed.scalars[plugin.indexHasMoreField],
            )
            // JVM 单测里 Logx 用到 Android SystemClock，日志不该影响解析结果
            runCatching { Logx.log("云曲库", "index page=$page 解析 ${streamed.names.size} 首（流式）") }
            return added
        }
        val root = parseRoot(text)
        checkCode(root, plugin.indexCodeField, plugin.indexCodeValues, "索引")
        val pageNames = parseNames(root, plugin.indexListPath)
        val added = pageNames.filter { indexSeen.add(it) }
        if (plugin.indexTotalField.isNotBlank()) {
            val total = navigate(root, plugin.indexTotalField)?.toString()?.toIntOrNull()
            if (total != null) indexTotal = total
        }
        if (plugin.indexHasMoreField.isNotBlank()) {
            val more = navigate(root, plugin.indexHasMoreField)?.toString()?.lowercase()
            if (more == "false" || more == "0" || more == "no") indexNoMore = true
        }
        if (indexTotal != null && indexSeen.size >= indexTotal!!) indexNoMore = true
        return added
    }

    override fun fetch(name: String): String {
        val req = build(plugin.songPath, name, plugin.songParams, kind = ReqKind.SONG)
        val text = request(
            req.url, req.method, req.body, req.contentType,
            headers = req.headers, kind = Kind.SONG, follow = plugin.followRedirects,
            responseCharset = plugin.songResponseCharset,
        )
        val root = parseRoot(text)
        checkCode(root, plugin.songCodeField, plugin.songCodeValues, "取谱")
        val raw = if (plugin.songField.isBlank()) {
            text
        } else {
            when (val v = navigate(root, plugin.songField)) {
                null -> throw CloudException("响应里没有字段「${plugin.songField}」")
                is String -> v
                else -> v.toString()
            }
        }
        val decoded = decodeScore(raw)
        validateSong(decoded, name)
        return decoded
    }

    override val canSearch: Boolean
        get() = plugin.searchParam.isNotBlank()

    override fun search(keyword: String, page: Int, limit: Int): List<String> {
        if (!canSearch || keyword.trim().isEmpty()) return emptyList()
        val extra = LinkedHashMap<String, String>()
        extra[plugin.searchParam] = keyword.trim()
        if (plugin.searchPageParam.isNotBlank()) extra[plugin.searchPageParam] = page.coerceAtLeast(1).toString()
        if (plugin.searchLimitParam.isNotBlank()) extra[plugin.searchLimitParam] = limit.coerceIn(1, 200).toString()
        val searchParams = LinkedHashMap<String, String>().apply {
            putAll(plugin.indexParams)
            putAll(plugin.searchParams)
        }
        val req = build(
            plugin.searchPath.ifBlank { plugin.indexPath }, null, searchParams,
            extraQuery = extra, kind = ReqKind.SEARCH, page = page,
            extraVars = mapOf("keyword" to keyword.trim(), "query" to keyword.trim()),
        )
        val text = request(
            req.url, req.method, req.body, req.contentType,
            headers = req.headers, kind = Kind.INDEX, follow = plugin.followRedirects,
            responseCharset = plugin.searchResponseCharset,
        )
        val streamed = parseNamesStreamed(text, plugin.searchListPath.ifBlank { plugin.indexListPath })
        if (streamed != null) {
            checkCodeMap(streamed.scalars, plugin.indexCodeField, plugin.indexCodeValues, "搜索")
            return streamed.names
        }
        val root = parseRoot(text)
        checkCode(root, plugin.indexCodeField, plugin.indexCodeValues, "搜索")
        return parseNames(
            root,
            plugin.searchListPath.ifBlank { plugin.indexListPath },
        )
    }

    override fun indexVersion(): String? {
        if (plugin.indexVersionPath.isBlank()) return null
        val req = build(
            plugin.indexVersionPath,
            null,
            plugin.indexVersionParams,
            kind = ReqKind.VERSION,
        )
        val text = request(
            req.url, req.method, req.body, req.contentType,
            headers = req.headers, kind = Kind.OTHER, follow = plugin.followRedirects,
            responseCharset = plugin.indexResponseCharset,
        ).trim().removePrefix("\uFEFF")
        val root = runCatching { parseRoot(text) }.getOrNull()
        val value = if (plugin.indexVersionField.isBlank()) {
            when (root) {
                is String -> root
                is Number -> root.toString()
                null -> text
                else -> text
            }
        } else {
            navigate(root, plugin.indexVersionField)?.toString()
        }
        return value?.trim()?.ifBlank { null }
    }

    override val canRemoteFavorites: Boolean
        get() = plugin.favoritesPath.isNotBlank()

    /**
     * 用插件声明的真实接口验证密钥：优先版本接口，其次索引；只有取谱接口用 key 时
     * 才多拉一次第一首。401/403 视为密钥不匹配，其余失败只是「暂时验证不了」。
     */
    override fun probeKey(): KeyCheck {
        if (plugin.key.isBlank()) return KeyCheck.NoKey
        val versionUses = plugin.indexVersionPath.isNotBlank() && requestUsesKey(ReqKind.VERSION)
        val indexUses = requestUsesKey(ReqKind.INDEX)
        val searchUses = plugin.searchPath.isNotBlank() && requestUsesKey(ReqKind.SEARCH)
        val songUses = requestUsesKey(ReqKind.SONG)
        if (!versionUses && !indexUses && !searchUses && !songUses) {
            return KeyCheck.NotUsed("插件没有在请求里使用 {key}")
        }
        return try {
            when {
                versionUses -> {
                    indexVersion()
                    KeyCheck.Verified("版本接口")
                }
                indexUses -> {
                    list()
                    KeyCheck.Verified("索引接口")
                }
                searchUses -> {
                    search("a", 1, 5)
                    KeyCheck.Verified("搜索接口")
                }
                else -> {
                    val first = list().firstOrNull()
                        ?: return KeyCheck.Unreachable("索引为空，无法校验取谱密钥")
                    fetch(first)
                    KeyCheck.Verified("取谱接口")
                }
            }
        } catch (e: CloudException) {
            classifyKeyError(e)
        } catch (e: Exception) {
            KeyCheck.Unreachable(e.message ?: e.javaClass.simpleName)
        }
    }

    /** 这个请求的签名 / 头 / 参数 / body 会不会用到 {key}。 */
    private fun requestUsesKey(kind: ReqKind): Boolean {
        if (plugin.authAlgorithm.equals("hmac-sha256", true) && authTemplateFor(kind).isNotBlank()) return true
        if (authTemplateFor(kind).contains("{key}", ignoreCase = true)) return true
        fun hit(m: Map<String, String>) = m.any { (k, v) ->
            k.contains("{key}", ignoreCase = true) || v.contains("{key}", ignoreCase = true)
        }
        val headers = plugin.headers + when (kind) {
            ReqKind.INDEX -> plugin.indexHeaders
            ReqKind.SONG -> plugin.songHeaders
            ReqKind.SEARCH -> plugin.searchHeaders
            ReqKind.VERSION -> plugin.indexVersionHeaders
            ReqKind.FAVORITES -> plugin.favoritesHeaders
        }
        val params = plugin.extraParams + when (kind) {
            ReqKind.INDEX -> plugin.indexParams
            ReqKind.SONG -> plugin.songParams
            ReqKind.SEARCH -> plugin.searchParams
            ReqKind.VERSION -> plugin.indexVersionParams
            ReqKind.FAVORITES -> plugin.favoritesParams
        }
        val body = when (kind) {
            ReqKind.INDEX -> plugin.indexBody
            ReqKind.SONG -> plugin.songBody
            ReqKind.SEARCH -> plugin.searchBody
            ReqKind.VERSION -> ""
            ReqKind.FAVORITES -> plugin.favoritesBody
        }
        return hit(headers) || hit(params) || body.contains("{key}", ignoreCase = true)
    }

    private fun classifyKeyError(e: CloudException): KeyCheck {
        val msg = e.message.orEmpty()
        val http = Regex("HTTP (\\d{3})").find(msg)?.groupValues?.get(1)?.toIntOrNull()
        // 有的服务器不用 HTTP 状态码，而是在业务码里回 401/403（例如「code=401：签名无效」）
        val code = Regex("code=(\\d{3})").find(msg)?.groupValues?.get(1)?.toIntOrNull()
        val authHint = listOf(
            "签名无效", "签名错误", "签名不匹配", "鉴权失败", "未授权",
            "invalid signature", "unauthorized", "auth failed",
        ).any { msg.contains(it, ignoreCase = true) }
        return if (http == 401 || http == 403 || code == 401 || code == 403 || authHint) {
            KeyCheck.Rejected(msg)
        } else {
            KeyCheck.Unreachable(msg.ifBlank { "请求失败" })
        }
    }

    override fun remoteFavorites(): List<String> {
        if (!canRemoteFavorites) return emptyList()
        val req = build(
            plugin.favoritesPath,
            null,
            plugin.favoritesParams,
            kind = ReqKind.FAVORITES,
        )
        val text = request(
            req.url, req.method, req.body, req.contentType,
            headers = req.headers, kind = Kind.OTHER, follow = plugin.followRedirects,
            responseCharset = plugin.favoritesResponseCharset,
        )
        val listPath = plugin.favoritesListPath.ifBlank { plugin.indexListPath }
        val nameField = plugin.favoritesNameField.ifBlank { plugin.indexNameField }
        val idField = plugin.favoritesIdField.ifBlank { plugin.indexIdField }
        val streamed = parseNamesStreamed(text, listPath, nameField, idField)
        if (streamed != null) return streamed.names
        return parseNames(
            parseRoot(text),
            listPath,
            nameField,
            idField,
        )
    }

    override val canSyncFavorites: Boolean
        get() = plugin.favoritesSync.isNotBlank() && syncPath().isNotBlank()

    /**
     * 插件声明 favoritesSync 后，把收藏变化写回服务器：
     * - add：仅在新加收藏时发一条，请求体默认 {"add":{favoriteJson}}；
     * - list：每次收藏变化后发完整列表，请求体默认 {"items":{favorites}}。
     *
     * {favorite} 是去掉显示后缀的原始 token，{favoriteJson} 是 JSON 字符串，
     * {favorites} 是 token 的 JSON 数组；列表会去重排序，避免服务器端顺序抖动。
     */
    override fun syncFavorites(name: String, added: Boolean, all: Set<String>): Boolean {
        if (!canSyncFavorites) return false
        val listMode = plugin.favoritesSync.equals("list", ignoreCase = true)
        // add 模式取消收藏时也发一次完整列表，服务器才能把这一项删掉；
        // 手动上传按钮也走 syncFavoritesList()，不受 add/list 模式限制。
        if (listMode || !added) return syncFavoritesList(all)
        val token = favoriteToken(name)
        if (token.isBlank()) return false
        val vars = mapOf(
            "favorite" to token,
            "favoriteJson" to jsonString(token),
        )
        val template = plugin.favoritesSyncAddBody.ifBlank { """{"add":{favoriteJson}}""" }
        val req = build(
            path = syncPath(),
            name = name,
            params = plugin.favoritesParams,
            kind = ReqKind.FAVORITES,
            extraVars = vars,
            methodOverride = plugin.favoritesSyncAddMethod,
            bodyTemplateOverride = template,
            contentTypeOverride = plugin.favoritesSyncContentType
                .ifBlank { "application/json" },
        )
        request(
            req.url, req.method, req.body, req.contentType,
            headers = req.headers, kind = Kind.OTHER, follow = plugin.followRedirects,
            responseCharset = plugin.favoritesResponseCharset, allowEmpty = true,
        )
        return true
    }

    override fun syncFavoritesList(all: Set<String>): Boolean {
        if (!canSyncFavorites) return false
        val tokens = all.asSequence()
            .map(::favoriteToken)
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .toList()
        val vars = mapOf(
            "favorites" to tokens.joinToString(",", "[", "]") { jsonString(it) },
        )
        val template = plugin.favoritesSyncListBody.ifBlank { """{"items":{favorites}}""" }
        val req = build(
            path = syncPath(),
            name = null,
            params = plugin.favoritesParams,
            kind = ReqKind.FAVORITES,
            extraVars = vars,
            methodOverride = plugin.favoritesSyncListMethod,
            bodyTemplateOverride = template,
            contentTypeOverride = plugin.favoritesSyncContentType
                .ifBlank { "application/json" },
        )
        request(
            req.url, req.method, req.body, req.contentType,
            headers = req.headers, kind = Kind.OTHER, follow = plugin.followRedirects,
            responseCharset = plugin.favoritesResponseCharset, allowEmpty = true,
        )
        return true
    }

    private fun syncPath(): String = plugin.favoritesSyncPath.ifBlank { plugin.favoritesPath }

    /**
     * 云端收藏显示名通常形如「曲名 #123」；服务端按 id 或完整曲名匹配，
     * 因此优先取 idPattern 的捕获组，否则去掉后缀、扩展名后按曲名发送。
     */
    private fun favoriteToken(raw: String): String {
        val name = raw.trim()
        if (name.isBlank()) return ""
        val idRegex = runCatching { Regex(plugin.idPattern.ifBlank { "#(\\d+)" }) }
            .getOrElse { Regex("#(\\d+)") }
        val id = idRegex.find(name)?.groupValues?.getOrNull(1)?.trim()
        if (!id.isNullOrBlank()) return id
        return name.substringBeforeLast('.', name)
            .replace(Regex("""\s+#[^#\s]+\s*$"""), "")
            .trim()
            .ifBlank { name }
    }

    private fun jsonString(value: String): String = buildString {
        append('"')
        value.forEach { c ->
            when (c.code) {
                34, 92 -> append(c)
                10 -> { append(92.toChar()); append('n') }
                13 -> { append(92.toChar()); append('r') }
                9 -> { append(92.toChar()); append('t') }
                in 0..31 -> {
                    append(92.toChar()); append('u')
                    append(c.code.toString(16).padStart(4, '0'))
                }
                else -> append(c)
            }
        }
        append('"')
    }

    private fun parseNames(
        root: Any,
        listPath: String = plugin.indexListPath,
        nameField: String = plugin.indexNameField,
        idField: String = plugin.indexIdField,
    ): List<String> {
        val node = if (listPath.isBlank()) root else navigateAny(root, listPath)
        val arr = node as? JSONArray
            ?: throw CloudException("索引字段「${listPath.ifBlank { "<root>" }}」不是数组")
        val suffix = plugin.indexFileSuffix
        return (0 until arr.length()).mapNotNull { i ->
            val item = arr.opt(i)
            val name = itemName(item, nameField, idField) ?: return@mapNotNull null
            // 对象里的曲名是原始名字，补上插件声明的文件后缀；字符串项则按后缀过滤，
            // 避免把 "a.mp3" 误补成 "a.mp3.txt"。
            if (suffix.isNotBlank() && item is JSONObject && !name.endsWith(suffix, true)) {
                "$name$suffix"
            } else {
                name
            }
        }
            .filter { suffix.isBlank() || it.endsWith(suffix, true) }
            .distinctBy { it.lowercase() }
            .sorted()
    }

    /**
     * 插件在清单里声明 `indexParser: "stream"` 时走流式只捞曲名；没声明、或响应结构
     * 不认识时返回 null，调用方回退上面的 org.json 路径。云端文件与字段都不动。
     */
    private fun parseNamesStreamed(
        text: String,
        listPath: String,
        nameField: String = plugin.indexNameField,
        idField: String = plugin.indexIdField,
    ): CloudNames.Result? {
        if (!plugin.indexParser.equals("stream", ignoreCase = true)) return null
        return CloudNames.parse(text, listPath, nameField, idField, plugin.indexFileSuffix)
    }

    /** 与 [checkCode] 同义，只是从流式收集到的浅层标量里取业务码。 */
    private fun checkCodeMap(
        scalars: Map<String, String>,
        field: String,
        values: String,
        context: String,
    ) {
        if (field.isBlank()) return
        val actual = scalars[field]?.trim()?.ifBlank { null } ?: return
        val allowed = values.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (allowed.isEmpty() || actual in allowed) return
        val msg = plugin.codeMessageField.split(',')
            .map { it.trim() }
            .firstNotNullOfOrNull { key -> scalars[key]?.trim()?.ifBlank { null } }
        throw CloudException(
            "$context 返回异常（$field=$actual）" + if (msg != null) "：$msg" else "",
        )
    }

    /** 与旧路径共用的 total/hasMore 逻辑，避免流式与 org.json 两条分支漂移。 */
    private fun applyIndexMeta(total: String?, more: String?) {
        if (plugin.indexTotalField.isNotBlank()) {
            total?.toIntOrNull()?.let { indexTotal = it }
        }
        if (plugin.indexHasMoreField.isNotBlank()) {
            val value = more?.lowercase()
            if (value == "false" || value == "0" || value == "no") indexNoMore = true
        }
        val target = indexTotal
        if (target != null && indexSeen.size >= target) indexNoMore = true
    }

    private fun itemName(value: Any?, nameField: String, idField: String): String? = when (value) {
        is String -> value.trim().ifBlank { null }
        is JSONObject -> {
            val namePath = nameField.ifBlank {
                listOf("name", "title", "fileName", "filename", "song_name", "music_name")
                    .firstOrNull { value.has(it) && !value.isNull(it) }
                    .orEmpty()
            }
            val name = if (namePath.isBlank()) null else navigate(value, namePath)?.toString()?.trim()
            if (name.isNullOrBlank()) null
            else {
                val id = if (idField.isBlank()) null
                else navigate(value, idField)?.toString()?.trim()
                if (id.isNullOrBlank()) name else "$name #$id"
            }
        }
        null -> null
        else -> value.toString().trim().ifBlank { null }
    }

    /**
     * 组装请求。所有字符串字段先按 `{name}` / `{id}` / `{key}` / `{timestamp}` /
     * `{timestampSec}` / `{nonce}` / `{uuid}` / `{path}` / `{signature}` 替换。
     *
     * 顺序：先算签名，再把 `{signature}` 填进 header/query/body；这样
     * `authValueTemplate = "Bearer {signature}"` 也能用。
     */
    private fun build(
        path: String,
        name: String?,
        params: Map<String, String>,
        extraQuery: Map<String, String> = emptyMap(),
        kind: ReqKind = ReqKind.SONG,
        page: Int? = null,
        extraVars: Map<String, String> = emptyMap(),
        methodOverride: String? = null,
        bodyTemplateOverride: String? = null,
        contentTypeOverride: String? = null,
    ): Built {
        val tsMs = System.currentTimeMillis()
        val rawName = name.orEmpty()
        val idRegex = runCatching { Regex(plugin.idPattern.ifBlank { "#(\\d+)" }) }
            .getOrElse { Regex("#(\\d+)") }
        val id = idRegex.find(rawName)?.groupValues?.getOrNull(1).orEmpty()
        val nameOnly = rawName.substringBeforeLast('.', rawName)
            .replace(Regex("\\s*#\\d+\\s*$"), "")
            .trim()
        val method = (methodOverride ?: when (kind) {
            ReqKind.SONG -> plugin.songMethod
            ReqKind.INDEX -> plugin.indexMethod
            ReqKind.SEARCH -> plugin.searchMethod.ifBlank { plugin.indexMethod }
            ReqKind.VERSION -> "GET"
            ReqKind.FAVORITES -> plugin.favoritesMethod
        }).uppercase()
        val baseVars = mapOf(
            "name" to rawName,
            "nameOnly" to nameOnly,
            "id" to id,
            "key" to plugin.key,
            "integrity" to plugin.integrity,
            "clientVersion" to plugin.clientVersion,
            "deviceName" to (android.os.Build.MODEL ?: "android").ifBlank { "android" },
            "timestamp" to tsMs.toString(),
            "timestampMs" to tsMs.toString(),
            "timestampSec" to (tsMs / 1000).toString(),
            "nonce" to randomNonce(),
            "uuid" to java.util.UUID.randomUUID().toString(),
            "path" to path,
            "method" to method,
        ) + extraVars
        val query = LinkedHashMap<String, String>()
        plugin.extraParams.forEach { (k, v) ->
            query[substitute(k, baseVars)] = substitute(v, baseVars)
        }
        params.forEach { (k, v) ->
            query[substitute(k, baseVars)] = substitute(v, baseVars)
        }
        if (kind == ReqKind.INDEX && plugin.indexPageParam.isNotBlank()) {
            query[plugin.indexPageParam] = (page ?: plugin.indexStartPage).toString()
            if (plugin.indexLimitParam.isNotBlank()) {
                query[plugin.indexLimitParam] = plugin.indexPageSize.toString()
            }
        }
        if (kind == ReqKind.SONG) {
            if (plugin.songNameParam.isNotBlank()) query.putIfAbsent(plugin.songNameParam, rawName)
            if (plugin.songIdParam.isNotBlank() && id.isNotBlank()) query.putIfAbsent(plugin.songIdParam, id)
        }
        extraQuery.forEach { (k, v) ->
            query[substitute(k, baseVars)] = substitute(v, baseVars)
        }

        val bodyTemplate = bodyTemplateOverride ?: when (kind) {
            ReqKind.SONG -> plugin.songBody
            ReqKind.INDEX -> plugin.indexBody
            ReqKind.SEARCH -> plugin.searchBody
            ReqKind.VERSION -> ""
            ReqKind.FAVORITES -> plugin.favoritesBody
        }
        // 签名看到的 body 不包含签名占位符的最终值，避免自引用。
        val unsignedBody = if (bodyTemplate.isBlank() || method == "GET") null
        else substitute(bodyTemplate, baseVars)
        val queryCanonical = query.entries.sortedBy { it.key }
            .joinToString("&") { "${it.key}=${it.value}" }
        var vars = baseVars + mapOf(
            "path" to substitute(path, baseVars),
            "query" to queryCanonical,
            "body" to unsignedBody.orEmpty(),
        )

        val headers = LinkedHashMap<String, String>()
        val kindHeaders = when (kind) {
            ReqKind.INDEX -> plugin.indexHeaders
            ReqKind.SONG -> plugin.songHeaders
            ReqKind.SEARCH -> plugin.searchHeaders
            ReqKind.VERSION -> plugin.indexVersionHeaders
            ReqKind.FAVORITES -> plugin.favoritesHeaders
        }
        plugin.headers.forEach { (k, v) -> headers[substitute(k, baseVars)] = substitute(v, baseVars) }
        kindHeaders.forEach { (k, v) -> headers[substitute(k, baseVars)] = substitute(v, baseVars) }

        val authTemplate = authTemplateFor(kind)
        if (authTemplate.isNotBlank()) {
            val signature = sign(substitute(authTemplate, vars), plugin.authAlgorithm, plugin.authEncoding)
            vars = vars + ("signature" to signature)
            val value = substitute(plugin.authValueTemplate.ifBlank { "{signature}" }, vars)
            if (plugin.authIn.equals("header", true)) headers[plugin.authName] = value
            else query[plugin.authName] = value
        }

        // 签名占位符可能出现在 header/body/query 里，算完再统一替换一次。
        val finalHeaders = LinkedHashMap<String, String>()
        headers.forEach { (k, v) ->
            finalHeaders[substitute(k, vars)] = substitute(v, vars)
        }
        val finalQuery = LinkedHashMap<String, String>()
        query.forEach { (k, v) ->
            finalQuery[substitute(k, vars)] = substitute(v, vars)
        }
        val body = unsignedBody?.let { substitute(it, vars) }
        val contentType = if (body == null) null
        else contentTypeOverride ?: when (kind) {
            ReqKind.SONG -> plugin.songContentType
            ReqKind.INDEX -> plugin.indexContentType
            ReqKind.SEARCH -> plugin.searchContentType.ifBlank { plugin.indexContentType }
            ReqKind.VERSION -> "application/x-www-form-urlencoded"
            ReqKind.FAVORITES -> plugin.favoritesContentType
        }
        val encodedVars = vars.mapValues { (_, v) -> encode(v, plugin.spaceEncoding) }
        var url = substitute(path, encodedVars)
        if (finalQuery.isNotEmpty()) {
            url += (if ('?' in url) "&" else "?") +
                finalQuery.entries.joinToString("&") {
                    "${encode(it.key, plugin.spaceEncoding)}=${encode(it.value, plugin.spaceEncoding)}"
                }
        }
        return Built(resolve(url), finalHeaders, method, body, contentType)
    }

    private fun authTemplateFor(kind: ReqKind): String {
        val explicit = when (kind) {
            ReqKind.INDEX -> plugin.indexAuthTemplate
            ReqKind.SONG -> plugin.songAuthTemplate
            ReqKind.SEARCH -> plugin.searchAuthTemplate
            ReqKind.VERSION -> plugin.indexVersionAuthTemplate
            ReqKind.FAVORITES -> plugin.favoritesAuthTemplate
        }
        if (explicit.isNotBlank()) return explicit
        val scope = plugin.authScope.trim().lowercase()
        val allowed = scope == "all" || scope == kind.name.lowercase()
        return if (allowed) plugin.authTemplate else ""
    }

    private fun sign(value: String, algorithm: String, encoding: String): String {
        val bytes = when (algorithm.lowercase()) {
            "sha256" -> MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            "hmac-sha256" -> {
                val mac = javax.crypto.Mac.getInstance("HmacSHA256")
                mac.init(javax.crypto.spec.SecretKeySpec(plugin.key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
                mac.doFinal(value.toByteArray(Charsets.UTF_8))
            }
            else -> MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
        }
        return if (encoding.equals("base64", true)) {
            android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        } else bytes.joinToString("") { "%02x".format(it) }
    }

    private fun decodeScore(payload: String): String {
        val mode = plugin.scoreEncoding.trim().lowercase()
        if (mode.isBlank() || mode == "plain" || mode == "none") return payload
        var text = payload.trim()
        val prefix = plugin.scorePrefix
        if (prefix.isNotBlank() && text.startsWith(prefix, ignoreCase = true)) {
            text = text.substring(prefix.length)
        } else if (text.startsWith("v1:", true) || text.startsWith("v2:", true)) {
            text = text.substring(3)
        }
        val raw = decodeBase64(text) ?: throw CloudException("谱面载荷不是合法 base64")
        if (mode == "base64") return decodeScoreText(raw, plugin.scoreCharset)
        if (plugin.scoreAllowPlain) {
            val plain = raw.toString(Charsets.UTF_8).trim()
            if (plain.startsWith("[") || plain.startsWith("{")) return plain
        }
        if (!mode.startsWith("aes-")) throw CloudException("不支持的 scoreEncoding：$mode")

        val keyText = plugin.scoreKey.ifBlank { plugin.key }
        val key = decodeSecret(keyText, plugin.scoreKeyEncoding)
        if (key.size != 16 && key.size != 24 && key.size != 32) {
            throw CloudException("AES 密钥长度必须是 16/24/32 字节")
        }
        if (mode.endsWith("ecb")) {
            // ECB 没有 IV；PKCS5 解密后按插件指定字符集解码。
            return runCatching {
                val cipher = javax.crypto.Cipher.getInstance("AES/ECB/PKCS5Padding")
                cipher.init(
                    javax.crypto.Cipher.DECRYPT_MODE,
                    javax.crypto.spec.SecretKeySpec(key, "AES"),
                )
                decodeScoreText(cipher.doFinal(raw), plugin.scoreCharset)
            }.getOrElse { throw CloudException("谱面解密失败：${it.message}") }
        }
        val ivLen = plugin.scoreIvLength.coerceIn(1, 32)
        val iv = when (plugin.scoreIvMode.lowercase()) {
            "fixed" -> decodeSecret(plugin.scoreIv, plugin.scoreIvEncoding)
            "none" -> ByteArray(16)
            else -> {
                if (raw.size <= ivLen) throw CloudException("谱面 IV 长度不足")
                raw.copyOfRange(0, ivLen)
            }
        }
        val cipherBytes = if (plugin.scoreIvMode.equals("prefix", true)) {
            if (raw.size <= ivLen) throw CloudException("谱面密文长度不足")
            raw.copyOfRange(ivLen, raw.size)
        } else raw
        if (iv.size != 16) throw CloudException("AES IV 必须是 16 字节")
        val transformation = if (mode.endsWith("cbc")) "AES/CBC/PKCS5Padding" else "AES/CTR/NoPadding"
        return runCatching {
            val cipher = javax.crypto.Cipher.getInstance(transformation)
            cipher.init(
                javax.crypto.Cipher.DECRYPT_MODE,
                javax.crypto.spec.SecretKeySpec(key, "AES"),
                javax.crypto.spec.IvParameterSpec(iv),
            )
            decodeScoreText(cipher.doFinal(cipherBytes), plugin.scoreCharset)
        }.getOrElse { throw CloudException("谱面解密失败：${it.message}") }
    }

    private fun decodeSecret(value: String, encoding: String): ByteArray = when (encoding.lowercase()) {
        "hex" -> value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        "base64" -> decodeBase64(value) ?: throw CloudException("密钥不是合法 base64")
        else -> value.toByteArray(Charsets.UTF_8)
    }

    private fun decodeBase64(value: String): ByteArray? {
        val text = value.trim()
        if (text.isEmpty()) return null
        return runCatching { android.util.Base64.decode(text, android.util.Base64.DEFAULT) }.getOrNull()
            ?: runCatching {
                android.util.Base64.decode(
                    text,
                    android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP,
                )
            }.getOrNull()
    }

    private fun substitute(template: String, vars: Map<String, String>): String {
        var out = template
        vars.forEach { (k, v) -> out = out.replace("{$k}", v) }
        return out
    }

    private fun parseRoot(text: String): Any {
        val t = text.trim().removePrefix("\uFEFF")
        return if (t.startsWith("[")) JSONArray(t) else JSONObject(t)
    }

    /** 可选业务码校验：配置了字段但响应里没有该字段时，让后续结构校验报错。 */
    private fun checkCode(root: Any?, field: String, values: String, context: String) {
        if (field.isBlank()) return
        val actual = navigate(root, field)?.toString()?.trim() ?: return
        val allowed = values.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (allowed.isEmpty() || actual in allowed) return
        val msg = plugin.codeMessageField.split(',')
            .map { it.trim() }
            .firstNotNullOfOrNull { key -> navigate(root, key)?.toString()?.trim()?.ifBlank { null } }
        throw CloudException(
            "$context 返回异常（$field=$actual）" + if (msg != null) "：$msg" else "",
        )
    }

    /** 点路径支持 `data.list`；`data|list` 表示按顺序尝试多个候选。 */
    private fun navigateAny(root: Any?, path: String): Any? {
        if (root is JSONArray) return root
        if (!path.contains('|')) return navigate(root, path)
        for (candidate in path.split('|')) {
            if (candidate.isBlank()) continue
            navigate(root, candidate)?.let { return it }
        }
        return null
    }

    /** 点路径：`data.songs`、`data.0.items`；空路径返回根节点。 */
    private fun navigate(root: Any?, path: String): Any? {
        if (path.isBlank()) return root
        var cur = root
        for (seg in path.split('.')) {
            cur = when (cur) {
                is JSONObject -> cur.opt(seg)
                is JSONArray -> seg.toIntOrNull()?.let { i ->
                    if (i in 0 until cur.length()) cur.opt(i) else null
                }
                else -> null
            } ?: return null
        }
        return cur
    }
}

private fun randomNonce(): String = buildString(16) {
    val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
    val random = Random()
    repeat(16) { append(chars[random.nextInt(chars.length)]) }
}

private fun encode(value: String, spaces: String = "percent"): String {
    val encoded = URLEncoder.encode(value, "UTF-8")
    return if (spaces == "plus") encoded else encoded.replace("+", "%20")
}

private fun md5(value: String): String =
    MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

/** 确认取回来的确实是 Sky Studio 谱，而不是错误页/空占位。 */
private fun validateSong(raw: String, name: String) {
    val song = runCatching {
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            if (arr.length() == 0) throw CloudException("空数组")
            arr.getJSONObject(0)
        } else {
            JSONObject(trimmed)
        }
    }.getOrElse { throw CloudException("$name 返回的不是 JSON 谱面：${it.message}") }
    val notes = song.optJSONArray("songNotes")
    if (notes == null || notes.length() == 0) {
        throw CloudException("$name 是空占位谱（songNotes 为空），换个版本试试")
    }
}

/**
 * 把云端返回的谱面落成本地 .txt。
 *
 * 写 UTF-16LE + BOM，和初梦/三花/Sky Studio 的落盘格式一致；同名自动加序号，
 * 不覆盖用户已有谱面。写完由调用方触发 `SongRepo.scan()`。
 */
object CloudLibrary {

    /** 云端下载不混进本地曲库：Sky音乐/云曲库/<plugin id>/。 */
    fun dirFor(plugin: CloudPlugin): File =
        File(StoragePaths.cloudLibraryDir(), plugin.id).apply { mkdirs() }

    /** 已经下过就直接复用，不重复请求、不生成 (2) 副本。 */
    fun existingFile(plugin: CloudPlugin, name: String): File? =
        File(dirFor(plugin), "${safeStem(name)}.txt").takeIf { it.isFile }

    /**
     * 保存到专用云曲库目录。同名同插件的文件已存在时直接返回旧文件；
     * 不做覆盖，避免用户手动改过的版本被云端静默替换。
     */
    fun save(ctx: Context, prefs: Prefs, plugin: CloudPlugin, name: String, raw: String): File {
        val dir = dirFor(plugin)
        val target = File(dir, "${safeStem(name)}.txt")
        if (target.isFile) return target
        val tmp = File(dir, ".${target.name}.downloading")
        try {
            val bytes = raw.toByteArray(Charsets.UTF_16LE)
            FileOutputStream(tmp).use { out ->
                out.write(0xFF)
                out.write(0xFE)
                out.write(bytes)
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            Logx.log("云曲库", "下载 ${plugin.id} -> ${target.absolutePath} (${target.length()}B)")
            return target
        } catch (e: Exception) {
            tmp.delete()
            throw CloudException("写入云曲库失败：${e.message}", e)
        }
    }

    private fun safeStem(name: String): String {
        // 小鱼适配器会在曲名后带「#id」用于回查谱面，落盘文件名不保留编号
        val stripped = name.substringBeforeLast('.', name).replace(Regex("\\s*#\\d+\\s*$"), "")
        val raw = stripped.ifBlank { "cloud" }
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            sb.append(
                if (ch.isLetterOrDigit() || ch == ' ' || ch == '-' || ch == '_' || ch == '.') ch
                else '_'
            )
        }
        return sb.toString().trim().take(80).ifBlank { "cloud" }
    }
}
