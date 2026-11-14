//! 本地同步状态 —— **oplog / 状态表 / 游标 / 两个链头锚点**。
//!
//! 规格见 [`SPEC-core-sync.md`](../../docs/SPEC-core-sync.md) §1.3。
//!
//! | 状态 | 性质 | 作用 |
//! |---|---|---|
//! | **oplog** | **唯一可信的真相**（D24） | 中继被删光后重建的唯一来源；换机带走 |
//! | **状态表** | 派生视图 | 当前值（供 UI 读）；可从 oplog 重放重建 |
//! | **cursor** | 拉取游标 | 中继 `rev` 水位 |
//!
//! ## 两个链头锚点（**不能合并成一个**）
//!
//! | 锚点 | 含义 |
//! |---|---|
//! | `chain_head`（上链锚点） | 本设备**最后一条已产生**的 op 的签名哈希 |
//! | `verified_head`（验证锚点） | 本设备**已从中继验证过**的最后一条 op 的签名哈希 |
//!
//! 本地离线产生了新 op（未推送）时 `chain_head` 已推进，但中继侧还停在旧的
//! `verified_head` —— 若只有一个锚点，从中继拉回自己的历史 op 会因为
//! "起点与锚点不符"而**误判为中继篡改**（假告警）。
//! **合并两个锚点会产生假阳性断链告警** —— 那会直接训练用户忽略告警，比没有告警更糟。

use std::collections::{BTreeMap, BTreeSet};

use crate::op::{OpKind, SyncOp, GENESIS_PREV_HASH, PREV_HASH_LEN};

/// op 的身份 —— 用于确认集合与去重。
#[derive(Clone, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub struct OpId {
    /// 所属块。
    pub block_id: String,
    /// 属性键（删除事件为空）。
    pub key: String,
    /// 仲裁用的逻辑时钟。
    pub lamport: u64,
    /// 写入设备。
    pub device_id: String,
    /// 设备实例。
    pub instance: String,
}

impl OpId {
    /// 从 op 提取身份。
    #[must_use]
    pub fn of(op: &SyncOp) -> Self {
        let (lamport, device_id, instance) = op.arbitration_meta();
        Self {
            block_id: op.block_id.clone(),
            key: op.key.clone(),
            lamport,
            device_id: device_id.to_owned(),
            instance: instance.to_owned(),
        }
    }
}

/// 本地同步状态。
#[derive(Debug, Clone)]
pub struct SyncState {
    /// 库（vault）标识 —— 进 AAD，不可跨库混用。
    vault_id: String,
    /// 本设备标识。
    device_id: String,
    /// 本设备实例。
    instance: String,
    /// **append-only 的本地 op 日志** —— 唯一可信的真相。
    oplog: Vec<SyncOp>,
    /// 已被中继确认（accepted）的 op。
    confirmed: BTreeSet<OpId>,
    /// 被中继**永久拒绝**的 op（`bad_signature` / `unknown_device`）—— 不可重试。
    ///
    /// ⚠️ 这些 op **仍留在 oplog 里**（§2.3：被拒的 op 绝不能删除），
    /// 只是不再重推 —— 否则会对着一个永远推不上去的 op 无限重试。
    permanently_rejected: BTreeSet<OpId>,
    /// 属性级状态表（派生视图）。
    table: BTreeMap<(String, String), SyncOp>,
    /// **块级状态写入**（派生视图）—— 装的是「最后一次胜出的块级状态写入」。
    ///
    /// ⚠️ **语义已变**（v1.8）：过去这里只装「删除事件」；现在删除**与恢复**都进这里
    ///    （二者是同一种事件，§3.3.1）→ 名字从 `deletions` 改为 `block_states`，
    ///    避免调用方把「恢复 op」误读成「删除 op」。
    block_states: BTreeMap<String, SyncOp>,
    /// 拉取游标 —— 中继 `rev` 水位。
    cursor: u64,
    /// 每台设备的**已验证链头**（验证锚点）。
    verified_heads: BTreeMap<String, [u8; PREV_HASH_LEN]>,
    /// 每台设备的**折叠点** —— compaction 丢弃该设备前缀后，保留段第一条 op 的 `prev_hash`。
    ///
    /// ⚠️ **这不是第三个"链头"**，而是"链被折断的位置"：
    /// compaction 丢掉了链的前缀，保留段的第一条 op 的 `prev_hash` 指向**已被丢弃**的那条，
    /// 验链起点必须改用折叠点，否则会误判为「中继篡改」（假告警）。
    folded_heads: BTreeMap<String, [u8; PREV_HASH_LEN]>,
    /// 本设备的**上链链头**（上链锚点）。
    chain_head: [u8; PREV_HASH_LEN],
    /// 设备公钥表 —— 验签用（中继只持公钥）。
    device_keys: BTreeMap<String, [u8; 32]>,
}

impl SyncState {
    /// 新建状态。
    #[must_use]
    pub fn new(vault_id: &str, device_id: &str, instance: &str) -> Self {
        Self {
            vault_id: vault_id.to_owned(),
            device_id: device_id.to_owned(),
            instance: instance.to_owned(),
            oplog: Vec::new(),
            confirmed: BTreeSet::new(),
            permanently_rejected: BTreeSet::new(),
            table: BTreeMap::new(),
            block_states: BTreeMap::new(),
            cursor: 0,
            verified_heads: BTreeMap::new(),
            folded_heads: BTreeMap::new(),
            chain_head: GENESIS_PREV_HASH,
            device_keys: BTreeMap::new(),
        }
    }

    /// 库标识。
    #[must_use]
    pub fn vault_id(&self) -> &str {
        &self.vault_id
    }

    /// 本设备标识。
    #[must_use]
    pub fn device_id(&self) -> &str {
        &self.device_id
    }

    /// 本设备实例。
    #[must_use]
    pub fn instance(&self) -> &str {
        &self.instance
    }

    /// 登记设备公钥（验签用）。
    pub fn register_device(&mut self, device_id: &str, pubkey: [u8; 32]) {
        self.device_keys.insert(device_id.to_owned(), pubkey);
    }

    /// 设备公钥。
    #[must_use]
    pub fn device_key(&self, device_id: &str) -> Option<&[u8; 32]> {
        self.device_keys.get(device_id)
    }

    /// 本设备的上链锚点（`chain_head`）。
    #[must_use]
    pub fn chain_head(&self) -> [u8; PREV_HASH_LEN] {
        self.chain_head
    }

    /// 某设备的验证锚点（`verified_head`）。
    #[must_use]
    pub fn verified_head(&self, device_id: &str) -> Option<&[u8; PREV_HASH_LEN]> {
        self.verified_heads.get(device_id)
    }

    /// 设置某设备的验证锚点。
    pub fn set_verified_head(&mut self, device_id: &str, head: [u8; PREV_HASH_LEN]) {
        self.verified_heads.insert(device_id.to_owned(), head);
    }

    /// 某设备的**折叠点**（compaction 丢弃该设备链前缀的位置）。
    #[must_use]
    pub fn folded_head(&self, device_id: &str) -> Option<&[u8; PREV_HASH_LEN]> {
        self.folded_heads.get(device_id)
    }

    /// 某设备的**验链起点**。
    ///
    /// 按收到的第一条 op 的 `prev_hash` 反查该设备已知的锚点：
    ///
    /// | 匹配 | 含义 | 验链起点 |
    /// |---|---|---|
    /// | `verified_head` | **新 op**（接在链尾之后） | 链尾 |
    /// | `folded_head` | **折叠点之后的历史**（compaction 折叠过前缀） | 折叠点 |
    /// | 都不匹配 | 新设备 | genesis |
    ///
    /// ⚠️ **不能合并成一个锚点** —— 与 `chain_head` / `verified_head` 的道理一样：
    /// 用错起点就是一次「中继篡改」的假告警。
    #[must_use]
    pub fn chain_anchor(&self, device_id: &str, first_prev_hash: &[u8]) -> Option<[u8; PREV_HASH_LEN]> {
        if let Some(head) = self.verified_heads.get(device_id) {
            if first_prev_hash == head {
                return Some(*head);
            }
        }
        if let Some(head) = self.folded_heads.get(device_id) {
            if first_prev_hash == head {
                return Some(*head);
            }
        }
        None
    }

    /// 拉取游标。
    #[must_use]
    pub fn cursor(&self) -> u64 {
        self.cursor
    }

    /// 设置拉取游标。
    pub fn set_cursor(&mut self, cursor: u64) {
        self.cursor = cursor;
    }

    /// 本地 oplog（**只读视图**）。
    #[must_use]
    pub fn oplog(&self) -> &[SyncOp] {
        &self.oplog
    }

    /// 记录一条**本地产生**的 op。
    ///
    /// ⚠️ **被拒的 op 绝不能从这里删除** —— 它是冲突历史的一部分，
    /// 也是"中继为什么拒了我"的唯一证据（D24 / `SPEC-core-sync.md` §2.3）。
    pub fn record_local(&mut self, op: SyncOp) {
        // 上链锚点推进：`chain_head` = 本设备最后一条 op 的签名哈希
        if op.device_id == self.device_id {
            self.chain_head = crate::op::signature_hash(&op.signature);
        }
        // ⚠️ **本地产生的 op 也必须进状态表** —— 状态表是"当前值"的派生视图，
        //    若只收远端 op，本地写的值就不在表里 → 远端来一条**旧值**时
        //    会因为"表里没有本地值"而直接覆盖它 → **本地新值被旧值顶掉**。
        //    （这个缺陷由 `远端旧值不覆盖本地新值_仲裁按元信息` 抓到。）
        self.apply_remote(&op);
        self.oplog.push(op);
    }

    /// 尚未被中继确认的 op —— 待推送。
    ///
    /// 顺序按 `(lamport, device_id, instance)` 升序 —— 保证批次内 `prev_hash` 链连续。
    #[must_use]
    pub fn pending(&self) -> Vec<&SyncOp> {
        let mut out: Vec<&SyncOp> = self
            .oplog
            .iter()
            .filter(|op| {
                let id = OpId::of(op);
                !self.confirmed.contains(&id) && !self.permanently_rejected.contains(&id)
            })
            .collect();
        out.sort_by(|a, b| {
            core_model::cmp_arbitration_meta(
                a.arbitration_meta(),
                b.arbitration_meta(),
            )
        });
        out
    }

    /// 标记某 op 已被中继确认。
    pub fn mark_confirmed(&mut self, op: &SyncOp) {
        self.confirmed.insert(OpId::of(op));
    }

    /// 某 op 是否已被确认。
    #[must_use]
    pub fn is_confirmed(&self, op: &SyncOp) -> bool {
        self.confirmed.contains(&OpId::of(op))
    }

    /// 标记某 op 被中继**永久拒绝**（不可重试）—— 仍在 oplog 里，只是不再重推。
    pub fn mark_permanently_rejected(&mut self, op: &SyncOp) {
        self.permanently_rejected.insert(OpId::of(op));
    }

    /// 某 op 是否已被永久拒绝。
    #[must_use]
    pub fn is_permanently_rejected(&self, op: &SyncOp) -> bool {
        self.permanently_rejected.contains(&OpId::of(op))
    }

    /// 应用一条**已验签**的远端 op 到状态表。
    ///
    /// ## 三条路由（按**形态**分，**不按 `deleted` 布尔**）
    ///
    /// | 形态 | 去处 | 仲裁元信息 |
    /// |---|---|---|
    /// | **块级状态写入**（删除 / 恢复） | `block_states` 表 | `(deleted_lamport, deleted_device, deleted_instance)` |
    /// | **属性写** | `table` 表 | `(lamport, device_id, instance)` |
    ///
    /// ⚠️ **删除与恢复走同一条路**（`SPEC-core-model.md` §3.3.1）：
    ///    二者都是「块级状态写入」，用**同一个三元组**仲裁 → **大者胜**，
    ///    **平手保持先到的值**（幂等）。
    ///    恢复事件的 `deleted = false`，但它的 `deleted_lamport` 更大 → 胜出 → **块复活**。
    ///
    /// ⚠️ **属性写入进不了块级状态表** → **迟到的普通编辑永远不会复活已删的块**
    ///    （INV-6 / §6 用例 15）。属性写入**照常进 `table`**（值不丢，在 oplog 与
    ///    服务端 `block_property_history` 里，§3.6.4）。
    ///
    /// 仲裁用 `core_model::cmp_arbitration_meta` —— **与中继、与其他客户端同一份定义**（D23）。
    pub fn apply_remote(&mut self, op: &SyncOp) {
        match op.kind() {
            OpKind::BlockState => {
                let replace = match self.block_states.get(&op.block_id) {
                    Some(prev) => {
                        core_model::cmp_arbitration_meta(
                            op.arbitration_meta(),
                            prev.arbitration_meta(),
                        ) == std::cmp::Ordering::Greater
                    }
                    None => true,
                };
                // ⚠️ `Equal` → 不覆盖 → **保持先到的值**（幂等）
                if replace {
                    self.block_states.insert(op.block_id.clone(), op.clone());
                }
            }
            OpKind::PropertyWrite => {
                let key = (op.block_id.clone(), op.key.clone());
                let replace = match self.table.get(&key) {
                    Some(prev) => {
                        core_model::cmp_arbitration_meta(
                            op.arbitration_meta(),
                            prev.arbitration_meta(),
                        ) == std::cmp::Ordering::Greater
                    }
                    None => true,
                };
                if replace {
                    self.table.insert(key, op.clone());
                }
            }
        }
    }

    /// 读属性当前值（派生视图）。
    #[must_use]
    pub fn current(&self, block_id: &str, key: &str) -> Option<&SyncOp> {
        self.table.get(&(block_id.to_owned(), key.to_owned()))
    }

    /// 某块的**块级状态写入**（删除或恢复）—— `None` = 从未有过块级状态写入。
    ///
    /// ⚠️ **语义变化**（v1.8）：这张表现在**同时装删除事件与恢复事件** ——
    ///    装的是「**最后一次胜出的块级状态写入**」。
    #[must_use]
    pub fn block_state(&self, block_id: &str) -> Option<&SyncOp> {
        self.block_states.get(block_id)
    }

    /// 某块当前是否处于**已删除**态。
    ///
    /// ✅ 普通编辑**永不**把它变成 `false`（INV-6）。
    /// 只有一条**更大 `deleted_lamport`** 的恢复事件才能翻转它（§6 用例 18）。
    #[must_use]
    pub fn is_block_deleted(&self, block_id: &str) -> bool {
        self.block_states.get(block_id).is_some_and(|op| op.deleted)
    }

    /// 本地 oplog 的**估算占用字节数**。
    ///
    /// ⚠️ 这是**估算**（按 JSON 序列化长度）—— 阈值是粗粒度的（200MB），
    /// 估算够用。调用方若能拿到真实值（Android：从 SQLite 文件大小取），优先用真实值。
    #[must_use]
    pub fn estimate_oplog_bytes(&self) -> u64 {
        self.oplog
            .iter()
            .map(|op| {
                serde_json::to_vec(op)
                    .map(|v| v.len() as u64)
                    .unwrap_or(1024)
            })
            .sum()
    }

    /// **折叠 oplog**（`SPEC-core-model.md` §3.4.1 / `SPEC-core-sync.md` §4.4）。
    ///
    /// oplog 只增不减（D24）→ 必须定期折叠，否则本地历史无限增长。
    /// 折叠规则与**链安全**见 [`crate::compaction`] 模块文档。
    ///
    /// ⚠️ **绝不影响本地写入** —— 磁盘紧张时**捕获永远可用**（P1），
    ///    compaction 只是把已被覆盖的历史收起来。
    pub fn compact(&mut self) -> CompactionReport {
        let bytes_before = self.estimate_oplog_bytes();
        let plan = crate::compaction::plan(&self.oplog, &self.confirmed, &self.permanently_rejected);

        if plan.drop_indices.is_empty() {
            return CompactionReport {
                dropped: 0,
                kept: self.oplog.len(),
                bytes_before,
                bytes_after: bytes_before,
                folded_devices: Vec::new(),
            };
        }

        // 折叠点先行落账 —— 验链起点要用
        for (device_id, head) in &plan.folded_heads {
            self.folded_heads.insert(device_id.clone(), *head);
        }

        let drop_set: BTreeSet<usize> = plan.drop_indices.iter().copied().collect();
        let mut removed_ids = Vec::with_capacity(drop_set.len());
        let mut kept = Vec::with_capacity(self.oplog.len() - drop_set.len());
        for (i, op) in self.oplog.iter().enumerate() {
            if drop_set.contains(&i) {
                removed_ids.push(OpId::of(op));
            } else {
                kept.push(op.clone());
            }
        }
        // 丢弃的 op 已不在 oplog 里 → 确认集合里的对应条目也要清掉，
        // 否则那个集合会随历史一起无限增长（那才是真正的内存泄漏）。
        for id in removed_ids {
            self.confirmed.remove(&id);
        }
        self.oplog = kept;

        CompactionReport {
            dropped: drop_set.len(),
            kept: self.oplog.len(),
            bytes_before,
            bytes_after: self.estimate_oplog_bytes(),
            folded_devices: plan.folded_heads.keys().cloned().collect(),
        }
    }
}

/// compaction 的结果。
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct CompactionReport {
    /// 丢弃的 op 条数。
    pub dropped: usize,
    /// 保留的 op 条数。
    pub kept: usize,
    /// 折叠前 oplog 的估算字节数。
    pub bytes_before: u64,
    /// 折叠后的估算字节数。
    pub bytes_after: u64,
    /// 发生折叠的设备（折叠点被推进的设备）。
    pub folded_devices: Vec<String>,
}
