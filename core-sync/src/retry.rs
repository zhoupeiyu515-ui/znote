//! 失败分类与退避 —— **传输层工程规格**（`SPEC-core-sync.md` §4.1）。
//!
//! ## 为什么这里只有纯逻辑
//!
//! `core-sync` 是**可移植纯逻辑**，不引入任何 async runtime 依赖（`CLAUDE.md` §2.3）。
//! 所以本模块只提供：
//!
//! - [`SyncError::is_retryable`] —— **失败分类**（决定能不能重试）
//! - [`Backoff`] —— **退避公式**（指数 + 上限 + 抖动）
//! - [`RetryPolicy`] —— **会话预算**（累计重试时长上限）
//!
//! **实际的 sleep 与循环由传输实现做**（core-cli 用 tokio，Android 侧用协程）——
//! 两者共用**同一份退避计算**，不会漂移。
//!
//! ## 退避公式（SPEC §4.1）
//!
//! ```text
//! delay(n) = min(base × 2^n, cap) × jitter
//!   base = 2s, cap = 5min, jitter = ±20%
//! n = 第 n 次重试（从 0 起）
//! ```
//!
//! ⚠️ **必须带抖动**：不带抖动 → 多设备同时重试 → 打死中继。
//! 抖动因子由**调用方注入的 seed** 决定 —— 这样测试可以是**确定性的**，
//! 而生产里用时间戳做 seed。

use std::time::Duration;

use crate::error::SyncError;

/// 退避参数（SPEC §4.1 的建议初值）。
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Backoff {
    /// 首次重试的等待时长。
    pub base: Duration,
    /// 单次等待的上限。
    pub cap: Duration,
    /// 抖动幅度（0.2 = ±20%）。
    pub jitter: f32,
}

impl Default for Backoff {
    fn default() -> Self {
        Self {
            base: Duration::from_secs(2),
            cap: Duration::from_secs(5 * 60),
            jitter: 0.2,
        }
    }
}

impl Backoff {
    /// 第 `attempt` 次重试（从 0 起）的等待时长。
    ///
    /// @param attempt 第几次重试（0 = 第一次重试）
    /// @param jitter_seed 抖动的随机种子 —— **调用方注入**（生产用时间戳，测试用固定值）
    #[must_use]
    pub fn delay_for(&self, attempt: u32, jitter_seed: u64) -> Duration {
        // base × 2^attempt，用 u128 算避免溢出
        let factor = 1u128 << attempt.min(32);
        let scaled = self
            .base
            .as_nanos()
            .saturating_mul(factor)
            .min(self.cap.as_nanos());
        let capped = Duration::from_nanos(scaled as u64);

        if self.jitter <= 0.0 {
            return capped;
        }

        // 抖动因子 ∈ [1-jitter, 1+jitter]
        // 用 seed 做一次简单的伪随机映射（xorshift 的低位足够，且**不需要 rand 依赖**）
        let mut x = jitter_seed.wrapping_add(0x9E37_79B9_7F4A_7C15) | 1;
        x ^= x >> 33;
        x = x.wrapping_mul(0xFF51_AFD7_ED55_8CCD);
        x ^= x >> 33;
        let unit = (x >> 11) as f64 / (1u64 << 53) as f64; // [0, 1)
        let span = self.jitter as f64;
        let factor = 1.0 + (unit * 2.0 - 1.0) * span; // [1-jitter, 1+jitter]

        Duration::from_nanos((capped.as_nanos() as f64 * factor) as u64)
    }
}

/// 重试会话的策略 —— 含**总时长预算**（SPEC §4.1）。
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct RetryPolicy {
    /// 退避参数。
    pub backoff: Backoff,
    /// 单次同步会话的**累计重试时长上限**（SPEC §4.1 = 5 分钟）。
    pub session_budget: Duration,
    /// **最多重试几次**（0 = 不重试）。
    ///
    /// ⚠️ 注意语义：**总请求次数 = 1（首次）+ max_retries（重试）**。
    /// 字段名用 `max_retries` 而不是 `max_attempts` 就是为了消除这个歧义。
    pub max_retries: u32,
}

impl Default for RetryPolicy {
    fn default() -> Self {
        Self {
            backoff: Backoff::default(),
            session_budget: Duration::from_secs(5 * 60),
            max_retries: 8,
        }
    }
}

impl RetryPolicy {
    /// 算出下一次该等多久；**不该继续时返回 `None`**。
    ///
    /// @param attempt 已重试的次数（0 = 还没重试过）
    /// @param elapsed 本次会话已累计的等待时长
    /// @param jitter_seed 抖动种子（调用方注入）
    #[must_use]
    pub fn next_delay(
        &self,
        attempt: u32,
        elapsed: Duration,
        jitter_seed: u64,
    ) -> Option<Duration> {
        if attempt >= self.max_retries {
            return None;
        }
        let delay = self.backoff.delay_for(attempt, jitter_seed);
        // ⚠️ **总时长预算**：超出 → 结束本轮，等下一个触发（SPEC §4.1）
        if elapsed + delay > self.session_budget {
            return None;
        }
        Some(delay)
    }
}

/// 失败分类 —— **能不能重试**（SPEC §4.1 的表）。
impl SyncError {
    /// 是否**可重试**。
    ///
    /// | 类别 | 可重试 |
    /// |---|---|
    /// | 网络类（超时 / 连接重置 / DNS 失败） | ✅ |
    /// | 服务端 5xx / 429 限流 | ✅ |
    /// | 服务端 4xx（`update_required` / `bad_signature` / `unknown_device`） | ❌ |
    /// | 客户端类（载荷超限 / 序列化失败 / 磁盘满） | ❌ |
    /// | 一致性类（断链 / 锚点不符 / 验签失败） | ❌ |
    ///
    /// ⚠️ **不可重试类不进重试循环** —— 否则变成"疯狂重试一个必然失败的请求"。
    /// ⚠️ **一致性类不可重试** —— 断链必须**立即**可见（最高优先级），
    /// 不能被自动重试掩盖（那会训练用户忽略告警）。
    #[must_use]
    pub fn is_retryable(&self) -> bool {
        match self {
            // 网络类（含 5xx / 429 —— 由传输层映射过来）
            Self::Transport(_) => true,
            // 其余全部不可重试
            Self::Protocol(_)
            | Self::LocalState(_)
            | Self::Crypto(_)
            | Self::SignatureInvalid(_)
            | Self::ChainBroken(_)
            | Self::BatchTooLarge(_)
            | Self::RejectedPermanent(_)
            | Self::FieldOutOfRange(_) => false,
        }
    }

    /// 是否**必须立即让用户看到**（不可重试且不是本地错误）。
    ///
    /// 这类错误**不该等重试耗尽**才显示 —— 比如"中继数据可能被篡改"。
    #[must_use]
    pub fn is_user_visible_immediately(&self) -> bool {
        matches!(
            self,
            Self::SignatureInvalid(_)
                | Self::ChainBroken(_)
                | Self::RejectedPermanent(_)
                | Self::Protocol(_)
        )
    }
}
