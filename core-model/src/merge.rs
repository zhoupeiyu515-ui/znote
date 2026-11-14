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
///
/// ⚠️ **本函数只比「写入」的元信息** —— 属性级（含墓碑）的比较用
///    [`cmp_property`]。**两个墓碑用本函数比会得到 `Equal`**（它们的写入元信息
///    已陈旧）→ 那是误用，不是本函数的缺陷。
#[must_use]
pub fn cmp_arbitration(a: &Property, b: &Property) -> Ordering {
    cmp_arbitration_meta(
        (a.lamport, &a.device_id, &a.instance),
        (b.lamport, &b.device_id, &b.instance),
    )
}

/// 仲裁比较器（**元信息版**）—— 只比 `(lamport, device_id, instance)`。
///
/// 与 [`cmp_arbitration`] **共用同一份定义**（D23：客户端与中继必须逐字节一致）。
///
/// **为什么需要这个版本**：传输层（`core-sync`）手里的 op **没有明文 `Property`**，
/// 只有「密文 + 仲裁元信息」—— 而中继也只看得到元信息。
/// 若同步层自己写一份比较器，两处定义迟早漂移 → 收敛性被破坏。
#[must_use]
pub fn cmp_arbitration_meta(a: (u64, &str, &str), b: (u64, &str, &str)) -> Ordering {
    a.0.cmp(&b.0).then(a.1.cmp(b.1)).then(a.2.cmp(b.2))
}

/// 合并两个属性值，返回胜者。**含属性级墓碑**（§3.6.3）。
///
/// ⚠️ 胜者**可能是墓碑**（`deleted == true`）—— 调用方要自己判断显示与否。
///
/// **满足幂等、交换、结合**（INV-2/3/4）：
/// - 仲裁元信息不同时 → [`cmp_property`] 给出严格全序。
/// - 仲裁元信息**完全相同**时 → 只可能来自同一来源的 lamport 复用（INV-5 被破坏）
///   或同一写入的重传副本。这是**异常路径**，但仍必须给出与参数顺序无关的确定结果，
///   否则交换律（INV-3）不成立。兜底规则见 [`Value::total_cmp`]。
#[must_use]
pub fn resolve(a: &Property, b: &Property) -> Property {
    match cmp_property(a, b) {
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
            // ⚠️ 属性级墓碑的墙钟同理 —— 不归一则 resolve(a,b) != resolve(b,a)
            //    （`Property` 的 `PartialEq` 派生包含 `deleted_at`）。
            out.deleted_at = out.deleted_at.min(loser.deleted_at);
            out
        }
    }
}

/// 合并一批属性，返回胜者。空集合返回 `None`。
///
/// 胜者选择规则与 [`resolve`] **完全一致**（返回引用，不做 `ts` 归一——
/// 那只影响返回值的显示字段，不影响谁赢）。
///
/// ⚠️ 胜者**可能是墓碑**（`deleted == true`）。
#[must_use]
pub fn resolve_all<'a>(props: impl IntoIterator<Item = &'a Property>) -> Option<&'a Property> {
    props.into_iter().reduce(|acc, p| match cmp_property(acc, p) {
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
///
/// ⚠️ 返回的 map 里**可能有墓碑**（`deleted == true`）—— 消费方要自己过滤。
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

// ───────────────────── 块级删除状态（§3.3.1 读法 A'）─────────────────────

/// 块级**删除状态**的仲裁元信息 —— `(deleted_lamport, deleted_device, deleted_instance)`。
///
/// ⚠️ **块级状态只由这三个字段仲裁**（`SPEC-core-model.md` §3.3.1）：
/// 「删除」与「恢复」是**同一种事件**（块级状态写入），共用这一条比较器。
///
/// ⚠️ **属性写入不参与**块级删除状态的仲裁 —— 普通编辑**完全不触碰** `Block.deleted`。
/// 这正是 INV-6 成立的原因（迟到的普通编辑不能复活已删的块）。
///
/// ⚠️ **中继必须逐字节照抄这条规则**（relay 是 TS/JS）：
/// 块级状态写入（删除 / 恢复）**一律**用这三个字段仲裁，`lamport` 是 u64
/// → JS 必须用 `BigInt`（`Number` 只安全到 2^53），否则比较结果会错。
#[must_use]
pub fn block_deletion_meta(block: &Block) -> (u64, &str, &str) {
    (
        block.deleted_lamport,
        block.deleted_device.as_str(),
        block.deleted_instance.as_str(),
    )
}

/// 比较两个块的**删除状态** —— **大者胜**（不含墙钟）。
///
/// # 参数
/// - `a` / `b` —— 两个块（**只读它们的删除状态**，其余字段一概不看）。
///
/// # 返回
/// - `Greater` → `a` 的删除状态更新（更大的 `deleted_lamport`）。
/// - `Less`    → `b` 的删除状态更新。
/// - `Equal`   → **元信息全同** → 双方是**同一事件**（INV-5：同一
///   `(device_id, instance)` 的 lamport 严格递增且不复用）→ `deleted` 必然相同
///   → **平手保持先到的值**（幂等），由调用方决定谁是「先到」。
///
/// # 错误
/// 无。纯函数，不失败。
#[must_use]
pub fn cmp_block_deletion(a: &Block, b: &Block) -> Ordering {
    cmp_arbitration_meta(block_deletion_meta(a), block_deletion_meta(b))
}

/// 把 `incoming` 的**块级删除状态**合并进 `current`（§3.3.1 读法 A'）。
///
/// # 规则
///
/// | 情形 | 结果 |
/// |---|---|
/// | `incoming` 三元组**更大** | 采用 `incoming` 的 `deleted` / `deleted_at` / 删除元信息 |
/// | `incoming` 三元组**更小** | 保留 `current`（**迟到的状态写入不能翻转状态**） |
/// | **相等** | 保留 `current`（**保持先到的值** —— 幂等） |
///
/// # 参数
/// - `current` —— 本地当前状态（**平手时它胜出**，即「先到的一方」）。
/// - `incoming` —— 远端（或本地新产生）的**块级状态写入**（删除 / 恢复）。
///
/// # 返回
/// 合并后的块。**只改删除相关的 5 个字段**；`id` / `type_id` / `created_at` /
/// `updated_at` 一律取自 `current` —— 块级元数据的仲裁**尚未定义**
/// （`SPEC-core-model.md` §4.2 末尾）→ 本函数**不碰**它们。
///
/// # 错误
/// 无。纯函数。
///
/// # 为什么属性写进不来
/// 本函数**只接受块级状态写入**；普通编辑在数据模型上与 `Block` 是**两个对象**，
/// **没有任何入口**能把属性写喂进这条仲裁 → INV-6 结构性成立。
#[must_use]
pub fn apply_block_deletion(current: &Block, incoming: &Block) -> Block {
    match cmp_block_deletion(current, incoming) {
        Ordering::Greater => current.clone(),
        Ordering::Less => {
            let mut out = current.clone();
            out.deleted = incoming.deleted;
            out.deleted_at = incoming.deleted_at;
            out.deleted_lamport = incoming.deleted_lamport;
            out.deleted_device = incoming.deleted_device.clone();
            out.deleted_instance = incoming.deleted_instance.clone();
            out
        }
        // 平手 → 保持先到的值（幂等）
        Ordering::Equal => current.clone(),
    }
}

// ───────────────────── 属性级墓碑（§3.6.3）─────────────────────

/// 属性**当前生效事件**的仲裁元信息。
///
/// | 属性状态 | 生效事件 | 仲裁元信息 |
/// |---|---|---|
/// | `deleted == false`（存活） | **写入**事件 | `(lamport, device_id, instance)` |
/// | `deleted == true`（墓碑） | **删除**事件 | `(deleted_lamport, deleted_device, deleted_instance)` |
///
/// ⚠️ **一行只有一个生效事件** —— 墓碑行仍带着「最后一次的值」，但那个值
/// **不参与**属性级仲裁（墓碑行的生效事件是删除事件）。
#[must_use]
pub fn property_event_meta(prop: &Property) -> (u64, &str, &str) {
    if prop.deleted {
        (
            prop.deleted_lamport,
            prop.deleted_device.as_str(),
            prop.deleted_instance.as_str(),
        )
    } else {
        (prop.lamport, prop.device_id.as_str(), prop.instance.as_str())
    }
}

/// 属性级比较器（**含墓碑**）—— `SPEC-core-model.md` §3.6.3。
///
/// # 规则
/// 属性级墓碑与「同属性的写入」是**同一层级** → **走 LWW**：
/// - 生效事件的元信息**大者胜**；
/// - **平手 → 删除不赢，编辑保留**。
///
/// # 与块级规则的差异（**不是不一致，是层级不同**）
/// - **属性级**：墓碑与同属性的写入同层级 → LWW → **再写一次即复活**（Undo 路径，§3.6.5）。
/// - **块级**：墓碑在 `Block` 上，属性写**不触碰**它 → **普通编辑不能复活块**（§3.3.1）。
///
/// ⚠️ **中继必须逐字节照抄这条规则**（relay 是 TS/JS）：
/// ① 墓碑与写入**同层级**，比 (lamport, device_id, instance)；
/// ② **平手时删除不赢**；③ `lamport` 是 u64 → JS 必须用 `BigInt`。
///
/// # 与 [`cmp_arbitration`] 的区别（**别用错**）
/// [`cmp_arbitration`] 只比**写入**元信息，是 D23 的中继照抄对象；
/// **本函数**才是属性级（含墓碑）的比较器。两个墓碑用
/// [`cmp_arbitration`] 比会得到错误结果（写入元信息已陈旧）。
#[must_use]
pub fn cmp_property(a: &Property, b: &Property) -> Ordering {
    match cmp_arbitration_meta(property_event_meta(a), property_event_meta(b)) {
        Ordering::Greater => Ordering::Greater,
        Ordering::Less => Ordering::Less,
        // 平手 → 删除不赢，编辑保留（§3.6.3）
        Ordering::Equal => match (a.deleted, b.deleted) {
            (false, true) => Ordering::Greater,
            (true, false) => Ordering::Less,
            // 两边同为墓碑或同为存活 → 元信息全同 → 由调用方按值兜底
            _ => Ordering::Equal,
        },
    }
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

    /// 从 `max_seen` 恢复后取下一个 lamport —— **严格大于 `max_seen`**。
    ///
    /// ⚠️ **这是 FFI 暴露给 Android 侧的那一个** —— Android 侧要恢复一个被删的条目 /
    ///    属性时，必须拿到一个**严格大于删除时**的 lamport（§3.6.3 / §3.6.5），
    ///    否则恢复会被旧墓碑压过 → 用户点「撤销」没反应。
    ///    墙钟毫秒做不到这一点（同毫秒平手 / 时钟回拨）→ 规则必须在这里。
    ///
    /// @param max_seen 此前观察到的最大 lamport（通常是本地所有写入的最大值）
    ///
    /// # 错误
    /// 无。纯函数。
    #[must_use]
    pub fn next_after(max_seen: u64) -> u64 {
        let mut clock = Self::new();
        clock.restore(max_seen);
        clock.next_lamport()
    }

    /// 从本地已持久化的最大 lamport 恢复。**重启后不得归零**（边界用例 6）。
    pub fn restore(&mut self, max_seen: u64) {
        self.observe(max_seen);
    }
}
