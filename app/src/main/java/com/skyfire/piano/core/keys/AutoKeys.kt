package com.skyfire.piano.core.keys

import kotlin.math.abs
import kotlin.math.max

/**
 * 从整屏截图里自动找出Sky的琴键位置。
 *
 * 琴键是规则的 5 列 × 3 行点阵，每个键长这样：暗色圆角底 + 一圈亮描边（圆圈或菱形）。
 * 真实截图里经常有两三个键被特效、人物、聊天气泡挡住，所以这里不去追求"刚好找到 15 个"，
 * 而是分两步：
 *
 *  1. 找候选：亮像素做连通域，按外框尺寸 / 面积 / 长宽比 / 内部是否偏暗筛一遍；
 *  2. 补网格：候选按 y 聚成行、按 x 聚成列，用中位间距把整个 5×3 网格补齐。
 *
 * 补齐之后还要回头数一遍"网格点上真的落着候选吗"，命中太少就认为屏幕上没有琴键
 * （比如玩家在跑图而不是在弹琴），返回 null 交给手动标定。
 *
 * 纯 Kotlin + IntArray，不碰 android.graphics，方便在 JVM 单测里拿真截图跑。
 */
object AutoKeys {

    /** 描边亮度阈值：取 R/G/B 的最大值当灰度，彩色背景不容易被误判成亮 */
    private const val LUMA_T = 158

    /**
     * 采样步长：整屏逐像素太浪费。按屏高自适应，让下采样后的掩膜稳定在 1400x640 上下：
     * 1280 高走 2 像素一采样，640 高（单测里的半尺寸截图）走逐像素。
     * 写死步长的话，细描边在小图上会被采样抽断，连通域碎成一堆认不出来。
     */
    private fun stepFor(h: Int): Int = when {
        h >= 1800 -> 3
        h >= 900 -> 2
        else -> 1
    }

    /** 候选内部（琴键底色）的平均亮度上限 */
    private const val INNER_DARK = 120f

    /**
     * 候选的尺寸/形状判据全部按屏高比例来定，别写死像素：
     * 同一套阈值要在 2800x1280 的原图和 1400x640 的缩放上都成立。
     */
    private const val BOX_MIN = 0.035f      // 外框短边下限（屏高比例）
    private const val BOX_MAX = 0.20f       // 外框长边上限
    private const val AREA_MIN = 0.02f      // 描边面积 / 外框面积
    private const val AREA_MAX = 0.5f

    data class Result(
        /** 按行优先排好的 15 个点：第 1 排左→右，第 2 排，第 3 排 */
        val points: List<KeyPoint>,
        /** 网格点上真正找到候选的个数，越大越可信 */
        val hits: Int,
        val candidates: Int,
        val dx: Float,
        val dy: Float,
    )

    /**
     * @param px   ARGB 像素，长度 w*h
     * @return 识别结果；屏幕上没有琴键、或者格点对不上时返回 null
     */
    fun detect(px: IntArray, w: Int, h: Int): Result? {
        require(px.size >= w * h) { "像素数组比 w*h 小" }
        if (w < 320 || h < 240) return null

        // ---------- 1. 找候选 ----------
        val step = stepFor(h)
        val mw = w / step
        val mh = h / step
        val mask = BooleanArray(mw * mh)
        val yFrom = (mh * 0.09f).toInt()      // 顶部是我们的条/状态栏
        val yTo = (mh * 0.98f).toInt()
        for (my in yFrom until yTo) {
            val rowBase = my * step * w
            for (mx in 0 until mw) {
                val c = px[rowBase + mx * step]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                if (max(r, max(g, b)) > LUMA_T) mask[my * mw + mx] = true
            }
        }

        val cands = ArrayList<FloatArray>(32)   // [cx, cy]（真实像素）
        val seen = BooleanArray(mw * mh)
        val stack = IntArray(mw * mh)
        for (start in 0 until mw * mh) {
            if (!mask[start] || seen[start]) continue
            // 迭代式洪水填充，顺手统计外框和面积
            var top = 0
            stack[top++] = start
            seen[start] = true
            var area = 0
            var minX = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var minY = Int.MAX_VALUE
            var maxY = Int.MIN_VALUE
            var sumX = 0L
            var sumY = 0L
            while (top > 0) {
                val idx = stack[--top]
                val cy = idx / mw
                val cx = idx - cy * mw
                area++
                sumX += cx
                sumY += cy
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy
                var dy = -1
                while (dy <= 1) {
                    var dx = -1
                    while (dx <= 1) {
                        val nx = cx + dx
                        val ny = cy + dy
                        if (nx in 0 until mw && ny in yFrom until yTo) {
                            val ni = ny * mw + nx
                            if (mask[ni] && !seen[ni]) {
                                seen[ni] = true
                                stack[top++] = ni
                            }
                        }
                        dx++
                    }
                    dy++
                }
            }
            val bw = (maxX - minX + 1) * step
            val bh = (maxY - minY + 1) * step
            val lo = h * BOX_MIN
            val hi = h * BOX_MAX
            if (bw < lo || bw > hi || bh < lo || bh > hi) continue
            val aspect = bw.toFloat() / bh
            if (aspect < 0.65f || aspect > 1.55f) continue
            val fill = area.toFloat() * step * step / (bw * bh)   // 描边只占外框一小圈
            if (fill < AREA_MIN || fill > AREA_MAX) continue

            val cxReal = (sumX.toFloat() / area) * step
            val cyReal = (sumY.toFloat() / area) * step
            val probe = (h / 320).coerceAtLeast(2)
            if (innerLuma(px, w, h, cxReal.toInt(), cyReal.toInt(), probe) > INNER_DARK) continue
            cands.add(floatArrayOf(cxReal, cyReal))
        }

        if (cands.size < 6) return null

        // ---------- 2. 补网格 ----------
        val tol = h * 0.06f
        val rows = cluster(cands.map { it[1] }, tol)
        val cols = cluster(cands.map { it[0] }, tol)
        if (rows.size < 3 || cols.size < 3) return null

        val dy = medianStep(rows) ?: return null
        val dx = medianStep(cols) ?: return null
        if (dx < w * 0.04f || dx > w * 0.30f) return null
        if (dy < h * 0.05f || dy > h * 0.45f) return null

        val x0 = cols.first()
        val y0 = rows.first()
        val points = ArrayList<KeyPoint>(15)
        var hits = 0
        var r = 0
        while (r < 3) {
            var c = 0
            while (c < 5) {
                val gx = x0 + c * dx
                val gy = y0 + r * dy
                points.add(KeyPoint(gx, gy))
                val near = cands.any { abs(it[0] - gx) < dx * 0.45f && abs(it[1] - gy) < dy * 0.45f }
                if (near) hits++
                c++
            }
            r++
        }
        if (hits < 9) return null

        return Result(points, hits, cands.size, dx, dy)
    }

    /** 取一个点周围 9×9 的平均亮度，用来判断"框里是不是暗的琴键底" */
    private fun innerLuma(px: IntArray, w: Int, h: Int, cx: Int, cy: Int, r: Int): Float {
        var sum = 0
        var n = 0
        var y = cy - r
        while (y <= cy + r) {
            var x = cx - r
            while (x <= cx + r) {
                if (x in 0 until w && y in 0 until h) {
                    val c = px[y * w + x]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    sum += max(r, max(g, b))
                    n++
                }
                x++
            }
            y++
        }
        return if (n == 0) 255f else sum.toFloat() / n
    }

    /** 一维聚类：相邻差不超过 tol 的算同一簇，返回各簇中心（升序） */
    private fun cluster(values: List<Float>, tol: Float): List<Float> {
        if (values.isEmpty()) return emptyList()
        val sorted = values.sorted()
        val out = ArrayList<Float>()
        var sum = sorted[0]
        var n = 1
        var prev = sorted[0]
        for (i in 1 until sorted.size) {
            val v = sorted[i]
            if (v - prev <= tol) {
                sum += v
                n++
            } else {
                out.add(sum / n)
                sum = v
                n = 1
            }
            prev = v
        }
        out.add(sum / n)
        return out
    }

    /** 相邻簇间距的中位数 */
    private fun medianStep(centers: List<Float>): Float? {
        if (centers.size < 2) return null
        val gaps = ArrayList<Float>(centers.size - 1)
        for (i in 1 until centers.size) gaps.add(centers[i] - centers[i - 1])
        gaps.sort()
        return gaps[gaps.size / 2]
    }
}
