package com.skyfire.piano.data

/**
 * 两个已按自然序排好的字符串列表 → 合并后的有序列表（去重）。
 *
 * 云曲库「加载更多」以前是 `(已加载 + 新增).distinct().sorted()`：17,399 首时
 * 每次点击都要重排全表（JVM 实测 10ms，ART 上 15–40ms）还要复制一份，
 * 而两边本来就有序 —— 归并是 O(n)，只分配结果数组。
 */
internal fun mergeSorted(a: List<String>, b: List<String>): List<String> {
    if (a.isEmpty()) return b
    if (b.isEmpty()) return a
    val out = ArrayList<String>(a.size + b.size)
    var i = 0
    var j = 0
    while (i < a.size && j < b.size) {
        val c = a[i].compareTo(b[j])
        when {
            c < 0 -> out.add(a[i++])
            c > 0 -> out.add(b[j++])
            else -> {
                out.add(a[i++])
                j++
            }
        }
    }
    while (i < a.size) out.add(a[i++])
    while (j < b.size) out.add(b[j++])
    return out
}
