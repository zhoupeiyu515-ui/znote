//! 仲裁比较器（D23）的测试。
//!
//! 权威规格见 `docs/SPEC-core-model.md` §3.2。
//! 重点覆盖三件事：
//! 1. **墙钟不参与仲裁**（`ts` 只用于显示）
//! 2. **tiebreak 深水区**——仲裁元信息完全相同时，合并仍满足交换律
//! 3. `cmp_arbitration` 的**全序性质**（反对称 + 传递）

use core_model::{
    cmp_arbitration, cmp_deletion_vs_prop, deletion_wins, merge_maps, resolve, resolve_all,
    Block, Property, Value,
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

// ───────────────────────── 墙钟不参与仲裁 ─────────────────────────

/// 仲裁元信息相同、只有墙钟不同时 → 胜者由 `device_id` 决定，**不是**由 `ts` 决定。
///
/// 构造上刻意让两种实现给出**相反**的答案：
/// `a` 的 `ts` 更大（若墙钟参与仲裁则 `a` 赢），但 `a` 的 `device_id` 更小
/// （按仲裁规则则 `b` 赢）。断言 `b` 赢 → 证明墙钟没参与。
#[test]
fn wall_clock_does_not_participate_in_arbitration() {
    let a = prop("b1", "body", "A", 10, DEV_A, "i1", 5_000);
    let b = prop("b1", "body", "B", 10, DEV_B, "i1", 100);

    assert_eq!(
        resolve(&a, &b).value,
        Value::Text("B".into()),
        "wall clock must not decide the winner"
    );
    assert_eq!(cmp_arbitration(&a, &b), Ordering::Less);
}

/// 仲裁元信息完全相同（只有 `ts` 不同）→ 比较器返回 `Equal`。
#[test]
fn arbitration_ignores_ts_entirely() {
    let a = prop("b1", "body", "A", 10, DEV_A, "i1", 100);
    let b = prop("b1", "body", "B", 10, DEV_A, "i1", 5_000);

    assert_eq!(cmp_arbitration(&a, &b), Ordering::Equal);
}

/// 删除 vs 编辑的仲裁同样不含墙钟：`deleted_at` 更大不构成优势。
#[test]
fn deletion_arbitration_ignores_wall_clock() {
    let mut block = Block::new("b1".into(), "todo".into(), 1_000);
    block.deleted = true;
    block.deleted_at = 9_999; // 墙钟很大
    block.deleted_lamport = 5; // 但 lamport 小
    block.deleted_device = DEV_A.into();
    block.deleted_instance = "i1".into();

    let edit = prop("b1", "body", "B 改的", 10, DEV_B, "i1", 100);
    assert_eq!(cmp_deletion_vs_prop(&block, &edit), Ordering::Less);
    assert!(
        !deletion_wins(&block, &edit),
        "lamport 更大的编辑应胜出，尽管删除的墙钟更晚"
    );
}

/// 反向：删除的 lamport 更大时删除胜出，哪怕它的墙钟更早。
#[test]
fn deletion_wins_on_lamport_not_wall_clock() {
    let mut block = Block::new("b1".into(), "todo".into(), 1_000);
    block.deleted = true;
    block.deleted_at = 100; // 墙钟更早
    block.deleted_lamport = 20; // lamport 更大
    block.deleted_device = DEV_A.into();
    block.deleted_instance = "i1".into();

    let edit = prop("b1", "body", "B 改的", 10, DEV_B, "i1", 9_000);
    assert!(deletion_wins(&block, &edit));
}

// ───────────────────────── tiebreak 深水区 ─────────────────────────

/// 仲裁元信息完全相同、只有值不同时 → 合并结果**与参数顺序无关**。
///
/// 这正是旧实现违反 INV-3 的那个边界：旧 `cmp_prop` 在元数据全同时返回 `Equal`，
/// `resolve` 于是按参数顺序取，交换律不成立。
#[test]
fn identical_metadata_still_resolves_symmetrically() {
    let a = prop("b1", "body", "a", 10, DEV_A, "i1", 1_000);
    let b = prop("b1", "body", "b", 10, DEV_A, "i1", 5_000);

    assert_eq!(cmp_arbitration(&a, &b), Ordering::Equal);
    assert_eq!(
        resolve(&a, &b),
        resolve(&b, &a),
        "元数据全同时也必须满足交换律（INV-3）"
    );
}

/// 值也相同时 → 结果完全一致（含 `ts` 归一）。
#[test]
fn identical_metadata_and_value_resolves_to_same_property() {
    let a = prop("b1", "body", "same", 10, DEV_A, "i1", 1_000);
    let b = prop("b1", "body", "same", 10, DEV_A, "i1", 5_000);

    assert_eq!(resolve(&a, &b), resolve(&b, &a));
    // ts 归一到较小者 → 结果不再依赖传入顺序
    assert_eq!(resolve(&a, &b).ts, 1_000);
}

/// INV-2 / INV-3 / INV-4 在「元数据全同、只有值不同」的边界上**依然成立**。
///
/// 穷举 3 个候选的全部 6 种排列，断言最终胜者一致。
#[test]
fn invariants_hold_when_metadata_is_identical() {
    let candidates = [
        prop("b1", "body", "a", 10, DEV_A, "i1", 3_000),
        prop("b1", "body", "b", 10, DEV_A, "i1", 1_000),
        prop("b1", "body", "c", 10, DEV_A, "i1", 2_000),
    ];
    let permutations: [[usize; 3]; 6] = [
        [0, 1, 2],
        [0, 2, 1],
        [1, 0, 2],
        [1, 2, 0],
        [2, 0, 1],
        [2, 1, 0],
    ];

    let mut winners = Vec::new();
    for p in permutations {
        let merged = resolve(&resolve(&candidates[p[0]], &candidates[p[1]]), &candidates[p[2]]);
        winners.push(merged);
    }
    for w in &winners {
        assert_eq!(*w, winners[0], "合并结果不得依赖输入顺序");
    }
}

/// `resolve_all` 与 `resolve` 选出同一个胜者。
#[test]
fn resolve_all_agrees_with_resolve() {
    let a = prop("b1", "body", "a", 10, DEV_A, "i1", 1_000);
    let b = prop("b1", "body", "b", 10, DEV_A, "i1", 5_000);
    let c = prop("b1", "body", "c", 12, DEV_B, "i1", 2_000);

    let all = resolve_all([&a, &b, &c]).expect("非空集合");
    let chained = resolve(&resolve(&a, &b), &c);
    assert_eq!(all.value, chained.value);
    assert_eq!(all.lamport, chained.lamport);
}

/// 跨字段合并在元数据全同的字段上也保持对称。
#[test]
fn merge_maps_is_symmetric_on_identical_metadata() {
    let a = prop("b1", "body", "a", 10, DEV_A, "i1", 1_000);
    let b = prop("b1", "body", "b", 10, DEV_A, "i1", 5_000);

    let left = merge_maps(&map_of(a.clone()), &map_of(b.clone()));
    let right = merge_maps(&map_of(b), &map_of(a));
    assert_eq!(left, right, "map 级别的合并也必须交换律成立");
}

// ───────────────────────── 全序性质 ─────────────────────────

/// 反对称性：`cmp(a, b) == cmp(b, a).reverse()`。
#[test]
fn arbitration_is_antisymmetric() {
    let items = [
        prop("b1", "body", "A", 10, DEV_A, "i1", 1_000),
        prop("b1", "body", "B", 10, DEV_B, "i1", 5_000),
        prop("b1", "body", "C", 10, DEV_A, "i2", 1_000),
        prop("b1", "body", "D", 12, DEV_A, "i1", 1_000),
    ];
    for x in &items {
        for y in &items {
            assert_eq!(
                cmp_arbitration(x, y),
                cmp_arbitration(y, x).reverse(),
                "cmp_arbitration 必须反对称"
            );
        }
    }
}

/// 传递性：`a < b` 且 `b < c` → `a < c`。
#[test]
fn arbitration_is_transitive() {
    let items = [
        prop("b1", "body", "A", 10, DEV_A, "i1", 1_000),
        prop("b1", "body", "B", 10, DEV_B, "i1", 1_000),
        prop("b1", "body", "C", 10, DEV_A, "i2", 1_000),
        prop("b1", "body", "D", 11, DEV_A, "i1", 1_000),
    ];
    for x in &items {
        for y in &items {
            for z in &items {
                if cmp_arbitration(x, y) == Ordering::Less
                    && cmp_arbitration(y, z) == Ordering::Less
                {
                    assert_eq!(
                        cmp_arbitration(x, z),
                        Ordering::Less,
                        "cmp_arbitration 必须传递"
                    );
                }
            }
        }
    }
}

// ───────────────────────── Value::total_cmp ─────────────────────────

/// `total_cmp` 是确定全序：反对称、自反、传递。
#[test]
fn value_total_cmp_is_a_total_order() {
    let values = [
        Value::Text("a".into()),
        Value::Text("b".into()),
        Value::Num(-1.0),
        Value::Num(0.0),
        Value::Num(f64::NAN),
        Value::Bool(false),
        Value::Bool(true),
        Value::Date("2026-01-01".into()),
        Value::Tags(vec!["x".into()]),
        Value::Ref(vec!["01J".into()]),
        Value::Enum("inbox".into()),
    ];

    for x in &values {
        assert_eq!(x.total_cmp(x), Ordering::Equal, "自反性");
        for y in &values {
            assert_eq!(
                x.total_cmp(y),
                y.total_cmp(x).reverse(),
                "反对称性：{x:?} vs {y:?}"
            );
        }
    }
}

/// `NaN` 与 `-0.0` 在 `total_cmp` 下有确定位置（普通 `f64` 比较给不出）。
#[test]
fn total_cmp_handles_nan_and_negative_zero() {
    let nan = Value::Num(f64::NAN);
    let one = Value::Num(1.0);
    let neg_zero = Value::Num(-0.0);
    let zero = Value::Num(0.0);

    // 方向不写死（IEEE 754 totalOrder 把正 NaN 放在最大端），但必须**确定且反对称**
    assert_ne!(nan.total_cmp(&one), Ordering::Equal);
    assert_eq!(nan.total_cmp(&one), one.total_cmp(&nan).reverse());

    assert_ne!(neg_zero.total_cmp(&zero), Ordering::Equal);
    assert_eq!(neg_zero.total_cmp(&zero), zero.total_cmp(&neg_zero).reverse());
}

/// 跨变体比较有固定次序（声明序）。
#[test]
fn total_cmp_orders_variants_consistently() {
    assert_eq!(
        Value::Text("z".into()).total_cmp(&Value::Num(0.0)),
        Ordering::Less
    );
    assert_eq!(
        Value::Bool(true).total_cmp(&Value::Date("x".into())),
        Ordering::Less
    );
    assert_eq!(
        Value::Tags(vec![]).total_cmp(&Value::Ref(vec![])),
        Ordering::Less
    );
    assert_eq!(
        Value::Ref(vec![]).total_cmp(&Value::Enum("a".into())),
        Ordering::Less
    );
}
