"""从 `docs/design-tokens.json` 生成 `theme/Color.kt`。

**为什么需要它**：`docs/design-tokens.json` 是跨端唯一数据源，而 Kotlin 侧要落地
134 个颜色常量（67 个 token × 深浅两套）。手抄必然漂移，而 `core-cli/tests/tokens.rs`
的断言会直接变红 —— 所以改 token 的正确顺序是：**改 JSON → 跑本脚本 → 跑 cargo test**。

**用法**（仓库根目录）：

```
python tools/gen_color_kt.py
```

**字节序**：JSON 用 CSS 惯例 `#RRGGBBAA`（alpha 在后，便于直接导出 CSS 变量）；
Compose 用 `Color(0xAARRGGBB)`（alpha 在前）。本脚本负责换序。
"""

import json
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOKENS = os.path.join(ROOT, "docs", "design-tokens.json")
OUT = os.path.join(
    ROOT, "android", "app", "src", "main", "java", "app", "znote", "theme", "Color.kt"
)

GROUP_DOC = {
    "Brand": "品牌色板",
    "Surface": "表面",
    "Text": "文字",
    "Glass": "玻璃材质",
    "Fill": "弱化填充层",
    "Edge": "边缘 / 描边",
    "Dot": "状态点",
    "Rail": "时间线轨",
    "Dock": "底部悬浮栏",
    "Overlay": "浮层 / 弹层",
    "Input": "输入面",
    "Shadow": "投影",
}


def base_name(key: str) -> str:
    """'Brand.Amber' -> 'BrandAmber'"""
    return key.replace(".", "")


def field_name(key: str) -> str:
    """'Brand.Amber' -> 'brandAmber'"""
    s = base_name(key)
    return s[0].lower() + s[1:]


def lit(css_hex: str) -> str:
    """'#E8B87AFF' (RRGGBBAA) -> 'Color(0xFFE8B87A)' (AARRGGBB)"""
    h = css_hex.lstrip("#").upper()
    if len(h) != 8:
        raise ValueError("颜色应为 8 位 #RRGGBBAA，实际 %s" % css_hex)
    return "Color(0x%s%s)" % (h[6:8], h[0:6])


def main() -> None:
    with open(TOKENS, encoding="utf-8") as f:
        doc = json.load(f)
    colors = doc["colors"]

    lines: list[str] = []
    w = lines.append

    w("package app.znote.theme")
    w("")
    w("import androidx.compose.runtime.Immutable")
    w("import androidx.compose.ui.graphics.Color")
    w("")
    w("/**")
    w(" * 固定色板 —— **D35：放弃 Material You 动态取色**。")
    w(" *")
    w(" * 每个 token 都有**深浅两套值**：浅色版不是反色，约一半 token 语义方向翻转")
    w(" * （亮边 -> 暗边、白填充 -> 暗填充、强调色整体加深）—— 详见")
    w(" * `docs/DESIGN-decisions.md` D35.5。")
    w(" *")
    w(" * **本文件由 `tools/gen_color_kt.py` 从 `docs/design-tokens.json` 生成**")
    w(" * （跨端唯一数据源）。改色值请改 JSON 后重新生成，**不要手改这里**；")
    w(" * `core-cli/tests/tokens.rs` 会断言两处一致。")
    w(" *")
    w(" * 命名规则：`Brand.Amber` -> 深色 `BrandAmber` / 浅色 `BrandAmberLight`。")
    w(" */")
    w("object ZNoteColor {")

    last_group = None
    for key, pair in colors.items():
        group = key.split(".")[0]
        if group != last_group:
            if last_group is not None:
                w("")
            w("    // ---- %s ----" % GROUP_DOC.get(group, group))
            last_group = group
        w("    /** %s · 深色形态。 */" % key)
        w("    val %s = %s" % (base_name(key), lit(pair["dark"])))
        w("    /** %s · 浅色形态。 */" % key)
        w("    val %s = %s" % (base_name(key) + "Light", lit(pair["light"])))

    w("}")
    w("")
    w("/**")
    w(" * 当前主题下的语义色板 —— 全部 token 的运行时投影。")
    w(" *")
    w(" * 组件层**只读 palette**，不直接引用 `ZNoteColor` —— 这样深浅两套自动切换，")
    w(" * 且不存在「某个组件忘了用浅色值」的漏洞。")
    w(" *")
    w(" * 字段名 = token 名去掉点号后首字母小写（`Brand.Amber` -> `brandAmber`）。")
    w(" */")
    w("@Immutable")
    w("data class ZNotePalette(")
    fields = [field_name(k) for k in colors]
    for fname in fields:
        w("    val %s: Color," % fname)
    w(")")
    w("")

    for pal_name, suffix, label in (
        ("DarkPalette", "", "深色形态（默认）"),
        ("LightPalette", "Light", "浅色形态"),
    ):
        w("/** %s —— 全部 %d 个 token 的取值。 */" % (label, len(fields)))
        w("val %s = ZNotePalette(" % pal_name)
        for key in colors:
            w("    %s = ZNoteColor.%s%s," % (field_name(key), base_name(key), suffix))
        w(")")
        w("")

    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines))

    print(
        "生成 %s：%d 个 token × 2 套 = %d 个常量，palette %d 个字段"
        % (OUT, len(colors), len(colors) * 2, len(fields))
    )


if __name__ == "__main__":
    main()
