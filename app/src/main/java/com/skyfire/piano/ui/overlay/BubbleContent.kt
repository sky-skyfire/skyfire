package com.skyfire.piano.ui.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.ui.kit.Glyphs
import com.skyfire.piano.ui.kit.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.tapHaptic

/** 收起后的小球：点一下展开面板，拖动能挪位置。 */
@Composable
fun BubbleContent(
    playing: Boolean,
    onDrag: (Float, Float) -> Unit,
    onExpand: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .size(54.dp)
            .clip(CircleShape)
            .background(if (playing) colors.primary else colors.surface.copy(alpha = 0.94f))
            .tapHaptic { onExpand() }
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    onDrag(drag.x, drag.y)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(22.dp)) {
                Glyphs.Note(if (playing) colors.onPrimary else colors.primary)
            }
            Text(
                text = if (playing) "演奏中" else "已暂停",
                fontSize = 8.sp,
                fontWeight = FontWeight.Medium,
                color = if (playing) colors.onPrimary else colors.onSurfaceVariantSummary,
            )
        }
    }
}
