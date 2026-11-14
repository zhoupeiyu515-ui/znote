//! **测试用 HTTP 中继** —— 双设备验证器的对端。
//!
//! ⚠️ **这不是生产中继** —— 生产中继是 `relay/` 下的 Cloudflare Worker + Durable Object
//! （TS/JS）。这里是 Rust 版，**只为在本地跑真 HTTP 的双设备收发验证**。
//!
//! ## 为什么仲裁逻辑用 Rust 而不是照抄 TS
//!
//! 这里直接调 `core_model::cmp_arbitration_meta` —— **与客户端共用同一份定义**（D23）。
//! 生产中继是 TS，**必须逐字节照抄这份规则**（D23 的警告：JS Number 只能安全表示 2^53
//! → `lamport` 必须用 `BigInt`）。
//!
//! ## 行为对齐 `SPEC-core-model.md` §4
//!
//! - 状态表：`(block_id, key)` → 胜者的仲裁元信息
//! - `rev`：**三张表共用同一个全局单调序列**
//! - **不解密 value** —— 中继只看到密文与元信息
//! - 幂等：同一条 op 重复提交结果一致

use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};

use axum::extract::{Query, State};
use axum::routing::{get, post};
use axum::{Json, Router};
use core_sync::op::SyncOp;
use core_sync::transport::{
    AcceptedOp, ChangePage, PushBatch, PushResponse, RejectReason, RejectedOp, SchemaStatus,
};
use serde::Deserialize;

/// 中继的内部状态。
#[derive(Debug, Default)]
struct RelayInner {
    /// 已存的 op（`rev` 单调递增）。
    ops: Vec<(u64, SyncOp)>,
    /// 仲裁状态：`(block_id, key)` → 胜者的元信息。
    winners: BTreeMap<(String, String), (u64, String, String)>,
    /// 下一个 `rev`（**全局单调**）。
    next_rev: u64,
}

/// 中继状态（axum 的 `State` 需要 `Clone`）。
#[derive(Clone, Debug, Default)]
pub struct RelayState {
    inner: Arc<Mutex<RelayInner>>,
}

/// `GET /v1/changes?cursor=N` 的查询参数。
#[derive(Debug, Deserialize)]
struct CursorQuery {
    #[serde(default)]
    cursor: u64,
}

/// 构造中继的路由。
pub fn router(state: RelayState) -> Router {
    Router::new()
        .route("/v1/changes", get(fetch_changes))
        .route("/v1/sync", post(push_sync))
        .route("/v1/health", get(health))
        .with_state(state)
}

/// 健康检查（便于脚本确认服务已起）。
async fn health(State(state): State<RelayState>) -> Json<serde_json::Value> {
    let inner = state.inner.lock().unwrap();
    Json(serde_json::json!({
        "ok": true,
        "ops": inner.ops.len(),
        "cursor": inner.ops.last().map(|(rev, _)| *rev).unwrap_or(0),
    }))
}

/// 拉取增量变更。
async fn fetch_changes(
    State(state): State<RelayState>,
    Query(q): Query<CursorQuery>,
) -> Json<ChangePage> {
    let inner = state.inner.lock().unwrap();
    let changes: Vec<SyncOp> = inner
        .ops
        .iter()
        .filter(|(rev, _)| *rev > q.cursor)
        .map(|(_, op)| op.clone())
        .collect();
    let next_cursor = inner.ops.last().map(|(rev, _)| *rev).unwrap_or(q.cursor);
    Json(ChangePage {
        cursor: next_cursor,
        changes,
        next_cursor,
        has_more: false,
    })
}

/// 推送一批 op —— 仲裁 + 幂等 + 返回增量。
async fn push_sync(
    State(state): State<RelayState>,
    Json(batch): Json<PushBatch>,
) -> Json<PushResponse> {
    let mut inner = state.inner.lock().unwrap();
    if inner.next_rev == 0 {
        inner.next_rev = 1;
    }

    let mut accepted = Vec::new();
    let mut rejected = Vec::new();
    let mut new_ops: Vec<(u64, SyncOp)> = Vec::new();

    for op in &batch.changes {
        let key = (op.block_id.clone(), op.key.clone());
        let meta = op.arbitration_meta();
        let meta_owned = (meta.0, meta.1.to_owned(), meta.2.to_owned());

        match inner.winners.get(&key) {
            Some(winner) => {
                let winner_meta = (winner.0, winner.1.as_str(), winner.2.as_str());
                if core_model::cmp_arbitration_meta(meta, winner_meta)
                    == std::cmp::Ordering::Greater
                {
                    inner.winners.insert(key, meta_owned);
                    let rev = inner.next_rev;
                    inner.next_rev += 1;
                    new_ops.push((rev, op.clone()));
                    accepted.push(AcceptedOp {
                        block_id: op.block_id.clone(),
                        key: op.key.clone(),
                        lamport: meta.0,
                        device_id: meta.1.to_owned(),
                        instance: meta.2.to_owned(),
                    });
                } else {
                    rejected.push(RejectedOp {
                        block_id: op.block_id.clone(),
                        key: op.key.clone(),
                        lamport: meta.0,
                        device_id: meta.1.to_owned(),
                        instance: meta.2.to_owned(),
                        reason: RejectReason::Stale,
                        winner_lamport: winner.0,
                    });
                }
            }
            None => {
                inner.winners.insert(key, meta_owned);
                let rev = inner.next_rev;
                inner.next_rev += 1;
                new_ops.push((rev, op.clone()));
                accepted.push(AcceptedOp {
                    block_id: op.block_id.clone(),
                    key: op.key.clone(),
                    lamport: meta.0,
                    device_id: meta.1.to_owned(),
                    instance: meta.2.to_owned(),
                });
            }
        }
    }

    inner.ops.extend(new_ops);
    let cursor = inner.ops.last().map(|(rev, _)| *rev).unwrap_or(0);
    Json(PushResponse {
        cursor,
        accepted,
        rejected,
        changes: Vec::new(),
        schema_status: Some(SchemaStatus::Ok),
    })
}
