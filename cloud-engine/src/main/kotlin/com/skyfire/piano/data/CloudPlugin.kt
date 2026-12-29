package com.skyfire.piano.data

import java.net.URI

/**
 * 云曲库 HTTP 策略。
 *
 * 默认只允许 HTTPS；用户在设置里打开「允许 HTTP 插件」后，才允许已经安装的
 * http:// 插件继续请求。保存到内存里的插件也会立即受这个开关约束。
 */
object CloudHttpPolicy {
    @Volatile
    var allowHttp: Boolean = false

    fun ensure(plugin: CloudPlugin) {
        if (!plugin.base.startsWith("http://", ignoreCase = true)) return
        if (!allowHttp) {
            throw CloudException("该插件使用 HTTP，请先在「设置 → 云曲库」打开「允许 HTTP 插件」")
        }
    }
}

/**
 * 云曲库插件。
 *
 * 第一版刻意做成**声明式**：zip 以 cloud-plugin.json 为主，声明用哪套
 * 公开 API、服务器地址和鉴权密钥；可选带 tls/ca.pem 和 tls/client.p12，
 * 仍不执行插件里的任何代码。这样安装一个来路不明的 zip 也不会把整个应用交给它。
 */
data class CloudPlugin(
    val id: String,
    val name: String,
    val api: String,
    val base: String,
    val key: String = "",
    val userAgent: String = "SkyfireCloud/1.0",
    val indexPath: String = "",
    val songPath: String = "",
    val description: String = "",
    /** 通用 http 适配器：索引数组在响应 JSON 里的点路径，空 = 根数组。 */
    val indexListPath: String = "",
    /** 通用 http 适配器：单曲 JSON 文本所在的字段，空 = 整个响应体。 */
    val songField: String = "",
    /** 通用 http 适配器：签名模板；空 = 不需要签名。 */
    val authTemplate: String = "",
    val authName: String = "signature",
    val authIn: String = "query",
    val extraParams: Map<String, String> = emptyMap(),
    val headers: Map<String, String> = emptyMap(),
    /** 通用签名变量 {integrity}：如 APK 证书 MD5；由插件声明。 */
    val integrity: String = "",
    /** 通用分页：首屏先翻多少页；0 = 1 页。每页大小见 indexPageSize。 */
    val indexPages: Int = 0,
    /** 索引/取谱各自的额外头；同名时调用方优先。 */
    val indexHeaders: Map<String, String> = emptyMap(),
    val songHeaders: Map<String, String> = emptyMap(),
    val connectTimeoutMs: Int = 15_000,
    val readTimeoutMs: Int = 30_000,
    val followRedirects: Boolean = false,
    /** URL 中空格编码：percent（%20）或 plus（+）。 */
    val spaceEncoding: String = "percent",
    /** 通用适配器：索引/取谱请求方法，支持 GET / POST。 */
    val indexMethod: String = "GET",
    val songMethod: String = "GET",
    /** 通用适配器：POST 请求体模板；空 = 不发 body。支持 {name}/{id}/{key}/{timestamp}/{nonce}。 */
    val indexBody: String = "",
    val songBody: String = "",
    val indexContentType: String = "application/x-www-form-urlencoded",
    val songContentType: String = "application/x-www-form-urlencoded",
    /** 通用适配器：索引/取谱各自的固定 query 参数。 */
    val indexParams: Map<String, String> = emptyMap(),
    val songParams: Map<String, String> = emptyMap(),
    /** 索引元素是对象时，曲名/id 的点路径；列表元素也可以是字符串。 */
    val indexNameField: String = "",
    val indexIdField: String = "",
    /** 索引项文件后缀过滤，如 `.txt`；空 = 不过滤。 */
    val indexFileSuffix: String = "",
    /**
     * 名字列表的 JSON 读取方式，插件自己按服务器情况选：
     * - "json"（默认）：org.json 建树，兼容所有结构；
     * - "stream"：流式只捞曲名，适合对象字段多、索引很大的响应。
     * 结构不认识时仍会自动回退 json，行为不变。
     */
    val indexParser: String = "json",
    /** 可选响应码校验：索引/搜索和取谱各一组，避免把业务错误当空列表。 */
    val indexCodeField: String = "",
    val indexCodeValues: String = "",
    val songCodeField: String = "",
    val songCodeValues: String = "",
    /** 可选分页元数据字段，如 pagination.totalRecords / has_more。 */
    val indexTotalField: String = "",
    val indexHasMoreField: String = "",
    /** 错误信息字段候选，逗号分隔；默认 message,msg。 */
    val codeMessageField: String = "message,msg",
    /** 通用适配器：服务端搜索参数名（如 obscure_search）；空 = 不支持搜索。 */
    val searchParam: String = "",
    val searchPath: String = "",
    val searchPageParam: String = "page",
    val searchLimitParam: String = "limit",
    /** 搜索请求单独的头/参数/方法/请求体；空时回退索引的配置。 */
    val searchHeaders: Map<String, String> = emptyMap(),
    val searchParams: Map<String, String> = emptyMap(),
    val searchMethod: String = "",
    val searchBody: String = "",
    val searchContentType: String = "",
    val searchListPath: String = "",
    /** 取谱时自动追加的 query 参数名；空 = 不自动追加（仍可用 {name}/{id} 模板）。 */
    val songNameParam: String = "",
    val songIdParam: String = "",
    /** 从曲名后面的 `#...` 提取 id 的正则，必须有一个捕获组；默认只认数字 id。 */
    val idPattern: String = "#(\\d+)",
    /** 签名作用范围：song（默认，兼容旧插件）/ index / search / all；分请求模板非空时优先。 */
    val authScope: String = "song",
    /** 签名值的格式，例如 `Bearer {signature}`；默认直接放签名。 */
    val authValueTemplate: String = "{signature}",
    val indexAuthTemplate: String = "",
    val songAuthTemplate: String = "",
    val searchAuthTemplate: String = "",
    /** 响应体编码：utf8 / auto / utf16le / utf16be / gbk。 */
    val indexResponseCharset: String = "utf8",
    val songResponseCharset: String = "utf8",
    val searchResponseCharset: String = "utf8",

    /**
     * 可选索引版本接口：只拉版本号，和本地缓存比对；版本相同就不重新拉索引。
     * 为空表示插件不支持版本校验，行为与旧版一致。
     */
    val indexVersionPath: String = "",
    val indexVersionField: String = "",
    val indexVersionHeaders: Map<String, String> = emptyMap(),
    val indexVersionParams: Map<String, String> = emptyMap(),
    val indexVersionAuthTemplate: String = "",

    /** 可选云端收藏接口；为空表示该插件只在本地收藏。 */
    val favoritesPath: String = "",
    val favoritesListPath: String = "",
    val favoritesNameField: String = "",
    val favoritesIdField: String = "",
    val favoritesHeaders: Map<String, String> = emptyMap(),
    val favoritesParams: Map<String, String> = emptyMap(),
    val favoritesMethod: String = "GET",
    val favoritesBody: String = "",
    val favoritesContentType: String = "application/x-www-form-urlencoded",
    val favoritesResponseCharset: String = "utf8",
    val favoritesAuthTemplate: String = "",
    /**
     * 可选收藏写回：add = 新加收藏时发一条、取消收藏时发完整列表；
     * list = 每次收藏变化后发完整列表；空表示插件不声明写回，App 仍只把收藏留在本地。
     */
    val favoritesSync: String = "",
    /** 写回接口；空则复用 favoritesPath。 */
    val favoritesSyncPath: String = "",
    val favoritesSyncAddMethod: String = "post",
    /** 新加收藏的请求体；空 = {"add":{favoriteJson}}。 */
    val favoritesSyncAddBody: String = "",
    val favoritesSyncListMethod: String = "put",
    /** 完整收藏列表的请求体；空 = {"items":{favorites}}。 */
    val favoritesSyncListBody: String = "",
    val favoritesSyncContentType: String = "application/json",
    /** 通用适配器分页：声明 page 参数名后才启用；startPage/pageSize 照抄原 App。 */
    val indexPageParam: String = "",
    val indexLimitParam: String = "",
    val indexStartPage: Int = 1,
    val indexPageSize: Int = 200,
    /** 连续翻页之间的等待，降低 429 概率。 */
    val indexPageDelayMs: Long = 0L,
    /** 签名算法：md5 / sha256 / hmac-sha256；编码 hex / base64。 */
    val authAlgorithm: String = "md5",
    val authEncoding: String = "hex",
    /** 谱面编码：plain / base64 / aes-128-ctr / aes-128-cbc / aes-256-ctr / aes-256-cbc。 */
    val scoreEncoding: String = "plain",
    /** 谱面载荷前缀，如 v1:；空则不剥，AES 模式下会尝试剥 v1:/v2:。 */
    val scorePrefix: String = "",
    /** AES 密钥；空则回退到 key。 */
    val scoreKey: String = "",
    val scoreKeyEncoding: String = "utf8",
    /** 固定 IV；scoreIvMode=prefix 时忽略。 */
    val scoreIv: String = "",
    val scoreIvEncoding: String = "utf8",
    /** IV 来源：prefix（密文前 N 字节）/ fixed（scoreIv）/ none（全 0）。 */
    val scoreIvMode: String = "prefix",
    val scoreIvLength: Int = 16,
    /** 解密后的文本编码：utf8（默认）/ auto（自动识别 UTF-8/UTF-16LE）/ utf16le / utf16be / gbk。 */
    val scoreCharset: String = "utf8",
    /** AES 解不开时是否再按明文 JSON 试一次；兼容部分变体。 */
    val scoreAllowPlain: Boolean = false,
    /** 401/403/429 等失败时的重试次数与等待；默认不重试。 */
    val retryCount: Int = 0,
    val retryDelayMs: Long = 0L,
    val retryBackoff: String = "fixed",
    /** HTTP 403 的业务提示；空 = 通用 HTTP 错误。 */
    val forbiddenHint: String = "",
    /** 参与签名/请求头的客户端版本，例如 1.7.8。 */
    val clientVersion: String = "",
    /** 上次密钥校验通过的时间；0 = 未验证（旧插件或离线安装）。 */
    val keyVerifiedAt: Long = 0L,
    /** 密钥指纹前 16 位 hex，只用于展示/判断密钥有没有换，不泄露密钥。 */
    val keyFingerprint: String = "",
) {

    /** 插件页明确显示连接是 HTTP 还是 HTTPS；base 在 parse 阶段已校验为 http(s)。 */
    val scheme: String
        get() = when {
            base.startsWith("https://", ignoreCase = true) -> "HTTPS"
            base.startsWith("http://", ignoreCase = true) -> "HTTP"
            else -> "未知协议"
        }

    val host: String
        get() = runCatching { URI(base).host.orEmpty() }.getOrDefault(base)

    val indexUrl: String
        get() = base.trimEnd('/') + indexPath.ifBlank { defaultIndexPath(api) }

    val songUrl: String
        get() = base.trimEnd('/') + songPath.ifBlank { defaultSongPath(api) }

    /** data class 默认会把 key 打进日志，这里只输出非敏感字段。 */
    override fun toString(): String =
        "CloudPlugin(id=$id, name=$name, api=$api, base=$base)"

    fun withKey(value: String): CloudPlugin = copy(key = value.trim())

    companion object {
        /** 旧安装包的兼容默认路径；新插件应显式声明 indexPath/songPath。 */
        fun defaultIndexPath(api: String): String = when (api) {
            "chumeng" -> "/api/songs_list.php"
            "sanhua" -> "/api/music_list.php"
            "xiaoyu" -> "/api/v2/app/music/music-list"
            else -> ""
        }

        fun defaultSongPath(api: String): String = when (api) {
            "chumeng" -> "/api/song_content.php"
            "sanhua" -> "/api/list_music.php"
            "xiaoyu" -> "/api/v2/app/music"
            else -> ""
        }

        /** 旧安装包的兼容默认 UA；新插件应在 manifest 里显式写。 */
        fun defaultUserAgent(api: String): String = when (api) {
            "chumeng" -> "ChumengAndroid/0.1.5"
            "sanhua" -> "okhttp/3.11.0"
            "xiaoyu" -> "okhttp/4.9.3"
            else -> "SkyfireCloud/1.0"
        }

        /** v1.1 字段默认 percent；初梦插件 manifest 显式写 plus 来复刻 URLEncoder。 */
        fun defaultSpaceEncoding(api: String): String = "percent"

        /** 插件 base 是否合法：默认 HTTPS；allowHttp=true 时也接受 HTTP。 */
        fun baseAllowed(base: String, allowHttp: Boolean): Boolean {
            val uri = runCatching { URI(base.trim()) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase()
            return !uri.host.isNullOrBlank() &&
                (scheme == "https" || (allowHttp && scheme == "http")) &&
                (uri.path.isNullOrBlank() || uri.path == "/")
        }
    }
}

/**
 * 旧版内置插件（chumeng/sanhua/xiaoyu）的 manifest 只有 api 和少量字段。
 *
 * 引擎现在已经统一走 GenericHttpCloudApi；这里只把旧安装包缺的通用字段补上，
 * 新 manifest 只要显式声明这些字段就不会被覆盖。它不是独立适配器，不参与请求，
 * 只在构造 CloudApi 时做一次数据迁移。
 */
fun CloudPlugin.withGenericDefaults(): CloudPlugin = when (api) {
    "chumeng" -> copy(
        indexPath = indexPath.ifBlank { "/api/songs_list.php" },
        songPath = songPath.ifBlank { "/api/song_content.php" },
        indexListPath = indexListPath.ifBlank { "data" },
        indexFileSuffix = indexFileSuffix.ifBlank { ".txt" },
        songField = songField.ifBlank { "js" },
        songParams = if (songParams.isEmpty()) mapOf("name" to "{name}") else songParams,
        indexCodeField = indexCodeField.ifBlank { "code" },
        indexCodeValues = indexCodeValues.ifBlank { "1" },
        songCodeField = songCodeField.ifBlank { "code" },
        songCodeValues = songCodeValues.ifBlank { "200" },
    )

    "sanhua" -> copy(
        indexPath = indexPath.ifBlank { "/api/music_list.php" },
        songPath = songPath.ifBlank { "/api/list_music.php" },
        indexListPath = indexListPath.ifBlank { "data|list" },
        indexFileSuffix = indexFileSuffix.ifBlank { ".txt" },
        songParams = LinkedHashMap<String, String>().apply {
            putAll(songParams)
            putIfAbsent("name", "{name}")
            putIfAbsent("timestamp", "{timestamp}")
            putIfAbsent("nonce", "{nonce}")
        },
        songAuthTemplate = songAuthTemplate.ifBlank { "{name}{key}{timestamp}{nonce}" },
        authAlgorithm = "md5",
        authIn = "query",
        authName = "signature",
        authScope = "song",
        songHeaders = if (songHeaders.containsKey("X-APP-SIGNATURE")) songHeaders
        else songHeaders + ("X-APP-SIGNATURE" to "your-app-signature"),
        retryCount = if (retryCount == 0) 1 else retryCount,
        retryDelayMs = if (retryDelayMs == 0L) 5_000L else retryDelayMs,
        retryBackoff = "fixed",
        forbiddenHint = forbiddenHint.ifBlank {
            "HTTP 403：鉴权密钥可能已变更，请在插件页更新密钥后重试"
        },
    )

    "xiaoyu" -> {
        val client = clientVersion.ifBlank { "1.7.8" }
        val scorePath = when {
            songPath.isBlank() -> "/api/v2/app/music/{id}/score"
            songPath.contains("{id}") || songPath.contains("{musicId}") ||
                songPath.contains("{music_id}") -> songPath
            songPath.endsWith("/score") -> songPath.removeSuffix("/score") + "/{id}/score"
            else -> songPath.trimEnd('/') + "/{id}/score"
        }
        val searchPath = searchPath.ifBlank { indexPath.ifBlank { "/api/v2/app/music/music-list" } }
        val defaults = linkedMapOf(
            "X-Client-Version" to "{clientVersion}",
            "X-Auth-Timestamp" to "{timestampSec}",
            "X-Auth-Nonce" to "{nonce}",
            "X-App-Integrity" to "{integrity}",
            "X-Device-Name" to "{deviceName}",
        )
        copy(
            indexPath = indexPath.ifBlank { "/api/v2/app/music/music-list" },
            songPath = scorePath,
            indexListPath = indexListPath.ifBlank { "data" },
            indexNameField = indexNameField.ifBlank { "music_name" },
            indexIdField = indexIdField.ifBlank { "id" },
            indexFileSuffix = indexFileSuffix.ifBlank { ".txt" },
            indexPageParam = indexPageParam.ifBlank { "page" },
            indexLimitParam = indexLimitParam.ifBlank { "limit" },
            indexPageSize = if (indexPageSize == 200) 200 else indexPageSize,
            indexPages = if (indexPages == 0) 2 else indexPages,
            indexPageDelayMs = if (indexPageDelayMs == 0L) 350L else indexPageDelayMs,
            indexCodeField = indexCodeField.ifBlank { "code" },
            indexCodeValues = indexCodeValues.ifBlank { "200" },
            indexTotalField = indexTotalField.ifBlank { "pagination.totalRecords" },
            searchParam = searchParam.ifBlank { "obscure_search" },
            searchPath = searchPath,
            searchPageParam = searchPageParam.ifBlank { "page" },
            searchLimitParam = searchLimitParam.ifBlank { "limit" },
            songField = songField.ifBlank { "data" },
            songCodeField = songCodeField.ifBlank { "code" },
            songCodeValues = songCodeValues.ifBlank { "200,0,1" },
            integrity = integrity.ifBlank { "db7488734ab13b9c915ea44184b2c614" },
            key = key.ifBlank { "b7f2c9a1d4e8f0ab23cd56ef89a0b1c2" },
            clientVersion = client,
            authTemplate = authTemplate.ifBlank {
                "GET&{path}&{query}&&{timestampSec}&{nonce}&{integrity}&{clientVersion}"
            },
            authAlgorithm = "hmac-sha256",
            authIn = "header",
            authName = "X-Auth-Signature",
            authScope = "all",
            headers = defaults + headers,
            scoreEncoding = "aes-128-ctr",
            scorePrefix = scorePrefix.ifBlank { "v1:" },
            scoreKey = scoreKey.ifBlank { "CVwjXt6O5vM9csG8" },
            scoreIvMode = "prefix",
            scoreIvLength = 16,
            scoreCharset = "utf8",
            scoreAllowPlain = true,
            retryCount = if (retryCount == 0) 2 else retryCount,
            retryDelayMs = if (retryDelayMs == 0L) 1_500L else retryDelayMs,
            retryBackoff = "quadratic",
        )
    }

    else -> this
}

