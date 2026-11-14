//! 导出格式的测试 —— `docs/SPEC-core-model.md` §11.5。
//!
//! 覆盖：JSON 的**完整镜像**（含类型定义 / 墓碑）· Markdown 的**结构**
//! （按类型分组 / 属性顺序 / 标签写法 / 回收站独立章节）。

use core_model::export::{
    to_json as export_to_json, to_markdown as export_to_markdown, ExportBlock, ExportOptions,
    ExportType, PropertyTombstone,
};
use core_model::{
    Dir, PropDef, SortKey, SortSpec, TypeDef, UiHint, Value, ValueOption, ValueType, Writer,
};
use std::collections::BTreeMap;

// ---------------------------------------------------------------- 造数据

fn prop(key: &str, label: &str, vt: ValueType, hint: UiHint) -> PropDef {
    PropDef {
        key: key.to_owned(),
        label: label.to_owned(),
        value_type: vt,
        values: if vt == ValueType::Enum {
            vec![ValueOption::new("inbox", "收集箱", 0)]
        } else {
            vec![]
        },
        required: false,
        writer: Writer::User,
        ui_hint: hint,
        default_value: None,
        max_len: None,
    }
}

fn todo_type() -> TypeDef {
    TypeDef {
        type_id: "todo".to_owned(),
        label: "待办".to_owned(),
        icon: None,
        props: vec![
            prop("body", "内容", ValueType::Text, UiHint::Title),
            prop("status", "状态", ValueType::Enum, UiHint::Badge),
            prop("tags", "标签", ValueType::Tags, UiHint::Chip),
            prop("due", "截止", ValueType::Date, UiHint::Row),
            prop("secret", "隐藏", ValueType::Text, UiHint::Hidden),
        ],
        defaults: vec![("status".to_owned(), Value::Enum("inbox".to_owned()))],
        sort_spec: SortSpec {
            primary: SortKey {
                prop: "body".to_owned(),
                dir: Dir::Asc,
            },
            fallback: None,
        },
        schema_version: 3,
    }
}

fn types() -> Vec<ExportType> {
    vec![ExportType { def: todo_type() }]
}

fn props_of(pairs: Vec<(&str, Value)>) -> BTreeMap<String, Value> {
    pairs
        .into_iter()
        .map(|(k, v)| (k.to_owned(), v))
        .collect()
}

fn live_block() -> ExportBlock {
    ExportBlock {
        id: "01ABCDEFGHJKMNPQRSTVWXYZ01".to_owned(),
        type_id: "todo".to_owned(),
        created_at: 1_762_300_000_000,
        updated_at: 1_762_300_000_000,
        deleted: false,
        deleted_at: 0,
        deleted_lamport: 0,
        deleted_device: String::new(),
        deleted_instance: String::new(),
        properties: props_of(vec![
            ("body", Value::Text("开会讨论定价方案".to_owned())),
            ("status", Value::Enum("open".to_owned())),
            ("tags", Value::Tags(vec!["工作".to_owned(), "会议".to_owned()])),
            ("due", Value::Date("2026-12-01T00:00:00Z".to_owned())),
            ("secret", Value::Text("不该出现在导出里".to_owned())),
        ]),
        property_tombstones: BTreeMap::new(),
    }
}

fn trashed_block() -> ExportBlock {
    ExportBlock {
        id: "01ABCDEFGHJKMNPQRSTVWXYZ02".to_owned(),
        type_id: "todo".to_owned(),
        created_at: 1_762_200_000_000,
        updated_at: 1_762_200_000_000,
        deleted: true,
        deleted_at: 1_762_250_000_000,
        deleted_lamport: 42,
        deleted_device: "local".to_owned(),
        deleted_instance: "a".to_owned(),
        properties: props_of(vec![("body", Value::Text("旧条目".to_owned()))]),
        property_tombstones: BTreeMap::new(),
    }
}

fn options() -> ExportOptions {
    ExportOptions::new(1_762_300_000_000)
}

// ---------------------------------------------------------------- JSON

#[test]
fn json含格式标记与版本() {
    let json = export_to_json(&types(), &[live_block()], &options());
    assert!(json.contains("\"format\": \"znote-export\""), "{json}");
    assert!(json.contains("\"version\": 1"), "{json}");
    assert!(json.contains("\"exported_at\": \"2025-11-04T23:46:40Z\""), "{json}");
}

#[test]
fn json含全部类型定义() {
    let json = export_to_json(&types(), &[live_block()], &options());
    assert!(json.contains("\"type_id\": \"todo\""), "{json}");
    assert!(json.contains("\"label\": \"待办\""), "{json}");
    // 属性定义也在
    assert!(json.contains("\"key\": \"body\""), "{json}");
    assert!(json.contains("\"value_type\": \"Text\""), "{json}");
    assert!(json.contains("\"ui_hint\": \"Title\""), "{json}");
    // 默认值
    assert!(json.contains("\"defaults\": {\"status\": {\"t\": \"Enum\", \"v\": \"inbox\"}}"), "{json}");
}

#[test]
fn json的值编码与本地存储一致() {
    let json = export_to_json(&types(), &[live_block()], &options());
    // `{"t":..,"v":..}` —— 与 serde 的 tag/content 形状一致
    assert!(json.contains("{\"t\": \"Text\", \"v\": \"开会讨论定价方案\"}"), "{json}");
    assert!(json.contains("{\"t\": \"Enum\", \"v\": \"open\"}"), "{json}");
    assert!(json.contains("{\"t\": \"Tags\", \"v\": [\"工作\", \"会议\"]}"), "{json}");
    assert!(json.contains("{\"t\": \"Date\", \"v\": \"2026-12-01T00:00:00Z\"}"), "{json}");
}

#[test]
fn json含块级墓碑() {
    let json = export_to_json(&types(), &[trashed_block()], &options());
    assert!(json.contains("\"deleted\": true"), "{json}");
    assert!(json.contains("\"deleted_lamport\": 42"), "{json}");
    assert!(json.contains("\"deleted_device\": \"local\""), "{json}");
}

#[test]
fn json含属性级墓碑() {
    let mut b = live_block();
    b.property_tombstones.insert(
        "due".to_owned(),
        PropertyTombstone {
            deleted_at: 1_762_300_100_000,
            deleted_lamport: 77,
            deleted_device: "local".to_owned(),
            deleted_instance: "a".to_owned(),
        },
    );
    let json = export_to_json(&types(), &[b], &options());
    assert!(json.contains("\"property_tombstones\": {"), "{json}");
    assert!(json.contains("\"deleted_lamport\": 77"), "{json}");
    assert!(json.contains("\"due\": {\"deleted_at\":"), "{json}");
}

#[test]
fn json字符串正确转义() {
    let mut b = live_block();
    b.properties
        .insert("body".to_owned(), Value::Text("带\"引号\"和\\反斜杠".to_owned()));
    let json = export_to_json(&types(), &[b], &options());
    assert!(json.contains(r#"\"引号\""#), "{json}");
    assert!(json.contains(r"\\反斜杠"), "{json}");
}

#[test]
fn json可被解析() {
    // ⚠️ 不引 serde_json —— 用 Python 的 json 验证（在测试外跑）。
    // 这里只做**结构自洽**的浅检查：括号与引号配平。
    let json = export_to_json(&types(), &[live_block(), trashed_block()], &options());
    let mut depth = 0i32;
    let mut in_str = false;
    let mut escaped = false;
    for c in json.chars() {
        if in_str {
            if escaped {
                escaped = false;
            } else if c == '\\' {
                escaped = true;
            } else if c == '"' {
                in_str = false;
            }
            continue;
        }
        match c {
            '"' => in_str = true,
            '{' | '[' => depth += 1,
            '}' | ']' => depth -= 1,
            _ => {}
        }
        assert!(depth >= 0, "括号提前闭合：{json}");
    }
    assert_eq!(depth, 0, "括号没有配平：{json}");
    assert!(!in_str, "字符串没有闭合：{json}");
}

// ---------------------------------------------------------------- Markdown

#[test]
fn markdown有标题与统计() {
    let md = export_to_markdown(&types(), &[live_block(), trashed_block()], &options());
    assert!(md.starts_with("# Z-Note 导出\n"), "{md}");
    assert!(md.contains("导出时间："), "{md}");
    assert!(md.contains("条目数：1 · 类型数：1"), "{md}");
}

#[test]
fn markdown按类型分组() {
    let md = export_to_markdown(&types(), &[live_block()], &options());
    assert!(md.contains("## 待办\n"), "{md}");
    assert!(md.contains("### 开会讨论定价方案"), "{md}");
}

#[test]
fn markdown属性按声明顺序渲染() {
    let md = export_to_markdown(&types(), &[live_block()], &options());
    let status_pos = md.find("- **状态**：").expect("有状态行");
    let tags_pos = md.find("- **标签**：").expect("有标签行");
    let due_pos = md.find("- **截止**：").expect("有截止行");
    assert!(
        status_pos < tags_pos && tags_pos < due_pos,
        "属性顺序必须与 PropDef 声明顺序一致：{md}"
    );
}

#[test]
fn markdown标签渲染成井号() {
    let md = export_to_markdown(&types(), &[live_block()], &options());
    assert!(md.contains("- **标签**：#工作 #会议"), "{md}");
}

#[test]
fn markdown隐藏属性不出现() {
    let md = export_to_markdown(&types(), &[live_block()], &options());
    assert!(!md.contains("不该出现在导出里"), "Hidden 属性不应导出：{md}");
    assert!(!md.contains("- **隐藏**"), "Hidden 属性不应有属性行：{md}");
}

#[test]
fn markdown回收站单独成章节() {
    let md = export_to_markdown(&types(), &[live_block(), trashed_block()], &options());
    // 回收站有自己的 `##` 章节
    assert!(md.contains("## 回收站\n"), "{md}");
    // 已删除条目标题带前缀
    assert!(md.contains("### 已删除：旧条目"), "{md}");
    // 正常条目的标题**不带**前缀
    assert!(md.contains("### 开会讨论定价方案"), "{md}");
    assert!(!md.contains("### 已删除：开会讨论定价方案"), "{md}");
}

#[test]
fn markdown可以排除回收站() {
    let md = export_to_markdown(
        &types(),
        &[live_block(), trashed_block()],
        &ExportOptions {
            include_trashed: false,
            ..options()
        },
    );
    assert!(!md.contains("## 回收站"), "{md}");
    assert!(!md.contains("旧条目"), "{md}");
}

#[test]
fn markdown注明已清除的属性() {
    let mut b = live_block();
    b.property_tombstones.insert(
        "due".to_owned(),
        PropertyTombstone {
            deleted_at: 1_762_300_100_000,
            deleted_lamport: 77,
            deleted_device: "local".to_owned(),
            deleted_instance: "a".to_owned(),
        },
    );
    let md = export_to_markdown(&types(), &[b], &options());
    assert!(md.contains("已清除的属性：截止"), "{md}");
}

// ---------------------------------------------------------------- 时间

#[test]
fn 时间文本格式正确() {
    assert_eq!(
        core_model::export::iso_utc(0),
        "1970-01-01T00:00:00Z"
    );
    assert_eq!(
        core_model::export::iso_utc(1_762_300_000_000),
        "2025-11-04T23:46:40Z"
    );
    assert_eq!(
        core_model::export::local_time_text(1_762_300_000_000),
        "2025-11-04 23:46"
    );
}

/// **回归**：标题里的换行会破坏 Markdown 结构 → 必须压成单行。
#[test]
fn markdown标题压成单行() {
    let mut b = live_block();
    b.properties.insert(
        "body".to_owned(),
        Value::Text("第一行
第二行
第三行".to_owned()),
    );
    let md = export_to_markdown(&types(), &[b], &options());
    assert!(md.contains("### 第一行 第二行 第三行"), "{md}");
    // 标题后面不能有多余的行 —— `### ` 只出现一次
    assert_eq!(md.matches("### ").count(), 1, "{md}");
}

/// **回归**：枚举在 Markdown 里用**显示标签**，不是字面量。
#[test]
fn markdown枚举用显示标签() {
    let mut def = todo_type();
    // 给 status 加上带标签的枚举选项
    if let Some(p) = def.props.iter_mut().find(|p| p.key == "status") {
        p.values = vec![ValueOption::new("open", "进行中", 0)];
    }
    let types = vec![ExportType { def }];
    let mut b = live_block();
    b.properties.insert("status".to_owned(), Value::Enum("open".to_owned()));
    let md = export_to_markdown(&types, &[b], &options());
    assert!(md.contains("- **状态**：进行中"), "{md}");
    assert!(!md.contains("- **状态**：open"), "{md}");
}

/// **回归**：没提供本地时间时**如实标注 UTC**（不谎称是本地时间）。
#[test]
fn markdown没本地时间就标协调世界时() {
    let md = export_to_markdown(&types(), &[live_block()], &options());
    assert!(md.contains("（UTC）"), "{md}");
    assert!(!md.contains("（本地时间）"), "{md}");
}
