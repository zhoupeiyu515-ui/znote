//! Z-Note `core-cli` 的**可复用部分** —— 让集成测试能直接引用。
//!
//! | 模块 | 职责 |
//! |---|---|
//! | [`http_transport`] | `core-sync` 的 `Transport` trait 的 **HTTP 实现**（reqwest） |
//! | [`relay`] | **测试用** HTTP 中继（axum）—— 生产中继是 `relay/` 下的 CF Worker |
//! | [`sync_demo`] | **双设备验证器** —— 两个设备经真 HTTP 收发 |
//!
//! ⚠️ 这些**不属于 `core-*` 纯逻辑层**（`CLAUDE.md` §2.3）—— 所以放在 `core-cli`
//! 而不是 `core-sync`：`core-sync` 不引入任何 HTTP 依赖。

pub mod http_transport;
pub mod relay;
pub mod sync_demo;
