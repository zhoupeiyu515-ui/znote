//! 本地 oplog 的增长与背压 —— **SPEC-core-sync.md §4.4** + **SPEC-core-model.md §3.4.1**。
//!
//! ## 两件事
//!
//! | | 做什么 |
//! |---|---|
//! | [`evaluate`] | **背压判定** —— 磁盘紧张时暂停同步，但**捕获永远可用**（P1） |
//! | `SyncState::compact` | **compaction** —— oplog 只增不减（D24）→ 必须折叠 |
//!
//! ## compaction 为什么只能丢「链的前缀」
//!
//! op 的 `prev_hash` 是**签名覆盖**的（`SPEC-core-crypto.md` §3.6）—— 链一旦成立就改不了。
//! 丢掉链**中间**的 op → 后面的 op 的 `prev_hash` 指向一个不存在的 op → **验链断裂**
//! → 用户看到「中继数据被篡改」的**假告警**（那比没有告警更糟 —— 会训练用户忽略告警）。
//!
//! 所以 compaction 只丢**每条设备链的连续前缀**，并把折叠点记进
//! `SyncState::folded_head` —— 验链起点改用它，链仍然自洽。
//!
//! ## 保留规则（SPEC-core-model §3.4.1）
//!
//! 对每个 `(block_id, key)`：
//!
//! 1. **胜者**必须保留（按 `core_model::cmp_arbitration_meta` 得出）
//! 2. **每个 `device_id` 的最新版本**必须保留
//! 3. **所有墓碑**必须保留（D14：墓碑永不清理）
//!
//! 丢弃的只有：**同一 `device_id` 的更早版本**（被自己后续覆盖的中间过程），
//! 且**已被中继确认**（未确认的绝不能丢 —— 那会丢数据）。

use std::collections::{BTreeMap, BTreeSet};

use crate::op::{signature_hash, OpKind, SyncOp, PREV_HASH_LEN};
use crate::state::OpId;

/// 磁盘压力等级 —— **对应 §4.4 的三档阈值**。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, PartialOrd, Ord)]
pub enum PressureLevel {
    /// 正常 —— 不做任何处置。
    #[default]
    Normal,
    /// oplog 过大 —— 强制 compaction + 暂停附件上传（**弱提示**）。
    Compact,
    /// 剩余磁盘不足 —— 暂停附件上传（**中提示**）。
    AttachmentsPaused,
    /// 剩余磁盘严重不足 —— **暂停一切同步**（**强提示**）；**捕获仍可用**。
    SyncPaused,
}

/// 背压阈值（§4.4 的建议初值）。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct BackpressurePolicy {
    /// oplog 占用超过此值 → 强制 compaction。
    pub oplog_compact_bytes: u64,
    /// 剩余磁盘低于此值 → 暂停附件上传。
    pub disk_pause_attachments_bytes: u64,
    /// 剩余磁盘低于此值 → 暂停一切同步。
    pub disk_pause_sync_bytes: u64,
}

impl Default for BackpressurePolicy {
    fn default() -> Self {
        Self {
            oplog_compact_bytes: 200 * 1024 * 1024,
            disk_pause_attachments_bytes: 500 * 1024 * 1024,
            disk_pause_sync_bytes: 100 * 1024 * 1024,
        }
    }
}

/// 背压判定结果。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Pressure {
    /// 压力等级。
    pub level: PressureLevel,
    /// 是否应触发 compaction。
    pub should_compact: bool,
    /// 是否应暂停附件上传。
    pub pause_attachments: bool,
    /// 是否应暂停一切同步。
    pub pause_sync: bool,
    /// **用户可见文案**（§4.4 的三档提示）；`Normal` 时为空。
    pub message: &'static str,
}

impl Pressure {
    /// 无压力。
    const NORMAL: Self = Self {
        level: PressureLevel::Normal,
        should_compact: false,
        pause_attachments: false,
        pause_sync: false,
        message: "",
    };
}

/// 背压判定 —— **纯函数**（磁盘数字由调用方给：Android 从 `StatFs` 取）。
///
/// @param oplog_bytes 本地 oplog 占用字节数
/// @param free_disk_bytes 设备剩余可用磁盘字节数
/// @param policy 阈值策略
#[must_use]
pub fn evaluate(
    oplog_bytes: u64,
    free_disk_bytes: u64,
    policy: &BackpressurePolicy,
) -> Pressure {
    let oplog_too_big = oplog_bytes > policy.oplog_compact_bytes;

    // ⚠️ **从最严的一档往下判** —— 磁盘严重不足时，oplog 超阈值也不能继续写。
    if free_disk_bytes < policy.disk_pause_sync_bytes {
        // 磁盘 < 100MB：**不做 compaction** —— 重写 oplog 本身就是一次大写入，
        // 磁盘告急时那正是最容易写坏 SQLite 的操作。先停同步，等用户清空间。
        return Pressure {
            level: PressureLevel::SyncPaused,
            should_compact: false,
            pause_attachments: true,
            pause_sync: true,
            message: "磁盘空间不足，同步已暂停（捕获不受影响）",
        };
    }

    if free_disk_bytes < policy.disk_pause_attachments_bytes {
        return Pressure {
            level: PressureLevel::AttachmentsPaused,
            // 磁盘还有 100MB 余量时，折叠 oplog 是安全的 —— 磁盘紧但 oplog 也大就一起做。
            should_compact: oplog_too_big,
            pause_attachments: true,
            pause_sync: false,
            message: "磁盘空间不足，附件暂不上传",
        };
    }

    if oplog_too_big {
        return Pressure {
            level: PressureLevel::Compact,
            should_compact: true,
            // 整理期间先别往磁盘上堆附件
            pause_attachments: true,
            pause_sync: false,
            message: "本地历史正在整理",
        };
    }

    Pressure::NORMAL
}

/// compaction 计划 —— 哪些 op 可丢、折叠点在哪。
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct CompactionPlan {
    /// 要丢弃的 op 在 oplog 中的下标（升序）。
    pub drop_indices: Vec<usize>,
    /// 每台设备的**折叠点** —— 被丢弃前缀最后一条 op 的签名哈希。
    ///
    /// 保留段第一条 op 的 `prev_hash` 正好等于它 → 验链起点用它，链仍然自洽。
    pub folded_heads: BTreeMap<String, [u8; PREV_HASH_LEN]>,
}

/// 算出 compaction 计划。
///
/// @param oplog 本地 oplog（**按存储顺序**）
/// @param confirmed 已被中继确认的 op
/// @param rejected 被中继永久拒绝的 op（**永远保留** —— §2.3：被拒的 op 绝不能删）
pub(crate) fn plan(
    oplog: &[SyncOp],
    confirmed: &BTreeSet<OpId>,
    rejected: &BTreeSet<OpId>,
) -> CompactionPlan {
    let keep = must_keep(oplog, confirmed, rejected);

    // 按**写入设备**分组（删除事件的 `device_id` 字段为空，必须用 `author_device`）
    let mut by_device: BTreeMap<&str, Vec<usize>> = BTreeMap::new();
    for (i, op) in oplog.iter().enumerate() {
        by_device
            .entry(op.author_device())
            .or_default()
            .push(i);
    }

    let mut drop_indices = Vec::new();
    let mut folded_heads = BTreeMap::new();

    for (device_id, mut indices) in by_device {
        // 链序 = `(lamport, instance)` —— 与 `verify::verify_device_chain` 的排序一致
        indices.sort_by_key(|&i| {
            let op = &oplog[i];
            let (lamport, _, instance) = op.arbitration_meta();
            (lamport, instance.to_owned())
        });

        // **只丢连续前缀** —— 链中间挖洞会断链（见模块文档）
        let mut dropped_here: Vec<usize> = Vec::new();
        for &i in &indices {
            if keep.contains(&OpId::of(&oplog[i])) {
                break; // 遇到必须保留的 → 前缀到此为止，后面的原样保留
            }
            dropped_here.push(i);
        }

        if let Some(&last) = dropped_here.last() {
            // 折叠点 = 被丢弃前缀最后一条的签名哈希
            folded_heads.insert(device_id.to_owned(), signature_hash(&oplog[last].signature));
            drop_indices.extend(dropped_here);
        }
    }

    drop_indices.sort_unstable();
    CompactionPlan {
        drop_indices,
        folded_heads,
    }
}

/// 算出**必须保留**的 op（SPEC-core-model §3.4.1 的三条规则 + 未确认保护）。
fn must_keep(
    oplog: &[SyncOp],
    confirmed: &BTreeSet<OpId>,
    rejected: &BTreeSet<OpId>,
) -> BTreeSet<OpId> {
    let mut keep: BTreeSet<OpId> = BTreeSet::new();

    // 按 `(block_id, key)` 分组 —— 墓碑的 key 为空串，与属性写天然分开
    let mut groups: BTreeMap<(&str, &str), Vec<&SyncOp>> = BTreeMap::new();
    for op in oplog {
        groups
            .entry((op.block_id.as_str(), op.key.as_str()))
            .or_default()
            .push(op);
    }

    for ops in groups.values() {
        // 规则 3：**所有墓碑**必须保留（D14：墓碑永不清理）
        //
        // ⚠️ 判据是**形态**而非 `deleted` 布尔：块级状态写入（删除 **或恢复**）全部保留 ——
        //    恢复事件也是「块级状态」，丢了就再也复活不了。
        //    （旧写法 `op.deleted` 在有恢复 op 时会漏判。）
        if ops.iter().any(|op| op.kind() == OpKind::BlockState) {
            for op in ops {
                keep.insert(OpId::of(op));
            }
            continue;
        }

        // 规则 1：**胜者**必须保留
        if let Some(winner) = best(ops) {
            keep.insert(OpId::of(winner));
        }

        // 规则 2：**每个 `device_id` 的最新版本**必须保留
        let mut per_device: BTreeMap<&str, &SyncOp> = BTreeMap::new();
        for op in ops {
            per_device
                .entry(op.author_device())
                .and_modify(|cur| {
                    if core_model::cmp_arbitration_meta(op.arbitration_meta(), cur.arbitration_meta())
                        == std::cmp::Ordering::Greater
                    {
                        *cur = op;
                    }
                })
                .or_insert(op);
        }
        for op in per_device.values() {
            keep.insert(OpId::of(op));
        }
    }

    // ⚠️ **未确认的绝不能丢** —— 那会丢数据（还没推上去的本地记录）。
    //    被中继永久拒绝的也保留（§2.3：被拒的 op 绝不能删，它是"为什么被拒"的唯一证据）。
    for op in oplog {
        let id = OpId::of(op);
        if !confirmed.contains(&id) || rejected.contains(&id) {
            keep.insert(id);
        }
    }

    keep
}

/// 取仲裁胜者（`cmp_arbitration_meta` 最大者）。
///
/// ⚠️ 相同元信息时取**先出现**的 —— `max_by` 会取最后一个，那会让结果依赖容器顺序。
fn best<'a>(ops: &'a [&'a SyncOp]) -> Option<&'a SyncOp> {
    let mut iter = ops.iter();
    let mut best = *iter.next()?;
    for op in iter {
        if core_model::cmp_arbitration_meta(op.arbitration_meta(), best.arbitration_meta())
            == std::cmp::Ordering::Greater
        {
            best = op;
        }
    }
    Some(best)
}
