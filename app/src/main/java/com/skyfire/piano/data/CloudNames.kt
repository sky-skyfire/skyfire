package com.skyfire.piano.data

import com.skyfire.piano.core.json.JsonPull

/**
 * 从云曲库响应里只捞曲名，不建整棵 JSON 树。
 *
 * 与 `CloudClient.parseNames` 的输出逐条对齐：
 * - 字符串项：trim 后按 `indexFileSuffix` 过滤，不补后缀；
 * - 对象项：按 `nameField`（空则按候选键）取名字，`idField` 有值就拼 ` #id`，
 *   名字没有后缀时补上；
 * - 最后 `lowercase` 去重并排序。
 *
 * 只认识「浅层对象 → 目标数组」这一种结构；遇到嵌套数组、数组下标路径等
 * 不认识的形状返回 null，由调用方回退 org.json，报错行为不变。
 */
internal object CloudNames {

    data class Result(
        val names: List<String>,
        val scalars: Map<String, String>,
    )

    /** 与旧实现完全相同的候选顺序。 */
    private val NAME_KEYS = listOf("name", "title", "fileName", "filename", "song_name", "music_name")

    fun parse(
        text: String,
        listPath: String,
        nameField: String,
        idField: String,
        suffix: String,
    ): Result? = runCatching {
        val p = JsonPull(text)
        val names = ArrayList<String>(1024)
        val scalars = LinkedHashMap<String, String>()
        val walker = Walker(p, listPath, nameField, idField, suffix, names, scalars)
        when (p.peek()) {
            JsonPull.Tok.ARR -> walker.readArray()
            JsonPull.Tok.OBJ -> walker.walkObject("", 0)
            else -> return@runCatching null
        }
        if (!walker.foundArray) return@runCatching null
        val unique = names.distinctBy { it.lowercase() }
        // 有些服务端已按曲名排好序；先做一次 O(n) 检查，是就不必再排 6 万条
        // （JVM 实测 sorted() 20–26 ms）。不是（如按拼音 sort_name 排）仍照常排序。
        Result(if (isSorted(unique)) unique else unique.sorted(), scalars)
    }.getOrNull()

    private fun isSorted(names: List<String>): Boolean {
        for (i in 1 until names.size) {
            if (names[i - 1] > names[i]) return false
        }
        return true
    }

    private class Walker(
        private val p: JsonPull,
        listPath: String,
        private val nameField: String,
        private val idField: String,
        private val suffix: String,
        private val names: MutableList<String>,
        private val scalars: MutableMap<String, String>,
    ) {
        private val targets = listPath.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        var foundArray = false
            private set

        fun walkObject(prefix: String, depth: Int) {
            p.beginObject()
            while (p.hasNext()) {
                val key = p.nextName()
                p.expectColon()
                val path = if (prefix.isEmpty()) key else "$prefix.$key"
                when (p.peek()) {
                    JsonPull.Tok.OBJ -> if (depth < 2) walkObject(path, depth + 1) else p.skipValue()
                    JsonPull.Tok.ARR -> if (path in targets) {
                        readArray()
                    } else {
                        p.skipValue()
                    }

                    else -> {
                        val value = p.nextScalarOrNull()
                        // 业务码和 pagination.totalRecords 这类浅层标量留着给调用方。
                        if (depth < 3) scalars[path] = value.orEmpty()
                    }
                }
            }
            p.endObject()
        }

        fun readArray() {
            foundArray = true
            p.beginArray()
            while (p.hasNext()) {
                when (p.peek()) {
                    JsonPull.Tok.STR -> emit(p.nextString(), isObject = false)
                    JsonPull.Tok.OBJ -> readItemObject()
                    JsonPull.Tok.ARR -> p.skipValue()
                    else -> p.nextScalarOrNull()?.let { emit(it, isObject = false) }
                }
            }
            p.endArray()
        }

        private fun readItemObject() {
            p.beginObject()
            val fields = HashMap<String, String?>(12)
            while (p.hasNext()) {
                val key = p.nextName()
                p.expectColon()
                when (p.peek()) {
                    JsonPull.Tok.OBJ -> collectNested(key, fields)
                    JsonPull.Tok.ARR -> p.skipValue()
                    else -> fields[key] = p.nextScalarOrNull()
                }
            }
            p.endObject()
            val namePath = nameField.ifBlank { NAME_KEYS.firstOrNull { fields[it] != null }.orEmpty() }
            val name = if (namePath.isBlank()) null else fields[namePath]?.trim()
            if (name.isNullOrBlank()) return
            val id = if (idField.isBlank()) null else fields[idField]?.trim()
            emit(if (id.isNullOrBlank()) name else "$name #$id", isObject = true)
        }

        /** 对象项里的嵌套名字字段（如 `song.name`）展开成点路径。 */
        private fun collectNested(prefix: String, into: MutableMap<String, String?>) {
            p.beginObject()
            while (p.hasNext()) {
                val key = p.nextName()
                p.expectColon()
                val path = "$prefix.$key"
                when (p.peek()) {
                    JsonPull.Tok.OBJ -> collectNested(path, into)
                    JsonPull.Tok.ARR -> p.skipValue()
                    else -> into[path] = p.nextScalarOrNull()
                }
            }
            p.endObject()
        }

        private fun emit(raw: String, isObject: Boolean) {
            var name = raw.trim()
            if (name.isEmpty()) return
            if (suffix.isNotBlank() && isObject && !name.endsWith(suffix, true)) name = "$name$suffix"
            if (suffix.isNotBlank() && !name.endsWith(suffix, true)) return
            names.add(name)
        }
    }
}
