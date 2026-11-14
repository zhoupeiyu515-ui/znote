//! 同步操作（op）—— **线上格式**与**本地产生**。
//!
//! 规格：
//! - [`SPEC-core-model.md`](../../docs/SPEC-core-model.md) §4.2 —— op 的字段与中继协议
//! - [`SPEC-core-crypto.md`](../../docs/SPEC-core-crypto.md) §3.6 —— 签名链
//! - [`SPEC-core-sync.md`](../../docs/SPEC-core-sync.md) §2 —— 推送
//!
//! ## 签名在**产生 op 时**就做（不是发送时）
//!
//! 理由：签名覆盖 `prev_hash`（链状态），而 `prev_hash` 只在 op 产生的瞬间才确定。
//! 发送时再签 → 中途若本地又产生了新 op，链序就乱了。
//! 代价：未推送的 op 也已经签好了（Ed25519 本地 ~50µs，可忽略）。

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use crate::error::SyncError;

/// nonce 长度（ChaCha20-Poly1305 标准）。
pub const NONCE_LEN: usize = 12;

/// Ed25519 签名长度。
pub const SIGNATURE_LEN: usize = 64;

/// `prev_hash` 长度（SHA-256）。
pub const PREV_HASH_LEN: usize = 32;

/// genesis 的 `prev_hash` —— 32 字节全 0（某设备链的第一条 op）。
pub const GENESIS_PREV_HASH: [u8; PREV_HASH_LEN] = [0u8; PREV_HASH_LEN];

/// op 的**形态** —— **判别位是 `key` 是否为空**，**不是 `deleted` 布尔**。
///
/// | 形态 | 判据 | 仲裁元信息 |
/// |---|---|---|
/// | [`OpKind::PropertyWrite`] | `key` **非空** | `(lamport, device_id, instance)` |
/// | [`OpKind::BlockState`] | `key` **为空** | `(deleted_lamport, deleted_device, deleted_instance)` |
///
/// ⚠️ **为什么不能靠 `deleted` 布尔判别**：`deleted` 的含义是「**本 op 是删除事件（墓碑）**」，
/// 而**块级恢复事件的 `deleted` 是 `false`** —— 但它同样是**块级状态写入**，
/// 同样用删除元信息三元组仲裁（`SPEC-core-model.md` §3.3.1）。
/// 靠布尔判别会让恢复 op 走错分支：用它空的写入元信息去仲裁
/// → 它的三元组恒为 `(0, "", "")` → 永远排最前 → **恢复永远失效**。
///
/// ⚠️ **中继侧必须逐字节照抄这条判别**（relay 是 TS/JS）：
/// **按 `key === ""` 判别形态，绝不按 `deleted` 布尔**。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum OpKind {
    /// 属性写。
    PropertyWrite,
    /// 块级状态写入 —— 删除或恢复。
    BlockState,
}

/// 一条同步操作 —— 对应中继协议 `changes` 数组的一个元素。
///
/// **两种形态**（`SPEC-core-model.md` §4.2.1）：
///
/// | 形态 | 判据 | 字段 |
/// |---|---|---|
/// | **属性写** | `key` **非空** | `block_id` + `key` + 密文 + 仲裁元信息 |
/// | **块级状态写入**（删除 / 恢复） | `key` **为空** | `block_id` + 删除元信息 |
///
/// ⚠️ **形态的判别位是 `key` 是否为空，不是 `deleted` 布尔** —— 见 [`OpKind`]。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct SyncOp {
    /// 所属块。
    pub block_id: String,
    /// 属性键（**块级状态写入时为空** —— 这是形态的判别位）。
    #[serde(default)]
    pub key: String,
    /// AEAD nonce（12 字节）—— 接收方解密必需。
    #[serde(default, with = "crate::op::b64")]
    pub nonce: Vec<u8>,
    /// 密文（属性写时非空）。
    #[serde(default, with = "crate::op::b64")]
    pub ciphertext: Vec<u8>,
    /// 逻辑时钟 —— 仲裁三要素之一。
    pub lamport: u64,
    /// 写入设备 —— 仲裁三要素之一。
    pub device_id: String,
    /// 设备实例 —— 仲裁三要素之一。
    pub instance: String,
    /// 墙钟时间戳（毫秒）—— **仅显示用，不参与仲裁**。
    pub ts: i64,
    /// 本 op 是否是**删除事件（墓碑）**。
    ///
    /// ⚠️ **块级恢复不是墓碑** —— 它是「把块从删除态改回存活态」的状态写入，
    ///    `deleted = false`。本判据与形态（[`OpKind`]）**正交**。
    #[serde(default)]
    pub deleted: bool,
    /// 块级状态写入的逻辑时钟。
    #[serde(default)]
    pub deleted_lamport: u64,
    /// 块级状态写入的写入设备。
    #[serde(default)]
    pub deleted_device: String,
    /// 块级状态写入的设备实例。
    #[serde(default)]
    pub deleted_instance: String,
    /// Ed25519 签名（64 字节）。
    #[serde(default, with = "crate::op::b64")]
    pub signature: Vec<u8>,
    /// 上一条 op 签名的 SHA-256（32 字节）—— **链状态**。
    #[serde(default, with = "crate::op::b64")]
    pub prev_hash: Vec<u8>,
}

impl SyncOp {
    /// 该 op 的**形态**。
    ///
    /// ⚠️ 判据是 **`key` 是否为空**（属性 key 恒非空 —— 字符集约束
    ///    `[A-Za-z0-9_-]+`，见 `core_model::is_valid_identifier`）。
    #[must_use]
    pub fn kind(&self) -> OpKind {
        if self.key.is_empty() {
            OpKind::BlockState
        } else {
            OpKind::PropertyWrite
        }
    }

    /// 该 op 是否是**墓碑**（删除事件）。
    ///
    /// ⚠️ **块级恢复不是墓碑** —— 它是「把块从删除态改回存活态」的状态写入。
    /// 本判据（`deleted` 布尔）与形态（[`SyncOp::kind`]）**正交**。
    #[must_use]
    pub fn is_tombstone(&self) -> bool {
        self.deleted
    }

    /// 该 op 的**签名覆盖范围**里的仲裁元信息三元组。
    ///
    /// ⚠️ **按形态分流，不按 `deleted` 布尔**：
    /// - **块级状态写入**（删除 / 恢复）→ **一律**用删除元信息三元组
    ///   （`deleted_lamport` / `deleted_device` / `deleted_instance`）——
    ///   二者是**同一种事件**，共用一条仲裁规则（§3.3.1）。
    /// - **属性写** → 用普通元信息。
    ///
    /// ⚠️ 两套元信息**不能混用**，否则同一个值在两种语境下会产生不同的 AAD
    /// → 验签失败。
    #[must_use]
    pub fn arbitration_meta(&self) -> (u64, &str, &str) {
        match self.kind() {
            OpKind::BlockState => (
                self.deleted_lamport,
                &self.deleted_device,
                &self.deleted_instance,
            ),
            OpKind::PropertyWrite => (self.lamport, &self.device_id, &self.instance),
        }
    }

    /// 该 op 的**写入设备**。
    ///
    /// ⚠️ 块级状态写入的 `device_id` 字段是**空串**（见 [`OpSigner::create_delete_op`]）——
    ///    按设备分组链时**必须**用本方法，否则所有块级事件（删除 + 恢复）
    ///    会混进同一个空设备组（那条组的链永远验不上 → 全部被拒收）。
    #[must_use]
    pub fn author_device(&self) -> &str {
        match self.kind() {
            OpKind::BlockState => &self.deleted_device,
            OpKind::PropertyWrite => &self.device_id,
        }
    }

    /// 重建该 op 用的 AAD —— **必须与产生时逐字节一致**，否则 AEAD 认证失败。
    #[must_use]
    pub fn aad(&self, vault_id: &str) -> Vec<u8> {
        let (lamport, device_id, instance) = self.arbitration_meta();
        core_crypto::build_aad(
            vault_id,
            &self.block_id,
            &self.key,
            lamport,
            device_id,
            instance,
            self.ts,
        )
    }

    /// 该 op 的签名消息（v2 格式）。
    ///
    /// ⚠️ `prev_hash` 必须是 **32 字节** —— 长度不对说明 op 被截断或构造有误。
    pub fn sign_msg_v2(&self, vault_id: &str) -> Result<Vec<u8>, SyncError> {
        let nonce: &[u8; NONCE_LEN] = self
            .nonce
            .as_slice()
            .try_into()
            .map_err(|_| SyncError::FieldOutOfRange(format!("nonce 长度应为 {NONCE_LEN}")))?;
        let prev: &[u8; PREV_HASH_LEN] = self
            .prev_hash
            .as_slice()
            .try_into()
            .map_err(|_| SyncError::FieldOutOfRange(format!("prev_hash 长度应为 {PREV_HASH_LEN}")))?;
        Ok(core_crypto::build_sign_msg_v2(
            &self.aad(vault_id),
            nonce,
            &self.ciphertext,
            prev,
        ))
    }

    /// 该 op 的签名消息（v1 格式，**无 `prev_hash`**）。
    pub fn sign_msg_v1(&self, vault_id: &str) -> Result<Vec<u8>, SyncError> {
        let nonce: &[u8; NONCE_LEN] = self
            .nonce
            .as_slice()
            .try_into()
            .map_err(|_| SyncError::FieldOutOfRange(format!("nonce 长度应为 {NONCE_LEN}")))?;
        Ok(core_crypto::build_sign_msg(
            &self.aad(vault_id),
            nonce,
            &self.ciphertext,
        ))
    }
}

/// op 的**签名摘要** —— `prev_hash` 的来源（SHA-256 of signature）。
#[must_use]
pub fn signature_hash(signature: &[u8]) -> [u8; PREV_HASH_LEN] {
    let mut hasher = Sha256::new();
    hasher.update(signature);
    hasher.finalize().into()
}

/// base64 编解码（serde 用）—— 二进制字段在 JSON 里的标准表示。
pub mod b64 {
    use base64::Engine;
    use serde::{Deserialize, Deserializer, Serializer};

    /// 编码为空字节串 → 空字符串（避免 `null`）。
    pub fn serialize<S: Serializer>(bytes: &[u8], s: S) -> Result<S::Ok, S::Error> {
        if bytes.is_empty() {
            s.serialize_str("")
        } else {
            s.serialize_str(&base64::engine::general_purpose::STANDARD.encode(bytes))
        }
    }

    /// 解码；空串 → 空字节串。
    pub fn deserialize<'de, D: Deserializer<'de>>(d: D) -> Result<Vec<u8>, D::Error> {
        let raw = String::deserialize(d)?;
        if raw.is_empty() {
            return Ok(Vec::new());
        }
        base64::engine::general_purpose::STANDARD
            .decode(raw.as_bytes())
            .map_err(serde::de::Error::custom)
    }
}

/// op 的产生器 —— **签名在产生时完成**（`SPEC-core-sync.md` §2.2）。
///
/// 理由：签名覆盖 `prev_hash`（链状态），而 `prev_hash` 只在 op 产生的瞬间才确定。
/// 发送时再签 → 中途若本地又产生了新 op，链序就乱了。
///
/// 用法（本地写一条属性）：
/// ```ignore
/// let op = signer.create_property_op("block-1", "body", b"hello", 501, ts)?;
/// state.record_local(op);   // 进 oplog，并推进 chain_head
/// ```
#[derive(Debug)]
pub struct OpSigner {
    keys: core_crypto::DeviceKeys,
    data_key: core_crypto::DataKey,
    vault_id: String,
    device_id: String,
    instance: String,
    chain_head: [u8; PREV_HASH_LEN],
}

impl OpSigner {
    /// 新建产生器。
    #[must_use]
    pub fn new(
        keys: core_crypto::DeviceKeys,
        data_key: core_crypto::DataKey,
        vault_id: &str,
        device_id: &str,
        instance: &str,
    ) -> Self {
        Self {
            keys,
            data_key,
            vault_id: vault_id.to_owned(),
            device_id: device_id.to_owned(),
            instance: instance.to_owned(),
            chain_head: GENESIS_PREV_HASH,
        }
    }

    /// 本设备的公钥（中继登记它）。
    #[must_use]
    pub fn verifying_key(&self) -> [u8; 32] {
        self.keys.verifying_key_bytes()
    }

    /// 当前的上链锚点（`chain_head`）。
    #[must_use]
    pub fn chain_head(&self) -> [u8; PREV_HASH_LEN] {
        self.chain_head
    }

    /// 从已有状态恢复锚点（重启后继续接链）。
    pub fn restore_chain_head(&mut self, head: [u8; PREV_HASH_LEN]) {
        self.chain_head = head;
    }

    /// 产生一条**属性写** op（加密 + 签名 + 接链）。
    pub fn create_property_op(
        &mut self,
        block_id: &str,
        key: &str,
        plaintext: &[u8],
        lamport: u64,
        ts: i64,
    ) -> Result<SyncOp, SyncError> {
        let mut op = SyncOp {
            block_id: block_id.to_owned(),
            key: key.to_owned(),
            nonce: Vec::new(),
            ciphertext: Vec::new(),
            lamport,
            device_id: self.device_id.clone(),
            instance: self.instance.clone(),
            ts,
            deleted: false,
            deleted_lamport: 0,
            deleted_device: String::new(),
            deleted_instance: String::new(),
            signature: Vec::new(),
            prev_hash: self.chain_head.to_vec(),
        };
        self.encrypt_and_sign(&mut op, plaintext)?;
        Ok(op)
    }

    /// 产生一条**块级删除** op。
    ///
    /// ⚠️ 删除**绝对生效**（D27 / `SPEC-core-model.md` §3.3.1）：墓碑一旦写入，
    ///    **普通编辑不能复活它**（属性写不参与块级仲裁）。
    ///
    /// @param block_id 目标块
    /// @param lamport 删除状态的逻辑时钟（**必须大于**已有的属性写 lamport）
    /// @param ts 墙钟（仅显示 / 回收站可见期）
    pub fn create_delete_op(
        &mut self,
        block_id: &str,
        lamport: u64,
        ts: i64,
    ) -> Result<SyncOp, SyncError> {
        self.create_block_state_op(block_id, true, lamport, ts)
    }

    /// 产生一条**块级恢复** op（撤销删除）。
    ///
    /// ⚠️ 恢复是**显式的块级状态写入**（`SPEC-core-model.md` §3.3.1 / §3.6.5）：
    ///    `deleted = false` + `deleted_lamport = L'`（**`L'` 必须 > 删除时的 `L`**，
    ///    否则仲裁输 → 块不会复活）。
    ///
    /// ⚠️ 它**不是**「再写一次属性」—— 那只会写属性，**不会复活块**。
    ///    属性值本身在墓碑期间**并未消失**（仍在 oplog 与服务端 `block_property` 表里），
    ///    因此恢复后内容自然回来，**无需重新上传**。
    ///
    /// @param block_id 目标块
    /// @param lamport 恢复状态的逻辑时钟（**必须大于删除时的 lamport**）
    /// @param ts 墙钟（仅显示）
    pub fn create_restore_op(
        &mut self,
        block_id: &str,
        lamport: u64,
        ts: i64,
    ) -> Result<SyncOp, SyncError> {
        self.create_block_state_op(block_id, false, lamport, ts)
    }

    /// 产生一条**块级状态写入** op（删除或恢复）—— 二者的**唯一**构造点。
    ///
    /// ⚠️ **删除与恢复共用这一条路径**是刻意的：它们是同一种事件，
    ///    只有 `deleted` 布尔不同，仲裁走同一份规则（§3.3.1）。
    ///
    /// @param block_id 目标块
    /// @param deleted `true` = 删除事件（墓碑）；`false` = 恢复事件
    /// @param lamport 块级状态的逻辑时钟
    /// @param ts 墙钟
    fn create_block_state_op(
        &mut self,
        block_id: &str,
        deleted: bool,
        lamport: u64,
        ts: i64,
    ) -> Result<SyncOp, SyncError> {
        let mut op = SyncOp {
            block_id: block_id.to_owned(),
            // ⚠️ `key` 为空 = **块级状态写入的判别位**（`OpKind::BlockState`）
            key: String::new(),
            nonce: Vec::new(),
            ciphertext: Vec::new(),
            // ⚠️ 块级状态的仲裁元信息在 `deleted_*` 三个字段里；
            //    普通元信息必须留空 —— 否则 `arbitration_meta` 会取错三元组
            //    → AAD 与签名不一致 → 验签失败。
            lamport: 0,
            device_id: String::new(),
            instance: String::new(),
            ts,
            deleted,
            deleted_lamport: lamport,
            deleted_device: self.device_id.clone(),
            deleted_instance: self.instance.clone(),
            signature: Vec::new(),
            prev_hash: self.chain_head.to_vec(),
        };
        // 删除 / 恢复事件的明文是空的 —— 但**仍然走 AEAD**（保持结构一致，
        // 也让密文参与签名）。
        self.encrypt_and_sign(&mut op, &[])?;
        Ok(op)
    }

    fn encrypt_and_sign(&mut self, op: &mut SyncOp, plaintext: &[u8]) -> Result<(), SyncError> {
        let aad = op.aad(&self.vault_id);
        let (ciphertext, nonce) = core_crypto::seal(&self.data_key, plaintext, &aad)
            .map_err(|e| SyncError::Crypto(e.to_string()))?;
        op.ciphertext = ciphertext;
        op.nonce = nonce.to_vec();

        let sign_msg = core_crypto::build_sign_msg_v2(&aad, &nonce, &op.ciphertext, &self.chain_head);
        let signature = self.keys.sign(&sign_msg);
        op.signature = signature.to_vec();

        // 上链锚点推进 = 本条 op 签名的 SHA-256
        self.chain_head = signature_hash(&signature);
        Ok(())
    }
}
