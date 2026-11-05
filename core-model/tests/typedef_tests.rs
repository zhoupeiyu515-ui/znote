//! 类型定义扁平存储（D22）的编解码测试。
//!
//! 权威规格见 `docs/SPEC-core-model.md` §1.2.1。
//! 覆盖：round-trip、编码确定性、编解码幂等、未知 key 宽容、非法取值报错、
//! 必填缺失、标识符合法性、重复定义、以及 per-field LWW 作用于类型定义
//! （即 SPEC §6 用例 11/12 的实现级验证）。

use core_model::{
    decode_type_def, encode_type_def, is_valid_identifier, merge_maps, DefinitionError, Dir,
    PropDef, Property, SortKey, SortSpec, TypeDef, TypeDefCodecError, UiHint, Value, ValueOption,
    ValueType, Writer,
};

const DEV_A: &str = "aaaaaaaaaaaaaaaa";
const DEV_B: &str = "bbbbbbbbbbbbbbbb";

/// 构造一个字段齐全的类型定义，覆盖所有取值映射。
fn sample_type_def() -> TypeDef {
    TypeDef {
        type_id: "todo".into(),
        label: "待办".into(),
        icon: Some("✅".into()),
        props: vec![
            PropDef {
                key: "body".into(),
                label: "内容".into(),
                value_type: ValueType::Text,
                values: vec![],
                required: true,
                writer: Writer::User,
                ui_hint: UiHint::Title,
                default_value: None,
                max_len: Some(8192),
            },
            PropDef {
                key: "status".into(),
                label: "状态".into(),
                value_type: ValueType::Enum,
                values: vec![
                    ValueOption::new("inbox", "收集箱", 0),
                    ValueOption {
                        value: "done".into(),
                        label: "完成".into(),
                        color: Some("#4CAF50".into()),
                        terminal: true,
                        order: 2,
                    },
                ],
                required: false,
                writer: Writer::User,
                ui_hint: UiHint::Badge,
                default_value: None,
                max_len: None,
            },
            PropDef {
                key: "ai_tags".into(),
                label: "AI标签".into(),
                value_type: ValueType::Tags,
                values: vec![],
                required: false,
                writer: Writer::System,
                ui_hint: UiHint::Chip,
                default_value: Some(Value::Tags(vec!["分类".into()])),
                max_len: None,
            },
        ],
        defaults: vec![
            ("status".to_owned(), Value::Enum("inbox".into())),
            ("body".to_owned(), Value::Text("新待办".into())),
        ],
        sort_spec: SortSpec {
            primary: SortKey {
                prop: "body".into(),
                dir: Dir::Asc,
            },
            fallback: Some(SortKey {
                prop: "status".into(),
                dir: Dir::Desc,
            }),
        },
        schema_version: 3,
    }
}

/// 解码结果的 `props` / `defaults` 按 key 排序（`BTreeMap` 迭代序），
/// 与原始 `Vec` 的书写顺序无关。比较前先归一化。
fn normalized(mut def: TypeDef) -> TypeDef {
    def.props.sort_by(|a, b| a.key.cmp(&b.key));
    def.defaults.sort_by(|a, b| a.0.cmp(&b.0));
    def
}

fn entries_of(def: &TypeDef) -> Vec<(String, Value)> {
    encode_type_def(def).expect("编码必须成功")
}

// ───────────────────────── round-trip ─────────────────────────

/// 编码 → 解码 → 与原定义语义等价。
#[test]
fn round_trip_preserves_definition() {
    let original = sample_type_def();
    let entries = entries_of(&original);
    let decoded = decode_type_def("todo", &entries).expect("解码必须成功");
    assert_eq!(decoded, normalized(original));
}

/// 编码是确定的：相同输入 → 相同字节序列。
#[test]
fn encode_is_deterministic() {
    let def = sample_type_def();
    assert_eq!(entries_of(&def), entries_of(&def));
}

/// 编码不受 `props` / `defaults` 书写顺序影响（内部按 key 排序）。
#[test]
fn encode_order_independent_of_input_order() {
    let mut shuffled = sample_type_def();
    shuffled.props.reverse();
    shuffled.defaults.reverse();
    assert_eq!(entries_of(&shuffled), entries_of(&sample_type_def()));
}

/// 编解码幂等：decode(encode(x)) 再 encode，结果不变。
#[test]
fn encode_decode_is_idempotent() {
    let original = sample_type_def();
    let once = entries_of(&original);
    let decoded = decode_type_def("todo", &once).expect("解码必须成功");
    assert_eq!(entries_of(&decoded), once);
}

// ───────────────────────── key 路径结构 ─────────────────────────

/// 打平后的 key 路径符合 SPEC §1.2.1 的语法。
#[test]
fn encoded_keys_follow_spec_grammar() {
    let entries = entries_of(&sample_type_def());
    let keys: Vec<&str> = entries.iter().map(|(k, _)| k.as_str()).collect();

    for expected in [
        "label",
        "icon",
        "schema_version",
        "sort/primary/prop",
        "sort/primary/dir",
        "sort/fallback/prop",
        "sort/fallback/dir",
        "default/body",
        "default/status",
        "prop/body/label",
        "prop/body/value_type",
        "prop/body/required",
        "prop/body/writer",
        "prop/body/ui_hint",
        "prop/body/max_len",
        "prop/status/values/inbox/value",
        "prop/status/values/inbox/label",
        "prop/status/values/inbox/terminal",
        "prop/status/values/inbox/order",
        "prop/status/values/done/color",
        "prop/ai_tags/default",
    ] {
        assert!(keys.contains(&expected), "缺少 key `{expected}`");
    }
}

/// `None` 字段不产出条目（`icon` / `max_len` / `default` / `color` 缺省时不出现）。
#[test]
fn absent_optional_fields_produce_no_entry() {
    let def = TypeDef {
        type_id: "note".into(),
        label: "笔记".into(),
        icon: None,
        props: vec![PropDef {
            key: "body".into(),
            label: "正文".into(),
            value_type: ValueType::Text,
            values: vec![],
            required: false,
            writer: Writer::User,
            ui_hint: UiHint::Body,
            default_value: None,
            max_len: None,
        }],
        defaults: vec![],
        sort_spec: SortSpec {
            primary: SortKey {
                prop: "body".into(),
                dir: Dir::Asc,
            },
            fallback: None,
        },
        schema_version: 1,
    };
    let keys: Vec<String> = entries_of(&def).into_iter().map(|(k, _)| k).collect();

    assert!(!keys.contains(&"icon".to_owned()));
    assert!(!keys.contains(&"prop/body/max_len".to_owned()));
    assert!(!keys.contains(&"prop/body/default".to_owned()));
    assert!(!keys.iter().any(|k| k.starts_with("sort/fallback")));
}

// ───────────────────────── 协议缺省 ─────────────────────────

/// 最小定义解码后走协议缺省：`required=false`、`writer=User`、`ui_hint=Body`、
/// `max_len`/`default`/`icon`/`sort.fallback` 均无。
#[test]
fn missing_fields_fall_back_to_protocol_defaults() {
    let entries = vec![
        ("label".to_owned(), Value::Text("笔记".into())),
        ("schema_version".to_owned(), Value::Num(1.0)),
        (
            "sort/primary/prop".to_owned(),
            Value::Text("body".into()),
        ),
        (
            "sort/primary/dir".to_owned(),
            Value::Text("Asc".into()),
        ),
        (
            "prop/body/label".to_owned(),
            Value::Text("正文".into()),
        ),
        (
            "prop/body/value_type".to_owned(),
            Value::Text("Text".into()),
        ),
    ];
    let decoded = decode_type_def("note", &entries).expect("解码必须成功");

    assert_eq!(decoded.icon, None);
    assert_eq!(decoded.sort_spec.fallback, None);
    assert_eq!(decoded.props.len(), 1);
    let prop = &decoded.props[0];
    assert!(!prop.required);
    assert_eq!(prop.writer, Writer::User);
    assert_eq!(prop.ui_hint, UiHint::Body);
    assert_eq!(prop.max_len, None);
    assert_eq!(prop.default_value, None);
}

// ───────────────────────── 宽容与严格 ─────────────────────────

/// 未知 key 一律忽略（向前兼容：新版本写的字段旧客户端读得下去）。
#[test]
fn unknown_keys_are_ignored() {
    let mut entries = entries_of(&sample_type_def());
    entries.push((
        "prop/body/future_field".to_owned(),
        Value::Text("来自新版本".into()),
    ));
    entries.push(("brand_new_top_level".to_owned(), Value::Num(1.0)));
    entries.push((
        "prop/status/values/inbox/future".to_owned(),
        Value::Bool(true),
    ));

    let decoded = decode_type_def("todo", &entries).expect("未知 key 不得导致解码失败");
    assert_eq!(decoded, normalized(sample_type_def()));
}

/// 已知 key 的取值非法 → 报错，不静默吞掉。
#[test]
fn invalid_known_value_is_rejected() {
    let mut entries = entries_of(&sample_type_def());
    let idx = entries
        .iter()
        .position(|(k, _)| k == "prop/body/value_type")
        .expect("应存在 value_type");
    entries[idx].1 = Value::Text("Textt".into());

    match decode_type_def("todo", &entries) {
        Err(TypeDefCodecError::InvalidValue { key, .. }) => assert_eq!(key, "prop/body/value_type"),
        other => panic!("应报 InvalidValue，实际 {other:?}"),
    }
}

/// 已知 key 的类型不符 → 报错。
#[test]
fn wrong_value_type_is_rejected() {
    let mut entries = entries_of(&sample_type_def());
    let idx = entries
        .iter()
        .position(|(k, _)| k == "prop/body/required")
        .expect("应存在 required");
    entries[idx].1 = Value::Text("true".into());

    match decode_type_def("todo", &entries) {
        Err(TypeDefCodecError::InvalidValue { key, .. }) => assert_eq!(key, "prop/body/required"),
        other => panic!("应报 InvalidValue，实际 {other:?}"),
    }
}

/// 必填字段缺失 → 报错。
#[test]
fn missing_required_field_is_rejected() {
    let entries: Vec<(String, Value)> = entries_of(&sample_type_def())
        .into_iter()
        .filter(|(k, _)| k != "label")
        .collect();

    match decode_type_def("todo", &entries) {
        Err(TypeDefCodecError::MissingField { field }) => assert_eq!(field, "label"),
        other => panic!("应报 MissingField，实际 {other:?}"),
    }
}

/// 属性缺少 `value_type` → 报错（`value_type` 是必填）。
#[test]
fn missing_prop_value_type_is_rejected() {
    let entries: Vec<(String, Value)> = entries_of(&sample_type_def())
        .into_iter()
        .filter(|(k, _)| k != "prop/body/value_type")
        .collect();

    match decode_type_def("todo", &entries) {
        Err(TypeDefCodecError::MissingField { field }) => {
            assert_eq!(field, "prop/body/value_type")
        }
        other => panic!("应报 MissingField，实际 {other:?}"),
    }
}

// ───────────────────────── 标识符约束 ─────────────────────────

/// 属性 key 含 `/` → 编码拒绝（它要进路径段）。
#[test]
fn encode_rejects_invalid_prop_key() {
    let mut def = sample_type_def();
    def.props[0].key = "bad/key".into();

    match encode_type_def(&def) {
        Err(TypeDefCodecError::InvalidDefinition(DefinitionError::InvalidPropKey { key })) => {
            assert_eq!(key, "bad/key")
        }
        other => panic!("应报 InvalidPropKey，实际 {other:?}"),
    }
}

/// 枚举字面量含 `/` → 编码拒绝（它要作路径段寻址）。
#[test]
fn encode_rejects_invalid_enum_literal() {
    let mut def = sample_type_def();
    def.props[1].values[0].value = "bad/literal".into();

    match encode_type_def(&def) {
        Err(TypeDefCodecError::InvalidDefinition(
            DefinitionError::InvalidEnumLiteral { literal },
        )) => assert_eq!(literal, "bad/literal"),
        other => panic!("应报 InvalidEnumLiteral，实际 {other:?}"),
    }
}

/// 类型 ID 不合法 → 解码拒绝。
#[test]
fn decode_rejects_invalid_type_id() {
    let entries = entries_of(&sample_type_def());
    match decode_type_def("bad/type", &entries) {
        Err(TypeDefCodecError::InvalidIdentifier { kind, .. }) => assert_eq!(kind, "类型 ID"),
        other => panic!("应报 InvalidIdentifier，实际 {other:?}"),
    }
}

/// 标识符字符集边界。
#[test]
fn identifier_charset_rules() {
    assert!(is_valid_identifier("body"));
    assert!(is_valid_identifier("due_date"));
    assert!(is_valid_identifier("Due-Date2"));
    assert!(!is_valid_identifier(""));
    assert!(!is_valid_identifier("a/b"));
    assert!(!is_valid_identifier("a b"));
    assert!(!is_valid_identifier("中文"));
    assert!(is_valid_identifier(&"a".repeat(64)));
    assert!(!is_valid_identifier(&"a".repeat(65)));
}

// ───────────────────────── 重复定义 ─────────────────────────

/// 同一属性 key 定义两次 → 编码拒绝。
#[test]
fn duplicate_prop_key_is_rejected() {
    let mut def = sample_type_def();
    let dup = def.props[0].clone();
    def.props.push(dup);

    match encode_type_def(&def) {
        Err(TypeDefCodecError::InvalidDefinition(DefinitionError::DuplicateProp { key })) => {
            assert_eq!(key, "body")
        }
        other => panic!("应报 DuplicateProp，实际 {other:?}"),
    }
}

/// 同一枚举字面量定义两次 → 编码拒绝。
#[test]
fn duplicate_enum_literal_is_rejected() {
    let mut def = sample_type_def();
    let dup = def.props[1].values[0].clone();
    def.props[1].values.push(dup);

    match encode_type_def(&def) {
        Err(TypeDefCodecError::InvalidDefinition(
            DefinitionError::DuplicateValueOption { prop, literal },
        )) => {
            assert_eq!(prop, "status");
            assert_eq!(literal, "inbox");
        }
        other => panic!("应报 DuplicateValueOption，实际 {other:?}"),
    }
}

/// 同一默认属性值 key 定义两次 → 编码拒绝。
#[test]
fn duplicate_default_is_rejected() {
    let mut def = sample_type_def();
    def.defaults.push(("body".to_owned(), Value::Text("再来一条".into())));

    match encode_type_def(&def) {
        Err(TypeDefCodecError::InvalidDefinition(DefinitionError::DuplicateDefault { key })) => {
            assert_eq!(key, "body")
        }
        other => panic!("应报 DuplicateDefault，实际 {other:?}"),
    }
}

/// 默认属性值引用了未声明的属性 → 编码与解码都拒绝。
///
/// 这是**数据不自洽**，不是"未知字段"：字段名认识，但指向不存在的目标，
/// 必须暴露而不是静默丢弃。
#[test]
fn default_referencing_undeclared_prop_is_rejected() {
    let mut def = sample_type_def();
    def.defaults.push(("never_declared".to_owned(), Value::Text("x".into())));

    match encode_type_def(&def) {
        Err(TypeDefCodecError::InvalidDefinition(
            DefinitionError::UnknownDefaultProp { key },
        )) => assert_eq!(key, "never_declared"),
        other => panic!("应报 UnknownDefaultProp，实际 {other:?}"),
    }

    let entries = entries_of(&sample_type_def());
    let mut broken = entries;
    broken.push((
        "default/never_declared".to_owned(),
        Value::Text("x".into()),
    ));
    match decode_type_def("todo", &broken) {
        Err(TypeDefCodecError::InvalidDefinition(
            DefinitionError::UnknownDefaultProp { key },
        )) => assert_eq!(key, "never_declared"),
        other => panic!("应报 UnknownDefaultProp，实际 {other:?}"),
    }
}

/// 输入里出现完全相同的 key 两次 → 解码拒绝。
#[test]
fn duplicate_input_key_is_rejected() {
    let mut entries = entries_of(&sample_type_def());
    entries.push(("label".to_owned(), Value::Text("另一个".into())));

    match decode_type_def("todo", &entries) {
        Err(TypeDefCodecError::DuplicateKey { key }) => assert_eq!(key, "label"),
        other => panic!("应报 DuplicateKey，实际 {other:?}"),
    }
}

// ───────────────────────── per-field LWW 作用于类型定义 ─────────────────────────

fn type_prop(key: &str, value: Value, lamport: u64, dev: &str) -> Property {
    Property::new(
        "type:todo".to_owned(),
        key,
        value,
        lamport,
        dev.to_owned(),
        "i1",
        1_000,
    )
}

fn map_of(p: Property) -> std::collections::BTreeMap<String, Property> {
    let mut m = std::collections::BTreeMap::new();
    m.insert(p.key.clone(), p);
    m
}

/// SPEC §6 用例 11 的实现级验证：两设备同时改类型定义的**不同**属性 → 各自独立生效。
#[test]
fn case11_type_definition_different_props_independent_at_storage_level() {
    let a = type_prop("label", Value::Text("待办".into()), 10, DEV_A);
    let b = type_prop(
        "prop/body/label",
        Value::Text("内容".into()),
        11,
        DEV_B,
    );

    let merged = merge_maps(&map_of(a), &map_of(b));
    assert_eq!(merged.len(), 2, "不同属性必须都保留");
    assert_eq!(merged["label"].value, Value::Text("待办".into()));
    assert_eq!(merged["prop/body/label"].value, Value::Text("内容".into()));
}

/// SPEC §6 用例 12 的实现级验证：两设备同时改类型定义的**同一**属性 → LWW。
#[test]
fn case12_type_definition_same_prop_lww_at_storage_level() {
    let a = type_prop("label", Value::Text("待办".into()), 10, DEV_A);
    let b = type_prop("label", Value::Text("任务".into()), 11, DEV_B);

    let merged = merge_maps(&map_of(a), &map_of(b));
    assert_eq!(merged.len(), 1);
    assert_eq!(merged["label"].value, Value::Text("任务".into()));
}

/// 打平后的类型定义**解码后仍是一个完整的 TypeDef**——
/// 这正是「类型定义是数据」的落地形态：不经过任何特判。
#[test]
fn flattened_type_def_decodes_back_to_definition() {
    let original = sample_type_def();
    let entries = entries_of(&original);
    let decoded = decode_type_def("todo", &entries).expect("解码必须成功");

    assert_eq!(decoded.type_id, "todo");
    assert_eq!(decoded.label, "待办");
    assert_eq!(decoded.icon.as_deref(), Some("✅"));
    assert_eq!(decoded.schema_version, 3);
    assert_eq!(decoded.props.len(), 3);
    assert_eq!(decoded.defaults.len(), 2);

    // 写入者分区在解码后仍然成立（INV-7）
    let ai_tags = decoded
        .props
        .iter()
        .find(|p| p.key == "ai_tags")
        .expect("应存在 ai_tags 属性");
    assert_eq!(ai_tags.writer, Writer::System);
    assert_eq!(ai_tags.default_value, Some(Value::Tags(vec!["分类".into()])));
}
