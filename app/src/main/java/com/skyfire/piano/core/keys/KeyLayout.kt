package com.skyfire.piano.core.keys

import com.skyfire.piano.core.json.MiniJson
import com.skyfire.piano.core.sheet.KeyRows
import kotlin.math.hypot

data class KeyPoint(val x: Float, val y: Float)

/**
 * 一次键位标定的结果。
 *
 * [screenW]/[screenH] 是标定当时的屏幕像素尺寸：换设备、改分辨率、或转屏后按比例缩放坐标，
 * 否则标定好的点会整体跑偏。0 表示「不知道」，此时不做缩放。
 */
data class KeyLayout(
    val rows: KeyRows,
    val points: List<KeyPoint>,
    val screenW: Int = 0,
    val screenH: Int = 0,
    /** 实际键数；触摸模式自定义键数时可与 [rows] 预设不同。 */
    val keyCount: Int = rows.keyCount,
    val cols: Int = rows.cols,
    /** 方框标定记录的平均键宽/键高（px），0 表示没量过。 */
    val keyW: Float = 0f,
    val keyH: Float = 0f,
) {
    val complete: Boolean get() = points.size == keyCount

    /**
     * 键间距（相邻键中心距）的中位数。
     *
     * 自动识别（[com.skyfire.piano.core.keys.AutoKeys]）本来就会给出 dx/dy，
     * 手标的结果同样能这么估：每个点找最近邻，取中位数就不怕个别点被拖歪。
     */
    val spacing: Float
        get() {
            if (points.size < 2) return 0f
            val nearest = points.map { p ->
                var best = Float.MAX_VALUE
                for (q in points) {
                    if (q === p) continue
                    val d = hypot(q.x - p.x, q.y - p.y)
                    if (d > 0f && d < best) best = d
                }
                if (best == Float.MAX_VALUE) 0f else best
            }.filter { it > 0f }.sorted()
            if (nearest.isEmpty()) return 0f
            return nearest[nearest.size / 2]
        }

    /**
     * 拟人化允许的落点漂移半径：键越大越敢抖，但也不能真的抖出键外。
     *
     * 取间距的 0.5%，再夹在 0.4~2.0px：Sky那种大按键（间距 300px+）约 1.5px，
     * 小屏/密排的布局自动降到亚像素，绝不靠「手抖」把点击抖到隔壁键上。
     */
    val humanizeRadius: Float
        get() {
            val sp = spacing
            if (sp <= 0f) return 1f
            return (sp * 0.005f).coerceIn(0.4f, 2f)
        }

    fun pointOf(index: Int): KeyPoint? = points.getOrNull(index)

    /** 把坐标换算到当前屏幕尺寸。 */
    fun scaledTo(w: Int, h: Int): KeyLayout {
        if (w <= 0 || h <= 0) return this
        if (screenW <= 0 || screenH <= 0) {
            // 旧版配置没记尺寸：第一次在当前设备上用就把它当作基准
            return copy(screenW = w, screenH = h)
        }
        if (screenW == w && screenH == h) return this
        val sx = w.toFloat() / screenW
        val sy = h.toFloat() / screenH
        return copy(
            points = points.map { KeyPoint(it.x * sx, it.y * sy) },
            keyW = if (keyW > 0f) keyW * sx else keyW,
            keyH = if (keyH > 0f) keyH * sy else keyH,
            screenW = w,
            screenH = h,
        )
    }

    fun toJson(): String = buildString {
        append("{\"rows\":").append(keyCount)
        append(",\"cols\":").append(cols)
        append(",\"screenW\":").append(screenW)
        append(",\"screenH\":").append(screenH)
        append(",\"keyW\":").append(fmt(keyW))
        append(",\"keyH\":").append(fmt(keyH))
        append(",\"points\":[")
        points.forEachIndexed { i, p ->
            if (i > 0) append(',')
            append('[').append(fmt(p.x)).append(',').append(fmt(p.y)).append(']')
        }
        append("]}")
    }

    companion object {
        fun empty(rows: KeyRows) = KeyLayout(rows, emptyList())

        fun empty(rows: KeyRows, keyCount: Int, cols: Int = rows.cols) =
            KeyLayout(rows, emptyList(), keyCount = keyCount, cols = cols)

        fun fromJson(text: String?): KeyLayout? {
            if (text.isNullOrBlank()) return null
            return runCatching {
                val root = MiniJson.parseObject(text)
                val keyCount = (root["rows"] as? Number)?.toInt()?.takeIf { it > 0 } ?: return null
                val rows = KeyRows.of(keyCount) ?: KeyRows.K15
                val pts = (root["points"] as? List<*>)?.mapNotNull { item ->
                    val arr = item as? List<*> ?: return@mapNotNull null
                    val x = (arr.getOrNull(0) as? Number)?.toFloat() ?: return@mapNotNull null
                    val y = (arr.getOrNull(1) as? Number)?.toFloat() ?: return@mapNotNull null
                    KeyPoint(x, y)
                } ?: emptyList()
                KeyLayout(
                    rows = rows,
                    points = pts,
                    screenW = (root["screenW"] as? Number)?.toInt() ?: 0,
                    screenH = (root["screenH"] as? Number)?.toInt() ?: 0,
                    keyCount = keyCount,
                    cols = (root["cols"] as? Number)?.toInt()?.coerceAtLeast(1) ?: rows.cols,
                    keyW = (root["keyW"] as? Number)?.toFloat() ?: 0f,
                    keyH = (root["keyH"] as? Number)?.toFloat() ?: 0f,
                )
            }.getOrNull()
        }

        private fun fmt(v: Float): String {
            val r = Math.round(v * 100f) / 100f
            return if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()
        }
    }
}

/**
 * 标定过程的状态机（纯函数，可单测）。
 * 标定规则：按顺序点，太靠近已有的点就拒绝，点满即完成。
 */
object Calibration {

    const val MIN_DISTANCE_PX = 18f

    sealed interface Step {
        data class Added(val points: List<KeyPoint>, val complete: Boolean) : Step
        data class Rejected(val reason: String) : Step
    }

    fun add(existing: List<KeyPoint>, target: Int, point: KeyPoint, minDistance: Float = MIN_DISTANCE_PX): Step {
        if (existing.size >= target) return Step.Rejected("已经点满了")
        val near = existing.minOfOrNull { hypot(it.x - point.x, it.y - point.y) }
        if (near != null && near < minDistance) return Step.Rejected("离上一个键位太近")
        val next = existing + point
        return Step.Added(next, next.size >= target)
    }

    fun undo(existing: List<KeyPoint>): List<KeyPoint> = if (existing.isEmpty()) existing else existing.dropLast(1)
}
