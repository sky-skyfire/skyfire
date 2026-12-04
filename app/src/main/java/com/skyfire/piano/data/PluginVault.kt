package com.skyfire.piano.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.skyfire.piano.core.Logx
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 插件密钥仓。
 *
 * 插件 manifest 里的 `key` / `scoreKey` / `scoreIv` 和 TLS 客户端证书口令都不再明文落盘，
 * 统一放进 `cloud_plugins/<id>.secrets`：用 Android Keystore 里的设备绑定主密钥
 * （AES-256-GCM，优先 StrongBox，失败回退 TEE）加密。
 *
 * 设计取舍：
 *  - 主密钥不要求锁屏认证，否则后台刷新索引会失败；
 *  - AAD 绑定插件 id，防止把 A 插件的密钥文件拷给 B 插件用；
 *  - Keystore 密钥不参与备份：换机/恢复备份后解不开，插件进入「缺少密钥」状态，
 *    但非敏感配置和已下载谱面仍然可用（这也是曲谱保持明文的原因之一）。
 */
object PluginVault {

    private const val TAG = "云曲库"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "skyfire.plugin.vault.v1"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val BLOB_VERSION: Byte = 1
    private const val IV_BYTES = 12

    /** 插件敏感字段；空字符串表示没有配置。 */
    data class Secrets(
        val key: String = "",
        val scoreKey: String = "",
        val scoreIv: String = "",
        val tlsPassword: String = "",
    ) {
        val isEmpty: Boolean
            get() = key.isBlank() && scoreKey.isBlank() && scoreIv.isBlank() && tlsPassword.isBlank()
    }

    fun secretsFile(ctx: Context, pluginId: String): File =
        File(CloudPluginStore.root(ctx), "$pluginId.secrets")

    /** 读不出来（文件不存在、Keystore 密钥失效、密文损坏）一律返回 null。 */
    fun read(ctx: Context, pluginId: String): Secrets? {
        val file = secretsFile(ctx, pluginId)
        if (!file.isFile) return null
        return runCatching {
            val blob = file.readBytes()
            if (blob.size <= 1 + IV_BYTES || blob[0] != BLOB_VERSION) return null
            val iv = blob.copyOfRange(1, 1 + IV_BYTES)
            val cipher = Cipher.getInstance(TRANSFORM)
            val key = masterKey(create = false) ?: return null
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aad(pluginId))
            val plain = cipher.doFinal(blob, 1 + IV_BYTES, blob.size - 1 - IV_BYTES)
            val obj = JSONObject(String(plain, Charsets.UTF_8))
            Secrets(
                key = obj.optString("key"),
                scoreKey = obj.optString("scoreKey"),
                scoreIv = obj.optString("scoreIv"),
                tlsPassword = obj.optString("tlsPass"),
            )
        }.onFailure {
            Logx.log(TAG, "插件 $pluginId 的密钥读取失败：${it.javaClass.simpleName}")
        }.getOrNull()
    }

    /**
     * 写入密钥。全部为空时删掉密文文件并返回 true。
     * @return false 表示 Keystore 不可用或写入失败，调用方不要回退到明文。
     */
    fun write(ctx: Context, pluginId: String, secrets: Secrets): Boolean {
        val file = secretsFile(ctx, pluginId)
        if (secrets.isEmpty) {
            runCatching { file.delete() }
            return true
        }
        return runCatching {
            val key = masterKey(create = true) ?: return false
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(aad(pluginId))
            val json = JSONObject()
                .put("v", 1)
                .put("key", secrets.key)
                .put("scoreKey", secrets.scoreKey)
                .put("scoreIv", secrets.scoreIv)
                .put("tlsPass", secrets.tlsPassword)
                .toString()
            val body = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
            val blob = ByteArray(1 + cipher.iv.size + body.size)
            blob[0] = BLOB_VERSION
            System.arraycopy(cipher.iv, 0, blob, 1, cipher.iv.size)
            System.arraycopy(body, 0, blob, 1 + cipher.iv.size, body.size)

            val tmp = File(file.parentFile, ".${file.name}.tmp")
            tmp.writeBytes(blob)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            true
        }.onFailure {
            Logx.log(TAG, "插件 $pluginId 的密钥保存失败：${it.javaClass.simpleName}")
        }.getOrDefault(false)
    }

    /** 只改 TLS 口令，保留已有的 key / scoreKey / scoreIv。 */
    fun updateTlsPassword(ctx: Context, pluginId: String, password: String): Boolean {
        val cur = read(ctx, pluginId) ?: Secrets()
        return write(ctx, pluginId, cur.copy(tlsPassword = password))
    }

    fun clear(ctx: Context, pluginId: String) {
        runCatching { secretsFile(ctx, pluginId).delete() }
    }

    private fun aad(pluginId: String): ByteArray =
        "skyfire.plugin.secrets:v1:$pluginId".toByteArray(Charsets.UTF_8)

    private fun masterKey(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        synchronized(this) {
            val again = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (again.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            return generateKey(strongBox = true) ?: generateKey(strongBox = false)
        }
    }

    private fun generateKey(strongBox: Boolean): SecretKey? = runCatching {
        val builder = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(builder.build())
        generator.generateKey()
    }.onFailure {
        // StrongBox 在部分 ROM 上会抛 StrongBoxUnavailableException，交给上层回退 TEE
        Logx.log(TAG, "Keystore 主密钥生成失败（strongBox=$strongBox）：${it.javaClass.simpleName}")
    }.getOrNull()
}
