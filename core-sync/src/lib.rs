//! Z-Note `core-sync` —— **同步客户端**。
//!
//! 规格：
//! - [`SPEC-core-sync.md`](../../docs/SPEC-core-sync.md) —— 传输层工程规格（状态机 / 退避 / 背压）
//! - [`SPEC-core-model.md`](../../docs/SPEC-core-model.md) §4 —— 中继协议
//! - [`SPEC-core-crypto.md`](../../docs/SPEC-core-crypto.md) §3.6 —— 签名链
//!
//! ## 边界（`CLAUDE.md` §2.3 的目录职责）
//!
//! - **纯逻辑**：不引入 HTTP 客户端依赖。传输由 [`transport::Transport`] 抽象，
//!   实现放 `core-cli`（桌面端）或 Android 侧；测试用**假中继**跑双设备收发。
//! - **不碰数据层**：只负责「op 的产生 / 签名 / 推送 / 拉取 / 验签 / 应用」，
//!   块与属性的存储由上层负责。
//!
//! ## T3 下的核心
//!
//! **客户端必须自己验签 + 验链** —— 中继侧的校验可被绕过（平台能改 Worker 代码）。
//! 详见 [`verify`] 模块。

pub mod client;
pub mod compaction;
pub mod error;
pub mod op;
pub mod retry;
pub mod state;
pub mod transport;
pub mod verify;

pub use client::{Maintenance, SyncClient, SyncReport, MAX_BATCH_BYTES, MAX_BATCH_OPS};
pub use compaction::{evaluate, BackpressurePolicy, Pressure, PressureLevel};
pub use error::{ChainVerdict, SyncError};
pub use op::{OpKind, OpSigner, SyncOp, GENESIS_PREV_HASH, PREV_HASH_LEN, SIGNATURE_LEN};
pub use retry::{Backoff, RetryPolicy};
pub use state::{CompactionReport, OpId, SyncState};
pub use transport::{
    AcceptedOp, ChangePage, PushBatch, PushResponse, RejectReason, RejectedOp, SchemaStatus,
    Transport,
};
pub use verify::{verify_device_chain, verify_signature};

/// crate 版本号，用于协议握手时确认双方兼容。
pub const VERSION: &str = env!("CARGO_PKG_VERSION");
