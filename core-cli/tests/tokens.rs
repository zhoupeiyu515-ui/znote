//! 设计 token 的一致性测试 —— **跨端视觉不漂移**的保险。
//!
//! ## 背景
//!
//! D30 决策：设计体系 = **Material Design 3 视觉规范 + Material You 动态取色**。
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
//! ## 为什么只有这么少的内容
//!
//! D30 之后，Material You 的 primary / secondary / tertiary 与全部 surface
//! **由系统按壁纸动态生成** —— 它们不是 token，是运行期状态，因此不在 JSON 里。
//! JSON 只登记两类：**必须固定的语义色**（状态色）与**尺寸**。
//!
//! ## 边界
//!
//! 排版不在此覆盖 —— M3 默认 `Typography()`（Roboto），没有自定义数值。

use std::collections::BTreeMap;
use std::fs;
use std::path::{Path, PathBuf};

use serde_json::Value as Json;

fn repo_root() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR"))
        .parent()
        .expect("core-cli 的父目录应是仓库根")
        .to_path_buf()
}

fn read_json_tokens() -> (BTreeMap<String, String>, BTreeMap<String, f64>) {
    let path = repo_root().join("docs/design-tokens.json");
    let raw = fs::read_to_string(&path)
        .unwrap_or_else(|e| panic!("读不到 {}: {e}", path.display()));
    let doc: Json = serde_json::from_str(&raw)
        .unwrap_or_else(|e| panic!("{} 不是合法 JSON: {e}", path.display()));

    let colors = doc.get("colors").and_then(Json::as_object).expect("缺少 colors 段");
    let dims = doc
        .get("dimensionsDp")
        .and_then(Json::as_object)
        .expect("缺少 dimensionsDp 段");

    let color_map = colors
        .iter()
        .map(|(k, v)| {
            let s = v.as_str().unwrap_or_else(|| panic!("颜色 {k} 不是字符串"));
            assert!(
                s.starts_with('#') && s.len() == 7,
                "颜色 {k} 应为 #RRGGBB，实际 {s}"
            );
            (k.clone(), s.trim_start_matches('#').to_ascii_uppercase())
        })
        .collect();

    let dim_map = dims
        .iter()
        .map(|(k, v)| {
            let n = v.as_f64().unwrap_or_else(|| panic!("尺寸 {k} 不是数字"));
            (k.clone(), n)
        })
        .collect();

    (color_map, dim_map)
}

/// Kotlin `object` 块里的一条 `val`。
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

/// 从 `Color(0xAARRGGBB)` 里取 RRGGBB。
fn parse_argb_hex(expr: &str) -> Option<String> {
    let hex = expr.strip_prefix("Color(0x")?.strip_suffix(')')?;
    if hex.len() != 8 {
        return None;
    }
    Some(hex[2..].to_ascii_uppercase())
}

/// 从 `12.5.dp` 里取数值。
fn parse_dp(expr: &str) -> Option<f64> {
    expr.strip_suffix(".dp")?.trim().parse::<f64>().ok()
}

fn kotlin_theme_dir() -> PathBuf {
    repo_root().join("android/app/src/main/java/app/znote/theme")
}

#[test]
fn 颜色_token_与_json_一致() {
    let (json_colors, _) = read_json_tokens();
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

    for (name, expected) in &json_colors {
        let actual = kt_colors
            .get(name)
            .unwrap_or_else(|| panic!("Color.kt 缺少 token `{name}`（JSON 里已定义）"));
        assert_eq!(
            actual, expected,
            "颜色 `{name}` 漂移：JSON={expected}，Kotlin={actual}。"
        );
    }

    for name in kt_colors.keys() {
        assert!(
            json_colors.contains_key(name),
            "Color.kt 里的 `{name}` 未登记进 design-tokens.json —— \
             新增 token 必须先进 JSON（跨端唯一数据源）"
        );
    }
}

#[test]
fn 尺寸_token_与_json_一致() {
    let (_, json_dims) = read_json_tokens();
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
    let (colors, dims) = read_json_tokens();

    // D30 之后只有状态语义色与尺寸是固定 token；数量少是**预期内的**
    assert!(!colors.is_empty(), "颜色 token 不应为空");
    assert!(!dims.is_empty(), "尺寸 token 不应为空");
    assert!(
        dims.len() >= 6,
        "尺寸 token 至少应覆盖 Space 的 6 档，实际 {}",
        dims.len()
    );

    // 语义规则：深色的"完成"色必须比浅色更亮 —— 否则深色主题下"完成"看不清
    let light = u32::from_str_radix(&colors["StatusColor.DoneLight"], 16).unwrap();
    let dark = u32::from_str_radix(&colors["StatusColor.DoneDark"], 16).unwrap();
    assert!(
        dark > light,
        "深色的 `StatusColor.DoneDark` 应比浅色更亮（深色底上需要提亮才够对比）"
    );
}
