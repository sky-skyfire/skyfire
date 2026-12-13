package com.skyfire.piano.i18n

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.util.Locale

/**
 * 运行期文案翻译 + 语言文件管理。
 *
 * 界面文案从一开始就写在 Kotlin 里。这里用 gettext 的思路：**中文原文就是 key**，
 * 每种语言一个 JSON 文件（`assets/i18n/<code>.json`），放进去就能被自动发现，
 * 设置页的语言列表不需要改代码。
 *
 * 文件格式：
 * ```
 * {
 *   "meta": { "code": "en", "name": "English", "nativeName": "English" },
 *   "strings": { "设置": "Settings" },
 *   "patterns": [ { "zh": "共 <<1>> 首", "text": "Total <<1>> sheets" } ]
 * }
 * ```
 * 带 `<<n>>` 的是变量模板：运行时用非贪婪正则匹配中文原文，再按译文模板拼回去。
 * 以 ` · ` / `（` 开头的模板按片段处理，可以替换长句里拼进去的那一小段。
 *
 * 中文（source）不用字典；没有对应 key 的文案原样返回。
 * 新增语言：复制 `en.json` 成 `xx.json`，改 `meta` 和译文，重启即可在设置里看到。
 */
@SuppressLint("StaticFieldLeak") // 只存 applicationContext，不会泄漏 Activity
object I18n {

    data class LangInfo(val code: String, val name: String, val nativeName: String)

    private class Rule(
        val re: Regex,
        val parts: List<Any>, // String = 原样输出；Int = 捕获组序号
        val anchor: String?,
        val anchored: Boolean,
        val priority: Int,
    )

    private class LangData(
        val exact: Map<String, String>,
        val prefixes: Map<Char, List<Pair<String, String>>>,
        val rulesByFirst: Map<Char, List<Rule>>,
        val fragmentRules: List<Rule>,
        val staticFragments: List<Pair<String, String>>,
        val tailFragments: List<Pair<String, String>>,
    )

    /** 内置的源语言。其它语言由 assets/i18n/ 自动发现。 */
    private val source = LangInfo("zh", "简体中文", "简体中文")

    /** 设置页显示的语言列表；第一项永远是源语言。 */
    val languages = mutableListOf(source)

    /** 用户在设置里选的值：auto 或某个语言 code。 */
    var setting by mutableStateOf("auto")
        private set

    /** 当前真正生效的语言 code。 */
    var current by mutableStateOf("zh")
        private set

    val isEnglish: Boolean get() = current == "en"

    private val data = HashMap<String, LangData>()
    private var loaded = false
    private var discovered = false
    private var appCtx: Context? = null

    fun init(ctx: Context, settingId: String) {
        appCtx = ctx.applicationContext
        if (!discovered) {
            discovered = true
            discoverLanguages(ctx.applicationContext)
        }
        setting = settingId
        val resolved = resolve(settingId)
        // 中文是源语言，不需要解析 en.json；只有真的切到非中文才加载字典。
        if (resolved != "zh") ensureLoaded(ctx.applicationContext)
        current = resolved
    }

    /** 切换语言；传入 "auto" 时跟随系统，找不到对应语言就退回中文。 */
    fun setLang(code: String) {
        setting = code
        val resolved = resolve(code)
        if (resolved != "zh") appCtx?.let { ensureLoaded(it) }
        current = resolved
    }

    private fun resolve(code: String): String {
        if (code != "auto") {
            return if (code == "zh" || languages.any { it.code == code }) code else "zh"
        }
        val sys = Locale.getDefault().language.lowercase()
        return when {
            sys.startsWith("zh") -> "zh"
            languages.any { it.code == sys } -> sys
            languages.any { it.code == sys.substringBefore('-') } -> sys.substringBefore('-')
            languages.any { it.code == "en" } -> "en"
            else -> "zh"
        }
    }

    /** 界面文案翻译；源语言、用户数据、未收录的句子都原样返回。 */
    fun tr(text: String): String {
        // 语言名用母语显示：切到英文后「简体中文」仍是「简体中文」，不翻成 Simplified Chinese
        if (languages.any { it.nativeName == text }) return text
        if (current == "zh") return text
        appCtx?.let { ensureLoaded(it) } ?: return text
        return translate(text, 0)
    }

    private fun translate(text: String, depth: Int): String {
        if (current == "zh" || text.isEmpty() || depth > 4) return text
        val lang = data[current] ?: return text
        lang.exact[text]?.let { return it }
        if (!containsCjk(text)) return text
        // 先整句模板，再片段模板，最后才按「 · 」逐段查。
        // 顺序不能反：逐段翻译会先把「键」翻掉，整句模板就永远匹配不上了。
        findRule(lang, text)?.let { rule ->
            val m = rule.re.matchEntire(text) ?: return@let
            val out = build(rule, m.groupValues, depth + 1)
            return if (out == text) text else translate(out, depth + 1)
        }
        findFragment(lang, text, depth)?.let { out ->
            return if (out == text) text else translate(out, depth + 1)
        }
        // 源码里为了排版把长句拆成多个字面量，编译期会拼成一整句：
        // 前面那段是完整文案时先翻掉，剩下的递归处理。
        for ((zh, tr) in lang.prefixes[text[0]].orEmpty()) {
            if (text.length > zh.length && text.startsWith(zh)) {
                val rest = text.substring(zh.length)
                // 中文用「，；」收尾，译成英文后要和后面的半句留一个空格
                val glue = if (tr.isNotEmpty() && tr.last() in ",;:.!?" && rest.firstOrNull()?.isWhitespace() == false) " " else ""
                return translate(tr + glue + rest, depth + 1)
            }
        }
        if (text.contains(" · ")) {
            var changed = false
            val mapped = text.split(" · ").map { seg ->
                lang.exact[seg]?.also { changed = true } ?: seg
            }
            if (changed) return translate(mapped.joinToString(" · "), depth + 1)
        }
        for ((zh, tr) in lang.staticFragments) {
            if (text.contains(zh)) return translate(text.replaceFirst(zh, tr), depth + 1)
        }
        // 拼在句尾的固定词（「键位未标定」「无障碍」…）
        for ((zh, tr) in lang.tailFragments) {
            if (text.length > zh.length && text.endsWith(zh)) {
                return text.dropLast(zh.length) + tr
            }
        }
        return text
    }

    private fun build(rule: Rule, groups: List<String>, depth: Int): String {
        val sb = StringBuilder(groups.sumOf { it.length } + 16)
        for (part in rule.parts) {
            if (part is Int) {
                // 变量本身也可能是中文（后端名、库说明、状态词），递归翻一遍
                sb.append(translate(groups.getOrElse(part) { "" }, depth + 1))
            } else {
                sb.append(part as String)
            }
        }
        return sb.toString()
    }

    private fun findRule(lang: LangData, text: String): Rule? {
        val bucket = lang.rulesByFirst[text[0]].orEmpty()
        for (r in bucket) {
            if (r.anchor != null && !text.contains(r.anchor)) continue
            if (r.re.matches(text)) return r
        }
        val star = lang.rulesByFirst['*'].orEmpty()
        for (r in star) {
            if (r.anchor != null && !text.contains(r.anchor)) continue
            if (r.re.matches(text)) return r
        }
        return null
    }

    /** 以「 · 」「（」开头的模板是拼在别的句子后面的片段，用 find 替换那一段。 */
    private fun findFragment(lang: LangData, text: String, depth: Int): String? {
        for (r in lang.fragmentRules) {
            if (r.anchor != null && !text.contains(r.anchor)) continue
            val m = r.re.find(text) ?: continue
            val inner = build(r, m.groupValues, depth + 1)
            return text.substring(0, m.range.first) + inner + text.substring(m.range.last + 1)
        }
        return null
    }

    /** 只读文件名，先让设置页能看到语言选项；不解析 142KB 的 strings。 */
    private fun discoverLanguages(ctx: Context) {
        val files = ctx.assets.list("i18n").orEmpty()
            .filter { it.endsWith(".json", ignoreCase = true) }
            .sorted()
        for (file in files) {
            val code = file.substringBeforeLast('.').lowercase()
            if (code == "zh" || languages.any { it.code == code }) continue
            val display = when (code) {
                "en" -> "English"
                else -> code.uppercase()
            }
            languages.add(LangInfo(code, display, display))
        }
    }

    /** 第一次真的需要非中文翻译时才解析 assets/i18n 下的 json。 */
    private fun ensureLoaded(ctx: Context) {
        if (loaded) return
        loaded = true
        runCatching { loadAll(ctx.applicationContext) }
    }

    private fun loadAll(ctx: Context) {
        val files = ctx.assets.list("i18n").orEmpty()
            .filter { it.endsWith(".json", ignoreCase = true) }
            .sorted()
        for (file in files) {
            val raw = ctx.assets.open("i18n/$file").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(raw)
            val meta = root.optJSONObject("meta")
            val code = meta?.optString("code").orEmpty()
                .ifBlank { file.substringBeforeLast('.') }
                .lowercase()
            if (code == "zh") continue
            val name = meta?.optString("name").orEmpty().ifBlank { code }
            val nativeName = meta?.optString("nativeName").orEmpty().ifBlank { name }
            val lang = parse(root)
            data[code] = lang
            val info = LangInfo(code, name, nativeName)
            val existing = languages.indexOfFirst { it.code == code }
            if (existing >= 0) languages[existing] = info else languages.add(info)
        }
        languages.sortWith(compareBy({ if (it.code == source.code) 0 else 1 }, { it.code }))
    }

    private fun parse(root: JSONObject): LangData {
        val exact = HashMap<String, String>(2048)
        val prefixes = HashMap<Char, MutableList<Pair<String, String>>>()
        val staticFragments = ArrayList<Pair<String, String>>()
        val tailFragments = ArrayList<Pair<String, String>>()
        root.optJSONObject("strings")?.let { strings ->
            val it = strings.keys()
            while (it.hasNext()) {
                val k = it.next()
                val v = strings.getString(k)
                exact[k] = v
                if (k.length >= 4 && k.count { it.code in 0x4E00..0x9FFF } >= 3) {
                    prefixes.getOrPut(k[0]) { ArrayList() }.add(k to v)
                }
                if (k.length >= 4 && isFragmentLead(k[0])) staticFragments.add(k to v)
                if (k.length >= 3 && !isFragmentLead(k[0]) && k.all { c -> !c.isLetter() || c.code in 0x4E00..0x9FFF }) {
                    tailFragments.add(k to v)
                }
            }
        }
        for (list in prefixes.values) list.sortByDescending { it.first.length }
        staticFragments.sortByDescending { it.first.length }
        tailFragments.sortByDescending { it.first.length }

        val rulesByFirst = HashMap<Char, MutableList<Rule>>()
        val fragmentRules = ArrayList<Rule>()
        root.optJSONArray("patterns")?.let { patterns ->
            for (i in 0 until patterns.length()) {
                val obj = patterns.getJSONObject(i)
                val zh = obj.getString("zh")
                val tr = obj.optString("text").ifBlank { obj.optString("en") }
                if (tr.isBlank()) continue
                compile(zh, tr)?.let { rule ->
                    if (!rule.anchored) {
                        fragmentRules.add(rule)
                    } else {
                        val first = zh.firstOrNull() ?: return@let
                        val bucket = if (first == '<') '*' else first
                        rulesByFirst.getOrPut(bucket) { ArrayList() }.add(rule)
                    }
                }
            }
        }
        for (list in rulesByFirst.values) {
            list.sortByDescending { it.priority }
        }
        fragmentRules.sortByDescending { it.priority }
        return LangData(exact, prefixes, rulesByFirst, fragmentRules, staticFragments, tailFragments)
    }

    private fun isFragmentEnd(s: String): Boolean =
        s.endsWith(" · ") || s.endsWith(" ·") || s.endsWith("·")

    private fun isFragmentLead(c: Char): Boolean =
        c == ' ' || c == '·' || c == '（' || c == '(' || c == '，' || c == ',' ||
            c == '：' || c == ':' || c == '。' || c == '、' || c == '；' || c == ';' ||
            c == '！' || c == '!' || c == '？' || c == '?'

    /**
     * `共 <<1>> 首` → `^共 (.+?) 首$`，输出分段表。
     * 模板里只有一个汉字、又没有任何分隔的规则不要（`<<1>>键` 会把歌名「黑键」翻掉）。
     */
    private fun compile(zh: String, tr: String): Rule? {
        val anchored = zh.isNotEmpty() && !isFragmentLead(zh[0]) && !isFragmentEnd(zh)
        val regex = StringBuilder(if (anchored) "^" else "")
        val markerGroup = HashMap<Int, Int>()
        val chunks = ArrayList<String>()
        var staticChars = 0
        var groups = 0
        var i = 0
        while (i < zh.length) {
            if (zh.startsWith("<<", i)) {
                val end = zh.indexOf(">>", i + 2)
                val n = if (end > 0) zh.substring(i + 2, end).toIntOrNull() else null
                if (n != null) {
                    groups++
                    markerGroup[n] = groups
                    regex.append("(.+?)")
                    i = end + 2
                    continue
                }
            }
            val start = i
            if (i == start && i < zh.length) i++
            while (i < zh.length && !zh.startsWith("<<", i)) i++
            val chunk = zh.substring(start, i)
            staticChars += chunk.length
            if (chunk.isNotEmpty()) {
                regex.append(Regex.escape(chunk))
                chunks.add(chunk)
            }
        }
        if (staticChars < 2 || groups == 0) return null
        if (anchored) regex.append('$')

        val outParts = ArrayList<Any>()
        var j = 0
        while (j < tr.length) {
            if (tr.startsWith("<<", j)) {
                val end = tr.indexOf(">>", j + 2)
                val n = if (end > 0) tr.substring(j + 2, end).toIntOrNull() else null
                if (n != null && markerGroup.containsKey(n)) {
                    outParts.add(markerGroup.getValue(n))
                    j = end + 2
                    continue
                }
            }
            val start = j
            j++
            while (j < tr.length && !tr.startsWith("<<", j)) j++
            outParts.add(tr.substring(start, j))
        }
        val anchor = chunks.maxByOrNull { it.length }?.takeIf { it.length >= 2 }
        return runCatching {
            Rule(Regex(regex.toString(), RegexOption.DOT_MATCHES_ALL), outParts, anchor, anchored, zh.length)
        }.getOrNull()
    }

    private fun containsCjk(s: String): Boolean {
        for (c in s) {
            if (c.code in 0x4E00..0x9FFF) return true
        }
        return false
    }
}
