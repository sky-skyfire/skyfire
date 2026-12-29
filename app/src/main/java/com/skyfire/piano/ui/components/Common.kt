package com.skyfire.piano.ui.components

import androidx.compose.foundation.background
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text as M3Text
import com.skyfire.piano.i18n.I18n
import androidx.compose.material3.Card as M3Card
import androidx.compose.material3.CardDefaults as M3CardDefaults
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.AppleDivider
import com.skyfire.piano.ui.kit.AppleEmpty
import com.skyfire.piano.ui.kit.AppleButtonSecondary
import com.skyfire.piano.ui.kit.AppleTag
import com.skyfire.piano.ui.kit.AppleButtonPrimary
import com.skyfire.piano.ui.kit.AppleProgress
import com.skyfire.piano.ui.kit.AppleSectionHeader
import com.skyfire.piano.ui.kit.AppleSegmented
import com.skyfire.piano.ui.kit.AppleRow
import com.skyfire.piano.ui.kit.AppleCard
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.HorizontalDivider
import com.skyfire.piano.ui.kit.CouiCard
import com.skyfire.piano.ui.kit.CouiRow
import com.skyfire.piano.ui.kit.CouiSectionTitle
import com.skyfire.piano.ui.kit.CouiSegmented
import com.skyfire.piano.ui.kit.couiPageColors
import com.itos.coui.theme.CouiTheme
import com.skyfire.piano.ui.theme.LocalSkyUiEngine
import com.skyfire.piano.ui.kit.SkyHaptics
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.theme.ThemeEngine
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.skyfire.piano.ui.kit.tapHaptic

/** 每行一张小卡（SukiSU-Nova 的 Material 排法），只在 Material 引擎下生效 */
val LocalSeparatedCards = androidx.compose.runtime.compositionLocalOf { false }

/**
 * 设置页的「一卡一行」分组：行与行之间留 8dp 缝隙，各自 20dp 圆角。
 * 这是 SukiSU-Nova 在 Material 下的排法；Miuix（它的设置页是合并卡）和 Apple 仍走 [GroupCard]。
 */
@Composable
fun SeparatedGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        GroupCard(modifier = modifier, content = content)
        return
    }
    if (LocalSkyUiEngine.current != ThemeEngine.MATERIAL) {
        GroupCard(modifier = modifier, content = content)
        return
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalSeparatedCards provides true) {
        androidx.compose.foundation.layout.Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(3.dp),
            content = content,
        )
    }
}

/** 一卡一行时，自定义内容也套一层同样的卡片，不破坏圆角和缝隙 */
@Composable
fun CardBlock(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        androidx.compose.foundation.layout.Column(modifier = modifier) { content() }
        return
    }
    if (LocalSkyUiEngine.current != ThemeEngine.MATERIAL) {
        androidx.compose.foundation.layout.Column(modifier = modifier) { content() }
        return
    }
    androidx.compose.foundation.layout.Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        content = content,
    )
}

/**
 * 分组卡片列表（Mishka ui-guidelines 的做法）：
 * 一个分区只有一张 Card，行与行之间用分隔线，而不是每个条目各一张卡。
 */
@Composable
fun GroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        CouiCard(modifier = modifier, content = content)
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        AppleCard(modifier = modifier) { Column(content = content) }
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.MATERIAL) {
        // Material 用真正的 M3 Card：低层容器色 + 20dp 圆角，不再套 Miuix 的描边卡片
        M3Card(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = M3CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(content = content)
        }
        return
    }
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(color = colors.surface),
    ) {
        Column(content = content)
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        CouiSectionTitle(text = text, modifier = modifier)
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        AppleSectionHeader(text = text, modifier = modifier)
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.MATERIAL) {
        M3Text(
            text = I18n.tr(text),
            modifier = modifier
                .fillMaxWidth()
                .padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
        )
        return
    }
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 6.dp, top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(colors.primary)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = colors.onBackgroundVariant,
        )
    }
}

@Composable
fun DividerLine(modifier: Modifier = Modifier) {
    if (LocalSeparatedCards.current) {
        // 一卡一行：行间靠 8dp 缝隙分隔，不再画线
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        com.itos.coui.layout.Divider(modifier = modifier)
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.MIUIX) {
        // Nova 的 Miuix 设置卡里行与行之间不画分隔线，靠留白分开
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        AppleDivider(modifier = modifier, insetStart = 16.dp)
        return
    }
    val color = if (LocalSkyUiEngine.current == ThemeEngine.MATERIAL) {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    } else {
        MiuixTheme.colorScheme.dividerLine
    }
    HorizontalDivider(
        modifier = modifier.padding(start = 16.dp),
        thickness = 0.6.dp,
        color = color,
    )
}

/**
 * 一行设置项：标题 + 副标题 + 右侧内容。整行可点。
 */
@Composable
fun SettingRow(
    title: String,
    subtitle: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    // 跟这一行走的附加内容（滑杆之类）：Material 一卡一行时不会被甩到卡片外面
    footer: @Composable (() -> Unit)? = null,
) {
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        CouiRow(
            title = title,
            subtitle = subtitle,
            trailing = { trailing?.invoke() },
            footer = footer,
            onClick = onClick,
            modifier = modifier,
        )
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        Column(modifier.fillMaxWidth()) {
            AppleRow(
                title = title,
                subtitle = subtitle,
                trailing = trailing,
                onClick = onClick,
                modifier = Modifier.fillMaxWidth(),
            )
            footer?.invoke()
        }
        return
    }

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    if (LocalSkyUiEngine.current == ThemeEngine.MATERIAL) {
        val separated = LocalSeparatedCards.current
        if (separated) {
            // 一卡一行：按下去缩的是整张卡（含底色和圆角），不是卡里的一小块
            val scale by animateFloatAsState(if (pressed) 0.985f else 1f, label = "rowCardScale")
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = onClick != null,
                    ) {
                        SkyHaptics.tick()
                        onClick?.invoke()
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    M3Text(
                        text = I18n.tr(title),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    trailing?.invoke()
                }
                if (subtitle != null) {
                    Spacer(Modifier.height(2.dp))
                    M3Text(
                        text = I18n.tr(subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                footer?.invoke()
            }
            return
        }
        Column(modifier.fillMaxWidth()) {
            ListItem(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (onClick != null) Modifier.tapHaptic { onClick() } else Modifier),
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = {
                    M3Text(
                        text = I18n.tr(title),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                supportingContent = if (subtitle != null) {
                    {
                        M3Text(
                            text = I18n.tr(subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    null
                },
                trailingContent = trailing,
            )
            footer?.invoke()
        }
        return
    }

    val colors = MiuixTheme.colorScheme
    // Miuix：大卡里的一行按下时整行收一点，圆角底铺满整行
    val scale by animateFloatAsState(if (pressed) 0.99f else 1f, label = "rowScale")
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(14.dp))
                .background(if (pressed) colors.primary.copy(alpha = 0.07f) else Color.Transparent)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = onClick != null,
                ) {
                    SkyHaptics.tick()
                    onClick?.invoke()
                }
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(10.dp))
                trailing()
            }
        }
        footer?.invoke()
    }
}

/** 状态色小药丸，例如「已开启 / 未开启」。 */
@Composable
fun StatusPill(text: String, ok: Boolean) {
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        val scheme = CouiTheme.colorScheme
        val tint = if (ok) scheme.accent else androidx.compose.material3.MaterialTheme.colorScheme.error
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(tint.copy(alpha = 0.14f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Text(text = text, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = tint)
        }
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        AppleTag(text = text, ok = ok, solid = ok)
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.MATERIAL) {
        val colors = MaterialTheme.colorScheme
        val tint = if (ok) colors.primary else colors.error
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = tint.copy(alpha = 0.12f),
            contentColor = tint,
        ) {
            M3Text(
                text = I18n.tr(text),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
            )
        }
        return
    }
    val colors = MiuixTheme.colorScheme
    val tint = if (ok) colors.primary else colors.error
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text = text, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = tint)
    }
}

/** 主按钮（Miuix 默认 Button 是灰胶囊，主操作需要蓝底）。 */
@Composable
fun PrimaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val tap: () -> Unit = { SkyHaptics.tick(); onClick() }
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        val scheme = CouiTheme.colorScheme
        Button(
            onClick = tap,
            modifier = modifier.height(40.dp),
            enabled = enabled,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(horizontal = 20.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = scheme.accent,
                contentColor = scheme.onAccent,
            ),
        ) {
            Text(text = text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        AppleButtonPrimary(text = text, onClick = tap, modifier = modifier, enabled = enabled)
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.MATERIAL) {
        Button(
            onClick = tap,
            modifier = modifier.height(42.dp),
            enabled = enabled,
            shape = RoundedCornerShape(13.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
        ) {
            M3Text(
                text = I18n.tr(text),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
            )
        }
        return
    }
    val colors = MiuixTheme.colorScheme
    top.yukonga.miuix.kmp.basic.Button(
        onClick = tap,
        modifier = modifier.height(42.dp),
        enabled = enabled,
        cornerRadius = 13.dp,
        minWidth = 0.dp,
        minHeight = 42.dp,
        insideMargin = PaddingValues(horizontal = 16.dp),
        colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColorsPrimary(
            color = colors.primary,
            disabledColor = colors.disabledPrimary,
            contentColor = colors.onPrimary,
            disabledContentColor = colors.disabledOnPrimary,
        ),
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) colors.onPrimary else colors.disabledOnPrimary,
        )
    }
}

@Composable
fun GhostPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val tap: () -> Unit = { SkyHaptics.tick(); onClick() }
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        FilledTonalButton(
            onClick = tap,
            modifier = modifier.height(40.dp),
            enabled = enabled,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(horizontal = 20.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant,
                contentColor = CouiTheme.colorScheme.onSurface,
            ),
        ) {
            Text(text = text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        AppleButtonSecondary(text = text, onClick = tap, modifier = modifier, enabled = enabled)
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.MATERIAL) {
        FilledTonalButton(
            onClick = tap,
            modifier = modifier.height(42.dp),
            enabled = enabled,
            shape = RoundedCornerShape(13.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
        ) {
            M3Text(
                text = I18n.tr(text),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
            )
        }
        return
    }
    val colors = MiuixTheme.colorScheme
    top.yukonga.miuix.kmp.basic.Button(
        onClick = tap,
        modifier = modifier.height(42.dp),
        enabled = enabled,
        cornerRadius = 13.dp,
        minWidth = 0.dp,
        minHeight = 42.dp,
        insideMargin = PaddingValues(horizontal = 16.dp),
        colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColors(
            color = colors.surfaceVariant,
            disabledColor = colors.surfaceVariant,
            contentColor = colors.onSurface,
            disabledContentColor = colors.disabledOnSurface,
        ),
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) colors.onSurface else colors.disabledOnSurface,
        )
    }
}

/** 分段选择（键位方案、主题、延音），选中态用主色填充。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SegmentedRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pick: (Int) -> Unit = { SkyHaptics.tick(); onSelect(it) }
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            CouiSegmented(
                options = options,
                selectedIndex = selectedIndex,
                onSelect = pick,
                modifier = modifier.fillMaxWidth(),
            )
            return
        }
    }
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        AppleSegmented(
            options = options,
            selectedIndex = selectedIndex,
            onSelect = pick,
            modifier = modifier,
        )
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.MATERIAL) {
        SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
            options.forEachIndexed { i, label ->
                SegmentedButton(
                    selected = i == selectedIndex,
                    onClick = { pick(i) },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primary,
                        activeContentColor = MaterialTheme.colorScheme.onPrimary,
                        inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    label = {
                        M3Text(
                            text = I18n.tr(label),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    },
                )
            }
        }
        return
    }
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceVariant)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { i, label ->
            val selected = i == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) colors.surface else androidx.compose.ui.graphics.Color.Transparent)
                    .tapHaptic { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = if (selected) colors.primary else colors.onSurfaceSecondary,
                )
            }
        }
    }
}

/** 空状态块：不要只放一行小灰字。 */
@Composable
fun EmptyBlock(
    text: String,
    hint: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        val scheme = CouiTheme.colorScheme
        CouiCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(text = text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
                if (hint != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(text = hint, fontSize = 11.sp, color = scheme.onSurfaceVariant)
                }
                if (actionLabel != null && onAction != null) {
                    Spacer(Modifier.height(10.dp))
                    PrimaryPill(text = actionLabel, onClick = onAction)
                }
            }
        }
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AppleEmpty(text = text, hint = hint)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(10.dp))
                AppleButtonPrimary(text = actionLabel, onClick = onAction)
            }
        }
        return
    }
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.primary.copy(alpha = 0.07f))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.onSurfaceSecondary)
        if (hint != null) {
            Spacer(Modifier.height(6.dp))
            Text(text = hint, fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(10.dp))
            PrimaryPill(text = actionLabel, onClick = onAction)
        }
    }
}

/**
 * 「正在扫描曲库」的进度块。
 *
 * 数据被清掉之后第一次扫描要读上万个文件，只写一句「正在读取…」会让人以为卡死了，
 * 所以把 done/total 露出来：一条细进度条 + 「已扫描 1,234 / 11,284」。
 * 没有进度信息（还没开始统计）时退回原来的纯文字块。
 */
@Composable
fun ScanBlock(path: String? = null) {
    val total = com.skyfire.piano.platform.ScanProgress.total
    val done = com.skyfire.piano.platform.ScanProgress.done
    if (LocalSkyUiEngine.current == ThemeEngine.APPLE) {
        AppleProgress(
            text = "正在读取乐谱目录…",
            progress = if (total > 0) com.skyfire.piano.platform.ScanProgress.fraction else null,
            countText = if (total > 0) "已扫描 ${fmtCount(done)} / ${fmtCount(total)}" else null,
            path = path,
        )
        return
    }
    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        val scheme = CouiTheme.colorScheme
        CouiCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "正在读取乐谱目录…",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                )
                if (total > 0) {
                    Spacer(Modifier.height(12.dp))
                    top.yukonga.miuix.kmp.basic.LinearProgressIndicator(
                        progress = com.skyfire.piano.platform.ScanProgress.fraction,
                        modifier = Modifier.fillMaxWidth(),
                        height = 4.dp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "已扫描 ${fmtCount(done)} / ${fmtCount(total)}",
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (path != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(text = path, fontSize = 11.sp, color = scheme.onSurfaceVariant)
                }
            }
        }
        return
    }
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.primary.copy(alpha = 0.07f))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "正在读取乐谱目录…",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = colors.onSurfaceSecondary,
        )
        if (total > 0) {
            Spacer(Modifier.height(12.dp))
            top.yukonga.miuix.kmp.basic.LinearProgressIndicator(
                progress = com.skyfire.piano.platform.ScanProgress.fraction,
                modifier = Modifier.fillMaxWidth(),
                height = 4.dp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "已扫描 ${fmtCount(done)} / ${fmtCount(total)}",
                fontSize = 11.sp,
                color = colors.onSurfaceVariantSummary,
            )
        }
        if (path != null) {
            Spacer(Modifier.height(6.dp))
            Text(text = path, fontSize = 11.sp, color = colors.onSurfaceVariantSummary)
        }
    }
}

/** 11284 -> 11,284：大数字不分组的话读起来费劲 */
private fun fmtCount(n: Int): String {
    val s = n.toString()
    if (s.length <= 3) return s
    val sb = StringBuilder()
    for ((i, c) in s.withIndex()) {
        if (i > 0 && (s.length - i) % 3 == 0) sb.append(',')
        sb.append(c)
    }
    return sb.toString()
}
