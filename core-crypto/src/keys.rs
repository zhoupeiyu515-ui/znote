//! 密钥材料与派生。
//!
//! 规格见 `docs/SPEC-core-crypto.md` §1。
//!
//! **三条派生线**（全部由同一个 root seed 派生，`info` 标签不同 → 互不可推）：
//! - `k_data`    → 仅设备持有，AEAD 加密 `value`
//! - `k_auth`    → 中继 + 设备，vault 级授权
//! - `device_seed` → 派生该设备的 Ed25519 私钥（因 `device_id` 不同而每设备不同）

use crate::CryptoError;
use hkdf::Hkdf;
use sha2::{Digest, Sha256};
use zeroize::ZeroizeOnDrop;

/// root seed 的字节长度（128 bit，对应 12 个 BIP39 词）。
pub const ROOT_SEED_LEN: usize = 16;

/// HKDF 的固定 salt 标签（规格 §1.3）。
const HKDF_SALT_LABEL: &str = "znote/v1/hkdf";

/// 派生用途标签。
const PURPOSE_DATA: &str = "data";
const PURPOSE_AUTH: &str = "auth";
const PURPOSE_DEVICE: &str = "device";

/// 设备 ID 的字符数（26 × 5 bit = 130 bit ≥ 128 bit）。
const DEVICE_ID_LEN: usize = 26;

/// Crockford Base32 字母表：**排除 `I` / `L` / `O` / `U`**（易与 1 / 0 混淆）。
const CROCKFORD_ALPHABET: &[u8; 32] = b"0123456789ABCDEFGHJKMNPQRSTVWXYZ";

/// root seed：唯一的高熵秘密。
///
/// - **不实现 `Clone`** —— 避免密钥被无意复制
/// - `Debug` 打印 `<redacted>` —— seed 绝不能进日志（CLAUDE.md §7.2）
/// - 析构时清零
pub struct RootSeed([u8; ROOT_SEED_LEN]);

impl RootSeed {
    /// 从 CSPRNG 生成。
    pub fn generate() -> Result<Self, CryptoError> {
        let mut bytes = [0u8; ROOT_SEED_LEN];
        getrandom::fill(&mut bytes).map_err(|_| CryptoError::Entropy)?;
        Ok(Self(bytes))
    }

    /// 从原始字节构造（用于导入 / 测试）。
    #[must_use]
    pub const fn from_bytes(bytes: [u8; ROOT_SEED_LEN]) -> Self {
        Self(bytes)
    }

    /// 取出原始字节。
    ///
    /// **调用方负责不外泄**——这个值等价于 seed 本身。
    #[must_use]
    pub fn to_bytes(&self) -> [u8; ROOT_SEED_LEN] {
        self.0
    }

    /// 导出为 BIP39 助记词（12 词）。
    ///
    /// 16 字节熵在 BIP39 里恒对应 12 词，因此这一步不会失败。
    #[must_use]
    pub fn to_mnemonic(&self) -> String {
        bip39::Mnemonic::from_entropy(&self.0)
            .map_or_else(|_| String::new(), |m| m.to_string())
    }

    /// 从助记词恢复。
    pub fn from_mnemonic(mnemonic: &str) -> Result<Self, CryptoError> {
        let parsed = bip39::Mnemonic::parse(mnemonic).map_err(|_| CryptoError::Mnemonic)?;
        let entropy = parsed.to_entropy();
        if entropy.len() != ROOT_SEED_LEN {
            return Err(CryptoError::MnemonicEntropyLength);
        }
        let mut bytes = [0u8; ROOT_SEED_LEN];
        bytes.copy_from_slice(entropy.as_slice());
        Ok(Self(bytes))
    }
}

impl std::fmt::Debug for RootSeed {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("RootSeed(<redacted>)")
    }
}

impl ZeroizeOnDrop for RootSeed {}

/// 派生 `k_data`（仅设备持有，用于 AEAD 加密 `value`）。
pub fn derive_k_data(seed: &RootSeed, vault_id: &str) -> Result<[u8; 32], CryptoError> {
    derive(seed.to_bytes().as_slice(), &build_info(PURPOSE_DATA, &[vault_id]))
}

/// 派生 `k_auth`（中继 + 设备，vault 级授权）。
pub fn derive_k_auth(seed: &RootSeed, vault_id: &str) -> Result<[u8; 32], CryptoError> {
    derive(seed.to_bytes().as_slice(), &build_info(PURPOSE_AUTH, &[vault_id]))
}

/// 派生该设备的 Ed25519 种子。
///
/// 因 `device_id` 不同而每设备不同 → 中继能识别设备、能吊销单台设备；
/// 同时**恢复 root seed 就能重建任意设备的私钥**（保住「恢复密钥派生一切」的模型）。
pub fn derive_device_seed(
    seed: &RootSeed,
    vault_id: &str,
    device_id: &str,
) -> Result<[u8; 32], CryptoError> {
    derive(
        seed.to_bytes().as_slice(),
        &build_info(PURPOSE_DEVICE, &[vault_id, device_id]),
    )
}

/// HKDF-SHA256 派生的固定参数（规格 §1.3）。
fn derive(ikm: &[u8], info: &[u8]) -> Result<[u8; 32], CryptoError> {
    let salt = Sha256::digest(HKDF_SALT_LABEL.as_bytes());
    let hk = Hkdf::<Sha256>::new(Some(&salt), ikm);
    let mut okm = [0u8; 32];
    hk.expand(info, &mut okm).map_err(|_| CryptoError::KdfExpand)?;
    Ok(okm)
}

/// 构造 HKDF 的 `info`：`"znote/v1/" + purpose [| part]*`。
fn build_info(purpose: &str, parts: &[&str]) -> Vec<u8> {
    let mut info = String::from("znote/v1/");
    info.push_str(purpose);
    for part in parts {
        info.push('|');
        info.push_str(part);
    }
    info.into_bytes()
}

/// 设备 ID：26 字符 Crockford Base32。
///
/// **必须等长**（SPEC-core-model §3.2）→ 字典序等价于随机序，
/// 让仲裁 tiebreak 不受设备 ID 分配顺序影响。
#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord)]
pub struct DeviceId(String);

impl DeviceId {
    /// 生成一个新的随机设备 ID。
    pub fn generate() -> Result<Self, CryptoError> {
        let mut bytes = [0u8; 16];
        getrandom::fill(&mut bytes).map_err(|_| CryptoError::Entropy)?;
        Ok(Self(encode_base32(&bytes)))
    }

    /// 解析并校验设备 ID（长度 + 字符集 + 规范编码）。
    pub fn parse(raw: &str) -> Result<Self, CryptoError> {
        if raw.len() != DEVICE_ID_LEN {
            return Err(CryptoError::InvalidDeviceId);
        }
        // 解码后再编码，检查是否规范（排除非零填充位）
        let bytes = decode_base32(raw).ok_or(CryptoError::InvalidDeviceId)?;
        if encode_base32(&bytes) != raw {
            return Err(CryptoError::InvalidDeviceId);
        }
        Ok(Self(raw.to_owned()))
    }

    /// 字符串形式。
    #[must_use]
    pub fn as_str(&self) -> &str {
        &self.0
    }
}

impl std::fmt::Display for DeviceId {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.0)
    }
}

/// 把 16 字节编码成 26 字符 Crockford Base32（130 位容量，最后一字符只用 3 位）。
fn encode_base32(bytes: &[u8; 16]) -> String {
    // 128 bit → 26 个 5 位组（130 位），最后一组的高 2 位补 0
    let mut out = String::with_capacity(DEVICE_ID_LEN);
    let mut acc: u32 = 0;
    let mut bits: u32 = 0;
    for byte in bytes {
        acc = (acc << 8) | u32::from(*byte);
        bits += 8;
        while bits >= 5 {
            bits -= 5;
            let index = ((acc >> bits) & 0x1f) as usize;
            out.push(char::from(CROCKFORD_ALPHABET[index]));
        }
    }
    if bits > 0 {
        let index = ((acc << (5 - bits)) & 0x1f) as usize;
        out.push(char::from(CROCKFORD_ALPHABET[index]));
    }
    out
}

/// 解码 26 字符 Crockford Base32 回 16 字节。
///
/// 返回 `None` 表示字符集非法或长度不对。
fn decode_base32(raw: &str) -> Option<[u8; 16]> {
    if raw.len() != DEVICE_ID_LEN {
        return None;
    }
    let mut acc: u32 = 0;
    let mut bits: u32 = 0;
    let mut out = [0u8; 16];
    let mut written = 0usize;
    for ch in raw.chars() {
        let index = CROCKFORD_ALPHABET.iter().position(|c| *c == ch as u8)? as u32;
        acc = (acc << 5) | index;
        bits += 5;
        if bits >= 8 {
            bits -= 8;
            if written < out.len() {
                out[written] = ((acc >> bits) & 0xff) as u8;
                written += 1;
            }
        }
    }
    if written != out.len() {
        return None;
    }
    Some(out)
}
