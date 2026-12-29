package com.skyfire.piano.data

import android.content.Context
import com.skyfire.piano.platform.Logx

/**
 * 云曲库插件的静态校验 + 联网自检。
 *
 * 目的：让插件作者在分发前能自己发现「字段互相矛盾」的问题，而不是等用户装上后
 * 看到空列表、401 或解密失败。静态校验不联网，安装时会拒绝 ERROR 级问题；
 * 自检会真实请求索引、搜索、收藏、版本与第一首谱面，把每一步的结果列出来。
 */
object CloudPluginCheck {

    enum class Level(val label: String) {
        ERROR("错误"),
        WARN("注意"),
        OK("通过"),
        INFO("信息"),
    }

    data class Item(
        val level: Level,
        val title: String,
        val detail: String,
    )

    data class Report(
        val pluginName: String,
        val items: List<Item>,
    ) {
        val errors: Int get() = items.count { it.level == Level.ERROR }
        val warnings: Int get() = items.count { it.level == Level.WARN }
        val ok: Boolean get() = errors == 0
    }

    private val PLACEHOLDERS = setOf(
        "name", "nameOnly", "id", "key", "integrity", "clientVersion",
        "deviceName", "timestamp", "timestampMs", "timestampSec", "nonce",
        "uuid", "path", "method", "query", "keyword", "signature",
        "favorite", "favoriteJson", "favorites",
    )

    /** 安装前使用的纯静态校验；ERROR 会阻止安装。 */
    fun validate(plugin: CloudPlugin): List<Item> = buildList {
        fun error(title: String, detail: String) = add(Item(Level.ERROR, title, detail))
        fun warn(title: String, detail: String) = add(Item(Level.WARN, title, detail))
        fun ok(title: String, detail: String) = add(Item(Level.OK, title, detail))
        fun info(title: String, detail: String) = add(Item(Level.INFO, title, detail))

        if (!plugin.indexPath.startsWith("/")) error("索引路径", "indexPath 必须以 / 开头")
        if (!plugin.songPath.startsWith("/")) error("取谱路径", "songPath 必须以 / 开头")
        if (plugin.indexPath == plugin.songPath) {
            warn("路径重复", "indexPath 和 songPath 相同，请确认不是漏改")
        }

        val aes = plugin.scoreEncoding.startsWith("aes")
        if (aes && plugin.scoreKey.isBlank() && plugin.key.isBlank()) {
            error("谱面解密", "scoreEncoding=$plugin.scoreEncoding，但 scoreKey 和 key 都为空")
        }
        if (plugin.scoreIvMode == "fixed" && plugin.scoreIv.isBlank()) {
            error("固定 IV", "scoreIvMode=fixed，但 scoreIv 为空")
        }
        if (aes && plugin.scoreIvMode == "prefix" && plugin.scoreIvLength <= 0) {
            error("前缀 IV", "scoreIvMode=prefix，但 scoreIvLength 必须大于 0")
        }
        if (!aes && plugin.scoreEncoding != "base64" && plugin.scoreKey.isNotBlank()) {
            warn("scoreKey 未使用", "scoreEncoding=$plugin.scoreEncoding 时 scoreKey 不会生效")
        }
        if (plugin.scoreEncoding != "plain" && plugin.scoreEncoding != "none" && plugin.scorePrefix.isBlank()) {
            info("谱面前缀", "未声明 scorePrefix；AES 模式会尝试自动剥 v1:/v2:")
        }

        val regex = runCatching { Regex(plugin.idPattern.ifBlank { "#(\\d+)" }) }.getOrNull()
        if (regex == null) {
            error("idPattern", "不是合法正则：${plugin.idPattern}")
        } else if (regex.toPattern().matcher("").groupCount() < 1) {
            error("idPattern", "必须包含一个捕获组，例如 #(\\d+)")
        }

        if (plugin.indexPageParam.isBlank() &&
            (plugin.indexPages > 1 || plugin.indexLimitParam.isNotBlank())
        ) {
            warn(
                "分页未启用",
                "indexPages/indexLimitParam 已声明，但 indexPageParam 为空；服务端不会收到页码。需要翻页请设置 indexPageParam",
            )
        }
        if (plugin.indexPageParam.isNotBlank() && plugin.indexPageSize <= 0) {
            error("分页大小", "indexPageSize 必须大于 0")
        }
        if (plugin.indexPageParam.isNotBlank() && plugin.indexPageSize > 2000) {
            warn("每页过大", "indexPageSize=${plugin.indexPageSize}，首屏可能很慢，建议 200 左右")
        }
        if (plugin.retryCount > 0 && plugin.retryDelayMs == 0L) {
            warn("重试过密", "retryCount>0 但 retryDelayMs=0，容易连续撞 429")
        }

        // searchMethod / searchPageParam / searchLimitParam 有默认值，不能作为「配了搜索」的依据
        val hasSearch = plugin.searchPath.isNotBlank() ||
            plugin.searchHeaders.isNotEmpty() || plugin.searchParams.isNotEmpty() ||
            plugin.searchBody.isNotBlank() || plugin.searchListPath.isNotBlank()
        if (hasSearch && plugin.searchParam.isBlank()) {
            warn("搜索未启用", "配置了 search* 字段，但 searchParam 为空；服务端搜索不会发送")
        }
        if (plugin.searchParam.isNotBlank() && plugin.searchPath.isBlank()) {
            info("搜索路径", "searchPath 为空，搜索会复用 indexPath")
        }

        val hasFavorites = plugin.favoritesListPath.isNotBlank() ||
            plugin.favoritesNameField.isNotBlank() || plugin.favoritesIdField.isNotBlank() ||
            plugin.favoritesHeaders.isNotEmpty() || plugin.favoritesParams.isNotEmpty() ||
            plugin.favoritesBody.isNotBlank() || plugin.favoritesMethod.uppercase() != "GET"
        if (plugin.favoritesPath.isBlank() && hasFavorites) {
            warn("收藏字段未启用", "配置了 favorites* 字段，但 favoritesPath 为空")
        }
        if (plugin.favoritesPath.isNotBlank() && plugin.favoritesListPath.isBlank()) {
            info("收藏结构", "favoritesListPath 为空，会按根数组解析")
        }
        if (plugin.favoritesMethod.uppercase() == "GET" && plugin.favoritesBody.isNotBlank()) {
            warn("收藏请求体", "favoritesMethod=GET 时 favoritesBody 不会发送")
        }
        if (plugin.favoritesSync.isNotBlank() &&
            plugin.favoritesSyncPath.isBlank() && plugin.favoritesPath.isBlank()
        ) {
            warn("收藏写回", "已声明 favoritesSync，但没有 favoritesSyncPath 或 favoritesPath")
        }
        if (plugin.favoritesSync.isNotBlank() &&
            plugin.favoritesSyncAddMethod.uppercase() == "GET"
        ) {
            warn("收藏写回", "favoritesSyncAddMethod=GET，新加收藏的请求体不会发送")
        }
        if (plugin.favoritesSync.isNotBlank() &&
            plugin.favoritesSyncListMethod.uppercase() == "GET"
        ) {
            warn("收藏写回", "favoritesSyncListMethod=GET，完整列表的请求体不会发送")
        }
        if (plugin.indexVersionField.isNotBlank() && plugin.indexVersionPath.isBlank()) {
            warn("版本字段未启用", "indexVersionField 已设置，但 indexVersionPath 为空")
        }

        val songUsesId = plugin.songPath.contains("{id}") ||
            plugin.songParams.values.any { it.contains("{id}") } ||
            plugin.songBody.contains("{id}")
        if (plugin.songIdParam.isNotBlank() && plugin.indexIdField.isBlank() && !songUsesId) {
            warn("取谱 id 为空", "songIdParam 已设置，但索引没有 indexIdField，路径/参数也没用 {id}")
        }
        if (plugin.indexIdField.isNotBlank() && plugin.songIdParam.isBlank() && !songUsesId) {
            warn("索引 id 未使用", "indexIdField 已设置，但取谱没有 songIdParam 或 {id}，id 会被丢弃")
        }
        if (plugin.indexNameField.isBlank() && plugin.indexIdField.isNotBlank()) {
            warn("索引对象", "indexIdField 已设置但 indexNameField 为空，对象项可能取不到曲名")
        }

        if (plugin.authTemplate.isBlank() && plugin.indexAuthTemplate.isBlank() &&
            plugin.songAuthTemplate.isBlank() && plugin.searchAuthTemplate.isBlank() &&
            plugin.favoritesAuthTemplate.isBlank() && plugin.indexVersionAuthTemplate.isBlank() &&
            plugin.key.isNotBlank() && !usesKey(plugin)
        ) {
            warn("密钥未使用", "设置了 key，但签名模板、请求头、参数和 body 都没有用到 {key}")
        }
        if (plugin.authAlgorithm == "hmac-sha256" && plugin.key.isBlank()) {
            warn("HMAC 密钥", "authAlgorithm=hmac-sha256，但 key 为空")
        }
        if (plugin.indexMethod.uppercase() == "GET" && plugin.indexBody.isNotBlank()) {
            warn("索引请求体", "indexMethod=GET 时 indexBody 不会发送")
        }
        if (plugin.songMethod.uppercase() == "GET" && plugin.songBody.isNotBlank()) {
            warn("取谱请求体", "songMethod=GET 时 songBody 不会发送")
        }
        if (plugin.name.length > 24) {
            warn("显示名过长", "name 有 ${plugin.name.length} 个字符，列表/页签可能被截断")
        }

        val templates = listOf(
            "authTemplate" to plugin.authTemplate,
            "indexAuthTemplate" to plugin.indexAuthTemplate,
            "songAuthTemplate" to plugin.songAuthTemplate,
            "searchAuthTemplate" to plugin.searchAuthTemplate,
            "favoritesAuthTemplate" to plugin.favoritesAuthTemplate,
            "indexVersionAuthTemplate" to plugin.indexVersionAuthTemplate,
            "authValueTemplate" to plugin.authValueTemplate,
            "indexBody" to plugin.indexBody,
            "songBody" to plugin.songBody,
            "searchBody" to plugin.searchBody,
            "favoritesBody" to plugin.favoritesBody,
            "favoritesSyncAddBody" to plugin.favoritesSyncAddBody,
            "favoritesSyncListBody" to plugin.favoritesSyncListBody,
        )
        val unknown = templates.flatMap { (name, text) ->
            Regex("""\{([a-zA-Z][a-zA-Z0-9_]*)\}""").findAll(text)
                .map { it.groupValues[1] }
                .filter { it !in PLACEHOLDERS }
                .map { "$name: {$it}" }
                .toList()
        }.distinct()
        if (unknown.isNotEmpty()) {
            warn("未知占位符", "这些占位符不会被替换：${unknown.joinToString("、")}")
        }

        if (plugin.keyVerifiedAt <= 0 && plugin.key.isNotBlank()) {
            warn("密钥未验证", "密钥尚未通过服务器校验；可用「自检」确认")
        }
        if (isEmpty()) {
            ok("静态配置", "未发现字段冲突")
        }
    }

    /**
     * key 是否真的会进入某个请求。规范里 headers / params / body / 路径 / 签名模板
     * 都支持 `{key}` 占位符，所以不能只看 authTemplate；否则「X-Api-Key: {key}」
     * 这种最普通的静态密钥插件会被误报成「密钥未使用」。
     */
    private fun usesKey(plugin: CloudPlugin): Boolean {
        val texts = buildList {
            add(plugin.indexPath); add(plugin.songPath); add(plugin.searchPath)
            add(plugin.indexBody); add(plugin.songBody)
            add(plugin.searchBody); add(plugin.favoritesBody)
            add(plugin.favoritesSyncAddBody); add(plugin.favoritesSyncListBody)
            add(plugin.authTemplate)
            add(plugin.indexAuthTemplate); add(plugin.songAuthTemplate)
            add(plugin.searchAuthTemplate); add(plugin.favoritesAuthTemplate)
            add(plugin.indexVersionAuthTemplate)
            addAll(plugin.headers.values)
            addAll(plugin.indexHeaders.values); addAll(plugin.songHeaders.values)
            addAll(plugin.searchHeaders.values); addAll(plugin.favoritesHeaders.values)
            addAll(plugin.indexVersionHeaders.values)
            addAll(plugin.extraParams.values)
            addAll(plugin.indexParams.values); addAll(plugin.songParams.values)
            addAll(plugin.searchParams.values); addAll(plugin.favoritesParams.values)
            addAll(plugin.indexVersionParams.values)
        }
        return texts.any { it.contains("{key}") }
    }

    /** 联网自检；所有异常都转成报告项，不向 UI 抛。 */
    fun run(ctx: Context, plugin: CloudPlugin): Report {
        val items = validate(plugin).toMutableList()
        fun add(level: Level, title: String, detail: String) = items.add(Item(level, title, detail))

        val tls = CloudTls.status(ctx, plugin.id)
        add(
            if (tls.configured) Level.OK else Level.INFO,
            "TLS",
            when {
                tls.hasCa && tls.hasClientCert -> "已配置自签 CA + 客户端证书"
                tls.hasCa -> "已配置自签 CA"
                tls.hasClientCert -> "已配置客户端证书（无自签 CA）"
                else -> "使用 Android 系统 CA"
            },
        )

        val api = CloudApis.forPlugin(plugin)
        var first: String? = null

        runCatching { api.probeKey() }
            .onSuccess { check ->
                val (level, detail) = when (check) {
                    is KeyCheck.Verified -> Level.OK to "通过（${check.via}）"
                    is KeyCheck.NotUsed -> Level.INFO to check.message
                    is KeyCheck.Unreachable -> Level.WARN to "暂时无法验证：${check.message}"
                    is KeyCheck.Rejected -> Level.ERROR to "被服务器拒绝：${check.message}"
                    KeyCheck.NoKey -> Level.INFO to "未声明密钥"
                }
                add(level, "密钥校验", detail)
            }
            .onFailure { add(Level.WARN, "密钥校验", it.message ?: "请求失败") }

        val started = android.os.SystemClock.uptimeMillis()
        runCatching { api.list() }
            .onSuccess { names ->
                first = names.firstOrNull()
                val ms = android.os.SystemClock.uptimeMillis() - started
                if (names.isEmpty()) {
                    add(Level.ERROR, "索引", "返回 0 首；检查 indexPath / indexListPath / 业务码字段")
                } else {
                    add(
                        Level.OK,
                        "索引",
                        "${names.size} 首，${ms}ms；首项：${names.first().take(60)}",
                    )
                }
            }
            .onFailure { add(Level.ERROR, "索引", it.message ?: "请求失败") }

        if (api.canSearch && first != null) {
            runCatching { api.search(first!!.take(8), page = 1, limit = 20) }
                .onSuccess { found ->
                    add(
                        if (found.isEmpty()) Level.WARN else Level.OK,
                        "搜索",
                        if (found.isEmpty()) "返回 0 条；确认 searchParam / searchPath / 业务码"
                        else "返回 ${found.size} 条",
                    )
                }
                .onFailure { add(Level.WARN, "搜索", it.message ?: "请求失败") }
        } else if (plugin.searchParam.isNotBlank()) {
            add(Level.INFO, "搜索", "未取到首曲，跳过搜索自检")
        }

        if (api.canRemoteFavorites) {
            runCatching { api.remoteFavorites() }
                .onSuccess { add(Level.OK, "云端收藏", "${it.size} 首") }
                .onFailure { add(Level.WARN, "云端收藏", it.message ?: "请求失败") }
        }

        if (plugin.favoritesSync.isNotBlank()) {
            val mode = when (plugin.favoritesSync.lowercase()) {
                "list" -> "写回模式：收藏列表"
                else -> "写回模式：新加收藏（取消同步列表）"
            }
            add(Level.INFO, "收藏接口已启用", mode)
        }

        if (plugin.indexVersionPath.isNotBlank()) {
            runCatching { api.indexVersion() }
                .onSuccess { add(Level.OK, "索引版本", it ?: "接口返回空") }
                .onFailure { add(Level.WARN, "索引版本", it.message ?: "请求失败") }
        }

        val song = first
        if (song != null) {
            runCatching { api.fetch(song) }
                .onSuccess { text ->
                    val trimmed = text.trimStart()
                    val looksLikeSheet = trimmed.startsWith("{") || trimmed.startsWith("[") ||
                        trimmed.contains("\"notes\"") || trimmed.contains("songNotes")
                    add(
                        if (looksLikeSheet) Level.OK else Level.WARN,
                        "取谱",
                        "${text.length} 字符" + if (looksLikeSheet) "，结构看起来是谱面" else "，内容不像 JSON 谱面",
                    )
                }
                .onFailure { add(Level.ERROR, "取谱", it.message ?: "请求失败") }
        }

        Logx.log("云曲库", "自检 ${plugin.id}: errors=${items.count { it.level == Level.ERROR }} warnings=${items.count { it.level == Level.WARN }}")
        return Report(plugin.name, items)
    }
}
