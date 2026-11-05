//! 规范编码（canonical encoding）。
//!
//! 规格见 `docs/SPEC-core-crypto.md` §2.3（AAD）与 §2.4（编码规则）。
//!
//! **为什么需要长度前缀**：AAD 与签名消息都是多个字段的拼接。
//! 若直接拼接，`("ab", "c")` 与 `("a", "bc")` 会得到同样的字节序列 →
//! 中继就能把一个字段的尾巴挪到下一个字段的头上去。长度前缀消除这种歧义。

/// 编码一段字节：`u32_be(len) ‖ bytes`。
pub fn enc_bytes(out: &mut Vec<u8>, bytes: &[u8]) {
    out.extend_from_slice(&(bytes.len() as u32).to_be_bytes());
    out.extend_from_slice(bytes);
}

/// 编码一个 `u64`：固定 8 字节大端，无长度前缀。
pub fn enc_u64(out: &mut Vec<u8>, value: u64) {
    out.extend_from_slice(&value.to_be_bytes());
}

/// 编码一个 `i64`：固定 8 字节大端（补码），无长度前缀。
pub fn enc_i64(out: &mut Vec<u8>, value: i64) {
    out.extend_from_slice(&value.to_be_bytes());
}

/// 构造 AEAD 的附加认证数据（AAD）。
///
/// **AAD 绑定全部仲裁元信息** —— 中继若改写其中任何一个字段，
/// 客户端解密时 AEAD 认证就会失败（可检测）。字段与顺序**不得改动**。
#[must_use]
pub fn build_aad(
    vault_id: &str,
    block_id: &str,
    key: &str,
    lamport: u64,
    device_id: &str,
    instance: &str,
    ts: i64,
) -> Vec<u8> {
    let mut out = Vec::with_capacity(128);
    enc_bytes(&mut out, vault_id.as_bytes());
    enc_bytes(&mut out, block_id.as_bytes());
    enc_bytes(&mut out, key.as_bytes());
    enc_u64(&mut out, lamport);
    enc_bytes(&mut out, device_id.as_bytes());
    enc_bytes(&mut out, instance.as_bytes());
    enc_i64(&mut out, ts);
    out
}

/// 构造签名消息：`aad ‖ enc(nonce) ‖ enc(ciphertext)`。
///
/// **签名覆盖全部仲裁元信息 + nonce + 密文** —— 这是 D-25 的核心：
/// 不覆盖 `lamport` 的话，中继把它改成 `u64::MAX` 就能压制其他所有设备。
#[must_use]
pub fn build_sign_msg(aad: &[u8], nonce: &[u8; 12], ciphertext: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(aad.len() + 12 + ciphertext.len() + 8);
    out.extend_from_slice(aad);
    enc_bytes(&mut out, nonce);
    enc_bytes(&mut out, ciphertext);
    out
}
