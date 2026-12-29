package com.skyfire.piano.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** 一小套手绘图标：避免为几个图标再引一个图标库。 */
object Glyphs {

    @Composable
    fun Play(tint: Color, size: Float = 18f) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val p = Path().apply {
                moveTo(w * 0.32f, h * 0.18f)
                lineTo(w * 0.80f, h * 0.50f)
                lineTo(w * 0.32f, h * 0.82f)
                close()
            }
            drawPath(p, tint)
        }
    }

    @Composable
    fun Pause(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = tint,
                topLeft = Offset(w * 0.30f, h * 0.18f),
                size = Size(w * 0.14f, h * 0.64f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f),
            )
            drawRoundRect(
                color = tint,
                topLeft = Offset(w * 0.56f, h * 0.18f),
                size = Size(w * 0.14f, h * 0.64f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f),
            )
        }
    }

    @Composable
    fun Stop(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = tint,
                topLeft = Offset(w * 0.30f, h * 0.30f),
                size = Size(w * 0.40f, h * 0.40f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f),
            )
        }
    }

    @Composable
    fun Close(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val s = Stroke(width = 2.2f * density, cap = StrokeCap.Round)
            drawLine(tint, Offset(w * 0.30f, h * 0.30f), Offset(w * 0.70f, h * 0.70f), strokeWidth = s.width, cap = StrokeCap.Round)
            drawLine(tint, Offset(w * 0.70f, h * 0.30f), Offset(w * 0.30f, h * 0.70f), strokeWidth = s.width, cap = StrokeCap.Round)
        }
    }

    @Composable
    fun ChevronDown(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(w * 0.28f, h * 0.40f)
                lineTo(w * 0.50f, h * 0.62f)
                lineTo(w * 0.72f, h * 0.40f)
            }
            drawPath(p, tint, style = Stroke(width = 2.0f * density, cap = StrokeCap.Round))
        }
    }

    @Composable
    fun Note(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.34f, h * 0.72f))
            drawLine(tint, Offset(w * 0.43f, h * 0.70f), Offset(w * 0.43f, h * 0.26f), strokeWidth = 2.4f * density, cap = StrokeCap.Round)
            val p = Path().apply {
                moveTo(w * 0.43f, h * 0.27f)
                cubicTo(w * 0.62f, h * 0.30f, w * 0.70f, h * 0.38f, w * 0.68f, h * 0.52f)
                cubicTo(w * 0.62f, h * 0.40f, w * 0.54f, h * 0.36f, w * 0.43f, h * 0.35f)
                close()
            }
            drawPath(p, tint)
        }
    }

    @Composable
    fun Search(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(tint, radius = w * 0.24f, center = Offset(w * 0.44f, h * 0.44f), style = Stroke(width = 2f * density))
            drawLine(tint, Offset(w * 0.62f, h * 0.62f), Offset(w * 0.78f, h * 0.78f), strokeWidth = 2f * density, cap = StrokeCap.Round)
        }
    }

    @Composable
    fun Star(tint: Color, filled: Boolean) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val path = Path()
            val cx = w / 2f
            val cy = h / 2f
            val outer = w * 0.40f
            val inner = outer * 0.45f
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) outer else inner
                val a = Math.toRadians((-90 + i * 36).toDouble())
                val x = cx + (r * Math.cos(a)).toFloat()
                val y = cy + (r * Math.sin(a)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            if (filled) drawPath(path, tint) else drawPath(path, tint, style = Stroke(width = 1.6f * density))
        }
    }

    /** 右上角箭头：表示「点了会跳出去」 */
    @Composable
    fun ArrowUpRight(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val stroke = 1.8f * density
            drawLine(
                color = tint,
                start = Offset(w * 0.28f, h * 0.72f),
                end = Offset(w * 0.72f, h * 0.28f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            val p = Path().apply {
                moveTo(w * 0.42f, h * 0.28f)
                lineTo(w * 0.72f, h * 0.28f)
                lineTo(w * 0.72f, h * 0.58f)
            }
            drawPath(p, tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun ChevronRight(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(w * 0.40f, h * 0.28f)
                lineTo(w * 0.62f, h * 0.50f)
                lineTo(w * 0.40f, h * 0.72f)
            }
            drawPath(p, tint, style = Stroke(width = 1.8f * density, cap = StrokeCap.Round))
        }
    }

    /** 圆环 + 粗勾，参考「已激活」那种状态徽章 */
    @Composable
    fun RingCheck(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val d = size.minDimension
            val ring = d * 0.085f
            drawCircle(
                color = tint,
                radius = d / 2f - ring / 2f,
                style = Stroke(width = ring),
            )
            val p = Path().apply {
                moveTo(d * 0.27f, d * 0.52f)
                lineTo(d * 0.44f, d * 0.69f)
                lineTo(d * 0.74f, d * 0.35f)
            }
            drawPath(
                p,
                tint,
                style = Stroke(width = d * 0.115f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }

    @Composable
    fun Check(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(w * 0.18f, h * 0.52f)
                lineTo(w * 0.40f, h * 0.74f)
                lineTo(w * 0.82f, h * 0.28f)
            }
            drawPath(p, tint, style = Stroke(width = 2.2f * density, cap = StrokeCap.Round))
        }
    }

    /** 托盘 + 向下箭头：挪到某个目录去 */
    @Composable
    fun MoveInto(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // 托盘：下半截的 U 形
            val tray = Path().apply {
                moveTo(w * 0.17f, h * 0.62f)
                lineTo(w * 0.17f, h * 0.78f)
                lineTo(w * 0.83f, h * 0.78f)
                lineTo(w * 0.83f, h * 0.62f)
            }
            drawPath(tray, tint, style = Stroke(width = 1.7f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            // 箭头：竖线 + 箭头尖
            drawLine(
                color = tint,
                start = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.16f),
                end = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.54f),
                strokeWidth = 1.7f * density,
                cap = StrokeCap.Round,
            )
            val head = Path().apply {
                moveTo(w * 0.33f, h * 0.40f)
                lineTo(w * 0.5f, h * 0.56f)
                lineTo(w * 0.67f, h * 0.40f)
            }
            drawPath(head, tint, style = Stroke(width = 1.7f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun ChevronLeft(tint: Color) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(w * 0.60f, h * 0.28f)
                lineTo(w * 0.38f, h * 0.50f)
                lineTo(w * 0.60f, h * 0.72f)
            }
            drawPath(p, tint, style = Stroke(width = 1.8f * density, cap = StrokeCap.Round))
        }
    }
}

val IconSize = 18.dp
