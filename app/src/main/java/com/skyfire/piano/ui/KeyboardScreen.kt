package com.skyfire.piano.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyfire.piano.core.keys.KeyboardProfile
import com.skyfire.piano.core.keys.KeyboardProfiles
import com.skyfire.piano.core.sheet.KeyRows
import com.skyfire.piano.ui.components.DividerLine
import com.skyfire.piano.ui.components.GhostPill
import com.skyfire.piano.ui.components.GroupCard
import com.skyfire.piano.ui.components.PrimaryPill
import com.skyfire.piano.ui.components.OptionPreference
import com.skyfire.piano.ui.components.SectionHeader
import com.skyfire.piano.ui.components.SettingRow
import com.skyfire.piano.ui.components.SegmentedRow
import com.skyfire.piano.ui.components.StatusPill
import com.skyfire.piano.ui.kit.Text
import com.skyfire.piano.ui.kit.TextField
import com.skyfire.piano.ui.kit.WindowDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 键盘模式二级页：选后端、管理多套方案、改每个音对应的物理键。
 *
 * 一套方案包含「键数（14/15/21）+ 每个音的 Android/Linux/HID 三套码」。
 * 内置的Sky 15 键不可改，复制后可以任意编辑。
 */
@Composable
internal fun KeyboardScreen(
    state: MainState,
    onBack: () -> Unit,
    onBackendChange: (String) -> Unit,
    onProfileChanged: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val profile = state.keyboardProfile
    var editIndex by remember { mutableStateOf<Int?>(null) }
    var keyDraft by remember { mutableStateOf("") }
    var keyError by remember { mutableStateOf<String?>(null) }
    var showNew by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newRows by remember { mutableStateOf(KeyRows.K15) }
    var deleteTarget by remember { mutableStateOf<KeyboardProfile?>(null) }
    var showCustom by remember { mutableStateOf(false) }
    var customName by remember { mutableStateOf("") }
    var customCountDraft by remember { mutableStateOf("") }
    var customColsDraft by remember { mutableStateOf("") }
    var customError by remember { mutableStateOf<String?>(null) }
    var showDevice by remember { mutableStateOf(false) }
    var deviceNameDraft by remember { mutableStateOf("") }
    var vendorDraft by remember { mutableStateOf("") }
    var productDraft by remember { mutableStateOf("") }
    var versionDraft by remember { mutableStateOf("") }
    var deviceError by remember { mutableStateOf<String?>(null) }

    fun openDeviceEditor() {
        deviceNameDraft = profile.deviceName
        vendorDraft = KeyboardProfiles.formatId(profile.vendorId)
        productDraft = KeyboardProfiles.formatId(profile.productId)
        versionDraft = KeyboardProfiles.formatId(profile.deviceVersion)
        deviceError = null
        showDevice = true
    }

    SubPage(
        state = state,
        key = "keyboard",
        title = "键盘模式",
        subtitle = "${profile.name} · ${profile.keyCount} 键 · ${state.keyboardBackendLabel}",
        onBack = onBack,
    ) { mod ->
        Column(mod) {
            SectionHeader("后端")
            GroupCard {
                                OptionPreference(
                    title = "注入方式",
                    subtitle = if (state.keyboardBackend == "uhid") {
                        "UHID：HID report descriptor，无 6KRO 限制；需要 /dev/uhid"
                    } else {
                        "uinput：直接写输入事件，兼容性最好（默认）"
                    },
                    options = listOf("uinput", "UHID"),
                    selectedIndex = if (state.keyboardBackend == "uhid") 1 else 0,
                    onSelect = { i ->
                        onBackendChange(if (i == 1) "uhid" else "uinput")
                    },
                )
                DividerLine()
                SettingRow(
                    title = "当前状态",
                    subtitle = state.shellDetail,
                    trailing = {
                        StatusPill(
                            if (state.keyboardMode) "已启用" else "未启用",
                            state.keyboardMode && state.shellBackend != "none",
                        )
                    },
                )
            }

            SectionHeader("挂载设备")
            GroupCard {
                SettingRow(
                    title = "键盘名称",
                    subtitle = if (profile.builtin) {
                        "内置方案：${profile.deviceName}（复制后可改）"
                    } else {
                        profile.deviceName
                    },
                    trailing = {
                        Text(
                            if (profile.builtin) "内置" else "修改",
                            fontSize = 12.sp,
                            color = if (profile.builtin) colors.onSurfaceVariantSummary else colors.primary,
                        )
                    },
                    onClick = { if (!profile.builtin) openDeviceEditor() },
                )
                DividerLine()
                SettingRow(
                    title = "厂商 / 产品 ID",
                    subtitle = "${KeyboardProfiles.formatId(profile.vendorId)} / " +
                        KeyboardProfiles.formatId(profile.productId) +
                        " · 版本 ${KeyboardProfiles.formatId(profile.deviceVersion)}",
                    trailing = {
                        Text(
                            if (profile.builtin) "内置" else "修改",
                            fontSize = 12.sp,
                            color = if (profile.builtin) colors.onSurfaceVariantSummary else colors.primary,
                        )
                    },
                    onClick = { if (!profile.builtin) openDeviceEditor() },
                )
            }

            SectionHeader("键盘方案")
            GroupCard {
                state.keyboardProfiles.forEachIndexed { index, p ->
                    if (index > 0) DividerLine()
                    SettingRow(
                        title = p.name + if (p.builtin) " · 内置" else "",
                        subtitle = "${p.keyCount} 键 · " + if (p.complete) {
                            p.bindings.take(5).joinToString(" ") { it.label } + "…"
                        } else {
                            "还有键没设置"
                        },
                        trailing = {
                            if (p.id == profile.id) {
                                Text("使用中", fontSize = 12.sp, color = colors.primary, fontWeight = FontWeight.Medium)
                            } else {
                                Text("切换", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                            }
                        },
                        onClick = {
                            state.selectKeyboardProfile(p)
                            onProfileChanged()
                        },
                    )
                }
                DividerLine()
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostPill("新建方案", onClick = {
                        newName = ""
                        newRows = profile.keyRows
                        showNew = true
                    }, modifier = Modifier.weight(1f))
                    PrimaryPill(
                        text = "复制当前",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val copy = KeyboardProfiles.duplicate(profile)
                            state.saveKeyboardProfile(copy)
                            state.selectKeyboardProfile(copy)
                            onProfileChanged()
                        },
                    )
                }
                DividerLine()
                Row(Modifier.fillMaxWidth().padding(12.dp)) {
                    GhostPill(
                        "自定义键数（1–32）",
                        onClick = {
                            customName = ""
                            customCountDraft = profile.keyCount.toString()
                            customColsDraft = profile.cols.toString()
                            customError = null
                            showCustom = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (!profile.builtin) {
                    DividerLine()
                    SettingRow(
                        title = "删除当前方案",
                        subtitle = "不会影响内置方案，也不会删除乐谱",
                        trailing = { Text("删除", fontSize = 12.sp, color = colors.error) },
                        onClick = { deleteTarget = profile },
                    )
                }
            }

            SectionHeader("按键映射 · ${profile.keyCount} 个音")
            if (!profile.builtin) {
                GroupCard {
                    profile.bindings.forEachIndexed { index, b ->
                        if (index > 0) DividerLine()
                        SettingRow(
                            title = "第 ${index + 1} 音",
                            subtitle = if (b.assigned) b.label else "未设置",
                            trailing = {
                                Text(
                                    if (b.assigned) "${b.label} · 修改" else "设置",
                                    fontSize = 12.sp,
                                    color = if (b.assigned) colors.primary else colors.error,
                                )
                            },
                            onClick = {
                                editIndex = index
                                keyDraft = if (b.assigned) b.label else ""
                                keyError = null
                            },
                        )
                    }
                }
            } else {
                GroupCard {
                    SettingRow(
                        title = "内置方案不可直接改",
                        subtitle = "先点「复制当前」得到一份可编辑的方案，再改键位",
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "键位输入支持 A-Z、0-9、符号，也支持 SPACE / ENTER / TAB / ESC / BACKSPACE / LEFT / RIGHT / UP / DOWN / F1..F12。",
                fontSize = 11.sp,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            Spacer(Modifier.height(100.dp))
        }
    }

    if (showNew) {
        WindowDialog(
            show = true,
            title = "新建键盘方案",
            summary = "选择这套方案要接的谱面键数；新建后会直接切换过去。",
            onDismissRequest = { showNew = false },
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                TextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = "方案名称，例如「双手 21 键」",
                    useLabelAsPlaceholder = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Text("谱面键数", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
                Spacer(Modifier.height(6.dp))
                SegmentedRow(
                    options = KeyRows.entries.map { "${it.keyCount} 键" },
                    selectedIndex = KeyRows.entries.indexOf(newRows),
                    onSelect = { i -> newRows = KeyRows.entries[i] },
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostPill("取消", onClick = { showNew = false }, modifier = Modifier.weight(1f))
                    PrimaryPill(
                        text = "创建",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val p = KeyboardProfiles.newBlank(newName, newRows)
                            state.saveKeyboardProfile(p)
                            state.selectKeyboardProfile(p)
                            showNew = false
                            onProfileChanged()
                        },
                    )
                }
            }
        }
    }

    if (showCustom) {
        WindowDialog(
            show = true,
            title = "自定义键数",
            summary = "键盘模式支持 1–${KeyboardProfile.MAX_CUSTOM_KEYS} 个音。键数决定方案里有几个音；列数只影响 2Key4 这种行列式谱面，扁平 1KeyN 谱面用不到列数。",
            onDismissRequest = { showCustom = false },
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                TextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = "方案名称，可留空",
                    useLabelAsPlaceholder = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "键数（音的数量）",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(4.dp))
                        TextField(
                            value = customCountDraft,
                            onValueChange = {
                                customCountDraft = it
                                customError = null
                            },
                            label = "1..32",
                            useLabelAsPlaceholder = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "列数（每行几个键）",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(4.dp))
                        TextField(
                            value = customColsDraft,
                            onValueChange = {
                                customColsDraft = it
                                customError = null
                            },
                            label = "1..32",
                            useLabelAsPlaceholder = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "列数不能大于键数；不确定就填键数，或者按游戏里一行的琴键数填。",
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariantSummary,
                )
                if (customError != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(customError!!, fontSize = 11.sp, color = colors.error)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostPill("取消", onClick = { showCustom = false }, modifier = Modifier.weight(1f))
                    PrimaryPill(
                        text = "创建",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val n = customCountDraft.trim().toIntOrNull()
                            val c = customColsDraft.trim().toIntOrNull()
                            when {
                                n == null || n !in 1..KeyboardProfile.MAX_CUSTOM_KEYS ->
                                    customError = "键数要是 1..${KeyboardProfile.MAX_CUSTOM_KEYS}"
                                c == null || c !in 1..KeyboardProfile.MAX_CUSTOM_KEYS ->
                                    customError = "列数要是 1..${KeyboardProfile.MAX_CUSTOM_KEYS}"
                                c > n -> customError = "列数不能大于键数"
                                else -> {
                                    val p = KeyboardProfiles.newCustom(customName, n, c)
                                    state.saveKeyboardProfile(p)
                                    state.selectKeyboardProfile(p)
                                    showCustom = false
                                    onProfileChanged()
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    if (showDevice) {
        WindowDialog(
            show = true,
            title = "挂载键盘信息",
            summary = "这些字段会写进 uinput / UHID 设备，保存后自动重启键盘；名称最多 "
                + "${KeyboardProfiles.MAX_DEVICE_NAME} 个字符。",
            onDismissRequest = { showDevice = false },
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                TextField(
                    value = deviceNameDraft,
                    onValueChange = {
                        deviceNameDraft = it
                        deviceError = null
                    },
                    label = "设备名称，例如 Skyfire Keyboard",
                    useLabelAsPlaceholder = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextField(
                        value = vendorDraft,
                        onValueChange = {
                            vendorDraft = it
                            deviceError = null
                        },
                        label = "Vendor 0x1209",
                        useLabelAsPlaceholder = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextField(
                        value = productDraft,
                        onValueChange = {
                            productDraft = it
                            deviceError = null
                        },
                        label = "Product 0x0001",
                        useLabelAsPlaceholder = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                TextField(
                    value = versionDraft,
                    onValueChange = {
                        versionDraft = it
                        deviceError = null
                    },
                    label = "设备版本 0x0001",
                    useLabelAsPlaceholder = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (deviceError != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(deviceError!!, fontSize = 11.sp, color = colors.error)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostPill("取消", onClick = { showDevice = false }, modifier = Modifier.weight(1f))
                    PrimaryPill(
                        text = "保存",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val vendor = KeyboardProfiles.parseId(vendorDraft)
                            val product = KeyboardProfiles.parseId(productDraft)
                            val version = KeyboardProfiles.parseId(versionDraft)
                            when {
                                deviceNameDraft.trim().isEmpty() -> deviceError = "设备名称不能为空"
                                vendor == null -> deviceError = "Vendor ID 要是 0..65535，支持 0x 前缀"
                                product == null -> deviceError = "Product ID 要是 0..65535，支持 0x 前缀"
                                version == null -> deviceError = "设备版本要是 0..65535"
                                else -> {
                                    val next = profile.withDevice(
                                        deviceNameDraft, vendor, product, version,
                                    )
                                    state.saveKeyboardProfile(next)
                                    showDevice = false
                                    onProfileChanged()
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    val editing = editIndex
    if (editing != null) {
        WindowDialog(
            show = true,
            title = "第 ${editing + 1} 音",
            summary = "输入一个字符，或特殊键名；改完立即生效。",
            onDismissRequest = { editIndex = null },
        ) {
            Column(Modifier.padding(horizontal = 4.dp)) {
                TextField(
                    value = keyDraft,
                    onValueChange = {
                        keyDraft = it
                        keyError = null
                    },
                    label = "例如 Y / ; / SPACE / F1",
                    useLabelAsPlaceholder = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (keyError != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(keyError!!, fontSize = 11.sp, color = colors.error)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostPill("取消", onClick = { editIndex = null }, modifier = Modifier.weight(1f))
                    PrimaryPill(
                        text = "保存",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val binding = KeyboardProfiles.fromToken(keyDraft)
                            if (binding == null) {
                                keyError = "认不出这个键；只支持单字符或上面列出的特殊键名"
                            } else {
                                val next = state.keyboardProfile.withBinding(editing, binding)
                                state.saveKeyboardProfile(next)
                                editIndex = null
                                onProfileChanged()
                            }
                        },
                    )
                }
            }
        }
    }

    val target = deleteTarget
    if (target != null) {
        WindowDialog(
            show = true,
            title = "删除「${target.name}」？",
            summary = "只会删除这套键盘方案，不会删除乐谱或内置方案。",
            onDismissRequest = { deleteTarget = null },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("取消", onClick = { deleteTarget = null }, modifier = Modifier.weight(1f))
                PrimaryPill(
                    text = "删除",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        state.deleteKeyboardProfile(target)
                        deleteTarget = null
                        onProfileChanged()
                    },
                )
            }
        }
    }
}
