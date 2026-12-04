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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.kit.Card
import com.skyfire.piano.ui.kit.CardDefaults
import com.skyfire.piano.ui.kit.LocalSkyUiEngine
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.theme.ThemeEngine
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 首次启动的免责协议。不提供关闭按钮、不允许返回键/点外部跳过；
 * 按钮在 [Disclaimer.READ_SECONDS] 秒倒计时结束前一直置灰。
 */
@Composable
fun DisclaimerDialog(onAccept: () -> Unit) {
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
    var remaining by remember { mutableIntStateOf(Disclaimer.READ_SECONDS) }

    LaunchedEffect(Unit) {
        while (remaining > 0) {
            delay(1000)
            remaining -= 1
        }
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
                        text = "请先阅读以下条款。倒计时结束前不会显示可关闭的按钮。",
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
