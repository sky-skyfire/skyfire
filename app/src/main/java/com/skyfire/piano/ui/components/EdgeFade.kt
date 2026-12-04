package com.skyfire.piano.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 横向内容滚到头以后，用背景色渐变盖住边缘，避免半截标签露在外面。
 *
 * 组件库没有现成的 scroll edge fade（Miuix TabRow 也没有），所以这里只画两层渐变，
 * 滚动状态由调用方从 LazyListState / ScrollState 里取。
 */
internal fun Modifier.edgeFade(start: Boolean, end: Boolean, color: Color): Modifier =
    this.drawWithContent {
        drawContent()
        val w = 22.dp.toPx()
        if (start) {
            drawRect(
                brush = Brush.horizontalGradient(listOf(color, color.copy(alpha = 0f)), 0f, w),
                size = Size(w, size.height),
            )
        }
        if (end) {
            drawRect(
                brush = Brush.horizontalGradient(listOf(color.copy(alpha = 0f), color), size.width - w, size.width),
                topLeft = Offset(size.width - w, 0f),
                size = Size(w, size.height),
            )
        }
    }
