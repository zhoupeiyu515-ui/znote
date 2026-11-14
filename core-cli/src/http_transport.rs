//! HTTP 传输实现 —— **把 `core-sync` 的 `Transport` trait 接到真 HTTP 上**。
//!
//! 端点（见 [`SPEC-core-sync.md`](../../docs/SPEC-core-sync.md) §1.1 / §4）：
//!
//! - `GET  {base}/v1/changes?cursor=N` → [`ChangePage`]
//! - `POST {base}/v1/sync` → [`PushResponse`]
//!
//! ## 为什么在 `core-cli` 而不在 `core-sync`
//!
//! `core-sync` 是**可移植纯逻辑**（`CLAUDE.md` §2.3）—— 不引入 HTTP 依赖。
//! 传输实现放这里（桌面端）与 Android 侧（Android 用 `HttpURLConnection`，
//! 与应用内更新功能同一套做法，避免把体积与 NDK 集成成本带进 APK）。
//!
//! ## 超时
//!
//! 规格 §4.5：连接 5s / 读取 15s / 整体 30s。
//! 这里用**整体超时 30s**（reqwest 的 `timeout` 覆盖整个请求）。

use std::future::Future;
use std::time::Duration;

use core_sync::retry::RetryPolicy;
use core_sync::transport::{ChangePage, PushBatch, PushResponse, Transport};
use core_sync::SyncError;

/// HTTP 传输。
#[derive(Debug, Clone)]
pub struct HttpTransport {
    base_url: String,
    client: reqwest::Client,
    retry: RetryPolicy,
    /// 抖动种子的基准 —— 每次重试用它派生不同的抖动（生产里用时间戳）。
    jitter_seed: u64,
}

impl HttpTransport {
    /// 新建传输。
    ///
    /// # Errors
    ///
    /// 客户端构造失败（TLS 后端初始化失败 / 代理配置非法）。
    pub fn new(base_url: &str) -> Result<Self, SyncError> {
        let client = reqwest::Client::builder()
            .timeout(Duration::from_secs(30))
            .connect_timeout(Duration::from_secs(5))
            .build()
            .map_err(|e| SyncError::Transport(format!("HTTP 客户端构造失败: {e}")))?;
        Ok(Self {
            base_url: base_url.trim_end_matches('/').to_owned(),
            client,
            retry: RetryPolicy::default(),
            // 抖动种子取自当前时刻的纳秒 —— 多设备同时重试时各自的抖动不同，
            // 避免「一起重试打死中继」（SPEC §4.1：必须带抖动）。
            jitter_seed: std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_nanos() as u64)
                .unwrap_or(0x9E37_79B9),
        })
    }

    /// 设置重试策略（测试用：可把 `max_attempts` 调小）。
    #[must_use]
    pub fn with_retry_policy(mut self, policy: RetryPolicy) -> Self {
        self.retry = policy;
        self
    }

    /// 带退避的重试循环（SPEC §4.1）。
    ///
    /// ⚠️ **不可重试的失败不进循环** —— 否则变成"疯狂重试一个必然失败的请求"。
    /// ⚠️ **重试不改变内容** —— 重推的是**同一批已签名的 op**，不重新生成、不重新签名。
    async fn with_retry<T, F, Fut>(&self, op: F) -> Result<T, SyncError>
    where
        F: Fn() -> Fut,
        Fut: Future<Output = Result<T, SyncError>>,
    {
        let mut attempt = 0u32;
        let mut elapsed = Duration::ZERO;
        loop {
            let result = op().await;
            match result {
                Ok(value) => return Ok(value),
                Err(e) if !e.is_retryable() => return Err(e),
                Err(e) => {
                    let seed = self.jitter_seed ^ u64::from(attempt).wrapping_mul(0x9E37_79B9);
                    let Some(delay) = self.retry.next_delay(attempt, elapsed, seed) else {
                        // 重试耗尽或超出会话预算 → 交出最后一次错误
                        return Err(e);
                    };
                    elapsed += delay;
                    tokio::time::sleep(delay).await;
                    attempt += 1;
                }
            }
        }
    }

    /// HTTP 状态码 → 错误类型。
    ///
    /// ⚠️ **5xx / 429 / 408 可重试**（网络类 / 限流 / 服务端临时不可用）；
    /// **其余 4xx 不可重试**（`update_required` / `bad_signature` / `unknown_device`）。
    fn http_error(status: u16, what: &str) -> SyncError {
        if status == 429 || status == 408 || (500..600).contains(&status) {
            SyncError::Transport(format!("{what}失败：HTTP {status}（可重试）"))
        } else {
            SyncError::Protocol(format!("{what}失败：HTTP {status}"))
        }
    }
}

impl Transport for HttpTransport {
    async fn fetch_changes(&self, cursor: u64) -> Result<ChangePage, SyncError> {
        let url = format!("{}/v1/changes?cursor={cursor}", self.base_url);
        let text = self
            .with_retry(|| async {
                let resp = self
                    .client
                    .get(&url)
                    .send()
                    .await
                    .map_err(|e| SyncError::Transport(format!("拉取失败: {e}")))?;
                if !resp.status().is_success() {
                    return Err(Self::http_error(resp.status().as_u16(), "拉取"));
                }
                resp.text()
                    .await
                    .map_err(|e| SyncError::Transport(format!("读取响应体失败: {e}")))
            })
            .await?;
        serde_json::from_str::<ChangePage>(&text)
            .map_err(|e| SyncError::Protocol(format!("拉取响应无法解析: {e}")))
    }

    async fn push(&self, batch: &PushBatch) -> Result<PushResponse, SyncError> {
        let url = format!("{}/v1/sync", self.base_url);
        let text = self
            .with_retry(|| async {
                let resp = self
                    .client
                    .post(&url)
                    .json(batch)
                    .send()
                    .await
                    .map_err(|e| SyncError::Transport(format!("推送失败: {e}")))?;
                if !resp.status().is_success() {
                    return Err(Self::http_error(resp.status().as_u16(), "推送"));
                }
                resp.text()
                    .await
                    .map_err(|e| SyncError::Transport(format!("读取响应体失败: {e}")))
            })
            .await?;
        serde_json::from_str::<PushResponse>(&text)
            .map_err(|e| SyncError::Protocol(format!("推送响应无法解析: {e}")))
    }
}
