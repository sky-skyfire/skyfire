# -*- coding: utf-8 -*-
"""扫描 Kotlin 源码里的中文文案，和 assets/i18n/*.json 对账。

用法（在仓库根目录）：
    python tools/i18n_extract.py                 # 对账，列出每种语言缺了哪些 key
    python tools/i18n_extract.py --template out.json
                                                 # 导出空白翻译模板（strings / patterns）
    python tools/i18n_extract.py --check         # 有缺失时 exit 1（可用于 CI）

规则和运行时 I18n.kt 完全一致：
- 静态文案：中文原文就是 key；
- 带变量的文案：`${...}` 换成 `<<1>>`、`<<2>>` …，运行时用非贪婪正则匹配；
- 注释、字符字面量和字符串里的 ${...} 表达式会被正确跳过。
"""
import argparse
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "src", "main", "java")
I18N_DIR = os.path.join(ROOT, "app", "src", "main", "assets", "i18n")
CJK = re.compile(r"[\u4e00-\u9fff]")


def skip_block_comment(s, i):
    depth = 0
    n = len(s)
    while i < n:
        if s.startswith("/*", i):
            depth += 1
            i += 2
        elif s.startswith("*/", i):
            depth -= 1
            i += 2
            if depth == 0:
                return i
        else:
            i += 1
    return i


def skip_char(s, i):
    n = len(s)
    j = i + 1
    while j < n:
        if s[j] == "\\":
            j += 2
            continue
        if s[j] == "'":
            return j + 1
        j += 1
    return j


def skip_string(s, i):
    """i 指向开引号；返回 (结束后下标, 原始内容)。"""
    n = len(s)
    j = i + 1
    buf = []
    while j < n:
        c = s[j]
        if c == "\\":
            buf.append(s[j:j + 2])
            j += 2
            continue
        if c == '"':
            return j + 1, "".join(buf)
        if c == "$" and j + 1 < n and s[j + 1] == "{":
            depth = 1
            k = j + 2
            start = j
            while k < n and depth > 0:
                if s.startswith("//", k):
                    k = s.find("\n", k)
                    if k < 0:
                        k = n
                    continue
                if s.startswith("/*", k):
                    k = skip_block_comment(s, k)
                    continue
                ch = s[k]
                if ch == "\\":
                    k += 2
                    continue
                if ch == '"':
                    k, _ = skip_string(s, k)
                    continue
                if ch == "'":
                    k = skip_char(s, k)
                    continue
                if ch == "{":
                    depth += 1
                elif ch == "}":
                    depth -= 1
                    if depth == 0:
                        k += 1
                        break
                k += 1
            buf.append(s[start:k])
            j = k
            continue
        buf.append(c)
        j += 1
    return j, "".join(buf)


def extract_literals(s):
    out = []
    i, n = 0, len(s)
    while i < n:
        if s.startswith("//", i):
            j = s.find("\n", i)
            i = n if j < 0 else j + 1
            continue
        if s.startswith("/*", i):
            i = skip_block_comment(s, i)
            continue
        if s.startswith('"""', i):
            j = s.find('"""', i + 3)
            if j < 0:
                break
            out.append(s[i + 3:j])
            i = j + 3
            continue
        c = s[i]
        if c == '"':
            end, lit = skip_string(s, i)
            out.append(lit)
            for em in re.finditer(r"\$\{(.*?)\}", lit, re.S):
                out.extend(extract_literals(em.group(1)))
            i = end
            continue
        if c == "'":
            i = skip_char(s, i)
            continue
        i += 1
    return out


def split_template(lit):
    out, exprs = [], []
    i, n = 0, len(lit)
    while i < n:
        ch = lit[i]
        if ch == "\\":
            out.append(lit[i:i + 2])
            i += 2
            continue
        if ch == "$" and i + 1 < n:
            if lit[i + 1] == "{":
                j, depth = i + 2, 1
                while j < n and depth > 0:
                    if lit[j] == "\\":
                        j += 2
                        continue
                    if lit[j] == '"':
                        j, _ = skip_string(lit, j)
                        continue
                    if lit[j] == "{":
                        depth += 1
                    elif lit[j] == "}":
                        depth -= 1
                        if depth == 0:
                            break
                    j += 1
                if depth != 0:
                    return None
                exprs.append(lit[i + 2:j])
                out.append("<<%d>>" % len(exprs))
                i = j + 1
                continue
            if lit[i + 1].isalpha() or lit[i + 1] == "_":
                j = i + 2
                while j < n and (lit[j].isalnum() or lit[j] == "_"):
                    j += 1
                exprs.append(lit[i + 1:j])
                out.append("<<%d>>" % len(exprs))
                i = j
                continue
        out.append(ch)
        i += 1
    return "".join(out), exprs


def unescape_kt(s):
    return (s.replace("\\n", "\n").replace("\\t", "\t").replace('\\"', '"')
             .replace("\\$", "$").replace("\\\\", "\\"))


def scan_source():
    static, templates = set(), {}
    for dp, _, files in os.walk(SRC):
        for name in files:
            if not name.endswith(".kt"):
                continue
            path = os.path.join(dp, name)
            rel = os.path.relpath(path, ROOT).replace("\\", "/")
            text = open(path, encoding="utf-8", errors="ignore").read()
            for lit in extract_literals(text):
                if not CJK.search(lit):
                    continue
                if "$" not in lit:
                    static.add(unescape_kt(lit))
                    continue
                parsed = split_template(lit)
                if parsed is None:
                    continue
                norm, _ = parsed
                if not CJK.search(re.sub(r"<<\d+>>", "", norm)):
                    continue
                templates.setdefault(unescape_kt(norm), set()).add(rel)
    return sorted(static), sorted(templates)


def load_languages():
    out = {}
    if not os.path.isdir(I18N_DIR):
        return out
    for name in sorted(os.listdir(I18N_DIR)):
        if not name.endswith(".json"):
            continue
        path = os.path.join(I18N_DIR, name)
        try:
            data = json.load(open(path, encoding="utf-8"))
        except Exception as e:
            print("!! %s 读取失败: %s" % (name, e))
            continue
        code = (data.get("meta") or {}).get("code") or name[:-5]
        out[code] = (name, data)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--template", metavar="PATH", help="导出空白翻译模板")
    ap.add_argument("--check", action="store_true", help="有缺失时返回非 0")
    args = ap.parse_args()

    static, templates = scan_source()
    langs = load_languages()
    print("源码：%d 条静态文案，%d 条模板" % (len(static), len(templates)))
    print("语言文件：%s" % (", ".join(sorted(langs)) or "（无）"))

    missing_total = 0
    for code, (name, data) in sorted(langs.items()):
        strings = data.get("strings") or {}
        pats = {p.get("zh") for p in (data.get("patterns") or []) if p.get("zh")}
        miss_s = [s for s in static if s not in strings]
        miss_t = [t for t in templates if t not in pats]
        missing_total += len(miss_s) + len(miss_t)
        print("\n[%s] %s" % (code, name))
        print("  静态 %d/%d 已翻译" % (len(static) - len(miss_s), len(static)))
        print("  模板 %d/%d 已翻译" % (len(templates) - len(miss_t), len(templates)))
        for s in miss_s[:20]:
            print("    缺静态: %r" % s[:100])
        for s in miss_t[:20]:
            print("    缺模板: %r" % s[:100])
        if len(miss_s) + len(miss_t) > 40:
            print("    …")

    if args.template:
        tpl = {
            "meta": {"code": "xx", "name": "New language", "nativeName": "New language", "version": 1},
            "strings": {s: "" for s in static},
            "patterns": [{"zh": t, "text": ""} for t in templates],
        }
        os.makedirs(os.path.dirname(os.path.abspath(args.template)), exist_ok=True)
        json.dump(tpl, open(args.template, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
        print("\n模板已写入 %s" % args.template)

    if args.check and missing_total:
        sys.exit(1)


if __name__ == "__main__":
    main()
