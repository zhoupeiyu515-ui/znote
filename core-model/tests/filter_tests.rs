//! filter 表达式引擎的测试 —— `docs/SPEC-core-model.md` §11.2。
//!
//! 覆盖三件事：
//! 1. **解析** —— 文法（§11.2.2）与相对日期基准（`today` / `today+N d`）
//! 2. **校验** —— 引用不存在的属性必须**显式报错**（约束 2 / 用例 16）
//! 3. **求值** —— 预置视图的语义

use core_model::filter::{eval as eval_filter, parse, parse_checked, preset_view, PRESET_VIEWS};
use core_model::{
    FilterContext, FilterError, Literal, PropDef, TypeDef, UiHint, Value, ValueOption, ValueType,
    Writer,
};
use std::collections::BTreeMap;

const TODAY: &str = "2026-11-13";

// ---------------------------------------------------------------- 类型定义

fn prop(key: &str, vt: ValueType) -> PropDef {
    PropDef {
        key: key.to_owned(),
        label: key.to_owned(),
        value_type: vt,
        values: if vt == ValueType::Enum {
            vec![ValueOption::new("inbox", "收集箱", 0)]
        } else {
            vec![]
        },
        required: false,
        writer: Writer::User,
        ui_hint: UiHint::Row,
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
            prop("body", ValueType::Text),
            prop("status", ValueType::Enum),
            prop("due", ValueType::Date),
            prop("count", ValueType::Num),
            prop("done", ValueType::Bool),
        ],
        defaults: vec![],
        sort_spec: core_model::SortSpec {
            primary: core_model::SortKey {
                prop: "body".to_owned(),
                dir: core_model::Dir::Asc,
            },
            fallback: None,
        },
        schema_version: 1,
    }
}

// ---------------------------------------------------------------- 求值上下文

/// 一个块 + 它的属性。
struct Block {
    type_id: String,
    props: BTreeMap<String, Value>,
}

impl Block {
    fn new(type_id: &str, props: Vec<(&str, Value)>) -> Self {
        Self {
            type_id: type_id.to_owned(),
            props: props
                .into_iter()
                .map(|(k, v)| (k.to_owned(), v))
                .collect(),
        }
    }
}

impl FilterContext for Block {
    fn type_id(&self) -> &str {
        &self.type_id
    }
    fn prop(&self, key: &str) -> Option<Value> {
        self.props.get(key).cloned()
    }
    fn type_def(&self) -> Option<&TypeDef> {
        // 测试里只有一个类型
        Some(leak_type())
    }
}

/// 测试用的类型定义（`'static` 引用）。
fn leak_type() -> &'static TypeDef {
    use std::sync::OnceLock;
    static TYPE: OnceLock<TypeDef> = OnceLock::new();
    TYPE.get_or_init(todo_type)
}

// ---------------------------------------------------------------- 解析

#[test]
fn 解析简单的属性比较() {
    let expr = parse("status == \"inbox\"").unwrap();
    assert_eq!(
        expr,
        core_model::FilterExpr::Compare {
            key: "status".to_owned(),
            op: core_model::CompareOp::Eq,
            literal: Literal::Str("inbox".to_owned()),
        }
    );
}

#[test]
fn 解析所有比较算子() {
    for (src, expected) in [
        ("count = 1", core_model::CompareOp::Eq),
        ("count != 1", core_model::CompareOp::Ne),
        ("count < 1", core_model::CompareOp::Lt),
        ("count <= 1", core_model::CompareOp::Le),
        ("count > 1", core_model::CompareOp::Gt),
        ("count >= 1", core_model::CompareOp::Ge),
    ] {
        let expr = parse(src).unwrap();
        match expr {
            core_model::FilterExpr::Compare { op, .. } => assert_eq!(op, expected, "src={src}"),
            other => panic!("src={src} 解析成了 {other:?}"),
        }
    }
}

#[test]
fn 解析布尔字面量() {
    let expr = parse("done = true").unwrap();
    match expr {
        core_model::FilterExpr::Compare { literal, .. } => {
            assert_eq!(literal, Literal::Bool(true));
        }
        other => panic!("{other:?}"),
    }
}

#[test]
fn 解析has与not() {
    let expr = parse("NOT has due").unwrap();
    match expr {
        core_model::FilterExpr::Not(inner) => match *inner {
            core_model::FilterExpr::Has { key } => assert_eq!(key, "due"),
            other => panic!("{other:?}"),
        },
        other => panic!("{other:?}"),
    }
}

#[test]
fn 解析括号与优先级() {
    // AND 的优先级高于 OR
    let expr = parse("a = 1 OR b = 2 AND c = 3").unwrap();
    match expr {
        core_model::FilterExpr::Or(items) => assert_eq!(items.len(), 2, "顶层应是 OR"),
        other => panic!("{other:?}"),
    }
    // 括号改变分组
    let expr = parse("(a = 1 OR b = 2) AND c = 3").unwrap();
    match expr {
        core_model::FilterExpr::And(items) => {
            assert_eq!(items.len(), 2);
            assert!(matches!(items[0], core_model::FilterExpr::Or(_)));
        }
        other => panic!("{other:?}"),
    }
}

#[test]
fn 解析相对日期基准() {
    let expr = parse("due <= today").unwrap();
    match expr {
        core_model::FilterExpr::Compare { literal, .. } => assert_eq!(literal, Literal::Today),
        other => panic!("{other:?}"),
    }

    let expr = parse("due <= today+7d").unwrap();
    match expr {
        core_model::FilterExpr::Compare { literal, .. } => {
            assert_eq!(literal, Literal::TodayPlusDays(7));
        }
        other => panic!("{other:?}"),
    }
}

#[test]
fn today左值写法等价于右值() {
    // `today <= due` ≡ `due >= today`
    let left = parse("today <= due").unwrap();
    let right = parse("due >= today").unwrap();
    assert_eq!(left, right, "左右互换后运算符必须跟着反");
}

#[test]
fn 语法错误被拒绝() {
    for src in [
        "status ==",
        "status",
        "(status = \"inbox\"",
        "status = ",
        "has",
        "status = \"unclosed",
        "due <= today+7x",
    ] {
        let err = parse(src).err();
        assert!(err.is_some(), "「{src}」应该被拒绝");
        assert!(
            matches!(err, Some(FilterError::Syntax { .. })),
            "「{src}」应该是语法错误，实际 {err:?}"
        );
    }
}

#[test]
fn 字符串字面量支持转义() {
    let expr = parse("body = \"a\\\"b\"").unwrap();
    match expr {
        core_model::FilterExpr::Compare { literal, .. } => {
            assert_eq!(literal, Literal::Str("a\"b".to_owned()));
        }
        other => panic!("{other:?}"),
    }
}

// ---------------------------------------------------------------- 校验

#[test]
fn 引用不存在的属性显式报错() {
    let types = [leak_type()];
    let err = parse_checked("nosuchprop = 1", &types).unwrap_err();
    assert!(
        matches!(err, FilterError::UnknownProp { ref key } if key == "nosuchprop"),
        "实际 {err:?}"
    );
}

#[test]
fn 已存在的属性通过校验() {
    let types = [leak_type()];
    assert!(parse_checked("status = \"inbox\"", &types).is_ok());
    assert!(parse_checked("has due", &types).is_ok());
    // 伪属性 `type` 永远合法
    assert!(parse_checked("type = \"todo\"", &types).is_ok());
}

#[test]
fn 类型不匹配在解析期报错() {
    let types = [leak_type()];
    // `count` 是 Num，与字符串字面量比较 → 报错（不静默返回 false）
    let err = parse_checked("count = \"abc\"", &types).unwrap_err();
    assert!(
        matches!(err, FilterError::TypeMismatch { .. }),
        "实际 {err:?}"
    );
}

// ---------------------------------------------------------------- 求值

fn eval_src(src: &str, block: &Block) -> bool {
    let expr = parse(src).unwrap();
    eval_filter(&expr, block, TODAY)
}

#[test]
fn 求值属性比较() {
    let b = Block::new(
        "todo",
        vec![
            ("status", Value::Enum("open".to_owned())),
            ("count", Value::Num(3.0)),
            ("done", Value::Bool(false)),
        ],
    );
    assert!(eval_src("status = \"open\"", &b));
    assert!(!eval_src("status = \"done\"", &b));
    assert!(eval_src("status != \"done\"", &b));
    assert!(eval_src("count > 2", &b));
    assert!(eval_src("count >= 3", &b));
    assert!(!eval_src("count < 3", &b));
    assert!(eval_src("done = false", &b));
}

/// **回归**：枚举比较必须走 `Value::Enum` 分支。
///
/// ⚠️ 曾经的 bug：`compare_values` 没有 `(Enum, Enum)` 分支 → 落到 `_ => Equal`
///    → `status = "done"` 对 `Enum("open")` **也成立** → 视图筛出错误的结果。
#[test]
fn 枚举比较不走相等兜底() {
    let b = Block::new("todo", vec![("status", Value::Enum("open".to_owned()))]);
    assert!(!eval_src("status = \"done\"", &b), "open ≠ done");
    assert!(eval_src("status = \"open\"", &b), "open = open");
    assert!(eval_src("status != \"done\"", &b), "open ≠ done");
}

#[test]
fn 属性不存在时不匹配() {
    let b = Block::new("todo", vec![]);
    assert!(!eval_src("has due", &b));
    assert!(!eval_src("due = \"2026-01-01\"", &b));
}

#[test]
fn 伪属性type映射到块的类型() {
    let b = Block::new("todo", vec![]);
    assert!(eval_src("type = \"todo\"", &b));
    assert!(!eval_src("type = \"note\"", &b));
}

#[test]
fn 求值相对日期基准() {
    let b = Block::new("todo", vec![("due", Value::Date("2026-11-13".to_owned()))]);
    assert!(eval_src("due <= today", &b));
    assert!(eval_src("due < today+7d", &b));
    assert!(!eval_src("due > today", &b));

    let future = Block::new("todo", vec![("due", Value::Date("2026-11-20".to_owned()))]);
    assert!(!eval_src("due <= today", &future));
    assert!(eval_src("due <= today+7d", &future));

    // ⚠️ **完整 ISO8601 的 due 也要能正确比较** —— 存的值可能是
    //    `2026-11-13T00:00:00Z`（20 字符），基准是 `2026-11-13`（10 字符）
    //    → 直接比全串会因长度不同得出错误结果
    let iso = Block::new(
        "todo",
        vec![("due", Value::Date("2026-11-13T00:00:00Z".to_owned()))],
    );
    assert!(eval_src("due <= today", &iso), "今天的完整 ISO 值必须 <= 今天");
    assert!(eval_src("due >= today", &iso), "今天的完整 ISO 值必须 >= 今天");

    let past = Block::new("todo", vec![("due", Value::Date("2026-11-01".to_owned()))]);
    assert!(eval_src("due < today", &past));
    assert!(eval_src("due <= today+7d", &past), "11-01 在 11-20 之前 → 满足 <=");
}

// ---------------------------------------------------------------- 预置视图

#[test]
fn 预置视图全部可解析() {
    let types = [leak_type()];
    for view in PRESET_VIEWS {
        if let core_model::PresetView::Filter { expr, .. } = view {
            let parsed = parse_checked(expr, &types);
            assert!(
                parsed.is_ok(),
                "预置视图 `{}` 的表达式 `{expr}` 解析失败：{:?}",
                view.label(),
                parsed.err()
            );
        }
    }
}

#[test]
fn 预置视图语义正确() {
    let types = [leak_type()];
    let check = |id: &str, block: &Block| -> bool {
        let view = preset_view(id).expect("预置视图存在");
        let core_model::PresetView::Filter { expr, .. } = view else {
            panic!("`{id}` 不是 filter 视图");
        };
        let parsed = parse_checked(expr, &types).unwrap();
        eval_filter(&parsed, block, TODAY)
    };

    // 收集箱
    let inbox = Block::new("todo", vec![("status", Value::Enum("inbox".to_owned()))]);
    assert!(check("inbox", &inbox));
    let open = Block::new("todo", vec![("status", Value::Enum("open".to_owned()))]);
    assert!(!check("inbox", &open));

    // 今天：截止 <= 今天，且未完成
    let due_today = Block::new(
        "todo",
        vec![
            ("due", Value::Date("2026-11-13".to_owned())),
            ("status", Value::Enum("open".to_owned())),
        ],
    );
    assert!(check("today", &due_today));
    let due_today_done = Block::new(
        "todo",
        vec![
            ("due", Value::Date("2026-11-13".to_owned())),
            ("status", Value::Enum("done".to_owned())),
        ],
    );
    assert!(!check("today", &due_today_done));

    // 本周到期：今天 < 截止 <= 今天+7d
    let due_next_week = Block::new(
        "todo",
        vec![
            ("due", Value::Date("2026-11-20".to_owned())),
            ("status", Value::Enum("open".to_owned())),
        ],
    );
    assert!(check("week", &due_next_week));
    assert!(!check("week", &due_today));

    // 已逾期
    let overdue = Block::new(
        "todo",
        vec![
            ("due", Value::Date("2026-11-01".to_owned())),
            ("status", Value::Enum("open".to_owned())),
        ],
    );
    assert!(check("overdue", &overdue));
    assert!(!check("overdue", &due_today));

    // 无日期
    let no_due = Block::new("todo", vec![("status", Value::Enum("open".to_owned()))]);
    assert!(check("no_due", &no_due));
    assert!(!check("no_due", &due_today));

    // 已完成
    let done = Block::new("todo", vec![("status", Value::Enum("done".to_owned()))]);
    assert!(check("done", &done));

    // 按类型
    let todo = Block::new("todo", vec![]);
    assert!(check("by_type", &todo));
    let note = Block::new("note", vec![]);
    assert!(!check("by_type", &note));
}

#[test]
fn 预置视图id唯一() {
    let ids: Vec<&str> = PRESET_VIEWS.iter().map(|v| v.id()).collect();
    let mut sorted = ids.clone();
    sorted.sort_unstable();
    sorted.dedup();
    assert_eq!(ids.len(), sorted.len(), "预置视图 ID 必须唯一");
}

// ---------------------------------------------------------------- 日期算术

#[test]
fn 日期加天数() {
    assert_eq!(
        core_model::add_days("2026-11-13", 0).as_deref(),
        Some("2026-11-13")
    );
    assert_eq!(
        core_model::add_days("2026-11-13", 7).as_deref(),
        Some("2026-11-20")
    );
    assert_eq!(
        core_model::add_days("2026-11-13", -13).as_deref(),
        Some("2026-10-31")
    );
    // 跨年
    assert_eq!(
        core_model::add_days("2026-12-31", 1).as_deref(),
        Some("2027-01-01")
    );
    // 闰年
    assert_eq!(
        core_model::add_days("2028-02-28", 1).as_deref(),
        Some("2028-02-29")
    );
    // 非法输入
    assert_eq!(core_model::add_days("不是日期", 1), None);
    assert_eq!(core_model::add_days("2026-13-01", 1), None);
}
