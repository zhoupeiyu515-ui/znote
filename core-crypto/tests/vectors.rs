//! 黄金向量测试 —— 固定输入 → 固定输出。
//!
//! CLAUDE.md §5.3 强制要求：`core-crypto` 必须有黄金向量测试，防止算法实现漂移。
//! 规格见 `docs/SPEC-core-crypto.md` §5。
//!
//! **固定输入**见规格 §5.2；**期望输出**固化在本文件里。
//! 任何一项变了，本文件必须**显式更新**并说明原因——这正是它存在的意义。

use core_crypto::{
    build_aad, build_sign_msg, derive_device_seed, derive_k_auth, derive_k_data, open, seal,
    seal_with_nonce, sign::DeviceKeys, verify, DataKey, DeviceId, RootSeed, CryptoError,
    NONCE_LEN, SIGNATURE_LEN,
};
use sha2::{Digest, Sha256};

// ───────────────────────── 固定输入（规格 §5.2） ─────────────────────────

const VAULT_ID: &str = "test-vault-0001";
const DEVICE_ID: &str = "ZN0TE2TESTDEV1CE0000000000";
const INSTANCE: &str = "i1";
const LAMPORT: u64 = 501;
const TS: i64 = 1_730_000_000_000;
const BLOCK_ID: &str = "01JTESTBLOCK0000000000000A";
const PROP_KEY: &str = "body";
const PLAINTEXT: &str = "Z-Note 黄金向量测试明文";

const SEED_HEX: &str = "6478af442cf3882a0fd8392dd6fc7ce7";
const K_DATA_HEX: &str = "85f8998acbbbb7c1332a604f76ddc83dfbfb46d71905c98f726872e0f82b82a1";
const K_AUTH_HEX: &str = "c7d735206d6a854e108c21ba78d1b569ad35e893131aeec69225726b03096444";
const DEVICE_SEED_HEX: &str = "0a15a76386825dc36d60acd98ff028b8165b2c86a6c4a04afba3e4e615fbb76c";
const PUBKEY_HEX: &str = "70c2bb75e88d9be6af8b96e68980d947d5d1d5a70ccc44d28c1772e8024894e7";
const CT_HEX: &str = "e626845e660aa4ac8b28fe19a398ea4602266d05e02e312883cb7c2604aa2df3f\
                      a55c633310f8e763124484a00f47f";
const SIG_HEX: &str = "29774e5205b1f68bfa96edf9a9f89d4ffe2b4226b90c5b46a7ff24e735e94371\
                      3faeb7053a2f6292bd6e4f77d450b1e84de9504e59215ad8c14e2455a175cb0a";
const MNEMONIC: &str =
    "good shell speed fly decade bench disorder already column retire busy soldier";

fn sha256_of(label: &str) -> [u8; 32] {
    let digest = Sha256::digest(label.as_bytes());
    let mut out = [0u8; 32];
    out.copy_from_slice(&digest);
    out
}

fn test_seed() -> RootSeed {
    let full = sha256_of("znote/test/seed/v1");
    let mut bytes = [0u8; 16];
    bytes.copy_from_slice(&full[..16]);
    RootSeed::from_bytes(bytes)
}

fn test_nonce() -> [u8; NONCE_LEN] {
    let full = sha256_of("znote/test/nonce/v1");
    let mut out = [0u8; NONCE_LEN];
    out.copy_from_slice(&full[..NONCE_LEN]);
    out
}

fn test_aad() -> Vec<u8> {
    build_aad(
        VAULT_ID,
        BLOCK_ID,
        PROP_KEY,
        LAMPORT,
        DEVICE_ID,
        INSTANCE,
        TS,
    )
}

fn data_key() -> DataKey {
    DataKey::from_bytes(derive_k_data(&test_seed(), VAULT_ID).expect("派生必须成功"))
}

// ───────────────────────── 1. HKDF 派生 ─────────────────────────

/// 三条派生线各自产出固定密钥。
///
/// 任一条派生线的参数（salt / info 标签 / 长度）被改动 → 本测试立刻失败。
#[test]
fn golden_hkdf_derivation() {
    let seed = test_seed();
    assert_eq!(hex::encode(seed.to_bytes()), SEED_HEX);
    assert_eq!(
        hex::encode(derive_k_data(&seed, VAULT_ID).expect("派生 k_data")),
        K_DATA_HEX
    );
    assert_eq!(
        hex::encode(derive_k_auth(&seed, VAULT_ID).expect("派生 k_auth")),
        K_AUTH_HEX
    );
    assert_eq!(
        hex::encode(
            derive_device_seed(&seed, VAULT_ID, DEVICE_ID).expect("派生 device_seed")
        ),
        DEVICE_SEED_HEX
    );
}

/// `k_data` 与 `k_auth` 必须**互不相同**（不同 `info` label → 互不可推）。
#[test]
fn derived_keys_are_distinct() {
    let seed = test_seed();
    let data = derive_k_data(&seed, VAULT_ID).expect("派生 k_data");
    let auth = derive_k_auth(&seed, VAULT_ID).expect("派生 k_auth");
    assert_ne!(data, auth);
}

// ───────────────────────── 2/3. Ed25519 签名与验签 ─────────────────────────

/// 固定消息 → 固定 64 字节签名。
#[test]
fn golden_signature() {
    let device_seed = derive_device_seed(&test_seed(), VAULT_ID, DEVICE_ID).expect("派生");
    let keys = DeviceKeys::from_device_seed(device_seed);
    assert_eq!(hex::encode(keys.verifying_key_bytes()), PUBKEY_HEX);

    let key = data_key();
    let aad = test_aad();
    let nonce = test_nonce();
    let ciphertext = seal_with_nonce(&key, PLAINTEXT.as_bytes(), &aad, &nonce).expect("加密");
    let sign_msg = build_sign_msg(&aad, &nonce, &ciphertext);

    let signature = keys.sign(&sign_msg);
    assert_eq!(signature.len(), SIGNATURE_LEN);
    assert_eq!(hex::encode(signature), SIG_HEX);
}

/// 验签通过。
#[test]
fn verify_accepts_valid_signature() {
    let device_seed = derive_device_seed(&test_seed(), VAULT_ID, DEVICE_ID).expect("派生");
    let keys = DeviceKeys::from_device_seed(device_seed);
    let msg = b"znote signing message";
    let signature = keys.sign(msg);
    assert_eq!(
        verify(&keys.verifying_key_bytes(), msg, &signature),
        Ok(())
    );
}

/// 消息改 1 bit → 验签失败。
#[test]
fn verify_rejects_tampered_message() {
    let device_seed = derive_device_seed(&test_seed(), VAULT_ID, DEVICE_ID).expect("派生");
    let keys = DeviceKeys::from_device_seed(device_seed);
    let msg = b"znote signing message";
    let signature = keys.sign(msg);

    let mut tampered = msg.to_vec();
    tampered[0] ^= 0x01;
    assert_eq!(
        verify(&keys.verifying_key_bytes(), &tampered, &signature),
        Err(CryptoError::SignatureInvalid)
    );
}

/// 签名改 1 bit → 验签失败。
#[test]
fn verify_rejects_tampered_signature() {
    let device_seed = derive_device_seed(&test_seed(), VAULT_ID, DEVICE_ID).expect("派生");
    let keys = DeviceKeys::from_device_seed(device_seed);
    let msg = b"znote signing message";
    let mut signature = keys.sign(msg);
    signature[0] ^= 0x01;
    assert_eq!(
        verify(&keys.verifying_key_bytes(), msg, &signature),
        Err(CryptoError::SignatureInvalid)
    );
}

/// **D-25 的核心断言**：签名覆盖仲裁元信息 → 改 `lamport` 就验不过。
///
/// 这条断言直接对应"中继把 lamport 改成 `u64::MAX` → 全局写入冻结"那个洞。
#[test]
fn signature_covers_arbitration_metadata() {
    let device_seed = derive_device_seed(&test_seed(), VAULT_ID, DEVICE_ID).expect("派生");
    let keys = DeviceKeys::from_device_seed(device_seed);
    let key = data_key();
    let nonce = test_nonce();

    let honest_aad = test_aad();
    let ciphertext = seal_with_nonce(&key, PLAINTEXT.as_bytes(), &honest_aad, &nonce).expect("加密");
    let signature = keys.sign(&build_sign_msg(&honest_aad, &nonce, &ciphertext));

    // 中继把 lamport 从 501 改成 u64::MAX
    let tampered_aad = build_aad(
        VAULT_ID,
        BLOCK_ID,
        PROP_KEY,
        u64::MAX,
        DEVICE_ID,
        INSTANCE,
        TS,
    );
    let tampered_msg = build_sign_msg(&tampered_aad, &nonce, &ciphertext);

    assert_eq!(
        verify(&keys.verifying_key_bytes(), &tampered_msg, &signature),
        Err(CryptoError::SignatureInvalid),
        "签名必须覆盖 lamport"
    );
}

// ───────────────────────── 4/5/6. AEAD ─────────────────────────

/// 固定 nonce + 固定明文 + 固定 AAD → 固定密文。
#[test]
fn golden_aead_ciphertext() {
    let key = data_key();
    let aad = test_aad();
    let nonce = test_nonce();
    let ciphertext = seal_with_nonce(&key, PLAINTEXT.as_bytes(), &aad, &nonce).expect("加密");
    assert_eq!(hex::encode(&ciphertext), CT_HEX);
}

/// 解密还原明文。
#[test]
fn aead_round_trip() {
    let key = data_key();
    let aad = test_aad();
    let nonce = test_nonce();
    let ciphertext = seal_with_nonce(&key, PLAINTEXT.as_bytes(), &aad, &nonce).expect("加密");
    let plaintext = open(&key, &nonce, &ciphertext, &aad).expect("解密");
    assert_eq!(plaintext, PLAINTEXT.as_bytes());
}

/// 改 AAD 里的 `lamport` 一个 bit → **认证失败**，不返回任何明文。
#[test]
fn aead_detects_metadata_tampering() {
    let key = data_key();
    let nonce = test_nonce();
    let honest_aad = test_aad();
    let ciphertext = seal_with_nonce(&key, PLAINTEXT.as_bytes(), &honest_aad, &nonce).expect("加密");

    let tampered_aad = build_aad(
        VAULT_ID,
        BLOCK_ID,
        PROP_KEY,
        LAMPORT + 1,
        DEVICE_ID,
        INSTANCE,
        TS,
    );
    assert_eq!(
        open(&key, &nonce, &ciphertext, &tampered_aad),
        Err(CryptoError::AeadAuthFailed),
        "AAD 绑定全部仲裁元信息，改 lamport 必须认证失败"
    );
}

/// 改密文一个 bit → 认证失败。
#[test]
fn aead_detects_ciphertext_tampering() {
    let key = data_key();
    let aad = test_aad();
    let nonce = test_nonce();
    let mut ciphertext =
        seal_with_nonce(&key, PLAINTEXT.as_bytes(), &aad, &nonce).expect("加密");
    ciphertext[0] ^= 0x01;
    assert_eq!(
        open(&key, &nonce, &ciphertext, &aad),
        Err(CryptoError::AeadAuthFailed)
    );
}

/// 随机 nonce：同一明文加密 100 次 → 100 个不同 nonce、100 个不同密文。
///
/// 这条守住"不使用确定性 nonce"的决定（规格 §2.2）。
#[test]
fn random_nonce_yields_distinct_ciphertexts() {
    let key = data_key();
    let aad = test_aad();
    let mut nonces = std::collections::BTreeSet::new();
    let mut ciphertexts = std::collections::BTreeSet::new();

    for _ in 0..100 {
        let (ciphertext, nonce) = seal(&key, PLAINTEXT.as_bytes(), &aad).expect("加密");
        assert!(nonces.insert(nonce), "nonce 必须唯一");
        assert!(ciphertexts.insert(ciphertext), "密文必须各不相同");
    }
}

// ───────────────────────── 8. 域分离 ─────────────────────────

/// 同一个 seed、两个不同的 vault → 派生出**不同**的 `k_data`。
#[test]
fn different_vaults_yield_different_keys() {
    let seed = test_seed();
    let a = derive_k_data(&seed, "test-vault-0001").expect("派生");
    let b = derive_k_data(&seed, "test-vault-0002").expect("派生");
    assert_ne!(a, b, "跨 vault 必须域分离");
}

/// 同一个 seed、同一个 vault、同一个 device_id → 派生出**相同**的 device_seed
/// （这是"恢复 seed 就能重建设备私钥"的前提）。
#[test]
fn device_seed_is_reproducible_from_seed() {
    let seed = test_seed();
    let first = derive_device_seed(&seed, VAULT_ID, DEVICE_ID).expect("派生");
    let second = derive_device_seed(&seed, VAULT_ID, DEVICE_ID).expect("派生");
    assert_eq!(first, second);
}

/// 不同 device_id → 不同 device_seed（否则无法识别设备）。
#[test]
fn different_devices_yield_different_device_seeds() {
    let seed = test_seed();
    let a = derive_device_seed(&seed, VAULT_ID, DEVICE_ID).expect("派生");
    let b = derive_device_seed(&seed, VAULT_ID, "ZN0TE2TESTDEV1CE0000000001").expect("派生");
    assert_ne!(a, b);
}

// ───────────────────────── 助记词 ─────────────────────────

/// 助记词往返：seed → 12 词 → seed。
#[test]
fn mnemonic_round_trip() {
    let seed = test_seed();
    let mnemonic = seed.to_mnemonic();
    assert_eq!(mnemonic, MNEMONIC);
    assert_eq!(mnemonic.split_whitespace().count(), 12, "必须是 12 个词");

    let restored = RootSeed::from_mnemonic(&mnemonic).expect("恢复");
    assert_eq!(restored.to_bytes(), seed.to_bytes());
}

/// 非法助记词被拒绝。
#[test]
fn invalid_mnemonic_is_rejected() {
    assert!(RootSeed::from_mnemonic("not a valid mnemonic at all").is_err());
    assert!(RootSeed::from_mnemonic("").is_err());
}

// ───────────────────────── DeviceId ─────────────────────────

/// 设备 ID 往返，且**长度恒定**（SPEC-core-model §3.2 要求等长）。
#[test]
fn device_id_round_trip_and_is_fixed_length() {
    let id = DeviceId::generate().expect("生成");
    assert_eq!(id.as_str().len(), 26, "设备 ID 必须等长，字典序才等价于随机序");
    let parsed = DeviceId::parse(id.as_str()).expect("解析");
    assert_eq!(parsed, id);
}

/// 两个随机设备 ID 不相同。
#[test]
fn generated_device_ids_differ() {
    let a = DeviceId::generate().expect("生成");
    let b = DeviceId::generate().expect("生成");
    assert_ne!(a, b);
}

/// 非法设备 ID 被拒绝：长度不对、含被排除的 `I` / `L` / `O` / `U`、非规范编码。
#[test]
fn invalid_device_ids_are_rejected() {
    assert!(DeviceId::parse("").is_err());
    assert!(DeviceId::parse("TOOSHORT").is_err());
    assert!(DeviceId::parse(&"I".repeat(26)).is_err());
    assert!(DeviceId::parse(&"L".repeat(26)).is_err());
    assert!(DeviceId::parse(&"O".repeat(26)).is_err());
    assert!(DeviceId::parse(&"U".repeat(26)).is_err());
    assert!(DeviceId::parse(&"A".repeat(27)).is_err());
}

// ───────────────────────── 密钥不外泄 ─────────────────────────

/// `Debug` 不得打印密钥内容。
#[test]
fn debug_output_redacts_secrets() {
    let seed = test_seed();
    let debug = format!("{seed:?}");
    assert!(debug.contains("redacted"), "seed 的 Debug 必须脱敏：{debug}");
    assert!(!debug.contains(SEED_HEX));

    let key = data_key();
    let debug = format!("{key:?}");
    assert!(debug.contains("redacted"));
    assert!(!debug.contains(&hex::encode(derive_k_data(&seed, VAULT_ID).expect("派生"))));

    let device_seed = derive_device_seed(&seed, VAULT_ID, DEVICE_ID).expect("派生");
    let keys = DeviceKeys::from_device_seed(device_seed);
    let debug = format!("{keys:?}");
    assert!(debug.contains("redacted"));
}
