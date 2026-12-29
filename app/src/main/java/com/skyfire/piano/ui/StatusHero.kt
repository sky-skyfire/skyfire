package com.skyfire.piano.ui

import com.skyfire.piano.ui.components.StickerLayer
import com.skyfire.piano.ui.components.decodeStickers
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text as M3Text
import com.skyfire.piano.i18n.I18n
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.PrimaryPill
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.ui.kit.Glyphs
import com.skyfire.piano.ui.MainState
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.theme.LocalCouiAggressive
import com.skyfire.piano.ui.theme.LocalSkyUiEngine
import com.skyfire.piano.ui.kit.CouiCard
import com.skyfire.piano.ui.kit.couiPageColors
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.skyfire.piano.ui.kit.AppleButtonSecondary
import com.skyfire.piano.ui.kit.AppleButtonPrimary
import com.skyfire.piano.ui.kit.AppleText
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.kit.appleSurface
import com.skyfire.piano.ui.theme.AppleMetrics
import com.skyfire.piano.ui.theme.LocalAppleTokens
import com.skyfire.piano.ui.theme.ThemeEngine
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.tapHaptic

/**
 * 乐谱页顶部的「状态窗」。
 *
 * 结构照 SukiSU 的首页状态卡：上面是标签，下面是很大的状态词和版本/元信息；
 * 未就绪时用虚线（Material）或错误色提示，并把缺的项直接做成可点的 chip。
 * 两个引擎各写一套：Material 走 M3 的 Surface / Button / AssistChip，
 * Miuix 走 Card / PrimaryPill / 自绘标签，避免「只换颜色不换形」。
 */
@Composable
fun StatusHero(
    state: MainState,
    onToggleA11y: () -> Unit,
    onCalibrate: () -> Unit,
    onRequestOverlay: () -> Unit,
    onOpenPanel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val model = statusModel(state, onToggleA11y, onCalibrate, onRequestOverlay, onOpenPanel)
    val stickers = remember(state.stickerRev, state.prefs.heroStickers) {
        decodeStickers(state.prefs.heroStickers)
    }
    val engine = LocalSkyUiEngine.current
    if (engine == ThemeEngine.COUI && LocalCouiAggressive.current) {
        StatusHeroCoui(model, modifier)
        return
    }
    state.heroCardRev
    val imagePath = state.prefs.homeCardImage
    val heroImage by produceState<ImageBitmap?>(null, imagePath) {
        value = imagePath?.let { path ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            }
        }
    }
    val cardColor = when (engine) {
        ThemeEngine.APPLE -> LocalAppleTokens.current.sheet
        ThemeEngine.MATERIAL -> MaterialTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.secondaryContainer
    }
    val radius = when (engine) {
        ThemeEngine.APPLE -> AppleMetrics.R1.dp
        ThemeEngine.MATERIAL -> 28.dp
        else -> 24.dp
    }
    val image = heroImage
    Box(modifier) {
        if (image != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(radius))
                    .background(cardColor),
            ) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                // 照片上压一层卡片色；引擎自己的卡片底色此时设成透明
                Box(Modifier.fillMaxSize().background(cardColor.copy(alpha = 0.80f)))
            }
        }
        val bgAlpha = if (image != null) 0f else 1f
        when (engine) {
            ThemeEngine.APPLE -> StatusHeroApple(model, Modifier.fillMaxWidth(), bgAlpha)
            ThemeEngine.MATERIAL -> StatusHeroMaterial(model, Modifier.fillMaxWidth(), bgAlpha)
            else -> StatusHeroMiuix(model, Modifier.fillMaxWidth(), bgAlpha)
        }
        StickerLayer(stickers, Modifier.matchParentSize())
    }
}

/**
 * 激进 COUI 的状态卡：只用 COUI 的 Card / Text / Button，不画同心圆、不叠贴纸。
 * 颜色、字号、圆角全部交给 COUI-Kit，和 ColorOS 原生设置页同一套。
 */
@Composable
private fun StatusHeroCoui(model: StatusModel, modifier: Modifier) {
    val colors = couiPageColors()
    CouiCard(modifier) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            if (model.badges.isNotEmpty()) {
                CouiText(
                    text = model.badges.joinToString(" · "),
                    kind = CouiTextKind.ItemSummary,
                    color = colors.summary,
                )
                Spacer(Modifier.height(10.dp))
            }
            CouiText(text = model.status, kind = CouiTextKind.HomeTitle, color = colors.title)
            Spacer(Modifier.height(2.dp))
            CouiText(text = model.headline, kind = CouiTextKind.ItemTitle, color = colors.title)
            Spacer(Modifier.height(4.dp))
            CouiText(text = model.meta, kind = CouiTextKind.ItemSummary, color = colors.summary, maxLines = 1)
            if (model.missing.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                model.missing.forEach { action ->
                    CouiText(
                        text = action.label,
                        kind = CouiTextKind.ItemSummary,
                        color = colors.accent,
                        modifier = Modifier.tapHaptic(onClick = action.onClick),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryPill(text = model.primary.label, onClick = model.primary.onClick)
                model.secondary?.let { action ->
                    GhostPill(text = action.label, onClick = action.onClick)
                }
            }
        }
    }
}

/**
 * 图纸引擎的状态窗：不做大色块和同心圆，改成一张带标题栏的图纸——
 * 上面一行等宽编号，中间是状态词和一行元信息，右下角压一个实心主操作。
 */
@Composable
private fun StatusHeroApple(model: StatusModel, modifier: Modifier, bgAlpha: Float = 1f) {
    val t = LocalAppleTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppleMetrics.R1.dp))
            .background(t.sheet.copy(alpha = bgAlpha))
            .padding(horizontal = AppleMetrics.S1.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (model.ready) t.green else t.pencil),
            )
            Spacer(Modifier.width(8.dp))
            AppleText(
                model.status,
                color = t.inkSoft,
                fontSize = AppleMetrics.FOOTNOTE,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            model.badges.forEach { badge ->
                Box(
                    Modifier
                        .padding(start = 6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(t.fill)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    AppleText(badge, color = t.inkSoft, fontSize = 12, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        AppleText(model.headline, fontSize = 22, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        AppleText(model.meta, color = t.inkSoft, fontSize = AppleMetrics.FOOTNOTE)
        if (model.missing.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                model.missing.forEach { action ->
                    AppleText(
                        action.label,
                        modifier = Modifier.tapHaptic { action.onClick() },
                        color = t.tint,
                        fontSize = 15,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppleButtonPrimary(model.primary.label, model.primary.onClick, Modifier.weight(1f))
            if (model.secondary != null) {
                AppleButtonSecondary(model.secondary.label, model.secondary.onClick, Modifier.weight(1f))
            }
        }
    }
}

private data class StatusAction(val label: String, val onClick: () -> Unit)

private data class StatusModel(
    val ready: Boolean,
    val status: String,
    val headline: String,
    val meta: String,
    val badges: List<String>,
    val missing: List<StatusAction>,
    val primary: StatusAction,
    val secondary: StatusAction?,
)

private fun statusModel(
    state: MainState,
    onToggleA11y: () -> Unit,
    onCalibrate: () -> Unit,
    onRequestOverlay: () -> Unit,
    onOpenPanel: () -> Unit,
): StatusModel {
    val missing = buildList {
        if (!state.serviceOk) {
            add(
                StatusAction(
                    if (state.a11yOn) "重新连接演奏服务" else "开启演奏服务",
                    onToggleA11y,
                )
            )
        }
        if (!state.overlayOk) add(StatusAction("授予悬浮窗权限", onRequestOverlay))
        if (!state.layoutComplete && !state.keyboardMode) add(StatusAction("标定琴键", onCalibrate))
    }
    val primary = missing.firstOrNull() ?: StatusAction("打开悬浮窗", onOpenPanel)
    // 缺琴键但悬浮窗已经有权限时，给一个「先打开看看」的次要入口；
    // 缺服务/悬浮窗时先解决阻塞项，不再堆第二个按钮。
    val secondary = if (missing.isNotEmpty() && state.overlayOk) {
        StatusAction("打开悬浮窗", onOpenPanel)
    } else {
        null
    }
    return StatusModel(
        ready = missing.isEmpty(),
        status = if (missing.isEmpty()) "已就绪" else "未就绪",
        headline = if (missing.isEmpty()) "可以开始演奏" else "还差 ${missing.size} 项",
        meta = "${if (state.keyboardMode) state.keyboardProfile.keyCount else state.prefs.keyRows.keyCount} 键 · ${state.songs.size} 首乐谱 · ${state.injectLabel}",
        badges = listOf(state.injectLabel, "${if (state.keyboardMode) state.keyboardProfile.keyCount else state.prefs.keyRows.keyCount} 键"),
        missing = missing,
        primary = primary,
        secondary = secondary,
    )
}

// ---------------- Material 3 ----------------

@Composable
private fun StatusHeroMaterial(model: StatusModel, modifier: Modifier, bgAlpha: Float = 1f) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(28.dp)
    if (model.ready) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = colors.primaryContainer.copy(alpha = bgAlpha),
            contentColor = colors.onPrimaryContainer,
        ) {
            Box(
                Modifier.drawBehind {
                    drawStatusRings(colors.onPrimaryContainer.copy(alpha = 0.16f))
                }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 188.dp)
                        .padding(22.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        model.badges.forEach { HeroTagMaterial(it, colors.onPrimaryContainer) }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        M3Text(
                            text = I18n.tr(model.status),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Black,
                        )
                        M3Text(
                            text = I18n.tr(model.headline),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        M3Text(
                            text = I18n.tr(model.meta),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onPrimaryContainer.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Button(
                        onClick = model.primary.onClick,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary,
                        ),
                    ) {
                        M3Text(
                            text = I18n.tr(model.primary.label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = colors.surfaceContainerHigh.copy(alpha = bgAlpha),
            contentColor = colors.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind { drawDashedBorder(colors.outline) }
                    .heightIn(min = 188.dp)
                    .padding(22.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(colors.errorContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        M3Text(
                            text = "!",
                            color = colors.error,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    M3Text(
                        text = I18n.tr(model.headline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.error,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    M3Text(
                        text = I18n.tr(model.status),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Black,
                    )
                    M3Text(
                        text = I18n.tr(model.meta),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        model.missing.forEach { action ->
                            AssistChip(
                                onClick = action.onClick,
                                label = {
                                    M3Text(
                                        text = I18n.tr(action.label),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    labelColor = colors.error,
                                    containerColor = colors.errorContainer.copy(alpha = 0.55f),
                                ),
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = model.primary.onClick,
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        M3Text(
                            text = I18n.tr(model.primary.label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    model.secondary?.let { action ->
                        OutlinedButton(
                            onClick = action.onClick,
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            M3Text(
                                text = I18n.tr(action.label),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroTagMaterial(text: String, tint: Color) {
    Surface(
        shape = CircleShape,
        color = tint.copy(alpha = 0.14f),
        contentColor = tint,
    ) {
        M3Text(
            text = I18n.tr(text),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

// ---------------- Miuix ----------------

@Composable
private fun StatusHeroMiuix(model: StatusModel, modifier: Modifier, bgAlpha: Float = 1f) {
    val colors = MiuixTheme.colorScheme
    if (model.ready) {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .border(0.8.dp, colors.primary.copy(alpha = 0.14f), RoundedCornerShape(24.dp)),
            cornerRadius = 24.dp,
            insideMargin = PaddingValues(0.dp),
            colors = CardDefaults.defaultColors(color = colors.secondaryContainer.copy(alpha = bgAlpha)),
        ) {
            Box {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 8.dp, bottom = 6.dp)
                        .size(112.dp),
                ) {
                    Glyphs.RingCheck(colors.primary.copy(alpha = 0.12f))
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 188.dp)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        model.badges.forEach { HeroTagMiuix(it) }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = I18n.tr(model.status),
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                        )
                        Text(
                            text = I18n.tr(model.headline),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = I18n.tr(model.meta),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryPill(
                            text = I18n.tr(model.primary.label),
                            onClick = model.primary.onClick,
                        )
                        model.secondary?.let { action ->
                            GhostPill(text = I18n.tr(action.label), onClick = action.onClick)
                        }
                    }
                }
            }
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            insideMargin = PaddingValues(0.dp),
            colors = CardDefaults.defaultColors(color = colors.surface.copy(alpha = bgAlpha)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 188.dp)
                    .padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(colors.error.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "!",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.error,
                        )
                    }
                    Text(
                        text = I18n.tr(model.headline),
                        fontSize = 13.sp,
                        color = colors.error,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = I18n.tr(model.status),
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = I18n.tr(model.meta),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(7.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        model.missing.forEach { action ->
                            MissingTagMiuix(action)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryPill(
                        text = I18n.tr(model.primary.label),
                        onClick = model.primary.onClick,
                    )
                    model.secondary?.let { action ->
                        GhostPill(text = I18n.tr(action.label), onClick = action.onClick)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroTagMiuix(text: String) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(colors.primary.copy(alpha = 0.12f))
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = colors.primary,
        )
    }
}

@Composable
private fun MissingTagMiuix(action: StatusAction) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(colors.error.copy(alpha = 0.10f))
            .tapHaptic { action.onClick() }
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Text(
            text = I18n.tr(action.label),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = colors.error,
        )
    }
}

// ---------------- 自绘装饰 ----------------

private fun DrawScope.drawStatusRings(color: Color) {
    val center = Offset(size.width - 36.dp.toPx(), 32.dp.toPx())
    val stroke = 2.dp.toPx()
    drawCircle(color = color, radius = 112.dp.toPx(), center = center, style = Stroke(stroke))
    drawCircle(
        color = color,
        radius = 84.dp.toPx(),
        center = center,
        style = Stroke(
            stroke,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 8.dp.toPx())),
        ),
    )
    drawCircle(color = color, radius = 56.dp.toPx(), center = center, style = Stroke(stroke))
    drawCircle(color = color, radius = 18.dp.toPx(), center = center)
}

private fun DrawScope.drawDashedBorder(color: Color) {
    val stroke = 1.5.dp.toPx()
    val radius = 28.dp.toPx() - stroke / 2
    drawRoundRect(
        color = color.copy(alpha = 0.6f),
        topLeft = Offset(stroke / 2, stroke / 2),
        size = size.copy(width = size.width - stroke, height = size.height - stroke),
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(
            stroke,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
        ),
    )
}
