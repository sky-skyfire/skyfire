package com.skyfire.piano.data

import android.content.Context
import android.util.Log
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManager
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * 每个云曲库插件独立的可选 TLS。
 *
 * 证书由用户在「云曲库 → 插件 → TLS」里导入，存在
 * filesDir/cloud_plugins/tls/<pluginId>/ 下；APK 不内置 CA，
 * 不写 Android 系统证书库，也不影响其它云曲库插件。
 *
 * 只有配置了 CA 或客户端证书的插件才会换 SSLContext；默认仍走系统 TLS。
 */
object CloudTls {

    private const val TAG = "CloudTls"
    private const val ROOT = "cloud_plugins/tls"
    private const val CA_NAME = "ca.pem"
    private const val P12_NAME = "client.p12"
    private const val PW_NAME = "client.pass"

    data class Status(val hasCa: Boolean, val hasClientCert: Boolean) {
        val configured: Boolean get() = hasCa || hasClientCert
    }

    @Volatile
    private var appContext: Context? = null

    private val factories = HashMap<String, SSLSocketFactory?>()

    /** App 启动时只保存 applicationContext 供按需读取证书，不做任何信任配置。 */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun dir(context: Context, pluginId: String): File =
        File(context.filesDir, "$ROOT/$pluginId")

    fun caFile(context: Context, pluginId: String): File = File(dir(context, pluginId), CA_NAME)

    fun clientFile(context: Context, pluginId: String): File = File(dir(context, pluginId), P12_NAME)

    private fun passwordFile(context: Context, pluginId: String): File = File(dir(context, pluginId), PW_NAME)

    fun status(context: Context, pluginId: String): Status = Status(
        hasCa = caFile(context, pluginId).isFile,
        hasClientCert = clientFile(context, pluginId).isFile,
    )

    fun installCa(context: Context, pluginId: String, bytes: ByteArray) {
        parseCertificate(bytes) // 先验证，再写盘
        val dir = dir(context, pluginId)
        dir.mkdirs()
        val tmp = File(dir, "$CA_NAME.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(File(dir, CA_NAME))) {
            tmp.copyTo(File(dir, CA_NAME), overwrite = true)
            tmp.delete()
        }
        invalidate(pluginId)
    }

    /**
     * 客户端证书可选。password 只保存在 App 私有目录，供 SSLContext 加载 p12。
     * 空口令可以导入无密码 p12；有密码的 p12 必须输入正确口令，否则这里会抛异常。
     */
    fun installClientCert(context: Context, pluginId: String, bytes: ByteArray, password: String) {
        val ks = KeyStore.getInstance("PKCS12").apply {
            load(ByteArrayInputStream(bytes), password.toCharArray())
        }
        KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(ks, password.toCharArray())
        }
        val dir = dir(context, pluginId)
        dir.mkdirs()
        val tmp = File(dir, "$P12_NAME.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(File(dir, P12_NAME))) {
            tmp.copyTo(File(dir, P12_NAME), overwrite = true)
            tmp.delete()
        }
        if (!PluginVault.updateTlsPassword(context, pluginId, password)) {
            throw IllegalStateException("密钥仓不可用，无法安全保存证书口令")
        }
        runCatching { passwordFile(context, pluginId).delete() }
        invalidate(pluginId)
    }

    fun clear(context: Context, pluginId: String) {
        runCatching { dir(context, pluginId).deleteRecursively() }
        invalidate(pluginId)
    }

    /**
     * 只对这个插件的 base host 应用自定义证书。
     * 没有导入 CA 或客户端证书时完全不介入，继续使用系统 TLS。
     */
    fun applyIfHttps(conn: HttpURLConnection, url: String, plugin: CloudPlugin) {
        if (conn !is HttpsURLConnection) return
        val context = appContext ?: return
        val host = hostOf(url) ?: return
        val baseHost = hostOf(plugin.base) ?: return
        if (host != baseHost) return
        val factory = factoryFor(context, plugin.id) ?: return
        conn.sslSocketFactory = factory
        // 保持默认 HostnameVerifier：用证书里的 DNS/IP SAN 校验，不关闭主机名校验。
    }

    private fun factoryFor(context: Context, pluginId: String): SSLSocketFactory? {
        val ca = caFile(context, pluginId)
        val p12 = clientFile(context, pluginId)
        if (!ca.isFile && !p12.isFile) return null
        synchronized(factories) {
            if (factories.containsKey(pluginId)) return factories[pluginId]
            val factory = runCatching {
                val caBytes = if (ca.isFile) ca.readBytes() else null
                val p12Bytes = if (p12.isFile) p12.readBytes() else null
                val password = if (p12.isFile) {
                    val stored = PluginVault.read(context, pluginId)?.tlsPassword.orEmpty()
                    if (stored.isNotEmpty()) stored else {
                        // 旧版明文口令迁移：读到就搬进密钥仓并删掉明文文件
                        val legacy = runCatching { passwordFile(context, pluginId).readText() }.getOrDefault("")
                        if (legacy.isNotEmpty()) {
                            PluginVault.updateTlsPassword(context, pluginId, legacy)
                            runCatching { passwordFile(context, pluginId).delete() }
                        }
                        legacy
                    }
                } else ""
                buildFactory(caBytes, p12Bytes, password)
            }.onFailure {
                Log.w(TAG, "插件 $pluginId 的 TLS 配置加载失败：${it.message}")
            }.getOrNull()
            factories[pluginId] = factory
            return factory
        }
    }

    private fun invalidate(pluginId: String) {
        synchronized(factories) { factories.remove(pluginId) }
    }

    private fun hostOf(raw: String): String? = runCatching { URL(raw).host }.getOrNull()

    private fun parseCertificate(bytes: ByteArray): X509Certificate =
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate

    private fun buildFactory(caBytes: ByteArray?, p12Bytes: ByteArray?, password: String): SSLSocketFactory {
        val systemTm = defaultTrustManager()
        val extraTm = caBytes?.let { extraTrustManager(parseCertificate(it)) }
        val trustManager = CompositeTrustManager(listOfNotNull(systemTm, extraTm))

        val keyManagers: Array<KeyManager>? = p12Bytes?.let { bytes ->
            val ks = KeyStore.getInstance("PKCS12").apply {
                load(ByteArrayInputStream(bytes), password.toCharArray())
            }
            KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(ks, password.toCharArray())
            }.keyManagers
        }

        return SSLContext.getInstance("TLS").apply {
            init(keyManagers, arrayOf<TrustManager>(trustManager), null)
        }.socketFactory
    }

    private fun defaultTrustManager(): X509TrustManager? {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
    }

    private fun extraTrustManager(ca: X509Certificate): X509TrustManager {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("plugin-ca", ca)
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(store)
        }
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    /** 先试系统 CA，再试插件 CA。 */
    private class CompositeTrustManager(
        private val delegates: List<X509TrustManager>,
    ) : X509TrustManager {

        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
            var last: CertificateException? = null
            for (tm in delegates) {
                try {
                    tm.checkClientTrusted(chain, authType)
                    return
                } catch (e: CertificateException) {
                    last = e
                }
            }
            throw last ?: CertificateException("没有可用的客户端证书信任链")
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            var last: CertificateException? = null
            for (tm in delegates) {
                try {
                    tm.checkServerTrusted(chain, authType)
                    return
                } catch (e: CertificateException) {
                    last = e
                }
            }
            throw last ?: CertificateException("没有可用的服务器证书信任链")
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> =
            delegates.flatMap { it.acceptedIssuers.asList() }.toTypedArray()
    }
}
