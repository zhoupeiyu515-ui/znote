//! Z-Note `core-crypto` —— 密钥派生、AEAD 加解密、写入签名。
//!
//! 权威规格：[`docs/SPEC-core-crypto.md`](../../docs/SPEC-core-crypto.md)（v1）
//! 决策史：[`docs/DESIGN-decisions.md`](../../docs/DESIGN-decisions.md) D25
//!
//! **本 crate 是纯逻辑**：不碰 IO、不依赖任何平台 API。
//! Android 侧用 Keystore 保护本地 seed，属于平台层职责，不在这里。
//!
//! **安全约束**（`../CLAUDE.md` §7.2）：
//! - 任何日志 / 错误信息 / 崩溃上报中都不得出现 seed、密钥、密文明文
//! - 所有持有密钥的类型都**手写 `Debug`** 输出 `<redacted>`，并 `ZeroizeOnDrop`

pub mod aead;
pub mod canonical;
pub mod keys;
pub mod sign;

pub use aead::{open, seal, seal_with_nonce, DataKey, NONCE_LEN};
pub use canonical::{build_aad, build_sign_msg, build_sign_msg_v2, enc_bytes, enc_i64, enc_u64};
pub use keys::{
    derive_device_seed, derive_k_auth, derive_k_data, DeviceId, RootSeed, ROOT_SEED_LEN,
};
pub use sign::{verify, DeviceKeys, SIGNATURE_LEN};

/// `core-crypto` 的错误类型。
///
/// **所有变体的消息都不含密钥、密文或明文内容**（CLAUDE.md §3.3）。
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
pub enum CryptoError {
    /// 随机源失败（CSPRNG 不可用）
    #[error("crypto: 随机源不可用")]
    Entropy,

    /// 助记词格式非法或校验和不匹配
    #[error("crypto: 助记词非法")]
    Mnemonic,

    /// 助记词对应的熵长度不符合预期
    #[error("crypto: 助记词熵长度错误")]
    MnemonicEntropyLength,

    /// HKDF 派生失败（长度越界等；正常参数下不可能发生）
    #[error("crypto: 密钥派生失败")]
    KdfExpand,

    /// AEAD 加密失败
    #[error("crypto: 加密失败")]
    AeadEncrypt,

    /// **AEAD 认证失败** —— 密文被篡改，或 AAD 与加密时不一致
    #[error("crypto: 认证失败（密文或附加数据被篡改）")]
    AeadAuthFailed,

    /// 签名验不过
    #[error("crypto: 签名无效")]
    SignatureInvalid,

    /// 验签用的公钥字节非法
    #[error("crypto: 验签公钥非法")]
    InvalidVerifyingKey,

    /// 设备 ID 格式非法
    #[error("crypto: 设备 ID 非法")]
    InvalidDeviceId,
}
