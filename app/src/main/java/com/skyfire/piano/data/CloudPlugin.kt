package com.skyfire.piano.data

import android.content.Context
import com.skyfire.piano.core.Logx
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.util.zip.ZipInputStream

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
internal fun CloudPlugin.withGenericDefaults(): CloudPlugin = when (api) {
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

/**
 * 插件安装/管理。
 *
 * zip 格式：
 * ```
 * cloud-plugin.json
 * tls/ca.pem       （可选）
 * tls/client.p12   （可选）
 * ```
 * 也接受套一层文件夹。manifest 只声明连接参数，不包含可执行文件。
 */
object CloudPluginStore {

    const val MANIFEST = "cloud-plugin.json"
    const val DIR_NAME = StoragePaths.CLOUD_PLUGIN_DIR_NAME

    /** 插件 zip 可选的按插件 TLS 文件；仍不包含任何可执行代码。 */
    const val TLS_CA = "tls/ca.pem"
    const val TLS_CLIENT = "tls/client.p12"

    private const val MAX_MANIFEST = 64 * 1024
    private const val MAX_TLS_CA = 256 * 1024
    private const val MAX_TLS_P12 = 1024 * 1024

    /**
     * 安装结果。客户端证书随插件提供时，需要用户输入 p12 口令后才写入
     * CloudTls；证书字节不落盘、不进日志。
     */
    data class InstallResult(
        val plugin: CloudPlugin,
        val hasBundledCa: Boolean,
        val bundledClientCert: ByteArray?,
        /** 安装时对插件声明的服务器做的密钥校验结果 */
        val keyCheck: KeyCheck = KeyCheck.NoKey,
    )

    fun root(ctx: Context): File = File(ctx.filesDir, "cloud_plugins").apply { mkdirs() }

    /** 用户可以直接把插件 zip 丢到曲库旁边的这个目录，再从设置里安装。 */
    fun packDir(): File = StoragePaths.cloudPluginDir()

    fun packsIn(dir: File = packDir()): List<File> = runCatching {
        dir.listFiles { f -> f.isFile && f.extension.equals("zip", true) }
            ?.sortedBy { it.name } ?: emptyList()
    }.getOrDefault(emptyList())

    fun installed(ctx: Context): List<CloudPlugin> {
        val allowHttp = Prefs.get(ctx).cloudAllowHttp
        return runCatching {
            root(ctx).listFiles { f -> f.isFile && f.extension.equals("json", true) }
                ?.mapNotNull { file -> runCatching { readJson(ctx, file) }.onFailure {
                    Logx.log("云曲库", "插件读取失败 ${file.name}: ${it.message}")
                }.getOrNull() }
                ?.filter { allowHttp || !it.base.startsWith("http://", ignoreCase = true) }
                ?.sortedBy { it.name } ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun get(ctx: Context, id: String): CloudPlugin? =
        installed(ctx).firstOrNull { it.id == id }

    /**
     * 从 zip 安装。读取 cloud-plugin.json 和可选的 tls/ca.pem、tls/client.p12；
     * 其它文件不落盘。客户端证书需要用户输入口令后才启用。
     *
     * @throws IllegalArgumentException manifest 或证书不合法
     */
    fun install(
        ctx: Context,
        input: InputStream,
        fallbackName: String,
        allowHttp: Boolean = Prefs.get(ctx).cloudAllowHttp,
    ): InstallResult {
        var manifest: String? = null
        var caBytes: ByteArray? = null
        var clientBytes: ByteArray? = null
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                val path = e.name.replace('\\', '/').trimStart('/')
                val leaf = path.substringAfterLast('/')
                when {
                    leaf == MANIFEST -> {
                        if (manifest == null) manifest = zip.readLimited(MAX_MANIFEST)
                    }
                    matchesTls(path, TLS_CA) || path == "ca.pem" -> {
                        caBytes = zip.readLimitedBytes(MAX_TLS_CA, "插件 CA")
                    }
                    matchesTls(path, TLS_CLIENT) || path == "client.p12" -> {
                        clientBytes = zip.readLimitedBytes(MAX_TLS_P12, "客户端证书")
                    }
                }
            }
        }
        val text = manifest ?: throw IllegalArgumentException("zip 里没有 $MANIFEST")
        val parsed = parse(text, fallbackName, allowHttp)
        // 安装前拿插件声明的服务器真实请求一次：密钥不对就不落盘
        val fatal = CloudPluginCheck.validate(parsed).filter { it.level == CloudPluginCheck.Level.ERROR }
        if (fatal.isNotEmpty()) {
            throw IllegalArgumentException("插件配置不自洽：" + fatal.joinToString("；") { "${it.title}：${it.detail}" })
        }
        val keyCheck = CloudApis.forPlugin(parsed).probeKey()
        if (keyCheck is KeyCheck.Rejected) {
            throw IllegalArgumentException("密钥与「${parsed.host}」不匹配：${keyCheck.message}")
        }
        val plugin = parsed.withVerification(keyCheck)
        if (caBytes != null) {
            runCatching { CloudTls.installCa(ctx, plugin.id, caBytes) }
                .getOrElse { throw IllegalArgumentException("插件内置 CA 无效：${it.message}") }
        }
        write(ctx, plugin)
        Logx.log("云曲库", "已安装插件 ${plugin.name} (${plugin.id})，密钥校验=$keyCheck")
        return InstallResult(plugin, caBytes != null, clientBytes, keyCheck)
    }

    fun installFile(
        ctx: Context,
        file: File,
        allowHttp: Boolean = Prefs.get(ctx).cloudAllowHttp,
    ): InstallResult =
        file.inputStream().use { install(ctx, it, file.nameWithoutExtension, allowHttp) }

    /** 给插件作者的空白模板；导出到插件目录，编辑后重新压成 zip 即可。 */
    const val TEMPLATE = """{
  "id": "example",
  "name": "示例曲库",
  "api": "http",
  "base": "https://cloud.example.com",
  "indexPath": "/api/list",
  "songPath": "/api/song",
  "indexListPath": "data",
  "songField": "data",
  "indexNameField": "name",
  "indexIdField": "id",
  "songIdParam": "id",
  "indexPageParam": "page",
  "indexLimitParam": "limit",
  "searchParam": "q",
  "description": "替换成自己的接口；安装前先用 App 里的自检。"
}"""

    fun exportTemplate(): File {
        val dir = packDir().apply { mkdirs() }
        val file = File(dir, "cloud-plugin.template.json")
        file.writeText(TEMPLATE)
        return file
    }

    private fun matchesTls(path: String, expected: String): Boolean =
        path == expected || path.endsWith("/$expected")

    /** 改密钥的结果：plugin 为 null 表示校验失败、没有保存。 */
    data class KeyUpdate(val plugin: CloudPlugin?, val check: KeyCheck)

    fun updateKey(ctx: Context, id: String, newKey: String): KeyUpdate {
        val old = get(ctx, id) ?: return KeyUpdate(null, KeyCheck.NoKey)
        val candidate = old.withKey(newKey.trim())
        val check = if (candidate.key.isBlank()) {
            KeyCheck.NoKey
        } else {
            // 在 IO 线程调用；拿插件声明的服务器验证，401/403 就不保存
            CloudApis.forPlugin(candidate).probeKey()
        }
        if (check is KeyCheck.Rejected) {
            Logx.log("云曲库", "插件 $id 的密钥校验未通过：${check.message}")
            return KeyUpdate(null, check)
        }
        val updated = candidate.withVerification(check)
        write(ctx, updated)
        Logx.log("云曲库", "插件 ${updated.id} 的鉴权密钥已更新")
        return KeyUpdate(updated, check)
    }

    private fun CloudPlugin.withVerification(check: KeyCheck): CloudPlugin = when {
        check is KeyCheck.Verified -> copy(
            keyVerifiedAt = System.currentTimeMillis(),
            keyFingerprint = fingerprint(key),
        )
        key.isBlank() -> copy(keyVerifiedAt = 0L, keyFingerprint = "")
        else -> copy(keyVerifiedAt = 0L, keyFingerprint = fingerprint(key))
    }

    /** 密钥指纹前 16 位；只用来展示/比对，不能反推密钥。 */
    private fun fingerprint(key: String): String {
        if (key.isBlank()) return ""
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    fun delete(ctx: Context, id: String): Boolean =
        runCatching {
            CloudTls.clear(ctx, id)
            CloudIndexCache.clear(ctx, id)
            Prefs.get(ctx).removeCloudFavorites(id)
            PluginVault.clear(ctx, id)
            File(root(ctx), "$id.json").delete()
        }.getOrDefault(false)

    fun parse(text: String, fallbackName: String, allowHttp: Boolean = false): CloudPlugin {
        val obj = JSONObject(text)
        val api = obj.optString("api").trim().lowercase()
        require(api.isNotBlank()) { "缺少 api" }
        require(api.matches(Regex("[a-z0-9._-]{1,40}"))) { "api 只能包含小写字母、数字、点、下划线、横线" }

        val base = obj.optString("base").trim().trimEnd('/')
        require(base.isNotBlank()) { "缺少 base" }
        val uri = runCatching { URI(base) }.getOrNull()
        require(CloudPlugin.baseAllowed(base, allowHttp)) {
            if (allowHttp) "base 必须是 http(s):// 地址"
            else "base 必须是 https:// 地址；要使用 http:// 请先在「设置 → 云曲库」打开「允许 HTTP 插件」"
        }
        require(uri != null && (uri.path.isNullOrBlank() || uri.path == "/")) { "base 不能带路径" }

        val rawId = obj.optString("id").trim().ifBlank { fallbackName }
        val id = safeId(rawId)
        require(id.isNotBlank()) { "插件 id 不能为空" }

        val indexPath = normalizePath(obj.optString("indexPath"), CloudPlugin.defaultIndexPath(api))
        val songPath = normalizePath(obj.optString("songPath"), CloudPlugin.defaultSongPath(api))
        // 这里只用于判断是否需要显式路径；不是 api 白名单，未知 api 会走通用适配器。
        val builtInApis = setOf("chumeng", "sanhua", "xiaoyu")
        if (api !in builtInApis) {
            require(indexPath.isNotBlank() && songPath.isNotBlank()) {
                "自定义 api 必须声明 indexPath 和 songPath"
            }
        }
        val authIn = obj.optString("authIn").trim().lowercase().ifBlank { "query" }
        require(authIn == "query" || authIn == "header") { "authIn 只能是 query 或 header" }
        val spaceEncoding = resolveSpaceEncoding(obj.optString("spaceEncoding"), api)
        val indexMethod = normalizeChoice(obj.optString("indexMethod"), setOf("get", "post", "put", "patch", "delete"), "get")
        val songMethod = normalizeChoice(obj.optString("songMethod"), setOf("get", "post", "put", "patch", "delete"), "get")
        val searchMethod = normalizeChoice(obj.optString("searchMethod"), setOf("get", "post", "put", "patch", "delete"), indexMethod)
        val authScope = normalizeChoice(
            obj.optString("authScope"),
            setOf("song", "index", "search", "favorites", "version", "all"),
            "song",
        )
        val indexResponseCharset = normalizeCharset(obj.optString("indexResponseCharset"), "utf8")
        val songResponseCharset = normalizeCharset(obj.optString("songResponseCharset"), "utf8")
        val searchResponseCharset = normalizeCharset(obj.optString("searchResponseCharset"), "utf8")
        val authAlgorithm = normalizeChoice(
            obj.optString("authAlgorithm"),
            setOf("md5", "sha256", "hmac-sha256"),
            "md5",
        )
        val authEncoding = normalizeChoice(obj.optString("authEncoding"), setOf("hex", "base64"), "hex")
        val scoreEncoding = normalizeChoice(
            obj.optString("scoreEncoding"),
            setOf(
                "plain", "none", "base64",
                "aes-128-ctr", "aes-128-cbc", "aes-256-ctr", "aes-256-cbc",
                "aes-128-ecb", "aes-256-ecb",
            ),
            "plain",
        )
        val scoreCharset = normalizeChoice(
            obj.optString("scoreCharset"),
            setOf("utf8", "auto", "utf16le", "utf16be", "gbk"),
            "utf8",
        )
        val scoreIvMode = normalizeChoice(
            obj.optString("scoreIvMode"),
            setOf("prefix", "fixed", "none"),
            "prefix",
        )
        val scoreKeyEncoding = normalizeChoice(
            obj.optString("scoreKeyEncoding"),
            setOf("utf8", "hex", "base64"),
            "utf8",
        )
        val scoreIvEncoding = normalizeChoice(
            obj.optString("scoreIvEncoding"),
            setOf("utf8", "hex", "base64"),
            "utf8",
        )
        return CloudPlugin(
            id = id,
            name = obj.optString("name").trim().ifBlank { id },
            api = api,
            base = base,
            key = obj.optString("key").trim(),
            userAgent = resolveUserAgent(obj.optString("userAgent"), api),
            indexPath = indexPath,
            songPath = songPath,
            description = obj.optString("description").trim(),
            indexListPath = obj.optString("indexListPath").trim(),
            songField = obj.optString("songField").trim(),
            authTemplate = obj.optString("authTemplate").trim(),
            authName = obj.optString("authName").trim().ifBlank { "signature" },
            authIn = authIn,
            extraParams = readMap(obj.optJSONObject("extraParams")),
            headers = readMap(obj.optJSONObject("headers")),
            integrity = obj.optString("integrity").trim(),
            indexPages = obj.optInt("indexPages", 0).coerceAtLeast(0),
            indexHeaders = readMap(obj.optJSONObject("indexHeaders")),
            songHeaders = readMap(obj.optJSONObject("songHeaders")),
            connectTimeoutMs = obj.optInt("connectTimeoutMs", 15_000).coerceIn(1_000, 120_000),
            readTimeoutMs = obj.optInt("readTimeoutMs", 30_000).coerceIn(1_000, 120_000),
            followRedirects = obj.optBoolean("followRedirects", false),
            spaceEncoding = spaceEncoding,
            indexMethod = indexMethod,
            songMethod = songMethod,
            indexBody = obj.optString("indexBody"),
            songBody = obj.optString("songBody"),
            indexContentType = obj.optString("indexContentType").ifBlank { "application/x-www-form-urlencoded" },
            songContentType = obj.optString("songContentType").ifBlank { "application/x-www-form-urlencoded" },
            indexParams = readMap(obj.optJSONObject("indexParams")),
            songParams = readMap(obj.optJSONObject("songParams")),
            indexNameField = obj.optString("indexNameField").trim(),
            indexIdField = obj.optString("indexIdField").trim(),
            indexFileSuffix = obj.optString("indexFileSuffix").trim(),
            indexParser = when (obj.optString("indexParser").trim().lowercase()) {
                "stream" -> "stream"
                else -> "json"
            },
            indexCodeField = obj.optString("indexCodeField").trim(),
            indexCodeValues = obj.optString("indexCodeValues").trim(),
            songCodeField = obj.optString("songCodeField").trim(),
            songCodeValues = obj.optString("songCodeValues").trim(),
            indexTotalField = obj.optString("indexTotalField").trim(),
            indexHasMoreField = obj.optString("indexHasMoreField").trim(),
            codeMessageField = obj.optString("codeMessageField").trim().ifBlank { "message,msg" },
            searchParam = obj.optString("searchParam").trim(),
            searchPath = obj.optString("searchPath").trim(),
            searchPageParam = obj.optString("searchPageParam", "page").trim(),
            searchLimitParam = obj.optString("searchLimitParam", "limit").trim(),
            searchHeaders = readMap(obj.optJSONObject("searchHeaders")),
            searchParams = readMap(obj.optJSONObject("searchParams")),
            searchMethod = searchMethod,
            searchBody = obj.optString("searchBody"),
            searchContentType = obj.optString("searchContentType"),
            searchListPath = obj.optString("searchListPath").trim(),
            songNameParam = obj.optString("songNameParam").trim(),
            songIdParam = obj.optString("songIdParam").trim(),
            idPattern = obj.optString("idPattern").trim().ifBlank { "#(\\d+)" },
            authScope = authScope,
            authValueTemplate = obj.optString("authValueTemplate").trim().ifBlank { "{signature}" },
            indexAuthTemplate = obj.optString("indexAuthTemplate").trim(),
            songAuthTemplate = obj.optString("songAuthTemplate").trim(),
            searchAuthTemplate = obj.optString("searchAuthTemplate").trim(),
            indexResponseCharset = indexResponseCharset,
            songResponseCharset = songResponseCharset,
            searchResponseCharset = searchResponseCharset,
            indexVersionPath = obj.optString("indexVersionPath").trim(),
            indexVersionField = obj.optString("indexVersionField").trim(),
            indexVersionHeaders = readMap(obj.optJSONObject("indexVersionHeaders")),
            indexVersionParams = readMap(obj.optJSONObject("indexVersionParams")),
            indexVersionAuthTemplate = obj.optString("indexVersionAuthTemplate").trim(),
            favoritesPath = obj.optString("favoritesPath").trim(),
            favoritesListPath = obj.optString("favoritesListPath").trim(),
            favoritesNameField = obj.optString("favoritesNameField").trim(),
            favoritesIdField = obj.optString("favoritesIdField").trim(),
            favoritesHeaders = readMap(obj.optJSONObject("favoritesHeaders")),
            favoritesParams = readMap(obj.optJSONObject("favoritesParams")),
            favoritesMethod = normalizeChoice(
                obj.optString("favoritesMethod"),
                setOf("get", "post", "put", "patch", "delete"),
                "get",
            ),
            favoritesBody = obj.optString("favoritesBody"),
            favoritesContentType = obj.optString("favoritesContentType").ifBlank {
                "application/x-www-form-urlencoded"
            },
            favoritesResponseCharset = normalizeCharset(
                obj.optString("favoritesResponseCharset"),
                "utf8",
            ),
            favoritesAuthTemplate = obj.optString("favoritesAuthTemplate").trim(),
            favoritesSync = normalizeChoice(
                obj.optString("favoritesSync"),
                setOf("add", "list"),
                "",
            ),
            favoritesSyncPath = normalizePath(obj.optString("favoritesSyncPath"), ""),
            favoritesSyncAddMethod = normalizeChoice(
                obj.optString("favoritesSyncAddMethod"),
                setOf("get", "post", "put", "patch", "delete"),
                "post",
            ),
            favoritesSyncAddBody = obj.optString("favoritesSyncAddBody"),
            favoritesSyncListMethod = normalizeChoice(
                obj.optString("favoritesSyncListMethod"),
                setOf("get", "post", "put", "patch", "delete"),
                "put",
            ),
            favoritesSyncListBody = obj.optString("favoritesSyncListBody"),
            favoritesSyncContentType = obj.optString("favoritesSyncContentType")
                .ifBlank { "application/json" },
            indexPageParam = obj.optString("indexPageParam").trim(),
            indexLimitParam = obj.optString("indexLimitParam").trim(),
            indexStartPage = obj.optInt("indexStartPage", 1).coerceIn(1, 1_000_000),
            indexPageSize = obj.optInt("indexPageSize", 200).coerceIn(1, 5000),
            indexPageDelayMs = obj.optLong("indexPageDelayMs", 0L).coerceIn(0L, 60_000L),
            authAlgorithm = authAlgorithm,
            authEncoding = authEncoding,
            scoreEncoding = scoreEncoding,
            scorePrefix = obj.optString("scorePrefix"),
            scoreKey = obj.optString("scoreKey").trim(),
            scoreKeyEncoding = scoreKeyEncoding,
            scoreIv = obj.optString("scoreIv").trim(),
            scoreIvEncoding = scoreIvEncoding,
            scoreIvMode = scoreIvMode,
            scoreIvLength = obj.optInt("scoreIvLength", 16).coerceIn(1, 32),
            scoreCharset = scoreCharset,
            scoreAllowPlain = obj.optBoolean("scoreAllowPlain", false),
            retryCount = obj.optInt("retryCount", 0).coerceIn(0, 5),
            retryDelayMs = obj.optLong("retryDelayMs", 0L).coerceIn(0L, 60_000L),
            retryBackoff = normalizeChoice(
                obj.optString("retryBackoff"),
                setOf("fixed", "linear", "quadratic"),
                "fixed",
            ),
            forbiddenHint = obj.optString("forbiddenHint").trim(),
            clientVersion = obj.optString("clientVersion").trim(),
        )
    }

    private fun write(ctx: Context, plugin: CloudPlugin) {
        // 敏感字段单独进 Keystore 加密的密钥仓；JSON 只留非敏感配置。
        // TLS 口令由 CloudTls 单独维护，这里原样保留，避免更新插件时把它清掉。
        val prev = PluginVault.read(ctx, plugin.id)
        val secrets = PluginVault.Secrets(
            key = plugin.key,
            scoreKey = plugin.scoreKey,
            scoreIv = plugin.scoreIv,
            tlsPassword = prev?.tlsPassword.orEmpty(),
        )
        if (!PluginVault.write(ctx, plugin.id, secrets)) {
            throw IllegalStateException("密钥仓不可用，无法安全保存插件密钥")
        }
        val obj = JSONObject()
            .put("id", plugin.id)
            .put("name", plugin.name)
            .put("api", plugin.api)
            .put("base", plugin.base)
            .put("userAgent", plugin.userAgent)
            .put("indexPath", plugin.indexPath)
            .put("songPath", plugin.songPath)
            .put("description", plugin.description)
            .put("indexListPath", plugin.indexListPath)
            .put("songField", plugin.songField)
            .put("authTemplate", plugin.authTemplate)
            .put("authName", plugin.authName)
            .put("authIn", plugin.authIn)
            .put("extraParams", writeMap(plugin.extraParams))
            .put("headers", writeMap(plugin.headers))
            .put("integrity", plugin.integrity)
            .put("indexPages", plugin.indexPages)
            .put("indexHeaders", writeMap(plugin.indexHeaders))
            .put("songHeaders", writeMap(plugin.songHeaders))
            .put("connectTimeoutMs", plugin.connectTimeoutMs)
            .put("readTimeoutMs", plugin.readTimeoutMs)
            .put("followRedirects", plugin.followRedirects)
            .put("spaceEncoding", plugin.spaceEncoding)
            .put("indexMethod", plugin.indexMethod)
            .put("songMethod", plugin.songMethod)
            .put("indexBody", plugin.indexBody)
            .put("songBody", plugin.songBody)
            .put("indexContentType", plugin.indexContentType)
            .put("songContentType", plugin.songContentType)
            .put("indexParams", writeMap(plugin.indexParams))
            .put("songParams", writeMap(plugin.songParams))
            .put("indexNameField", plugin.indexNameField)
            .put("indexIdField", plugin.indexIdField)
            .put("indexFileSuffix", plugin.indexFileSuffix)
            .put("indexParser", plugin.indexParser)
            .put("indexCodeField", plugin.indexCodeField)
            .put("indexCodeValues", plugin.indexCodeValues)
            .put("songCodeField", plugin.songCodeField)
            .put("songCodeValues", plugin.songCodeValues)
            .put("indexTotalField", plugin.indexTotalField)
            .put("indexHasMoreField", plugin.indexHasMoreField)
            .put("codeMessageField", plugin.codeMessageField)
            .put("searchParam", plugin.searchParam)
            .put("searchPath", plugin.searchPath)
            .put("searchPageParam", plugin.searchPageParam)
            .put("searchLimitParam", plugin.searchLimitParam)
            .put("searchHeaders", writeMap(plugin.searchHeaders))
            .put("searchParams", writeMap(plugin.searchParams))
            .put("searchMethod", plugin.searchMethod)
            .put("searchBody", plugin.searchBody)
            .put("searchContentType", plugin.searchContentType)
            .put("searchListPath", plugin.searchListPath)
            .put("songNameParam", plugin.songNameParam)
            .put("songIdParam", plugin.songIdParam)
            .put("idPattern", plugin.idPattern)
            .put("authScope", plugin.authScope)
            .put("authValueTemplate", plugin.authValueTemplate)
            .put("indexAuthTemplate", plugin.indexAuthTemplate)
            .put("songAuthTemplate", plugin.songAuthTemplate)
            .put("searchAuthTemplate", plugin.searchAuthTemplate)
            .put("indexResponseCharset", plugin.indexResponseCharset)
            .put("songResponseCharset", plugin.songResponseCharset)
            .put("searchResponseCharset", plugin.searchResponseCharset)
            .put("indexVersionPath", plugin.indexVersionPath)
            .put("indexVersionField", plugin.indexVersionField)
            .put("indexVersionHeaders", writeMap(plugin.indexVersionHeaders))
            .put("indexVersionParams", writeMap(plugin.indexVersionParams))
            .put("indexVersionAuthTemplate", plugin.indexVersionAuthTemplate)
            .put("favoritesPath", plugin.favoritesPath)
            .put("favoritesListPath", plugin.favoritesListPath)
            .put("favoritesNameField", plugin.favoritesNameField)
            .put("favoritesIdField", plugin.favoritesIdField)
            .put("favoritesHeaders", writeMap(plugin.favoritesHeaders))
            .put("favoritesParams", writeMap(plugin.favoritesParams))
            .put("favoritesMethod", plugin.favoritesMethod)
            .put("favoritesBody", plugin.favoritesBody)
            .put("favoritesContentType", plugin.favoritesContentType)
            .put("favoritesResponseCharset", plugin.favoritesResponseCharset)
            .put("favoritesAuthTemplate", plugin.favoritesAuthTemplate)
            .put("favoritesSync", plugin.favoritesSync)
            .put("favoritesSyncPath", plugin.favoritesSyncPath)
            .put("favoritesSyncAddMethod", plugin.favoritesSyncAddMethod)
            .put("favoritesSyncAddBody", plugin.favoritesSyncAddBody)
            .put("favoritesSyncListMethod", plugin.favoritesSyncListMethod)
            .put("favoritesSyncListBody", plugin.favoritesSyncListBody)
            .put("favoritesSyncContentType", plugin.favoritesSyncContentType)
            .put("indexPageParam", plugin.indexPageParam)
            .put("indexLimitParam", plugin.indexLimitParam)
            .put("indexStartPage", plugin.indexStartPage)
            .put("indexPageSize", plugin.indexPageSize)
            .put("indexPageDelayMs", plugin.indexPageDelayMs)
            .put("authAlgorithm", plugin.authAlgorithm)
            .put("authEncoding", plugin.authEncoding)
            .put("scoreEncoding", plugin.scoreEncoding)
            .put("scorePrefix", plugin.scorePrefix)
            .put("scoreKeyEncoding", plugin.scoreKeyEncoding)
            .put("scoreIvEncoding", plugin.scoreIvEncoding)
            .put("scoreIvMode", plugin.scoreIvMode)
            .put("scoreIvLength", plugin.scoreIvLength)
            .put("scoreCharset", plugin.scoreCharset)
            .put("scoreAllowPlain", plugin.scoreAllowPlain)
            .put("retryCount", plugin.retryCount)
            .put("retryDelayMs", plugin.retryDelayMs)
            .put("retryBackoff", plugin.retryBackoff)
            .put("forbiddenHint", plugin.forbiddenHint)
            .put("clientVersion", plugin.clientVersion)
            .put("keyVerifiedAt", plugin.keyVerifiedAt)
            .put("keyFingerprint", plugin.keyFingerprint)
        val dest = File(root(ctx), "${plugin.id}.json")
        val tmp = File(root(ctx), ".${plugin.id}.tmp")
        tmp.writeText(obj.toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
    }

    private fun readJson(ctx: Context, file: File): CloudPlugin {
        val obj = JSONObject(file.readText(Charsets.UTF_8))
        val api = obj.optString("api").trim().lowercase()
        require(api.isNotBlank() && api.matches(Regex("[a-z0-9._-]{1,40}"))) { "api 不合法: $api" }
        val base = obj.optString("base").trim().trimEnd('/')
        val uri = runCatching { URI(base) }.getOrNull()
        require(CloudPlugin.baseAllowed(base, true)) { "base 必须是 http(s):// 地址" }
        val spaceEncoding = resolveSpaceEncoding(obj.optString("spaceEncoding"), api)
        val indexPath = normalizePath(obj.optString("indexPath"), CloudPlugin.defaultIndexPath(api))
        val songPath = normalizePath(obj.optString("songPath"), CloudPlugin.defaultSongPath(api))
        // 这里只用于判断是否需要显式路径；不是 api 白名单，未知 api 会走通用适配器。
        val builtInApis = setOf("chumeng", "sanhua", "xiaoyu")
        if (api !in builtInApis) {
            require(indexPath.isNotBlank() && songPath.isNotBlank()) {
                "自定义 api 必须声明 indexPath 和 songPath"
            }
        }
        val indexMethod = normalizeChoice(obj.optString("indexMethod"), setOf("get", "post", "put", "patch", "delete"), "get")
        val songMethod = normalizeChoice(obj.optString("songMethod"), setOf("get", "post", "put", "patch", "delete"), "get")
        val searchMethod = normalizeChoice(obj.optString("searchMethod"), setOf("get", "post", "put", "patch", "delete"), indexMethod)
        val authScope = normalizeChoice(
            obj.optString("authScope"),
            setOf("song", "index", "search", "favorites", "version", "all"),
            "song",
        )
        val indexResponseCharset = normalizeCharset(obj.optString("indexResponseCharset"), "utf8")
        val songResponseCharset = normalizeCharset(obj.optString("songResponseCharset"), "utf8")
        val searchResponseCharset = normalizeCharset(obj.optString("searchResponseCharset"), "utf8")
        val authAlgorithm = normalizeChoice(obj.optString("authAlgorithm"), setOf("md5", "sha256", "hmac-sha256"), "md5")
        val authEncoding = normalizeChoice(obj.optString("authEncoding"), setOf("hex", "base64"), "hex")
        val scoreEncoding = normalizeChoice(
            obj.optString("scoreEncoding"),
            setOf(
                "plain", "none", "base64",
                "aes-128-ctr", "aes-128-cbc", "aes-256-ctr", "aes-256-cbc",
                "aes-128-ecb", "aes-256-ecb",
            ),
            "plain",
        )
        val scoreCharset = normalizeChoice(
            obj.optString("scoreCharset"),
            setOf("utf8", "auto", "utf16le", "utf16be", "gbk"),
            "utf8",
        )
        val scoreIvMode = normalizeChoice(obj.optString("scoreIvMode"), setOf("prefix", "fixed", "none"), "prefix")
        val scoreKeyEncoding = normalizeChoice(obj.optString("scoreKeyEncoding"), setOf("utf8", "hex", "base64"), "utf8")
        val scoreIvEncoding = normalizeChoice(obj.optString("scoreIvEncoding"), setOf("utf8", "hex", "base64"), "utf8")
        val plugin = CloudPlugin(
            id = safeId(obj.optString("id")),
            name = obj.optString("name").trim().ifBlank { safeId(obj.optString("id")) },
            api = api,
            base = base,
            key = obj.optString("key").trim(),
            userAgent = resolveUserAgent(obj.optString("userAgent"), api),
            indexPath = indexPath,
            songPath = songPath,
            description = obj.optString("description").trim(),
            indexListPath = obj.optString("indexListPath").trim(),
            songField = obj.optString("songField").trim(),
            authTemplate = obj.optString("authTemplate").trim(),
            authName = obj.optString("authName").trim().ifBlank { "signature" },
            authIn = obj.optString("authIn").trim().lowercase().ifBlank { "query" },
            extraParams = readMap(obj.optJSONObject("extraParams")),
            headers = readMap(obj.optJSONObject("headers")),
            integrity = obj.optString("integrity").trim(),
            indexPages = obj.optInt("indexPages", 0).coerceAtLeast(0),
            indexHeaders = readMap(obj.optJSONObject("indexHeaders")),
            songHeaders = readMap(obj.optJSONObject("songHeaders")),
            connectTimeoutMs = obj.optInt("connectTimeoutMs", 15_000).coerceIn(1_000, 120_000),
            readTimeoutMs = obj.optInt("readTimeoutMs", 30_000).coerceIn(1_000, 120_000),
            followRedirects = obj.optBoolean("followRedirects", false),
            spaceEncoding = spaceEncoding,
            indexMethod = indexMethod,
            songMethod = songMethod,
            indexBody = obj.optString("indexBody"),
            songBody = obj.optString("songBody"),
            indexContentType = obj.optString("indexContentType").ifBlank { "application/x-www-form-urlencoded" },
            songContentType = obj.optString("songContentType").ifBlank { "application/x-www-form-urlencoded" },
            indexParams = readMap(obj.optJSONObject("indexParams")),
            songParams = readMap(obj.optJSONObject("songParams")),
            indexNameField = obj.optString("indexNameField").trim(),
            indexIdField = obj.optString("indexIdField").trim(),
            indexFileSuffix = obj.optString("indexFileSuffix").trim(),
            indexParser = when (obj.optString("indexParser").trim().lowercase()) {
                "stream" -> "stream"
                else -> "json"
            },
            indexCodeField = obj.optString("indexCodeField").trim(),
            indexCodeValues = obj.optString("indexCodeValues").trim(),
            songCodeField = obj.optString("songCodeField").trim(),
            songCodeValues = obj.optString("songCodeValues").trim(),
            indexTotalField = obj.optString("indexTotalField").trim(),
            indexHasMoreField = obj.optString("indexHasMoreField").trim(),
            codeMessageField = obj.optString("codeMessageField").trim().ifBlank { "message,msg" },
            searchParam = obj.optString("searchParam").trim(),
            searchPath = obj.optString("searchPath").trim(),
            searchPageParam = obj.optString("searchPageParam", "page").trim(),
            searchLimitParam = obj.optString("searchLimitParam", "limit").trim(),
            searchHeaders = readMap(obj.optJSONObject("searchHeaders")),
            searchParams = readMap(obj.optJSONObject("searchParams")),
            searchMethod = searchMethod,
            searchBody = obj.optString("searchBody"),
            searchContentType = obj.optString("searchContentType"),
            searchListPath = obj.optString("searchListPath").trim(),
            songNameParam = obj.optString("songNameParam").trim(),
            songIdParam = obj.optString("songIdParam").trim(),
            idPattern = obj.optString("idPattern").trim().ifBlank { "#(\\d+)" },
            authScope = authScope,
            authValueTemplate = obj.optString("authValueTemplate").trim().ifBlank { "{signature}" },
            indexAuthTemplate = obj.optString("indexAuthTemplate").trim(),
            songAuthTemplate = obj.optString("songAuthTemplate").trim(),
            searchAuthTemplate = obj.optString("searchAuthTemplate").trim(),
            indexResponseCharset = indexResponseCharset,
            songResponseCharset = songResponseCharset,
            searchResponseCharset = searchResponseCharset,
            indexVersionPath = obj.optString("indexVersionPath").trim(),
            indexVersionField = obj.optString("indexVersionField").trim(),
            indexVersionHeaders = readMap(obj.optJSONObject("indexVersionHeaders")),
            indexVersionParams = readMap(obj.optJSONObject("indexVersionParams")),
            indexVersionAuthTemplate = obj.optString("indexVersionAuthTemplate").trim(),
            favoritesPath = obj.optString("favoritesPath").trim(),
            favoritesListPath = obj.optString("favoritesListPath").trim(),
            favoritesNameField = obj.optString("favoritesNameField").trim(),
            favoritesIdField = obj.optString("favoritesIdField").trim(),
            favoritesHeaders = readMap(obj.optJSONObject("favoritesHeaders")),
            favoritesParams = readMap(obj.optJSONObject("favoritesParams")),
            favoritesMethod = normalizeChoice(
                obj.optString("favoritesMethod"),
                setOf("get", "post", "put", "patch", "delete"),
                "get",
            ),
            favoritesBody = obj.optString("favoritesBody"),
            favoritesContentType = obj.optString("favoritesContentType").ifBlank {
                "application/x-www-form-urlencoded"
            },
            favoritesResponseCharset = normalizeCharset(
                obj.optString("favoritesResponseCharset"),
                "utf8",
            ),
            favoritesAuthTemplate = obj.optString("favoritesAuthTemplate").trim(),
            favoritesSync = normalizeChoice(
                obj.optString("favoritesSync"),
                setOf("add", "list"),
                "",
            ),
            favoritesSyncPath = normalizePath(obj.optString("favoritesSyncPath"), ""),
            favoritesSyncAddMethod = normalizeChoice(
                obj.optString("favoritesSyncAddMethod"),
                setOf("get", "post", "put", "patch", "delete"),
                "post",
            ),
            favoritesSyncAddBody = obj.optString("favoritesSyncAddBody"),
            favoritesSyncListMethod = normalizeChoice(
                obj.optString("favoritesSyncListMethod"),
                setOf("get", "post", "put", "patch", "delete"),
                "put",
            ),
            favoritesSyncListBody = obj.optString("favoritesSyncListBody"),
            favoritesSyncContentType = obj.optString("favoritesSyncContentType")
                .ifBlank { "application/json" },
            indexPageParam = obj.optString("indexPageParam").trim(),
            indexLimitParam = obj.optString("indexLimitParam").trim(),
            indexStartPage = obj.optInt("indexStartPage", 1).coerceIn(1, 1_000_000),
            indexPageSize = obj.optInt("indexPageSize", 200).coerceIn(1, 5000),
            indexPageDelayMs = obj.optLong("indexPageDelayMs", 0L).coerceIn(0L, 60_000L),
            authAlgorithm = authAlgorithm,
            authEncoding = authEncoding,
            scoreEncoding = scoreEncoding,
            scorePrefix = obj.optString("scorePrefix"),
            scoreKey = obj.optString("scoreKey").trim(),
            scoreKeyEncoding = scoreKeyEncoding,
            scoreIv = obj.optString("scoreIv").trim(),
            scoreIvEncoding = scoreIvEncoding,
            scoreIvMode = scoreIvMode,
            scoreIvLength = obj.optInt("scoreIvLength", 16).coerceIn(1, 32),
            scoreCharset = scoreCharset,
            scoreAllowPlain = obj.optBoolean("scoreAllowPlain", false),
            retryCount = obj.optInt("retryCount", 0).coerceIn(0, 5),
            retryDelayMs = obj.optLong("retryDelayMs", 0L).coerceIn(0L, 60_000L),
            retryBackoff = normalizeChoice(
                obj.optString("retryBackoff"),
                setOf("fixed", "linear", "quadratic"),
                "fixed",
            ),
            forbiddenHint = obj.optString("forbiddenHint").trim(),
            clientVersion = obj.optString("clientVersion").trim(),
            keyVerifiedAt = obj.optLong("keyVerifiedAt", 0L),
            keyFingerprint = obj.optString("keyFingerprint").trim(),
        )

        // 密钥统一放在 Keystore 加密的密钥仓里；旧版明文插件在这里迁移一次。
        val stored = PluginVault.read(ctx, plugin.id)
        if (stored != null) {
            return plugin.copy(key = stored.key, scoreKey = stored.scoreKey, scoreIv = stored.scoreIv)
        }
        val legacyKey = obj.optString("key").trim()
        val legacyScoreKey = obj.optString("scoreKey").trim()
        val legacyScoreIv = obj.optString("scoreIv").trim()
        if (legacyKey.isBlank() && legacyScoreKey.isBlank() && legacyScoreIv.isBlank()) return plugin

        val migrated = plugin.copy(
            key = legacyKey,
            scoreKey = legacyScoreKey,
            scoreIv = legacyScoreIv,
        )
        if (PluginVault.write(
                ctx,
                plugin.id,
                PluginVault.Secrets(legacyKey, legacyScoreKey, legacyScoreIv),
            )
        ) {
            // 迁移成功后重写 JSON，把明文密钥去掉；失败就保留旧文件，下次启动再试
            runCatching { write(ctx, migrated) }.onFailure {
                Logx.log("云曲库", "插件 ${plugin.id} 密钥迁移后清理失败：${it.message}")
            }
        } else {
            Logx.log("云曲库", "插件 ${plugin.id} 的密钥仓不可用，暂保留明文")
        }
        return migrated
    }

    /** 旧版安装文件里可能还是 SkyfireCloud/1.0；按 api 补成来源 App 的 UA。 */
    private fun resolveUserAgent(raw: String, api: String): String {
        val ua = raw.trim()
        return if (
            ua.isBlank() ||
            ua == "SkyfireCloud/1.0" ||
            (api == "sanhua" && ua == "MyAppUserAgent") ||
            (api == "xiaoyu" && ua == "okhttp/4.12.0")
        ) {
            CloudPlugin.defaultUserAgent(api)
        } else ua
    }

    private fun resolveSpaceEncoding(raw: String, api: String): String {
        val value = raw.trim().lowercase()
        return if (value == "plus" || value == "percent") value
        else CloudPlugin.defaultSpaceEncoding(api)
    }

    private fun normalizeCharset(raw: String, fallback: String): String =
        normalizeChoice(raw, setOf("utf8", "auto", "utf16le", "utf16be", "gbk", "gb18030"), fallback)

    private fun normalizeChoice(raw: String, allowed: Set<String>, fallback: String): String {
        val value = raw.trim().lowercase()
        if (value.isNotBlank() && value !in allowed) {
            Logx.log("云曲库", "未知取值「$value」，回落成「$fallback」")
        }
        return if (value in allowed) value else fallback
    }

    private fun readMap(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out[k] = obj.optString(k)
        }
        return out
    }

    private fun writeMap(map: Map<String, String>): JSONObject {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj
    }

    private fun normalizePath(value: String, fallback: String): String {
        val v = value.trim()
        if (v.isBlank()) return fallback
        return "/" + v.trimStart('/')
    }

    private fun safeId(value: String): String =
        value.trim().lowercase().replace(Regex("[^a-z0-9._-]"), "_").take(40).trim('_', '.', '-')

    private fun ZipInputStream.readLimitedBytes(limit: Int, label: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (true) {
            val n = read(buf)
            if (n <= 0) break
            total += n
            if (total > limit) throw IllegalArgumentException("$label 超过 ${limit / 1024}KB")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun ZipInputStream.readLimited(limit: Int): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (true) {
            val n = read(buf)
            if (n <= 0) break
            total += n
            if (total > limit) throw IllegalArgumentException("$MANIFEST 超过 ${limit / 1024}KB")
            out.write(buf, 0, n)
        }
        return out.toString("UTF-8")
    }
}
