package com.skyfire.piano.ui.components

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import com.skyfire.piano.ui.kit.Slider
import com.skyfire.piano.ui.kit.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.tapHaptic

/**
 * 主页状态卡上的自定义贴纸，交互照 SukiSU-Nova 的 HomeCardSticker：
 * 每张卡最多几张图，位置/大小/角度都按卡片宽高的比例存，换屏幕尺寸也不会跑位。
 */
data class Sticker(
    val path: String,
    val x: Float = 0.72f,
    val y: Float = 0.34f,
    val size: Float = 0.22f,
    val rot: Float = -8f,
) {
    companion object {
        const val MAX_COUNT = 5
    }
}

fun decodeStickers(json: String): List<Sticker> = runCatching {
    val arr = JSONArray(json)
    buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val path = o.optString("path")
            if (path.isEmpty()) continue
            add(
                Sticker(
                    path = path,
                    x = o.optDouble("x", 0.72).toFloat().coerceIn(0f, 1f),
                    y = o.optDouble("y", 0.34).toFloat().coerceIn(0f, 1f),
                    size = o.optDouble("size", 0.22).toFloat().coerceIn(0.12f, 0.35f),
                    rot = o.optDouble("rot", -8.0).toFloat().coerceIn(-180f, 180f),
                ),
            )
        }
    }
}.getOrDefault(emptyList())

fun encodeStickers(list: List<Sticker>): String {
    val arr = JSONArray()
    list.forEach {
        arr.put(
            JSONObject()
                .put("path", it.path)
                .put("x", it.x.toDouble())
                .put("y", it.y.toDouble())
                .put("size", it.size.toDouble())
                .put("rot", it.rot.toDouble()),
        )
    }
    return arr.toString()
}

private fun decodeSticker(resolver: ContentResolver, path: String): ImageBitmap? = runCatching {
    val uri = path.toUri()
    val source = ImageDecoder.createSource(resolver, uri)
    val bitmap: Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val max = 512
        val w = info.size.width.coerceAtLeast(1)
        val h = info.size.height.coerceAtLeast(1)
        val scale = max.toFloat() / maxOf(w, h)
        if (scale < 1f) {
            decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
        }
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    bitmap.asImageBitmap()
}.getOrNull()

@Composable
fun rememberStickerBitmap(path: String): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) { decodeSticker(context.contentResolver, path) }
    }
    return bitmap
}

/** 把贴纸按比例铺到父容器上；不拦截触摸，底下的按钮照常可点。 */
@Composable
fun StickerLayer(stickers: List<Sticker>, modifier: Modifier = Modifier) {
    if (stickers.isEmpty()) return
    BoxWithConstraints(modifier) {
        val cardW = maxWidth
        val cardH = maxHeight
        stickers.forEach { s ->
            val bitmap = rememberStickerBitmap(s.path) ?: return@forEach
            val w = cardW * s.size
            val h = w * (bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1))
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .offset(x = cardW * s.x - w / 2, y = cardH * s.y - h / 2)
                    .width(w)
                    .graphicsLayer { rotationZ = s.rot },
            )
        }
    }
}

/** 贴纸编辑：拖位置、调大小和角度；预览按卡片比例 360:196。 */
@Composable
fun StickerEditorDialog(
    initial: Sticker,
    onDismiss: () -> Unit,
    onSave: (Sticker) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    var s by remember(initial) { mutableStateOf(initial) }
    var boxSize by remember { mutableStateOf(Offset(1f, 1f)) }
    val bitmap = rememberStickerBitmap(s.path)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .widthIn(max = 420.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(colors.surface)
                    .padding(16.dp),
            ) {
                Text("调整贴纸", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(360f / 196f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.surfaceVariant)
                        .onSizeChanged { boxSize = Offset(it.width.toFloat(), it.height.toFloat()) }
                        .pointerInput(Unit) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                s = s.copy(
                                    x = (s.x + drag.x / boxSize.x).coerceIn(0f, 1f),
                                    y = (s.y + drag.y / boxSize.y).coerceIn(0f, 1f),
                                )
                            }
                        },
                ) {
                    if (bitmap != null) {
                        val d = LocalDensity.current
                        val wDp = with(d) { (boxSize.x * s.size).toDp() }
                        val hDp = wDp * (bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1))
                        val cx = with(d) { (boxSize.x * s.x).toDp() }
                        val cy = with(d) { (boxSize.y * s.y).toDp() }
                        Image(
                            bitmap = bitmap,
                            contentDescription = null,
                            modifier = Modifier
                                .offset(x = cx - wDp / 2, y = cy - hDp / 2)
                                .width(wDp)
                                .graphicsLayer { rotationZ = s.rot },
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("大小", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                Slider(
                    value = s.size,
                    onValueChange = { s = s.copy(size = it) },
                    valueRange = 0.12f..0.35f,
                )
                Spacer(Modifier.height(8.dp))
                Text("角度", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                Slider(
                    value = s.rot,
                    onValueChange = { s = s.copy(rot = it) },
                    valueRange = -180f..180f,
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "删除",
                        fontSize = 14.sp,
                        color = colors.error,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.error.copy(alpha = 0.10f))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .tapHaptic { onDelete() },
                    )
                    Spacer(Modifier.width(8.dp))
                    Spacer(Modifier.weight(1f))
                    Text(
                        "取消",
                        fontSize = 14.sp,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .tapHaptic { onDismiss() },
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "完成",
                        fontSize = 14.sp,
                        color = colors.onPrimary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.primary)
                            .padding(horizontal = 18.dp, vertical = 8.dp)
                            .tapHaptic { onSave(s) },
                    )
                }
            }
        }
    }
}
