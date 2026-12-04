package com.skyfire.piano.core.keys

import com.skyfire.piano.core.json.MiniJson
import com.skyfire.piano.core.sheet.KeyRows
import java.util.UUID

/**
 * 键盘模式的一条音符键位。
 *
 * 三套编码同时保存：InputManager 用 Android code，uinput 用 Linux code，
 * UHID 用 HID Keyboard/Keypad usage。这样同一个方案可以在三种后端之间切换。
 */
data class KeyboardBinding(
    val label: String,
    val androidCode: Int,
    val linuxCode: Int,
    val hidUsage: Int,
) {
    val assigned: Boolean
        get() = androidCode > 0 && linuxCode > 0 && hidUsage > 0

    companion object {
        val EMPTY = KeyboardBinding("—", 0, 0, 0)
    }
}

/**
 * 一套键盘方案：谱面第 i 个音 → 一个物理键。
 *
 * [keyRows] 决定它能接哪种谱面（14/15/21 键）；[bindings] 必须正好有这么多个。
 * 内置的Sky 15 键方案不可删除，用户可以复制它再改。
 */
data class KeyboardProfile(
    val id: String,
    val name: String,
    val keyRows: KeyRows,
    val bindings: List<KeyboardBinding>,
    val builtin: Boolean = false,
    /** 挂到系统里的输入设备名；同一套映射也可以换一个设备名 */
    val deviceName: String = "Skyfire Keyboard",
    val vendorId: Int = 0x1209,
    val productId: Int = 0x0001,
    val deviceVersion: Int = 1,
    /** >0 时表示自定义键数（1..32）；0 表示沿用 [keyRows] 预设。 */
    val customKeyCount: Int = 0,
    val customCols: Int = 0,
) {
    val keyCount: Int
        get() = customKeyCount.takeIf { it in 1..MAX_CUSTOM_KEYS } ?: keyRows.keyCount
    val cols: Int
        get() = customCols.takeIf { it in 1..MAX_CUSTOM_KEYS } ?: keyRows.cols
    val complete: Boolean
        get() = bindings.size == keyCount && bindings.all { it.assigned }

    companion object {
        const val MAX_CUSTOM_KEYS = 32
    }

    fun binding(index: Int): KeyboardBinding? = bindings.getOrNull(index)

    fun withBinding(index: Int, binding: KeyboardBinding): KeyboardProfile {
        if (index !in bindings.indices) return this
        return copy(bindings = bindings.toMutableList().also { it[index] = binding })
    }

    fun withDevice(
        deviceName: String,
        vendorId: Int,
        productId: Int,
        deviceVersion: Int,
    ): KeyboardProfile = copy(
        deviceName = KeyboardProfiles.normalizeDeviceName(deviceName),
        vendorId = KeyboardProfiles.clampId(vendorId),
        productId = KeyboardProfiles.clampId(productId),
        deviceVersion = KeyboardProfiles.clampId(deviceVersion),
    )
}

/**
 * 键盘方案的建表、字符映射和序列化。
 *
 * 序列化用一行式 JSON（数组里每个键存成 [label, android, linux, hid]），
 * 不走 org.json，JVM 单测也能直接验。
 */
object KeyboardProfiles {

    const val BUILTIN_ID = "builtin-sky-15"

    val builtin: KeyboardProfile = KeyboardProfile(
        id = BUILTIN_ID,
        name = "标准 15 键",
        keyRows = KeyRows.K15,
        bindings = KeyboardMap.keys15.map {
            KeyboardBinding(it.label, it.androidCode, it.linuxCode, it.hidUsage)
        },
        builtin = true,
        deviceName = "Skyfire Keyboard",
    )

    /** 内置方案永远排第一，用户方案按保存顺序。 */
    fun withBuiltin(user: List<KeyboardProfile>): List<KeyboardProfile> =
        listOf(builtin) + user.filter { it.id != BUILTIN_ID }

    fun find(profiles: List<KeyboardProfile>, id: String?): KeyboardProfile =
        profiles.firstOrNull { it.id == id } ?: builtin

    fun newBlank(name: String, rows: KeyRows): KeyboardProfile {
        val base = builtin.bindings
        val bindings = List(rows.keyCount) { i ->
            if (rows == KeyRows.K15) base[i] else if (i < base.size) base[i] else KeyboardBinding.EMPTY
        }
        return KeyboardProfile(
            id = "kb-" + UUID.randomUUID().toString().take(8),
            name = name.ifBlank { "自定义 ${rows.keyCount} 键" },
            keyRows = rows,
            bindings = bindings,
        )
    }

    /**
     * 自定义 1..32 键方案。前 15 个音沿用内置 YUIOP 排布，超出的先留空，
     * 用户在「按键映射」里逐个补。cols 只用于行列式谱面（`2Key4`）的换算。
     */
    fun newCustom(name: String, keyCount: Int, cols: Int): KeyboardProfile {
        val n = keyCount.coerceIn(1, KeyboardProfile.MAX_CUSTOM_KEYS)
        val c = cols.coerceIn(1, KeyboardProfile.MAX_CUSTOM_KEYS)
        val base = builtin.bindings
        val bindings = List(n) { i -> base.getOrNull(i) ?: KeyboardBinding.EMPTY }
        val preset = when (n) {
            14 -> KeyRows.K14
            21 -> KeyRows.K21
            else -> KeyRows.K15
        }
        return KeyboardProfile(
            id = "kb-" + UUID.randomUUID().toString().take(8),
            name = name.ifBlank { "自定义 $n 键" },
            keyRows = preset,
            bindings = bindings,
            customKeyCount = n,
            customCols = c,
        )
    }

    fun duplicate(profile: KeyboardProfile, name: String? = null): KeyboardProfile =
        profile.copy(
            id = "kb-" + UUID.randomUUID().toString().take(8),
            name = name ?: (profile.name + " 副本"),
            builtin = false,
        )

    fun fitBindings(profile: KeyboardProfile, rows: KeyRows): KeyboardProfile {
        if (profile.keyRows == rows) return profile
        val old = profile.bindings
        val bindings = List(rows.keyCount) { i ->
            old.getOrNull(i) ?: if (i < builtin.bindings.size) builtin.bindings[i] else KeyboardBinding.EMPTY
        }
        return profile.copy(keyRows = rows, bindings = bindings)
    }

    // ---------------- 挂载设备信息 ----------------

    const val MAX_DEVICE_NAME = 48

    fun normalizeDeviceName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(MAX_DEVICE_NAME)
            .ifBlank { "Skyfire Keyboard" }

    fun clampId(value: Int): Int = value.coerceIn(0, 0xFFFF)

    /** 支持 `4660` / `0x1234`；返回 null 表示格式或范围不对。 */
    fun parseId(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val v = if (s.startsWith("0x", ignoreCase = true)) {
            s.substring(2).toIntOrNull(16)
        } else {
            s.toIntOrNull()
        }
        return v?.takeIf { it in 0..0xFFFF }
    }

    fun formatId(value: Int): String = "0x%04X".format(clampId(value))

    // ---------------- 字符 / 特殊键 → 三套编码 ----------------

    private val letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    /** Linux 字母键码不是字母顺序（Q 在 16，A 在 30），单独建表 */
    private val letterLinux = intArrayOf(
        30, 48, 46, 32, 18, 33, 34, 35, 23, 36, 37, 38, 50,
        49, 24, 25, 16, 19, 31, 20, 22, 47, 17, 45, 21, 44,
    )
    private val digits = "1234567890"
    private val punct = mapOf(
        '-' to Triple(69, 12, 0x2D),
        '=' to Triple(70, 13, 0x2E),
        '[' to Triple(71, 26, 0x2F),
        ']' to Triple(72, 27, 0x30),
        '\\' to Triple(73, 43, 0x31),
        ';' to Triple(74, 39, 0x33),
        '\'' to Triple(75, 40, 0x34),
        '/' to Triple(76, 53, 0x38),
        ',' to Triple(55, 51, 0x36),
        '.' to Triple(56, 52, 0x37),
        '`' to Triple(68, 41, 0x35),
    )

    /** 支持单字符，以及 UI 里可以直接输入的特殊键名。 */
    fun fromToken(raw: String): KeyboardBinding? {
        if (raw == " ") return specialKeys["SPACE"]
        val token = raw.trim()
        if (token.isEmpty()) return null
        val special = specialKeys[token.uppercase()]
        if (special != null) return special
        if (token.length != 1) return null
        return fromChar(token[0])
    }

    fun fromChar(c: Char): KeyboardBinding? {
        val upper = c.uppercaseChar()
        val ai = letters.indexOf(upper)
        if (ai >= 0) {
            return KeyboardBinding(
                label = upper.toString(),
                androidCode = 29 + ai,
                linuxCode = letterLinux[ai],
                hidUsage = 0x04 + ai,
            )
        }
        val di = digits.indexOf(c)
        if (di >= 0) {
            // 数字 1..9 连续，0 排在最后
            val n = c.digitToInt()
            return KeyboardBinding(
                label = c.toString(),
                androidCode = if (n == 0) 7 else 7 + n,
                linuxCode = if (n == 0) 11 else 1 + n,
                hidUsage = if (n == 0) 0x27 else 0x1D + n,
            )
        }
        val p = punct[c] ?: return null
        return KeyboardBinding(c.toString(), p.first, p.second, p.third)
    }

    private val specialKeys: Map<String, KeyboardBinding> = buildMap {
        fun put(label: String, android: Int, linux: Int, hid: Int) {
            put(label, KeyboardBinding(label, android, linux, hid))
        }
        put("SPACE", 62, 57, 0x2C)
        put("ENTER", 66, 28, 0x28)
        put("TAB", 61, 15, 0x2B)
        put("ESC", 111, 1, 0x29)
        put("ESCAPE", 111, 1, 0x29)
        put("BACKSPACE", 67, 14, 0x2A)
        put("LEFT", 21, 105, 0x50)
        put("RIGHT", 22, 106, 0x4F)
        put("UP", 19, 103, 0x52)
        put("DOWN", 20, 108, 0x51)
        val fAndroid = intArrayOf(131, 132, 133, 134, 135, 136, 137, 138, 139, 140, 141, 142)
        val fLinux = intArrayOf(59, 60, 61, 62, 63, 64, 65, 66, 67, 68, 87, 88)
        for (i in 1..12) put("F$i", fAndroid[i - 1], fLinux[i - 1], 0x3A + i - 1)
    }

    // ---------------- 序列化 ----------------

    fun encode(profiles: List<KeyboardProfile>): String = buildString {
        append("{\"profiles\":[")
        profiles.filter { !it.builtin }.forEachIndexed { pi, p ->
            if (pi > 0) append(',')
            append('{')
            append("\"id\":\"").append(esc(p.id)).append("\",")
            append("\"name\":\"").append(esc(p.name)).append("\",")
            append("\"rows\":\"").append(p.keyRows.name).append("\",")
            append("\"device\":\"").append(esc(normalizeDeviceName(p.deviceName))).append("\",")
            append("\"vendor\":").append(clampId(p.vendorId)).append(',')
            append("\"product\":").append(clampId(p.productId)).append(',')
            append("\"devver\":").append(clampId(p.deviceVersion)).append(',')
            append("\"count\":").append(p.customKeyCount.coerceIn(0, KeyboardProfile.MAX_CUSTOM_KEYS)).append(',')
            append("\"cols\":").append(p.customCols.coerceIn(0, KeyboardProfile.MAX_CUSTOM_KEYS)).append(',')
            append("\"keys\":[")
            p.bindings.forEachIndexed { i, b ->
                if (i > 0) append(',')
                append("[\"").append(esc(b.label)).append("\",")
                append(b.androidCode).append(',').append(b.linuxCode).append(',').append(b.hidUsage).append(']')
            }
            append("]}")
        }
        append("]}")
    }

    fun decode(text: String): List<KeyboardProfile> {
        if (text.isBlank()) return emptyList()
        return runCatching {
            val root = MiniJson.parseObject(text)
            val arr = root["profiles"] as? List<*> ?: return emptyList()
            arr.mapNotNull { raw ->
                val m = raw as? Map<*, *> ?: return@mapNotNull null
                val id = (m["id"] as? String)?.trim().orEmpty()
                val name = (m["name"] as? String)?.trim().orEmpty()
                val rows = KeyRows.byName(m["rows"] as? String) ?: return@mapNotNull null
                if (id.isBlank() || id == BUILTIN_ID) return@mapNotNull null
                val keyArr = m["keys"] as? List<*> ?: return@mapNotNull null
                val customCount = ((m["count"] as? Number)?.toInt() ?: 0)
                    .coerceIn(0, KeyboardProfile.MAX_CUSTOM_KEYS)
                val customCols = ((m["cols"] as? Number)?.toInt() ?: 0)
                    .coerceIn(0, KeyboardProfile.MAX_CUSTOM_KEYS)
                val total = customCount.takeIf { it in 1..KeyboardProfile.MAX_CUSTOM_KEYS }
                    ?: rows.keyCount
                val bindings = keyArr.mapNotNull { k ->
                    val a = k as? List<*> ?: return@mapNotNull null
                    if (a.size < 4) return@mapNotNull null
                    val label = (a[0] as? String).orEmpty()
                    val android = (a[1] as? Number)?.toInt() ?: 0
                    val linux = (a[2] as? Number)?.toInt() ?: 0
                    val hid = (a[3] as? Number)?.toInt() ?: 0
                    KeyboardBinding(label, android, linux, hid)
                }.toMutableList()
                while (bindings.size < total) bindings.add(KeyboardBinding.EMPTY)
                KeyboardProfile(
                    id = id,
                    name = name.ifBlank { "未命名方案" },
                    keyRows = rows,
                    bindings = bindings.take(total),
                    deviceName = normalizeDeviceName((m["device"] as? String).orEmpty()),
                    vendorId = clampId((m["vendor"] as? Number)?.toInt() ?: 0x1209),
                    productId = clampId((m["product"] as? Number)?.toInt() ?: 0x0001),
                    deviceVersion = clampId((m["devver"] as? Number)?.toInt() ?: 1),
                    customKeyCount = customCount,
                    customCols = customCols,
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun esc(s: String): String = buildString(s.length + 4) {
        for (c in s) when (c) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(c)
        }
    }
}
