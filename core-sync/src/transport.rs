//! 传输层接口 —— **core 是纯逻辑，不绑定具体网络栈**。
//!
//! 规格见 [`SPEC-core-sync.md`](../../docs/SPEC-core-sync.md) §4。
//!
//! `core-sync` **不引入 HTTP 客户端依赖**（reqwest 等）：
//! - 传输实现放 `core-cli`（桌面端）或 Android 侧（`core-bridge`）
//! - 测试用**假中继**（`tests/` 里的 `FakeRelay`）跑双设备收发
//!
//! 这样 core 层保持"可移植纯逻辑"（`CLAUDE.md` §2.3 的目录职责）。

use serde::{Deserialize, Serialize};

use crate::error::SyncError;
use crate::op::SyncOp;

/// 单次拉取返回的一页变更。
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct ChangePage {
    /// 中继当前的 `rev` 水位（响应里的 `cursor`）。
    #[serde(default)]
    pub cursor: u64,
    /// 变更列表。
    #[serde(default)]
    pub changes: Vec<SyncOp>,
    /// 应用完这一页后的新游标 —— **只推进到完整应用的那一页**（§1.4）。
    #[serde(default)]
    pub next_cursor: u64,
    /// 还有更多页。
    #[serde(default)]
    pub has_more: bool,
}

/// 一次推送的批次。
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct PushBatch {
    /// 库标识。
    pub vault_id: String,
    /// 本设备标识。
    pub device_id: String,
    /// 本设备实例。
    pub instance: String,
    /// 客户端当前游标（让中继顺带返回增量）。
    pub cursor: u64,
    /// 待推送的 op。
    pub changes: Vec<SyncOp>,
    /// 本地 schema 版本（不匹配时中继回 `update_required`）。
    pub schema_version: u32,
}

/// 被中继确认的 op。
///
/// ⚠️ **必须带仲裁元信息** —— 只给 `(block_id, key)` 的话，
/// 客户端分不清「同字段的多个版本里是哪一条被接受」→ 其余永远标成未确认
/// → **每次同步都重推**（`SPEC-core-model.md` §4.2）。
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct AcceptedOp {
    /// 块标识。
    pub block_id: String,
    /// 属性键。
    pub key: String,
    /// 被接受那条 op 的逻辑时钟。
    pub lamport: u64,
    /// 被接受那条 op 的写入设备。
    pub device_id: String,
    /// 被接受那条 op 的设备实例。
    pub instance: String,
}

/// 中继拒绝一个 op 的理由。
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum RejectReason {
    /// 被更新的值覆盖 —— **可恢复**：winner 的值会在下次拉取时到达。
    Stale,
    /// 签名无效 —— **不可重试**。
    BadSignature,
    /// 设备未注册或已被吊销 —— **不可重试**。
    UnknownDevice,
    /// schema 不兼容。
    SchemaMismatch,
    /// 其他。
    Other,
}

/// 被中继拒绝的 op。
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct RejectedOp {
    /// 块标识。
    pub block_id: String,
    /// 属性键。
    pub key: String,
    /// 被拒那条 op 的逻辑时钟。
    pub lamport: u64,
    /// 被拒那条 op 的写入设备。
    pub device_id: String,
    /// 被拒那条 op 的设备实例。
    pub instance: String,
    /// 拒绝理由。
    pub reason: RejectReason,
    /// 胜者的逻辑时钟（中继给出）。
    #[serde(default)]
    pub winner_lamport: u64,
}

/// schema 状态。
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SchemaStatus {
    /// 正常。
    Ok,
    /// 需要升级本地 schema 才能继续写。
    UpdateRequired,
}

/// 推送响应。
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct PushResponse {
    /// 中继当前水位。
    #[serde(default)]
    pub cursor: u64,
    /// 被确认的 op。
    #[serde(default)]
    pub accepted: Vec<AcceptedOp>,
    /// 被拒绝的 op。
    #[serde(default)]
    pub rejected: Vec<RejectedOp>,
    /// **顺带返回**的其他设备的变更 —— ⚠️ **也要验签**（§2.3）。
    #[serde(default)]
    pub changes: Vec<SyncOp>,
    /// schema 状态。
    #[serde(default)]
    pub schema_status: Option<SchemaStatus>,
}

/// 传输接口。
///
/// ⚠️ **用泛型而不是 `dyn`**（`SyncClient<T: Transport>`）——
/// `async fn` 在 trait 里（AFIT）不支持对象安全，泛型是零成本的替代。
#[allow(async_fn_in_trait)]
pub trait Transport {
    /// 拉取增量变更（`GET /v1/changes?cursor=N`）。
    async fn fetch_changes(&self, cursor: u64) -> Result<ChangePage, SyncError>;

    /// 推送一批 op（`POST /v1/sync`）。
    async fn push(&self, batch: &PushBatch) -> Result<PushResponse, SyncError>;
}

/// 引用也实现 `Transport` —— 调用方持有 `&relay` 时不必克隆。
impl<T: Transport + ?Sized> Transport for &T {
    async fn fetch_changes(&self, cursor: u64) -> Result<ChangePage, SyncError> {
        (**self).fetch_changes(cursor).await
    }
    async fn push(&self, batch: &PushBatch) -> Result<PushResponse, SyncError> {
        (**self).push(batch).await
    }
}

impl RejectReason {
    /// 面向用户的中文标签（错误提示用）。
    #[must_use]
    pub fn label(self) -> &'static str {
        match self {
            Self::Stale => "stale",
            Self::BadSignature => "bad_signature",
            Self::UnknownDevice => "unknown_device",
            Self::SchemaMismatch => "schema_mismatch",
            Self::Other => "other",
        }
    }
}
