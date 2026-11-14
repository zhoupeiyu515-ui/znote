//! 仲裁比较器（D23）的测试。
//!
//! 权威规格见 `docs/SPEC-core-model.md` §3.2。
//! 重点覆盖三件事：
//! 1. **墙钟不参与仲裁**（`ts` 只用于显示）
//! 2. **tiebreak 深水区**——仲裁元信息完全相同时，合并仍满足交换律
//! 3. `cmp_arbitration` 的**全序性质**（反对称 + 传递）

use core_model::{
    cmp_arbitration, cmp_block_deletion, cmp_property, merge_maps, resolve, resolve_all, Block,
    Property, Value,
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

/// 造一个**块级状态写入**（`deleted=false` 即恢复）。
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

/// 块级删除状态的仲裁同样不含墙钟：`deleted_at` 更大不构成优势。
///
/// ⚠️ v1.8 改写：旧版断言的是「删除 vs 属性编辑」的比较（读法 B，已被 D27 否决）。
/// 现行语义：块级删除状态**只与块级状态写入**比较（§3.3.1）。
#[test]
fn deletion_arbitration_ignores_wall_clock() {
    // 删除：墙钟很大但 lamport 小
    let deleted = deleted_block("b1", 5, DEV_A, "i1", 9_999);
    // 恢复：墙钟更早但 lamport 更大
    let restore = block_state("b1", false, 20, DEV_B, "i1", 100);

    assert_eq!(
        cmp_block_deletion(&deleted, &restore),
        Ordering::Less,
        "lamport 更大的恢复应胜出，尽管删除的墙钟更晚"
    );
}

/// 反向：块级删除状态的 lamport 更大时删除胜出，哪怕它的墙钟更早。
#[test]
fn deletion_wins_on_lamport_not_wall_clock() {
    // 删除：墙钟更早但 lamport 更大
    let deleted = deleted_block("b1", 20, DEV_A, "i1", 100);
    // 恢复：墙钟更晚但 lamport 更小
    let restore = block_state("b1", false, 10, DEV_B, "i1", 9_000);

    assert_eq!(cmp_block_deletion(&deleted, &restore), Ordering::Greater);
}

/// 属性级比较器**反对称**（含墓碑）。
#[test]
fn property_comparison_is_antisymmetric() {
    let live = prop("b1", "due", "x", 10, DEV_A, "i1", 1_000);
    let tomb = live.to_tombstone(20, DEV_B.into(), "i1", 2_000);
    let other = prop("b1", "due", "y", 15, DEV_B, "i1", 1_500);

    for x in [&live, &tomb, &other] {
        for y in [&live, &tomb, &other] {
            assert_eq!(
                cmp_property(x, y),
                cmp_property(y, x).reverse(),
                "cmp_property 必须反对称"
            );
        }
    }
}

/// 属性级比较器**传递**（含墓碑）。
#[test]
fn property_comparison_is_transitive() {
    let live = prop("b1", "due", "x", 10, DEV_A, "i1", 1_000);
    let tomb = live.to_tombstone(20, DEV_B.into(), "i1", 2_000);
    let other = prop("b1", "due", "y", 15, DEV_B, "i1", 1_500);

    for x in [&live, &tomb, &other] {
        for y in [&live, &tomb, &other] {
            for z in [&live, &tomb, &other] {
                if cmp_property(x, y) == Ordering::Less
                    && cmp_property(y, z) == Ordering::Less
                {
                    assert_eq!(
                        cmp_property(x, z),
                        Ordering::Less,
                        "cmp_property 必须传递"
                    );
                }
            }
        }
    }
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
