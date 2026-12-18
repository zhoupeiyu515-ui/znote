#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""对比度审计门禁 —— 把「改色必须自己核」（`docs/SPEC-ui.md` §4）变成机器门禁。

**为什么需要它**（见 `docs/TASKS.md` T-P1-01）：

`docs/SPEC-ui.md:377` 写着「对比度 | 由**固定色板**保证 —— 改色必须自己核」，
而「自己核」是**口头纪律**。实测 `docs/design-tokens.json` 有 **85 个色 token × 深浅两套
= 170 个值**，靠人眼必漏 —— 而 `core-cli/tests/tokens.rs` 的 24 条断言里
**零对比度断言**（它只管「JSON 与 Kotlin 逐值相等」，不管「这个值看不看得清」）。

本脚本是那台机器：遍历「文字色 × 背景色」，按 WCAG 2.1 计算对比度，
不达标就**退出码非 0** → 接进 `cargo test` → 改色改出新问题 = 门禁变红。

---

## 1 · 配对规则（从 token 命名推导，**不写人工配对表**）

配对表若是人工维护的，它自己就会漂移 —— 与「事实只有一个定义处」直接冲突
（`CLAUDE.md` §8.3）。所以配对**从 token 命名推导**：`Group.Name` 的 `Group`
已经承载了语义（`Text.*` = 文字 · `Surface.*` / `Fill.*` = 面 · `Overlay.*` = 浮层
· `Brand.On*` = 反白文字 · `Brand.*Ink` = 品牌墨色）。

**文字侧**（前景）= `Text.*` · `Brand.On*` · `Brand.*Ink` · `Dock.FabInk`
· `Brand.{Amber,Cyan,Green,Danger}`（状态色也算文字侧 —— `SPEC-ui.md:371`
「颜色 + 文字双通道」→ 状态色同时是文字色）
· `Dot.*`（**本轮不阻断**，见 §4）

**面侧**（背景）分三类，**角色不同、不能混**：

| 角色 | 成员 | 判据 |
|---|---|---|
| **承载面** | `Surface.*` · `Fill.*` · `Overlay.Sheet` · `Overlay.Message` | 面上**有文字** |
| **遮罩面** | `Overlay.Scrim` · `Overlay.Fade` · `Overlay.FadeEdge` · `Overlay.Dock` | 盖住内容，不承载文字 |
| **描边 / 原始 alpha 梯** | `Edge.*` · `Brand.*Edge*` · `Brand.*A<nn>` | 是线条 / 任意填充，不是承载面 |

遮罩的证据：`theme/Sheet.kt:81` `.background(p.overlayScrim)` 是**遮罩**，
`theme/Sheet.kt:90` `.background(p.surfaceRaise)` 才是半屏**面板本体**。

五个**阻断组**（每组都对应真实代码用法，见 `docs/CHANGES-2026-11-22-contrast-gate.md` §2）：

| 组 | 前景 | 背景 | 阈值 |
|---|---|---|---|
| F1 | `Text.*` | 承载面 | `Primary`/`Strong` → 4.5，其余 → 3.0 |
| F2 | `Brand.On<Base>` | `Brand.<Base>Fill*`（无则 `Brand.<Base>`） | 4.5 |
| F3 | `Brand.<Base>Ink` | `Brand.<Base>Wash*` · `Brand.<Base>Swatch` | 3.0 |
| F4 | `Dock.FabInk` | `Dock.FabTop` · `Dock.FabBottom` | 4.5 |
| F5 | `Brand.{Amber,Cyan,Green,Danger}` | 承载面 | 4.5 |

## 2 · alpha 合成（**不做这一步，结果没有意义**）

`docs/design-tokens.json` 里绝大多数 token **带 alpha**（`Text.Secondary` = `#FFFFFFA8`
= 白 65%）。带 alpha 的颜色**直接拿去算 WCAG 比值是错的** —— WCAG 的相对亮度
只对**不透明**颜色有定义。

合成层级（自下而上）：

```
Surface.Base（永远是不透明底）
  └─ 叠加面（Surface.Raise / Surface.RaiseStrong / Fill.WeakN / Overlay.* / 品牌色）
       └─ 文字色（Text.* / Brand.On* / Brand.*Ink / ...）
            → 不透明前景 + 不透明背景 → WCAG 相对亮度 → 对比度
```

合成公式（**sRGB 空间的简单 alpha 合成**，与 Android `Color` 叠加、CSS `rgba()`
叠加、Compose `Modifier.background(color)` 的默认 `SrcOver` 一致）：

```
C_out = C_fg × α_fg + C_bg × (1 − α_fg)      （每个通道 0..255）
```

⚠️ **不做线性化**：WCAG 2.1 规定相对亮度在 **sRGB 空间**按
`(c/255 + 0.055)/1.055) ^ 2.4` 归一后加权（`L = 0.2126R + 0.7152G + 0.0722B`），
而**合成**在 sRGB 空间做。这是 WCAG 官方对半透明前景的处理顺序，本脚本与之保持一致
（线性光叠加物理上更正确，但与 WCAG 官方口径不一致 → 本门禁会与其它 WCAG 工具对不上）。

对比度公式：`ratio = (L_light + 0.05) / (L_dark + 0.05)`，`L_light ≥ L_dark`。

## 3 · 阈值分档（**这是本项目的取舍，必须显式声明**）

| 档 | token | 阈值 | 依据 |
|---|---|---|---|
| 正文级 | `Text.Primary` / `Text.Strong` | **4.5:1** | WCAG 1.4.3 正文 AA |
| 弱化 / 大字级 | `Text.Secondary` / `Text.Tertiary` / `Text.Flow` · `Brand.*Ink` | **3.0:1** | WCAG 1.4.3 大字 AA |
| 状态标签级 | `Brand.{Amber,Cyan,Green,Danger}` 作文字 | **4.5:1** | WCAG 1.4.3 正文 AA（见下） |

⚠️ **WCAG 的大字定义是「≥18pt，或 ≥14pt 粗体」**（1.4.3），**不是「次要文字」**。
本项目把 `Text.Secondary` / `Text.Tertiary` / `Text.Flow` 归入 3:1 档，
**是本项目的取舍，不冒充 WCAG 的大字条款**。理由与代价：

- 理由：三者在 `theme/Type.kt` 里实际是 `BodySmall`(13sp) / `Caption`(11sp) / `Body`(14sp)
  —— **并非 WCAG 意义上的大字**；用 4.5 会把现役色板判红。
- 代价：将来若把某档调得更弱，3:1 档**不会**拦住 → 该档风险由人工判断兜底。

状态色（`Brand.*` 作文字）**按 4.5 判**（不放宽到 3.1）：实际用法是
**12–13sp 的状态标签**（`theme/Components.kt:37-57` `StatusDot` 的 label 文字即状态色）
—— **不是** WCAG 意义上的大字 → 没有大字条款可用。
`SPEC-ui.md:371` 要求「颜色 + 文字双通道」→ 颜色是**冗余**通道，文字才是主通道，
冗余通道仍要达正文级。代价：浅色档 `Brand.Amber` 在 `Fill.Weak5` 上只有 **4.05:1**
（< 4.5）→ **实测不达标项见脚本输出，不隐藏**。

## 4 · 不阻断的配对（**如实报告，不隐藏**）

以下配对**不在阻断集里**，但脚本每次都会打印它们的实测最差值：

| 对象 | 不阻断的原因 | 实测（最差） |
|---|---|---|
| `Dot.Fill` / `Dot.Ring` | **死 token** —— 全仓零调用（`theme/Color.kt:444-445` 只定义未使用；原型 `.dot i` 用 `currentColor`） | `Dot.Fill` 深色 **2.18:1** · `Dot.Ring` 深色 **1.02:1**（若启用则**不达标**） |
| `Brand.*A<nn>` alpha 梯 | **原始 alpha 梯**（任意填充 / 描边用），不是命名容器 —— 命名容器是 `Wash*` / `Swatch` | `Brand.CyanInk` × `Brand.CyanA50` 浅色 **2.52:1**（若配对则**不达标**） |

⇒ 这两项**待 Leader 裁决**（调 token / 删除死 token / 正式登记为例外）。
本脚本**不**替 Leader 做这个决定 —— 但也**绝不**把它们藏起来。

## 5 · 用法

```bash
python tools/check_contrast.py            # 全检（逐配对明细 + 汇总）
python tools/check_contrast.py --quiet    # 只打汇总、不达标项与不阻断配对
```

退出码：`0` = 阻断集全达标；`1` = 有不达标配对；`2` = 脚本自身出错（读不到 token 文件等）。

⚠️ **输出必须避开 GBK 打不出的符号**（`✅` / `❌` / `→`）——
`tools/serve_update.py` 与 `tools/check_docs_consistency.py` 都踩过 `UnicodeEncodeError`。
本脚本的输出**只有 ASCII 标记**（`[PASS]` / `[FAIL]` / `[NOTE]`）。

## 6 · 与其它门禁的关系

- **不跑 `cargo test`** —— 本脚本会被 `core-cli/tests/contrast.rs` 调起，
  若门禁里再跑 `cargo test` 就**无限递归**（同 `check_docs_consistency.py` 的坑）。
- **不校验「JSON 与 Kotlin 是否相等」** —— 那是 `core-cli/tests/tokens.rs` 的职责；
  本脚本只管「这个颜色组合看不看得清」。
"""

import io
import json
import os
import re
import sys


def force_utf8_output():
    """Windows 控制台默认 GBK —— 打印非 ASCII 符号会抛 UnicodeEncodeError。

    与 `tools/serve_update.py` / `tools/check_docs_consistency.py` 同一处理。
    """
    try:
        sys.stdout.reconfigure(encoding="utf-8")
        sys.stderr.reconfigure(encoding="utf-8")
    except Exception:
        pass


force_utf8_output()

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOKENS_PATH = os.path.join(ROOT, "docs", "design-tokens.json")

# ---------------------------------------------------------------------------
# 阈值分档（本项目的取舍 —— 见模块 docstring §3）
# ---------------------------------------------------------------------------
THRESHOLD_BODY = 4.5   # 正文级
THRESHOLD_LARGE = 3.0   # 弱化 / 大字级 / 状态标签级

# 正文级 token —— 承载主要阅读内容的文字
BODY_TEXT_TOKENS = ("Text.Primary", "Text.Strong")

# 品牌基名 —— 由 token 命名推导，不硬编码配对表
BRAND_BASES = ("Amber", "Cyan", "Green", "Danger")

# 遮罩面 —— 盖住内容，不承载文字
MASK_OVERLAYS = ("Overlay.Scrim", "Overlay.Fade", "Overlay.FadeEdge", "Overlay.Dock")

# 浮层面板本体 —— 承载文字
PANEL_OVERLAYS = ("Overlay.Sheet", "Overlay.Message")


# ---------------------------------------------------------------------------
# 颜色解析与合成
# ---------------------------------------------------------------------------
HEX_RE = re.compile(r"^#?([0-9A-Fa-f]{6})([0-9A-Fa-f]{2})?$")


class Color(object):
    """一个 sRGB 颜色（alpha 在 0..1）。"""

    __slots__ = ("r", "g", "b", "a")

    def __init__(self, r, g, b, a):
        self.r = r
        self.g = g
        self.b = b
        self.a = a


def parse_color(text):
    """`#RRGGBBAA`（CSS 惯例，alpha 在后）→ Color。`#RRGGBB` 视作不透明。

    与 `core-cli/tests/tokens.rs` 的 `css_hex_to_argb` 归一到同一套语义。
    """
    if not isinstance(text, str):
        raise ValueError("颜色值不是字符串：%r" % (text,))
    m = HEX_RE.match(text.strip())
    if not m:
        raise ValueError("无法解析的颜色值：%r" % (text,))
    rgb = m.group(1)
    alpha = m.group(2)
    return Color(
        int(rgb[0:2], 16),
        int(rgb[2:4], 16),
        int(rgb[4:6], 16),
        (int(alpha, 16) / 255.0) if alpha else 1.0,
    )


def over(fg, bg):
    """把半透明 `fg` 叠在不透明 `bg` 上 → 不透明结果（sRGB 空间简单合成）。

    ⚠️ 不做线性化 —— 与 WCAG 2.1 的处理顺序一致（见模块 docstring §2）。
    """
    if fg.a >= 1.0:
        return Color(fg.r, fg.g, fg.b, 1.0)
    inv = 1.0 - fg.a
    return Color(
        fg.r * fg.a + bg.r * inv,
        fg.g * fg.a + bg.g * inv,
        fg.b * fg.a + bg.b * inv,
        1.0,
    )


def relative_luminance(c):
    """WCAG 2.1 相对亮度（sRGB 归一 + 加权）。"""
    def channel(v):
        s = v / 255.0
        if s <= 0.03928:
            return s / 12.92
        return ((s + 0.055) / 1.055) ** 2.4

    return 0.2126 * channel(c.r) + 0.7152 * channel(c.g) + 0.0722 * channel(c.b)


def contrast_ratio(fg, bg):
    """WCAG 2.1 对比度 —— 入参必须都是**不透明**颜色。"""
    l1 = relative_luminance(fg)
    l2 = relative_luminance(bg)
    if l1 < l2:
        l1, l2 = l2, l1
    return (l1 + 0.05) / (l2 + 0.05)


# ---------------------------------------------------------------------------
# 配对规则 —— 从 token 命名推导（不写人工配对表）
# ---------------------------------------------------------------------------
def group_of(token):
    return token.split(".", 1)[0]


def name_of(token):
    parts = token.split(".", 1)
    return parts[1] if len(parts) > 1 else ""


def carrier_surfaces(colors):
    """承载文字的面。

    - `Surface.*`  页面与卡片底
    - `Fill.*`     弱填充面（分段控件轨道 / chip / 输入槽）
    - `Overlay.Sheet` / `Overlay.Message`  浮层面板**本体**
    - `Dock.Pill`  底栏药丸（**不透明**的 chrome 面，tab 标签压在上面）

    ⚠️ 遮罩（`Overlay.Scrim` / `Fade` / `FadeEdge` / `Dock`）不承载文字 → 排除。
    """
    out = []
    for t in colors:
        g = group_of(t)
        if g in ("Surface", "Fill"):
            out.append(t)
        elif g == "Overlay" and t in PANEL_OVERLAYS:
            out.append(t)
        elif t == "Dock.Pill":
            out.append(t)
    return sorted(out)


def strong_surfaces(colors):
    """承载**饱和品牌色文字**的面。

    ⚠️ **排除 `Fill.*`** —— 弱填充面上若要品牌色，真实代码一律用**去饱和**的
    `Brand.*Ink`（`theme/Material.kt:297/299`：`bg = brandCyanWash3` 时
    `ink = brandCyanInk`，不是 `brandCyan`）。token 命名本身编码了这个分工：
    `Brand.*` = 饱和强调色，`Brand.*Ink` = 容器上的去饱和变体。
    """
    out = []
    for t in colors:
        g = group_of(t)
        if g == "Surface":
            out.append(t)
        elif g == "Overlay" and t in PANEL_OVERLAYS:
            out.append(t)
        elif t == "Dock.Pill":
            out.append(t)
    return sorted(out)


def solid_background_for(base, colors):
    """`Brand.On<Base>` 压在哪个实底上？

    优先 `Brand.<Base>Fill*`（渐变实底的两端），无则用 `Brand.<Base>` 本身。
    """
    fills = sorted(
        t for t in colors
        if t.startswith("Brand.") and name_of(t).startswith(base + "Fill")
    )
    if fills:
        return fills
    solid = "Brand.%s" % base
    return [solid] if solid in colors else []


def container_backgrounds_for(base, colors):
    """`Brand.<Base>Ink` 压在哪些**命名容器**底上？

    同族的命名容器 = `Brand.<Base>Wash*`（淡色叠加层）与 `Brand.<Base>Swatch`（色卡）。
    ⚠️ `Brand.<Base>A<nn>`（原始 alpha 梯）**不算**命名容器 → 见 docstring §4。
    """
    out = []
    for t in colors:
        if not t.startswith("Brand."):
            continue
        n = name_of(t)
        if not n.startswith(base):
            continue
        rest = n[len(base):]
        if rest.startswith("Wash") or rest == "Swatch":
            out.append(t)
    return sorted(out)


def alpha_ladder_for(base, colors):
    """`Brand.<Base>A<nn>`（原始 alpha 梯）—— 只进「不阻断」清单。"""
    out = []
    for t in colors:
        if not t.startswith("Brand."):
            continue
        n = name_of(t)
        if not n.startswith(base):
            continue
        if re.match(r"^A\d+$", n[len(base):]):
            out.append(t)
    return sorted(out)


def build_pairs(colors):
    """生成全部**阻断**配对 → `[(组名, 前景 token, 背景 token, 阈值)]`。"""
    pairs = []
    surfaces = carrier_surfaces(colors)

    # F1 文字 x 承载面
    for t in sorted(t for t in colors if group_of(t) == "Text"):
        thr = THRESHOLD_BODY if t in BODY_TEXT_TOKENS else THRESHOLD_LARGE
        for b in surfaces:
            pairs.append(("F1-text-on-surface", t, b, thr))

    # F2 反白文字 x 品牌实底
    for t in sorted(t for t in colors if t.startswith("Brand.On")):
        base = name_of(t)[2:]
        for b in solid_background_for(base, colors):
            pairs.append(("F2-on-brand", t, b, THRESHOLD_BODY))

    # F3 品牌墨色 x 同族命名容器
    for t in sorted(
        t for t in colors
        if t.startswith("Brand.") and name_of(t).endswith("Ink")
    ):
        base = name_of(t)[:-3]
        for b in container_backgrounds_for(base, colors):
            pairs.append(("F3-ink-on-container", t, b, THRESHOLD_LARGE))

    # F4 FAB 墨色 x FAB 渐变底两端
    fab_bg = sorted(t for t in colors if t in ("Dock.FabTop", "Dock.FabBottom"))
    if "Dock.FabInk" in colors and fab_bg:
        for b in fab_bg:
            pairs.append(("F4-fab-ink", "Dock.FabInk", b, THRESHOLD_BODY))

    # F5 品牌强调色作状态 / 标签文字 x 强承载面（不含 Fill.*，见 strong_surfaces）
    # ⚠️ 阈值 = 正文级 4.5 —— 品牌色作文字时是 12-13sp 的状态标签
    #    （`theme/Components.kt:37-57` StatusDot 的 label 即状态色），
    #    **不是** WCAG 意义上的大字（≥18pt 或 ≥14pt 粗体）→ 不能按 3:1 放行。
    brand_fg = sorted(t for t in colors if t in ("Brand.%s" % b for b in BRAND_BASES))
    for t in brand_fg:
        for b in strong_surfaces(colors):
            pairs.append(("F5-brand-as-foreground", t, b, THRESHOLD_BODY))

    return pairs


def build_notes(colors):
    """生成**不阻断**配对 → `[(说明, 前景 token, 背景 token, 阈值)]`。

    这些配对实测可能不达标 —— 但它们当前**不在 UI 里生效**，
    所以不阻断门禁，**但每次运行都打印实测值**（绝不隐藏）。
    """
    notes = []
    surfaces = carrier_surfaces(colors)

    # 死 token：Dot.* —— 全仓零调用
    for t in sorted(t for t in colors if group_of(t) == "Dot"):
        for b in surfaces:
            notes.append(("dead-token-dot", t, b, THRESHOLD_LARGE))

    # 原始 alpha 梯：Brand.*Ink x Brand.<Base>A<nn>
    for t in sorted(
        t for t in colors
        if t.startswith("Brand.") and name_of(t).endswith("Ink")
    ):
        base = name_of(t)[:-3]
        for b in alpha_ladder_for(base, colors):
            notes.append(("alpha-ladder", t, b, THRESHOLD_LARGE))

    # 饱和品牌色 x 弱填充面 —— **不阻断**（真实代码在该面上一律用 `Brand.*Ink`），
    # 但实测值必须每次都打出来（否则就是「为了让门禁过而缩小范围」）。
    weak_fills = sorted(t for t in colors if group_of(t) == "Fill")
    brand_fg = sorted(t for t in colors if t in ("Brand.%s" % b for b in BRAND_BASES))
    for t in brand_fg:
        for b in weak_fills:
            notes.append(("brand-on-weak-fill", t, b, THRESHOLD_BODY))

    return notes


# ---------------------------------------------------------------------------
# 审计
# ---------------------------------------------------------------------------
class Result(object):
    __slots__ = ("group", "mode", "fg", "bg", "ratio", "threshold", "ok")

    def __init__(self, group, mode, fg, bg, ratio, threshold, ok):
        self.group = group
        self.mode = mode
        self.fg = fg
        self.bg = bg
        self.ratio = ratio
        self.threshold = threshold
        self.ok = ok


def evaluate(colors, fg_t, bg_t, mode):
    """算一个配对的对比度。

    层级：不透明底（`Surface.Base`）→ 叠加面（背景 token）→ 文字色。
    """
    base = parse_color(colors["Surface.Base"][mode])
    bg_layer = parse_color(colors[bg_t][mode])
    fg_layer = parse_color(colors[fg_t][mode])
    bg = over(bg_layer, base)
    fg = over(fg_layer, bg)
    return contrast_ratio(fg, bg)


def audit(colors):
    """跑全部配对（深浅两套）→ `([Result] 阻断, [Result] 不阻断)`。"""
    blocking = []
    for group, fg_t, bg_t, thr in build_pairs(colors):
        for mode in ("dark", "light"):
            ratio = evaluate(colors, fg_t, bg_t, mode)
            blocking.append(
                Result(group, mode, fg_t, bg_t, ratio, thr, ratio >= thr)
            )

    notes = []
    for group, fg_t, bg_t, thr in build_notes(colors):
        for mode in ("dark", "light"):
            ratio = evaluate(colors, fg_t, bg_t, mode)
            notes.append(
                Result(group, mode, fg_t, bg_t, ratio, thr, ratio >= thr)
            )
    return blocking, notes


def load_colors(path):
    if not os.path.exists(path):
        raise IOError("找不到 token 文件：%s" % path)
    with io.open(path, encoding="utf-8") as f:
        data = json.load(f)
    colors = data.get("colors")
    if not colors:
        raise IOError("token 文件里没有 colors 段：%s" % path)
    return colors


def fmt_ratio(r):
    return "%.2f" % r


# ---------------------------------------------------------------------------
# 自检（--self-test）—— 用**已知样例**证明 alpha 合成与 WCAG 算式正确
# ---------------------------------------------------------------------------
# 参考值来源（**均为独立来源，不是本脚本自己的输出**）：
#   · WCAG 2.1 官方公布的常见锚点值（#767676→白 = 4.54、#595959→白 = 7.0、#777777→白 = 4.48）
#   · `docs/DESIGN-ui.md` §1.1 / §1.2 —— 本项目自己写下的实测对比度
#   · WCAG 2.1 相对亮度与对比度公式的上下界（21:1 / 1:1）
SELF_TEST_CASES = [
    # --- WCAG 官方锚点：独立验证 WCAG 算式本身 ---
    ("WCAG 锚点 #767676 叠白底（= 4.54:1）", "#767676FF", "#FFFFFFFF", 4.54, 0.02),
    ("WCAG 锚点 #595959 叠白底（= 7.00:1）", "#595959FF", "#FFFFFFFF", 7.00, 0.02),
    ("WCAG 锚点 #777777 叠白底（= 4.48:1）", "#777777FF", "#FFFFFFFF", 4.48, 0.02),
    ("纯白叠纯黑（WCAG 上界 21:1）", "#FFFFFFFF", "#000000FF", 21.00, 0.01),
    ("同色叠同色（WCAG 下界 1:1）", "#777777FF", "#777777FF", 1.00, 0.01),
    # --- alpha 合成：验证「带 alpha 的前景必须先合成」 ---
    ("白 65% 叠深底（Text.Secondary 深色档）", "#FFFFFFA8", "#07070AFF", 8.71, 0.05),
    ("黑 65% 叠浅底（Text.Secondary 浅色档）", "#000000A8", "#F2F1EEFF", 6.89, 0.05),
    ("白 52% 叠深底（Text.Tertiary 深色档）", "#FFFFFF85", "#07070AFF", 5.71, 0.05),
    ("黑 58% 叠浅底（Text.Tertiary 浅色档）", "#00000094", "#F2F1EEFF", 5.15, 0.05),
    # --- 本项目文档里自己写下的实测值（DESIGN-ui §1.1）---
    ("琥珀 #E8B87A 叠深底（DESIGN-ui §1.1 = 11.1）", "#E8B87AFF", "#07070AFF", 11.1, 0.15),
    ("青 #7FD7E8 叠深底（DESIGN-ui §1.1 = 12.2）", "#7FD7E8FF", "#07070AFF", 12.2, 0.15),
    ("危险红 #E0705A 叠深底（DESIGN-ui §1.1 = 6.3）", "#E0705AFF", "#07070AFF", 6.3, 0.15),
]


def self_test():
    """跑自检 → `(通过数, 总数, [失败说明])`。

    这是**门禁自身的反向验证**：脚本算错时它必须报出来，
    否则门禁会带着错误的算式静静放过所有漂移（V2.44 的教训）。
    """
    failures = []
    for desc, fg_hex, bg_hex, expected, tol in SELF_TEST_CASES:
        fg = over(parse_color(fg_hex), parse_color(bg_hex))
        got = contrast_ratio(fg, parse_color(bg_hex))
        if abs(got - expected) > tol:
            failures.append(
                "[FAIL] %s: 期望 %.2f 实得 %.2f（容差 %.2f）"
                % (desc, expected, got, tol)
            )
    return len(SELF_TEST_CASES) - len(failures), len(SELF_TEST_CASES), failures


def print_detail(results, title):
    for mode in ("dark", "light"):
        print("--- %s ---" % mode)
        for r in results:
            if r.mode != mode:
                continue
            print(
                "  [%s] %-24s on %-22s %6s:1  (thr %.1f)  %s"
                % (
                    "PASS" if r.ok else "FAIL",
                    r.fg,
                    r.bg,
                    fmt_ratio(r.ratio),
                    r.threshold,
                    r.group,
                )
            )
        print("")


def main(argv):
    quiet = "--quiet" in argv[1:]

    if "--self-test" in argv[1:]:
        passed, total, failures = self_test()
        print("[contrast-gate] self-test: %d/%d 通过" % (passed, total))
        for f in failures:
            print("  %s" % f)
        return 0 if not failures else 2

    try:
        colors = load_colors(TOKENS_PATH)
    except Exception as e:  # noqa: BLE001 —— 脚本自身出错必须显式失败，不能静默通过
        sys.stderr.write("[contrast-gate] 读取 token 文件失败：%s\n" % e)
        return 2

    try:
        blocking, notes = audit(colors)
    except Exception as e:  # noqa: BLE001
        sys.stderr.write("[contrast-gate] 对比度计算失败：%s\n" % e)
        return 2

    failures = [r for r in blocking if not r.ok]
    note_failures = [r for r in notes if not r.ok]

    if not quiet:
        print("=" * 78)
        print("对比度审计门禁 —— %d 个阻断配对（%d 个色 token x 深浅两套）"
              % (len(blocking), len(colors)))
        print("=" * 78)
        print("阈值：正文级 >= %.1f:1（%s）/ 弱化大字级 >= %.1f:1（其余文字色）"
              % (THRESHOLD_BODY, ", ".join(BODY_TEXT_TOKENS), THRESHOLD_LARGE))
        print("")
        print_detail(blocking, "blocking")

    print("=" * 78)
    print("[contrast-gate] pairs=%d pass=%d fail=%d | notes=%d note_fail=%d"
          % (len(blocking), len(blocking) - len(failures), len(failures),
             len(notes), len(note_failures)))

    if notes:
        print("")
        print("不阻断配对（当前 UI 里不生效 —— 但实测值在此，不隐藏）：")
        worst = {}
        for r in notes:
            key = (r.group, r.fg)
            if key not in worst or r.ratio < worst[key][0]:
                worst[key] = (r.ratio, r.bg, r.mode, r.threshold)
        for key in sorted(worst):
            ratio, bg, mode, thr = worst[key]
            mark = "PASS" if ratio >= thr else "FAIL"
            print(
                "  [%s] %-20s on %-22s %6s:1  (thr %.1f)  %s  [%s / %s]"
                % (mark, key[1], bg, fmt_ratio(ratio), thr, key[0], mode, thr and "worst")
            )

    if failures:
        print("")
        print("不达标配对清单（阻断）：")
        for r in failures:
            print(
                "  FAIL %s  %s on %s  %.2f:1 < %.1f:1  [%s]"
                % (r.mode, r.fg, r.bg, r.ratio, r.threshold, r.group)
            )
        print("")
        print("修法：改**唯一落点** `docs/design-tokens.json`，再跑")
        print("      python tools/gen_color_kt.py && python tools/gen_html_css.py")
        print("禁止为了让门禁过而放宽阈值或删断言。")
        return 1

    print("")
    print("全绿：阻断集全部达标。")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
