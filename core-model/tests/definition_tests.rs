//! 类型定义的自洽性校验（`TypeDef::validate`）与块 ID 命名空间映射的测试。
//!
//! 权威规格见 `docs/SPEC-core-model.md` §1.1（命名空间）与 §1.2.1（字符集约束）。

use core_model::{
    block_id_for_type, type_id_from_block_id, DefinitionError, Dir, PropDef, SortKey, SortSpec,
    TypeDef, UiHint, Value, ValueError, ValueOption, ValueType, Writer,
};

fn type_def_with(props: Vec<PropDef>, defaults: Vec<(String, Value)>) -> TypeDef {
    TypeDef {
        type_id: "todo".into(),
        label: "待办".into(),
        icon: None,
        props,
        defaults,
        sort_spec: SortSpec {
            primary: SortKey {
                prop: "body".into(),
                dir: Dir::Asc,
            },
            fallback: None,
        },
        schema_version: 1,
    }
}

fn body_prop() -> PropDef {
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
    }
}

fn status_prop() -> PropDef {
    PropDef {
        key: "status".into(),
        label: "状态".into(),
        value_type: ValueType::Enum,
        values: vec![ValueOption::new("inbox", "收集箱", 0)],
        required: false,
        writer: Writer::User,
        ui_hint: UiHint::Badge,
        default_value: None,
        max_len: None,
    }
}

fn count_prop() -> PropDef {
    PropDef {
        key: "count".into(),
        label: "次数".into(),
        value_type: ValueType::Num,
        values: vec![],
        required: false,
        writer: Writer::User,
        ui_hint: UiHint::Counter,
        default_value: None,
        max_len: None,
    }
}

// ───────────────────────── 块 ID 命名空间 ─────────────────────────

/// 类型定义块的 ID 能取出类型 ID。
#[test]
fn type_id_extracted_from_type_block_id() {
    assert_eq!(type_id_from_block_id("type:todo"), Some("todo"));
    assert_eq!(type_id_from_block_id("type:habit"), Some("habit"));
}

/// 普通内容块（ULID）与元数据块**不是**类型定义块。
#[test]
fn non_type_block_ids_have_no_type_id() {
    assert_eq!(type_id_from_block_id("01J8ZQ7WQ9M4T2K3XYZ"), None);
    assert_eq!(type_id_from_block_id("meta:schema"), None);
    assert_eq!(type_id_from_block_id(""), None);
}

/// 构造与解析互逆。
#[test]
fn block_id_round_trips_with_type_id() {
    for type_id in ["todo", "habit", "note"] {
        let block_id = block_id_for_type(type_id);
        assert_eq!(block_id, format!("type:{type_id}"));
        assert_eq!(type_id_from_block_id(&block_id), Some(type_id));
    }
}

// ───────────────────────── TypeDef::validate ─────────────────────────

/// 自洽的定义通过校验。
#[test]
fn valid_definition_passes() {
    let def = type_def_with(
        vec![body_prop(), status_prop()],
        vec![("status".to_owned(), Value::Enum("inbox".into()))],
    );
    assert_eq!(def.validate(), Ok(()));
}

/// 属性 key 含非法字符 → 拒绝。
#[test]
fn invalid_prop_key_is_rejected() {
    let mut prop = body_prop();
    prop.key = "bad/key".into();
    let def = type_def_with(vec![prop], vec![]);

    match def.validate() {
        Err(DefinitionError::InvalidPropKey { key }) => assert_eq!(key, "bad/key"),
        other => panic!("应报 InvalidPropKey，实际 {other:?}"),
    }
}

/// 属性 key 重复 → 拒绝。
#[test]
fn duplicate_prop_is_rejected() {
    let def = type_def_with(vec![body_prop(), body_prop()], vec![]);

    match def.validate() {
        Err(DefinitionError::DuplicateProp { key }) => assert_eq!(key, "body"),
        other => panic!("应报 DuplicateProp，实际 {other:?}"),
    }
}

/// 枚举字面量含非法字符 → 拒绝。
#[test]
fn invalid_enum_literal_is_rejected() {
    let mut prop = status_prop();
    prop.values[0].value = "bad literal".into();
    let def = type_def_with(vec![prop], vec![]);

    match def.validate() {
        Err(DefinitionError::InvalidEnumLiteral { literal }) => assert_eq!(literal, "bad literal"),
        other => panic!("应报 InvalidEnumLiteral，实际 {other:?}"),
    }
}

/// 枚举字面量重复 → 拒绝。
#[test]
fn duplicate_enum_literal_is_rejected() {
    let mut prop = status_prop();
    let dup = prop.values[0].clone();
    prop.values.push(dup);
    let def = type_def_with(vec![prop], vec![]);

    match def.validate() {
        Err(DefinitionError::DuplicateValueOption { prop, literal }) => {
            assert_eq!(prop, "status");
            assert_eq!(literal, "inbox");
        }
        other => panic!("应报 DuplicateValueOption，实际 {other:?}"),
    }
}

/// 默认属性值引用未声明的属性 → 拒绝。
#[test]
fn default_referencing_unknown_prop_is_rejected() {
    let def = type_def_with(
        vec![body_prop()],
        vec![("nope".to_owned(), Value::Text("x".into()))],
    );

    match def.validate() {
        Err(DefinitionError::UnknownDefaultProp { key }) => assert_eq!(key, "nope"),
        other => panic!("应报 UnknownDefaultProp，实际 {other:?}"),
    }
}

/// 默认属性值重复 → 拒绝。
#[test]
fn duplicate_default_is_rejected() {
    let def = type_def_with(
        vec![body_prop()],
        vec![
            ("body".to_owned(), Value::Text("a".into())),
            ("body".to_owned(), Value::Text("b".into())),
        ],
    );

    match def.validate() {
        Err(DefinitionError::DuplicateDefault { key }) => assert_eq!(key, "body"),
        other => panic!("应报 DuplicateDefault，实际 {other:?}"),
    }
}

/// `PropDef.default_value` 不符合该属性自身的类型 → 拒绝。
///
/// 这条堵住了「默认值可以是任意值 → 新建块时写入非法值」的漏洞。
#[test]
fn invalid_prop_default_value_is_rejected() {
    let mut prop = body_prop();
    prop.default_value = Some(Value::Num(1.0)); // body 是 Text 类型
    let def = type_def_with(vec![prop], vec![]);

    match def.validate() {
        Err(DefinitionError::InvalidDefaultValue { key, .. }) => assert_eq!(key, "body"),
        other => panic!("应报 InvalidDefaultValue，实际 {other:?}"),
    }
}

/// `PropDef.default_value` 用了枚举之外的取值 → 拒绝。
#[test]
fn invalid_enum_default_value_is_rejected() {
    let mut prop = status_prop();
    prop.default_value = Some(Value::Enum("not_a_state".into()));
    let def = type_def_with(vec![prop], vec![]);

    match def.validate() {
        Err(DefinitionError::InvalidDefaultValue { key, .. }) => assert_eq!(key, "status"),
        other => panic!("应报 InvalidDefaultValue，实际 {other:?}"),
    }
}

/// `defaults` 里的值类型与属性不符 → 拒绝。
#[test]
fn default_value_type_mismatch_is_rejected() {
    let def = type_def_with(
        vec![body_prop()],
        vec![("body".to_owned(), Value::Num(1.0))],
    );

    match def.validate() {
        Err(DefinitionError::InvalidDefaultValue { key, .. }) => assert_eq!(key, "body"),
        other => panic!("应报 InvalidDefaultValue，实际 {other:?}"),
    }
}

// ───────────────────────── 单点校验入口 ─────────────────────────

/// `PropDef::validate_key` / `ValueOption::validate_literal` 可单独调用
/// （UI 在用户输入时就要用，不能等到整份定义提交时才报错）。
#[test]
fn single_point_validators_are_usable() {
    let prop = body_prop();
    assert_eq!(prop.validate_key(), Ok(()));

    let option = ValueOption::new("inbox", "收集箱", 0);
    assert_eq!(option.validate_literal(), Ok(()));

    let mut bad_option = option;
    bad_option.value = "in box".into();
    assert!(bad_option.validate_literal().is_err());

    let mut bad_prop = prop;
    bad_prop.key = "含中文".into();
    assert!(bad_prop.validate_key().is_err());
}

/// `label` 是自由文本：中文、空格、emoji 都合法（`key` 才受限）。
#[test]
fn label_is_free_text() {
    let mut prop = body_prop();
    prop.label = "内 容 🌟".into();
    let def = type_def_with(vec![prop], vec![]);
    assert_eq!(def.validate(), Ok(()));
}

// ───────────────────── 数值必须有限（用例 20 / INV-11） ─────────────────────

/// **缺口复现的根据**：`NaN` / `±Infinity` 会被 serde_json **序列化成 `null`（不报错）**，
/// 而 `null` 反序列化回 `f64` 会失败 → **该 op 写得出去、读不回来**（静默损坏）。
///
/// 这条测试把"为什么必须拒绝非有限值"钉在代码里 ——
/// 防止将来有人觉得"报错太烦"而把校验删掉。
#[test]
fn non_finite_number_cannot_round_trip_through_json() {
    let json = serde_json::to_string(&Value::Num(f64::NAN)).expect("序列化本身不报错");
    assert_eq!(json, r#"{"t":"Num","v":null}"#);
    assert!(
        serde_json::from_str::<Value>(&json).is_err(),
        "`null` 必须读不回 `f64` —— 这正是必须拒绝非有限值的原因"
    );
}

/// 非有限数值被属性值校验拒绝。
#[test]
fn non_finite_number_is_rejected_by_prop_validate() {
    let prop = count_prop();
    for bad in [f64::NAN, f64::INFINITY, f64::NEG_INFINITY] {
        match prop.validate(&Value::Num(bad)) {
            Err(ValueError::NotFinite { key }) => assert_eq!(key, "count"),
            other => panic!("应报 NotFinite，实际 {other:?}"),
        }
    }
}

/// 非有限数值被写入校验拒绝（`TypeDef::check_write` 是写入路径的唯一入口）。
#[test]
fn non_finite_number_is_rejected_by_check_write() {
    let def = type_def_with(vec![count_prop()], vec![]);
    match def.check_write("count", &Value::Num(f64::NAN), Writer::User) {
        Err(core_model::WriteError::Value(ValueError::NotFinite { key })) => assert_eq!(key, "count"),
        other => panic!("应报 NotFinite，实际 {other:?}"),
    }
}

/// 非有限数值不能作为默认值写进类型定义（否则新建块时写入非法值）。
#[test]
fn non_finite_default_value_is_rejected() {
    let mut prop = count_prop();
    prop.default_value = Some(Value::Num(f64::NAN));
    let def = type_def_with(vec![prop], vec![]);

    match def.validate() {
        Err(DefinitionError::InvalidDefaultValue { key, .. }) => assert_eq!(key, "count"),
        other => panic!("应报 InvalidDefaultValue，实际 {other:?}"),
    }
}

/// 有限数值照常通过（这条防止把校验写过头）。
#[test]
fn finite_number_is_accepted() {
    let prop = count_prop();
    assert_eq!(prop.validate(&Value::Num(3.5)), Ok(()));
    assert_eq!(prop.validate(&Value::Num(0.0)), Ok(()));
    assert_eq!(prop.validate(&Value::Num(-1.25)), Ok(()));
}

/// **枚举选项属于属性** —— 属性声明了枚举选项，但 `value_type` 不是 `Enum` → 拒绝。
///
/// 理由：枚举选项只在 `Value::Enum` 的写入路径下可达；
/// 若 `value_type` 是 `Text`，那些选项**永远无法被写入** → 定义自相矛盾。
///
/// ⚠️ 这条规则是接 `core-bridge` 时**暴露出来的**——Android 侧的手写实现
/// 一直有这条校验，而 Rust 侧此前没有 → 两侧行为不一致（Rust 更宽松）。
#[test]
fn enum_values_require_enum_value_type() {
    let mut prop = status_prop();
    prop.value_type = ValueType::Text; // 声明了枚举选项，却不是 Enum
    let def = type_def_with(vec![prop], vec![]);

    match def.validate() {
        Err(DefinitionError::EnumValuesWithoutEnumType { key }) => assert_eq!(key, "status"),
        other => panic!("应报 EnumValuesWithoutEnumType，实际 {other:?}"),
    }
}

/// 对照组：`value_type` 是 `Enum` 且有选项 → 合法。
#[test]
fn enum_value_type_with_options_is_valid() {
    let def = type_def_with(vec![status_prop()], vec![]);
    assert_eq!(def.validate(), Ok(()));
}
