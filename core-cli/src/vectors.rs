//! 类型定义的黄金向量导出。
//!
//! **用途**：Android 侧（阶段 A 的 Kotlin 实现、阶段 B/C 的 UniFFI 绑定）需要一组
//! **由 Rust 权威实现生成**的固定输入 → 固定输出向量，用来断言两侧语义一致。
//!
//! 生成后落到 `android/app/src/test/resources/typedef-vectors.json`，
//! 由 `app.znote.model.TypeDefCodecTest` 消费。
//!
//! 权威规格：`docs/SPEC-core-model.md` §1.2 / §1.2.1

use core_model::{decode_type_def, encode_type_def, TypeDef, Value};
use serde_json::{json, Value as Json};

/// 类型定义的向量组。
pub fn typedef_vectors() -> Json {
    let cases = vec![
        minimal_case(),
        todo_full_case(),
        unknown_keys_case(),
        enum_order_case(),
        defaults_case(),
    ];
    json!({ "cases": cases })
}

/// 一个用例：`entries` 是固定输入，`encoded` 是 Rust 权威实现的编码输出。
fn case(name: &str, type_id: &str, entries: Vec<(String, Value)>) -> Json {
    let decoded = decode_type_def(type_id, &entries)
        .unwrap_or_else(|e| panic!("用例 `{name}` 解码失败：{e}"));
    let encoded = encode_type_def(&decoded)
        .unwrap_or_else(|e| panic!("用例 `{name}` 编码失败：{e}"));

    json!({
        "name": name,
        "type_id": type_id,
        "entries": entries_json(&entries),
        "encoded": entries_json(&encoded),
        // 关键语义摘要 —— 让 Kotlin 侧能断言「不只是往返相同，语义也相同」
        "summary": summary(&decoded),
    })
}

fn entries_json(entries: &[(String, Value)]) -> Json {
    Json::Array(
        entries
            .iter()
            .map(|(k, v)| json!([k, value_json(v)]))
            .collect(),
    )
}

/// `Value` → JSON（与 core-model 的 serde 表示一致：`{"t":..,"v":..}`）。
fn value_json(v: &Value) -> Json {
    match v {
        Value::Text(s) => json!({ "t": "Text", "v": s }),
        Value::Num(n) => json!({ "t": "Num", "v": n }),
        Value::Bool(b) => json!({ "t": "Bool", "v": b }),
        Value::Date(s) => json!({ "t": "Date", "v": s }),
        Value::Tags(vs) => json!({ "t": "Tags", "v": vs }),
        Value::Ref(vs) => json!({ "t": "Ref", "v": vs }),
        Value::Enum(s) => json!({ "t": "Enum", "v": s }),
    }
}

/// 关键语义摘要 —— 属性顺序、枚举展示顺序、缺省值。
fn summary(def: &TypeDef) -> Json {
    json!({
        "label": def.label,
        "icon": def.icon,
        "schema_version": def.schema_version,
        "prop_keys": def.props.iter().map(|p| p.key.as_str()).collect::<Vec<_>>(),
        "props": def.props.iter().map(|p| json!({
            "key": p.key,
            "label": p.label,
            "value_type": p.value_type.variant_name(),
            "required": p.required,
            "writer": p.writer.as_literal(),
            "ui_hint": p.ui_hint.as_literal(),
            "max_len": p.max_len,
            "default_value": p.default_value.as_ref().map(value_json),
            // 枚举选项按 `order` 排序后的展示顺序
            "values": p.values.iter().map(|o| json!({
                "value": o.value,
                "label": o.label,
                "color": o.color,
                "terminal": o.terminal,
                "order": o.order,
            })).collect::<Vec<_>>(),
        })).collect::<Vec<_>>(),
        "defaults": def.defaults.iter().map(|(k, v)| json!([k, value_json(v)])).collect::<Vec<_>>(),
        "sort_primary": json!({ "prop": def.sort_spec.primary.prop, "dir": def.sort_spec.primary.dir.as_literal() }),
        "sort_fallback": def.sort_spec.fallback.as_ref().map(|f| json!({ "prop": f.prop, "dir": f.dir.as_literal() })),
    })
}

// ---------------------------------------------------------------- 用例

/// 只有必填字段 —— 其余走协议缺省。
fn minimal_case() -> Json {
    case(
        "minimal",
        "todo",
        vec![
            ("label".into(), Value::Text("最小".into())),
            ("schema_version".into(), Value::Num(3.0)),
            ("sort/primary/prop".into(), Value::Text("body".into())),
            ("sort/primary/dir".into(), Value::Text("Asc".into())),
        ],
    )
}

/// 完整的 todo 类型 —— 含全部字段类型、枚举、默认值、fallback 排序。
fn todo_full_case() -> Json {
    case(
        "todo-full",
        "todo",
        vec![
            ("label".into(), Value::Text("待办".into())),
            ("icon".into(), Value::Text("✅".into())),
            ("schema_version".into(), Value::Num(3.0)),
            ("sort/primary/prop".into(), Value::Text("body".into())),
            ("sort/primary/dir".into(), Value::Text("Desc".into())),
            ("sort/fallback/prop".into(), Value::Text("created_at".into())),
            ("sort/fallback/dir".into(), Value::Text("Asc".into())),
            ("default/status".into(), Value::Enum("inbox".into())),
            ("prop/body/label".into(), Value::Text("内容".into())),
            ("prop/body/value_type".into(), Value::Text("Text".into())),
            ("prop/body/required".into(), Value::Bool(true)),
            ("prop/body/writer".into(), Value::Text("User".into())),
            ("prop/body/ui_hint".into(), Value::Text("Title".into())),
            ("prop/body/max_len".into(), Value::Num(8192.0)),
            ("prop/status/label".into(), Value::Text("状态".into())),
            ("prop/status/value_type".into(), Value::Text("Enum".into())),
            ("prop/status/writer".into(), Value::Text("User".into())),
            ("prop/status/ui_hint".into(), Value::Text("Badge".into())),
            ("prop/status/values/inbox/value".into(), Value::Text("inbox".into())),
            ("prop/status/values/inbox/label".into(), Value::Text("收集箱".into())),
            ("prop/status/values/inbox/terminal".into(), Value::Bool(false)),
            ("prop/status/values/inbox/order".into(), Value::Num(0.0)),
            ("prop/status/values/open/value".into(), Value::Text("open".into())),
            ("prop/status/values/open/label".into(), Value::Text("进行中".into())),
            ("prop/status/values/open/terminal".into(), Value::Bool(false)),
            ("prop/status/values/open/order".into(), Value::Num(1.0)),
            ("prop/status/values/done/value".into(), Value::Text("done".into())),
            ("prop/status/values/done/label".into(), Value::Text("完成".into())),
            ("prop/status/values/done/color".into(), Value::Text("#22C55E".into())),
            ("prop/status/values/done/terminal".into(), Value::Bool(true)),
            ("prop/status/values/done/order".into(), Value::Num(2.0)),
            ("prop/tags/label".into(), Value::Text("标签".into())),
            ("prop/tags/value_type".into(), Value::Text("Tags".into())),
            ("prop/tags/ui_hint".into(), Value::Text("Chip".into())),
            ("prop/tags/default".into(), Value::Tags(vec![])),
            ("prop/due/label".into(), Value::Text("截止".into())),
            ("prop/due/value_type".into(), Value::Text("Date".into())),
            ("prop/due/ui_hint".into(), Value::Text("Chip".into())),
        ],
    )
}

/// 含未知 key —— 向前兼容（旧客户端必须忽略而不是整块读不出来）。
fn unknown_keys_case() -> Json {
    case(
        "unknown-keys",
        "todo",
        vec![
            ("label".into(), Value::Text("前向兼容".into())),
            ("schema_version".into(), Value::Num(3.0)),
            ("sort/primary/prop".into(), Value::Text("body".into())),
            ("sort/primary/dir".into(), Value::Text("Asc".into())),
            ("prop/body/label".into(), Value::Text("内容".into())),
            ("prop/body/value_type".into(), Value::Text("Text".into())),
            // 以下都是未来版本可能新增的 key —— 必须被忽略
            ("prop/body/future_field".into(), Value::Text("whatever".into())),
            ("prop/body/values/x/y/z".into(), Value::Text("whatever".into())),
            ("future_top_level".into(), Value::Num(1.0)),
            ("a/b/c/d/e/f".into(), Value::Text("whatever".into())),
        ],
    )
}

/// 枚举选项的 `order` 与字面量字典序**故意相反** —— 断言展示顺序由 `order` 决定。
fn enum_order_case() -> Json {
    case(
        "enum-order",
        "todo",
        vec![
            ("label".into(), Value::Text("枚举顺序".into())),
            ("schema_version".into(), Value::Num(3.0)),
            ("sort/primary/prop".into(), Value::Text("body".into())),
            ("sort/primary/dir".into(), Value::Text("Asc".into())),
            ("prop/body/label".into(), Value::Text("内容".into())),
            ("prop/body/value_type".into(), Value::Text("Text".into())),
            ("prop/s/label".into(), Value::Text("状态".into())),
            ("prop/s/value_type".into(), Value::Text("Enum".into())),
            // 字面量序 a < b < c，但 order 反过来 → 展示顺序应为 c, b, a
            ("prop/s/values/a/value".into(), Value::Text("a".into())),
            ("prop/s/values/a/label".into(), Value::Text("A".into())),
            ("prop/s/values/a/order".into(), Value::Num(2.0)),
            ("prop/s/values/b/value".into(), Value::Text("b".into())),
            ("prop/s/values/b/label".into(), Value::Text("B".into())),
            ("prop/s/values/b/order".into(), Value::Num(1.0)),
            ("prop/s/values/c/value".into(), Value::Text("c".into())),
            ("prop/s/values/c/label".into(), Value::Text("C".into())),
            ("prop/s/values/c/order".into(), Value::Num(0.0)),
        ],
    )
}

/// 多个默认值 —— 断言 `defaults` 按 key 排序输出。
fn defaults_case() -> Json {
    case(
        "defaults",
        "todo",
        vec![
            ("label".into(), Value::Text("默认值".into())),
            ("schema_version".into(), Value::Num(3.0)),
            ("sort/primary/prop".into(), Value::Text("body".into())),
            ("sort/primary/dir".into(), Value::Text("Asc".into())),
            ("default/status".into(), Value::Enum("inbox".into())),
            ("default/count".into(), Value::Num(0.0)),
            ("default/flag".into(), Value::Bool(true)),
            ("prop/body/label".into(), Value::Text("内容".into())),
            ("prop/body/value_type".into(), Value::Text("Text".into())),
            ("prop/status/label".into(), Value::Text("状态".into())),
            ("prop/status/value_type".into(), Value::Text("Enum".into())),
            ("prop/status/values/inbox/value".into(), Value::Text("inbox".into())),
            ("prop/status/values/inbox/label".into(), Value::Text("收集箱".into())),
            // `default/count` 引用的属性必须已声明 —— Rust 侧的 validate 会拒绝
            ("prop/count/label".into(), Value::Text("今日次数".into())),
            ("prop/count/value_type".into(), Value::Text("Num".into())),
            ("prop/count/ui_hint".into(), Value::Text("Counter".into())),
            ("prop/flag/label".into(), Value::Text("标记".into())),
            ("prop/flag/value_type".into(), Value::Text("Bool".into())),
            ("prop/flag/ui_hint".into(), Value::Text("Row".into())),
        ],
    )
}
