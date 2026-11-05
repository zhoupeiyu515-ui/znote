//! Z-Note `core-sync` —— 同步客户端与中继协议。
//!
//! **尚未实现。** 下一步要做的事（见 `docs/HANDOFF.md` 步骤 3）：
//!
//! 1. `POST /v1/sync` 客户端：批量推送 + 拉取 + 游标管理。
//! 2. `GET /v1/changes?cursor=N` 增量拉取。
//! 3. **服务端仲裁**（对应 `relay/` 下的 Cloudflare Worker + Durable Object）：
//!    per-field LWW，只比较明文元数据 `(lamport, device_id, instance)`，
//!    **不解密 value**。裁决结果必须回传 `accepted` / `rejected`，
//!    客户端据此把被覆盖的旧值写入本地历史表。
//! 4. Join 流程（换机扫码接手）：旧机用新机公钥加密 `k_data` 中转，
//!    中继全程只见密文。
//! 5. 补齐 `core-model` 测试中标注为传输层的边界用例：
//!    用例 8（中继丢历史 → 状态表即当前状态，恢复不受影响）
//!    与用例 9（两客户端并发 push 同字段 → DO 串行仲裁，只有一个 accepted）。
//!
//! 权威协议定义见 `docs/SPEC-core-model.md` §4。

/// crate 版本号，用于协议握手时确认双方兼容。
pub const VERSION: &str = env!("CARGO_PKG_VERSION");
