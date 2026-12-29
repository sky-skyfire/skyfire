package com.skyfire.piano.data

import java.net.HttpURLConnection

/**
 * 按插件的 TLS 配置（自签 CA / mTLS）在请求前装 SSLSocketFactory。
 * 实现在 App 的 CloudTls（依赖 Context + Android 证书目录），这里只留挂点。
 */
object CloudTlsHook {
    @Volatile
    var applier: (HttpURLConnection, String, CloudPlugin) -> Unit = { _, _, _ -> }

    fun apply(conn: HttpURLConnection, url: String, plugin: CloudPlugin) = applier(conn, url, plugin)
}
