//! 合并算法：per-field LWW + 写入者分区。
//!
//! 权威规格见 `docs/SPEC-core-model.md`（§3 时间与合并）。
//!
//! **核心原则**：
//! 1. 合并粒度是**属性**（字段），不是块。两个设备改同一块的不同字段，两边都保留。
//! 2. 仲裁是**全序**比较（[`cmp_arbitration`]），这是合并满足结合律 → 收敛的前提。
//!    客户端与中继**必须用同一份规则**（D23）。
//! 3. 写入者分区（`Writer`）在**校验层**拦截冲突，不依赖合并算法兜底。

use crate::types::{Block, Property};
use std::cmp::Ordering;
use std::collections::BTreeMap;

/// 仲裁比较器（**唯一权威定义**，D23）。
///
/// 顺序：`lamport` → `device_id` → `instance`。
///
/// **为什么不含墙钟 `ts`**：
/// 1. **服务端只能比明文**——`value` 是密文，中继看不到；`ts` 虽然可见，
///    但**中继能改写它**（回拨或直接改值）→ 墙钟一旦参与仲裁，中继就能操纵胜负。
/// 2. **墙钟会回拨**——回拨后写入的值会输给先前的，违反「后写的赢」的直觉。
/// 3. **「后写的赢」本来就由 lamport 保证**——同一实例 lamport 严格递增（INV-5），
///    收到远端后本地 lamport 必然更大。
///
/// **全序前提**（即 INV-5）：同一 `(device_id, instance)` 的 lamport 严格递增且不复用。
/// 在此前提下，本比较器对来自不同来源的写入构成**严格全序**。
///
/// ⚠️ **中继必须逐字节照抄这份规则**（relay 是 TS/JS）：
/// `lamport` 是 u64，而 **JS Number 只能安全表示 2^53** → 必须用 `BigInt`，
/// 否则比较结果会错。
///
/// 见 `docs/DESIGN-decisions.md` D23、`docs/SPEC-core-model.md` §3.2。
#[must_use]
pub fn cmp_arbitration(a: &Property, b: &Property) -> Ordering {
    a.lamport
        .cmp(&b.lamport)
        .then(a.device_id.cmp(&b.device_id))
        .then(a.instance.cmp(&b.instance))
}

/// 合并两个属性值，返回胜者。
///
/// **满足幂等、交换、结合**（INV-2/3/4）：
/// - 仲裁元信息不同时 → [`cmp_arbitration`] 给出严格全序。
/// - 仲裁元信息**完全相同**时 → 只可能来自同一来源的 lamport 复用（INV-5 被破坏）
///   或同一写入的重传副本。这是**异常路径**，但仍必须给出与参数顺序无关的确定结果，
///   否则交换律（INV-3）不成立。兜底规则见 [`Value::total_cmp`]。
#[must_use]
pub fn resolve(a: &Property, b: &Property) -> Property {
    match cmp_arbitration(a, b) {
        Ordering::Greater => a.clone(),
        Ordering::Less => b.clone(),
        Ordering::Equal => {
            // 仲裁元信息全同：按值取定序，并把 ts 归一到较小者，
            // 保证 resolve(a, b) 与 resolve(b, a) **完全相等**（含 ts 字段）。
            let (winner, loser) = if b.value.total_cmp(&a.value) == Ordering::Greater {
                (b, a)
            } else {
                (a, b)
            };
            let mut out = winner.clone();
            out.ts = out.ts.min(loser.ts);
            out
        }
    }
}

/// 合并一批属性，返回胜者。空集合返回 `None`。
///
/// 胜者选择规则与 [`resolve`] **完全一致**（返回引用，不做 `ts` 归一——
/// 那只影响返回值的显示字段，不影响谁赢）。
#[must_use]
pub fn resolve_all<'a>(props: impl IntoIterator<Item = &'a Property>) -> Option<&'a Property> {
    props.into_iter().reduce(|acc, p| match cmp_arbitration(acc, p) {
        Ordering::Greater => acc,
        Ordering::Less => p,
        Ordering::Equal => {
            if p.value.total_cmp(&acc.value) == Ordering::Greater {
                p
            } else {
                acc
            }
        }
    })
}

/// 合并两张「属性 key → 属性值」映射。
///
/// 这是客户端同步时对**不同属性**的合并入口：两个设备改同一块的
/// `body` 与 `due`，合并后两个字段都在（边界用例 1）。
#[must_use]
pub fn merge_maps(
    a: &BTreeMap<String, Property>,
    b: &BTreeMap<String, Property>,
) -> BTreeMap<String, Property> {
    let mut out = a.clone();
    for (key, incoming) in b {
        match out.get(key) {
            Some(existing) => {
                out.insert(key.clone(), resolve(existing, incoming));
            }
            None => {
                out.insert(key.clone(), incoming.clone());
            }
        }
    }
    out
}

/// 比较「删除事件」与「属性写入」两个事件的大小。
///
/// 删除事件携带自己的 lamport / 设备 / 实例，与属性写入用**同一套**仲裁规则
/// （[`cmp_arbitration`]）比较，从而决定「块被删」与「块被编辑」冲突时谁赢
/// （边界用例 3）。
///
/// **同样不含墙钟**：`deleted_at` 与 `prop.ts` 都只是显示字段。
/// 元数据全同时删除**不赢**（`deletion_wins` 要求严格 `Greater`）→ 编辑保留，
/// 结果与比较方向无关，是确定的。
#[must_use]
pub fn cmp_deletion_vs_prop(block: &Block, prop: &Property) -> Ordering {
    (
        block.deleted_lamport,
        block.deleted_device.as_str(),
        block.deleted_instance.as_str(),
    )
        .cmp(&(
            prop.lamport,
            prop.device_id.as_str(),
            prop.instance.as_str(),
        ))
}

/// 删除是否胜过这次编辑。
///
/// **删除永远不会被自动复活**（INV-6）：墓碑存在期间，
/// 任何 lamport 更小的编辑都无法清除 `deleted`。
#[must_use]
pub fn deletion_wins(block: &Block, prop: &Property) -> bool {
    block.deleted && cmp_deletion_vs_prop(block, prop) == Ordering::Greater
}

/// 逻辑时钟（Lamport clock）。
///
/// **正确性依赖两点**：
/// 1. 计数**不得回退**。收到远端 lamport 后本地时钟必须大于它。
/// 2. 计数**必须持久化**。设备重启后从本地已存 op 的最大值恢复，
///    否则新写入会被旧 op 压制——这是同步系统最经典的静默 bug。
#[derive(Debug, Default, Clone, PartialEq, Eq)]
pub struct LamportClock {
    counter: u64,
}

impl LamportClock {
    /// 创建一个时钟。
    #[must_use]
    pub fn new() -> Self {
        Self { counter: 0 }
    }

    /// 分配下一个 lamport（本地写入时调用）。
    pub fn next_lamport(&mut self) -> u64 {
        self.counter = self.counter.saturating_add(1);
        self.counter
    }

    /// 观察一个远端 lamport。
    ///
    /// **不自行 +1**：观察本身不产生写入。随后的 `next()` 会保证
    /// 新值严格大于所有已观察到的远端值。
    pub fn observe(&mut self, remote: u64) {
        if remote > self.counter {
            self.counter = remote;
        }
    }

    /// 当前时钟值。
    #[must_use]
    pub fn current(&self) -> u64 {
        self.counter
    }

    /// 从本地已持久化的最大 lamport 恢复。**重启后不得归零**（边界用例 6）。
    pub fn restore(&mut self, max_seen: u64) {
        self.observe(max_seen);
    }
}
