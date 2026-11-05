//! AEAD 加解密（ChaCha20-Poly1305）。
//!
//! 规格见 `docs/SPEC-core-crypto.md` §2。
//!
//! **nonce 用随机，不用确定性**（规格 §2.2）：确定性 nonce 会把「lamport 不复用」
//! 从正确性前提升级为**密码学安全前提** —— 一次客户端 bug 就会导致 nonce 复用，
//! 而 ChaCha20-Poly1305 的 nonce 复用**直接泄露密钥**。

use crate::CryptoError;
use chacha20poly1305::{
    aead::{Aead, KeyInit, Payload},
    ChaCha20Poly1305, Nonce,
};
use zeroize::ZeroizeOnDrop;

/// nonce 长度（ChaCha20-Poly1305 规定 96 bit）。
pub const NONCE_LEN: usize = 12;

/// 数据加密密钥（`k_data`）。
///
/// `Debug` 打印 `<redacted>`，析构时清零。
pub struct DataKey([u8; 32]);

impl DataKey {
    /// 从字节构造。
    #[must_use]
    pub const fn from_bytes(bytes: [u8; 32]) -> Self {
        Self(bytes)
    }
}

impl std::fmt::Debug for DataKey {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("DataKey(<redacted>)")
    }
}

impl ZeroizeOnDrop for DataKey {}

/// 加密 `plaintext`，返回 `(密文, nonce)`。
///
/// `aad` 是附加认证数据 —— **必须与解密时完全一致**，否则认证失败。
/// 典型用法：`aad = build_aad(vault_id, block_id, key, lamport, device_id, instance, ts)`。
///
/// **nonce 是随机的**（规格 §2.2）→ 每次加密的密文都不同，这是**特性不是缺陷**。
pub fn seal(
    key: &DataKey,
    plaintext: &[u8],
    aad: &[u8],
) -> Result<(Vec<u8>, [u8; NONCE_LEN]), CryptoError> {
    let mut nonce = [0u8; NONCE_LEN];
    getrandom::fill(&mut nonce).map_err(|_| CryptoError::Entropy)?;
    let ciphertext = seal_with_nonce(key, plaintext, aad, &nonce)?;
    Ok((ciphertext, nonce))
}

/// 用**给定** nonce 加密。
///
/// ⚠️ **调用方必须保证 nonce 对同一密钥永不复用** —— ChaCha20-Poly1305 的
/// nonce 复用会**直接泄露密钥**。
///
/// 生产路径用 [`seal`]（随机 nonce）。本函数存在的理由是**黄金向量测试**
/// 需要确定性的密文；以及协议上需要由调用方掌控 nonce 的场景。
pub fn seal_with_nonce(
    key: &DataKey,
    plaintext: &[u8],
    aad: &[u8],
    nonce: &[u8; NONCE_LEN],
) -> Result<Vec<u8>, CryptoError> {
    let cipher = ChaCha20Poly1305::new((&key.0).into());
    let nonce = Nonce::try_from(nonce.as_slice()).map_err(|_| CryptoError::AeadEncrypt)?;
    cipher
        .encrypt(
            &nonce,
            Payload {
                msg: plaintext,
                aad,
            },
        )
        .map_err(|_| CryptoError::AeadEncrypt)
}

/// 解密 `ciphertext`。
///
/// **认证失败**（密文被改，或 `aad` 与加密时不同）→ 返回
/// [`CryptoError::AeadAuthFailed`]，**不返回任何明文**。
pub fn open(
    key: &DataKey,
    nonce: &[u8; NONCE_LEN],
    ciphertext: &[u8],
    aad: &[u8],
) -> Result<Vec<u8>, CryptoError> {
    let cipher = ChaCha20Poly1305::new((&key.0).into());
    let nonce = Nonce::try_from(nonce.as_slice()).map_err(|_| CryptoError::AeadAuthFailed)?;
    cipher
        .decrypt(
            &nonce,
            Payload {
                msg: ciphertext,
                aad,
            },
        )
        .map_err(|_| CryptoError::AeadAuthFailed)
}
