package com.skyfire.piano.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * 底栏图标：Compose 的底栏组件只收 [ImageVector]，所以把原来手绘的那几个
 * 形状按 24×24 画一遍。都是纯几何图形，不引图标库。
 */
object NavIcons {

    /** 乐谱：一条竖线 + 两个符头（比单个音符更像「一页谱」） */
    val Sheet: ImageVector by lazy {
        build("sheet") {
            // 符头：两个圆
            oval(7.5f, 17.5f, 3.1f)
            oval(17.0f, 15.5f, 3.1f)
            // 符干
            path(fill = SolidColor(Color.Black)) {
                moveTo(9.2f, 17.4f)
                lineTo(9.2f, 6.4f)
                lineTo(10.9f, 6.0f)
                lineTo(10.9f, 17.0f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(18.7f, 15.4f)
                lineTo(18.7f, 4.6f)
                lineTo(20.4f, 4.2f)
                lineTo(20.4f, 15.0f)
                close()
            }
            // 符杠：把两根符干连起来
            path(fill = SolidColor(Color.Black)) {
                moveTo(9.2f, 6.0f)
                lineTo(20.4f, 3.4f)
                lineTo(20.4f, 6.2f)
                lineTo(9.2f, 8.8f)
                close()
            }
        }
    }

    /** 收藏：五角星（顶点按 36° 步进算，和手绘那枚同一个比例） */
    val Star: ImageVector by lazy {
        build("star") {
            val cx = 12f
            val cy = 12f
            val outer = 9.2f
            val inner = outer * 0.45f
            path(fill = SolidColor(Color.Black)) {
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) outer else inner
                    val a = Math.toRadians((-90 + i * 36).toDouble())
                    val x = cx + (r * cos(a)).toFloat()
                    val y = cy + (r * sin(a)).toFloat()
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
        }
    }

    /** 编辑：一支斜放的笔（笔身 + 笔尖） */
    val Brush: ImageVector by lazy {
        build("brush") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
            ) {
                // 笔身
                moveTo(5.2f, 18.8f)
                lineTo(6.6f, 14.4f)
                lineTo(15.8f, 5.2f)
                lineTo(18.8f, 8.2f)
                lineTo(9.6f, 17.4f)
                close()
                // 笔尖那一道
                moveTo(6.6f, 14.4f)
                lineTo(9.6f, 17.4f)
            }
        }
    }

    /** 设置：两根滑杆 + 滑块 */
    val Tune: ImageVector by lazy {
        build("tune") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(3.6f, 8.4f)
                lineTo(20.4f, 8.4f)
                moveTo(3.6f, 15.6f)
                lineTo(20.4f, 15.6f)
            }
            oval(8.4f, 8.4f, 2.9f, filled = true)
            oval(15.6f, 15.6f, 2.9f, filled = true)
        }
    }

    /** 云曲库：一朵云 */
    val Cloud: ImageVector by lazy {
        build("cloud") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6.5f, 18.2f)
                lineTo(17.4f, 18.2f)
                curveTo(20.0f, 18.2f, 21.7f, 16.4f, 21.7f, 14.1f)
                curveTo(21.7f, 11.8f, 19.9f, 10.0f, 17.5f, 9.8f)
                curveTo(16.7f, 6.7f, 13.8f, 4.5f, 10.5f, 4.5f)
                curveTo(6.9f, 4.5f, 3.9f, 7.4f, 3.6f, 11.0f)
                curveTo(2.0f, 11.8f, 0.9f, 13.4f, 0.9f, 15.2f)
                curveTo(0.9f, 16.9f, 2.3f, 18.2f, 4.1f, 18.2f)
                close()
            }
        }
    }

    /** 高级功能入口：一枚闪电 */
    val Bolt: ImageVector by lazy {
        build("bolt") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(13.4f, 2.6f)
                lineTo(4.9f, 13.6f)
                lineTo(10.6f, 13.6f)
                lineTo(9.6f, 21.4f)
                lineTo(19.1f, 10.0f)
                lineTo(13.0f, 10.0f)
                close()
            }
        }
    }

    @Composable
    fun Icon(vector: ImageVector, tint: Color, size: Int = 22) {
        Image(
            imageVector = vector,
            contentDescription = null,
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(tint),
            modifier = Modifier.size(size.dp),
        )
    }

    // ---------------- 画图小工具 ----------------

    private fun build(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    /** 用两段半圆弧拼一个圆：PathBuilder 没有 arcTo 之外的画圆办法 */
    private fun ImageVector.Builder.oval(cx: Float, cy: Float, r: Float, filled: Boolean = true) {
        path(
            fill = if (filled) SolidColor(Color.Black) else null,
            stroke = if (filled) null else SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
        ) {
            moveTo(cx - r, cy)
            arcToRelative(r, r, 0f, true, true, r * 2f, 0f)
            arcToRelative(r, r, 0f, true, true, -r * 2f, 0f)
            close()
        }
    }
}

/** 给底栏留出内容空间用的小盒子，避免列表最后一行被压住。 */
@Composable
fun NavSpacer(height: Int) {
    Box(Modifier.size(1.dp, height.dp))
}
