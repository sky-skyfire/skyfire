package com.skyfire.piano

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.skyfire.piano.data.CloudPluginStore
import com.skyfire.piano.i18n.I18n
import com.skyfire.piano.data.Prefs
import com.skyfire.piano.data.StoragePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 系统分享入口：别的应用把乐谱 / 插件 zip 分享过来时直接落盘导入。
 *
 * 不常驻界面：一个小卡片显示进度，导入完拉起主界面刷新曲库再自己结束。
 */
class ShareImportActivity : ComponentActivity() {

    private lateinit var label: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        label = TextView(this).apply {
            text = I18n.tr("正在导入…")
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(32, 32, 32))
            setBackgroundColor(Color.WHITE)
            setPadding(dp(26), dp(18), dp(26), dp(18))
        }
        setContentView(label)

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { performImport(intent) } }
            val ok = result.isSuccess
            label.text = I18n.tr(result.getOrElse { "导入失败：${it.message ?: it.javaClass.simpleName}" })
            if (ok) {
                startActivity(
                    Intent(this@ShareImportActivity, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra(MainActivity.EXTRA_REFRESH_LIBRARY, true)
                    },
                )
            }
            delay(if (ok) 600 else 2200)
            finish()
        }
    }

    private fun performImport(intent: Intent): String {
        val action = intent.action
        val uris = when (action) {
            Intent.ACTION_SEND -> listOfNotNull(streamOf(intent))
            Intent.ACTION_SEND_MULTIPLE -> streamsOf(intent)
            else -> emptyList()
        }
        if (uris.isNotEmpty()) {
            uris.forEach { importStream(it) }
            return I18n.tr(if (uris.size == 1) "已导入" else "已导入 ${uris.size} 个文件")
        }
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
        if (!text.isNullOrBlank()) {
            importText(text, intent.getStringExtra(Intent.EXTRA_SUBJECT))
            return I18n.tr("已导入乐谱")
        }
        throw IllegalArgumentException("没有可导入的内容")
    }

    @Suppress("DEPRECATION")
    private fun streamOf(intent: Intent): Uri? = intent.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streamsOf(intent: Intent): List<Uri> =
        intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()

    private fun importStream(uri: Uri) {
        val name = displayName(uri)
        val bytes = contentResolver.openInputStream(uri)?.use { readLimited(it) }
            ?: throw IllegalArgumentException("读不到分享内容")
        if (bytes.isEmpty()) throw IllegalArgumentException("分享内容为空")

        // zip 既可能是插件（带 cloud-plugin.json），也可能是打包的谱面；按内容判断，别只看扩展名
        if (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            val hasManifest = runCatching {
                java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
                    generateSequence { zip.nextEntry }.any { it.name.endsWith("cloud-plugin.json") }
                }
            }.getOrDefault(false)
            if (hasManifest) {
                val tmp = File(cacheDir, "shared-plugin-${System.currentTimeMillis()}.zip")
                tmp.writeBytes(bytes)
                try {
                    CloudPluginStore.installFile(this, tmp)
                    tmp.delete()
                    return
                } catch (t: Throwable) {
                    tmp.delete()
                    throw IllegalArgumentException("插件导入失败：${t.message}")
                }
            }
            writeLibrary(bytes, name ?: "分享乐谱.zip")
            return
        }

        writeLibrary(bytes, name ?: "分享乐谱")
    }

    private fun importText(text: String, subject: String?) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("分享文本为空")
        // Sky Studio / 乐谱 JSON 落成 .json，其余按普通文本谱面
        val isJson = trimmed.startsWith("{") && trimmed.contains("\"songNotes\"")
        val ext = if (isJson) ".json" else ".txt"
        val base = (subject ?: "分享乐谱").substringBeforeLast('.').ifBlank { "分享乐谱" }
        writeLibrary(trimmed.toByteArray(Charsets.UTF_8), base + ext)
    }

    private fun writeLibrary(bytes: ByteArray, rawName: String): File {
        val dir = StoragePaths.libraryDir()
        if (!dir.exists()) dir.mkdirs()
        val name = safeName(rawName).ifBlank { "分享乐谱" }
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ".txt"
        var file = File(dir, "$base$ext")
        var i = 1
        while (file.exists()) {
            file = File(dir, "$base ($i)$ext")
            i++
        }
        file.writeBytes(bytes)
        return file
    }

    private fun displayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    private fun safeName(raw: String): String =
        raw.replace(Regex("""[\\/:*?"<>|\n\r\t]"""), "_").trim().take(80)

    private fun readLimited(input: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > 24 * 1024 * 1024) throw IllegalArgumentException("文件超过 24MB")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
