//! 同步客户端 —— **一次完整同步的 9 步**。
//!
//! 规格见 [`SPEC-core-sync.md`](../../docs/SPEC-core-sync.md) §1.1。
//!
//! ```text
//!  1. 拉取   GET /v1/changes?cursor=N
//!  2. 本地验签 + 验链（按 device_id 分组）
//!            ↓ 任一条不通过 → 停止应用该设备的变更 + 告警
//!  3. 应用   按 rev 顺序逐条合并进本地状态表
//!  4. 收集   从本地 oplog 取「尚未被中继确认」的 op
//!  5. 签名   （在 op **产生时**就签好了 —— 见 op.rs）
//!  6. 推送   POST /v1/sync（批次 ≤1MB / ≤200 op）
//!  7. 处理   accepted / rejected / 新变更（**新变更也要验签**）
//!  8. 锚点   更新「已验证链头」与「本地上链链头」
//!  9. 维护   条件触发 compaction（§4.4）
//! ```

use std::collections::BTreeMap;

use crate::compaction::{BackpressurePolicy, Pressure};
use crate::error::SyncError;
use crate::op::SyncOp;
use crate::state::{CompactionReport, OpId, SyncState};
use crate::transport::{PushBatch, RejectReason, Transport};

/// 单次载荷上限（`CLAUDE.md` §3.4）。
pub const MAX_BATCH_BYTES: usize = 1024 * 1024;

/// 单批 op 数上限（初值，`SPEC-core-sync.md` §2.1）。
pub const MAX_BATCH_OPS: usize = 200;

/// **步骤 9（维护）的结果** —— 背压判定 + 实际执行的 compaction。
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Maintenance {
    /// 背压判定结果（含用户可见文案）。
    pub pressure: Pressure,
    /// 实际执行的 compaction（未触发时为 `None`）。
    pub compaction: Option<CompactionReport>,
}

/// 一次同步的结果。
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct SyncReport {
    /// 拉到的变更条数。
    pub pulled: usize,
    /// 实际应用到状态表的条数。
    pub applied: usize,
    /// 推送的 op 条数。
    pub pushed: usize,
    /// 被中继确认的条数。
    pub accepted: usize,
    /// 被中继拒绝的条数。
    pub rejected: usize,
    /// 同步后的游标。
    pub cursor: u64,
    /// **必须让用户看到的告警**（P5：失败要显性）。
    ///
    /// ⚠️ 断链**不能被自动修复掩盖** —— 那会训练用户忽略告警。
    pub warnings: Vec<String>,
}

/// 同步客户端。
#[derive(Debug)]
pub struct SyncClient<T: Transport> {
    transport: T,
    state: SyncState,
    schema_version: u32,
    /// 背压阈值（§4.4）。
    backpressure: BackpressurePolicy,
}

impl<T: Transport> SyncClient<T> {
    /// 新建客户端。
    #[must_use]
    pub fn new(transport: T, state: SyncState) -> Self {
        Self {
            transport,
            state,
            schema_version: 1,
            backpressure: BackpressurePolicy::default(),
        }
    }

    /// 设置背压阈值（测试用：把阈值调小以便触发）。
    #[must_use]
    pub fn with_backpressure_policy(mut self, policy: BackpressurePolicy) -> Self {
        self.backpressure = policy;
        self
    }

    /// 只读状态。
    #[must_use]
    pub fn state(&self) -> &SyncState {
        &self.state
    }

    /// 可变状态（本地写 op 时用）。
    pub fn state_mut(&mut self) -> &mut SyncState {
        &mut self.state
    }

    /// 传输层。
    pub fn transport(&self) -> &T {
        &self.transport
    }

    /// **步骤 9：维护** —— 条件触发 compaction（§4.4）。
    ///
    /// @param oplog_bytes 本地 oplog 占用字节数（**调用方给** —— Android 从数据库文件大小取）
    /// @param free_disk_bytes 设备剩余可用磁盘字节数（**调用方给** —— Android 从 `StatFs` 取）
    ///
    /// ⚠️ **绝不影响本地写入** —— 磁盘紧张时**捕获永远可用**（P1）。
    ///    本方法只折叠已被覆盖的历史，并给出"该暂停什么"的判定。
    #[must_use]
    pub fn maintain(&mut self, oplog_bytes: u64, free_disk_bytes: u64) -> Maintenance {
        let pressure = crate::compaction::evaluate(
            oplog_bytes,
            free_disk_bytes,
            &self.backpressure,
        );
        let compaction = if pressure.should_compact {
            Some(self.state.compact())
        } else {
            None
        };
        Maintenance { pressure, compaction }
    }

    /// 跑一次完整同步。
    ///
    /// ⚠️ **绝不在冷启动路径调用**（`CLAUDE.md` §7.2 禁止启动路径联网）。
    pub async fn sync_once(&mut self) -> Result<SyncReport, SyncError> {
        let mut report = SyncReport::default();

        // ---- 步骤 1：拉取 ----
        let page = self.transport.fetch_changes(self.state.cursor()).await?;
        report.pulled = page.changes.len();

        // ---- 步骤 2：验签 + 验链（**先拉后推**，§1.2）----
        let (applicable, warnings) = self.verify_and_filter(&page.changes);
        report.warnings.extend(warnings);

        // ---- 步骤 3：应用（按 rev 顺序 —— 中继给出的顺序即提交顺序）----
        for op in &applicable {
            self.state.apply_remote(op);
            report.applied += 1;
        }
        // ⚠️ **游标只推进到完整应用的那一页**（§1.4）
        if !page.changes.is_empty() {
            self.state.set_cursor(page.next_cursor);
        }
        report.cursor = self.state.cursor();

        // ---- 步骤 4：收集未确认的 op ----
        let pending: Vec<SyncOp> = self.state.pending().into_iter().cloned().collect();

        // ---- 步骤 6：推送（分批，受 1MB / 200 op 限制）----
        for batch in chunk_batches(pending) {
            let response = self
                .transport
                .push(&PushBatch {
                    vault_id: self.state.vault_id().to_owned(),
                    device_id: self.state.device_id().to_owned(),
                    instance: self.state.instance().to_owned(),
                    cursor: self.state.cursor(),
                    changes: batch.clone(),
                    schema_version: self.schema_version,
                })
                .await?;

            report.pushed += batch.len();

            // ---- 步骤 7：处理响应 ----
            for accepted in &response.accepted {
                if let Some(op) = batch.iter().find(|op| {
                    op.block_id == accepted.block_id
                        && op.key == accepted.key
                        && matches_arbitration(op, accepted.lamport, &accepted.device_id, &accepted.instance)
                }) {
                    self.state.mark_confirmed(op);
                    report.accepted += 1;
                }
            }
            for rejected in &response.rejected {
                if let Some(op) = batch.iter().find(|op| {
                    op.block_id == rejected.block_id
                        && op.key == rejected.key
                        && matches_arbitration(op, rejected.lamport, &rejected.device_id, &rejected.instance)
                }) {
                    match rejected.reason {
                        // 不可重试 → 停止推这个 op + 告警
                        RejectReason::BadSignature | RejectReason::UnknownDevice => {
                            self.state.mark_permanently_rejected(op);
                            report.warnings.push(format!(
                                "有一条本地记录被中继永久拒绝（{}）—— 可能是设备未注册或已被吊销",
                                rejected.reason.label()
                            ));
                        }
                        // `stale` = 被更新的值覆盖 → 等下次拉取拿到 winner
                        // ⚠️ **绝不从 oplog 删除被拒的 op**（§2.3）
                        _ => {
                            self.state.mark_confirmed(op);
                            report.warnings.push(
                                "有一条本地记录被更新的值覆盖（stale），稍后同步时会取回胜者"
                                    .to_owned(),
                            );
                        }
                    }
                    report.rejected += 1;
                }
            }

            // 响应里**顺带回来的变更也要验签**（§2.3 —— 不能因为是"顺带"就跳过）
            let (extra, extra_warnings) = self.verify_and_filter(&response.changes);
            report.warnings.extend(extra_warnings);
            for op in &extra {
                self.state.apply_remote(op);
                report.applied += 1;
            }
            if response.cursor > self.state.cursor() {
                self.state.set_cursor(response.cursor);
            }
        }

        report.cursor = self.state.cursor();
        Ok(report)
    }

    /// 步骤 2：按设备分组验签验链，返回**可应用**的 op 与告警。
    fn verify_and_filter(&mut self, changes: &[SyncOp]) -> (Vec<SyncOp>, Vec<String>) {
        let mut by_device: BTreeMap<&str, Vec<SyncOp>> = BTreeMap::new();
        for op in changes {
            // ⚠️ **必须用 `author_device`** —— 删除事件的 `device_id` 字段是空串，
            //    按它分组会把**所有删除事件**混进一个空设备组 → 那组的链永远验不上
            //    → 删除事件全部被拒收（D27 的删除语义直接失效）。
            by_device
                .entry(op.author_device())
                .or_default()
                .push(op.clone());
        }

        let mut applicable = Vec::new();
        let mut warnings = Vec::new();

        for (device_id, ops) in by_device {
            let Some(pubkey) = self.state.device_key(device_id) else {
                // 未知设备的公钥 → 无法验签 → 拒收（不猜、不跳过）
                warnings.push(format!(
                    "收到来自未登记设备 {device_id} 的变更，无法验签，已拒收"
                ));
                continue;
            };
            // 验链起点按「收到的第一条 op 的 `prev_hash`」反查：
            // 可能是链尾（`verified_head`）—— 新 op；也可能是折叠点（`folded_head`）
            // —— compaction 折叠过前缀后的历史。**用错起点就是一次假告警。**
            let anchor = ops
                .first()
                .and_then(|op| self.state.chain_anchor(device_id, &op.prev_hash));
            match crate::verify::verify_device_chain(
                ops.clone(),
                self.state.vault_id(),
                pubkey,
                anchor.as_ref(),
            ) {
                Ok(new_head) => {
                    // ---- 步骤 8：更新验证锚点 ----
                    // ⚠️ 只在**整条链验完**后才推进 —— 中途失败不能推进锚点
                    self.state.set_verified_head(device_id, new_head);
                    applicable.extend(ops);
                }
                Err(verdict) => {
                    // ⚠️ **断链必须显性**（§3.4 / P5）—— 暂停该设备的同步 + 提示用户
                    warnings.push(format!(
                        "设备 {device_id} 的签名链验证未通过（{verdict}），\
                         该设备的变更已全部拒收；这可能意味着中继数据被篡改"
                    ));
                }
            }
        }

        // 按中继给出的顺序应用（rev 升序）—— 组装时保持原序
        let mut result = Vec::with_capacity(applicable.len());
        for op in changes {
            if applicable.iter().any(|a| a == op) {
                result.push(op.clone());
            }
        }
        (result, warnings)
    }
}

/// op 的仲裁元信息是否与中继回报的一致。
///
/// ⚠️ **必须三元组全等** —— 只比 `(block_id, key)` 的话，
/// 同字段的多个版本里分不清是哪一条 → 其余永远标成「未确认」→ **每次同步都重推**
/// （`SPEC-core-model.md` §4.2 的协议约定）。
fn matches_arbitration(op: &SyncOp, lamport: u64, device_id: &str, instance: &str) -> bool {
    let (op_lamport, op_device, op_instance) = op.arbitration_meta();
    op_lamport == lamport && op_device == device_id && op_instance == instance
}

/// 把待推送的 op 分批 —— 受 **1MB / 200 op** 两个上限约束。
fn chunk_batches(ops: Vec<SyncOp>) -> Vec<Vec<SyncOp>> {
    let mut batches: Vec<Vec<SyncOp>> = Vec::new();
    let mut current: Vec<SyncOp> = Vec::new();
    let mut current_bytes = 0usize;

    for op in ops {
        // 粗略估算：序列化后的字节数。用 JSON 长度近似，够用（上限是硬约束，宁可小批）。
        let size = serde_json::to_vec(&op).map(|v| v.len()).unwrap_or(1024);
        let would_exceed = current.len() >= MAX_BATCH_OPS
            || (current_bytes + size > MAX_BATCH_BYTES && !current.is_empty());
        if would_exceed {
            batches.push(std::mem::take(&mut current));
            current_bytes = 0;
        }
        current_bytes += size;
        current.push(op);
    }
    if !current.is_empty() {
        batches.push(current);
    }
    batches
}

/// `OpId` 的辅助：把中继给的 `(block_id, key)` 对上本地 op。
impl OpId {
    /// 该 op 是否匹配中继给的 `(block_id, key)`。
    #[must_use]
    pub fn matches(&self, block_id: &str, key: &str) -> bool {
        self.block_id == block_id && self.key == key
    }
}
