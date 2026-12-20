//! 导入（D65）的测试 —— `docs/SPEC-core-model.md` §11.6。
//!
//! 覆盖：**往返等价**（`to_json` → `parse_export_json` 与原始数据相等）·
//! 各类校验失败（非 JSON / 错 format / 错 version / 缺字段 / 值编码非法）·
//! 墓碑保留 · 空 `blocks` 可导入。

use core_model::export::{
    to_json as export_to_json, ExportBlock, ExportOptions, ExportType, PropertyTombstone,
};
use core_model::import::{parse_export_json, ImportError};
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
            vec![
                ValueOption::new("inbox", "收集箱", 0),
                ValueOption::new("done", "完成", 2),
            ]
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
        icon: Some("check".to_owned()),
        props: vec![
            prop("body", "内容", ValueType::Text, UiHint::Title),
            prop("status", "状态", ValueType::Enum, UiHint::Badge),
            prop("tags", "标签", ValueType::Tags, UiHint::Chip),
            prop("due", "截止", ValueType::Date, UiHint::Row),
            prop("done", "已完成", ValueType::Bool, UiHint::Row),
            prop("est", "预估", ValueType::Num, UiHint::Counter),
        ],
        // ⚠️ 与解码侧同一顺序（key 字典序）—— JSON 对象无顺序，解析侧会归一化
        defaults: vec![("status".to_owned(), Value::Enum("inbox".to_owned()))],
        sort_spec: SortSpec {
            primary: SortKey {
                prop: "body".to_owned(),
                dir: Dir::Asc,
            },
            fallback: Some(SortKey {
                prop: "due".to_owned(),
                dir: Dir::Desc,
            }),
        },
        schema_version: 3,
    }
}

fn types() -> Vec<ExportType> {
    vec![ExportType { def: todo_type() }]
}

fn props_of(pairs: Vec<(&str, Value)>) -> BTreeMap<String, Value> {
    pairs.into_iter().map(|(k, v)| (k.to_owned(), v)).collect()
}

fn live_block() -> ExportBlock {
    ExportBlock {
        id: "01ABCDEFGHJKMNPQRSTVWXYZ01".to_owned(),
        type_id: "todo".to_owned(),
        created_at: 1_762_300_000_000,
        updated_at: 1_762_300_100_000,
        deleted: false,
        deleted_at: 0,
        deleted_lamport: 0,
        deleted_device: String::new(),
        deleted_instance: String::new(),
        properties: props_of(vec![
            ("body", Value::Text("开会讨论定价方案".to_owned())),
            ("status", Value::Enum("inbox".to_owned())),
            ("tags", Value::Tags(vec!["工作".to_owned(), "会议".to_owned()])),
            ("due", Value::Date("2026-12-01T00:00:00Z".to_owned())),
            ("done", Value::Bool(false)),
            ("est", Value::Num(90.0)),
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

/// 一份「带全部形状」的导出文本：两块（一块存活带属性墓碑、一块已删）。
fn sample_json() -> String {
    let mut b = live_block();
    b.property_tombstones.insert(
        "due".to_owned(),
        PropertyTombstone {
            deleted_at: 1_762_300_200_000,
            deleted_lamport: 77,
            deleted_device: "local".to_owned(),
            deleted_instance: "a".to_owned(),
        },
    );
    export_to_json(&types(), &[b, trashed_block()], &options())
}

// ---------------------------------------------------------------- 往返等价

#[test]
fn json往返等价_类型与块逐字段相同() {
    let mut b = live_block();
    b.property_tombstones.insert(
        "due".to_owned(),
        PropertyTombstone {
            deleted_at: 1_762_300_200_000,
            deleted_lamport: 77,
            deleted_device: "local".to_owned(),
            deleted_instance: "a".to_owned(),
        },
    );
    let blocks = vec![b, trashed_block()];
    let json = export_to_json(&types(), &blocks, &options());

    let parsed = parse_export_json(&json).expect("自己导出的 JSON 必须能读回来");
    assert_eq!(parsed.types, vec![todo_type()], "类型定义必须逐字段等价");
    assert_eq!(parsed.blocks, blocks, "块必须逐字段等价（含墓碑与属性）");
}

#[test]
fn 值变体全部往返() {
    // 7 个 `Value` 变体各放一个（`Ref` 用 `source` 属性承载）
    let mut def = todo_type();
    def.props.push(prop("source", "来源", ValueType::Ref, UiHint::Row));
    let mut b = live_block();
    b.properties.insert(
        "source".to_owned(),
        Value::Ref(vec!["01REFERENCED000000000001".to_owned()]),
    );
    let json = export_to_json(
        &[ExportType { def: def.clone() }],
        std::slice::from_ref(&b),
        &options(),
    );
    let parsed = parse_export_json(&json).unwrap();
    assert_eq!(parsed.types, vec![def]);
    assert_eq!(parsed.blocks, vec![b]);
}

#[test]
fn 空blocks可导入() {
    let json = export_to_json(&types(), &[], &options());
    let parsed = parse_export_json(&json).unwrap();
    assert_eq!(parsed.types, vec![todo_type()]);
    assert!(parsed.blocks.is_empty(), "空 blocks 是合法导出（0 条）");
}

#[test]
fn 属性级墓碑与块级墓碑保留() {
    let parsed = parse_export_json(&sample_json()).unwrap();
    let live = &parsed.blocks[0];
    let trashed = &parsed.blocks[1];

    assert!(!live.deleted, "存活块");
    let tomb = live
        .property_tombstones
        .get("due")
        .expect("属性级墓碑必须保留");
    assert_eq!(tomb.deleted_at, 1_762_300_200_000);
    assert_eq!(tomb.deleted_lamport, 77);
    assert_eq!(tomb.deleted_device, "local");
    assert_eq!(tomb.deleted_instance, "a");

    assert!(trashed.deleted, "块级墓碑必须保留");
    assert_eq!(trashed.deleted_at, 1_762_250_000_000);
    assert_eq!(trashed.deleted_lamport, 42);
    assert_eq!(trashed.deleted_device, "local");
    assert_eq!(trashed.deleted_instance, "a");
}

// ---------------------------------------------------------------- 校验失败

#[test]
fn 非json被拒() {
    let err = parse_export_json("这不是 JSON").unwrap_err();
    assert!(matches!(err, ImportError::InvalidJson { .. }), "{err:?}");
    // 空文件同样是非法 JSON
    let err = parse_export_json("").unwrap_err();
    assert!(matches!(err, ImportError::InvalidJson { .. }), "{err:?}");
}

#[test]
fn 错format被拒() {
    let json = sample_json().replace("\"znote-export\"", "\"other-tool\"");
    let err = parse_export_json(&json).unwrap_err();
    match err {
        ImportError::UnsupportedFormat { found, expected } => {
            assert_eq!(found, "other-tool");
            assert_eq!(expected, "znote-export");
        }
        other => panic!("应为 UnsupportedFormat，实际 {other:?}"),
    }
}

#[test]
fn 错version被拒() {
    let json = sample_json().replace("\"version\": 1", "\"version\": 2");
    let err = parse_export_json(&json).unwrap_err();
    match err {
        ImportError::UnsupportedVersion { found, .. } => assert_eq!(found, 2),
        other => panic!("应为 UnsupportedVersion，实际 {other:?}"),
    }
}

#[test]
fn 非法value类型被拒() {
    let json = sample_json().replace("\"t\": \"Tags\"", "\"t\": \"Nope\"");
    let err = parse_export_json(&json).unwrap_err();
    match err {
        ImportError::Malformed { field, .. } => {
            assert!(field.starts_with("blocks["), "字段路径应指向块：{field}");
        }
        other => panic!("应为 Malformed，实际 {other:?}"),
    }
}

#[test]
fn 缺字段被拒() {
    // 顶层缺 `types`
    let json = sample_json().replace("\"types\": [", "\"typesX\": [");
    let err = parse_export_json(&json).unwrap_err();
    assert!(matches!(err, ImportError::Malformed { .. }), "{err:?}");
    assert!(err.to_string().contains("types"), "{err}");

    // 块缺 `type_id`
    let json = sample_json().replace("\"type_id\": \"todo\",\n      \"created_at\"", "\"created_at\"");
    let err = parse_export_json(&json).unwrap_err();
    assert!(matches!(err, ImportError::Malformed { .. }), "{err:?}");
}

#[test]
fn 类型定义不自洽被拒() {
    // 属性 key 用非法字符（`/`）—— 解码后 `TypeDef::validate` 必须拦住
    let json = sample_json().replace("\"key\": \"body\"", "\"key\": \"bo/dy\"");
    let err = parse_export_json(&json).unwrap_err();
    assert!(matches!(err, ImportError::Malformed { .. }), "{err:?}");
}

#[test]
fn 同一块id重复被拒() {
    let b = live_block();
    let json = export_to_json(&types(), &[b.clone(), b], &options());
    let err = parse_export_json(&json).unwrap_err();
    match err {
        ImportError::Malformed { field, .. } => {
            assert!(field.starts_with("blocks["), "{field}");
        }
        other => panic!("应为 Malformed，实际 {other:?}"),
    }
}
