package com.skyfire.piano.ui.kit

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.CouiPageColors
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Item
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.menu.couiMenuAnchor
import com.itos.coui.menu.rememberCouiMenuAnchor
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.navigation.NavigationBar
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiTheme
import com.skyfire.piano.i18n.I18n

/**
 * COUI（ColorOS 17）引擎的公共部件。
 *
 * 页面只从这里取组件：卡片、分组标题、设置行、弹出菜单、分段选择和底栏都用
 * COUI-Kit 自己的实现，不在页面里另拼一套外观。
 */

@Composable
fun couiPageColors(): CouiPageColors = CouiPageDefaults.themeColors()

/** ColorOS 的 24dp 平滑圆角卡片。行内容由调用方给，通常是一串 [CouiRow] + Divider。 */
@Composable
fun CouiCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = couiPageColors()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(CouiPageDefaults.shape)
            .background(colors.card),
        content = content,
    )
}

/** 分组标题：12sp、32dp 起点，和 COUI 设置页的 Group 标题一致。 */
@Composable
fun CouiSectionTitle(text: String, modifier: Modifier = Modifier) {
    val colors = couiPageColors()
    CouiText(
        text = I18n.tr(text),
        kind = CouiTextKind.GroupTitle,
        color = colors.summary,
        textAlign = TextAlign.Start,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
    )
}

/**
 * 设置行：COUI 的 `Item`（16sp 标题 + 13sp 说明 + 尾部槽）。
 * 行本身承担点击与按压反馈，滑杆之类的附加内容放 [footer]。
 */
@Composable
fun CouiRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    trailing: @Composable () -> Unit = {},
    footer: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val colors = couiPageColors()
    val summarySlot: (@Composable () -> Unit)? = subtitle?.takeIf { it.isNotBlank() }?.let { text ->
        {
            CouiText(
                text = I18n.tr(text),
                kind = CouiTextKind.ItemSummary,
                color = if (enabled) colors.summary else colors.disabled,
                textAlign = TextAlign.Start,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    Column(modifier.fillMaxWidth()) {
        Item(
            modifier = Modifier.fillMaxWidth(),
            icon = icon,
            enabled = enabled,
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            title = {
                CouiText(
                    text = I18n.tr(title),
                    kind = CouiTextKind.ItemTitle,
                    color = if (enabled) colors.title else colors.disabled,
                    textAlign = TextAlign.Start,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            summary = summarySlot,
            trailing = trailing,
        )
        footer?.invoke()
    }
}

/**
 * 选项行：整行触发 COUI 的锚点菜单，菜单跟随触点弹出。
 * 用在「键位方案 / 主题 / 字体缩放」这类下拉设置上。
 */
@Composable
fun CouiPopupRow(
    title: String,
    value: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val dark = CouiTheme.isDark
    val colors = couiPageColors()
    val source = remember { MutableInteractionSource() }
    val anchor = rememberCouiMenuAnchor()
    val smallWindow = LocalContext.current.findActivity()?.isInMultiWindowMode == true
    var expanded by remember { mutableStateOf(false) }
    val summarySlot: (@Composable () -> Unit)? = subtitle?.takeIf { it.isNotBlank() }?.let { text ->
        {
            CouiText(
                text = I18n.tr(text),
                kind = CouiTextKind.ItemSummary,
                color = if (enabled) colors.summary else colors.disabled,
                textAlign = TextAlign.Start,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    Box(modifier) {
        Item(
            modifier = Modifier
                .fillMaxWidth()
                .couiMenuAnchor(anchor)
                .couiButtonFeedback(dark, source, enabled, list = true, hoverLocked = expanded)
                .clickable(source, indication = null, enabled = enabled, role = Role.Button) {
                    SkyHaptics.tick()
                    if (smallWindow) expanded = !expanded else anchor.open { expanded = true }
                },
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            title = {
                CouiText(
                    text = I18n.tr(title),
                    kind = CouiTextKind.ItemTitle,
                    color = if (enabled) colors.title else colors.disabled,
                    textAlign = TextAlign.Start,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            summary = summarySlot,
            trailing = {
                CouiText(
                    text = I18n.tr(value),
                    kind = CouiTextKind.ItemValue,
                    color = if (enabled) colors.summary else colors.disabled,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = CouiIcons.Outlined.Popup,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(width = 14.dp, height = 24.dp),
                    tint = if (dark) Color(0x4DFFFFFF) else Color(0x42000000),
                )
            },
        )
        val items = options.mapIndexed { index, label ->
            CouiMenuItem(index, I18n.tr(label), selected = index == selectedIndex)
        }
        val onClick: (CouiMenuItem<Int>) -> Unit = { item ->
            expanded = false
            onSelect(item.value)
        }
        if (smallWindow) {
            // 小窗里不要再跟触点走：省略 anchor，COUI 会按这一行的容器定位。
            // 外观仍是原来的 COUI Menu，只是位置固定在行下方。
            Menu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                items = items,
                onItemClick = onClick,
            )
        } else {
            Menu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                items = items,
                onItemClick = onClick,
                anchor = anchor,
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** ColorOS 的分段选择：卡片里用填色版本，不传 backdrop。 */
@RequiresApi(34)
@Composable
fun CouiSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    SegmentedControl(
        modifier = modifier,
        labels = options.map { I18n.tr(it) },
        selectedIndex = selectedIndex,
        onSelected = onSelect,
        dark = CouiTheme.isDark,
        enabled = enabled,
    )
}

/** COUI 浮动底栏（API 34+）。渲染器由调用方创建并处理失败降级。 */
@RequiresApi(34)
@Composable
fun CouiNavigationBar(
    items: List<CouiNavigationItem>,
    selectedIndex: Int,
    onSelection: (Int) -> Unit,
    backdrop: CouiBackdrop,
    renderer: CouiFloatingRenderer,
    modifier: Modifier = Modifier,
) {
    NavigationBar(
        modifier = modifier,
        backdrop = backdrop,
        renderer = renderer,
        items = items,
        selectedIndex = selectedIndex,
        onSelection = onSelection,
    )
}
