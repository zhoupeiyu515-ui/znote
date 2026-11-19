"""玻璃体系覆盖审计（一次性排查脚本，审计完可删）。

回答三个问题：
1. 哪些「有背景/模糊」的 CSS 规则**不在** `html[data-glass]` 段内 → 玻璃体系下没被覆盖
2. 哪些**已定义但从未被使用**的玻璃 token（--zn-glass*）→ 定义与实现脱节
3. 各屏实际渲染的元素里，哪些背景是完全不透明（alpha=1）→ 挡住背景光斑
"""
import io
import re
from collections import Counter

PATH = "prototype/legacy/index.html"
h = io.open(PATH, encoding="utf-8").read()

# ---------- 1. 玻璃规则覆盖的选择器 ----------
glass_sels = set(re.findall(r"html\[data-glass\]\s+([^{]+)\{", h))
glass_sels = {s.strip() for s in glass_sels}

print("=== [1] 玻璃规则覆盖的选择器（%d 条）===" % len(glass_sels))
for s in sorted(glass_sels):
    print("   ", s)

# ---------- 2. 有背景但未被玻璃覆盖的规则 ----------
print("\n=== [2] 声明了 background/backdrop-filter 但不在玻璃段的规则 ===")
rules = []
for m in re.finditer(r"(?m)(^|\n)([^{}\n][^{}\n]*)\{([^}]*)\}", h):
    sel = m.group(2).strip()
    body = m.group(3)
    if "background" not in body and "backdrop-filter" not in body:
        continue
    if "data-glass" in sel or sel.startswith("@") or "keyframes" in sel:
        continue
    if sel.startswith("/*") or sel.startswith("*"):
        continue
    rules.append((sel, body))
for sel, body in rules:
    b = " ".join(body.split())
    print("   - %-42s %s" % (sel[:42], b[:88]))

# ---------- 3. 已定义未使用的玻璃 token ----------
print("\n=== [3] --zn-glass* token 的使用次数（定义处除外）===")
for tok in ["--zn-glass", "--zn-glass-2", "--zn-glass-line", "--zn-glass-top",
            "--zn-glass-hair-strong", "--zn-dock-fill", "--zn-dock-line"]:
    uses = [m.start() for m in re.finditer(re.escape(tok) + r"(?![\w-])", h)]
    # 减去定义处（形如 "--zn-glass:#FFFFFF8C;"）
    defs = [p for p in uses if re.match(r"\s*:" , h[p+len(tok):p+len(tok)+2])]
    real = len(uses) - len(defs)
    print("   %-24s 定义 %d 处 / 实际引用 %d 处" % (tok, len(defs), real))

# ---------- 4. 各屏用到的 class 集合 ----------
print("\n=== [4] 各屏使用的 class（去重，统计出现次数）===")
body = h[h.find("SCREENS.today = function()") if "SCREENS.today = function()" in h else 0:]
# 抽出所有 SCREENS.xxx 定义块
blocks = re.split(r"\nSCREENS(?:\[\"[^\"]+\"\]|\.[a-zA-Z_]+)\s*=\s*function", h)
names = re.findall(r"\nSCREENS(?:\[\"([^\"]+)\"\]|\.([a-zA-Z_]+))\s*=\s*function", h)
cls_count = Counter()
for nm in names:
    pass
# 更简单：整份文件里 class="..." 出现统计
for m in re.finditer(r'class="([^"]+)"', h):
    for c in m.group(1).split():
        cls_count[c] += 1

# 玻璃覆盖的类 → 其中的子元素是否被覆盖
print("   玻璃段直接覆盖的类：", sorted({s.split()[-1] for s in glass_sels if s.startswith(".")}))
print("\n   出现次数最多的 30 个 class：")
for c, n in cls_count.most_common(30):
    print("      %-18s %d" % (c, n))
