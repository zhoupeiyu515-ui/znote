//! 写入签名（Ed25519）。
//!
//! 规格见 `docs/SPEC-core-crypto.md` §3。
//!
//! **为什么必须非对称**（D-25）：中继持有公钥即可验签，但**无法伪造签名**。
//! 对称密钥体系（HMAC）在「中继被入侵」的威胁模型下**无解**——
//! 中继自己就能算 HMAC，压制写入照样成立，也无法识别设备、无法吊销单台设备。

use crate::CryptoError;
use ed25519_dalek::{Signature, Signer, SigningKey, VerifyingKey};

/// 签名长度（Ed25519 固定 64 字节）。
pub const SIGNATURE_LEN: usize = 64;

/// 一台设备的 Ed25519 密钥对。
///
/// 私钥由 `device_seed` 派生（规格 §1.2），**不落盘明文**——
/// Android 侧由 Keystore 保护，本 crate 只负责密码学运算。
pub struct DeviceKeys {
    signing: SigningKey,
}

impl DeviceKeys {
    /// 从 `device_seed` 派生密钥对。
    #[must_use]
    pub fn from_device_seed(device_seed: [u8; 32]) -> Self {
        Self {
            signing: SigningKey::from_bytes(&device_seed),
        }
    }

    /// 对消息签名，返回 64 字节签名。
    #[must_use]
    pub fn sign(&self, message: &[u8]) -> [u8; SIGNATURE_LEN] {
        self.signing.sign(message).to_bytes()
    }

    /// 本设备的公钥字节（中继登记它）。
    #[must_use]
    pub fn verifying_key_bytes(&self) -> [u8; 32] {
        self.signing.verifying_key().to_bytes()
    }
}

impl std::fmt::Debug for DeviceKeys {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("DeviceKeys(<redacted>)")
    }
}

/// 验签。
///
/// 用 `verify_strict`（拒绝非常规编码的签名），比 `verify` 更严。
///
/// 失败返回 [`CryptoError::SignatureInvalid`]，**不透露失败的具体原因**。
pub fn verify(
    verifying_key: &[u8; 32],
    message: &[u8],
    signature: &[u8; SIGNATURE_LEN],
) -> Result<(), CryptoError> {
    let key = VerifyingKey::from_bytes(verifying_key).map_err(|_| CryptoError::InvalidVerifyingKey)?;
    let sig = Signature::from_bytes(signature);
    key.verify_strict(message, &sig)
        .map_err(|_| CryptoError::SignatureInvalid)
}
