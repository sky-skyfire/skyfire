package com.skyfire.piano.data

import android.content.Context
import com.skyfire.piano.platform.Logx
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 云曲库索引的本地缓存。
 *
 * 只有 manifest 声明了 indexVersionPath 的插件才使用；缓存里保存
 * 版本号和当前已加载的曲名列表。下次先拉一个很小的版本接口，
 * 版本相同就直接读缓存，不重新下载整份索引。
 *
 * 格式优先用行式纯文本（SKYCLOUD2）：几千上万首时比 JSON 少一层转义和对象树，
 * 旧的 JSON 缓存仍能读，下一次写入自动升级。
 */
object CloudIndexCache {

    private const val MAGIC = "SKYCLOUD2"

    data class Snapshot(
        val version: String,
        val songs: List<String>,
        val hasMore: Boolean,
    )

    private fun root(context: Context): File =
        File(context.filesDir, "cloud_plugins/cache").apply { mkdirs() }

    private fun file(context: Context, pluginId: String): File =
        File(root(context), "$pluginId.json")

    fun read(context: Context, pluginId: String): Snapshot? = runCatching {
        val f = file(context, pluginId)
        if (!f.isFile) return null
        val text = f.readText(Charsets.UTF_8)
        if (text.startsWith(MAGIC)) return readLines(text)
        // 旧 JSON 缓存：首次升级后仍能直接读，不必重新下载整份索引
        val obj = JSONObject(text)
        val version = obj.optString("version").trim()
        val arr = obj.optJSONArray("songs") ?: return null
        if (version.isBlank()) return null
        val songs = buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotBlank()) add(s)
            }
        }
        Snapshot(version, songs, obj.optBoolean("hasMore", false))
    }.getOrNull()

    private fun readLines(text: String): Snapshot? {
        val lines = text.lineSequence().iterator()
        if (!lines.hasNext() || lines.next() != MAGIC) return null
        if (!lines.hasNext()) return null
        val head = lines.next().split('\t')
        if (head.size < 3 || head[0] != "V") return null
        val version = head[1].trim()
        if (version.isBlank()) return null
        val hasMore = head[2] == "1"
        val songs = ArrayList<String>(512)
        while (lines.hasNext()) {
            val line = lines.next()
            if (line.startsWith("S\t")) {
                val s = unesc(line.substring(2))
                if (s.isNotBlank()) songs.add(s)
            }
        }
        return Snapshot(version, songs, hasMore)
    }

    fun write(
        context: Context,
        pluginId: String,
        version: String,
        songs: List<String>,
        hasMore: Boolean,
    ) {
        if (version.isBlank()) return
        runCatching {
            Logx.log("云曲库", "cache write ${pluginId} v=$version songs=${songs.size}")
            val sb = StringBuilder(24 + songs.size * 48)
            sb.append(MAGIC).append('\n')
            sb.append("V\t").append(version).append('\t').append(if (hasMore) '1' else '0').append('\n')
            for (s in songs) sb.append("S\t").append(esc(s)).append('\n')
            val dest = file(context, pluginId)
            val tmp = File(dest.parentFile, ".${dest.name}.tmp")
            tmp.writeText(sb.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            Logx.log("云曲库", "cache write ok ${dest.absolutePath}")
        }.onFailure {
            Logx.log("云曲库", "cache write failed ${pluginId}: ${it.message}")
        }
    }

    private fun esc(s: String): String = buildString(s.length + 4) {
        for (c in s) when (c) {
            '\\' -> append("\\\\")
            '\t' -> append("\\t")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            else -> append(c)
        }
    }

    private fun unesc(s: String): String {
        if (s.indexOf('\\') < 0) return s
        return buildString(s.length) {
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (val n = s[i + 1]) {
                        't' -> append('\t')
                        'n' -> append('\n')
                        'r' -> append('\r')
                        '\\' -> append('\\')
                        else -> append(n)
                    }
                    i += 2
                } else {
                    append(c)
                    i++
                }
            }
        }
    }

    fun clear(context: Context, pluginId: String) {
        runCatching { file(context, pluginId).delete() }
    }
}
