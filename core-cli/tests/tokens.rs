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
