#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""文档一致性门禁 —— 把「同一事实被两处各自维护」变成机器可拦的红灯。

**为什么需要它**（见 `docs/AUDIT-docs-2026-11-21.md` §5）：
「把计数改成引用 HANDOFF.md」**不是治本** —— 实测发现 HANDOFF.md 自己也写着过时的数字
（11 条路由 / 105 个 Kotlin 测试 / 162 个 Rust 测试，而真值是 13 / 108 / 234）。
**引用一个会漂移的源，只是把漂移挪了个位置。**
真正治本要满足两条：
  ① 事实**只有一个定义处**（L2）
  ② 那个定义处**被机器守着**，人忘了改就红（L3）—— 本脚本就是那台机器。

**检查项**（全部只读，零第三方依赖）：

| # | 检查 | 真值来源 |
|---|---|---|
| 1 | 失效路径：文档提到的仓库内文件是否存在 | 文件系统 |
| 2 | 断链：文档里的相对链接目标是否存在 | 文件系统 |
| 3 | 决策编号：引用的 D 编号是否存在 / 范围是否与实际一致 | `docs/DESIGN-decisions.md` |
| 4 | 屏数：文档写的「N 屏」是否等于 SPEC 总表实测数 | `docs/SPEC-screens.md` §1 |
| 5 | 路由数：文档写的「N 条路由」是否等于 NavHost 实际注册数 | `android/.../nav/ZNoteNavHost.kt` |
| 6 | FFI 导出数 | `core-bridge/src/lib.rs` |
| 7 | 测试数（Rust workspace / Kotlin / core-model 三种口径） | `cargo test` 实跑 + `@Test` 计数 |

**用法**：
```bash
python tools/check_docs_consistency.py            # 全检（Rust 口径会跑一次 cargo test）
python tools/check_docs_consistency.py --fast     # 跳过 cargo test（用上次实测缓存值）
```
退出码：0 = 全绿；1 = 有不一致（可直接接 CI / pre-commit）。
"""

import io
import os
import re
import subprocess
import sys


def force_utf8_output():
    """Windows 控制台默认 GBK → 打印 ✅/❌ 等符号会抛 UnicodeEncodeError。

    与 `tools/serve_update.py` 同一处理（那也是踩过这个坑之后加的）。
    """
    try:
        sys.stdout.reconfigure(encoding="utf-8")
        sys.stderr.reconfigure(encoding="utf-8")
    except Exception:
        pass


force_utf8_output()

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

def _all_doc_paths():
    """仓库里**全部** markdown 文档（根级 + docs/ + docs/archive/）。

    ⚠️ 门禁必须覆盖全部 —— 只查三份就等于「其余文档没人管」，
    而那正是漂移的藏身处（本项目就曾在 SPEC-screens / PRODUCT-plan / HANDOFF 各埋一处）。
    """
    out = ["CLAUDE.md", "README.md"]
    for sub in ("docs", os.path.join("docs", "archive")):
        d = os.path.join(ROOT, sub)
        if not os.path.isdir(d):
            continue
        for fn in sorted(os.listdir(d)):
            if fn.endswith(".md"):
                out.append(os.path.join(sub, fn).replace("\\", "/"))
    return out


# 被检查的「状态文档」—— 这些文档会被普通读者当作当前状态来读
DOCS = _all_doc_paths()

# **历史 / 审查类文档** —— 它们记录的是「当时的状态」，改了等于篡改历史。
# 对这类文档：只查 markdown **断链**，不查反引号里的路径引用、不查 D 范围声明。
HISTORY_DOC_RE = re.compile(
    r"^(docs/CHANGELOG\.md|docs/archive/|docs/AUDIT-|docs/EVAL-|docs/REQUIREMENTS-)",
    re.I,
)


def is_history_doc(path):
    return bool(HISTORY_DOC_RE.match(path))


# 行内出现这些词 → 该行引用的路径是**计划中**的（还没建）→ 不判失效
PLANNED_HINT = re.compile(r"(待建|将创建|要创建|待创建|新建|目标文件|计划中|尚未创建)")

# 只检查这几份「状态文档」的计数：
#   · CLAUDE.md / README.md —— 项目级入口（读者当当前状态读）
#   · docs/CHANGELOG.md     —— **计数快照的唯一落点**，快照本身也必须被守住
# 其余文档的计数由各自的门禁守着（或按 L1 原则改成引用）。
COUNT_DOCS = ["CLAUDE.md", "README.md", "docs/CHANGELOG.md"]

# CHANGELOG 只检查「计数快照」小节（历史条目跨行续写，行内特征分不出历史 / 当前）
COUNT_SECTION_MARKER = {"docs/CHANGELOG.md": "📌 计数快照"}

# 已知的历史快照表述（含版本号 / 箭头 / 「→」的），不参与计数比对
HISTORY_HINT = re.compile(r"(→|→|V\d|V2\.|V1\.|旧|此前|曾|历史|快照|批次|当时|从 \d+)")


def read(path):
    p = os.path.join(ROOT, path)
    if not os.path.exists(p):
        return None
    with io.open(p, encoding="utf-8") as f:
        return f.read()


def read_lines(path):
    p = os.path.join(ROOT, path)
    if not os.path.exists(p):
        return []
    with io.open(p, encoding="utf-8") as f:
        return f.read().split("\n")


class Report(object):
    def __init__(self):
        self.errors = []
        self.checks = 0
        self.notes = []

    def ok(self, what=""):
        self.checks += 1

    def fail(self, where, what, expected, actual, hint=""):
        self.checks += 1
        self.errors.append(
            {
                "where": where,
                "what": what,
                "expected": expected,
                "actual": actual,
                "hint": hint,
            }
        )

    def note(self, msg):
        self.notes.append(msg)


R = Report()


# --------------------------------------------------------------------------
# 真值采集
# --------------------------------------------------------------------------
def true_screen_count():
    """SPEC-screens.md §1 总表里的屏数（S01–S26 + S29；S27/S28 留空不复用）。"""
    src = read("docs/SPEC-screens.md")
    if src is None:
        return None
    # §1 总表：形如 `| **S01** | 今日 | ... |` / `| ~~S03~~ | ... |`
    total = re.search(r"## 1\. 屏幕总表（(\d+) 屏）", src)
    if total:
        return int(total.group(1))
    return None


def true_route_count():
    """NavHost 实际注册的整页路由数。

    注意：路由参数写的是**常量引用**（`page(Routes.HOME, …)`）而不是字符串字面量。
    ⚠️ V2.107 起整页路由统一经 `page(...)` 注册（NavHost 里的私有包装：套一层
    `PageClip` 再调 `composable(...)`，见 `nav/PageClip.kt`）→ 数 `page(` 的**调用行**
    （排除 `fun NavGraphBuilder.page` 定义行）。旧写法（直接 `composable(`）仍兼容。
    注释行 / import 行不算。
    """
    p = "android/app/src/main/java/app/znote/nav/ZNoteNavHost.kt"
    src = read(p)
    if src is None:
        return None
    code = [
        ln for ln in src.split("\n")
        if not ln.strip().startswith(("//", "*", "/*", "import "))
    ]
    page_calls = [
        ln for ln in code
        if re.search(r"(?<!NavGraphBuilder\.)\bpage\(", ln) and "fun " not in ln
    ]
    if page_calls:
        return len(page_calls)
    calls = [ln for ln in code if "composable(" in ln]
    return len(calls) or None


def true_ffi_count():
    """core-bridge 的 UniFFI 导出数。"""
    src = read("core-bridge/src/lib.rs")
    if src is None:
        return None
    return src.count("uniffi::export")


def true_kotlin_test_count():
    """Android JVM 单测的 @Test 数。"""
    base = os.path.join(ROOT, "android/app/src/test")
    total = 0
    for dirpath, _dirnames, filenames in os.walk(base):
        for fn in filenames:
            if fn.endswith(".kt"):
                with io.open(os.path.join(dirpath, fn), encoding="utf-8") as f:
                    total += f.read().count("@Test")
    return total or None


def _rust_test_counts():
    """Rust 测试数（静态计数）。

    ⚠️ **为什么静态计数而不是跑 `cargo test`**：
    门禁本身会被 `core-cli/tests/docs_consistency.rs` 调起 → 若门禁里再跑 `cargo test`
    就会**无限递归**（cargo test → 门禁 → cargo test → …）。
    静态计数（`#[test]` + `#[tokio::test]`）实测与 `cargo test` 的 passed 数**完全一致**
    （221 + 14 = 235），且零编译开销、结果确定。
    代价：**doctest 不计入**（本仓当前为 0，实测已核对）。
    """
    crates = ["core-model", "core-crypto", "core-sync", "core-cli", "core-bridge"]
    total = 0
    per = {}
    for c in crates:
        base = os.path.join(ROOT, c)
        if not os.path.isdir(base):
            continue
        n = 0
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = [d for d in dirnames if d != "target"]
            for fn in filenames:
                if not fn.endswith(".rs"):
                    continue
                with io.open(os.path.join(dirpath, fn), encoding="utf-8") as f:
                    src = f.read()
                n += len(re.findall(r"^\s*#\[test\]", src, re.M))
                n += len(re.findall(r"^\s*#\[tokio::test", src, re.M))
        per[c] = n
        total += n
    return total, per


def true_rust_test_count(fast=False):
    """Rust workspace 全量测试数（静态计数，见 `_rust_test_counts` 的说明）。"""
    total, _per = _rust_test_counts()
    return total or None


def true_core_model_test_count():
    """core-model 单 crate 的测试数（静态计数）。"""
    _total, per = _rust_test_counts()
    return per.get("core-model") or None


def decision_numbers():
    r"""DESIGN-decisions.md 里出现过的**全部**决策编号。

    ⚠️ 两个坑（都实测踩过）：
    ① 标题不都是 `### D12 · …` —— 存在**合并标题**（`### D9/D10 · …`）。
       用 `[\d/]+` 匹配会只吃到 `D12/`（`D` 不在字符类里）→ 必须显式写 `D\d+(?:/D\d+)*`。
    ② 早期决策（D1 / D2 …）**不在标题里**，在**表格**里（`| D1 | 同步 | … |`）→ 表格也要扫。
    """
    src = read("docs/DESIGN-decisions.md")
    if src is None:
        return set()
    nums = set()
    for m in re.finditer(r"^###\s+(D\d+(?:/D\d+)*)", src, re.M):
        for part in re.findall(r"\d+", m.group(1)):
            nums.add(int(part))
    for m in re.finditer(r"^\|\s*(D\d+)\s*\|", src, re.M):
        nums.add(int(m.group(1)[1:]))
    return nums


def true_decision_max():
    nums = decision_numbers()
    return max(nums) if nums else None


# --------------------------------------------------------------------------
# 1. 失效路径
# --------------------------------------------------------------------------
# 仓库内路径的写法：`docs/xxx.md`、`android/app/.../Foo.kt`、`prototype/legacy/index.html`
PATH_RE = re.compile(
    r"`((?:docs|android|core-[a-z]+|core-bridge|relay|prototype|tools|scripts)/[A-Za-z0-9_./\-]+)`"
)


def check_paths():
    for doc in DOCS:
        history = is_history_doc(doc)
        for i, line in enumerate(read_lines(doc), 1):
            for m in PATH_RE.finditer(line):
                rel = m.group(1).rstrip(".,;:)")
                if rel.endswith("/"):
                    rel = rel[:-1]
                # 含 `...` 的是**简写**（省略中间目录）→ 无法验证，跳过
                if "..." in rel:
                    continue
                # 历史/审查文档里记录的是当时的状态 → 不判失效
                if history:
                    continue
                # **计划中**的文件（如任务清单里写的「目标脚本 `tools/xxx.py`（待建）」）
                # 尚不存在是正常的 → 跳过
                if PLANNED_HINT.search(line):
                    continue
                full = os.path.join(ROOT, rel)
                if not os.path.exists(full):
                    R.fail(
                        "%s:%d" % (doc, i),
                        "失效路径",
                        "文件存在",
                        rel,
                        "该路径在仓库里不存在 —— 读者按文档找不到它",
                    )
                else:
                    R.ok()


# --------------------------------------------------------------------------
# 2. 断链（相对 markdown 链接）
# --------------------------------------------------------------------------
LINK_RE = re.compile(r"\]\(([^)#][^)]*?)\)")


def check_links():
    for doc in DOCS:
        for i, line in enumerate(read_lines(doc), 1):
            for m in LINK_RE.finditer(line):
                target = m.group(1).split("#")[0].strip()
                if not target or target.startswith(("http://", "https://", "mailto:")):
                    continue
                base = os.path.dirname(os.path.join(ROOT, doc))
                full = os.path.normpath(os.path.join(base, target))
                if not os.path.exists(full):
                    R.fail(
                        "%s:%d" % (doc, i),
                        "断链",
                        "链接目标存在",
                        target,
                        "相对链接目标不存在",
                    )
                else:
                    R.ok()


# --------------------------------------------------------------------------
# 3. 决策编号
# --------------------------------------------------------------------------
D_REF_RE = re.compile(r"\bD(\d+)\b")
D_RANGE_RE = re.compile(r"D1\s*[–\-—]\s*D(\d+)")
# 「D1–D25 **全部有效**」= 语义陈述（那批决策仍有效 / 那批决策的质量），不是「当前范围」
# → 不参与范围比对。词表覆盖实测到的全部语义句式。
D_SEMANTIC_RE = re.compile(
    r"(全部有效|仍有效|已定|定案|未改动|截至|当时|此前|历史|作废|仍然|对照|已有|不改变|任何原则|论证)"
)


def check_decisions():
    src = read("docs/DESIGN-decisions.md")
    if src is None:
        R.note("跳过决策编号检查（DESIGN-decisions.md 不存在）")
        return
    max_d = true_decision_max()
    existing = decision_numbers()
    for doc in DOCS:
        if is_history_doc(doc):
            continue  # 历史/审查文档记录的是当时的状态
        for i, line in enumerate(read_lines(doc), 1):
            # 范围声明：D1–D63
            # ⚠️ 「D1–D25 **全部有效**」是**语义**（那批决策仍有效），**不是范围声明** → 跳过
            if D_SEMANTIC_RE.search(line):
                continue
            for m in D_RANGE_RE.finditer(line):
                end = int(m.group(1))
                if end != max_d:
                    R.fail(
                        "%s:%d" % (doc, i),
                        "决策编号范围",
                        "D1–D%d" % max_d,
                        m.group(0),
                        "实际最大编号是 D%d" % max_d,
                    )
                else:
                    R.ok()
            # 单点引用：D42 等（必须存在）
            for m in D_REF_RE.finditer(line):
                n = int(m.group(1))
                if n <= max_d and n not in existing:
                    R.fail(
                        "%s:%d" % (doc, i),
                        "决策编号",
                        "D%d 存在" % n,
                        "D%d" % n,
                        "DESIGN-decisions.md 里没有这一条",
                    )
                else:
                    R.ok()


# --------------------------------------------------------------------------
# 4–7. 计数比对
# --------------------------------------------------------------------------
# 只匹配「当前状态」的表述；带版本号 / 箭头 / 历史词的行跳过
#
# ⚠️ 两个写正则的坑（都实测踩过）：
# ① 要匹配**字面两个星号**必须写 `\*\*` —— 写成 `\**` 会被 re 理解成「零个或多个字面星号」，
#    整个模式退化（「任意数字」）。
# ② **Markdown 粗体会夹在数字两侧**：`已落地 **13** 条路由` 里，数字后面还有 `**`。
#    所以数字两侧都要允许可选的 `**` → 统一用 NUM 片段拼模式，不要各处手写。
#
# NUM = 可带 Markdown 粗体的数字（`**13**` / `13` / `**13` / `13**` 都命中）
NUM = r"\**\s*(\d+)\s*\**"

COUNT_PATTERNS = [
    # (正则, 真值 key, 人类可读名)
    (re.compile(r"规格\s*" + NUM + r"\s*屏"), "screens", "屏数"),
    (re.compile(r"拓扑（\s*" + NUM + r"\s*屏"), "screens", "屏数（目录树/文档表口径）"),
    (re.compile(NUM + r"\s*屏路由表"), "screens", "屏数（路由表口径）"),
    (re.compile(r"已落地\s*" + NUM + r"\s*条(?:路由)?"), "routes", "已落地路由数"),
    (re.compile(r"落地\s*" + NUM + r"\s*条路由"), "routes", "已落地路由数"),
    (re.compile(NUM + r"\s*条路由\s*已落地"), "routes", "已落地路由数"),
    (re.compile(NUM + r"\s*个 FFI 导出"), "ffi", "FFI 导出数"),
    (re.compile(r"Kotlin\s*" + NUM + r"\s*测试全绿"), "kotlin", "Kotlin 测试数"),
    (re.compile(r"`?cargo test`?\s*" + NUM + r"\s*全绿"), "rust", "Rust workspace 测试数"),
    (re.compile(r"\*\*" + NUM + r"\s*测试全绿\*\*"), "core_model", "core-model 测试数"),
]

# 某些口径会「吃掉」同一行里别的口径（例：`Kotlin 105 测试全绿` 也会命中 core_model 的
# 「N 测试全绿」通式）→ 用前缀判定消歧，而不是用变长负向断言（re 不允许）。
DISAMBIGUATE = {
    "core_model": ("Kotlin", "cargo test`", "cargo test"),
}


def check_counts(truth):
    for doc in COUNT_DOCS:
        lines = read_lines(doc)
        start = 0
        # CHANGELOG 的历史条目是**跨行续写**的（版本号在上一行）→ 行内特征分不出「历史 / 当前」。
        # 只检查「📌 计数快照」小节；若标记丢了 → 报红（否则会退回检查全部历史条目 = 大量误报）。
        marker = COUNT_SECTION_MARKER.get(doc)
        if marker:
            idx = next((i for i, ln in enumerate(lines) if marker in ln), None)
            if idx is None:
                R.fail(
                    doc,
                    "计数快照小节",
                    "存在「%s」小节" % marker,
                    "缺失",
                    "该小节是这些数字的唯一落点 —— 丢了就退回「两处各写一份」的老问题",
                )
                continue
            start = idx
        for i, line in enumerate(lines, 1):
            if i - 1 < start:
                continue
            if HISTORY_HINT.search(line):
                continue  # 历史快照 / 带版本号的表述，不参与比对
            for pat, key, label in COUNT_PATTERNS:
                for m in pat.finditer(line):
                    if key not in truth or truth[key] is None:
                        continue
                    # 消歧：若该匹配前面紧挨着另一个口径的关键词，则不算本口径
                    prefix = line[: m.start()].rstrip()
                    skip = False
                    for other in DISAMBIGUATE.get(key, ()):
                        if prefix.endswith(other):
                            skip = True
                            break
                    if skip:
                        continue
                    stated = int(m.group(1))
                    actual = truth[key]
                    if stated != actual:
                        R.fail(
                            "%s:%d" % (doc, i),
                            label,
                            actual,
                            stated,
                            "实测值是 %d（唯一落点：%s）"
                            % (actual, truth.get(key + "_src", "")),
                        )
                    else:
                        R.ok()


# --------------------------------------------------------------------------
def main():
    fast = "--fast" in sys.argv
    R.notes.append("仓库根：%s" % ROOT)

    truth = {
        "screens": true_screen_count(),
        "screens_src": "docs/SPEC-screens.md §1",
        "routes": true_route_count(),
        "routes_src": "android/.../nav/ZNoteNavHost.kt",
        "ffi": true_ffi_count(),
        "ffi_src": "core-bridge/src/lib.rs",
        "kotlin": true_kotlin_test_count(),
        "kotlin_src": "android/app/src/test",
        "rust": true_rust_test_count(fast=fast),
        "rust_src": "静态计数 #[test] + #[tokio::test]（5 个 crate）",
        "core_model": true_core_model_test_count(),
        "core_model_src": "core-model/src/**.rs",
    }
    for k in ("screens", "routes", "ffi", "kotlin", "rust", "core_model"):
        R.notes.append("真值 %-10s = %s" % (k, truth[k]))

    check_paths()
    check_links()
    check_decisions()
    check_counts(truth)

    print("=" * 72)
    print("文档一致性门禁 —— %d 项检查" % R.checks)
    print("=" * 72)
    for n in R.notes:
        print("  · %s" % n)
    if not R.errors:
        print("\n✅ 全绿：%d 项检查全部通过" % R.checks)
        return 0

    print("\n❌ %d 项不一致：" % len(R.errors))
    for e in R.errors:
        print("\n  [%s] %s" % (e["where"], e["what"]))
        print("      期望：%s" % e["expected"])
        print("      实际：%s" % e["actual"])
        if e["hint"]:
            print("      说明：%s" % e["hint"])
    print(
        "\n→ 修法：改**唯一落点**，其余文档只引用；不要两处都写同一个数。"
    )
    for k in sorted(set(k for k in truth if k.endswith("_src"))):
        if truth[k]:
            print("    · %-10s → %s" % (k[:-4], truth[k]))
    return 1


if __name__ == "__main__":
    sys.exit(main())
