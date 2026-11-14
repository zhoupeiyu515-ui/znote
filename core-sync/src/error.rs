//! 同步错误类型。
//!
//! **失败必须可分类**（`SPEC-core-sync.md` §4.1 的失败分类与退避）：
//! 「网络不通」可以重试，「签名被拒」不能重试 —— 混在一起会导致
//! 客户端对着一个永远推不上去的 op 无限重试。

use std::fmt;

/// 同步过程的错误。
#[derive(Debug, thiserror::Error)]
pub enum SyncError {
    /// 网络 / 传输层失败 —— **可重试**。
    #[error("传输失败: {0}")]
    Transport(String),

    /// 中继返回的报文无法解析 —— **不可重试**（重试同一份坏数据没有意义）。
    #[error("中继响应无法解析: {0}")]
    Protocol(String),

    /// 本地状态不满足前置条件（如未注册设备公钥）。
    #[error("本地状态错误: {0}")]
    LocalState(String),

    /// 加密 / 解密失败。
    #[error("加解密失败: {0}")]
    Crypto(String),

    /// **验签失败** —— 收到的 op 不是该设备签的（T3 下的攻击信号）。
    #[error("验签失败: {0}")]
    SignatureInvalid(String),

    /// **签名链断裂** —— 中继给的数据与本地锚点对不上。
    ///
    /// ⚠️ 这条**必须显性上报给用户**（`SPEC-core-sync.md` §3.4 / P5），
    /// **不许被自动修复掩盖** —— 那会训练用户忽略告警。
    #[error("签名链断裂: {0}")]
    ChainBroken(String),

    /// 批量载荷超过上限。
    #[error("批次过大: {0}")]
    BatchTooLarge(String),

    /// 被中继拒绝，且**不可重试**（`bad_signature` / `unknown_device`）。
    #[error("被中继拒绝且不可重试: {0}")]
    RejectedPermanent(String),

    /// 载荷的某字段越界（如 lamport 超过 i64 上限）。
    #[error("字段越界: {0}")]
    FieldOutOfRange(String),
}

/// 链验证的结果 —— 区分「验签失败」与「链断裂」，
/// 因为两者的处置不同（前者拒收该 op，后者暂停该设备的同步）。
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ChainVerdict {
    /// 通过。
    Ok,
    /// 验签失败（签名与内容不匹配）。
    SignatureInvalid(String),
    /// 链断裂（`prev_hash` 与锚点或前一条对不上）。
    Broken(String),
}

impl fmt::Display for ChainVerdict {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Ok => write!(f, "ok"),
            Self::SignatureInvalid(m) => write!(f, "验签失败: {m}"),
            Self::Broken(m) => write!(f, "链断裂: {m}"),
        }
    }
}
