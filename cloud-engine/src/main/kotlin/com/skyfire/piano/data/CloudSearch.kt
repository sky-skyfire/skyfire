package com.skyfire.piano.data

/**
 * 云端曲名列表的本地过滤。
 *
 * 6 万条列表上 `contains(ignoreCase = true)` 在 JVM 实测 60–124 ms（看关键词长度），
 * 放在 Compose 每次按键的 remember 里会直接掉帧。这里先把曲名折成小写，
 * 过滤退化成普通 `contains`（实测 5–7 ms）；折表只在列表变化时算一次。
 *
 * 折叠表长度和曲名列表对不上时（刚换库、还没折完）回退慢路径，结果不变。
 */
object CloudSearch {

    fun fold(names: List<String>): List<String> = names.map { it.lowercase() }

    fun filter(names: List<String>, folded: List<String>, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return names
        if (folded.size != names.size) {
            return names.filter { it.contains(q, ignoreCase = true) }
        }
        val needle = q.lowercase()
        val out = ArrayList<String>(minOf(names.size, 64))
        for (i in names.indices) {
            if (folded[i].contains(needle)) out.add(names[i])
        }
        return out
    }
}
