//! oplog 折叠与磁盘背压的测试 —— **SPEC-core-sync §4.4** + **SPEC-core-model §3.4.1**。
//!
//! 关注三件事：
//!
//! 1. **背压判定** —— 三档阈值，磁盘紧张时暂停同步但**捕获仍可用**（P1）
//! 2. **折叠的保留规则** —— 胜者 / 每设备最新版本 / 墓碑一个都不能丢
//! 3. **折叠后链仍然自洽** —— 断链就是假告警，比没有告警更糟

use core_crypto::{derive_device_seed, derive_k_data, DataKey, DeviceKeys, RootSeed};
use core_sync::compaction::{evaluate, BackpressurePolicy, PressureLevel};
use core_sync::op::{signature_hash, OpSigner, SyncOp};
use core_sync::state::SyncState;
use core_sync::verify::verify_device_chain;

const VAULT: &str = "vault-test";

/// 一台设备的签名器。
struct Device {
    signer: OpSigner,
    pubkey: [u8; 32],
}

fn make_device(seed: &RootSeed, device_id: &str) -> Device {
    let device_seed = derive_device_seed(seed, VAULT, device_id).unwrap();
    let keys = DeviceKeys::from_device_seed(device_seed);
    let data_key = DataKey::from_bytes(derive_k_data(seed, VAULT).unwrap());
    let pubkey = keys.verifying_key_bytes();
    let signer = OpSigner::new(keys, data_key, VAULT, device_id, "inst-1");
    Device { pubkey, signer }
}

/// 写一条属性 op。
fn write(signer: &mut OpSigner, block: &str, key: &str, lamport: u64) -> SyncOp {
    signer
        .create_property_op(block, key, b"hello", lamport, 1_700_000_000_000)
        .unwrap()
}

// ---------------------------------------------------------------- 背压判定

/// 三档阈值 —— oplog 超限 / 磁盘不足 / 磁盘严重不足。
#[test]
fn 背压三档阈值() {
    let policy = BackpressurePolicy::default();

    // 正常：oplog 很小、磁盘充足
    let normal = evaluate(1024, 10 * 1024 * 1024 * 1024, &policy);
    assert_eq!(normal.level, PressureLevel::Normal);
    assert!(!normal.should_compact);
    assert!(!normal.pause_attachments);
    assert!(!normal.pause_sync);
    assert!(normal.message.is_empty());

    // oplog > 200MB → 强制 compaction + 暂停附件上传 + 弱提示
    let compact = evaluate(201 * 1024 * 1024, 10 * 1024 * 1024 * 1024, &policy);
    assert_eq!(compact.level, PressureLevel::Compact);
    assert!(compact.should_compact, "oplog 超限必须折叠");
    assert!(compact.pause_attachments, "整理期间暂停附件上传");
    assert!(!compact.pause_sync, "磁盘够用，不该停同步");
    assert_eq!(compact.message, "本地历史正在整理");

    // 剩余磁盘 < 500MB → 暂停附件上传 + 中提示
    let low = evaluate(1024, 400 * 1024 * 1024, &policy);
    assert_eq!(low.level, PressureLevel::AttachmentsPaused);
    assert!(low.pause_attachments);
    assert!(!low.pause_sync);
    assert_eq!(low.message, "磁盘空间不足，附件暂不上传");

    // 剩余磁盘 < 100MB → 暂停一切同步 + 强提示
    let critical = evaluate(1024, 50 * 1024 * 1024, &policy);
    assert_eq!(critical.level, PressureLevel::SyncPaused);
    assert!(critical.pause_sync, "磁盘告急必须停同步");
    assert!(critical.pause_attachments);
    assert!(
        !critical.should_compact,
        "⚠️ 磁盘严重不足时不做折叠 —— 重写 oplog 本身是大写入，那正是最容易写坏 SQLite 的操作"
    );
    assert!(critical.message.contains("捕获"), "文案必须说明捕获不受影响");
}

/// 磁盘紧张 + oplog 也大 → 两件事都做（磁盘还有余量，折叠是安全的）。
#[test]
fn 磁盘偏低但仍有余量_折叠与暂停附件同时发生() {
    let policy = BackpressurePolicy::default();
    let p = evaluate(300 * 1024 * 1024, 200 * 1024 * 1024, &policy);
    assert_eq!(p.level, PressureLevel::AttachmentsPaused);
    assert!(p.should_compact);
    assert!(p.pause_attachments);
    assert!(!p.pause_sync);
}

// ---------------------------------------------------------------- 折叠规则

/// 胜者、每设备最新版本必须保留；同一设备的更早版本才丢。
#[test]
fn 折叠保留胜者与每设备最新版本() {
    let seed = RootSeed::generate().unwrap();
    let mut a = make_device(&seed, "dev-a");
    let mut b = make_device(&seed, "dev-b");
    let mut state = SyncState::new(VAULT, "dev-a", "inst-1");

    // A 写两版（a2 胜），B 写一版（输但保留 —— 用户裁决冲突时要能看各设备最后说了什么）
    let a1 = write(&mut a.signer, "block-1", "body", 10);
    let a2 = write(&mut a.signer, "block-1", "body", 20);
    let b1 = write(&mut b.signer, "block-1", "body", 15);
    for op in [&a1, &a2, &b1] {
        state.record_local(op.clone());
        state.mark_confirmed(op);
    }

    let report = state.compact();

    assert_eq!(report.dropped, 1, "只应丢 a1（被自己后续覆盖的中间过程）");
    assert_eq!(report.kept, 2);
    assert_eq!(state.oplog().len(), 2);

    // 胜者还在
    let current = state.current("block-1", "body").expect("胜者必须在");
    assert_eq!(current.lamport, 20);
    // B 的版本也还在（输家但要保留）
    assert!(
        state
            .oplog()
            .iter()
            .any(|op| op.device_id == "dev-b" && op.lamport == 15),
        "B 的版本必须保留（裁决冲突时要看各设备最后说了什么）"
    );
}

/// 墓碑一个都不能丢（D14）。
#[test]
fn 墓碑永不清理() {
    let seed = RootSeed::generate().unwrap();
    let mut a = make_device(&seed, "dev-a");
    let mut state = SyncState::new(VAULT, "dev-a", "inst-1");

    let write_op = write(&mut a.signer, "block-1", "body", 10);
    let del = a.signer.create_delete_op("block-1", 20, 1_700_000_000_000).unwrap();
    for op in [&write_op, &del] {
        state.record_local(op.clone());
        state.mark_confirmed(op);
    }

    state.compact();

    assert!(
        state.oplog().iter().any(|op| op.deleted),
        "⚠️ 墓碑绝不能被折叠掉（D14：墓碑永不清理）"
    );
    assert!(state.block_state("block-1").is_some(), "块级状态写入必须还在");
}

/// **回归**：**恢复事件**也不能被 compaction 丢掉。
///
/// ⚠️ 根因（v1.8 修）：compaction 的墓碑保留判据用的是 `op.deleted` 布尔 ——
///    恢复事件的 `deleted` 是 `false` → **漏判** → 恢复事件被折叠掉
///    → 块再也复活不了（且没有任何报错）。
/// 修法：判据改成**形态**（`op.kind() == BlockState`）。
#[test]
fn 恢复事件不被折叠掉() {
    let seed = RootSeed::generate().unwrap();
    let mut a = make_device(&seed, "dev-a");
    let mut state = SyncState::new(VAULT, "dev-a", "inst-1");

    let write_op = write(&mut a.signer, "block-1", "body", 10);
    let del = a.signer.create_delete_op("block-1", 20, 1_700_000_000_000).unwrap();
    let restore = a
        .signer
        .create_restore_op("block-1", 30, 1_700_000_000_100)
        .unwrap();
    for op in [&write_op, &del, &restore] {
        state.record_local(op.clone());
        state.mark_confirmed(op);
    }

    state.compact();

    assert!(
        state
            .oplog()
            .iter()
            .any(|op| op.kind() == core_sync::OpKind::BlockState && !op.deleted),
        "⚠️ 恢复事件绝不能被折叠掉（丢了就再也复活不了）"
    );
    assert!(
        state.oplog().iter().any(|op| op.deleted),
        "⚠️ 删除墓碑同样不能丢（D14）"
    );
}

/// 未确认的 op 绝不能丢 —— 那会丢数据。
#[test]
fn 未确认的op不会被丢弃() {
    let seed = RootSeed::generate().unwrap();
    let mut a = make_device(&seed, "dev-a");
    let mut state = SyncState::new(VAULT, "dev-a", "inst-1");

    let a1 = write(&mut a.signer, "block-1", "body", 10);
    let a2 = write(&mut a.signer, "block-1", "body", 20);
    state.record_local(a1); // 未确认
    state.record_local(a2.clone());
    state.mark_confirmed(&a2); // 只有 a2 被确认

    state.compact();

    assert_eq!(
        state.oplog().len(),
        2,
        "未确认的 a1 是还没推上去的本地记录 —— 丢了就是丢数据"
    );
    assert_eq!(state.pending().len(), 1, "待推送的仍待推送");
}

// ---------------------------------------------------------------- 链的自洽

/// **折叠后链仍然自洽** —— 折叠点就是新的验链起点。
///
/// 这是本次实现最关键的一条：丢掉链中间的 op 会让后面 op 的 `prev_hash`
/// 指向不存在的 op → 验链断裂 → 用户看到「中继数据被篡改」的**假告警**。
#[test]
fn 折叠后验链仍自洽() {
    let seed = RootSeed::generate().unwrap();
    let mut a = make_device(&seed, "dev-a");
    let mut state = SyncState::new(VAULT, "dev-a", "inst-1");

    let a1 = write(&mut a.signer, "block-1", "body", 10);
    let a2 = write(&mut a.signer, "block-1", "body", 20);
    let a3 = write(&mut a.signer, "block-1", "body", 30);
    for op in [&a1, &a2, &a3] {
        state.record_local(op.clone());
        state.mark_confirmed(op);
    }

    let report = state.compact();
    assert_eq!(report.dropped, 2, "a1 / a2 应被折叠（a3 是胜者）");
    assert_eq!(state.oplog().len(), 1);

    // 折叠点 = 被丢弃前缀最后一条（a2）的签名哈希
    let folded = state.folded_head("dev-a").expect("必须记折叠点");
    assert_eq!(*folded, signature_hash(&a2.signature));
    assert_eq!(
        a3.prev_hash.as_slice(),
        folded.as_slice(),
        "保留段第一条的 prev_hash 必须正好等于折叠点"
    );

    // 用折叠点做起点验保留段 → 通过
    let verdict = verify_device_chain(
        vec![a3.clone()],
        VAULT,
        &a.pubkey,
        Some(folded),
    );
    assert!(
        verdict.is_ok(),
        "折叠后必须仍能验过链：{:?}",
        verdict.err()
    );

    // ⚠️ 用 genesis 做起点则**必须**失败 —— 这正说明折叠点是必需的
    let from_genesis = verify_device_chain(vec![a3.clone()], VAULT, &a.pubkey, None);
    assert!(
        from_genesis.is_err(),
        "从 genesis 验应该断链（这才说明折叠点确实在起作用）"
    );
}

/// 验链起点由 `chain_anchor` 按收到的第一条 op 反查 —— 折叠点与链尾都能命中。
#[test]
fn 验链起点能命中折叠点() {
    let seed = RootSeed::generate().unwrap();
    let mut a = make_device(&seed, "dev-a");
    let mut state = SyncState::new(VAULT, "dev-a", "inst-1");

    let a1 = write(&mut a.signer, "block-1", "body", 10);
    let a2 = write(&mut a.signer, "block-1", "body", 20);
    for op in [&a1, &a2] {
        state.record_local(op.clone());
        state.mark_confirmed(op);
    }
    state.compact();

    let folded = state.folded_head("dev-a").expect("必须记折叠点");
    assert_eq!(
        state.chain_anchor("dev-a", &a2.prev_hash),
        Some(*folded),
        "保留段的第一条应命中折叠点"
    );
    assert_eq!(state.chain_anchor("dev-a", &[0u8; 32]), None, "陌生起点不命中");
}

// ---------------------------------------------------------------- P1 保证

/// **磁盘紧张时捕获永远可用**（P1）—— 折叠绝不影响本地写入。
#[test]
fn 折叠后本地写入照常可用() {
    let seed = RootSeed::generate().unwrap();
    let mut a = make_device(&seed, "dev-a");
    let mut state = SyncState::new(VAULT, "dev-a", "inst-1");

    let a1 = write(&mut a.signer, "block-1", "body", 10);
    let a2 = write(&mut a.signer, "block-1", "body", 20);
    for op in [&a1, &a2] {
        state.record_local(op.clone());
        state.mark_confirmed(op);
    }
    state.compact();

    // 磁盘告急时照样能写
    let fresh = write(&mut a.signer, "block-2", "body", 30);
    state.record_local(fresh.clone());

    assert!(
        state.oplog().contains(&fresh),
        "⚠️ P1：捕获永不失败 —— 折叠/背压绝不能挡住本地写入"
    );
    assert_eq!(state.current("block-2", "body").map(|op| op.lamport), Some(30));
}

/// 折叠后待推送列表不变 —— 折叠只动历史，不动待办。
#[test]
fn 折叠不改变待推送列表() {
    let seed = RootSeed::generate().unwrap();
    let mut a = make_device(&seed, "dev-a");
    let mut state = SyncState::new(VAULT, "dev-a", "inst-1");

    let a1 = write(&mut a.signer, "block-1", "body", 10);
    let a2 = write(&mut a.signer, "block-1", "body", 20);
    let a3 = write(&mut a.signer, "block-1", "body", 30);
    state.record_local(a1.clone());
    state.record_local(a2.clone());
    state.record_local(a3);
    state.mark_confirmed(&a1);
    state.mark_confirmed(&a2);

    let before = state.pending().len();
    state.compact();
    let after = state.pending().len();

    assert_eq!(before, 1);
    assert_eq!(after, 1, "待推送的那条绝不能被折叠掉");
}

/// 确认集合要跟着一起瘦身 —— 否则它随历史无限增长（那才是内存泄漏）。
#[test]
fn 折叠后确认集合同步瘦身() {
    let seed = RootSeed::generate().unwrap();
    let mut a = make_device(&seed, "dev-a");
    let mut state = SyncState::new(VAULT, "dev-a", "inst-1");

    let a1 = write(&mut a.signer, "block-1", "body", 10);
    let a2 = write(&mut a.signer, "block-1", "body", 20);
    for op in [&a1, &a2] {
        state.record_local(op.clone());
        state.mark_confirmed(op);
    }

    state.compact();

    assert!(
        !state.is_confirmed(&a1),
        "被折叠掉的 op 不该还留在确认集合里"
    );
    assert!(state.is_confirmed(&a2), "保留的 op 仍应标着已确认");
}
