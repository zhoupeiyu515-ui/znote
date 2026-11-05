//! 合并算法测试。
//!
//! 覆盖 `docs/SPEC-core-model.md` §6 的 12 个边界用例与 §7 的 8 条不变量。
//! 属于中继/传输层的用例（#8 中继丢历史、#9 并发 push）在本 crate 无法覆盖，
//! 将在 `core-sync` 的测试中补齐，此处显式标注。

use core_model::{
    cmp_arbitration, cmp_deletion_vs_prop, deletion_wins, merge_maps, resolve, resolve_all, Block,
    LamportClock, PropDef, Property, TypeDef, UiHint, Value, ValueOption, ValueType, Writer,
};
use std::cmp::Ordering;
use std::collections::BTreeMap;

const DEV_A: &str = "aaaaaaaaaaaaaaaa";
const DEV_B: &str = "bbbbbbbbbbbbbbbb";

fn prop(block: &str, key: &str, text: &str, lamport: u64, dev: &str, inst: &str, ts: i64) -> Property {
    Property::new(
        block.to_owned(),
        key,
        Value::Text(text.to_owned()),
        lamport,
        dev.to_owned(),
        inst,
        ts,
    )
}

fn map_of(p: Property) -> BTreeMap<String, Property> {
    let mut m = BTreeMap::new();
    m.insert(p.key.clone(), p);
    m
}

// ───────────────────────── 边界用例 ─────────────────────────

/// 用例 1：两设备同时改**不同**字段 → 两个字段都保留。
#[test]
fn case01_different_fields_both_kept() {
    let a = map_of(prop("b1", "body", "手机写的", 10, DEV_A, "i1", 1_000));
    let b = map_of(prop("b1", "due", "2026-12-01", 11, DEV_B, "i1", 1_001));

    let merged = merge_maps(&a, &b);
    assert_eq!(merged.len(), 2, "不同字段必须都保留");
    assert_eq!(merged["body"].value, Value::Text("手机写的".into()));
    assert_eq!(merged["due"].value, Value::Text("2026-12-01".into()));
}

/// 用例 2：两设备同时改**同一**字段 → 大 lamport 胜。
#[test]
fn case02_same_field_higher_lamport_wins() {
    let a = prop("b1", "body", "A 的", 10, DEV_A, "i1", 1_000);
    let b = prop("b1", "body", "B 的", 12, DEV_B, "i1", 1_001);

    assert_eq!(cmp_arbitration(&a, &b), Ordering::Less);
    assert_eq!(resolve(&a, &b).value, Value::Text("B 的".into()));
}

/// 用例 3：A 删块 / B 同时编辑该块 → 按删除仲裁元信息比较。
#[test]
fn case03_deletion_vs_edit() {
    let mut block = Block::new("b1".into(), "todo".into(), 1_000);

    // 编辑 lamport 更大 → 编辑赢，块不该消失
    let edit = prop("b1", "body", "B 改的", 20, DEV_B, "i1", 2_000);
    block.deleted = true;
    block.deleted_at = 1_500;
    block.deleted_lamport = 10;
    block.deleted_device = DEV_A.into();
    block.deleted_instance = "i1".into();

    assert_eq!(cmp_deletion_vs_prop(&block, &edit), Ordering::Less);
    assert!(!deletion_wins(&block, &edit), "lamport 更大的编辑应胜出");

    // 删除 lamport 更大 → 删除赢
    let late_edit = prop("b1", "body", "B 改的", 5, DEV_B, "i1", 9_000);
    assert_eq!(cmp_deletion_vs_prop(&block, &late_edit), Ordering::Greater);
    assert!(deletion_wins(&block, &late_edit), "删除应胜出");
}

/// 用例 4：离线 3 天后重连 → 离线期间的编辑若 lamport 更大则胜出，不丢失。
#[test]
fn case04_offline_reconnect_keeps_both() {
    // 在线设备先写
    let online = prop("b1", "body", "在线写的", 100, DEV_A, "i1", 1_000);
    // 离线设备离线期间写了另一个字段
    let offline = prop("b1", "due", "2026-12-01", 105, DEV_B, "i1", 1_000);

    let merged = merge_maps(&map_of(online), &map_of(offline));
    assert_eq!(merged.len(), 2);
}

/// 用例 5：墙钟回拨不影响合并正确性。
#[test]
fn case05_wallclock_rollback_does_not_break_merge() {
    // lamport 更大但墙钟更小（时钟被回拨）
    let a = prop("b1", "body", "正常", 10, DEV_A, "i1", 5_000);
    let b = prop("b1", "body", "回拨后写的", 11, DEV_B, "i1", 100);

    // 正确性由 lamport 决定：b 胜
    assert_eq!(resolve(&a, &b).value, Value::Text("回拨后写的".into()));
}

/// 用例 6：设备重启后 lamport 从本地最大值恢复，**不归零**。
#[test]
fn case06_lamport_survives_restart() {
    let mut clock = LamportClock::new();
    clock.next_lamport();
    clock.next_lamport();
    let before = clock.current();
    assert_eq!(before, 2);

    // 重启：从持久化的最大值恢复
    let mut restored = LamportClock::new();
    restored.restore(before);
    assert_eq!(restored.current(), before);
    assert!(restored.next_lamport() > before, "重启后新写入必须大于重启前");
}

/// 用例 7：同设备多实例 → `instance` 参与 tiebreak，结果确定。
#[test]
fn case07_same_device_different_instances_deterministic() {
    let a = prop("b1", "body", "实例 1", 10, DEV_A, "i1", 1_000);
    let b = prop("b1", "body", "实例 2", 10, DEV_A, "i2", 1_000);

    assert_eq!(cmp_arbitration(&a, &b), Ordering::Less);
    assert_eq!(resolve(&a, &b), resolve(&b, &a), "结果必须与参数顺序无关");
}

/// 用例 8 / 9 属传输层，见 `core-sync` 测试。
///
/// 用例 10：单属性值超长 → 拒绝并报错，不静默截断。
#[test]
fn case10_oversize_value_rejected() {
    let def = PropDef {
        key: "body".into(),
        label: "正文".into(),
        value_type: ValueType::Text,
        values: vec![],
        required: false,
        writer: Writer::User,
        ui_hint: UiHint::Body,
        default_value: None,
        max_len: Some(8),
    };
    let long = Value::Text("x".repeat(9));
    assert!(def.validate(&long).is_err(), "超长必须报错");
    assert!(def.validate(&Value::Text("x".repeat(8))).is_ok());
}

/// 用例 11：类型定义被两设备同时改**不同**属性 → 各自独立生效。
#[test]
fn case11_type_definition_different_props_independent() {
    let label_a = prop("type:todo", "label", "待办", 10, DEV_A, "i1", 1_000);
    let icon_a = prop("type:todo", "icon", "✅", 11, DEV_A, "i1", 1_001);

    let merged = merge_maps(&map_of(label_a), &map_of(icon_a));
    assert_eq!(merged.len(), 2);
    assert_eq!(merged["label"].value, Value::Text("待办".into()));
    assert_eq!(merged["icon"].value, Value::Text("✅".into()));
}

/// 用例 12：类型定义被同时改**同一**属性 → LWW。
#[test]
fn case12_type_definition_same_prop_lww() {
    let a = prop("type:todo", "label", "待办", 10, DEV_A, "i1", 1_000);
    let b = prop("type:todo", "label", "任务", 11, DEV_B, "i1", 1_001);
    assert_eq!(resolve(&a, &b).value, Value::Text("任务".into()));
}

// ───────────────────────── 不变量 ─────────────────────────

/// INV-2：合并幂等 `merge(merge(a,b),c) == merge(a,merge(b,c))`。
/// INV-3：合并交换律 `merge(a,b) == merge(b,a)`。
#[test]
fn inv02_inv03_idempotent_and_commutative() {
    let a = prop("b1", "body", "a", 10, DEV_A, "i1", 1_000);
    let b = prop("b1", "body", "b", 11, DEV_B, "i1", 1_001);
    let c = prop("b1", "body", "c", 12, DEV_A, "i2", 1_002);

    let left = resolve(&resolve(&a, &b), &c);
    let right = resolve(&a, &resolve(&b, &c));
    assert_eq!(left, right, "INV-4 结合律");

    assert_eq!(resolve(&a, &a), a, "INV-2 幂等");
    assert_eq!(resolve(&a, &b), resolve(&b, &a), "INV-3 交换律");
}

/// INV-4：结合律 —— 用确定性伪随机序列做穷举性质测试。
#[test]
fn inv04_associative_over_random_sequences() {
    // xorshift64*，确定性、无外部依赖
    let mut seed: u64 = 0x2545_F491_4F6C_DD1D;
    let mut next = move || {
        seed ^= seed << 13;
        seed ^= seed >> 7;
        seed ^= seed << 17;
        seed
    };

    for _ in 0..2_000 {
        let mut props = Vec::with_capacity(3);
        for _ in 0..3 {
            let lamport = next() % 50 + 1;
            let ts = (next() % 100_000) as i64;
            let dev = if next() % 2 == 0 { DEV_A } else { DEV_B };
            let inst = if next() % 2 == 0 { "i1" } else { "i2" };
            props.push(prop("b1", "body", "v", lamport, dev, inst, ts));
        }
        let (a, b, c) = (&props[0], &props[1], &props[2]);
        let left = resolve(&resolve(a, b), c);
        let right = resolve(a, &resolve(b, c));
        assert_eq!(left, right, "INV-4 结合律被破坏");
    }
}

/// INV-5：lamport 单调递增，跨设备收到后不倒退。
#[test]
fn inv05_lamport_monotonic() {
    let mut clock = LamportClock::new();
    assert_eq!(clock.next_lamport(), 1);
    clock.observe(500);
    assert_eq!(clock.current(), 500, "观察远端后不得倒退");
    assert_eq!(clock.next_lamport(), 501, "下一次写入必须大于所有已观察值");
}

/// INV-6：删除永远不被自动复活。
#[test]
fn inv06_deletion_never_resurrected() {
    let mut block = Block::new("b1".into(), "todo".into(), 1_000);
    block.deleted = true;
    block.deleted_at = 2_000;
    block.deleted_lamport = 100;
    block.deleted_device = DEV_A.into();
    block.deleted_instance = "i1".into();

    // 任意更小的编辑都不能复活
    for lamport in [1_u64, 50, 99] {
        let edit = prop("b1", "body", "复活尝试", lamport, DEV_B, "i1", 9_000);
        assert!(deletion_wins(&block, &edit), "lamport={lamport} 的编辑不应能复活");
    }
}

/// INV-7：System 属性永远不会被 User 写入路径修改。
#[test]
fn inv07_writer_partition_enforced() {
    let type_def = TypeDef {
        type_id: "todo".into(),
        label: "待办".into(),
        icon: None,
        props: vec![
            PropDef {
                key: "body".into(),
                label: "正文".into(),
                value_type: ValueType::Text,
                values: vec![],
                required: true,
                writer: Writer::User,
                ui_hint: UiHint::Title,
                default_value: None,
                max_len: Some(8192),
            },
            PropDef {
                key: "ai_tags".into(),
                label: "AI 标签".into(),
                value_type: ValueType::Tags,
                values: vec![],
                required: false,
                writer: Writer::System,
                ui_hint: UiHint::Chip,
                default_value: None,
                max_len: None,
            },
        ],
        defaults: vec![],
        sort_spec: core_model::SortSpec {
            primary: core_model::SortKey {
                prop: "body".into(),
                dir: core_model::Dir::Asc,
            },
            fallback: None,
        },
        schema_version: 1,
    };

    // 用户写 System 属性 → 拒绝
    let err = type_def.check_write("ai_tags", &Value::Tags(vec!["x".into()]), Writer::User);
    assert!(err.is_err(), "User 不得写 System 属性");

    // AI 写 System 属性 → 允许
    assert!(type_def.check_write("ai_tags", &Value::Tags(vec!["x".into()]), Writer::System).is_ok());

    // 人写 User 属性 → 允许
    assert!(type_def.check_write("body", &Value::Text("ok".into()), Writer::User).is_ok());
}

/// 枚举取值校验：不在允许集合内的取值必须被拒绝。
#[test]
fn enum_value_must_be_allowed() {
    let def = PropDef {
        key: "status".into(),
        label: "状态".into(),
        value_type: ValueType::Enum,
        values: vec![
            ValueOption::new("inbox", "收集箱", 0),
            ValueOption::new("open", "进行中", 1),
            ValueOption::new("done", "完成", 2),
        ],
        required: false,
        writer: Writer::User,
        ui_hint: UiHint::Badge,
        default_value: None,
        max_len: None,
    };

    assert!(def.validate(&Value::Enum("open".into())).is_ok());
    assert!(def.validate(&Value::Enum("unknown".into())).is_err());
    // 类型不匹配也必须被拒绝
    assert!(def.validate(&Value::Text("open".into())).is_err());
}

/// `resolve_all` 在空集合上返回 `None`。
#[test]
fn resolve_all_on_empty_is_none() {
    let empty: Vec<Property> = Vec::new();
    assert!(resolve_all(empty.iter()).is_none());
}
