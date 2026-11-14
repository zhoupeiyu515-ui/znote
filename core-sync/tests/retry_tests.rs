//! 退避与失败分类的测试 —— **SPEC-core-sync §4.1**。
//!
//! 这些是**纯逻辑**测试（无网络、无 runtime），所以**确定性**：
//! 抖动种子固定 → 延迟可精确断言。

use std::time::Duration;

use core_sync::retry::{Backoff, RetryPolicy};
use core_sync::SyncError;

/// 退避序列 —— 指数增长、封顶、抖动在 ±20% 内。
#[test]
fn 退避按指数增长且封顶() {
    let backoff = Backoff::default();
    let seed = 0x1234_5678;

    // 无抖动时：2s → 4s → 8s → 16s …
    let plain = Backoff {
        base: Duration::from_secs(2),
        cap: Duration::from_secs(300),
        jitter: 0.0,
    };
    assert_eq!(plain.delay_for(0, seed), Duration::from_secs(2));
    assert_eq!(plain.delay_for(1, seed), Duration::from_secs(4));
    assert_eq!(plain.delay_for(2, seed), Duration::from_secs(8));
    assert_eq!(plain.delay_for(3, seed), Duration::from_secs(16));

    // 封顶 5 分钟
    assert_eq!(plain.delay_for(10, seed), Duration::from_secs(300));

    // 带抖动：落在 ±20% 内，且**同一个 seed 结果可复现**
    let d0 = backoff.delay_for(0, seed);
    let lower = Duration::from_millis(1600);
    let upper = Duration::from_millis(2400);
    assert!(d0 >= lower && d0 <= upper, "抖动后 {d0:?} 应在 1.6s~2.4s");
    assert_eq!(d0, backoff.delay_for(0, seed), "同 seed 必须可复现");

    // 不同 seed → 不同抖动（多设备不会一起重试）
    let other = backoff.delay_for(0, seed ^ 0xFFFF);
    assert_ne!(d0, other, "不同 seed 应给出不同抖动");
}

/// 会话预算 —— 累计重试时长 ≤ 5 分钟，超出就结束本轮。
#[test]
fn 会话预算到顶就停止() {
    let policy = RetryPolicy::default();
    let seed = 42;

    // 还没超预算 → 继续
    assert!(policy.next_delay(0, Duration::ZERO, seed).is_some());

    // 已累计接近上限 → 停止
    let almost = policy.session_budget - Duration::from_secs(1);
    assert!(
        policy.next_delay(0, almost, seed).is_none(),
        "超出总时长预算后必须结束本轮"
    );

    // 达到最大重试次数 → 停止
    let max = policy.max_retries;
    assert!(policy.next_delay(max, Duration::ZERO, seed).is_none());
}

/// 失败分类 —— **能不能重试**（SPEC §4.1 的表）。
#[test]
fn 网络类可重试_其余不可重试() {
    // 网络类 → 可重试
    assert!(SyncError::Transport("超时".to_owned()).is_retryable());

    // 一致性类 → 不可重试（断链必须立即可见，不能被自动重试掩盖）
    assert!(!SyncError::ChainBroken("链断裂".to_owned()).is_retryable());
    assert!(!SyncError::SignatureInvalid("验签失败".to_owned()).is_retryable());

    // 服务端 4xx / 客户端类 → 不可重试
    assert!(!SyncError::Protocol("HTTP 400".to_owned()).is_retryable());
    assert!(!SyncError::BatchTooLarge("批次过大".to_owned()).is_retryable());
    assert!(!SyncError::RejectedPermanent("bad_signature".to_owned()).is_retryable());
    assert!(!SyncError::Crypto("解密失败".to_owned()).is_retryable());
}

/// 一致性类必须**立即**让用户看到。
#[test]
fn 一致性类立即可见() {
    assert!(SyncError::ChainBroken("链断裂".to_owned()).is_user_visible_immediately());
    assert!(SyncError::SignatureInvalid("验签失败".to_owned()).is_user_visible_immediately());
    assert!(SyncError::RejectedPermanent("设备被吊销".to_owned()).is_user_visible_immediately());
    // 网络类**不**立即可见 —— 重试耗尽后才提示
    assert!(!SyncError::Transport("超时".to_owned()).is_user_visible_immediately());
}
