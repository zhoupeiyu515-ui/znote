//! 验签与验链 —— **T3 下的核心**。
//!
//! 规格见 [`SPEC-core-crypto.md`](../../docs/SPEC-core-crypto.md) §3.6.2 与
//! [`SPEC-core-sync.md`](../../docs/SPEC-core-sync.md) §3.2。
//!
//! ## 客户端必须自己验
//!
//! **中继侧验签在 T3 下可被绕过**（平台能改 Worker 代码）→ 客户端**必须在
//! 把数据写进本地状态表之前**自己验完。**先应用后验签 = 已经污染了。**
//!
//! ## 五步
//!
//! ```text
//! 对每条收到的 op：
//!   1. 按 device_id 分组，按 (lamport, instance) 排序
//!   2. 链起点：本地已知设备 → prev_hash 必须 == verified_head
//!             新设备       → prev_hash 必须是 32 字节全 0（genesis）
//!   3. 逐条：op[i].prev_hash == SHA256(op[i-1].signature)
//!   4. 验签：Ed25519_Verify(pubkey, sign_msg, signature)（v2 失败再试 v1）
//!   5. 任一步不过 → 拒收该设备的全部 op
//! ```

use crate::error::ChainVerdict;
use crate::op::{signature_hash, SyncOp, GENESIS_PREV_HASH, PREV_HASH_LEN};

/// 验单条 op 的签名（**不检查链**，只检查签名本身）。
///
/// 签名格式 v2 / v1 **依次尝试**（`SPEC-core-crypto.md` §3.6.3）——
/// 两者字节长度不同，试两种零协议改动，已签名的旧 op 仍然有效。
#[must_use]
pub fn verify_signature(
    op: &SyncOp,
    vault_id: &str,
    pubkey: &[u8; 32],
) -> ChainVerdict {
    let signature: &[u8; crate::op::SIGNATURE_LEN] = match op.signature.as_slice().try_into() {
        Ok(s) => s,
        Err(_) => {
            return ChainVerdict::SignatureInvalid(format!(
                "签名长度应为 {}，实际 {}",
                crate::op::SIGNATURE_LEN,
                op.signature.len()
            ))
        }
    };

    // v2（含 prev_hash）
    match op.sign_msg_v2(vault_id) {
        Ok(msg) => {
            if core_crypto::verify(pubkey, &msg, signature).is_ok() {
                return ChainVerdict::Ok;
            }
        }
        Err(e) => return ChainVerdict::SignatureInvalid(e.to_string()),
    }

    // v1（无 prev_hash）
    match op.sign_msg_v1(vault_id) {
        Ok(msg) => {
            if core_crypto::verify(pubkey, &msg, signature).is_ok() {
                ChainVerdict::Ok
            } else {
                ChainVerdict::SignatureInvalid("v1/v2 两种格式均验签失败".to_owned())
            }
        }
        Err(e) => ChainVerdict::SignatureInvalid(e.to_string()),
    }
}

/// 验一条 op 的**链位置**（`prev_hash` 是否等于期望的起点）。
#[must_use]
pub fn verify_prev_hash(op: &SyncOp, expected: &[u8; PREV_HASH_LEN]) -> ChainVerdict {
    let actual: &[u8; PREV_HASH_LEN] = match op.prev_hash.as_slice().try_into() {
        Ok(p) => p,
        Err(_) => {
            return ChainVerdict::Broken(format!(
                "prev_hash 长度应为 {PREV_HASH_LEN}，实际 {}",
                op.prev_hash.len()
            ))
        }
    };
    if actual == expected {
        ChainVerdict::Ok
    } else {
        ChainVerdict::Broken(format!(
            "链起点不符：期望 {}, 实际 {}",
            hex32(expected),
            hex32(actual)
        ))
    }
}

/// 验**一整条设备链** —— 返回该设备新的验证锚点。
///
/// @param ops 该设备的 op（**函数内会按 `(lamport, instance)` 排序**）
/// @param anchor 本地已锚定的链头；`None` = 新设备 → 起点必须是 genesis
pub fn verify_device_chain(
    mut ops: Vec<SyncOp>,
    vault_id: &str,
    pubkey: &[u8; 32],
    anchor: Option<&[u8; PREV_HASH_LEN]>,
) -> Result<[u8; PREV_HASH_LEN], ChainVerdict> {
    if ops.is_empty() {
        return Err(ChainVerdict::Broken("空链".to_owned()));
    }

    // 1) 排序：按 (lamport, instance)
    ops.sort_by(|a, b| {
        let (la, _, ia) = a.arbitration_meta();
        let (lb, _, ib) = b.arbitration_meta();
        la.cmp(&lb).then(ia.cmp(ib))
    });

    // 2) 链起点
    let start = anchor.copied().unwrap_or(GENESIS_PREV_HASH);
    if let ChainVerdict::Broken(msg) = verify_prev_hash(&ops[0], &start) {
        return Err(ChainVerdict::Broken(msg));
    }

    // 3) + 4) 逐条验链 + 验签
    let mut expect = start;
    for op in &ops {
        if let ChainVerdict::Broken(msg) = verify_prev_hash(op, &expect) {
            return Err(ChainVerdict::Broken(msg));
        }
        if let ChainVerdict::SignatureInvalid(msg) = verify_signature(op, vault_id, pubkey) {
            return Err(ChainVerdict::SignatureInvalid(msg));
        }
        expect = signature_hash(&op.signature);
    }

    Ok(expect)
}

fn hex32(bytes: &[u8; PREV_HASH_LEN]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}
