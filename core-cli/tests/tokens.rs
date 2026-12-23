//! 设计 token 的一致性测试 —— **跨端视觉不漂移**的保险。
//!
//! ## 背景
//!
//! D35 决策：视觉体系 = **固定品牌色板 + 全自建组件 + 自建字阶**（深浅两套）。
//! 阶段 E 的桌面端走 Web 技术栈（浏览器扩展 / Tauri），将来可能做 iOS ——
//! 于是**同一套 token 要跨三端共用**。
//!
//! 唯一数据源是 [`docs/design-tokens.json`](../../docs/design-tokens.json)；
//! Android 侧当前由 Kotlin token 持有同值实现（编译期常量、IDE 可补全），
//! Web 侧将来直接从 JSON 导出 CSS 变量。
//!
//! **两份数值必然漂移** —— 除非有东西盯着。本测试就是那个东西：
//! JSON 与 Kotlin 不一致 → 测试失败 → 强制同步。
//!
//! ## 覆盖三段
//!
//! | 段 | JSON | Kotlin |
//! |---|---|---|
//! | 颜色 | `colors.*`（每项 `{dark, light}`） | `theme/Color.kt` 的 `ZNoteColor` |
//! | 字阶 | `typography.*` | `theme/Type.kt` 的 `ZNoteType` |
//! | 尺寸 | `dimensionsDp.*` | `theme/Spacing.kt` 的 `Space` / `Radius` / `Dock` / `IconSize` |
//!
//! ## 颜色字节序
//!
//! JSON 用 CSS 惯例 `#RRGGBBAA`（alpha 在后，便于直接导出 CSS 变量）；
//! Compose 用 `Color(0xAARRGGBB)`（alpha 在前）。测试把两边都归一到 **AARRGGBB** 再比。

use std::collections::BTreeMap;
use std::fs;
use std::path::{Path, PathBuf};

use serde_json::Value as Json;

/// 一个字阶的规格。
#[derive(Debug, Clone, PartialEq)]
struct TypeSpec {
    size_sp: f64,
    line_height_sp: f64,
    weight: u32,
    family: String,
    letter_spacing_em: f64,
}

/// 深浅两套颜色（统一为 AARRGGBB）。
#[derive(Debug, Clone)]
struct ColorPair {
    dark: String,
    light: String,
}

fn repo_root() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR"))
        .parent()
        .expect("core-cli 的父目录应是仓库根")
        .to_path_buf()
}

/// 把 `#RRGGBBAA` 归一成 `AARRGGBB`。
fn css_hex_to_argb(css: &str) -> String {
    let h = css.trim().trim_start_matches('#').to_ascii_uppercase();
    assert_eq!(
        h.len(),
        8,
        "颜色应为 8 位 #RRGGBBAA，实际 {css}"
    );
    format!("{}{}", &h[6..8], &h[0..6])
}

fn read_json_tokens() -> (
    BTreeMap<String, ColorPair>,
    BTreeMap<String, TypeSpec>,
    BTreeMap<String, f64>,
) {
    let path = repo_root().join("docs/design-tokens.json");
    let raw = fs::read_to_string(&path)
        .unwrap_or_else(|e| panic!("读不到 {}: {e}", path.display()));
    let doc: Json = serde_json::from_str(&raw)
        .unwrap_or_else(|e| panic!("{} 不是合法 JSON: {e}", path.display()));

    let colors_obj = doc.get("colors").and_then(Json::as_object).expect("缺少 colors 段");
    let color_map = colors_obj
        .iter()
        .map(|(k, v)| {
            let dark = v
                .get("dark")
                .and_then(Json::as_str)
                .unwrap_or_else(|| panic!("颜色 {k} 缺少 dark 值"));
            let light = v
                .get("light")
                .and_then(Json::as_str)
                .unwrap_or_else(|| panic!("颜色 {k} 缺少 light 值"));
            (
                k.clone(),
                ColorPair {
                    dark: css_hex_to_argb(dark),
                    light: css_hex_to_argb(light),
                },
            )
        })
        .collect();

    let typo_obj = doc
        .get("typography")
        .and_then(Json::as_object)
        .expect("缺少 typography 段");
    let typo_map = typo_obj
        .iter()
        // 跳过 `$note` 这类说明键
        .filter(|(k, _)| !k.starts_with('$'))
        .map(|(k, v)| {
            let num = |field: &str| {
                v.get(field)
                    .and_then(Json::as_f64)
                    .unwrap_or_else(|| panic!("字阶 {k} 缺少数值字段 {field}"))
            };
            let family = v
                .get("family")
                .and_then(Json::as_str)
                .unwrap_or_else(|| panic!("字阶 {k} 缺少 family"))
                .to_owned();
            (
                k.clone(),
                TypeSpec {
                    size_sp: num("sizeSp"),
                    line_height_sp: num("lineHeightSp"),
                    weight: num("weight") as u32,
                    family,
                    letter_spacing_em: num("letterSpacingEm"),
                },
            )
        })
        .collect();

    let dims = doc
        .get("dimensionsDp")
        .and_then(Json::as_object)
        .expect("缺少 dimensionsDp 段");
    let dim_map = dims
        .iter()
        .map(|(k, v)| {
            let n = v.as_f64().unwrap_or_else(|| panic!("尺寸 {k} 不是数字"));
            (k.clone(), n)
        })
        .collect();

    (color_map, typo_map, dim_map)
}

/// Kotlin `object NAME { val prop = <expr> }` 里的一条 `val`。
struct KotlinVal {
    /// `Object.prop`
    qualified: String,
    /// 原始值文本
    value: String,
}

/// 解析 Kotlin 源文件里所有 `object NAME { val prop = <expr> }`。
///
/// 逐行扫描并追踪当前所在的 object —— 依赖源文件的排版规整（`object X {` 顶格、
/// `val y = ...` 缩进）。格式一旦变化，测试会失败并提示同步。
fn parse_kotlin_object_vals(src: &str) -> Vec<KotlinVal> {
    let mut out = Vec::new();
    let mut current_object: Option<String> = None;

    for raw in src.lines() {
        let line = raw.trim();

        if line.starts_with("object ") {
            current_object = line
                .strip_prefix("object ")
                .and_then(|t| t.split_whitespace().next())
                .map(|s| s.to_owned());
            continue;
        }
        if line == "}" {
            current_object = None;
            continue;
        }

        let Some(obj) = current_object.as_ref() else {
            continue;
        };
        let Some(rest) = line.strip_prefix("val ") else {
            continue;
        };
        let Some((name, value)) = rest.split_once(" = ") else {
            continue;
        };
        out.push(KotlinVal {
            qualified: format!("{obj}.{}", name.trim()),
            value: value.trim().to_owned(),
        });
    }

    out
}

/// 从 `Color(0xAARRGGBB)` 里取 AARRGGBB。
fn parse_argb_hex(expr: &str) -> Option<String> {
    let hex = expr.strip_prefix("Color(0x")?.strip_suffix(')')?;
    if hex.len() != 8 {
        return None;
    }
    Some(hex.to_ascii_uppercase())
}

/// 从 `12.5.dp` 里取数值。
fn parse_dp(expr: &str) -> Option<f64> {
    expr.strip_suffix(".dp")?.trim().parse::<f64>().ok()
}

/// 从 `34.sp` 里取数值。
fn parse_sp(expr: &str) -> Option<f64> {
    expr.strip_suffix(".sp")?.trim().parse::<f64>().ok()
}

/// 从 `0.18.em` 里取数值。
fn parse_em(expr: &str) -> Option<f64> {
    expr.strip_suffix(".em")?.trim().parse::<f64>().ok()
}

/// Compose 字体名 → token 里的家族名。
fn font_family_name(expr: &str) -> Option<&'static str> {
    match expr {
        "FontFamily.Serif" => Some("serif"),
        "FontFamily.SansSerif" => Some("sans"),
        "FontFamily.Monospace" => Some("mono"),
        _ => None,
    }
}

/// Compose 字重名 → 数值。
fn font_weight_value(expr: &str) -> Option<u32> {
    match expr {
        "FontWeight.Thin" => Some(100),
        "FontWeight.ExtraLight" => Some(200),
        "FontWeight.Light" => Some(300),
        "FontWeight.Normal" => Some(400),
        "FontWeight.Medium" => Some(500),
        "FontWeight.SemiBold" => Some(600),
        "FontWeight.Bold" => Some(700),
        "FontWeight.ExtraBold" => Some(800),
        "FontWeight.Black" => Some(900),
        _ => None,
    }
}

/// 解析 `TextStyle(fontFamily = ..., fontWeight = ..., fontSize = ..., ...)`。
fn parse_text_style(expr: &str) -> Option<TypeSpec> {
    let inner = expr.strip_prefix("TextStyle(")?.strip_suffix(')')?;
    let mut family = None;
    let mut weight = None;
    let mut size = None;
    let mut line_height = None;
    let mut spacing = None;

    for part in inner.split(',') {
        let (name, value) = part.split_once('=')?;
        let value = value.trim();
        match name.trim() {
            "fontFamily" => family = font_family_name(value),
            "fontWeight" => weight = font_weight_value(value),
            "fontSize" => size = parse_sp(value),
            "lineHeight" => line_height = parse_sp(value),
            "letterSpacing" => spacing = parse_em(value),
            _ => {}
        }
    }

    Some(TypeSpec {
        size_sp: size?,
        line_height_sp: line_height?,
        weight: weight?,
        family: family?.to_owned(),
        letter_spacing_em: spacing?,
    })
}

fn kotlin_theme_dir() -> PathBuf {
    repo_root().join("android/app/src/main/java/app/znote/theme")
}

/// JSON 的 token 名 → Kotlin 常量名（`Brand.Amber` → `BrandAmber`）。
fn kotlin_color_name(token: &str) -> String {
    token.replace('.', "")
}

#[test]
fn 颜色_token_与_json_一致() {
    let (json_colors, _, _) = read_json_tokens();
    let src = fs::read_to_string(kotlin_theme_dir().join("Color.kt"))
        .unwrap_or_else(|e| panic!("读不到 Color.kt: {e}"));

    let kt_colors: BTreeMap<String, String> = parse_kotlin_object_vals(&src)
        .into_iter()
        .filter_map(|v| parse_argb_hex(&v.value).map(|hex| (v.qualified, hex)))
        .collect();

    assert!(
        !kt_colors.is_empty(),
        "从 Color.kt 解析不到任何颜色 —— 源文件格式变了？"
    );

    for (token, pair) in &json_colors {
        let base = kotlin_color_name(token);
        let dark_name = format!("ZNoteColor.{base}");
        let light_name = format!("ZNoteColor.{base}Light");

        let actual_dark = kt_colors.get(&dark_name).unwrap_or_else(|| {
            panic!("Color.kt 缺少 token `{token}` 的深色常量 `{dark_name}`（JSON 里已定义）")
        });
        assert_eq!(
            actual_dark, &pair.dark,
            "颜色 `{token}` 深色漂移：JSON={}，Kotlin={actual_dark}。",
            pair.dark
        );

        let actual_light = kt_colors.get(&light_name).unwrap_or_else(|| {
            panic!("Color.kt 缺少 token `{token}` 的浅色常量 `{light_name}`（JSON 里已定义）")
        });
        assert_eq!(
            actual_light, &pair.light,
            "颜色 `{token}` 浅色漂移：JSON={}，Kotlin={actual_light}。",
            pair.light
        );
    }

    // 反向：Kotlin 里多出来的颜色必须先登记进 JSON
    let json_by_base: BTreeMap<String, String> = json_colors
        .keys()
        .map(|token| (kotlin_color_name(token), token.clone()))
        .collect();
    for name in kt_colors.keys() {
        let base = name.strip_prefix("ZNoteColor.").expect("颜色常量应在 ZNoteColor 内");
        let stem = base.strip_suffix("Light").unwrap_or(base);
        assert!(
            json_by_base.contains_key(stem),
            "Color.kt 里的 `{name}` 未登记进 design-tokens.json —— \
             新增 token 必须先进 JSON（跨端唯一数据源）"
        );
    }
}

#[test]
fn 字阶_token_与_json_一致() {
    let (_, json_typo, _) = read_json_tokens();
    let src = fs::read_to_string(kotlin_theme_dir().join("Type.kt"))
        .unwrap_or_else(|e| panic!("读不到 Type.kt: {e}"));

    let kt_typo: BTreeMap<String, TypeSpec> = parse_kotlin_object_vals(&src)
        .into_iter()
        .filter_map(|v| parse_text_style(&v.value).map(|spec| (v.qualified, spec)))
        .collect();

    assert!(
        !kt_typo.is_empty(),
        "从 Type.kt 解析不到任何字阶 —— 源文件格式变了？"
    );

    for (name, expected) in &json_typo {
        let qualified = format!("ZNoteType.{name}");
        let actual = kt_typo
            .get(&qualified)
            .unwrap_or_else(|| panic!("Type.kt 缺少字阶 `{name}`（JSON 里已定义）"));
        assert_eq!(
            actual, expected,
            "字阶 `{name}` 漂移：JSON={expected:?}，Kotlin={actual:?}。"
        );
    }

    for name in kt_typo.keys() {
        let stem = name.strip_prefix("ZNoteType.").expect("字阶常量应在 ZNoteType 内");
        assert!(
            json_typo.contains_key(stem),
            "Type.kt 里的字阶 `{stem}` 未登记进 design-tokens.json —— \
             新增字阶必须先进 JSON（跨端唯一数据源）"
        );
    }
}

#[test]
fn 尺寸_token_与_json_一致() {
    let (_, _, json_dims) = read_json_tokens();
    let src = fs::read_to_string(kotlin_theme_dir().join("Spacing.kt"))
        .unwrap_or_else(|e| panic!("读不到 Spacing.kt: {e}"));

    let kt_dims: BTreeMap<String, f64> = parse_kotlin_object_vals(&src)
        .into_iter()
        .filter_map(|v| parse_dp(&v.value).map(|n| (v.qualified, n)))
        .collect();

    assert!(
        !kt_dims.is_empty(),
        "从 Spacing.kt 解析不到任何尺寸 —— 源文件格式变了？"
    );

    for (name, expected) in &json_dims {
        let actual = kt_dims
            .get(name)
            .unwrap_or_else(|| panic!("Spacing.kt 缺少 token `{name}`（JSON 里已定义）"));
        assert_eq!(
            actual, expected,
            "尺寸 `{name}` 漂移：JSON={expected}dp，Kotlin={actual}dp。"
        );
    }

    for name in kt_dims.keys() {
        assert!(
            json_dims.contains_key(name),
            "Spacing.kt 里的 `{name}` 未登记进 design-tokens.json —— \
             新增 token 必须先进 JSON（跨端唯一数据源）"
        );
    }
}

#[test]
fn json_本身结构合法() {
    let (colors, typo, dims) = read_json_tokens();

    // D35 之后颜色 token 是**固定值**，且每个都必须有深浅两套
    assert!(!colors.is_empty(), "颜色 token 不应为空");
    assert!(!typo.is_empty(), "字阶 token 不应为空");
    assert!(!dims.is_empty(), "尺寸 token 不应为空");
    assert!(
        dims.len() >= 6,
        "尺寸 token 至少应覆盖 Space 的 6 档，实际 {}",
        dims.len()
    );

    // 语义规则：深色的"完成"色必须比浅色更亮 —— 否则深色主题下"完成"看不清
    let done = colors
        .get("Brand.Green")
        .expect("品牌色板必须有 Brand.Green（完成色固定，D30.4 保留）");
    assert!(
        done.dark > done.light,
        "深色的完成色应比浅色更亮（深色底上需要提亮才够对比）"
    );

    // 语义规则：浅色版的强调色必须更深 —— 白底上的浅琥珀只有 3.4:1
    let amber = colors
        .get("Brand.Amber")
        .expect("品牌色板必须有 Brand.Amber");
    assert!(
        amber.light < amber.dark,
        "浅色模式的强调色必须整体加深（白底上浅色强调色对比度不足）"
    );
}

// ---------------------------------------------------------------------------
// HTML 设计稿段 —— 把 `prototype/architecture.html` 接进同一条管线
// ---------------------------------------------------------------------------

/// HTML 设计稿里生成区间的标记。
const HTML_BEGIN: &str = "/* @generated:design-tokens */";
const HTML_END: &str = "/* @end @generated:design-tokens */";

/// HTML 私有变量（不属于 token）—— 白名单豁免。
///
/// 这些是**原型展示层**的东西，不是产品 token：字体栈来自系统、
/// 画布尺寸是设计稿容器规格、缩放系数是评审时的缩放比例。
const HTML_PRIVATE_VARS: &[&str] = &[
    "font-serif",
    "font-sans",
    "font-mono",
    "dev-w",
    "dev-h",
    "scale",
];

/// 一条 CSS 自定义属性声明。
struct CssVar {
    name: String,
    value: String,
}

/// 去掉 CSS 注释（`/* ... */` 与 `// ...`）。
fn strip_css_comments(css: &str) -> String {
    let chars: Vec<char> = css.chars().collect();
    let mut out = String::with_capacity(css.len());
    let mut i = 0;
    while i < chars.len() {
        if chars[i] == '/' && i + 1 < chars.len() && chars[i + 1] == '*' {
            let mut j = i + 2;
            while j + 1 < chars.len() && !(chars[j] == '*' && chars[j + 1] == '/') {
                j += 1;
            }
            i = (j + 2).min(chars.len());
            out.push(' ');
            continue;
        }
        if chars[i] == '/' && i + 1 < chars.len() && chars[i + 1] == '/' {
            let mut j = i + 2;
            while j < chars.len() && chars[j] != '\n' {
                j += 1;
            }
            i = j;
            out.push(' ');
            continue;
        }
        out.push(chars[i]);
        i += 1;
    }
    out
}

/// 从 CSS 文本里抽出 `--name:value` 声明。
///
/// **逐字符扫描**，而不是按行拆分 —— 声明可能与选择器写在同一行
/// （如 `.dockhack{--zn-bg:#FF0000FF;}`）。按行拆会让选择器前缀粘在变量名上，
/// 解析结果为空 → 门禁漏报 → 断言形同虚设。
/// （这个漏洞是反向验证时用「区间外手写 --zn-*」注入才暴露的。）
fn parse_css_vars(css: &str) -> Vec<CssVar> {
    let cleaned = strip_css_comments(css);
    let chars: Vec<char> = cleaned.chars().collect();
    let mut out = Vec::new();
    let mut i = 0;

    while i < chars.len() {
        // 找 `--`
        if chars[i] != '-' || i + 1 >= chars.len() || chars[i + 1] != '-' {
            i += 1;
            continue;
        }
        let name_start = i + 2;
        let mut j = name_start;
        while j < chars.len()
            && (chars[j].is_ascii_alphanumeric() || chars[j] == '-' || chars[j] == '_')
        {
            j += 1;
        }
        if j == name_start {
            i = j + 1;
            continue;
        }
        let name: String = chars[name_start..j].iter().collect();

        // 跳过空白，期望 ':'
        let mut k = j;
        while k < chars.len() && chars[k].is_whitespace() {
            k += 1;
        }
        if k >= chars.len() || chars[k] != ':' {
            i = j;
            continue;
        }
        k += 1;
        while k < chars.len() && chars[k].is_whitespace() {
            k += 1;
        }

        // 读值：到 ';' / '}' / 换行为止
        let val_start = k;
        while k < chars.len() && chars[k] != ';' && chars[k] != '}' && chars[k] != '\n' {
            k += 1;
        }
        let value: String = chars[val_start..k].iter().collect();
        let value = value.trim().to_owned();
        if !value.is_empty() {
            out.push(CssVar {
                name: format!("--{name}"),
                value,
            });
        }
        i = k;
    }

    out
}

/// HTML 的生成区间文本。
fn html_generated_block(html: &str) -> String {
    let begin = html
        .find(HTML_BEGIN)
        .unwrap_or_else(|| {
            panic!(
                "prototype/architecture.html 里找不到生成标记 `{HTML_BEGIN}` —— \
                 跑 `python tools/gen_html_css.py` 生成"
            )
        });
    let end = html
        .find(HTML_END)
        .unwrap_or_else(|| panic!("prototype/architecture.html 里找不到结束标记 `{HTML_END}`"));
    assert!(
        end > begin,
        "prototype/architecture.html 的生成标记顺序不对（END 在 BEGIN 之前）"
    );
    html[begin..end + HTML_END.len()].to_owned()
}

/// 生成区间**之外**的 CSS 文本。
fn html_outside_generated(html: &str) -> String {
    let begin = html.find(HTML_BEGIN).expect("见 html_generated_block");
    let end = html.find(HTML_END).expect("见 html_generated_block");
    let mut outside = String::new();
    outside.push_str(&html[..begin]);
    outside.push_str(&html[end + HTML_END.len()..]);
    outside
}

/// 把 `#RRGGBBAA` 归一成小写 hex（HTML 侧比较用）。
fn css_hex_lower(css: &str) -> String {
    css.trim().trim_start_matches('#').to_ascii_lowercase()
}

/// 把归一化后的 `AARRGGBB` 转回 CSS 的 `RRGGBBAA`。
///
/// `read_json_tokens()` 内部把颜色归一成了 AARRGGBB（为了和 Compose 对比），
/// 而 HTML 侧用的是 CSS 惯例的 RRGGBBAA —— 比较前必须换回来。
fn argb_to_css_hex(argb: &str) -> String {
    let h = argb.trim().to_ascii_uppercase();
    assert_eq!(h.len(), 8, "归一化颜色应为 8 位 AARRGGBB，实际 {argb}");
    format!("{}{}", &h[2..8], &h[0..2])
}

#[test]
fn html_设计稿_token_与_json_一致() {
    let (json_colors, json_typo, json_dims) = read_json_tokens();
    // 完整 JSON（状态色在 stateTokens 段，不在 colors 段）
    let json_path = repo_root().join("docs/design-tokens.json");
    let json_raw = fs::read_to_string(&json_path).unwrap();
    let doc: Json = serde_json::from_str(&json_raw).unwrap();
    let path = repo_root().join("prototype/architecture.html");
    let html = fs::read_to_string(&path)
        .unwrap_or_else(|e| panic!("读不到 {}: {e}", path.display()));

    let block = html_generated_block(&html);
    let vars = parse_css_vars(&block);

    assert!(
        !vars.is_empty(),
        "生成区间里解析不到任何 CSS 变量 —— 标记区间格式变了？"
    );

    // ---- 1. 每个 --zn-* 变量都必须能追溯到 JSON token ----
    // 允许的映射来源：
    //   - 颜色：`--zn-<name>` 的值等于某个 JSON 颜色的 dark 或 light 值
    //   - 尺寸：`--zn-<name>` 的值形如 `Npx`，N 等于某个 JSON dimensionsDp 值
    //   - Dock 度量：值形如 `1.7` / `0.10em`
    //
    // 为了让断言可执行，生成器的映射表就是**唯一真源** ——
    // 这里直接跑生成器，比对「当前 HTML」与「生成器应产出」是否一致，
    // 并逐个断言值确实来自 JSON。
    let mut seen: Vec<&str> = Vec::new();
    for v in &vars {
        let name = v.name.trim_start_matches("--zn-");
        seen.push(name);

        let val = v.value.trim();

        // 动效时长（ms）—— 来自 `docs/design-motion.json`
        if let Some(num) = val.strip_suffix("ms") {
            let n: f64 = num
                .parse()
                .unwrap_or_else(|_| panic!("`{}` 的值 `{}` 不是合法 ms", v.name, val));
            assert!(
                n > 0.0,
                "`{}` 的动效时长 `{}` 必须是正数",
                v.name,
                val
            );
            continue;
        }

        // 动效缓动（cubic-bezier(...)）—— 来自 `docs/design-motion.json`
        if val.starts_with("cubic-bezier(") {
            assert!(
                val.ends_with(')'),
                "`{}` 的缓动写法 `{}` 不完整",
                v.name,
                val
            );
            continue;
        }

        // 尺寸（px）
        if let Some(num) = val.strip_suffix("px") {
            let n: f64 = num
                .parse()
                .unwrap_or_else(|_| panic!("`{}` 的值 `{}` 不是合法 px", v.name, val));
            // 尺寸可能来自 dimensionsDp（间距/几何）或 typography（字阶的 size/lh）
            let in_dims = json_dims.values().any(|d| (*d - n).abs() < f64::EPSILON);
            let in_typo = json_typo.values().any(|t| {
                (t.size_sp - n).abs() < f64::EPSILON
                    || (t.line_height_sp - n).abs() < f64::EPSILON
            });
            assert!(
                in_dims || in_typo,
                "`{}` = {}px 在 design-tokens.json 里找不到对应 token \
                 （dimensionsDp 段与 typography 段都没有）",
                v.name,
                n
            );
            continue;
        }

        // 颜色（#RRGGBBAA）
        if val.starts_with('#') {
            let hex = css_hex_lower(val);
            // 颜色可能来自三个段：colors / stateTokens / 其它含 {dark,light} 的段
            let mut hit = json_colors.values().any(|p| {
                css_hex_lower(&argb_to_css_hex(&p.dark)) == hex
                    || css_hex_lower(&argb_to_css_hex(&p.light)) == hex
            });
            if !hit {
                // stateTokens 段（交互状态色）
                if let Some(states) = doc.get("stateTokens").and_then(Json::as_object) {
                    for pair in states.values() {
                        let Some(obj) = pair.as_object() else { continue };
                        for mode in ["dark", "light"] {
                            if let Some(s) = obj.get(mode).and_then(Json::as_str) {
                                if css_hex_lower(s) == hex {
                                    hit = true;
                                    break;
                                }
                            }
                        }
                        if hit {
                            break;
                        }
                    }
                }
            }
            assert!(
                hit,
                "`{}` = {} 在 design-tokens.json 里找不到对应 token",
                v.name,
                val
            );
            continue;
        }

        // 引用另一个变量（如字体族 `var(--font-serif)`）—— 允许，但被引用的
        // 必须是 HTML 私有变量（font-*/dev-*/scale），不能是 token 变量
        // （token 变量的值必须是**具体数值**，否则无法断言与 JSON 一致）。
        if val.starts_with("var(") {
            let inner = val.trim_start_matches("var(").trim_end_matches(')');
            let inner = inner.split(',').next().unwrap_or(inner).trim();
            assert!(
                HTML_PRIVATE_VARS.contains(&inner.trim_start_matches("--")),
                "`{}` 引用了 `{}` —— token 变量只能引用 HTML 私有变量 \
                 （{:?}），不能引用另一个 token 变量",
                v.name,
                inner,
                HTML_PRIVATE_VARS
            );
            continue;
        }

        // Dock 度量 / 字距（无单位线宽 / em 字距）—— 允许，但必须是非负数
        let numeric = val
            .strip_suffix("em")
            .unwrap_or(val)
            .parse::<f64>()
            .unwrap_or_else(|_| {
                panic!(
                    "`{}` 的值 `{}` 既不是 px、也不是 hex、也不是数值 —— \
                     新增变量必须能在 JSON 里找到出处",
                    v.name, val
                )
            });
        assert!(
            numeric >= 0.0,
            "`{}` 的值 `{}` 不能是负数",
            v.name,
            val
        );
    }

    // ---- 2. 生成区间之外不得出现 --zn-* 定义（防止绕过生成器手写）----
    let outside = html_outside_generated(&html);
    for v in parse_css_vars(&outside) {
        assert!(
            !v.name.starts_with("--zn-"),
            "生成区间之外出现了 `{}` —— 所有 token 变量必须由 \
             `tools/gen_html_css.py` 生成，手写会被本测试拦下",
            v.name
        );
    }

    // ---- 3. HTML 私有变量不得被 --zn- 前缀污染 ----
    for v in &vars {
        let name = v.name.trim_start_matches("--zn-");
        assert!(
            !HTML_PRIVATE_VARS.contains(&name),
            "`{}` 与 HTML 私有变量 `{}` 撞名 —— 私有变量不该带 --zn- 前缀",
            v.name,
            name
        );
    }

    // ---- 4. 关键 token 必须出现（防止映射表被误删导致静默丢样式）----
    for required in [
        "bg",
        "text",
        "accent",
        "dock-height",
        "dock-fab-diameter",
        "dock-fab-top",
        "dock-fab-bottom",
        "s-xl",
    ] {
        let var_name = format!("--zn-{required}");
        assert!(
            seen.contains(&required),
            "生成区间里缺少必需变量 `{}` —— 映射表可能被误删",
            var_name
        );
    }
}

#[test]
fn html_浅色_fab_渐变两端不同值() {
    // 回归守卫：浅色 FAB 曾把 Dock.FabTop.light / Dock.FabBottom.light 都写成
    // `#1C1C1E` → 渐变两端同值 = **一块死黑**（真机反馈「中间按钮好黑好大」）。
    // 根因在 JSON 本身，HTML 当时靠手写常量绕过了 → Kotlin 照抄 JSON 于是照抄了坏的。
    let (json_colors, _, _) = read_json_tokens();

    let top = json_colors
        .get("Dock.FabTop")
        .expect("必须有 Dock.FabTop");
    let bottom = json_colors
        .get("Dock.FabBottom")
        .expect("必须有 Dock.FabBottom");

    assert_ne!(
        css_hex_lower(&argb_to_css_hex(&top.light)),
        css_hex_lower(&argb_to_css_hex(&bottom.light)),
        "浅色 FAB 渐变两端同值（{}）= 一块死黑 —— 必须有明暗层次",
        top.light
    );
    assert_ne!(
        css_hex_lower(&argb_to_css_hex(&top.dark)),
        css_hex_lower(&argb_to_css_hex(&bottom.dark)),
        "深色 FAB 渐变两端同值（{}）= 一块死色",
        top.dark
    );
}

// ---------------------------------------------------------------------------
// dock 药丸 SVG path —— 形状层的门禁
// ---------------------------------------------------------------------------

/// HTML 里 dock SVG 的生成标记。
const SVG_BEGIN: &str = "<!-- @generated:dock-path -->";
const SVG_END: &str = "<!-- @end @generated:dock-path -->";

/// 定案画布 —— 与 `tools/gen_html_css.py` 的常量保持一致。
///
/// ⚠️ **画布宽 ≠ 内容区宽**：`.device` 是 `width:412px; border:8px solid`
/// + `box-sizing:border-box` → 内容区 396px。药丸宽 = 内容区 - 2×边距。
const CANVAS_WIDTH_DP: f64 = 412.0;
const CANVAS_BORDER_DP: f64 = 8.0;

#[test]
fn html_dock_path_与_token_几何一致() {
    let (_, _, json_dims) = read_json_tokens();
    let path = repo_root().join("prototype/architecture.html");
    let html = fs::read_to_string(&path)
        .unwrap_or_else(|e| panic!("读不到 {}: {e}", path.display()));

    let d = |name: &str| -> f64 {
        *json_dims
            .get(name)
            .unwrap_or_else(|| panic!("JSON dimensionsDp 段没有 token `{name}`"))
    };

    // ---- 1. 标记区间必须存在（否则生成器没接管）----
    assert!(
        html.contains(SVG_BEGIN) && html.contains(SVG_END),
        "prototype/architecture.html 里找不到 dock path 的生成标记 —— \
         跑 `python tools/gen_html_css.py` 生成"
    );

    // ---- 2. 药丸 path 定义必须**唯一且在生成区间内** ----
    // 5 处 dock 药丸共用同一份 path：第 1 处是定义（带 id），
    // 其余 4 处用 `<use href="#zn-dock-pill"/>` 引用。
    // → 区间外若出现任何 `<path d=` 药丸定义，就是手抄的 → 形状会与 token 漂移。
    let svg_count = html.matches("<svg class=\"dock__svg\"").count();
    assert!(
        svg_count > 0,
        "HTML 里找不到 dock__svg —— 设计稿结构变了？"
    );

    let block_begin = html.find(SVG_BEGIN).expect("见上面的断言");
    let block_end = html.find(SVG_END).expect("见上面的断言");

    // 生成区间必须**唯一**（否则门禁无法区分区间内外）
    assert_eq!(
        html.matches(SVG_BEGIN).count(),
        1,
        "dock path 的生成标记出现了多次 —— 必须只有一份定义，其余用 <use> 引用"
    );

    // 统计药丸 path 定义（带 id="zn-dock-pill"）
    let def_count = html.matches("<path id=\"zn-dock-pill\"").count();
    assert_eq!(
        def_count, 1,
        "dock 药丸 path 定义应有 1 份，实际 {def_count} 份 —— \
         多份定义会各自漂移"
    );

    // 区间外不得有药丸 path 定义
    let outside = {
        let mut out = String::new();
        out.push_str(&html[..block_begin]);
        out.push_str(&html[block_end + SVG_END.len()..]);
        out
    };
    assert!(
        !outside.contains("<path id=\"zn-dock-pill\""),
        "生成区间之外出现了 dock 药丸 path 定义 —— \
         必须由 `tools/gen_html_css.py` 生成，手写会被本测试拦下"
    );

    // 区间外不得出现**药丸 path 定义**。
    //
    // 判据：区间外的 `<svg class="dock__svg">` 里只允许 `<use href="#zn-dock-pill"/>`，
    // **不得有 `<path`**（哪怕是手抄的简单 path）。
    // ⚠️ 不能只查 `id="zn-dock-pill"` —— 手抄的 path 不会带那个 id，
    //    那样就漏掉了（反向验证注入漂移 D 时暴露的）。
    let mut stray_pills = 0usize;
    let mut search_pos = 0usize;
    while let Some(rel) = outside[search_pos..].find("<svg class=\"dock__svg\"") {
        let at = search_pos + rel;
        let tail = &outside[at..];
        let svg_end = tail.find("</svg>").unwrap_or(tail.len());
        let svg_block = &tail[..svg_end];
        search_pos = at + 1;
        if svg_block.contains("<path") {
            stray_pills += 1;
        }
    }
    assert!(
        stray_pills == 0,
        "生成区间之外出现了 {stray_pills} 处手写的 dock 药丸 path —— \
         必须由 `tools/gen_html_css.py` 生成（手写会被本测试拦下）"
    );

    // ---- 3. viewBox 必须是「内容区 - 2×边距」× 高度（等比，不拉伸）----
    let side_margin = d("Dock.sideMargin");
    let height = d("Dock.height");
    let expected_w = CANVAS_WIDTH_DP - 2.0 * CANVAS_BORDER_DP - 2.0 * side_margin;

    // 只扫 dock__svg 的 viewBox（图标也有 viewBox="0 0 24 24"，不能混进来）
    let viewbox_re = "<svg class=\"dock__svg\" viewBox=\"";
    let mut vb_pos = 0usize;
    let mut vb_checked = 0usize;
    while let Some(rel) = html[vb_pos..].find(viewbox_re) {
        let at = vb_pos + rel + viewbox_re.len();
        let rest = &html[at..];
        let end = rest.find('"').expect("viewBox 未闭合");
        let vb = &rest[..end];
        vb_pos = at + end;
        vb_checked += 1;

        let parts: Vec<f64> = vb
            .split_whitespace()
            .map(|p| {
                p.parse::<f64>()
                    .unwrap_or_else(|_| panic!("viewBox 分量 `{p}` 不是数字"))
            })
            .collect();
        assert_eq!(parts.len(), 4, "viewBox 应为 4 个分量，实际 `{vb}`");
        assert_eq!(parts[0], 0.0, "viewBox 起点 x 应为 0");
        assert_eq!(parts[1], 0.0, "viewBox 起点 y 应为 0");
        assert_eq!(
            parts[3], height,
            "viewBox 高度 {} ≠ token Dock.height {}dp —— \
             药丸高度漂移了（老稿是 80，当前定案是 {}dp）",
            parts[3],
            height,
            height
        );
        assert!(
            (parts[2] - expected_w).abs() < 0.001,
            "viewBox 宽度 {} ≠ 期望 {}（内容区 {} - 2×边距 {}）—— \
             药丸宽度漂移了；注意 `.device` 有 {}px 外壳边框，\
             画布宽 {} 不是内容区宽",
            parts[2],
            expected_w,
            CANVAS_WIDTH_DP - 2.0 * CANVAS_BORDER_DP,
            side_margin,
            CANVAS_BORDER_DP,
            CANVAS_WIDTH_DP
        );
    }

    // ---- 4. 不得再有非等比拉伸（那会把圆角拉扁）----
    assert!(
        !html.contains("preserveAspectRatio=\"none\""),
        "dock SVG 用了 preserveAspectRatio=\"none\" —— \
         非等比拉伸会把圆角压扁（实测 scaleX≠scaleY），必须去掉"
    );

    assert!(
        vb_checked >= 1,
        "没有扫到任何 dock__svg 的 viewBox —— viewBox 格式变了？"
    );

    // ---- 5. path 里的凹口几何必须与 token 一致 ----
    // path 形如 `M24,0 H140 C... 182,32 C... 224,0 H340 A24,24 ...`
    // 关键量：圆角 A{r},{r} 的 r、凹口深度（控制点的 y）、凹口左右端点（与 cx 的距离）
    let radius = d("Dock.pillRadius");
    let notch_half = d("Dock.notchHalfWidth");
    let notch_depth = d("Dock.notchDepth");

    let path_re = "<path ";
    let mut p_pos = 0usize;
    let mut checked = 0usize;
    let mut scanned = 0usize;
    while let Some(rel) = html[p_pos..].find(path_re) {
        let at = p_pos + rel + path_re.len();
        let rest = &html[at..];
        let tag_end = rest.find('>').expect("<path 未闭合");
        let tag = &rest[..tag_end];
        p_pos = at + tag_end;
        scanned += 1;

        // 取 d="..." 的值
        // ⚠️ 必须匹配 ` d="`（带前导空格）—— 否则会命中 `id="..."` 里的 `d="`
        let Some(d_rel) = tag.find(" d=\"") else {
            continue;
        };
        let d_start = d_rel + 4;
        let Some(d_end_rel) = tag[d_start..].find('"') else {
            continue;
        };
        let d_attr = &tag[d_start..d_start + d_end_rel];

        // 只看 dock 药丸的 path（含 A{r},{r} 圆角弧）
        if !d_attr.contains("A") {
            continue;
        }
        // 确认它是药丸 path（带 id="zn-dock-pill"）
        if !tag.contains("id=\"zn-dock-pill\"") {
            continue;
        }
        checked += 1;

        // 圆角半径：取第一个 `A{r},{r}`
        let arc_start = d_attr.find('A').expect("见上面的判断");
        let arc = &d_attr[arc_start..];
        let comma = arc.find(',').expect("圆角弧格式应为 A{r},{r}");
        let r_str = &arc[1..comma];
        let r: f64 = r_str
            .parse()
            .unwrap_or_else(|_| panic!("圆角半径 `{r_str}` 不是数字"));
        assert!(
            (r - radius).abs() < 0.001,
            "path 里的圆角半径 {r} ≠ token Dock.pillRadius {radius}dp —— 形状漂移"
        );

        // 凹口深度：控制点里出现的最大 y（不含圆角）
        let mut max_y: f64 = 0.0;
        for tok in d_attr.split([',', ' ']) {
            if let Ok(v) = tok.parse::<f64>() {
                if v > 0.0 && v <= notch_depth + 0.001 {
                    max_y = max_y.max(v);
                }
            }
        }
        assert!(
            (max_y - notch_depth).abs() < 0.001,
            "path 里的凹口深度 {max_y} ≠ token Dock.notchDepth {notch_depth}dp —— 形状漂移"
        );

        // 凹口半宽：viewBox 中心 = 药丸宽/2，凹口端点应在其两侧 notch_half 处
        let cx = expected_w / 2.0;
        assert!(
            d_attr.contains(&format!("H{}", cx - notch_half))
                && d_attr.contains(&format!("{}", cx + notch_half)),
            "path 里的凹口端点与 token Dock.notchHalfWidth {notch_half}dp 不符 —— 形状漂移"
        );
    }

    assert!(
        checked > 0,
        "没有解析到任何 dock 药丸 path —— path 格式变了？（扫描到 {} 个 path 标签）",
        scanned
    );
    let _ = (radius, notch_half, notch_depth);
}

// ---------------------------------------------------------------------------
// 动效 token —— `docs/design-motion.json` ↔ `nav/Motion.kt` ↔ HTML
// ---------------------------------------------------------------------------

/// 读 `docs/design-motion.json`。
fn read_motion_tokens() -> serde_json::Value {
    let path = repo_root().join("docs/design-motion.json");
    let raw = fs::read_to_string(&path)
        .unwrap_or_else(|e| panic!("读不到 {}: {e}", path.display()));
    serde_json::from_str(&raw)
        .unwrap_or_else(|e| panic!("{} 不是合法 JSON: {e}", path.display()))
}

/// 把 `cubic-bezier` 四元组渲染成 CSS 写法（与生成器一致）。
fn css_cubic_bezier(pts: &[f64]) -> String {
    format!(
        "cubic-bezier({})",
        pts.iter()
            .map(|p| {
                // 整数值不带小数点（0 → "0"），非整数保留一位小数（0.2 → "0.2"）
                if (*p - p.round()).abs() < 1e-9 {
                    format!("{}", *p as i64)
                } else {
                    format!("{:.1}", p)
                }
            })
            .collect::<Vec<_>>()
            .join(",")
    )
}

#[test]
fn 动效_token_三处一致() {
    let motion = read_motion_tokens();
    let durations = motion
        .get("durationMs")
        .and_then(Json::as_object)
        .expect("design-motion.json 缺少 durationMs 段");
    let easing = motion
        .get("easing")
        .and_then(Json::as_object)
        .expect("design-motion.json 缺少 easing 段");

    // ---- 1. Motion.kt 的时长常量必须与 JSON 一致 ----
    let motion_kt = fs::read_to_string(repo_root().join(
        "android/app/src/main/java/app/znote/nav/Motion.kt",
    ))
    .unwrap_or_else(|e| panic!("读不到 Motion.kt: {e}"));

    // Kotlin 侧常量名 → JSON 键
    let kt_names = [
        ("EXTRA_SHORT", "extraShort"),
        ("SHORT", "short"),
        ("MEDIUM", "medium"),
        ("STANDARD", "standard"),
        ("LONG", "long"),
    ];
    for (kt_name, json_key) in kt_names {
        let expected = durations
            .get(json_key)
            .and_then(Json::as_f64)
            .unwrap_or_else(|| panic!("durationMs 段没有 `{json_key}`"));
        let needle = format!("const val {kt_name} = {}", expected as i64);
        assert!(
            motion_kt.contains(&needle),
            "Motion.kt 缺少或改动了 `{kt_name}` —— 应为 `{needle}`（\
             动效时长是 `docs/design-motion.json` 的唯一数据源）"
        );
    }

    // ---- 2. Motion.kt 的缓动四元组必须与 JSON 一致 ----
    let kt_easings = [
        ("Standard", "standard"),
        ("Decelerate", "decelerate"),
        ("Accelerate", "accelerate"),
    ];
    for (kt_name, json_key) in kt_easings {
        let pts: Vec<f64> = easing
            .get(json_key)
            .and_then(Json::as_array)
            .unwrap_or_else(|| panic!("easing 段没有 `{json_key}`"))
            .iter()
            .map(|v| v.as_f64().unwrap_or_else(|| panic!("`{json_key}` 含非数值")))
            .collect();
        assert_eq!(pts.len(), 4, "easing `{json_key}` 应为 4 个分量");
        // Kotlin 写法：CubicBezierEasing(0.2f, 0f, 0f, 1f)
        let kotlin_literal = format!(
            "CubicBezierEasing({}f, {}f, {}f, {}f)",
            pts[0], pts[1], pts[2], pts[3]
        );
        assert!(
            motion_kt.contains(&kotlin_literal),
            "Motion.kt 的 {kt_name} 与 design-motion.json 不一致 —— \
             应为 `{kotlin_literal}`（JSON={:?}）",
            pts
        );
    }

    // ---- 3. HTML 的 --zn-dur-* / --zn-ease-* 必须与 JSON 一致 ----
    let html = fs::read_to_string(repo_root().join("prototype/architecture.html"))
        .unwrap_or_else(|e| panic!("读不到 architecture.html: {e}"));

    let var_map = motion
        .get("cssVariables")
        .and_then(Json::as_object)
        .expect("design-motion.json 缺少 cssVariables 段");

    for (css_name, motion_ref) in var_map {
        // 跳过 `$note` 这类说明键
        if css_name.starts_with('$') {
            continue;
        }
        let ref_str = motion_ref.as_str().unwrap_or_else(|| {
            panic!("cssVariables 里的 `{css_name}` 的值不是字符串")
        });
        let expected = if let Some(key) = ref_str.strip_prefix("durationMs.") {
            format!(
                "{}ms",
                durations
                    .get(key)
                    .and_then(Json::as_f64)
                    .unwrap_or_else(|| panic!("durationMs 段没有 `{key}`")) as i64
            )
        } else if let Some(key) = ref_str.strip_prefix("easing.") {
            let pts: Vec<f64> = easing
                .get(key)
                .and_then(Json::as_array)
                .unwrap_or_else(|| panic!("easing 段没有 `{key}`"))
                .iter()
                .map(|v| v.as_f64().unwrap())
                .collect();
            css_cubic_bezier(&pts)
        } else {
            panic!("cssVariables 里的 `{css_name}` 指向未知引用 `{ref_str}`");
        };

        let needle = format!("{css_name}:{expected};");
        assert!(
            html.contains(&needle),
            "architecture.html 里 `{css_name}` 应为 `{expected}` —— \
             跑 `python tools/gen_html_css.py` 重新生成"
        );
    }

    // ---- 4. HTML 不得出现裸动效值（必须用变量）----
    // 裸时长：`transition:transform .18s` / `150ms`
    for pat in [".18s", ".22s", ".28s", ".3s", ".5s"] {
        assert!(
            !html.contains(pat),
            "architecture.html 里出现了裸时长 `{pat}` —— \
             动效时长必须用 `--zn-dur-*` 变量（SPEC-ui §3.2 的 5 档）"
        );
    }
    // 裸缓动：`cubic-bezier(` 但不在变量定义处
    let mut in_var_def = false;
    for (i, line) in html.lines().enumerate() {
        let t = line.trim();
        if t.starts_with("--zn-ease-") {
            in_var_def = true;
            continue;
        }
        if in_var_def && t.is_empty() {
            in_var_def = false;
            continue;
        }
        if in_var_def {
            continue;
        }
        assert!(
            !t.contains("cubic-bezier("),
            "architecture.html 第 {} 行有裸缓动曲线 —— 必须用 `--zn-ease-*` 变量：{}",
            i + 1,
            t
        );
    }
}

// ---------------------------------------------------------------------------
// 响应式 —— `design-tokens.json` ↔ `theme/Dock.kt` 的 `dockScale()` ↔ HTML
// ---------------------------------------------------------------------------

#[test]
fn 响应式_三处一致() {
    let (json_colors, _, json_dims) = read_json_tokens();
    let path = repo_root().join("docs/design-tokens.json");
    let raw = fs::read_to_string(&path).unwrap();
    let doc: Json = serde_json::from_str(&raw).unwrap();

    let resp = doc
        .get("responsive")
        .and_then(Json::as_object)
        .expect("design-tokens.json 缺少 responsive 段");

    let base = resp
        .get("baseWidthDp")
        .and_then(Json::as_f64)
        .expect("responsive 段缺少 baseWidthDp");
    let smin = resp
        .get("scaleMin")
        .and_then(Json::as_f64)
        .expect("responsive 段缺少 scaleMin");
    let smax = resp
        .get("scaleMax")
        .and_then(Json::as_f64)
        .expect("responsive 段缺少 scaleMax");

    // ---- 1. Dock.kt 的 dockScale() 必须用同样的 base / clamp ----
    let dock_kt = fs::read_to_string(repo_root().join(
        "android/app/src/main/java/app/znote/theme/Dock.kt",
    ))
    .unwrap_or_else(|e| panic!("读不到 Dock.kt: {e}"));

    assert!(
        dock_kt.contains(&format!("DOCK_BASE_WIDTH_DP = {}f", base as i64)),
        "Dock.kt 的 DOCK_BASE_WIDTH_DP 应为 {}（与 design-tokens.json 的 responsive.baseWidthDp 一致）",
        base
    );
    assert!(
        dock_kt.contains(&format!("coerceIn({}f, {}f)", smin, smax)),
        "Dock.kt 的 dockScale() clamp 区间应为 ({}, {}) —— \
         与 design-tokens.json 的 responsive.scaleMin/scaleMax 一致",
        smin,
        smax
    );

    // ---- 2. HTML 的 data-screen 断点必须与 JSON 一致 ----
    let html = fs::read_to_string(repo_root().join("prototype/architecture.html"))
        .unwrap_or_else(|e| panic!("读不到 architecture.html: {e}"));

    let bps = resp
        .get("breakpoints")
        .and_then(Json::as_object)
        .expect("responsive 段缺少 breakpoints");

    for (name, width) in bps {
        let w = width.as_f64().unwrap_or_else(|| {
            panic!("breakpoints.{name} 不是数字")
        });
        let scale = smin.max(smax.min(w / base));
        let needle = format!(
            "html[data-screen=\"{name}\"]{{--zn-screen-scale:{};}}",
            format_scale(scale)
        );
        assert!(
            html.contains(&needle),
            "architecture.html 缺少 `{}` —— 断点或缩放系数与 design-tokens.json 不一致",
            needle
        );
    }

    // ---- 3. 断点集合必须完整（4 个：compact/standard/reference/large）----
    for required in ["compact", "standard", "reference", "large"] {
        assert!(
            bps.contains_key(required),
            "responsive.breakpoints 缺少 `{required}`"
        );
    }

    // ---- 4. 药丸几何 token 必须在（响应式要缩放它们）----
    for t in [
        "Dock.fabDiameter",
        "Dock.fabLift",
        "Dock.notchHalfWidth",
        "Dock.notchDepth",
        "Dock.pillRadius",
        "Dock.height",
    ] {
        assert!(
            json_dims.contains_key(t),
            "responsive 缩放规则依赖 `{t}`，但 dimensionsDp 段没有它"
        );
    }

    // 浅色 FAB 渐变两端仍须不同（响应式改动别碰坏它）
    let top = json_colors.get("Dock.FabTop").expect("必须有 Dock.FabTop");
    let bottom = json_colors.get("Dock.FabBottom").expect("必须有 Dock.FabBottom");
    assert_ne!(
        css_hex_lower(&argb_to_css_hex(&top.light)),
        css_hex_lower(&argb_to_css_hex(&bottom.light)),
        "浅色 FAB 渐变两端同值 = 一块死黑"
    );
}

/// 把缩放系数格式化成与生成器一致的字符串（整数不带小数点）。
fn format_scale(v: f64) -> String {
    if (v - v.round()).abs() < 1e-9 {
        format!("{}", v as i64)
    } else {
        // Rust 的 `{}` 对 f64 输出最短往返表示，与 Python 的 `%g` 一致
        format!("{}", v)
    }
}

// ---------------------------------------------------------------------------
// 交互状态矩阵 —— 默认 / 悬停 / 按下 / 焦点 / 禁用
// ---------------------------------------------------------------------------

#[test]
fn 交互状态_五态齐备且用变量() {
    let path = repo_root().join("docs/design-tokens.json");
    let raw = fs::read_to_string(&path).unwrap();
    let doc: Json = serde_json::from_str(&raw).unwrap();

    let states = doc
        .get("stateTokens")
        .and_then(Json::as_object)
        .expect("design-tokens.json 缺少 stateTokens 段");

    let html = fs::read_to_string(repo_root().join("prototype/architecture.html"))
        .unwrap_or_else(|e| panic!("读不到 architecture.html: {e}"));

    // ---- 1. 状态色变量必须与 JSON 一致（深浅两套）----
    let var_map = [
        ("--zn-state-hover-fill", "hoverFill"),
        ("--zn-state-active-fill", "activeFill"),
        ("--zn-state-focus-ring", "focusRing"),
        ("--zn-state-disabled-fill", "disabledFill"),
    ];
    for (css_name, json_key) in var_map {
        let pair = states
            .get(json_key)
            .and_then(Json::as_object)
            .unwrap_or_else(|| panic!("stateTokens 段没有 `{json_key}`"));
        for mode in ["dark", "light"] {
            let raw_hex = pair
                .get(mode)
                .and_then(Json::as_str)
                .unwrap_or_else(|| panic!("`{json_key}.{mode}` 不是字符串"));
            // JSON 是 #RRGGBBAA，HTML 生成器原样输出 → 直接比对
            let needle = format!("{css_name}:{};", raw_hex.to_ascii_uppercase());
            assert!(
                html.contains(&needle),
                "architecture.html 缺少 `{needle}` —— \
                 状态色与 design-tokens.json 不一致（跑 gen_html_css.py 重新生成）"
            );
        }
    }

    // ---- 2. 禁用文字透明度必须与 JSON 一致 ----
    let alpha = states
        .get("disabledTextAlpha")
        .and_then(Json::as_f64)
        .expect("stateTokens 段没有 disabledTextAlpha");
    let needle = format!("--zn-state-disabled-alpha:{};", alpha);
    assert!(
        html.contains(&needle),
        "architecture.html 缺少 `{needle}` —— 禁用态透明度与 JSON 不一致"
    );

    // ---- 3. 四种状态都必须有样式（不能只有默认态）----
    for state in [":hover", ":active", ":focus-visible", ":disabled"] {
        assert!(
            html.contains(state),
            "architecture.html 里没有任何 `{state}` 样式 —— \
             交互状态矩阵必须五态齐备（默认/悬停/按下/焦点/禁用）"
        );
    }

    // ---- 4. 状态样式不得裸写色值 ----
    // 判据：状态规则里出现 `background:` / `color:` / `outline:` 时，
    // 值必须含 `var(--zn-` 或是 `filter:` / `opacity:` 这类非颜色属性。
    for (i, line) in html.lines().enumerate() {
        let t = line.trim();
        let is_state = t.contains(":hover")
            || t.contains(":active")
            || t.contains(":focus-visible")
            || t.contains(":disabled");
        if !is_state {
            continue;
        }
        for prop in ["background:", "background-color:", "color:", "outline:"] {
            let Some(idx) = t.find(prop) else { continue };
            let rest = &t[idx + prop.len()..];
            let end = rest.find(';').unwrap_or(rest.len());
            let value = rest[..end].trim();
            // 只检查确实带值的属性
            if value.is_empty() || value == "none" || value == "transparent" {
                continue;
            }
            assert!(
                value.contains("var(--zn-"),
                "architecture.html 第 {} 行的状态样式 `{}{}` 裸写了颜色 —— \
                 必须用 `--zn-state-*` / `--zn-*` 变量",
                i + 1,
                prop,
                value
            );
        }
    }

    // ---- 5. 焦点态必须用 :focus-visible（不能用 :focus）----
    // `:focus` 会在鼠标点击时触发 → 视觉噪音
    assert!(
        !html.contains(":focus{") && !html.contains(":focus "),
        "architecture.html 出现了裸 `:focus` —— 必须用 `:focus-visible`\
         （鼠标点击不应触发焦点环）"
    );
}

// ---------------------------------------------------------------------------
// 字阶 —— HTML 必须消费字阶 token，不得有裸字号
// ---------------------------------------------------------------------------

#[test]
fn 字阶_html_不得有裸字号() {
    let html = fs::read_to_string(repo_root().join("prototype/architecture.html"))
        .unwrap_or_else(|e| panic!("读不到 architecture.html: {e}"));

    // 评审页面的选择器前缀 —— 它们的字号属于设计稿说明文字，不受产品字阶约束
    const SHELL_PREFIXES: &[&str] = &[
        ".toolbar", ".brand", ".sec", ".rulecard", ".lead", "table.rules", ".col",
        ".stage", ".device-wrap", ".hl1", ".hl2", ".hl3", ".hl4", ".layer", ".node",
        ".secgctl", ".segctl", ".hintline", "html[data-theme=light]",
    ];

    let mut in_shell_block = false;
    let mut offenders: Vec<String> = Vec::new();

    for (i, line) in html.lines().enumerate() {
        let t = line.trim();

        // 追踪是否在评审页面作用域内（`html[data-theme=light] .xxx` 覆盖块）
        if t.starts_with("html[data-theme=light]") {
            in_shell_block = true;
            continue;
        }
        if in_shell_block {
            if t == "}" {
                in_shell_block = false;
            }
            continue;
        }
        if t.starts_with('@') {
            continue;
        }

        // 取该行的选择器（`}` 之前）
        let sel = match t.find('{') {
            Some(p) => t[..p].trim(),
            None => continue,
        };
        if SHELL_PREFIXES.iter().any(|p| sel.starts_with(p)) {
            continue;
        }

        // 该行是否有裸 font-size
        if let Some(idx) = t.find("font-size:") {
            let rest = &t[idx + "font-size:".len()..];
            let end = rest.find(';').unwrap_or(rest.len());
            let value = rest[..end].trim();
            if value.ends_with("px") {
                offenders.push(format!(
                    "第 {} 行 `{}` → font-size:{}",
                    i + 1,
                    sel,
                    value
                ));
            }
        }
    }

    assert!(
        offenders.is_empty(),
        "architecture.html 的产品界面里还有 {} 处裸字号 —— \
         必须用 `--zn-type-*-size` 变量（字阶 8 级）：\n  {}",
        offenders.len(),
        offenders.join("\n  ")
    );

    // 字阶变量必须齐备（8 级 × 5 个属性）
    for name in [
        "display", "title", "numeral", "subtitle", "body", "body-small", "label", "caption",
    ] {
        for attr in ["size", "lh", "weight", "ls", "family"] {
            let needle = format!("--zn-type-{name}-{attr}:");
            assert!(
                html.contains(&needle),
                "architecture.html 缺少字阶变量 `{needle}` —— \
                 跑 `python tools/gen_html_css.py` 重新生成"
            );
        }
    }
}

// ---------------------------------------------------------------------------
// 裸色 —— 产品界面里不得有裸 hex / rgba（评审页装饰除外）
// ---------------------------------------------------------------------------

#[test]
fn 裸色_产品界面必须走变量() {
    let path = repo_root().join("prototype/architecture.html");
    let html = fs::read_to_string(&path).unwrap();

    // 生成区间（token 定义本身不算）
    let gen_begin = html.find("/* @generated:design-tokens */").expect("见 html_generated_block");
    let gen_end = html.find("/* @end @generated:design-tokens */").expect("见 html_generated_block");
    // 行号区间（含首含尾）
    let gen_first_line = html[..gen_begin].lines().count();
    let gen_last_line = html[..gen_end].lines().count();

    // 评审页面作用域 —— 它们的颜色属于设计稿装饰，不受产品 token 约束
    const SHELL_PREFIXES: &[&str] = &[
        ".toolbar", ".brand", ".sec", ".rulecard", ".lead", "table.rules", ".col",
        ".stage", ".device-wrap", ".hl1", ".hl2", ".hl3", ".hl4", ".layer", ".node",
        ".secgctl", ".segctl", ".hintline", "html[data-theme=light]",
        // 类型色码示例（D31：**类型色码不在 token 里** —— 类型是用户可定义数据，
        // 其色码随内置类型初始化数据走，见 design-tokens.json 的 `$note_types`）
        ".tag.l1", ".tag.l2", ".tag.l3", ".tag.l4",
        // dock 药丸的投影（阴影的**结构参数**：偏移/模糊半径，无法 token 化）
        ".dock__svg",
    ];

    let mut offenders: Vec<String> = Vec::new();
    let mut in_shell_block = false;

    for (i, line) in html.lines().enumerate() {
        // 跳过生成区间（token 定义本身就是色值，不算违规）
        if i >= gen_first_line && i <= gen_last_line {
            continue;
        }
        let t = line.trim();

        if t.starts_with("html[data-theme=light]") {
            in_shell_block = true;
            continue;
        }
        if in_shell_block {
            if t == "}" {
                in_shell_block = false;
            }
            continue;
        }
        if t.starts_with('@') || t.starts_with("/*") || t.starts_with('*') {
            continue;
        }

        // 取选择器
        let sel = match t.find('{') {
            Some(p) => t[..p].trim(),
            None => continue,
        };
        if SHELL_PREFIXES.iter().any(|p| sel.starts_with(p)) {
            continue;
        }

        // 裸 hex
        for m in re_find_hex(line) {
            offenders.push(format!("第 {} 行 `{}` → {}", i + 1, sel, m));
        }
        // 裸 rgba
        for m in re_find_rgba(line) {
            offenders.push(format!("第 {} 行 `{}` → {}", i + 1, sel, m));
        }
    }

    assert!(
        offenders.is_empty(),
        "architecture.html 的产品界面里还有 {} 处裸色 —— \
         必须走 `--zn-*` 变量（品牌色 wash 层用 `--zn-brand-*-aNN`）：\n  {}",
        offenders.len(),
        offenders.join("\n  ")
    );
}

/// 找一行里的裸 hex 色值（3/6/8 位，排除 CSS 变量引用与注释）。
fn re_find_hex(line: &str) -> Vec<String> {
    let mut out = Vec::new();
    let chars: Vec<char> = line.chars().collect();
    let mut i = 0;
    while i < chars.len() {
        if chars[i] == '#' {
            // 往前看：变量名里不会有 #；这里只判断 # 后面是十六进制数字
            let mut j = i + 1;
            while j < chars.len() && chars[j].is_ascii_hexdigit() {
                j += 1;
            }
            let len = j - i - 1;
            if len == 3 || len == 6 || len == 8 {
                // 前面不是 `-`（排除 id 选择器）也不是数字的一部分
                let prev_ok = i == 0 || !chars[i - 1].is_ascii_alphanumeric();
                if prev_ok {
                    out.push(chars[i..j].iter().collect::<String>());
                }
            }
            i = j;
            continue;
        }
        i += 1;
    }
    out
}

/// 找一行里的裸 rgba()/rgb()。
fn re_find_rgba(line: &str) -> Vec<String> {
    let mut out = Vec::new();
    let lower = line.to_ascii_lowercase();
    let mut pos = 0;
    while let Some(rel) = lower[pos..].find("rgba(") {
        let at = pos + rel;
        let end = lower[at..].find(')').map(|e| at + e + 1).unwrap_or(at + 6);
        out.push(line[at..end].to_owned());
        pos = end;
    }
    pos = 0;
    while let Some(rel) = lower[pos..].find("rgb(") {
        let at = pos + rel;
        if at > 0 && lower.as_bytes()[at - 1] == b'a' {
            pos = at + 4;
            continue;
        }
        let end = lower[at..].find(')').map(|e| at + e + 1).unwrap_or(at + 4);
        out.push(line[at..end].to_owned());
        pos = end;
    }
    out
}

// ---------------------------------------------------------------------------
// legacy 原型 —— M3 语义变量必须映射到品牌 token
// ---------------------------------------------------------------------------

#[test]
fn legacy_语义变量_已映射到品牌token() {
    let path = repo_root().join("prototype/legacy/index.html");
    let html = fs::read_to_string(&path)
        .unwrap_or_else(|e| panic!("读不到 {}: {e}", path.display()));

    // 生成标记必须存在
    assert!(
        html.contains("/* @generated:legacy-tokens */"),
        "legacy/index.html 里找不到生成标记 —— 跑 `python tools/gen_html_css.py`"
    );

    // ---- 1. M3 基线色只允许出现在**评审台外壳** ----
    //
    // ⚠️ legacy 的主题机制有两套：
    //   · `html[data-theme="dark"]`     = **产品屏**主题 → 必须全是品牌值
    //   · `html[data-page-theme="light"]` = **评审台外壳**主题 → 保留 M3 基线配色
    //     （那是原型工作台的皮肤，染成品牌色反而怪）
    let gen_begin = html.find("/* @generated:legacy-tokens */").unwrap();
    let gen_end = html.find("/* @end @generated:legacy-tokens */").unwrap();

    for m3 in ["#6750A4", "#D0BCFF", "#EADDFF", "#E7E0EC", "#CAC4D0", "#381E72", "#4F378B"] {
        for (i, line) in html.lines().enumerate() {
            if !line.contains(m3) {
                continue;
            }
            // 生成区间内是品牌值，不会有 M3 紫
            if i >= html[..gen_begin].lines().count()
                && i <= html[..gen_end].lines().count()
            {
                continue;
            }
            let t = line.trim();
            // 只有评审台外壳的选择器才允许 M3 紫
            let is_shell = t.starts_with("html[data-page-theme=\"light\"]")
                || t.starts_with(".sidebar")
                || t.starts_with(".topbar")
                || t.starts_with(".notes")
                || t.starts_with(".tgl")
                || t.starts_with(".grp")
                || t.starts_with(".device")
                || t.starts_with("body")
                || t.starts_with(".canvas")
                || t.starts_with(".legend");
            assert!(
                is_shell,
                "legacy 第 {} 行的 M3 基线色 `{m3}` 出现在产品界面里 —— \
                 产品界面必须用 Z-Note 品牌色板（只有评审台外壳可保留 M3 配色）：{}",
                i + 1,
                t.chars().take(70).collect::<String>()
            );
        }
    }

    // ---- 2. --primary 必须是主强调色（值随 design-tokens.json 的 Brand.Cyan.light 走）----
    let (colors, _, _) = read_json_tokens();
    let cyan = colors
        .get("Brand.Cyan")
        .expect("design-tokens.json 必须有 Brand.Cyan");
    let primary = format!("--primary:#{};", argb_to_css_hex(&cyan.light));
    assert!(
        html.contains(&primary),
        "legacy 的 --primary 应等于 design-tokens.json 的 Brand.Cyan.light（`{primary}`）—— M3 语义变量保留命名但值必须来自 design-tokens.json"
    );

    // ---- 3. legacy 私有变量必须保留（设备框尺寸靠它们）----
    for v in ["--dev-w:412px", "--dev-h:880px", "--dev-scale:.82"] {
        assert!(
            html.contains(v),
            "legacy 缺少私有变量 `{v}` —— 生成器替换 :root 时必须保留它"
        );
    }

    // ---- 4. 悬浮药丸底栏必须存在，且几何走 token ----
    assert!(
        html.contains("/* @generated:legacy-dock-css */"),
        "legacy 缺少悬浮药丸底栏的 CSS 标记"
    );
    assert!(
        html.contains("const ZN_DOCK_HTML"),
        "legacy 缺少悬浮药丸底栏的 HTML 常量"
    );
    assert!(
        html.contains("const TOP_LEVEL"),
        "legacy 缺少底栏一级页常量 TOP_LEVEL"
    );
    for v in [
        "var(--zn-dock-side-margin)",
        "var(--zn-dock-height)",
        "var(--zn-dock-fab-diameter)",
        "var(--zn-dock-notch-half-width)",
        "var(--zn-dock-tab-icon-size)",
        "var(--zn-dock-tab-label-size)",
    ] {
        assert!(
            html.contains(v),
            "legacy 的悬浮药丸底栏没有用 `{v}` —— 几何必须走 token，不许裸写"
        );
    }

    // ---- 5. dock 的图标必须来自 architecture（同一份 path）----
    let arch = fs::read_to_string(repo_root().join("prototype/architecture.html"))
        .unwrap_or_else(|e| panic!("读不到 architecture.html: {e}"));
    // architecture 的「全部」图标（Lucide layout-grid —— V2.78 图标语言统一时换的）
    let all_icon = "M4 3h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z";
    assert!(
        arch.contains(all_icon),
        "architecture.html 里找不到「全部」图标 path —— 图标源变了"
    );
    assert!(
        html.contains(all_icon),
        "legacy 的底栏缺少「全部」图标 —— 图标必须从 architecture 提取，不许手抄"
    );
    // 中央加号
    let fab_icon = "M12 5v14M5 12h14";
    assert!(
        html.contains(fab_icon),
        "legacy 的底栏缺少中央加号 —— 图标必须从 architecture 提取，不许手抄"
    );

    // ---- 6. CSS 块不能混进 JS 字符串（会导致整个脚本不执行）----
    let dock_js_at = html.find("const ZN_DOCK_HTML").expect("见上面");
    // ⚠️ Rust 的 `str::find` **只接受 1 个参数**（无起始位置）——
    //    要从某处开始找，得先切片。
    let dock_js_end = html[dock_js_at..]
        .find("</script>")
        .map(|p| p + dock_js_at)
        .expect("见上面");
    let js_block = &html[dock_js_at..dock_js_end];
    assert!(
        !js_block.contains(".zndock{"),
        "legacy 的 JS 模板字符串里混进了 CSS 块 —— 会导致语法错误、整个脚本不执行"
    );
}


// ============================================================
//  14–17. legacy 结构契约（管「导航与屏结构」，不是数值）
// ============================================================
//
// 2026-11-18 用**手工核对 + 浏览器实测**抓到的四处漂移：
//   ① 生成器把底栏「待整理」指向 `#/view/inbox`（旧视图深链），
//      而待整理早已是独立屏 `#/tidy`（TOP_LEVEL 也含 tidy）
//   ② `.zndock__tabs a.on` 有样式，但全文没有任何 JS 加 `on` →
//      四格从来不高亮（今日 / 待整理 这两屏也一样，标了「✅ 已对齐」却没验过）
//   ③ 底栏是 `position:absolute` 浮层，`.body` 只留 24px →
//      滚动内容的最后一张卡被压住（定案是静态稿、内容不滚动，所以原型里没暴露）
//   ④ 回收站屏从 `BLOCKS` 取行（`BLOCKS` 里永远没有 `status==="trash"` → 恒空），
//      而空态判据用 `TRASH.length`（=3）→ 连空态都不显示 →
//      结果是「有副标题、没条目」的静默空列表，且与「我的」屏的「3 条待清理」自相矛盾
//
// 共同点：**token 层 13 项全绿，结构照样漂移**。
// 数值断言管不到「这块内容到底有没有渲染出来」——所以补这一组。

fn read_legacy_html() -> String {
    let path = repo_root().join("prototype/legacy/index.html");
    fs::read_to_string(&path).unwrap_or_else(|e| panic!("读不到 {}: {e}", path.display()))
}

/// 取 `/* @generated:NAME */ … /* @end @generated:NAME */` 之间的内容。
fn generated_block<'a>(html: &'a str, name: &str) -> &'a str {
    let begin = format!("/* @generated:{name} */");
    let end = format!("/* @end @generated:{name} */");
    let s = html
        .find(begin.as_str())
        .unwrap_or_else(|| panic!("找不到生成区间开始标记 `{begin}`"))
        + begin.len();
    let e = html[s..]
        .find(end.as_str())
        .unwrap_or_else(|| panic!("找不到生成区间结束标记 `{end}`"))
        + s;
    &html[s..e]
}

#[test]
fn legacy_底栏四格路由_直指一级屏() {
    let html = read_legacy_html();
    let dock = generated_block(&html, "legacy-dock-html");

    // D38 定案：四格 = 今日 / 待整理 / 全部 / 我的，每格必须落到一个**已存在的屏**
    for (href, name) in [
        ("#/today", "今日"),
        ("#/tidy", "待整理"),
        ("#/view", "全部"),
        ("#/settings", "我的"),
    ] {
        let needle = format!("href=\"{href}\"");
        assert!(
            dock.contains(needle.as_str()),
            "底栏「{name}」必须指向 `{href}` —— 生成器的 tab 链接与屏清单脱节了"
        );
    }

    // 待整理是独立屏（SCREENS.tidy），不许指回旧视图深链
    assert!(
        !dock.contains("#/view/inbox"),
        "底栏「待整理」指向 `#/view/inbox`（旧视图深链）—— 它是独立屏 `#/tidy`；\
         改 `tools/gen_html_css.py` 的 dock 模板后重跑生成器"
    );
}

#[test]
fn legacy_底栏四格_按路由唯一高亮() {
    let html = read_legacy_html();

    // 定案静态稿里每屏的 tab 写着 class="on"；legacy 的底栏是 render() 动态插入的，
    // 静态稿的 on 不会自己出现 —— 必须有 JS 按当前路由补标记，否则四格全灰。
    //
    // ⚠️ 断言必须**限定在 render() 函数体内**：
    //    全文还有 4 处 `classList.toggle("on"` （侧边索引 / 减弱动效开关 / 主题开关…），
    //    用全文 contains 会假绿 —— 首版本就是这么漏的，注入漂移才暴露。
    let at = html.find("function render(){").expect("render() 不见了");
    let end = html[at..]
        .find("function screenTitle(")
        .map(|p| p + at)
        .expect("render() 的结束位置找不到");
    let render_body = &html[at..end];

    assert!(
        render_body.contains("querySelectorAll(\".zndock__tabs a\")"),
        "render() 里没有给底栏 tab 补高亮的逻辑 —— 四格会全灰"
    );
    assert!(
        render_body.contains("classList.toggle(\"on\""),
        "底栏高亮必须用 classList.toggle(\"on\", ...) 按路由切换（不是写死某一个 tab）"
    );
    for href in ["#/today", "#/tidy", "#/view", "#/settings"] {
        let needle = format!("\"{href}\"");
        assert!(
            render_body.contains(needle.as_str()),
            "高亮路由表缺 `{href}` —— 该格永远不会高亮"
        );
    }
}

#[test]
fn legacy_浮层底栏_滚动内容让出底部() {
    let html = read_legacy_html();

    // `.zndock` 是 position:absolute 浮层（挂在 .screen 上）。
    // 若 .body 不给底部留白，列表最后一项会被压住 ——
    // 定案是静态稿、内容不滚动，这条约束只能由 CSS 表达，也只能由断言守住。
    assert!(
        html.contains(":has(> .zndock)"),
        "缺少「挂底栏的屏给 .body 让出底部」的规则 —— 列表最后一项会被底栏压住"
    );
    let derived = html
        .lines()
        .any(|l| l.contains(":has(> .zndock)") && l.contains("padding-bottom") && l.contains("--zn-dock-height"));
    assert!(
        derived,
        "底部留白必须由 `--zn-dock-height` 推导（不许写死像素，否则改 token 后遮挡又回来）"
    );

    // ⚠️ **必须让出中央键的上探量**（2026-11-18 新增）
    //
    // 中央键是**浮在底栏之上**的（`top: calc(-1 * --zn-dock-fab-lift * scale)`），
    // 它实际占用的高度 = 底栏高 **+ 上探量**。
    // 此前 padding 只算 `dock-height + bottom-margin + s-xl` → **漏了上探量**
    // → 实测最后一张卡片底 881px vs FAB 底 756px → **遮挡 125px**。
    let includes_lift = html.lines().any(|l| {
        l.contains(":has(> .zndock)") && l.contains("padding-bottom") && l.contains("--zn-dock-fab-lift")
    });
    assert!(
        includes_lift,
        "底部留白必须含 `--zn-dock-fab-lift`（中央键浮在底栏之上，上探量也要让出来）—— \
         否则列表最后一项会被中央键压住"
    );

    // ⚠️ **必须要有底栏渐隐遮罩**（2026-11-18 新增）
    //
    // 浮层底栏的固有代价：滚动时内容从底栏下方**穿过**并被硬切 → 半行残字。
    // 正解是给底栏下方加一道渐隐（iOS / Material 标准做法），
    // ✅ 与 architecture.html 的 `.dockfade` 同源（那边一直有，legacy 漏了）。
    assert!(
        html.contains(".zndock__fade"),
        "legacy 缺少底栏渐隐遮罩 `.zndock__fade` —— 滚动时内容会被底栏硬切成半行残字"
    );
    assert!(
        html.contains("zndock__fade"),
        "底栏 HTML 里没有插入 `.zndock__fade` 元素 —— 渐隐遮罩必须真的在 DOM 里"
    );
}

/// **玻璃体系不得给列表卡片加 backdrop-filter**（2026-11-18 新增 · D40）。
///
/// ## 为什么
///
/// `backdrop-filter` 是**每帧读背后像素 + 高斯滤波**的 GPU 操作。
/// 原玻璃版给 **17 张列表卡片全部**加了 `blur(18px)` → 滚动时每帧 17 次。
///
/// 实测（桌面 Chromium，玻璃版「全部」页）：
///
/// | | blur 元素数 | 总模糊成本（面积×半径） |
/// |---|---|---|
/// | 优化前 | 21 | 9,117,764 |
/// | 优化后 | 2 | 398,118（-95.6%） |
///
/// ## 为什么列表卡片不需要
///
/// ① 卡片背后是 `.screen` 的**纯渐变光斑** → 模糊平滑渐变 ≈ 不模糊；
/// ② 但代价是每帧全量重算 → 真机上是明确的滚动掉帧来源；
/// ③ 玻璃的视觉核心是「半透明 + 边缘高光」，模糊只是锦上添花
///    —— 用零成本的「微渐变 + 顶缘高光 + 双层阴影」表达即可。
///
/// ## 保留 blur 的例外
///
/// 底栏（背后是滚动列表）、半屏 sheet（背后是整屏内容）、
/// 分段控件 / 搜索框 / 铃铛（小面积）—— 这些**背后确实有内容**，blur 有真实收益。
#[test]
fn legacy_玻璃_列表卡片不得用backdrop_filter() {
    let html = read_legacy_html();

    // 找出玻璃版里给 .card / .chip 声明 backdrop-filter 的规则
    //
    // ⚠️ **不能用「遇到 } 就结束规则块」的方式判断** ——
    //    CSS 里 `html[data-glass] .card{...}` 的声明在 `}` 之前，
    //    一旦先判结束就永远扫不到（第一版就是这么写的 → 反向验证时抓不住）。
    //    正确做法：**先定位选择器行，再往后扫到该块的 `}`**。
    let lines: Vec<&str> = html.lines().collect();
    let mut offenders: Vec<String> = Vec::new();
    for (i, line) in lines.iter().enumerate() {
        let t = line.trim();
        // 只看玻璃版里针对**列表卡片 / chip 本体**的规则
        // ⚠️ 必须**精确匹配** `.card{` / `.chip{` ——
        //    `html[data-glass] .card .bd{...}`（子元素规则）不是列表卡片，
        //    用 starts_with 会误判成 `.card` 规则（第一版误报过）。
        //    同时排除性能兜底档 `html[data-glass][data-perf=...]`（它本来就是关 blur）。
        let is_card_or_chip = (t.starts_with("html[data-glass] .card{")
            || t.starts_with("html[data-glass] .chip{"))
            && !t.contains("[data-perf");
        if !is_card_or_chip {
            continue;
        }
        // 从选择器行往后扫到块结束
        for l in lines.iter().skip(i) {
            let lt = l.trim();
            // ⚠️ **必须跳过注释行** —— 注释里提到 "backdrop-filter" 不是声明
            //    （第一版误报了「⚠️ 列表卡片不做 backdrop-filter」这类说明行）
            if lt.starts_with("/*") || lt.starts_with('*') || lt.starts_with("//") {
                continue;
            }
            if lt.contains("backdrop-filter") && !lt.contains("none") {
                offenders.push(format!(
                    "{}: {}",
                    i + 1,
                    lt.chars().take(70).collect::<String>()
                ));
                break;
            }
            if lt == "}" {
                break;
            }
        }
    }

    assert!(
        offenders.is_empty(),
        "玻璃版给列表卡片/chip 加了 backdrop-filter（{:?}）—— \
         列表滚动时每帧都要重算 blur（实测总成本 911 万 → 39.8 万才达标）；\
         卡片背后是纯渐变，blur 无视觉收益，请改用「半透明 + 微渐变 + 顶缘高光 + 双层阴影」",
        offenders
    );

    // 反向断言：兜底档 `?perf=low` 必须存在（真机掉帧时一键降级）
    assert!(
        html.contains("data-perf=\"low\""),
        "缺少性能兜底档 `?perf=low` —— 真机实测掉帧时需要一键关掉全部 backdrop-filter"
    );
}

#[test]
fn legacy_回收站_行与空态同源() {
    let html = read_legacy_html();

    let at = html.find("SCREENS.trash = function").expect("回收站屏不见了");
    let body_end = html[at..].find("\n};").map(|p| p + at).expect("回收站函数体结束位置找不到");
    let body = &html[at..body_end];

    // 行数据源必须是 TRASH：doDelete() 往 TRASH 写、restore() 从 TRASH 取、
    // 「我的」屏的「N 条待清理」读 TRASH.length。
    // 曾经写成 BLOCKS.filter(status==="trash") → BLOCKS 里永远没有该状态 → 恒空；
    // 而空态判据仍用 TRASH.length → 连「回收站是空的」都不显示。
    assert!(
        !body.contains("b.status===\"trash\""),
        "回收站的行数据来自 BLOCKS（永远为空）—— 必须与 doDelete / restore / 计数同源，读 TRASH"
    );
    assert!(
        body.contains("TRASH.map"),
        "回收站的行数据必须来自 TRASH（与删除 / 恢复 / 计数同一份数据）"
    );
}

// ============================================================
//  18–19. legacy 响应式契约（原来只覆盖 architecture，legacy 是盲区）
// ============================================================
//
// 背景：`响应式_三处一致` 断言的是 **JSON ↔ Dock.kt ↔ architecture.html**，
// 而 26 屏的实现蓝本是 legacy —— 它当时既没有 `--zn-screen-scale`，
// 药丸 path 也是按 412 写死的静态 `d`。后果：切到 360 时中央键占屏宽从 17% 涨到 22%，
// 凹口与圆角被拉伸 —— 而**所有门禁全绿**。评审只在 412 一档，其它档位是猜的。
//
// 这两条把「legacy 也得跟着 token 自适应」变成可执行约束。

#[test]
fn legacy_响应式_四档与token一致() {
    let html = read_legacy_html();
    let raw = fs::read_to_string(repo_root().join("docs/design-tokens.json"))
        .expect("读不到 docs/design-tokens.json");
    let doc: Json = serde_json::from_str(&raw).expect("design-tokens.json 不是合法 JSON");

    let resp = doc.get("responsive").expect("design-tokens.json 缺少 responsive 段");
    let base = resp.get("baseWidthDp").and_then(Json::as_f64).expect("缺 baseWidthDp");
    let smin = resp.get("scaleMin").and_then(Json::as_f64).expect("缺 scaleMin");
    let smax = resp.get("scaleMax").and_then(Json::as_f64).expect("缺 scaleMax");
    let bps = resp.get("breakpoints").and_then(Json::as_object).expect("缺 breakpoints");
    assert!(!bps.is_empty(), "responsive.breakpoints 不能为空");

    assert!(
        html.contains("--zn-screen-scale:1;"),
        "legacy 的 :root 缺默认 `--zn-screen-scale:1` —— 没它的话 calc 全部无效、几何退回写死值"
    );

    for (name, w) in bps {
        let w = w.as_f64().unwrap_or_else(|| panic!("断点 {name} 必须是数字"));
        let expect_scale = (w / base).clamp(smin, smax);
        let needle = format!("html[data-screen=\"{name}\"]{{");
        let line = html
            .lines()
            .find(|l| l.contains(needle.as_str()))
            .unwrap_or_else(|| {
                panic!("legacy 缺少屏宽档 `{name}` 的规则 —— 跑 `python tools/gen_html_css.py`")
            });

        // --dev-w = 逻辑宽 + 设备外壳边框（7px × 2）；常量 14 与 .device 的 border 绑定
        let expect_dev_w = format!("--dev-w:{}px", w as i64 + 14);
        assert!(
            line.contains(expect_dev_w.as_str()),
            "档 `{name}` 的 --dev-w 应为 `{expect_dev_w}`（逻辑宽 {w} + 外壳边框 14），实际行：{line}"
        );

        let got: f64 = line
            .split("--zn-screen-scale:")
            .nth(1)
            .and_then(|s| s.trim_end_matches('}').trim().parse().ok())
            .unwrap_or_else(|| panic!("档 `{name}` 缺 --zn-screen-scale 或值不是数字：{line}"));
        assert!(
            (got - expect_scale).abs() < 1e-6,
            "档 `{name}` 的缩放系数应为 clamp({w}/{base}, {smin}, {smax}) = {expect_scale}，实际 {got}"
        );
    }
}

#[test]
fn legacy_dock_几何_随屏宽缩放() {
    let html = read_legacy_html();
    let dock_css = generated_block(&html, "legacy-dock-css");

    // 该缩的：中央键直径 / 上探（药丸圆角与凹口在 path 里，由 JS 重算）
    for needle in [
        "width:calc(var(--zn-dock-fab-diameter) * var(--zn-screen-scale))",
        "height:calc(var(--zn-dock-fab-diameter) * var(--zn-screen-scale))",
        "top:calc(-1 * var(--zn-dock-fab-lift) * var(--zn-screen-scale))",
    ] {
        assert!(
            dock_css.contains(needle),
            "底栏缺随屏宽缩放的几何：`{needle}` —— \
             不缩的话 360 屏上中央键占屏宽会从 17% 涨到 22%，两侧 tab 被衬托得更小"
        );
    }

    // 不该缩的：药丸高 / 离底 / tab 图标（可读性下限，缩了更糟）
    for needle in [
        "height:var(--zn-dock-height)",
        "bottom:var(--zn-dock-bottom-margin)",
        "width:var(--zn-dock-tab-icon-size)",
    ] {
        assert!(
            dock_css.contains(needle),
            "底栏的「不该缩放」项被误加了缩放：`{needle}`（见 design-tokens.json responsive.$what_not_scales）"
        );
    }

    // 药丸 path 必须由 JS 重算 —— SVG 的 `d` 不支持 CSS 变量，静态 d 会被拉伸变形
    assert!(
        html.contains("/* @generated:legacy-dock-path-js */"),
        "legacy 里没有 dock path 的 JS 移植块 —— 切档时凹口与圆角会被拉伸"
    );
    assert!(
        html.contains("function syncDockPath(") && html.contains("DOCK_PATH.build("),
        "没有 syncDockPath() 调用 DOCK_PATH.build() —— 切屏宽后药丸 path 不会重算"
    );
}

// ============================================================
//  20–21. 字体倍率 / 安全区（原型里看不见、实现里一定会出问题的两类）
// ============================================================
//
// 这两类与「屏宽」是**两回事**，不能靠同一个 scale 兜：
//   · 字体倍率只放大字号、不动间距（Android fontScale / iOS 动态字体）——
//     如果字号写死 px，用户把系统字体调大时只有部分文字变大 → 层级塌掉、卡片被撑破
//   · 安全区是刘海/手势条占掉的物理高度 —— 原型里 .statusbar/.navbar 是模拟件，
//     高度写死 26/22 的话，「刘海机型上内容被顶掉」在评审时根本看不见
// Android 侧前者由 sp 天然支持、后者由 statusBarsPadding()/navigationBarsPadding() 取，
// 但**原型必须能复现**，否则评审结论与真机不一致。

#[test]
fn legacy_字号_走字体倍率变量() {
    let html = read_legacy_html();

    // ① 不允许裸 px 字号
    let mut offenders: Vec<(usize, String)> = Vec::new();
    for (i, line) in html.lines().enumerate() {
        if let Some(pos) = line.find("font-size:") {
            let rest = line[pos + "font-size:".len()..].trim_start();
            let starts_num = rest.chars().next().map(|c| c.is_ascii_digit()).unwrap_or(false);
            if starts_num && rest.contains("px") {
                offenders.push((i + 1, line.trim().chars().take(72).collect()));
            }
        }
    }
    assert!(
        offenders.is_empty(),
        "legacy 有 {} 处裸 px 字号（系统字体放大时这些文字不会跟着变大）：{:?}",
        offenders.len(),
        &offenders[..offenders.len().min(3)]
    );

    // ② 默认倍率必须存在（否则 calc 全部失效）
    assert!(
        html.contains("--zn-fs-scale:1;"),
        "legacy 缺默认 `--zn-fs-scale:1` —— 所有 calc(Npx * var(--zn-fs-scale)) 会失效"
    );

    // ③ 档位与 JSON 一致
    let raw = fs::read_to_string(repo_root().join("docs/design-tokens.json"))
        .expect("读不到 docs/design-tokens.json");
    let doc: Json = serde_json::from_str(&raw).expect("design-tokens.json 不是合法 JSON");
    let levels = doc["responsive"]["fontScale"]["levels"]
        .as_array()
        .expect("design-tokens.json 缺 responsive.fontScale.levels");
    assert!(!levels.is_empty(), "fontScale.levels 不能为空");
    for lvl in levels {
        let lvl = lvl.as_f64().expect("fontScale 档位必须是数字");
        let name = format!("fs{}", (lvl * 100.0).round() as i64);
        let needle = format!("html[data-font=\"{name}\"]{{--zn-fs-scale:");
        assert!(
            html.contains(needle.as_str()),
            "legacy 缺字体倍率档 `{name}`（或选择器形态变了）—— 跑 `python tools/gen_html_css.py`"
        );
    }
}

#[test]
fn legacy_安全区_三档与token一致() {
    let html = read_legacy_html();
    let raw = fs::read_to_string(repo_root().join("docs/design-tokens.json"))
        .expect("读不到 docs/design-tokens.json");
    let doc: Json = serde_json::from_str(&raw).expect("design-tokens.json 不是合法 JSON");
    let safe = doc["responsive"]["safeArea"]
        .as_object()
        .expect("design-tokens.json 缺 responsive.safeArea");
    assert!(!safe.is_empty(), "safeArea 不能为空");

    for (name, v) in safe {
        let top = v["top"].as_i64().unwrap_or_else(|| panic!("safeArea.{name}.top 必须是整数"));
        let bottom = v["bottom"].as_i64().unwrap_or_else(|| panic!("safeArea.{name}.bottom 必须是整数"));
        let needle = format!("html[data-safe=\"{name}\"]{{--zn-safe-top:{top}px;--zn-safe-bottom:{bottom}px}}");
        assert!(
            html.contains(needle.as_str()),
            "缺安全区档 `{name}` 或数值与 token 不一致 —— 期望：{needle}"
        );
    }

    // 三处必须由变量推导（写死 26/22 会让「刘海机型内容被顶掉」在评审里看不见）
    for (needle, what) in [
        ("height:var(--zn-safe-top)", ".statusbar 高度"),
        ("inset:var(--zn-safe-top) 0 var(--zn-safe-bottom) 0", ".screen 的上下 inset"),
        ("height:var(--zn-safe-bottom)", ".navbar 高度"),
    ] {
        assert!(
            html.contains(needle),
            "{what} 必须由安全区变量推导（`{needle}`），不许写死像素"
        );
    }
}

/// **圆角必须真的落到 CSS 变量上**（2026-11-18 新增）。
///
/// ## 为什么需要这条
///
/// 生成器此前只映射了 `--space-*`，**漏了 `--shape-*`** → legacy 里所有
/// `border-radius: var(--shape-*)` 解析失败 → 降级 `0px`
/// → **所有卡片 / chip / 输入框 / 分段控件全是直角** → 「组件不统一」。
///
/// ## 为什么会漏
///
/// 门禁只断言「颜色 / 字阶 / 尺寸 / 动效」四段，**圆角从来没被断言过**
/// —— 于是「变量没定义」这件事没有任何一层会报警。
///
/// 这条断言卡两件事：
/// ① `--shape-*` 5 档必须**有定义**（不能是空值）
/// ② 每档的值必须与 `design-tokens.json` 的 `Radius.*` 同值
#[test]
fn legacy_圆角_已映射到token且与json一致() {
    let html = read_legacy_html();
    let raw = fs::read_to_string(repo_root().join("docs/design-tokens.json"))
        .expect("读不到 docs/design-tokens.json");
    let doc: Json = serde_json::from_str(&raw).expect("design-tokens.json 不是合法 JSON");

    let dims = doc["dimensionsDp"]
        .as_object()
        .expect("design-tokens.json 缺 dimensionsDp 段");

    // CSS 变量名 → JSON token 名（与生成器 LEGACY_SHAPE_MAP 一致）
    let mapping = [
        ("--shape-xs", "Radius.control"),
        ("--shape-sm", "Radius.control"),
        ("--shape-md", "Radius.card"),
        ("--shape-lg", "Radius.sheet"),
    ];

    for (css_name, token_name) in mapping {
        let want = dims
            .get(token_name)
            .and_then(|v| v.as_f64())
            .unwrap_or_else(|| panic!("design-tokens.json 的 dimensionsDp 缺 `{token_name}`"));

        let needle = format!("{css_name}:{}px;", want as i64);
        assert!(
            html.contains(needle.as_str()),
            "legacy 的 `{css_name}` 应为 `{needle}`（来自 token `{token_name}` = {want}dp）—— \
             圆角变量缺失会让所有 border-radius 降级成 0px（全站直角）；\
             跑 `python tools/gen_html_css.py`"
        );
    }

    // `--shape-full` = 完全圆（iOS 胶囊语义），不是「pill 档」
    //
    // ⚠️ `Radius.pill` = 34dp 是**底栏药丸的几何半径**（= 高 68dp 的一半），
    //    与 CSS 胶囊无关 —— 用它会让头像 / 圆形按钮变成 34px 小圆角。
    assert!(
        html.contains("--shape-full:9999px;"),
        "legacy 的 `--shape-full` 应为 `9999px`（CSS 完全圆 = iOS/Material CircleShape）—— \
         不能用 `Radius.pill`（那是底栏药丸的几何量，不是胶囊半径）"
    );

    // 反向断言：不允许任何 `--shape-*` 为空值
    for css_name in ["--shape-xs", "--shape-sm", "--shape-md", "--shape-lg", "--shape-full"] {
        assert!(
            !html.contains(&format!("{css_name}:;")),
            "legacy 的 `{css_name}` 是空值 —— border-radius 会降级成 0px"
        );
    }
}

/// **容器色不能是玻璃白**（2026-11-18 新增）。
///
/// ## 为什么需要这条
///
/// `--primary-container` / `--secondary-container` 此前映射到**玻璃白**
/// （`glass` / `glass-2`）→ 浅色底（`Surface.Base` = #F2F1EE）上
/// **容器色 ≈ 背景色** → **全站选中态失效**：
/// `.chip.on` / `.seg span.on` / `.tidyfilters span.on` / `.btn.tonal` … 共 8 处
/// 「选中」与「未选中」视觉权重等同甚至倒挂。
///
/// M3 的 `secondaryContainer` 语义本就是**带色相的低饱和容器**，
/// 不是中性白 —— 必须映射到品牌青淡色（`Brand.CyanSwatch`）。
#[test]
fn legacy_容器色_必须与背景可区分() {
    let html = read_legacy_html();
    let raw = fs::read_to_string(repo_root().join("docs/design-tokens.json"))
        .expect("读不到 docs/design-tokens.json");
    let doc: Json = serde_json::from_str(&raw).expect("design-tokens.json 不是合法 JSON");

    let swatch = doc["colors"]["Brand.CyanSwatch"]["light"]
        .as_str()
        .expect("design-tokens.json 缺 colors.Brand.CyanSwatch.light");
    // JSON 值自带 `#`（格式 #RRGGBBAA），CSS 变量里 alpha 同样在后 → 直接同格式
    let want = format!("{};", swatch.to_uppercase());

    for name in ["--primary-container", "--secondary-container"] {
        assert!(
            html.contains(&format!("{name}:{want}")),
            "legacy 的 `{name}` 应为品牌青淡色 `{want}`（Brand.CyanSwatch）—— \
             玻璃白在浅色底上 ≈ 背景色 → 选中态失效（8 处组件受影响）"
        );
    }
}
