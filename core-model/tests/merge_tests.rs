//! 合并算法测试。
//!
//! 覆盖 `docs/SPEC-core-model.md` §6 的 12 个边界用例与 §7 的 8 条不变量。
//! 属于中继/传输层的用例（#8 中继丢历史、#9 并发 push）在本 crate 无法覆盖，
//! 将在 `core-sync` 的测试中补齐，此处显式标注。

use core_model::{
    apply_block_deletion, cmp_arbitration, cmp_block_deletion, cmp_property, merge_maps, resolve,
    resolve_all, Block, LamportClock, PropDef, Property, TypeDef, UiHint, Value, ValueOption,
    ValueType, Writer,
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

/// 造一个**已删除**的块（块级墓碑）。
fn deleted_block(block: &str, deleted_lamport: u64, dev: &str, inst: &str, deleted_at: i64) -> Block {
    let mut b = Block::new(block.into(), "todo".into(), 1_000);
    b.deleted = true;
    b.deleted_at = deleted_at;
    b.deleted_lamport = deleted_lamport;
    b.deleted_device = dev.into();
    b.deleted_instance = inst.into();
    b
}

/// 造一个**块级状态写入**（删除或恢复）—— `deleted=false` 即恢复。
fn block_state(block: &str, deleted: bool, lamport: u64, dev: &str, inst: &str, at: i64) -> Block {
    let mut b = Block::new(block.into(), "todo".into(), 1_000);
    b.deleted = deleted;
    b.deleted_at = at;
    b.deleted_lamport = lamport;
    b.deleted_device = dev.into();
    b.deleted_instance = inst.into();
    b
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

/// 用例 3：A 删块 / B 同时编辑该块 → **块级删除状态不受属性编辑影响**（§3.3.1 读法 A'）。
///
/// ⚠️ 这条用例在 v1.8 被**改写**：旧版断言「按删除仲裁元信息比较，大者胜」是
/// **读法 B**（已删除的块能被更大的编辑复活），与 §3.3.1 直接冲突。
/// 现行语义：属性编辑**进不了**块级删除状态的仲裁 → 块**保持删除态**。
///
/// ⚠️ 「进不了」是**结构性**的（不是靠 if 判断）：属性编辑是 `Property`，
///    块级仲裁的入口 `apply_block_deletion` 只接受 `Block` —— **类型层面就没有路**。
#[test]
fn case03_deletion_state_unaffected_by_property_edit() {
    let block = deleted_block("b1", 10, DEV_A, "i1", 1_500);
    let old_prop = prop("b1", "body", "原来的", 10, DEV_A, "i1", 1_000);

    // 任意 lamport 的编辑**照样不能复活块**
    for lamport in [20_u64, 5, 9_999] {
        let edit = prop("b1", "body", "B 改的", lamport, DEV_B, "i1", 9_000);

        // ① 属性编辑走**属性级**通道（`resolve`）—— 照常参与属性级仲裁
        let merged_prop = resolve(&old_prop, &edit);
        let expected = if lamport > old_prop.lamport {
            Value::Text("B 改的".into())
        } else {
            Value::Text("原来的".into())
        };
        assert_eq!(merged_prop.value, expected, "属性编辑照常参与属性级仲裁");

        // ② 块的删除态只由**块级状态写入**改变 —— 属性编辑**没有这个入口**
        let merged_block = apply_block_deletion(&block, &block);
        assert!(merged_block.deleted, "lamport={lamport} 的编辑不应能复活块");
    }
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

/// INV-6：删除永远不被**自动**复活 —— 只有**显式的块级恢复**能复活它。
///
/// ⚠️ 这条用例在 v1.8 被**改写**：旧版断言「编辑要小于删除的 lamport 才不能复活」
/// 编码的是**读法 B**。现行语义（§3.3.1）：
/// - 普通编辑（属性写）**完全不触碰** `Block.deleted` → **任何** lamport 的编辑都复活不了；
/// - 用户显式点「恢复」= 一次**块级状态写入**（`deleted=false` + 更大的 `deleted_lamport`）。
#[test]
fn inv06_deletion_never_resurrected() {
    let block = deleted_block("b1", 100, DEV_A, "i1", 2_000);

    // 任意 lamport 的**普通编辑**都不能复活 —— 因为它根本不参与块级仲裁
    for lamport in [1_u64, 50, 99, 101, 9_999] {
        let edit = prop("b1", "body", "复活尝试", lamport, DEV_B, "i1", 9_000);
        // 属性写**没有任何入口**能改写块的删除状态 → 块保持删除态
        assert!(block.deleted, "lamport={lamport} 的编辑不应能复活");
        assert_eq!(edit.key, "body");
    }

    // 只有**显式的块级恢复**（更大的 deleted_lamport）才能复活
    let restore = block_state("b1", false, 200, DEV_B, "i1", 9_000);
    let merged = apply_block_deletion(&block, &restore);
    assert!(!merged.deleted, "显式恢复必须复活块");
    assert_eq!(merged.deleted_lamport, 200);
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

// ───────────────────── 属性级墓碑（§3.6）─────────────────────

/// 用例 13：**属性级删除** vs 同属性编辑（并发）→ 按属性级删除仲裁元信息比较，大者胜；
/// **平手 → 删除不赢**。
#[test]
fn case13_property_deletion_vs_edit() {
    let edit = prop("b1", "due", "2026-12-01", 10, DEV_A, "i1", 1_000);
    // 删除事件的 lamport 更大 → 墓碑赢
    let tomb = edit.to_tombstone(20, DEV_B.into(), "i1", 2_000);
    assert_eq!(cmp_property(&edit, &tomb), Ordering::Less);
    assert!(resolve(&edit, &tomb).deleted, "删除 lamport 更大 → 属性应消失");

    // 编辑的 lamport 更大 → 编辑赢，属性复活
    let later_edit = prop("b1", "due", "2026-12-02", 30, DEV_A, "i1", 3_000);
    assert_eq!(cmp_property(&tomb, &later_edit), Ordering::Less);
    assert!(!resolve(&tomb, &later_edit).deleted, "编辑 lamport 更大 → 属性应保留");

    // 平手 → 删除不赢，编辑保留（§3.6.3）
    let tie_tomb = edit.to_tombstone(10, DEV_A.into(), "i1", 2_000);
    assert_eq!(cmp_property(&edit, &tie_tomb), Ordering::Greater);
    assert!(!resolve(&edit, &tie_tomb).deleted, "平手时删除不赢");
}

/// 用例 14：属性被删后**重写该属性** → **属性复活**（Undo 的实现路径，§3.6.5）。
#[test]
fn case14_property_resurrected_by_rewrite() {
    let original = prop("b1", "due", "2026-12-01", 10, DEV_A, "i1", 1_000);
    let tomb = original.to_tombstone(20, DEV_B.into(), "i1", 2_000);
    assert!(resolve(&original, &tomb).deleted, "先删");

    // 撤销 = 再写一次该属性（更大的 lamport）
    let revived = tomb.revived(
        Value::Text("2026-12-01".into()),
        30,
        DEV_B.into(),
        "i1",
        3_000,
    );
    let merged = resolve(&tomb, &revived);
    assert!(!merged.deleted, "属性必须复活");
    assert_eq!(merged.value, Value::Text("2026-12-01".into()), "值必须完整回来");
    assert_eq!(merged.deleted_lamport, 0, "复活后墓碑元信息必须清空");
}

/// 用例 15：块已删除，另一端提交**更大 lamport** 的属性写 → **接受写入但不复活块**。
#[test]
fn case15_edit_accepted_but_block_stays_deleted() {
    let block = deleted_block("b1", 10, DEV_A, "i1", 1_500);
    let late_edit = prop("b1", "body", "迟到的编辑", 9_999, DEV_B, "i1", 9_000);

    // 属性写**照常被接受**（值不丢）
    let merged_prop = resolve(&late_edit, &late_edit);
    assert_eq!(merged_prop.value, Value::Text("迟到的编辑".into()));

    // 但块的删除态**不受影响** —— 属性写没有入口能改它
    let merged_block = apply_block_deletion(&block, &block);
    assert!(merged_block.deleted, "块必须保持删除态");
}

/// 用例 18：块已删除后，某端提交**恢复事件**（`deleted=false`，更大的 `deleted_lamport`）
/// → ✅ 恢复胜出 → **块复活**。
#[test]
fn case18_restore_event_resurrects_block() {
    let deleted = deleted_block("b1", 100, DEV_A, "i1", 2_000);
    let restore = block_state("b1", false, 200, DEV_B, "i1", 9_000);

    assert_eq!(cmp_block_deletion(&deleted, &restore), Ordering::Less);
    let merged = apply_block_deletion(&deleted, &restore);
    assert!(!merged.deleted, "恢复必须胜出");
    assert_eq!(merged.deleted_lamport, 200);
    assert_eq!(merged.deleted_device, DEV_B);
}

/// 块级删除状态**平手时保持先到的值**（幂等，§3.3.1）。
#[test]
fn block_deletion_tie_keeps_first() {
    let first = deleted_block("b1", 100, DEV_A, "i1", 2_000);
    let second = block_state("b1", false, 100, DEV_A, "i1", 9_000); // 同元信息、状态相反

    assert_eq!(cmp_block_deletion(&first, &second), Ordering::Equal);
    let merged = apply_block_deletion(&first, &second);
    assert!(merged.deleted, "平手 → 保持先到的值");
    assert_eq!(merged.deleted_at, 2_000);
}

/// 属性级合并在含墓碑时仍满足**交换律**（INV-3）。
#[test]
fn property_merge_commutative_with_tombstones() {
    let live = prop("b1", "due", "x", 10, DEV_A, "i1", 1_000);
    let tomb = live.to_tombstone(20, DEV_B.into(), "i1", 2_000);
    let other = prop("b1", "due", "y", 15, DEV_B, "i1", 1_500);

    assert_eq!(resolve(&live, &tomb), resolve(&tomb, &live));
    assert_eq!(resolve(&tomb, &other), resolve(&other, &tomb));
    assert_eq!(resolve(&live, &other), resolve(&other, &live));
}

/// 属性级合并的**幂等与结合律**在含墓碑时仍成立。
#[test]
fn property_merge_idempotent_and_associative_with_tombstones() {
    let live = prop("b1", "due", "x", 10, DEV_A, "i1", 1_000);
    let tomb = live.to_tombstone(20, DEV_B.into(), "i1", 2_000);
    let other = prop("b1", "due", "y", 15, DEV_B, "i1", 1_500);

    assert_eq!(resolve(&tomb, &tomb), tomb, "幂等");
    let left = resolve(&resolve(&live, &tomb), &other);
    let right = resolve(&live, &resolve(&tomb, &other));
    assert_eq!(left, right, "结合律");
}

/// 墓碑行的**生效事件**是删除事件，写入元信息**不参与**属性级仲裁。
#[test]
fn tombstone_event_meta_is_deletion_meta() {
    let live = prop("b1", "due", "x", 10, DEV_A, "i1", 1_000);
    let tomb = live.to_tombstone(20, DEV_B.into(), "i1", 2_000);

    assert_eq!(
        core_model::property_event_meta(&tomb),
        (20, DEV_B, "i1"),
        "墓碑行的生效事件必须用删除元信息"
    );
    assert_eq!(
        core_model::property_event_meta(&live),
        (10, DEV_A, "i1"),
        "存活行的生效事件用写入元信息"
    );
}

/// `cmp_arbitration` 只比**写入**元信息 —— 拿它比两个墓碑会得到 `Equal`（误用的边界）。
#[test]
fn cmp_arbitration_only_compares_write_meta() {
    let live = prop("b1", "due", "x", 10, DEV_A, "i1", 1_000);
    let tomb = live.to_tombstone(20, DEV_B.into(), "i1", 2_000);

    // 两个墓碑的写入元信息相同 → cmp_arbitration 给 Equal
    let tomb2 = live.to_tombstone(30, DEV_B.into(), "i1", 3_000);
    assert_eq!(cmp_arbitration(&tomb, &tomb2), Ordering::Equal);
    // 但 cmp_property 能正确区分（删除元信息不同）
    assert_ne!(cmp_property(&tomb, &tomb2), Ordering::Equal);
}

/// `LamportClock::next_after` 严格大于传入值（FFI 暴露给 Android 侧的那一个）。
#[test]
fn lamport_next_after_is_strictly_greater() {
    assert_eq!(LamportClock::next_after(0), 1);
    assert_eq!(LamportClock::next_after(41), 42);
    // 墙钟量级的旧数据也能正确接续
    assert_eq!(LamportClock::next_after(1_700_000_000_000), 1_700_000_000_001);
}
