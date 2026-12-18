"""从 `docs/design-tokens.json` 生成 `prototype/architecture.html` 的 CSS 变量段。

**为什么需要它**
-------------
`docs/design-tokens.json` 是跨端唯一数据源。此前只有 Android 侧（`theme/Color.kt`）
被接进管线 —— HTML 设计稿 `prototype/architecture.html` 自己手写了一份
`:root{--bg:#0C0E13; --accent:#7FD7E8; ...}`，与 JSON **没有任何生成关系**。

后果是同一份语义存在**三份副本**（JSON / Kotlin / HTML），而门禁
`core-cli/tests/tokens.rs` 只管住前两份 —— HTML 是**不受管控的第三份**。
已经因此漂移过的实例：

- 浅色 FAB 渐变：JSON 的 `Dock.FabTop.light` / `Dock.FabBottom.light` 都是 `#1C1C1E`
  → 两端同值 = **一块死黑**；HTML 靠手写 `#2A2F39→#15191F` 绕过，
  Kotlin 照抄 JSON 于是照抄了坏的（真机反馈「中间按钮好黑好大」）。
- Dock 几何：JSON `Dock.height=68` / `sideMargin=16`，HTML 写 `80px` / `28px`。

本脚本把 HTML 接进同一条管线：**改 token → 跑本脚本 → 跑 cargo test**。

**用法**（仓库根目录）：

```bash
python tools/gen_html_css.py
```

**幂等**：产物落在 HTML 里 `/* @generated:design-tokens */` 与 `/* @end @generated */`
之间的标记区间，本脚本按标记**替换**该区间 —— 重复跑结果一致，不会叠加。

**为什么变量名带 `--zn-` 前缀**
------------------------------
`docs/DESIGN-ui.md` §5.3 规定 Web 侧从本 JSON 导出 CSS 变量、命名 `--zn-*`。
前缀同时起到**命名空间隔离**作用：门禁靠它区分「生成物」与「HTML 私有变量」
（`--font-serif` / `--dev-w` / `--scale` 等不属于 token，白名单豁免）。

**颜色字节序**
--------------
JSON 用 CSS 惯例 `#RRGGBBAA`（alpha 在后）→ 现代浏览器原生支持，直接原样输出。
"""

import io
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from dock_path import dock_svg_path, dock_viewbox, DOCK_PATH_JS  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOKENS = os.path.join(ROOT, "docs", "design-tokens.json")
MOTION = os.path.join(ROOT, "docs", "design-motion.json")
HTML = os.path.join(ROOT, "prototype", "architecture.html")

BEGIN = "/* @generated:design-tokens */"
END = "/* @end @generated:design-tokens */"

# dock 药丸 SVG path 的标记（与 CSS 变量分开，便于各自替换）
SVG_BEGIN = "<!-- @generated:dock-path -->"
SVG_END = "<!-- @end @generated:dock-path -->"

# ---------------------------------------------------------------------------
# 映射表 —— HTML 变量名 → JSON token 名
#
# 这是**唯一允许的人工映射**：HTML 的变量名是历史遗留（短、语义宽），
# JSON 的 token 名是结构化的（Group.Name）。这里显式登记二者对应关系，
# 门禁 `core-cli/tests/tokens.rs` 会校验映射到的 token 确实存在。
#
# 值为 JSON token 的**完整路径**；颜色走 colors 段，尺寸走 dimensionsDp 段。
# ---------------------------------------------------------------------------

# HTML 私有变量（不属于 token）—— 生成器不碰，门禁白名单豁免。
HTML_PRIVATE_VARS = {
    "font-serif",
    "font-sans",
    "font-mono",
    "dev-w",
    "dev-h",
    "scale",
}

# 颜色：HTML 变量名 → JSON colors 段 token 名
COLOR_MAP = {
    "bg": "Surface.Base",
    "text": "Text.Primary",
    "text-2": "Text.Secondary",
    "text-3": "Text.Tertiary",
    "hair": "Glass.Hair",
    "accent": "Brand.Cyan",
    "accent-ink": "Brand.CyanInk",
    "on-accent": "Brand.OnCyan",
    # ⚠️ **容器色**（M3 `secondaryContainer` 语义）——
    # 品牌青的低饱和淡色，浅色底上也能与背景拉开。
    # ⚠️ **不是玻璃白** —— 玻璃白在浅色底上 ≈ 背景色 → 选中态失效（2026-11-18 修）。
    "cyan-swatch": "Brand.CyanSwatch",
    "action": "Brand.Amber",
    "action-ink": "Brand.OnAmber",
    "amber-ink": "Brand.AmberInk",
    "done": "Brand.Green",
    "danger": "Brand.Danger",
    "glass": "Fill.Weak1",
    "glass-2": "Fill.Weak2",
    "glass-line": "Glass.Line",
    "glass-top": "Glass.Top",
    "dock-fill": "Dock.Pill",
    "dock-line": "Dock.PillLine",
    "shadow": "Shadow.Level3",
    "shadow-1": "Shadow.Level1",
    "shadow-2": "Shadow.Level2",
    "shadow-4": "Shadow.Level4",
    "overlay-scrim": "Overlay.Scrim",
    "overlay-sheet": "Overlay.Sheet",
    "overlay-fade": "Overlay.Fade",
    "overlay-dock": "Overlay.Dock",
    "input-bg": "Input.Background",
    "glass-hair-strong": "Glass.HairStrong",
    # —— D46：玻璃的**双色内缘**与「受光面」——
    # 真机 `GlassSurface`（android/.../theme/Material.kt:168-213）用
    # `edgeCool`（左）/ `edgeWarm`（右）画玻璃的双色内缘，
    # 且底色是 `surfaceRaiseStrong`（中性亮面）而不是带色相的填充。
    # 原型此前**没有对应 token** → 只能手写 rgba → 玻璃面被做成「青灰磨砂块」。
    # 这三个正是真机用的那组值（design-tokens.json → colors 段）。
    "edge-cool": "Edge.Cool",
    "edge-warm": "Edge.Warm",
    "surface-raise-strong": "Surface.RaiseStrong",
    # D46：**玻璃面要的「象牙白」需要一个高明度的暖色** ——
    # Edge.Warm 是 rgb(198,138,96) 的中调暖色，混进去会把面拉暗（又变成脏玻璃）；
    # Brand.AmberFillTop 是 rgb(240,199,142) 的**高明度暖色** → 混进去得到「象牙白」：
    # 既亮（比背板亮）又有色相（sat 够）。
    "amber-fill-top": "Brand.AmberFillTop",
    "dock-fab-top": "Dock.FabTop",
    "dock-fab-bottom": "Dock.FabBottom",
    "dock-fab-line": "Dock.FabLine",
    "dock-fab-ink": "Dock.FabInk",
    "dock-fab-inner": "Edge.FabInner",
    "dock-fab-shadow": "Shadow.Level1",
}

# 尺寸：HTML 变量名 → JSON dimensionsDp 段 token 名
SIZE_MAP = {
    "s-xs": "Space.xs",
    "s-sm": "Space.sm",
    "s-md": "Space.md",
    "s-lg": "Space.lg",
    "s-xl": "Space.xl",
    "s-xxl": "Space.xxl",
}

# Dock 几何：HTML 变量名 → JSON dimensionsDp 段 token 名
# （单独列出，便于门禁分组断言）
DOCK_SIZE_MAP = {
    "dock-height": "Dock.height",
    "dock-side-margin": "Dock.sideMargin",
    "dock-bottom-margin": "Dock.bottomMargin",
    "dock-tab-padding": "Dock.tabPadding",
    "dock-tab-icon-size": "Dock.tabIconSize",
    "dock-tab-label-size": "Dock.tabLabelSize",
    "dock-tab-dot-size": "Dock.tabDotSize",
    "dock-fab-diameter": "Dock.fabDiameter",
    "dock-fab-lift": "Dock.fabLift",
    "dock-fab-icon-size": "Dock.fabIconSize",
    "dock-pill-radius": "Dock.pillRadius",
    "dock-notch-half-width": "Dock.notchHalfWidth",
    "dock-notch-depth": "Dock.notchDepth",
}

# Dock 里**随屏宽缩放**的项（其余项不缩 —— 见 design-tokens.json responsive.$what_not_scales）。
# 这组必须与 JSON 的 `$what_scales` 一致；门禁 `legacy_dock_几何_随屏宽缩放` 会断言。
DOCK_SCALED = (
    "dock-fab-diameter",
    "dock-fab-lift",
    "dock-pill-radius",
    "dock-notch-half-width",
    "dock-notch-depth",
)

# 交互状态色：HTML 变量名 → JSON stateTokens 段 token 名
STATE_COLOR_MAP = {
    "state-hover-fill": "hoverFill",
    "state-active-fill": "activeFill",
    "state-focus-ring": "focusRing",
    "state-disabled-fill": "disabledFill",
}

# 字阶：HTML 变量名 → JSON typography 段 token 名
#
# 设计稿原先散落 **15 种裸字号**（9.5 ~ 34px），收敛到 8 级 ——
# 语义相同、视觉差异微小的字号合并，否则「规范」没有约束力。
TYPE_MAP = {
    "type-display": "Display",
    "type-title": "Title",
    "type-numeral": "Numeral",
    "type-subtitle": "Subtitle",
    "type-body": "Body",
    "type-body-small": "BodySmall",
    "type-label": "Label",
    "type-caption": "Caption",
}

# 定案画布 —— HTML 私有变量，但**药丸宽度要由它推导**，故放在生成器里。
#
# ⚠️ **画布宽 ≠ 内容区宽**：
# `.device` 的样式是 `width:412px; border:8px solid` + `box-sizing:border-box`
# → **内容区只有 396px**（外壳边框是评审时的装饰，不属于产品设计）。
# 药丸的实际布局宽度 = 内容区 - 2×左右边距 = 396 - 32 = **364px**。
#
# 对应关系（两边语义一致，只是坐标系不同）：
#   HTML：内容区(396) - 2×边距(16) = 364
#   Kotlin：屏宽 - 2×边距(16)     = 屏宽-32
CANVAS_WIDTH_DP = 412
CANVAS_BORDER_DP = 8


def css_var_name(html_name: str) -> str:
    """HTML 变量名 → CSS 变量名（`--zn-` 前缀）。"""
    return "--zn-" + html_name


def css_color(value: str) -> str:
    """JSON 的 `#RRGGBBAA` → CSS 值。

    现代浏览器原生支持 8 位 hex（含 alpha），直接原样输出即可。
    """
    h = value.lstrip("#").upper()
    if len(h) != 8:
        raise ValueError("颜色应为 8 位 #RRGGBBAA，实际 %s" % value)
    return "#" + h


def css_size(dp: float) -> str:
    """JSON 的 dp 数值 → CSS px。

    定案画布宽 412px == 412dp（1dp = 1px 在该基准下成立），
    所以 dp 数值直接当 px 用，数值在两端完全一致 —— 这正是门禁能逐值断言的前提。
    """
    n = float(dp)
    if n == int(n):
        return "%dpx" % int(n)
    return "%spx" % n


def build_css(doc: dict, motion: dict) -> str:
    """生成完整 CSS 片段（深色在 :root，浅色在 html[data-theme=light]）。"""
    colors = doc["colors"]
    dims = doc["dimensionsDp"]
    metrics = doc.get("dockMetrics", {})

    def pick_color(token: str, mode: str) -> str:
        if token not in colors:
            raise KeyError("JSON colors 段没有 token `%s`" % token)
        return css_color(colors[token][mode])

    def pick_size(token: str) -> str:
        if token not in dims:
            raise KeyError("JSON dimensionsDp 段没有 token `%s`" % token)
        return css_size(dims[token])

    out: list[str] = []
    w = out.append

    w(BEGIN)
    w("/* 以下区块由 `tools/gen_html_css.py` 从 `docs/design-tokens.json` 生成。")
    w("   改 token 请改 JSON 后重新运行本脚本，**不要手改这里**；")
    w("   `core-cli/tests/tokens.rs` 会断言本区块与 JSON 一致。 */")
    w("")
    w(":root{")
    w("  /* ---- 颜色（深色形态）---- */")
    for html_name, token in COLOR_MAP.items():
        w("  %s:%s;" % (css_var_name(html_name), pick_color(token, "dark")))
    w("")
    w("  /* ---- 间距（Space 阶梯）---- */")
    for html_name, token in SIZE_MAP.items():
        w("  %s:%s;" % (css_var_name(html_name), pick_size(token)))
    w("")
    w("  /* ---- Dock 几何 ---- */")
    for html_name, token in DOCK_SIZE_MAP.items():
        w("  %s:%s;" % (css_var_name(html_name), pick_size(token)))
    w("")
    w("  /* ---- Dock 线宽 / 字距（dockMetrics 段，单位各异）---- */")
    w("  --zn-dock-tab-icon-stroke:%s;" % metrics["tabIconStroke"])
    w("  --zn-dock-tab-icon-stroke-active:%s;" % metrics["tabIconStrokeActive"])
    w("  --zn-dock-tab-label-spacing:%s;" % metrics["tabLabelSpacing"])
    w("  --zn-dock-fab-icon-stroke:%s;" % metrics["fabIconStroke"])
    w("")
    w(build_motion_css(motion))
    w("")
    w(build_type_css(doc))
    w("")
    w(build_brand_alpha_css(doc))
    w("}")
    w("")
    w("html[data-theme=light]{")
    w("  /* ---- 颜色（浅色形态）---- */")
    for html_name, token in COLOR_MAP.items():
        w("  %s:%s;" % (css_var_name(html_name), pick_color(token, "light")))
    w("")
    w(build_light_brand_alpha_css(doc))
    w("}")
    w(build_keyframes(motion))
    w(build_responsive_css(doc))
    w(build_state_css(doc))
    w(END)
    return "\n".join(out)


def build_type_css(doc: dict) -> str:
    """生成字阶 CSS 变量（字号 / 行高 / 字重 / 字距 / 字体族）。

    字阶是**语义层级**，不是任意字号 —— 设计稿原先有 15 种裸字号，
    收敛到 8 级后，每个字号的含义明确，实现时不会自己发挥。
    """
    typo = doc.get("typography")
    if not typo:
        return ""

    out: list[str] = []
    w = out.append
    w("  /* ---- 字阶（8 级）---- */")
    for html_name, key in TYPE_MAP.items():
        spec = typo.get(key)
        if not isinstance(spec, dict):
            continue
        size = float(spec["sizeSp"])
        lh = float(spec["lineHeightSp"])
        weight = int(spec["weight"])
        ls = float(spec["letterSpacingEm"])
        family = spec["family"]

        size_css = "%gpx" % size
        lh_css = "%gpx" % lh
        weight_css = str(weight)
        ls_css = "%gem" % ls
        family_css = {
            "serif": "var(--font-serif)",
            "sans": "var(--font-sans)",
            "mono": "var(--font-mono)",
        }.get(family, "var(--font-sans)")

        w("  --zn-%s-size:%s;" % (html_name, size_css))
        w("  --zn-%s-lh:%s;" % (html_name, lh_css))
        w("  --zn-%s-weight:%s;" % (html_name, weight_css))
        w("  --zn-%s-ls:%s;" % (html_name, ls_css))
        w("  --zn-%s-family:%s;" % (html_name, family_css))
    return "\n".join(out)


def build_brand_alpha_css(doc: dict) -> str:
    """生成品牌色多层 alpha 变量（深浅两套）。

    **为什么重要**：品牌色的「wash 层」（如 `rgba(127,215,232,.12)`）如果裸写在 CSS 里，
    改 `Brand.Cyan` **不会波及它们** —— 这是最隐蔽的一类漂移。
    """
    colors = doc["colors"]
    alphas = [k for k in colors if re.match(r"^Brand\.[A-Za-z]+A\d+$", k)]
    if not alphas:
        return ""

    def var_name(key: str) -> str:
        # `Brand.CyanA07` → `--zn-brand-cyan-a07`
        m = re.match(r"^Brand\.([A-Za-z]+)A(\d+)$", key)
        if not m:
            raise ValueError("品牌 alpha token 名异常：%s" % key)
        return "--zn-brand-%s-a%s" % (m.group(1).lower(), m.group(2).lower())

    out: list[str] = []
    w = out.append
    w("  /* ---- 品牌色 wash 层（多层 alpha）---- */")
    for key in alphas:
        w("  %s:%s;" % (var_name(key), css_color(colors[key]["dark"])))
    return "\n".join(out)


def build_light_brand_alpha_css(doc: dict) -> str:
    """浅色版的品牌色 wash 层变量。"""
    colors = doc["colors"]
    alphas = [k for k in colors if re.match(r"^Brand\.[A-Za-z]+A\d+$", k)]
    if not alphas:
        return ""

    def var_name(key: str) -> str:
        m = re.match(r"^Brand\.([A-Za-z]+)A(\d+)$", key)
        if not m:
            raise ValueError("品牌 alpha token 名异常：%s" % key)
        return "--zn-brand-%s-a%s" % (m.group(1).lower(), m.group(2).lower())

    out: list[str] = []
    w = out.append
    for key in alphas:
        w("  %s:%s;" % (var_name(key), css_color(colors[key]["light"])))
    return "\n".join(out)


def build_state_css(doc: dict) -> str:
    """生成交互状态 token（深浅两套）。

    **状态色必须有明确数值** —— 否则实现者会自己发挥（「换个颜色」是 AI 跑偏的重灾区）。
    """
    states = doc.get("stateTokens")
    if not states:
        return ""

    out: list[str] = []
    w = out.append
    w("")
    w("/* ---- 交互状态（默认/悬停/按下/焦点/禁用）---- */")
    w("   悬停/按下只改背景，**不改布局**（避免抖动）；")
    w("   焦点用 :focus-visible（鼠标点击不触发）；禁用同时降背景与文字对比。 */")
    w(":root{")
    for html_name, token in STATE_COLOR_MAP.items():
        pair = states.get(token)
        if not isinstance(pair, dict):
            continue
        w("  --zn-%s:%s;" % (html_name, css_color(pair["dark"])))
    alpha = states.get("disabledTextAlpha")
    if alpha is not None:
        w("  --zn-state-disabled-alpha:%s;" % alpha)
    w("}")
    w("html[data-theme=light]{")
    for html_name, token in STATE_COLOR_MAP.items():
        pair = states.get(token)
        if not isinstance(pair, dict):
            continue
        w("  --zn-%s:%s;" % (html_name, css_color(pair["light"])))
    w("}")
    return "\n".join(out)


def build_dock_svg(doc: dict) -> tuple[str, str]:
    """生成 dock 药丸的 SVG（定义 + 引用）。

    返回 `(定义块, 引用块)`：
    - **定义块**含 `@generated:dock-path` 标记区间，只有**一份** ——
      标记必须唯一，否则门禁无法区分「区间内/外」。
    - **引用块**用 `<use>` 引用定义里的 path → 5 处药丸**必然同形**。

    ⚠️ **为什么不用 `<use>` 引用整块 SVG**：`<use>` 引用整块 SVG 时，
    标记区块与 SVG 元素**嵌套**在同一个正则匹配里 → 二次运行时
    标记区块被吞 → 标记数量漂移 → 幂等性破坏（实测踩过）。
    现在改成：**标记区块只包 `<path>` 定义**，`<svg>` 外壳由引用块各自持有。

    **几何全部来自 token**，且**等比**（viewBox 与实际像素 1:1）——
    老稿用 `viewBox="0 0 400 80" preserveAspectRatio="none"`，
    渲染到 364×68 时 scaleX≠scaleY → **圆角被拉扁**（形状畸变）。
    """
    dims = doc["dimensionsDp"]

    def d(name: str) -> float:
        if name not in dims:
            raise KeyError("JSON dimensionsDp 段没有 token `%s`" % name)
        return float(dims[name])

    height = d("Dock.height")
    radius = d("Dock.pillRadius")
    notch_half = d("Dock.notchHalfWidth")
    notch_depth = d("Dock.notchDepth")
    side_margin = d("Dock.sideMargin")
    content_width = CANVAS_WIDTH_DP - 2 * CANVAS_BORDER_DP
    width = content_width - 2 * side_margin

    path = dock_svg_path(width, height, radius, notch_half, notch_depth)
    viewbox = dock_viewbox(width, height)

    # ---- 定义块：标记只包 <path> ----
    defn: list[str] = []
    w = defn.append
    w(SVG_BEGIN)
    w("<!-- 由 `tools/gen_html_css.py` 从 `docs/design-tokens.json` 生成。")
    w("     几何：药丸 %gx%g · 圆角 %g（切角胶囊）· 凹口半宽 %g / 深 %g。 -->" % (
        width, height, radius, notch_half, notch_depth))
    w('<path id="zn-dock-pill" d="%s" style="fill:var(--zn-dock-fill);stroke:var(--zn-dock-line)" stroke-width="1"/>' % path)
    w(SVG_END)

    # ---- 引用块：<svg> 外壳 + <use> ----
    ref: list[str] = []
    w = ref.append
    w('<svg class="dock__svg" viewBox="%s">' % viewbox)
    w('  <use href="#zn-dock-pill"/>')
    w("</svg>")

    return "\n".join(defn), "\n".join(ref)


def build_motion_css(doc: dict) -> str:
    """从 `docs/design-motion.json` 生成动效 CSS 变量 + 共享关键帧。

    **为什么单独一个文件**
    ------------------
    `design-tokens.json` 是**跨端共享**的颜色/尺寸源；动效时长**跨端不共享**
    （`docs/SPEC-ui.md` §5 `:421`：「动效 token 应与 design-tokens.json 并列但独立」）。
    所以动效单独成 `docs/design-motion.json`，这里只负责把它展开成 CSS。

    数值来源：`docs/SPEC-ui.md` §3.2（M3 motion）+ `nav/Motion.kt`（代码落点）。
    """
    durations = doc["durationMs"]
    easing = doc["easing"]
    var_map = doc["cssVariables"]

    def dur(key: str) -> int:
        if key not in durations:
            raise KeyError("design-motion.json 的 durationMs 段没有 `%s`" % key)
        return int(durations[key])

    def ease(key: str) -> str:
        if key not in easing:
            raise KeyError("design-motion.json 的 easing 段没有 `%s`" % key)
        pts = easing[key]
        return "cubic-bezier(%s)" % ",".join(
            ("%g" % float(p)) for p in pts
        )

    def resolve(ref: str) -> str:
        """`durationMs.extraShort` / `easing.standard` → 值。"""
        if ref.startswith("durationMs."):
            return "%dms" % dur(ref.split(".", 1)[1])
        if ref.startswith("easing."):
            return ease(ref.split(".", 1)[1])
        raise KeyError("未知的 motion 引用 `%s`" % ref)

    out: list[str] = []
    w = out.append
    w("  /* ---- 动效时长（SPEC-ui §3.2）---- */")
    for css_name, ref in var_map.items():
        if css_name.startswith("$"):
            continue
        if ref.startswith("durationMs."):
            w("  %s:%s;" % (css_name, resolve(ref)))
    w("")
    w("  /* ---- 动效缓动（进入 decelerate / 退出 accelerate）---- */")
    for css_name, ref in var_map.items():
        if css_name.startswith("$"):
            continue
        if ref.startswith("easing."):
            w("  %s:%s;" % (css_name, resolve(ref)))

    return "\n".join(out)


def build_keyframes(doc: dict) -> str:
    """生成共享关键帧（HTML 与 Android 同名同义）。"""
    frames = doc.get("keyframes", {})
    out: list[str] = []
    w = out.append
    w("")
    w("/* ---- 共享关键帧（SPEC-ui §3.2 / §3.3）---- */")
    for name, spec in frames.items():
        # 跳过 `$note` 这类说明键
        if not isinstance(spec, dict) or "from" not in spec:
            continue
        w("@keyframes %s{" % name)
        w("  from{%s}" % spec["from"])
        w("  to{%s}" % spec["to"])
        w("}")
    return "\n".join(out)


def build_responsive_css(doc: dict) -> str:
    """生成响应式适配说明（缩放系数表 + 可切换的模拟器）。

    **核心规则**（与 Android 侧 `theme/Dock.kt` 的 `dockScale()` 同源）：

    ```
    scale = clamp(screenWidthDp / 412, 0.86, 1.12)
    ```

    - **几何随屏宽缩放**：药丸高 / 按键直径 / 上探 / 凹口 / 圆角
    - **图标与字号不缩**：可读性下限，缩了反而更糟

    ⚠️ **为什么不用 `@media`**
    -------------------
    `.device` 是**定案画布**（固定 412×880），不是真机视口。
    浏览器视口宽 ≠ 手机逻辑宽（dp），用 `@media (max-width:360px)` 会
    **在评审页上误触发**（浏览器窗口窄 ≠ 手机屏窄），而且对真机毫无作用。

    所以这里产出的是**可切换的模拟器**：
    - `--zn-screen-scale` 变量由 `data-screen` 属性驱动（`compact`/`standard`/`reference`/`large`）
    - HTML 顶栏加一个**屏宽切换器**，点一下就能看不同屏宽下的效果
    - 这才是「给人看、给 AI 看」的真实依据

    门禁断言：4 个断点值与缩放系数与 JSON 一致。
    """
    resp = doc.get("responsive")
    if not resp:
        return ""

    base = float(resp["baseWidthDp"])
    smin = float(resp["scaleMin"])
    smax = float(resp["scaleMax"])
    bps = resp["breakpoints"]

    def scale_for(width: float) -> float:
        return max(smin, min(smax, width / base))

    out: list[str] = []
    w = out.append
    w("")
    w("/* ---- 响应式（手机屏适配）----")
    w("   scale = clamp(screenWidthDp / %g, %g, %g)" % (base, smin, smax))
    w("   **几何随屏宽缩放**（药丸/按键/凹口/圆角）；")
    w("   **图标与字号不缩**（可读性下限）。")
    w("   用 `data-screen` 属性切换模拟屏宽：compact / standard / reference / large。")
    w("   ⚠️ 不用 @media —— 浏览器视口宽 ≠ 手机逻辑宽(dp)，会误触发。 ---- */")
    w(":root{--zn-screen-scale:1;}")
    for name in ("compact", "standard", "reference", "large"):
        if name not in bps:
            continue
        width = float(bps[name])
        s = scale_for(width)
        w('html[data-screen="%s"]{--zn-screen-scale:%s;}' % (name, fmt_scale(s)))
    return "\n".join(out)


def fmt_scale(v: float) -> str:
    """缩放系数的字符串表示 —— 与 Rust 门禁的 `format_scale` 一致。

    Rust 的 `{}` 对 f64 是**最短往返**表示；Python 侧用 `repr` 得到同样的结果。
    """
    if abs(v - round(v)) < 1e-9:
        return str(int(v))
    return repr(v)


# ---------------------------------------------------------------------------
# legacy 原型 —— M3 语义变量 → 品牌 token（**保留 M3 命名，只换值**）
# ---------------------------------------------------------------------------
#
# **为什么保留 M3 命名**
# ----------------------
# `prototype/legacy/index.html` 有 26 屏、57 个 M3 语义变量。改名（如
# `--primary` → `--zn-accent`）会让 26 屏的 CSS 全改，**必然引入静默的视觉错误**，
# 而改名**不带来任何额外约束力** —— 约束力来自门禁断言，不是变量名。
#
# **语义映射的坑**
# ----------------
# `--primary` 一个角色在 Z-Note 里**曾经**拆成两个：
#   · 主操作 / 强调动作（按钮、强调态）→ `--zn-action`（琥珀）
#   · 选中 / 高亮 / 焦点（开关、状态点、输入框聚焦）→ `--zn-accent`（青）
# 直接把 `--primary` 映射到单一颜色会让 22 处全变成同一个色相 —— 其中大半
# 是 AI 属性标签、步骤条这类**从没被设计过**的地方。
#
# ⚠️ **D60（2026-11-21）统一到青** —— 上面这个「主操作色 vs 高亮色」的分工
#    **声明与实现分裂了**：
#      · 实际 CSS 里 `.btn` 用的是 `--primary`（青），`--zn-action`（琥珀）**零引用**
#      · Android 侧照着「意图」实现成了**琥珀**主按钮（`ZNoteButton`）
#    Zpy 裁定以**代码**为准 → 主操作与高亮统一用青。
#    `--zn-action` 保留（= `Brand.Amber` 的 CSS 别名，属 token 层的合法产物）。
#
LEGACY_COLOR_MAP = {
    # —— 品牌强调 ——
    # `--primary` = 高亮/选中/焦点 → 品牌青
    "--primary": "accent",
    # 高亮面上的文字 → **深墨**（青底要深字，不是琥珀的墨）
    "--on-primary": "on-accent",
    # ⚠️ **容器色改用品牌青淡色（2026-11-18 修）**——
    #
    # 此前 `--primary-container` / `--secondary-container` 都映射到**玻璃白**
    # （`glass` / `glass-2`）→ 浅色底（`Surface.Base` = #F2F1EE）上
    # **容器色 ≈ 背景色** → **全站选中态失效**：
    #   `.chip.on` / `.seg span.on` / `.tidyfilters span.on` / `.btn.tonal` … 共 8 处
    #   「选中」与「未选中」视觉权重倒挂或等同。
    #
    # M3 的 `secondaryContainer` 语义本就是**带色相的低饱和容器**，
    # 不是中性白 —— 映射到 `Brand.CyanSwatch`（青 30% 淡色）才符合语义。
    "--primary-container": "cyan-swatch",
    "--on-primary-container": "accent-ink",
    "--inverse-primary": "accent",
    # —— 次级 / 第三色 → 品牌中性色 ——
    "--secondary": "text-2",
    "--on-secondary": "bg",
    "--secondary-container": "cyan-swatch",
    "--on-secondary-container": "accent-ink",
    "--tertiary": "text-3",
    "--on-tertiary": "bg",
    "--tertiary-container": "glass",
    "--on-tertiary-container": "text",
    # —— 错误 ——
    "--error": "danger",
    "--on-error": "bg",
    "--error-container": "glass",
    "--on-error-container": "danger",
    # —— 表面 ——
    "--background": "bg",
    "--on-background": "text",
    "--surface": "bg",
    "--on-surface": "text",
    "--surface-variant": "glass",
    "--on-surface-variant": "text-3",
    "--outline": "text-3",
    "--outline-variant": "hair",
    # —— 表面容器（M3 的 sc-low..sc-highest）→ 玻璃层级 ——
    "--sc-lowest": "bg",
    "--sc-low": "glass",
    "--sc": "glass",
    "--sc-high": "glass-2",
    "--sc-highest": "glass-top",
    # —— 反色 ——
    # ⚠️ 这些在 legacy 里是 **M3 紫的浅色调**（#D0BCFF / #E6E1E5 …），
    #    必须一起 token 化 —— 否则产品屏里用到它们的地方（Snackbar 等）会残留紫。
    "--inverse-surface": "text",
    "--inverse-on-surface": "bg",
    "--inverse-primary": "accent",
    # —— 状态 ——
    "--status-done": "done",
}

# legacy 专有的变量（不来自 token，但需要保留）
LEGACY_KEEP = {
    "--scrim": "rgba(0,0,0,.32)",
}

# 间距 / 形状：legacy 自己的阶梯（与 token 的 Space/Radius 同值）
LEGACY_SIZE_MAP = {
    "--space-xs": "Space.xs",
    "--space-sm": "Space.sm",
    "--space-md": "Space.md",
    "--space-lg": "Space.lg",
    "--space-xl": "Space.xl",
    "--space-xxl": "Space.xxl",
}

# ⚠️ **圆角必须映射**（2026-11-18 修）——
#
# 此前只映射了 `--space-*`，**漏了 `--shape-*`** → legacy 里所有
# `border-radius: var(--shape-*)` 全部解析失败 → 降级成 `0px`
# → **所有卡片 / chip / 输入框 / 分段控件全是直角** → 「组件不统一」。
#
# legacy 用 5 档（xs / sm / md / lg / full），token 侧只有 4 档
# `Radius.*` → 映射关系：
#   xs    → 控件内嵌（tag / 小徽标）
#   sm    → 控件（chip / 输入框）
#   md    → 卡片（card / list item）
#   lg    → 浮层按钮（FAB / Extended FAB）
#   full  → 完全圆（头像 / 圆形按钮 / 分段控件）
#
# ⚠️ **圆角值走 token，不在生成器里写死** —— 改 JSON 即全站生效，
#    门禁 `tokens.rs` 断言 legacy 的 `--shape-*` 与 JSON 同值。
LEGACY_SHAPE_MAP = {
    "--shape-xs": "Radius.control",
    "--shape-sm": "Radius.control",
    "--shape-md": "Radius.card",
    "--shape-lg": "Radius.sheet",
    "--shape-full": "Radius.pill",
}

# ⚠️ **`--shape-full` 不是「pill 档」而是「完全圆」**（iOS 胶囊语义）。
#
# `Radius.pill` = 34dp 是**底栏药丸的几何半径**（= 药丸高 68dp 的一半），
# 它有真实几何含义，**不能拿来当 CSS 胶囊半径**——否则头像 / 圆形按钮 /
# 分段控件会变成 34px 的小圆角而不是正圆。
#
# CSS 里「完全圆」的写法是 `border-radius: 9999px`（> 任何可能尺寸），
# 与 iOS / Material 的 `CircleShape` 等价。
LEGACY_SHAPE_FULL_CSS = "9999px"


def build_legacy_css(doc: dict, motion: dict) -> str:
    """生成 legacy 的 M3 语义变量块（保留命名，换成品牌值）。

    **深浅两套**：legacy 用 `html[data-page-theme="dark"]` 切换。
    """
    colors = doc["colors"]
    dims = doc["dimensionsDp"]
    metrics = doc.get("dockMetrics", {})

    def pick(token: str, mode: str) -> str:
        if token not in colors:
            raise KeyError("JSON colors 段没有 token `%s`" % token)
        return css_color(colors[token][mode])

    def pick_size(token: str) -> str:
        if token not in dims:
            raise KeyError("JSON dimensionsDp 段没有 token `%s`" % token)
        return css_size(dims[token])

    # HTML 变量名 → JSON token 名（COLOR_MAP 的方向）
    def brand_value(html_name: str, mode: str) -> str:
        if html_name not in COLOR_MAP:
            raise KeyError("COLOR_MAP 里没有 `%s`" % html_name)
        return pick(COLOR_MAP[html_name], mode)

    out: list[str] = []
    w = out.append
    w("/* ---- M3 语义变量 → Z-Note 品牌 token（保留 M3 命名）----")
    w("   D60：主操作与高亮统一用 --primary（青）；--zn-action（琥珀）是 token 别名，当前零引用。 */")
    w(":root{")
    for legacy_name, html_name in LEGACY_COLOR_MAP.items():
        w("  %s:%s;" % (legacy_name, brand_value(html_name, "light")))
    for legacy_name, value in LEGACY_KEEP.items():
        w("  %s:%s;" % (legacy_name, value))
    for legacy_name, token in LEGACY_SIZE_MAP.items():
        w("  %s:%s;" % (legacy_name, pick_size(token)))
    for legacy_name, token in LEGACY_SHAPE_MAP.items():
        if legacy_name == "--shape-full":
            w("  %s:%s;" % (legacy_name, LEGACY_SHAPE_FULL_CSS))
        else:
            w("  %s:%s;" % (legacy_name, pick_size(token)))
    # 动效（来自 design-motion.json）
    for css_name, ref in motion.get("cssVariables", {}).items():
        if css_name.startswith("$"):
            continue
        if ref.startswith("durationMs."):
            w("  %s:%s;" % (legacy_name_for_motion(css_name), resolve_motion(motion, ref)))
        elif ref.startswith("easing."):
            w("  %s:%s;" % (legacy_name_for_motion(css_name), resolve_motion(motion, ref)))
    # ---- 同时产出 --zn-* 变量（悬浮药丸底栏等新组件直接用 brand token）----
    w("")
    w("  /* ---- --zn-* 品牌 token（与 architecture.html 同源）---- */")
    for html_name, token in COLOR_MAP.items():
        w("  --zn-%s:%s;" % (html_name, pick(token, "light")))
    for html_name, token in SIZE_MAP.items():
        w("  --zn-%s:%s;" % (html_name, pick_size(token)))
    for html_name, token in DOCK_SIZE_MAP.items():
        # ⚠️ token 变量一律存**基准值**（不乘 scale）——
        #    缩放发生在使用点（dock CSS 的 calc）与 dock path 的 JS 里，
        #    与 architecture.html 的做法一致；否则 JS 读变量拿到 calc 表达式、parseFloat 得 NaN。
        w("  --zn-%s:%s;" % (html_name, pick_size(token)))
    w("  --zn-dock-tab-icon-stroke:%s;" % metrics["tabIconStroke"])
    w("  --zn-dock-tab-icon-stroke-active:%s;" % metrics["tabIconStrokeActive"])
    w("  --zn-dock-tab-label-spacing:%s;" % metrics["tabLabelSpacing"])
    w("  --zn-dock-fab-icon-stroke:%s;" % metrics["fabIconStroke"])
    # ---- legacy 私有变量（**必须保留** —— 设备框尺寸靠它们）----
    w("")
    w("  /* ---- 设备框（legacy 私有，不属于产品 token）---- */")
    w("  --dev-w:412px; --dev-h:880px; --dev-scale:.82;")
    # 屏宽缩放系数：与 architecture.html / Android Dock.kt 的 dockScale() 同源
    w("  --zn-screen-scale:1;")
    # 系统字体倍率（只放大字号，不放大间距）—— 评审台可切档
    w("  --zn-fs-scale:1;")
    # 安全区基准取 safeArea 的第一档（由 JSON 顺序决定，当前是 none）
    resp = doc.get("responsive") or {}
    safe = resp.get("safeArea") or {}
    if safe:
        first = next(iter(safe.values()))
        w("  --zn-safe-top:%dpx;" % int(first["top"]))
        w("  --zn-safe-bottom:%dpx;" % int(first["bottom"]))
    w("}")
    w("")
    # ---- 响应式：4 档模拟屏宽（值来自 design-tokens.json · responsive.breakpoints）----
    # `--dev-w` = 目标逻辑宽 + 外壳边框（7px × 2）；`--dev-h` 按 412:880 等比，
    # 这样切档只改尺寸、不改长宽比（否则评审看到的布局比例是假的）。
    # ⚠️ 不要用 @media 按浏览器视口判断 —— 视口宽 ≠ 手机逻辑宽，评审台会误触发。
    bps = resp.get("breakpoints") or {}
    if bps:
        base_w = float(resp.get("baseWidthDp", 412))
        s_min = float(resp.get("scaleMin", 0.86))
        s_max = float(resp.get("scaleMax", 1.12))
        ref_h = 880.0
        for bp_name, bp_w in bps.items():
            sc = min(max(float(bp_w) / base_w, s_min), s_max)
            w(
                'html[data-screen="%s"]{--dev-w:%dpx;--dev-h:%dpx;--zn-screen-scale:%s}'
                % (bp_name, int(bp_w) + 14, round(float(bp_w) * ref_h / base_w), repr(sc))
            )
    # ---- 安全区档位（状态栏顶 + 手势条底）----
    # 这些值与 Android 侧 statusBarsPadding()/navigationBarsPadding() 取到的真实 insets 同量级，
    # 用来让评审看见「刘海机型上内容被顶掉」这类问题。
    for safe_name, sv in (safe or {}).items():
        w(
            'html[data-safe="%s"]{--zn-safe-top:%dpx;--zn-safe-bottom:%dpx}'
            % (safe_name, int(sv["top"]), int(sv["bottom"]))
        )
    # ---- 系统字体倍率档位（只放大字号，不动间距 —— em 体系做不到，用 calc(px * scale)）----
    fs_cfg = resp.get("fontScale") or {}
    for lvl in fs_cfg.get("levels", []):
        w('html[data-font="fs%d"]{--zn-fs-scale:%s}' % (round(float(lvl) * 100), lvl))
    w("")
    w('html[data-theme="dark"]{')
    for legacy_name, html_name in LEGACY_COLOR_MAP.items():
        w("  %s:%s;" % (legacy_name, brand_value(html_name, "dark")))
    w("")
    w("  /* ---- --zn-* 品牌 token（深色）---- */")
    for html_name, token in COLOR_MAP.items():
        w("  --zn-%s:%s;" % (html_name, pick(token, "dark")))
    w("}")
    return "\n".join(out)


def legacy_name_for_motion(css_name: str) -> str:
    """`--zn-dur-sm` → `--dur-sm`（legacy 用自己的命名）。"""
    return css_name.replace("--zn-", "--")


LEGACY = os.path.join(ROOT, "prototype", "legacy", "index.html")
LEGACY_BEGIN = "/* @generated:legacy-tokens */"
LEGACY_END = "/* @end @generated:legacy-tokens */"

# legacy 的悬浮药丸底栏 —— 从 architecture.html **提取**（不手抄）
# ⚠️ CSS 与 HTML 必须用**不同**的标记 —— 同一标记会让 CSS 块被匹配进
#    JS 的模板字符串里 → JS 语法错误 → 整个脚本不执行。
LEGACY_DOCK_CSS_BEGIN = "/* @generated:legacy-dock-css */"
LEGACY_DOCK_CSS_END = "/* @end @generated:legacy-dock-css */"
LEGACY_DOCK_HTML_BEGIN = "/* @generated:legacy-dock-html */"
LEGACY_DOCK_HTML_END = "/* @end @generated:legacy-dock-html */"


def extract_dock_icons() -> dict:
    """从 architecture.html 提取 dock 的图标 path。

    **为什么提取而不是手抄** —— 手抄的 path 会与定案漂移（V2.36 就出过
    「图标画错」的真机反馈）。提取 = 单一数据源。
    """
    with io.open(HTML, encoding="utf-8") as f:
        s = f.read()

    start = s.find('class="docktabs"')
    if start < 0:
        raise ValueError("architecture.html 里找不到 docktabs")
    block = s[start:start + 2000]

    # 4 个 tab 的图标（每个 tab 有 1~2 条 path）
    icons = re.findall(
        r'<svg viewBox="0 0 24 24">([\s\S]*?)</svg>\s*([^<]*)</a>',
        block,
    )
    # 中央 FAB 的加号
    fab_start = block.find('class="dockfab"')
    fab_block = block[fab_start:fab_start + 600] if fab_start >= 0 else ""
    fab_paths = re.findall(r'<path d="([^"]*)"', fab_block)

    result = {
        "tabs": [
            {
                "paths": re.findall(r'<path d="([^"]*)"', svg),
                "label": label.strip(),
            }
            for svg, label in icons
        ],
        "fab": fab_paths,
    }
    if len(result["tabs"]) < 4:
        raise ValueError(
            "从 architecture.html 只提取到 %d 个 tab 图标（应至少 4 个）"
            % len(result["tabs"])
        )
    if not result["fab"]:
        raise ValueError("从 architecture.html 没提取到 FAB 图标")
    return result


def build_legacy_dock_css(doc: dict) -> str:
    """legacy 悬浮药丸底栏的 CSS（几何全部走 token 变量）。"""
    dims = doc["dimensionsDp"]

    def d(name: str) -> float:
        return float(dims[name])

    out: list[str] = []
    w = out.append
    w("/* ---- 悬浮药丸底栏（Z-Note 方案 A 定案）----")
    w("   几何取自 design-tokens.json 的 Dock.* 段，与 architecture.html 同源。")
    w("   四格 tab（今日/待整理/全部/我的）+ 中央记录键。 */")
    w(".zndock{")
    w("  position:absolute;left:var(--zn-dock-side-margin);right:var(--zn-dock-side-margin);")
    w("  bottom:var(--zn-dock-bottom-margin);height:var(--zn-dock-height);z-index:9;")
    w("  pointer-events:none;")
    w("}")
    # ---- 底栏渐隐遮罩（D58 起 **不渲染**）----
    # 历史：白幕渐变（用户「像白纱」）→ D52 只模糊不铺色 → D53/D54 调范围与强度
    #       → **D58 用户明确「不要模糊效果了」→ 整层关掉**。
    # 关掉后的行为：滚动内容直接到药丸边缘（无过渡）。留白仍由
    #   `.screen:has(> .zndock) .body{padding-bottom: …+40px+…}` 保证，滚到底时最后一行不被遮。
    # ⚠️ 若要恢复「渐隐」而不是模糊：**不要**用 backdrop-filter（用户已否决），
    #    改用极淡的 `linear-gradient` 白幕，并接受「白纱」这个已知缺点（D52 的原始问题）。
    # ⚠️ 本段在 @generated:legacy-dock-css 区间，必须改这里再重新生成（D54 实测过）。
    w(".zndock__fade{display:none}")
    # ============================================================
    # 方案 B · 通栏底栏（`?v=tabbar`）—— 更 iOS
    # ============================================================
    # vision：「底部导航是屏幕内部悬浮的白色圆角块，视觉上像一个浮层工具条。
    #        若目标明确是 iOS，建议改为：通栏底栏 / 顶部细分割线或背景模糊。」
    #
    # 与悬浮药丸版的差异：
    #   ① **通栏贴底**（left/right = 0，去掉侧边距）
    #   ② **顶部 1px 细线**（iOS Tab Bar 的分隔线），不再用圆角+投影
    #   ③ **中央键不再上探** —— 变成底栏内的第 3 项（与 iOS 的居中 tab 一致）
    #   ④ 渐隐遮罩随之失效（内容在底栏下方滚动，被底栏盖住是正常的）
    w("/* ---- 方案 B：通栏底栏（?v=tabbar）---- */")
    w("html[data-v=\"tabbar\"] .zndock{")
    w("  left:0!important;right:0!important;bottom:0!important;")
    w("  height:calc(var(--zn-dock-height) + var(--zn-safe-bottom, 0px))!important;")
    # ⚠️ 玻璃版 `html[data-glass] .zndock` 的 background / backdrop-filter 带 !important，
    #   且**写在这段之后** → 同优先级后者胜 → 必须这里也带 !important 才能覆盖。
    # D58：模糊去掉（用户「不要模糊效果了」）→ 从 .86 半透明提到 .96，避免内容清晰透上来
    w("  background:rgba(250,248,243,.96)!important;")
    w("  border-top:1px solid rgba(18,18,24,.10)!important;")
    w("  box-shadow:none!important;")
    w("}")
    # ⚠️ **必须放在基础规则之后**（同优先级时后者胜）——
    #   基础 `.zndock__pill{...}` / `.zndock__fade{...}` 写在这段**后面**，
    #   会把 display:none 覆盖掉 → 通栏版仍显示药丸轮廓 + 渐隐。
    #   → 用 `!important` 强制生效。
    w("html[data-v=\"tabbar\"] .zndock__pill{display:none!important}")  # 通栏不需要药丸轮廓
    w("html[data-v=\"tabbar\"] .zndock__fade{display:none!important}")   # 通栏不需要渐隐（内容被盖住是正常的）
    w("html[data-v=\"tabbar\"] .zndock__tabs{")
    w("  padding:0 var(--zn-dock-tab-padding);")
    w("  padding-bottom:var(--zn-safe-bottom, 0px);")
    w("  height:calc(var(--zn-dock-height) + var(--zn-safe-bottom, 0px));")
    w("}")
    # 中央键：不再上探，改成底栏内的第 3 项（iOS 居中 tab）
    # ⚠️ **不保留「黑色大圆」**（vision：「黑色加号稍显厚重，与上方柔和的纸张风格不完全统一」）
    #   → 改成**与 tab 同体系的玻璃圆钮**（品牌青描边 + 透明底），
    #     只比 tab 图标略大一点 → 「结构像 iOS，中心也只是个 tab」。
    w("html[data-v=\"tabbar\"] .zndock__fab{")
    w("  position:relative;left:auto;top:auto;")
    w("  width:calc(var(--zn-dock-fab-diameter) * .52);")
    w("  height:calc(var(--zn-dock-fab-diameter) * .52);")
    w("  margin:0 auto;flex:0 0 auto;")
    w("  background:rgba(14,107,126,.10)!important;")
    w("  border:1px solid rgba(14,107,126,.34);")
    w("  color:#0E6B7E!important;")
    w("  box-shadow:none;")
    w("}")
    w(".zndock__pill{position:absolute;inset:0;width:100%;height:100%;overflow:visible;z-index:1;")
    w("  filter:drop-shadow(0 10px 22px rgba(0,0,0,.30));}")
    w(".zndock__tabs{position:absolute;inset:0;display:flex;align-items:center;z-index:2;")
    w("  padding:0 var(--zn-dock-tab-padding);pointer-events:auto;}")
    w(".zndock__tabs a{flex:1;display:flex;flex-direction:column;align-items:center;gap:3px;")
    w("  color:var(--zn-text-2);text-decoration:none;")
    w("  font-size:var(--zn-dock-tab-label-size);letter-spacing:var(--zn-dock-tab-label-spacing);}")
    w(".zndock__tabs a.on{color:var(--zn-accent);}")
    w(".zndock__tabs a svg{width:var(--zn-dock-tab-icon-size);height:var(--zn-dock-tab-icon-size);")
    w("  fill:none;stroke:currentColor;stroke-width:var(--zn-dock-tab-icon-stroke);")
    w("  stroke-linecap:round;stroke-linejoin:round;}")
    w(".zndock__tabs a.on svg{stroke-width:var(--zn-dock-tab-icon-stroke-active);}")
    w(".zndock__tabs a.on::after{content:\"\";width:var(--zn-dock-tab-dot-size);")
    w("  height:var(--zn-dock-tab-dot-size);border-radius:50%;background:var(--zn-accent);margin-top:1px;}")
    w(".zndock__gap{flex:none;width:calc(var(--zn-dock-notch-half-width) * 2 * var(--zn-screen-scale));}")
    w(".zndock__fab{")
    # 可缩放项在**使用点**乘 --zn-screen-scale（与 architecture.html 的 .dockfab 同构）：
    # 药丸高/离底/tab 图标/文字不缩，FAB 直径与上探随屏宽缩 —— 见 JSON responsive.$what_*。
    w("  position:absolute;left:50%;top:calc(-1 * var(--zn-dock-fab-lift) * var(--zn-screen-scale));")
    w("  width:calc(var(--zn-dock-fab-diameter) * var(--zn-screen-scale));")
    w("  height:calc(var(--zn-dock-fab-diameter) * var(--zn-screen-scale));")
    w("  margin-left:calc(-1 * var(--zn-dock-fab-diameter) * var(--zn-screen-scale) / 2);border-radius:50%;")
    w("  display:flex;align-items:center;justify-content:center;cursor:pointer;pointer-events:auto;")
    w("  z-index:3;")
    # D57 · 中央添加入口也进玻璃体系（原来只有「深色实心 + inset 顶边」，
    #        与卡片的受光/反光不在一个光学体系）。
    #   手法与卡片 `--zn-face` 同源：顶缘受光 → 表面反光（100deg，矮元素上才看得见）→ 主面。
    #   ⚠️ 受光边用 **background 层**而不是 inset 阴影：inset 在圆角处会被裁成方角（D49）。
    w("  background:")
    # ✅ 2026-11-20 定案（用户指定「底栏回退到这个状态」）：圆钮 = **纯渐变 + 1px 内受光**，与 HEAD 一致。
    #    D57 加的 100deg 表面反光 / 180deg 顶部柔光已随本次回退移除（它们在圆上成了顶部一条亮带）。
    w("    linear-gradient(180deg,var(--zn-dock-fab-top),var(--zn-dock-fab-bottom));")
    w("  color:var(--zn-dock-fab-ink);")
    w("  box-shadow:0 6px 16px var(--zn-dock-fab-shadow),inset 0 1px 0 var(--zn-dock-fab-inner);")
    w("}")
    w(".zndock__fab svg{width:var(--zn-dock-fab-icon-size);height:var(--zn-dock-fab-icon-size);")
    w("  fill:none;stroke:currentColor;stroke-width:var(--zn-dock-fab-icon-stroke);stroke-linecap:round;}")
    return "\n".join(out)


def build_legacy_dock_html(doc: dict) -> str:
    """legacy 悬浮药丸底栏的 HTML（图标从 architecture 提取）。"""
    icons = extract_dock_icons()
    dims = doc["dimensionsDp"]
    side = float(dims["Dock.sideMargin"])
    content_w = CANVAS_WIDTH_DP - 2 * CANVAS_BORDER_DP
    pill_w = content_w - 2 * side
    path = dock_svg_path(
        pill_w,
        float(dims["Dock.height"]),
        float(dims["Dock.pillRadius"]),
        float(dims["Dock.notchHalfWidth"]),
        float(dims["Dock.notchDepth"]),
    )
    viewbox = dock_viewbox(pill_w, float(dims["Dock.height"]))

    # 4 个 tab 分 2+2（中间是凹口）
    tabs = icons["tabs"]
    if len(tabs) < 4:
        raise ValueError("dock tab 图标不足 4 个")

    def tab_svg(t):
        paths = "".join(
            '<path d="%s"/>' % p for p in t["paths"]
        )
        return '<svg viewBox="0 0 24 24">%s</svg>' % paths

    out: list[str] = []
    w = out.append
    w('<div class="zndock">')
    # ⚠️ **底栏渐隐遮罩**（2026-11-18 加）——
    #   浮层底栏的固有代价：滚动过程中，内容会从底栏下方**穿过**。
    #   正解不是把 padding 留得更大（那只是让「滚到底时」不压住），
    #   而是给底栏下方加一道**渐隐** → 内容自然溶进底栏，不产生「被截断」的硬冲突。
    #   ✅ 与 architecture.html 的 `.dockfade` 同源（那里一直有，legacy 漏了）。
    w('  <div class="zndock__fade"></div>')
    w('  <svg class="zndock__pill" viewBox="%s">' % viewbox)
    w('    <path d="%s" style="fill:var(--zn-dock-fill);stroke:var(--zn-dock-line)" stroke-width="1"/>' % path)
    w("  </svg>")
    w('  <div class="zndock__tabs">')
    w('    <a href="#/today">%s今日</a>' % tab_svg(tabs[0]))
    w('    <a href="#/tidy">%s待整理</a>' % tab_svg(tabs[1]))
    w('    <div class="zndock__gap"></div>')
    w('    <a href="#/view">%s全部</a>' % tab_svg(tabs[2]))
    w('    <a href="#/settings">%s我的</a>' % tab_svg(tabs[3]))
    w("  </div>")
    # ⚠️ **方案 C（`?v=sheet`）下中央键走「半屏记一条」** ——
    #   architecture 的定案稿里，中央键唤起的是**半屏捕获面板**
    #   （衬线标题 + 副标题 + 输入区 + 保存），不是全屏捕获页。
    #   → 用一个全局标记让 JS 决定去哪儿（CSS 管不了点击行为）。
    w('  <div class="zndock__fab" onclick="(window.__znFabClick ? window.__znFabClick() : (location.hash=\'#/capture\'))">')
    w('    <svg viewBox="0 0 24 24">%s</svg>' % "".join(
        '<path d="%s"/>' % p for p in icons["fab"]))
    w("  </div>")
    w("</div>")
    return "\n".join(out)


def gen_legacy(doc: dict, motion: dict) -> str:
    """把 legacy 的 M3 语义变量块替换成生成物。

    **替换范围**：`:root{...}` 里的语义色 + 间距 + 动效变量，
    以及紧随其后的 `html[data-theme="dark"]{...}` 覆盖块。
    其他内容（组件样式、HTML 结构）**一律不动**。
    """
    with io.open(LEGACY, encoding="utf-8") as f:
        src = f.read()

    # ---- 定位 :root 块 ----
    m = re.search(r":root\{", src)
    if not m:
        raise SystemExit("在 %s 里找不到 :root 块" % LEGACY)
    start = m.start()
    depth = 0
    end = None
    for j in range(m.end() - 1, len(src)):
        if src[j] == "{":
            depth += 1
        elif src[j] == "}":
            depth -= 1
            if depth == 0:
                end = j + 1
                break
    if end is None:
        raise SystemExit(":root 块未闭合")

    # ---- 定位紧随其后的 dark 块 ----
    tail = src[end:]
    dm = re.search(r'html\[data-theme="dark"\]\s*\{', tail)
    dark_start = dark_end = None
    if dm:
        dark_start = end + dm.start()
        d = 0
        for j in range(end + dm.end() - 1, len(src)):
            if src[j] == "{":
                d += 1
            elif src[j] == "}":
                d -= 1
                if d == 0:
                    dark_end = j + 1
                    break

    block = build_legacy_css(doc, motion)

    # 生成物带标记，便于幂等替换
    marked = "%s\n%s%s" % (LEGACY_BEGIN, block, LEGACY_END)

    if LEGACY_BEGIN in src and LEGACY_END in src:
        # 已有标记 → 整体替换标记区间
        new_src = re.sub(
            re.escape(LEGACY_BEGIN) + r".*?" + re.escape(LEGACY_END),
            lambda _: marked,
            src,
            flags=re.S,
        )
    else:
        # 首次接管 → 替换 :root 块
        new_src = src[:start] + marked + src[end:]

    # ---- 删掉**生成区间之外**所有遗留的 `html[data-theme="dark"]` 块 ----
    #
    # legacy 原本有**两个** dark 块：产品屏语义色 + 遗留的 M3 紫。
    # 生成区间里已有正确的一份 → 区间外的那份必须删掉，否则产品屏会残留紫。
    # ⚠️ `data-page-theme="light"` 才是**评审台外壳**的主题 → 不动。
    gen_b = new_src.find(LEGACY_BEGIN)
    gen_e = new_src.find(LEGACY_END) + len(LEGACY_END)
    head, tail = new_src[:gen_e], new_src[gen_e:]
    tail = re.sub(
        r'html\[data-theme="dark"\]\s*\{[^}]*\}',
        "",
        tail,
        flags=re.S,
    )
    new_src = head + tail

    if os.environ.get("ZN_DEBUG"):
        print("[debug] legacy dark 块残留: %d" % len(re.findall(
            r'html\[data-theme="dark"\]\s*\{[^}]*\}', new_src)))

    # ---- 悬浮药丸底栏：CSS + HTML ----
    dock_css = build_legacy_dock_css(doc)
    dock_html = build_legacy_dock_html(doc)

    # CSS 插到 `</style>` 之前（**独立标记**，不能与 HTML 共用）
    if LEGACY_DOCK_CSS_BEGIN in new_src and LEGACY_DOCK_CSS_END in new_src:
        new_src = re.sub(
            re.escape(LEGACY_DOCK_CSS_BEGIN) + r".*?" + re.escape(LEGACY_DOCK_CSS_END),
            lambda _: "%s\n%s%s" % (
                LEGACY_DOCK_CSS_BEGIN, dock_css, LEGACY_DOCK_CSS_END),
            new_src,
            flags=re.S,
        )
    else:
        idx = new_src.rfind("</style>")
        if idx < 0:
            raise SystemExit("在 %s 里找不到 </style>" % LEGACY)
        new_src = (
            new_src[:idx]
            + "%s\n%s%s\n" % (
                LEGACY_DOCK_CSS_BEGIN, dock_css, LEGACY_DOCK_CSS_END)
            + new_src[idx:]
        )

    # HTML 挂到 JS 常量里（渲染时插入 .screen）
    if LEGACY_DOCK_HTML_BEGIN in new_src and LEGACY_DOCK_HTML_END in new_src:
        new_src = re.sub(
            re.escape(LEGACY_DOCK_HTML_BEGIN) + r".*?" + re.escape(LEGACY_DOCK_HTML_END),
            lambda _: "%s\nconst ZN_DOCK_HTML = `%s`;\n%s" % (
                LEGACY_DOCK_HTML_BEGIN,
                dock_html.replace("`", "\\`"),
                LEGACY_DOCK_HTML_END),
            new_src,
            flags=re.S,
        )
    else:
        # 首次 → 定义一个 JS 常量，插到 render() 之前
        const_js = (
            "%s\nconst ZN_DOCK_HTML = `%s`;\n%s\n"
        ) % (
            LEGACY_DOCK_HTML_BEGIN,
            dock_html.replace("`", "\\`"),
            LEGACY_DOCK_HTML_END,
        )
        idx = new_src.find("function render(){")
        if idx < 0:
            raise SystemExit("在 %s 里找不到 render() 函数" % LEGACY)
        new_src = new_src[:idx] + const_js + new_src[idx:]

    # 渲染时插入 dock（底部常驻的一级页才显示）
    anchor = 'screen.innerHTML = fn(parts);'
    # ⚠️ 守卫要用**实际插入的代码片段**做特征 —— 早前用 `"ZN_DOCK_HTML +"` 判断，
    #    而实际插入的是 `ZN_DOCK_HTML);` → 守卫失效 → 每次运行都重复插入。
    dock_insert = "screen.insertAdjacentHTML('beforeend', ZN_DOCK_HTML);"
    if anchor in new_src and dock_insert not in new_src:
        new_src = new_src.replace(
            anchor,
            anchor + "\n  /* 悬浮药丸底栏（Z-Note 方案 A）：底栏 4 个 tab 是一级，全屏页不显示 */\n"
            "  if(TOP_LEVEL[norm]){ %s }" % dock_insert,
            1,
        )
    # TOP_LEVEL 常量 —— **由生成器接管**（在 dock HTML 标记块内），
    # 否则改了一处忘了另一处 → 底栏在某屏消失。
    #
    # ⚠️ **D43（2026-11-19）**：底栏一级页是 **今日 / 待整理 / 全部 / 我的** 四格，
    #    **没有 `home`** —— `#/home` 已归一成 `#/today`（渲染今日，编号 S01），
    #    底栏「今日」唯一高亮。生成器模板里残留的 `home:1` 是 D43 之前的写法，
    #    每次跑生成器都会把 `home` 塞回 TOP_LEVEL → **生成器不幂等**，
    #    且 `#/home` 会变成第二个一级页（底栏四格高亮表里没有它 → 该格全灰）。
    top_level_const = (
        "/* 底栏一级页（悬浮药丸底栏只在这些页显示）—— D38 导航定案 */\n"
        "const TOP_LEVEL = {today:1,tidy:1,view:1,settings:1};\n"
    )
    # 从旧位置移除（若存在）
    new_src = re.sub(
        r"/\* 底栏一级页（悬浮药丸底栏只在这些页显示）—— D38 导航定案 \*/\n"
        r"const TOP_LEVEL = \{[^}]*\};\n",
        "",
        new_src,
    )
    # 插到 ZN_DOCK_HTML 之前
    if "const TOP_LEVEL" not in new_src:
        idx = new_src.find("const ZN_DOCK_HTML")
        if idx >= 0:
            new_src = new_src[:idx] + top_level_const + new_src[idx:]

    # ---- dock 药丸 path 的 JS 移植版（切屏宽时实时重算）----
    # SVG 的 `d` 属性不支持 CSS 变量 → 药丸 path 必须是 JS 算出来的，
    # 否则切到 360/430 时 path 仍按 412 画，凹口与圆角被拉伸变形。
    # 与 architecture.html 用完全同一份 DOCK_PATH_JS（门禁断言两者同源）。
    LEGACY_DOCK_JS_BEGIN = "/* @generated:legacy-dock-path-js */"
    LEGACY_DOCK_JS_END = "/* @end @generated:legacy-dock-path-js */"
    js_block = "%s\n%s%s" % (LEGACY_DOCK_JS_BEGIN, DOCK_PATH_JS, LEGACY_DOCK_JS_END)
    if LEGACY_DOCK_JS_BEGIN in new_src and LEGACY_DOCK_JS_END in new_src:
        new_src = re.sub(
            re.escape(LEGACY_DOCK_JS_BEGIN) + r".*?" + re.escape(LEGACY_DOCK_JS_END) + r"\n?",
            "",
            new_src,
            flags=re.S,
        )
    # ⚠️ 必须插在 <script> **标签内部** —— 放标签外会变成裸文本、浏览器不执行
    js_idx = new_src.find("<script>")
    if js_idx < 0:
        raise SystemExit("在 %s 里找不到 <script>" % LEGACY)
    js_idx += len("<script>")
    new_src = new_src[:js_idx] + "\n" + js_block + new_src[js_idx:]

    with io.open(LEGACY, "w", encoding="utf-8", newline="\n") as f:
        f.write(new_src)

    assert "导航" in new_src or "Z-Note" in new_src, "legacy 内容异常"
    return marked


def build_legacy_dark_css(doc: dict) -> str:
    """legacy 的深色覆盖块（单独生成，供正则替换用）。"""
    colors = doc["colors"]
    out: list[str] = []
    w = out.append
    w('html[data-theme="dark"]{\n')
    for legacy_name, html_name in LEGACY_COLOR_MAP.items():
        token = COLOR_MAP[html_name]
        w("  %s:%s;\n" % (legacy_name, css_color(colors[token]["dark"])))
    w("}")
    return "".join(out)


def resolve_motion(motion: dict, ref: str) -> str:
    if ref.startswith("durationMs."):
        key = ref.split(".", 1)[1]
        return "%dms" % int(motion["durationMs"][key])
    if ref.startswith("easing."):
        key = ref.split(".", 1)[1]
        pts = motion["easing"][key]
        return "cubic-bezier(%s)" % ",".join("%g" % float(p) for p in pts)
    raise KeyError("未知的 motion 引用 `%s`" % ref)


def main() -> None:
    with open(TOKENS, encoding="utf-8") as f:
        doc = json.load(f)
    with open(MOTION, encoding="utf-8") as f:
        motion = json.load(f)

    with open(HTML, encoding="utf-8") as f:
        html = f.read()

    block = build_css(doc, motion)
    svg_defn, svg_ref = build_dock_svg(doc)

    if BEGIN in html and END in html:
        # 已有标记区间 → 原地替换（幂等）
        new_html = re.sub(
            re.escape(BEGIN) + r".*?" + re.escape(END),
            lambda _: block,
            html,
            flags=re.S,
        )
        action = "替换"
    else:
        # 首次生成 → 插到 <style> 之后
        idx = html.index("<style>") + len("<style>")
        new_html = html[:idx] + "\n" + block + "\n" + html[idx:]
        action = "插入"

    # ---- dock 药丸 SVG ----
    # 策略：**第 1 处 = 定义块（标记 + path）+ <svg> 外壳**，其余 = <use> 引用。
    #   - 标记唯一 → 门禁能区分「区间内/外」
    #   - path 只有一份 → 5 处药丸必然同形
    #
    # ⚠️ **匹配必须把「标记区块」与「<svg> 外壳」分开**：
    #    若用 `SVG_BEGIN.*?SVG_END` 去匹配含 SVG 外壳的整块，二次运行时
    #    标记区块会被吞 → 标记数量漂移 → 幂等性破坏（实测踩过）。
    svg_pattern = re.compile(
        r'<svg class="dock__svg"[\s\S]*?</svg>',
        re.IGNORECASE,
    )
    matches = list(svg_pattern.finditer(new_html))
    if not matches:
        raise SystemExit(
            "在 %s 里找不到 dock__svg —— 既没有 @generated:dock-path 标记，"
            "也没有旧的手写 SVG，无法接管" % HTML
        )

    # 先把**旧的标记区块**（path 定义）摘出来删掉 —— 它们不含 <svg>，
    # 与上面的 SVG 匹配不重叠，删除是安全的。
    new_html = re.sub(
        re.escape(SVG_BEGIN) + r".*?" + re.escape(SVG_END),
        "",
        new_html,
        flags=re.S,
    )
    # 删除后位置会变 → 重新匹配
    matches = list(svg_pattern.finditer(new_html))
    if not matches:
        raise SystemExit("清理旧标记后找不到 dock__svg")

    pieces: list[str] = []
    last = 0
    for idx, m in enumerate(matches):
        pieces.append(new_html[last:m.start()])
        if idx == 0:
            # 第一处：定义块（标记 + path）+ <svg> 外壳
            pieces.append(svg_defn + svg_ref)
        else:
            pieces.append(svg_ref)
        last = m.end()
    pieces.append(new_html[last:])
    new_html = "".join(pieces)
    svg_action = "接管 %d 处（第 1 处为定义，其余为 <use> 引用）" % len(matches)

    # ---- dock path 的 JS 移植版（供屏宽切换时实时重算）----
    # ⚠️ 必须在「无变化就返回」**之前**处理 —— 否则位置放错时无法自愈。
    js_marker = "/* @generated:dock-path-js */"
    js_end_marker = "/* @end @generated:dock-path-js */"
    js_block = "%s\n%s%s" % (js_marker, DOCK_PATH_JS, js_end_marker)

    # 先把**旧位置**的 JS 块整段移除（不管它在 script 内还是外）
    if js_marker in new_html and js_end_marker in new_html:
        new_html = re.sub(
            re.escape(js_marker) + r".*?" + re.escape(js_end_marker) + r"\n?",
            "",
            new_html,
            flags=re.S,
        )

    # 再插到第一个 <script> **标签内部的开头**
    # ⚠️ 不能插在 `<script>` 之前 —— 那段 JS 会变成裸文本，浏览器不执行。
    # ⚠️ 前后**不要额外加换行** —— 每次运行都会多出一个空行 → 幂等性破坏。
    idx = new_html.index("<script>") + len("<script>")
    new_html = new_html[:idx] + js_block + new_html[idx:]

    arch_changed = new_html != html
    if arch_changed:
        with open(HTML, "w", encoding="utf-8", newline="\n") as f:
            f.write(new_html)

    n_color = len(COLOR_MAP)
    n_size = len(SIZE_MAP) + len(DOCK_SIZE_MAP)
    if arch_changed:
        print(
            "生成 %s：CSS %s（颜色 %d 个 × 深浅 2 套 + 尺寸 %d 个 + Dock 度量 %d 个）；"
            "dock SVG %s"
            % (
                HTML,
                action,
                n_color,
                n_size,
                len(doc.get("dockMetrics", {})),
                svg_action,
            )
        )
    else:
        print("生成 %s：无变化（已是最新）" % HTML)

    # ---- legacy 原型（26 屏）：M3 语义变量 → 品牌 token ----
    try:
        gen_legacy(doc, motion)
        print(
            "生成 %s：M3 语义变量 %d 个 → 品牌 token（保留 M3 命名）+ 间距 %d 个 + 动效 %d 个"
            % (
                LEGACY,
                len(LEGACY_COLOR_MAP),
                len(LEGACY_SIZE_MAP),
                len(motion.get("cssVariables", {})),
            )
        )
    except SystemExit as e:
        print("跳过 legacy：%s" % e)


if __name__ == "__main__":
    main()
