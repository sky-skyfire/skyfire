package com.skyfire.piano.ui

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.skyfire.piano.ui.theme.Backdrops
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 全局背景层。
 *
 * 参考 SukiSU-Nova 的外观叠层：预设渐变或者相册图片，图片可以在内存里按宽度压到
 * 1600px 再模糊，不占常驻大图；最后一层主题底色遮罩保证浅色主题也不刺眼。
 * 关闭时直接不组合任何东西（返回早，零开销）。
 */
@Composable
fun PageBackdrop(state: MainState, modifier: Modifier = Modifier) {
    val preset = Backdrops.byId(state.backdrop)
    val custom = state.backdrop == "custom"
    val bitmap = rememberBackdropBitmap(if (custom) state.backdropUri else "")
    if (!custom && preset == null) return
    if (custom && bitmap == null) return

    val blurDp = Backdrops.blurDp(state.backdropBlur)
    val veil = MaterialTheme.colorScheme.background
    // 浅色主题下预设渐变先兑白成粉彩，再盖一层薄纱；照片则要更厚的纱保住文字对比度
    val light = veil.luminance() > 0.5f
    val presetColors = preset?.colors?.map { color ->
        if (light) lerp(Color(color), Color.White, 0.72f) else Color(color)
    }
    val veilAlpha = when {
        light && preset != null -> (0.12f + Backdrops.veilAlpha(state.backdropDim) * 0.5f).coerceIn(0f, 0.9f)
        light -> (0.35f + Backdrops.veilAlpha(state.backdropDim) * 0.5f).coerceIn(0f, 0.92f)
        else -> Backdrops.veilAlpha(state.backdropDim)
    }
    Box(modifier.fillMaxSize()) {
        if (custom && bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(blurDp.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded),
            )
        } else if (preset != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(presetColors.orEmpty())),
            )
        }
        // 遮罩用主题底色：深色主题压暗，浅色主题提亮，前景文字始终能读
        Box(
            Modifier
                .fillMaxSize()
                .background(veil.copy(alpha = veilAlpha)),
        )
    }
}

@Composable
private fun rememberBackdropBitmap(uri: String): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, uri) {
        value = if (uri.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { decodeBackdrop(context.contentResolver, uri.toUri()) }.getOrNull()
            }
        }
    }
    return bitmap
}

private fun decodeBackdrop(resolver: ContentResolver, uri: Uri): ImageBitmap? {
    val source = ImageDecoder.createSource(resolver, uri)
    val bitmap: Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val width = info.size.width
        if (width > 1600) {
            val height = (info.size.height.toLong() * 1600 / width).toInt().coerceAtLeast(1)
            decoder.setTargetSize(1600, height)
        }
    }
    return bitmap.asImageBitmap()
}
