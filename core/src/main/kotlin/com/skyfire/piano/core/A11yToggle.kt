package com.skyfire.piano.core

/**
 * 无障碍服务开关的 shell 命令构造。做成纯函数方便单测；真实执行在
 * [com.skyfire.piano.shizuku.ShellAccess]。
 *
 * `enabled_accessibility_services` 是一个以 `:` 分隔的完整列表，直接覆盖会顺手关掉
 * 输入法辅助、手环同步等其它服务，所以必须「读现状 → 增删自己 → 写回」。
 */
object A11yToggle {

    private const val SEP = ":"

    fun split(raw: String?): List<String> =
        raw.orEmpty().split(SEP).map { it.trim() }.filter { it.isNotEmpty() }

    /** 规范成 `pkg/full.Class`：settings 里既可能是 `pkg/.Svc` 也可能是 `pkg/pkg.Svc`。 */
    fun normalize(entry: String): String {
        val trimmed = entry.trim()
        if (!trimmed.contains('/')) return trimmed
        val pkg = trimmed.substringBefore('/')
        val cls = trimmed.substringAfter('/')
        val full = if (cls.startsWith(".")) pkg + cls else cls
        return "$pkg/$full"
    }

    fun isEnabled(raw: String?, component: String): Boolean {
        val target = normalize(component)
        return split(raw).any { normalize(it) == target }
    }

    fun enabledList(raw: String?, component: String): List<String> {
        val current = split(raw)
        val target = normalize(component)
        return if (current.any { normalize(it) == target }) current else current + component
    }

    fun disabledList(raw: String?, component: String): List<String> {
        val target = normalize(component)
        return split(raw).filterNot { normalize(it) == target }
    }

    /** 打开/关闭要在 shell 里跑的命令；列表被删空时用 `settings delete`。 */
    fun commands(raw: String?, component: String, enable: Boolean): List<String> {
        val next = if (enable) enabledList(raw, component) else disabledList(raw, component)
        val cmds = ArrayList<String>(3)
        cmds += if (next.isEmpty()) {
            "settings delete secure enabled_accessibility_services"
        } else {
            "settings put secure enabled_accessibility_services '${next.joinToString(SEP)}'"
        }
        if (enable) {
            cmds += "settings put secure accessibility_enabled 1"
        } else if (next.isEmpty()) {
            cmds += "settings put secure accessibility_enabled 0"
        }
        return cmds
    }
}
