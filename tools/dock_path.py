"""从 `docs/design-tokens.json` 生成 dock 药丸的 SVG path（并输出 JS 移植版）。

**为什么需要它**
-------------
`prototype/architecture.html` 里的 dock SVG 曾是**手写的绝对坐标 path**：

```
viewBox="0 0 400 80"  preserveAspectRatio="none"
d="M24,0 H151 C166,0 180,38 200,38 C220,38 234,0 249,0 H376 A24,24 ..."
```

那份 path 是**老稿残留**（`archive/design-2026-11/direction-approved.md` 记：
「药丸 400×80 / 圆角 24 / 凹槽 151→249 深 38」），与当前 token 体系
（药丸高 68dp / 凹口深 32dp / 圆角 24dp 切角胶囊）**不一致**，且：

1. `preserveAspectRatio="none"` + viewBox 400×80 → 实际渲染 364×68 时
   **scaleX(0.91) ≠ scaleY(0.85)** → **圆角被非等比拉扁**（形状畸变）。
2. 改一边不会变红 —— `tokens.rs` 里原本没有任何 SVG path 断言。

本模块按 token 参数**重新生成** path，并**输出 JS 移植版**
（`DOCK_PATH_JS`）—— 因为 HTML 要在**切换模拟屏宽**时实时重算 path
（凹口/圆角随 `--zn-screen-scale` 缩放，而 SVG 的 `d` 属性不支持 CSS 变量）。

**JS 与 Python 必须逐字同构** —— 门禁 `html_dock_path_与_token_几何一致`
会断言 HTML 里的 JS 版本产出的 path 与 Python 生成器一致。
"""

# 药丸几何（全部来自 design-tokens.json 的 dimensionsDp.Dock.*）
#
# 凹口控制点比例：与 Kotlin `theme/Dock.kt` 的 `dockPath()` 现有系数一致
# （老 path `C166,0 180,38 200,38` 反推：凹口半宽 49，控制点偏移 15 / 20
#   → 15/49 ≈ 0.306、20/49 ≈ 0.408）。
NOTCH_CTRL_1 = 0.306
NOTCH_CTRL_2 = 0.408


def _n(v: float) -> str:
    """数字格式化：整数不带小数点，否则两位小数。"""
    return str(int(v)) if abs(v - round(v)) < 1e-6 else ("%.2f" % v)


def dock_svg_path(width: float, height: float, radius: float,
                  notch_half: float, notch_depth: float) -> str:
    """生成切角胶囊 + 马鞍凹口的 SVG path。

    与 Kotlin `theme/Dock.kt` 的 `dockPath()` **同构**：
    - 凹口两端用**三次贝塞尔 S 曲线**，接点切线水平 → 不会出现尖角
    - 凹口深度 < 球底深度时，多出的部分被圆形按钮盖住 → 不露背景月牙
    """
    r = min(radius, height / 2.0)
    cx = width / 2.0
    c1 = notch_half * NOTCH_CTRL_1
    c2 = notch_half * NOTCH_CTRL_2

    return " ".join([
        "M%s,0" % _n(r),
        "H%s" % _n(cx - notch_half),
        "C%s,0 %s,%s %s,%s" % (
            _n(cx - notch_half + c1), _n(cx - c2), _n(notch_depth), _n(cx), _n(notch_depth),
        ),
        "C%s,%s %s,0 %s,0" % (
            _n(cx + c2), _n(notch_depth), _n(cx + notch_half - c1), _n(cx + notch_half),
        ),
        "H%s" % _n(width - r),
        "A%s,%s 0 0 1 %s,%s" % (_n(r), _n(r), _n(width), _n(r)),
        "V%s" % _n(height - r),
        "A%s,%s 0 0 1 %s,%s" % (_n(r), _n(r), _n(width - r), _n(height)),
        "H%s" % _n(r),
        "A%s,%s 0 0 1 0,%s" % (_n(r), _n(r), _n(height - r)),
        "V%s" % _n(r),
        "A%s,%s 0 0 1 %s,0" % (_n(r), _n(r), _n(r)),
        "Z",
    ])


def dock_viewbox(width: float, height: float) -> str:
    """viewBox —— 与实际像素 1:1（等比，不拉伸）。"""
    return "0 0 %s %s" % (_n(width), _n(height))


# ---------------------------------------------------------------------------
# JS 移植版 —— HTML 里用它按模拟屏宽实时重算 path
# ---------------------------------------------------------------------------

DOCK_PATH_JS = """/* dock 药丸 path 生成（与 tools/dock_path.py **逐字同构**）
   —— 门禁 html_dock_path_与_token_几何一致 会断言两者一致。 */
const DOCK_PATH = {
  ctrl1: %(ctrl1)s,
  ctrl2: %(ctrl2)s,
  fmt(v){
    return Math.abs(v - Math.round(v)) < 1e-6 ? String(Math.round(v)) : v.toFixed(2);
  },
  build(width, height, radius, notchHalf, notchDepth){
    const r = Math.min(radius, height / 2);
    const cx = width / 2;
    const c1 = notchHalf * this.ctrl1;
    const c2 = notchHalf * this.ctrl2;
    const f = this.fmt;
    return [
      `M${f(r)},0`,
      `H${f(cx - notchHalf)}`,
      `C${f(cx - notchHalf + c1)},0 ${f(cx - c2)},${f(notchDepth)} ${f(cx)},${f(notchDepth)}`,
      `C${f(cx + c2)},${f(notchDepth)} ${f(cx + notchHalf - c1)},0 ${f(cx + notchHalf)},0`,
      `H${f(width - r)}`,
      `A${f(r)},${f(r)} 0 0 1 ${f(width)},${f(r)}`,
      `V${f(height - r)}`,
      `A${f(r)},${f(r)} 0 0 1 ${f(width - r)},${f(height)}`,
      `H${f(r)}`,
      `A${f(r)},${f(r)} 0 0 1 0,${f(height - r)}`,
      `V${f(r)}`,
      `A${f(r)},${f(r)} 0 0 1 ${f(r)},0`,
      `Z`,
    ].join(' ');
  }
};
""" % {
    "ctrl1": NOTCH_CTRL_1,
    "ctrl2": NOTCH_CTRL_2,
}


if __name__ == "__main__":
    # 自检：68dp 高、切角胶囊、圆角 24、凹口半宽 42、深 32、药丸宽 364
    print(dock_svg_path(364, 68, 24, 42, 32))
    print(dock_viewbox(364, 68))
