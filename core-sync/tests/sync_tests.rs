//! core-sync 的端到端测试 —— **用假中继跑双设备收发**。
//!
//! 中继在本测试里只做三件事：
//! 1. 存 op（分配全局单调 `rev`）
//! 2. 仲裁（只比 `(lamport, device_id, instance)` —— **不解密**，与真实中继一致）
//! 3. 返回增量
//!
//! **中继不验签** —— 这正是 T3 的现实：客户端必须自己验（`core-sync/src/verify.rs`）。

use std::collections::BTreeMap;
use std::sync::Mutex;

use core_sync::client::SyncClient;
use core_sync::op::{OpKind, OpSigner, SyncOp};
use core_sync::state::SyncState;
use core_sync::transport::{
    ChangePage, PushBatch, PushResponse, RejectReason, RejectedOp, SchemaStatus, Transport,
};
use core_sync::SyncError;
use core_crypto::{derive_device_seed, derive_k_data, DataKey, DeviceKeys, RootSeed};

const VAULT: &str = "vault-test";

/// 中继里存的一条 op（`rev` + op）。
type StoredOp = (u64, SyncOp);

/// 仲裁胜者的元信息（`lamport` + `device_id` + `instance`）。
type WinnerMeta = (u64, String, String);

/// 仲裁状态表的键与值类型。
type RelayState = BTreeMap<(String, String), WinnerMeta>;

// ---------------------------------------------------------------- 假中继

/// 假中继 —— 内存实现，行为对齐 SPEC-core-model §4 的服务端仲裁。
#[derive(Debug, Default)]
struct FakeRelay {
    /// 已存的 op（`rev` 单调递增）。
    ops: Mutex<Vec<StoredOp>>,
    /// 仲裁状态：`(block_id, key)` → 胜者的仲裁元信息。
    state: Mutex<RelayState>,
    /// 收到的推送批次（用于幂等断言）。
    pushes: Mutex<Vec<Vec<SyncOp>>>,
    /// 下一个 `rev`。
    next_rev: Mutex<u64>,
}

impl FakeRelay {
    fn new() -> Self {
        Self {
            next_rev: Mutex::new(1),
            ..Default::default()
        }
    }

    /// 篡改某条已存 op 的密文 —— 模拟中继被控制（T3）。
    fn tamper(&self, index: usize) {
        let mut ops = self.ops.lock().unwrap();
        ops[index].1.ciphertext[0] ^= 0xff;
    }
}

impl Transport for FakeRelay {
    async fn fetch_changes(&self, cursor: u64) -> Result<ChangePage, SyncError> {
        let ops = self.ops.lock().unwrap();
        let changes: Vec<SyncOp> = ops
            .iter()
            .filter(|(rev, _)| *rev > cursor)
            .map(|(_, op)| op.clone())
            .collect();
        let next_cursor = ops.last().map(|(rev, _)| *rev).unwrap_or(cursor);
        Ok(ChangePage {
            cursor: next_cursor,
            changes,
            next_cursor,
            has_more: false,
        })
    }

    async fn push(&self, batch: &PushBatch) -> Result<PushResponse, SyncError> {
        self.pushes.lock().unwrap().push(batch.changes.clone());

        let mut accepted = Vec::new();
        let mut rejected = Vec::new();
        let mut new_ops: Vec<StoredOp> = Vec::new();
        let mut state = self.state.lock().unwrap();
        let mut next_rev = self.next_rev.lock().unwrap();

        for op in &batch.changes {
            let key = (op.block_id.clone(), op.key.clone());
            let meta = op.arbitration_meta();
            match state.get(&key) {
                Some(winner) => {
                    if core_model::cmp_arbitration_meta(
                        meta,
                        (winner.0, winner.1.as_str(), winner.2.as_str()),
                    ) == std::cmp::Ordering::Greater
                    {
                        state.insert(key, (meta.0, meta.1.to_owned(), meta.2.to_owned()));
                        let rev = *next_rev;
                        *next_rev += 1;
                        new_ops.push((rev, op.clone()));
                        accepted.push(core_sync::transport::AcceptedOp {
                            block_id: op.block_id.clone(),
                            key: op.key.clone(),
                            lamport: meta.0,
                            device_id: meta.1.to_owned(),
                            instance: meta.2.to_owned(),
                        });
                    } else {
                        rejected.push(RejectedOp {
                            block_id: op.block_id.clone(),
                            key: op.key.clone(),
                            lamport: meta.0,
                            device_id: meta.1.to_owned(),
                            instance: meta.2.to_owned(),
                            reason: RejectReason::Stale,
                            winner_lamport: winner.0,
                        });
                    }
                }
                None => {
                    state.insert(key, (meta.0, meta.1.to_owned(), meta.2.to_owned()));
                    let rev = *next_rev;
                    *next_rev += 1;
                    new_ops.push((rev, op.clone()));
                    accepted.push(core_sync::transport::AcceptedOp {
                        block_id: op.block_id.clone(),
                        key: op.key.clone(),
                        lamport: meta.0,
                        device_id: meta.1.to_owned(),
                        instance: meta.2.to_owned(),
                    });
                }
            }
        }

        self.ops.lock().unwrap().extend(new_ops);
        let cursor = self.ops.lock().unwrap().last().map(|(rev, _)| *rev).unwrap_or(0);
        Ok(PushResponse {
            cursor,
            accepted,
            rejected,
            changes: Vec::new(),
            schema_status: Some(SchemaStatus::Ok),
        })
    }
}

// ---------------------------------------------------------------- 辅助

/// 一台设备的完整身份（密钥 + 签名器 + 状态）。
struct Device {
    signer: OpSigner,
    pubkey: [u8; 32],
    device_id: String,
}

fn make_device(seed: &RootSeed, device_id: &str) -> Device {
    let device_seed = derive_device_seed(seed, VAULT, device_id).unwrap();
    let keys = DeviceKeys::from_device_seed(device_seed);
    let data_key = DataKey::from_bytes(derive_k_data(seed, VAULT).unwrap());
    let pubkey = keys.verifying_key_bytes();
    let signer = OpSigner::new(keys, data_key, VAULT, device_id, "inst-1");
    Device {
        pubkey,
        signer,
        device_id: device_id.to_owned(),
    }
}

fn state_for(device_id: &str) -> SyncState {
    SyncState::new(VAULT, device_id, "inst-1")
}

// ---------------------------------------------------------------- 测试

#[tokio::test]
async fn 双设备收发_设备二能拿到设备一的值() {
    let seed = RootSeed::generate().unwrap();
    let relay = FakeRelay::new();

    let mut a = make_device(&seed, "dev-a");
    let mut client_a = SyncClient::new(&relay, state_for(&a.device_id));
    client_a.state_mut().register_device(&a.device_id, a.pubkey);

    // A 写一条并推送
    let op = a
        .signer
        .create_property_op("block-1", "body", b"hello", 501, 1_700_000_000_000)
        .unwrap();
    client_a.state_mut().record_local(op);

    let report = client_a.sync_once().await.unwrap();
    assert_eq!(report.pushed, 1);
    assert_eq!(report.accepted, 1);
    assert!(report.warnings.is_empty(), "不该有告警：{:?}", report.warnings);

    // B 拉取
    let mut client_b = SyncClient::new(&relay, state_for("dev-b"));
    client_b.state_mut().register_device("dev-a", a.pubkey);

    let report = client_b.sync_once().await.unwrap();
    assert_eq!(report.applied, 1, "B 应应用 1 条");
    assert!(report.warnings.is_empty(), "不该有告警：{:?}", report.warnings);

    // B 的状态表里应有该属性
    let current = client_b.state().current("block-1", "body").expect("B 应有该属性");
    assert_eq!(current.lamport, 501);
    assert_eq!(current.device_id, "dev-a");
}

#[tokio::test]
async fn 中继篡改密文_客户端拒收并告警() {
    let seed = RootSeed::generate().unwrap();
    let relay = FakeRelay::new();

    let mut a = make_device(&seed, "dev-a");
    let mut client_a = SyncClient::new(&relay, state_for(&a.device_id));
    client_a.state_mut().register_device(&a.device_id, a.pubkey);
    let op = a
        .signer
        .create_property_op("block-1", "body", b"hello", 501, 1_700_000_000_000)
        .unwrap();
    client_a.state_mut().record_local(op);
    client_a.sync_once().await.unwrap();

    // ⚠️ 中继被控制（T3）—— 改掉密文
    relay.tamper(0);

    let mut client_b = SyncClient::new(&relay, state_for("dev-b"));
    client_b.state_mut().register_device("dev-a", a.pubkey);

    let report = client_b.sync_once().await.unwrap();
    assert_eq!(report.applied, 0, "被篡改的 op 绝不能进状态表");
    assert!(!report.warnings.is_empty(), "断链/验签失败必须有告警（P5）");
    assert!(client_b.state().current("block-1", "body").is_none());
}

#[tokio::test]
async fn 同一批重推_中继不重复存储() {
    let seed = RootSeed::generate().unwrap();
    let relay = FakeRelay::new();
    let mut a = make_device(&seed, "dev-a");
    let mut client_a = SyncClient::new(&relay, state_for(&a.device_id));
    client_a.state_mut().register_device(&a.device_id, a.pubkey);

    let op = a
        .signer
        .create_property_op("block-1", "body", b"hello", 501, 1)
        .unwrap();
    client_a.state_mut().record_local(op);

    // 第一次同步：推成功
    client_a.sync_once().await.unwrap();
    // 第二次同步：op 已确认 → 不该再推
    let report = client_a.sync_once().await.unwrap();
    assert_eq!(report.pushed, 0, "已确认的 op 不该重推");

    assert_eq!(relay.ops.lock().unwrap().len(), 1, "中继只该存 1 条");
}

#[tokio::test]
async fn 旧值被拒_但仍留在oplog里() {
    let seed = RootSeed::generate().unwrap();
    let relay = FakeRelay::new();

    let mut a = make_device(&seed, "dev-a");
    let mut b = make_device(&seed, "dev-b");

    // B 先写（lamport 高）
    let mut client_b = SyncClient::new(&relay, state_for(&b.device_id));
    client_b.state_mut().register_device(&b.device_id, b.pubkey);
    let op_b = b
        .signer
        .create_property_op("block-1", "body", b"new", 900, 2)
        .unwrap();
    client_b.state_mut().record_local(op_b);
    client_b.sync_once().await.unwrap();

    // A 后写（lamport 低）→ 应被拒为 stale
    let mut client_a = SyncClient::new(&relay, state_for(&a.device_id));
    client_a.state_mut().register_device(&a.device_id, a.pubkey);
    client_a.state_mut().register_device(&b.device_id, b.pubkey);
    let op_a = a
        .signer
        .create_property_op("block-1", "body", b"old", 100, 1)
        .unwrap();
    client_a.state_mut().record_local(op_a);

    let report = client_a.sync_once().await.unwrap();
    assert_eq!(report.rejected, 1, "旧值应被拒");
    assert!(!report.warnings.is_empty(), "stale 必须有可见提示（P5）");
    assert_eq!(
        client_a.state().oplog().len(),
        1,
        "⚠️ 被拒的 op 绝不能从 oplog 删除（D24）"
    );
}

#[tokio::test]
async fn 远端旧值不覆盖本地新值_仲裁按元信息() {
    let seed = RootSeed::generate().unwrap();
    let relay = FakeRelay::new();

    let mut a = make_device(&seed, "dev-a");
    let mut client_a = SyncClient::new(&relay, state_for(&a.device_id));
    client_a.state_mut().register_device(&a.device_id, a.pubkey);

    // 本地先写 lamport=900
    let op = a
        .signer
        .create_property_op("block-1", "body", b"new", 900, 2)
        .unwrap();
    client_a.state_mut().record_local(op);
    client_a.sync_once().await.unwrap();

    // 远端来一条 lamport=100 的旧值（另一台设备签的）
    let mut b = make_device(&seed, "dev-b");
    // 登记 B 的公钥 —— 否则 B 的 op 会被当成「未登记设备」拒收
    client_a.state_mut().register_device(&b.device_id, b.pubkey);
    let mut client_b = SyncClient::new(&relay, state_for(&b.device_id));
    client_b.state_mut().register_device(&b.device_id, b.pubkey);
    let old_op = b
        .signer
        .create_property_op("block-1", "body", b"old", 100, 1)
        .unwrap();
    client_b.state_mut().record_local(old_op.clone());
    // 绕过中继仲裁：直接把旧 op 塞进中继（模拟中继乱序返回）
    {
        let mut ops = relay.ops.lock().unwrap();
        let mut next_rev = relay.next_rev.lock().unwrap();
        ops.push((*next_rev, old_op.clone()));
        *next_rev += 1;
    }

    let report = client_a.sync_once().await.unwrap();
    assert_eq!(report.applied, 1, "旧值会被应用到 oplog 视角");
    let current = client_a.state().current("block-1", "body").expect("应有值");
    assert_eq!(
        current.lamport, 900,
        "⚠️ 仲裁必须保留 lamport 更高的本地值"
    );
}

/// **回归**：块级删除事件必须能同步到别的设备。
///
/// ⚠️ 根因：删除事件的 `device_id` 字段是**空串**（`OpSigner::create_delete_op` 只填
/// `deleted_device`）→ 验签分组按 `device_id` 分时，所有删除事件混进一个空设备组
/// → 那组的链永远验不上 → **删除事件被全部拒收**（D27 的删除语义直接失效）。
/// 修法：分组改用 `op.author_device()`。
#[tokio::test]
async fn 块级删除事件能同步到别的设备() {
    let seed = RootSeed::generate().unwrap();
    let relay = FakeRelay::new();

    let mut a = make_device(&seed, "dev-a");
    let mut client_a = SyncClient::new(&relay, state_for(&a.device_id));
    client_a.state_mut().register_device(&a.device_id, a.pubkey);

    // A 先写一条属性，再删掉整个块
    let op = a
        .signer
        .create_property_op("block-1", "body", b"hello", 501, 1_700_000_000_000)
        .unwrap();
    client_a.state_mut().record_local(op);
    let del = a
        .signer
        .create_delete_op("block-1", 502, 1_700_000_000_000)
        .unwrap();
    client_a.state_mut().record_local(del);
    client_a.sync_once().await.unwrap();

    // B 拉取
    let mut client_b = SyncClient::new(&relay, state_for("dev-b"));
    client_b.state_mut().register_device("dev-a", a.pubkey);

    let report = client_b.sync_once().await.unwrap();
    assert!(
        report.warnings.is_empty(),
        "删除事件不该被拒收：{:?}",
        report.warnings
    );
    assert!(
        client_b.state().block_state("block-1").is_some(),
        "⚠️ B 必须收到块级删除事件（D27：删除绝对生效）"
    );
}

/// **回归**：块级**恢复**事件必须能让另一端的块复活。
///
/// ⚠️ 根因（v1.8 修）：恢复事件的 `deleted` 是 **`false`** —— 旧实现按 `deleted`
///    布尔分流 → 恢复 op 掉进**属性分支**（`key` 为空）→ 永远不更新块级状态表
///    → **块永远恢复不了**。
/// 修法：按**形态**（`key` 是否为空）分流（`OpKind`）。
#[tokio::test]
async fn 恢复事件能让另一端的块复活() {
    let seed = RootSeed::generate().unwrap();
    let relay = FakeRelay::new();

    let mut a = make_device(&seed, "dev-a");
    let mut client_a = SyncClient::new(&relay, state_for(&a.device_id));
    client_a.state_mut().register_device(&a.device_id, a.pubkey);

    // A 写属性 → 删除 → 恢复
    let op = a
        .signer
        .create_property_op("block-1", "body", b"hello", 501, 1_700_000_000_000)
        .unwrap();
    client_a.state_mut().record_local(op);
    let del = a
        .signer
        .create_delete_op("block-1", 502, 1_700_000_000_000)
        .unwrap();
    client_a.state_mut().record_local(del);
    let restore = a
        .signer
        .create_restore_op("block-1", 503, 1_700_000_000_100)
        .unwrap();
    client_a.state_mut().record_local(restore);
    client_a.sync_once().await.unwrap();

    // B 拉取
    let mut client_b = SyncClient::new(&relay, state_for("dev-b"));
    client_b.state_mut().register_device("dev-a", a.pubkey);

    let report = client_b.sync_once().await.unwrap();
    assert!(
        report.warnings.is_empty(),
        "恢复事件不该被拒收：{:?}",
        report.warnings
    );

    // 块必须复活
    assert!(
        !client_b.state().is_block_deleted("block-1"),
        "⚠️ 恢复事件必须让块复活（D27：恢复是显式的块级状态写入）"
    );
    // 属性值**仍在**（零重新上传，§6 用例 18 / SPEC-editor E13）
    assert!(
        client_b.state().current("block-1", "body").is_some(),
        "⚠️ 恢复后属性值必须还在（无需重新上传）"
    );
}

/// **回归**：迟到的、更大 lamport 的**属性写**不能复活已删除的块（§6 用例 15）。
#[tokio::test]
async fn 迟到的大lamport属性写不复活已删的块() {
    let seed = RootSeed::generate().unwrap();
    let relay = FakeRelay::new();

    let mut a = make_device(&seed, "dev-a");
    let mut client_a = SyncClient::new(&relay, state_for(&a.device_id));
    client_a.state_mut().register_device(&a.device_id, a.pubkey);

    // A 删除块
    let del = a
        .signer
        .create_delete_op("block-1", 502, 1_700_000_000_000)
        .unwrap();
    client_a.state_mut().record_local(del);
    client_a.sync_once().await.unwrap();

    // B 拉取后删除态生效
    let mut client_b = SyncClient::new(&relay, state_for("dev-b"));
    client_b.state_mut().register_device("dev-a", a.pubkey);
    client_b.sync_once().await.unwrap();
    assert!(client_b.state().is_block_deleted("block-1"));

    // 另一台设备提交一条**远大于**删除 lamport 的属性写
    let mut c = make_device(&seed, "dev-c");
    let mut client_c = SyncClient::new(&relay, state_for(&c.device_id));
    client_c.state_mut().register_device(&c.device_id, c.pubkey);
    client_c.state_mut().register_device("dev-a", a.pubkey);
    let late_edit = c
        .signer
        .create_property_op("block-1", "body", "迟到的编辑".as_bytes(), 9_999, 1_700_000_999_999)
        .unwrap();
    client_c.state_mut().record_local(late_edit);
    client_c.sync_once().await.unwrap();

    // B 再拉取
    // ⚠️ 必须先登记 C 的公钥 —— **未登记设备的 op 无法验签 → 一律拒收**（T3 的铁律）
    client_b.state_mut().register_device("dev-c", c.pubkey);
    client_b.sync_once().await.unwrap();
    assert!(
        client_b.state().is_block_deleted("block-1"),
        "⚠️ 普通编辑**不能**复活已删的块（INV-6 / D27 读法 A'）"
    );
    assert!(
        client_b.state().current("block-1", "body").is_some(),
        "⚠️ 但该属性写**必须被接受**（值不丢，进 history）"
    );
}

/// 恢复 op 的**形态与仲裁元信息**必须正确（`key` 为空 → 块级状态写入）。
#[test]
fn 恢复op的形态与仲裁元信息正确() {
    let seed = RootSeed::generate().unwrap();
    let mut a = make_device(&seed, "dev-a");
    let restore = a
        .signer
        .create_restore_op("block-1", 503, 1_700_000_000_100)
        .unwrap();

    assert_eq!(restore.kind(), OpKind::BlockState, "key 为空 → 块级状态写入");
    assert!(!restore.is_tombstone(), "恢复**不是**墓碑");
    assert_eq!(
        restore.arbitration_meta(),
        (503, "dev-a", "inst-1"),
        "恢复的仲裁元信息必须用删除三元组"
    );
    assert_eq!(
        restore.author_device(),
        "dev-a",
        "恢复的写入设备不能是空串（否则验签分组会全混在一起）"
    );
}

/// 恢复 op **不得落进属性表**。
#[test]
fn 恢复op不落进属性表() {
    let seed = RootSeed::generate().unwrap();
    let mut a = make_device(&seed, "dev-a");
    let mut state = state_for(&a.device_id);
    let restore = a
        .signer
        .create_restore_op("block-1", 503, 1_700_000_000_100)
        .unwrap();
    state.record_local(restore.clone());
    state.apply_remote(&restore);

    assert!(state.current("block-1", "").is_none(), "恢复 op 不是属性写");
    assert!(state.block_state("block-1").is_some(), "恢复 op 进块级状态表");
}

/// **回归**：同字段的多个版本一次推送 → **每一条**都要被正确标记确认。
///
/// 根因：中继的 `accepted` 只给 `(block_id, key)` → 客户端分不清「同字段的三个版本里
/// 哪一条被接受」→ 只能标记第一条 → 其余永远标成「未确认」→
/// **每次同步都重推**（无限重推，打死中继），且它们永远进不了 compaction 的可丢弃集合。
/// 修法：协议带上仲裁元信息（`SPEC-core-model.md` §4.2），客户端三元组全等匹配。
#[tokio::test]
async fn 同字段多版本一次推送_每条都被确认() {
    let seed = RootSeed::generate().unwrap();
    let relay = FakeRelay::new();

    let mut a = make_device(&seed, "dev-a");
    let mut client_a = SyncClient::new(&relay, state_for(&a.device_id));
    client_a.state_mut().register_device(&a.device_id, a.pubkey);

    // 离线攒了 3 条同一属性的改写
    for lamport in [501u64, 502, 503] {
        let op = a
            .signer
            .create_property_op("block-1", "body", b"offline edit", lamport, 1_700_000_000_000)
            .unwrap();
        client_a.state_mut().record_local(op);
    }
    assert_eq!(client_a.state().pending().len(), 3);

    let report = client_a.sync_once().await.unwrap();
    assert_eq!(report.accepted, 3, "三条都该被确认");
    assert_eq!(
        client_a.state().pending().len(),
        0,
        "确认后不该还有待推送的"
    );

    // 再同步一次 —— **一条都不该重推**
    let total_before: usize = relay.pushes.lock().unwrap().iter().map(|b| b.len()).sum();
    client_a.sync_once().await.unwrap();
    let total_after: usize = relay.pushes.lock().unwrap().iter().map(|b| b.len()).sum();
    assert_eq!(
        total_before, total_after,
        "⚠️ 再次同步不该重推任何 op（否则就是无限重推）"
    );
}

/// **回归**：同设备的**新实例**（重装 App 后）必须能验签旧实例推的 op。
///
/// 中继按 rev 返回**所有**变更 —— 包括别的实例推的同设备 op。
/// 客户端没登记该设备的公钥 → 每次同步都报「未登记设备」的**假告警**
/// （那会训练用户忽略告警，比没有告警更糟）。
#[tokio::test]
async fn 同设备新实例能验签旧实例的op() {
    let seed = RootSeed::generate().unwrap();
    let relay = FakeRelay::new();

    // 旧实例 inst-1
    let device_seed = derive_device_seed(&seed, VAULT, "dev-a").unwrap();
    let keys = DeviceKeys::from_device_seed(device_seed);
    let pubkey = keys.verifying_key_bytes();
    let data_key = DataKey::from_bytes(derive_k_data(&seed, VAULT).unwrap());
    let mut old = OpSigner::new(keys, data_key, VAULT, "dev-a", "inst-1");

    let mut client_old = SyncClient::new(&relay, state_for("dev-a"));
    client_old.state_mut().register_device("dev-a", pubkey);

    let op = old
        .create_property_op("block-1", "body", b"hello", 501, 1_700_000_000_000)
        .unwrap();
    client_old.state_mut().record_local(op);
    client_old.sync_once().await.unwrap();

    // 新实例 inst-2（同一设备密钥，同一 device_id）
    let device_seed = derive_device_seed(&seed, VAULT, "dev-a").unwrap();
    let keys = DeviceKeys::from_device_seed(device_seed);
    let data_key = DataKey::from_bytes(derive_k_data(&seed, VAULT).unwrap());
    let _new = OpSigner::new(keys, data_key, VAULT, "dev-a", "inst-2");

    let mut client_new = SyncClient::new(&relay, state_for("dev-a"));
    // ⚠️ **必须登记自己**（含旧实例那条链）—— 否则拉回同设备 op 时报假告警
    client_new.state_mut().register_device("dev-a", pubkey);

    let report = client_new.sync_once().await.unwrap();
    assert!(
        report.warnings.is_empty(),
        "同设备的新实例不该有假告警：{:?}",
        report.warnings
    );
    assert_eq!(report.applied, 1, "新实例应应用旧实例推的值");
    assert!(client_new.state().current("block-1", "body").is_some());
}
