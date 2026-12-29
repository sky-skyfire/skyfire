package com.skyfire.piano.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.dialog.CouiDialogPlacement
import com.itos.coui.dialog.Dialog as CouiDialog
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiTheme
import com.skyfire.piano.i18n.I18n
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.theme.LocalSkyUiEngine
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.theme.ThemeEngine
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 覆盖层里的提示语：倒计时期间说明还不能关。 */
private const val DISCLAIMER_HINT = "请先阅读以下条款。倒计时结束前不会显示可关闭的按钮。"

/**
 * 首次启动的免责协议。不提供关闭按钮、不允许返回键/点外部跳过；
 * 按钮在 [Disclaimer.READ_SECONDS] 秒倒计时结束前一直置灰。
 *
 * COUI 引擎下用 COUI-Kit 的 `dialog.Dialog`（居中），其余引擎保持原来的卡片弹窗。
 */
@Composable
fun DisclaimerDialog(onAccept: () -> Unit) {
    var remaining by remember { mutableIntStateOf(Disclaimer.READ_SECONDS) }

    LaunchedEffect(Unit) {
        while (remaining > 0) {
            delay(1000)
            remaining -= 1
        }
    }

    if (LocalSkyUiEngine.current == ThemeEngine.COUI) {
        CouiDisclaimerDialog(remaining = remaining, onAccept = onAccept)
        return
    }

    val material = LocalSkyUiEngine.current == ThemeEngine.MATERIAL
    val cardColor = if (material) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MiuixTheme.colorScheme.surface
    }
    val onSurface = if (material) MaterialTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurface
    val muted = if (material) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MiuixTheme.colorScheme.onSurfaceVariantSummary
    }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.58f))
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
                cornerRadius = 24.dp,
                insideMargin = PaddingValues(0.dp),
                colors = CardDefaults.defaultColors(color = cardColor),
            ) {
                Column(Modifier.padding(22.dp)) {
                    Text(
                        text = Disclaimer.TITLE,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = DISCLAIMER_HINT,
                        fontSize = 11.sp,
                        color = muted,
                    )
                    Spacer(Modifier.height(14.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Disclaimer.paragraphs.forEachIndexed { i, paragraph ->
                            if (i > 0) Spacer(Modifier.height(10.dp))
                            Text(
                                text = paragraph,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = onSurface,
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    PrimaryPill(
                        text = if (remaining > 0) {
                            "请阅读完（${remaining}s）"
                        } else {
                            "我已阅读并同意"
                        },
                        onClick = onAccept,
                        enabled = remaining <= 0,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/**
 * COUI 版免责声明：标题走 `title`、说明走 `message`、条款正文走 `content`。
 *
 * 正文不需要自己加 `verticalScroll` —— COUI 的 Dialog 已经把 message + content
 * 包在一个 `weight(1f).verticalScroll(...)` 的列里，自己再套一层会让内层抢走手势、
 * 外层滚不动。content 槽没有横向内边距，按 `CouiDialogDefaults.contentPadding` 补。
 */
@Composable
private fun CouiDisclaimerDialog(remaining: Int, onAccept: () -> Unit) {
    val body = CouiTheme.colorScheme.onSurface
    CouiDialog(
        onDismissRequest = {},
        confirmAction = CouiDialogAction(
            text = if (remaining > 0) {
                "请阅读完（${remaining}s）"
            } else {
                "我已阅读并同意"
            },
            onClick = onAccept,
            enabled = remaining <= 0,
            style = CouiDialogActionStyle.Primary,
        ),
        title = I18n.tr(Disclaimer.TITLE),
        message = I18n.tr(DISCLAIMER_HINT),
        placement = CouiDialogPlacement.Center,
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CouiDialogDefaults.contentPadding),
        ) {
            Disclaimer.paragraphs.forEachIndexed { i, paragraph ->
                if (i > 0) Spacer(Modifier.height(10.dp))
                CouiText(
                    text = I18n.tr(paragraph),
                    kind = CouiTextKind.ItemSummary,
                    color = body,
                    textAlign = TextAlign.Start,
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
