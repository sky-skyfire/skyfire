package com.skyfire.piano

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 分层架构约束：依赖只能从上往下走。
 *
 * core     纯 JVM 逻辑，不能 import Android / Compose / 其它工程包
 * platform Android/Compose 胶水（Logx、A11y、ScanProgress、LauncherIcons…）
 * data     曲库、Prefs、云引擎
 * inject / shizuku  注入后端
 * service  演奏服务与音量键守护进程（service.play 为 Android 演奏引擎）
 * ui       界面（ui / ui.* / editor.ui / i18n）
 * 根包     MainActivity / App / ShareImportActivity
 */
class ArchitectureTest {

    private val srcRoot = File("src/main/java")
    private val base = "com.skyfire.piano"

    private fun layerOf(pkg: String): String = when {
        pkg == base -> "root"
        pkg == "$base.core" || pkg.startsWith("$base.core.") -> "core"
        pkg == "$base.editor.core" || pkg.startsWith("$base.editor.core.") -> "core"
        pkg == "$base.platform" || pkg.startsWith("$base.platform.") -> "platform"
        pkg == "$base.editor.audio" || pkg.startsWith("$base.editor.audio.") -> "platform"
        pkg == "$base.data" || pkg.startsWith("$base.data.") -> "data"
        pkg == "$base.inject" || pkg.startsWith("$base.inject.") -> "inject"
        pkg == "$base.shizuku" || pkg.startsWith("$base.shizuku.") -> "shizuku"
        pkg == "$base.service" || (pkg.startsWith("$base.service.") && !pkg.startsWith("$base.service.play.")) -> "service"
        pkg == "$base.service.play" || pkg.startsWith("$base.service.play.") -> "play"
        pkg == "$base.ui" || pkg.startsWith("$base.ui.") ||
            pkg == "$base.editor.ui" || pkg.startsWith("$base.editor.ui.") -> "ui"
        pkg == "$base.i18n" || pkg.startsWith("$base.i18n.") -> "platform"
        else -> "other"
    }

    /** 每个层允许依赖的工程层。 */
    private val allowed = mapOf(
        "core" to setOf("core"),
        "platform" to setOf("core"),
        "data" to setOf("core", "platform"),
        "inject" to setOf("core", "platform"),
        "shizuku" to setOf("core", "platform"),
        "play" to setOf("core", "platform", "data", "shizuku"),
        "service" to setOf("core", "platform", "data", "shizuku", "play", "inject"),
        "ui" to setOf("core", "platform", "data", "shizuku", "play", "inject", "service", "ui"),
        "root" to setOf("core", "platform", "data", "shizuku", "play", "inject", "service", "ui"),
    )

    @Test
    fun `工程包依赖呈单向分层，无环`() {
        val files = srcRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("找不到源码目录 $srcRoot", files.isNotEmpty())
        val violations = ArrayList<String>()
        for (file in files) {
            val text = file.readText()
            val pkg = Regex("^package\\s+(\\S+)", RegexOption.MULTILINE).find(text)?.groupValues?.get(1) ?: continue
            if (!pkg.startsWith(base)) continue
            val from = layerOf(pkg)
            val allowedLayers = allowed[from] ?: error("未定义层的规则：$from ($pkg)")
            for (imp in Regex("^import\\s+($base\\.[\\w.]+)", RegexOption.MULTILINE).findAll(text).map { it.groupValues[1] }) {
                if (imp.startsWith("$base.R")) continue
                val targetPkg = imp.substringBeforeLast('.')
                val to = layerOf(targetPkg)
                if (to == "other" || to == from) continue
                if (to !in allowedLayers) {
                    violations += "${file.relativeTo(srcRoot)}: $from($pkg) -> $to($targetPkg) [$imp]"
                }
            }
        }
        assertTrue(
            "以下 import 违反分层约束：\n" + violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    @Test
    fun `core 层不依赖 Android 或 Compose`() {
        val files = srcRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val bad = ArrayList<String>()
        for (file in files) {
            val text = file.readText()
            val pkg = Regex("^package\\s+(\\S+)", RegexOption.MULTILINE).find(text)?.groupValues?.get(1) ?: continue
            if (layerOf(pkg) != "core") continue
            for (m in Regex("^import\\s+((?:android|androidx|dev\\.rikka|top\\.yukonga|com\\.itos)[\\w.]*)", RegexOption.MULTILINE).findAll(text)) {
                bad += "${file.relativeTo(srcRoot)}: ${m.groupValues[1]}"
            }
        }
        assertTrue("core 不应 import Android/Compose：\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun `ui-kit 模块不回依赖 app`() {
        val kitRoot = File("../ui-kit/src/main/java")
        if (!kitRoot.isDirectory) return
        val allowedPrefixes = listOf(
            "$base.ui.kit", "$base.ui.theme", "$base.ui.liquid", "$base.i18n",
        )
        val bad = ArrayList<String>()
        kitRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            for (m in Regex("^import\\s+($base\\.[\\w.]+)", RegexOption.MULTILINE).findAll(text)) {
                val imp = m.groupValues[1]
                if (allowedPrefixes.none { imp == it || imp.startsWith("$it.") }) {
                    bad += "${file.relativeTo(kitRoot)}: $imp"
                }
            }
        }
        assertTrue("ui-kit 不应依赖 app 的其它层：\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun `app 页面不直接使用 MiuixTheme 取色`() {
        val bad = srcRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("top.yukonga.miuix.kmp.theme.MiuixTheme") }
            .map { it.relativeTo(srcRoot).toString() }
            .toList()
        assertTrue("请改用 ui.theme.SkyColors.current：\n" + bad.joinToString("\n"), bad.isEmpty())
    }
}
