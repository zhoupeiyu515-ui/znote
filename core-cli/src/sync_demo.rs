//! **双设备验证器** —— 两个设备通过**真 HTTP** 与中继收发。
//!
//! 这是 `core-cli` 的第一职责（见 `main.rs` 的说明）：
//! 驱动两个「假设备」互相写入，验证同步内核是否成立 ——
//! 同字段并发 / 跨字段并发 / 删除 vs 编辑 / 离线恢复 / 时钟回拨。
//!
//! ## 为什么是真 HTTP 而不是内存假中继
//!
//! 内存假中继（`core-sync/tests/` 里的 `FakeRelay`）只验证**协议语义**；
//! 真 HTTP 才验证**传输层**：序列化 / 超时 / 状态码 / 分页 / 大小限制。
//!
//! ## 用法
//!
//! ```text
//! core-cli relay --port 8080                    # 起中继（终端 A）
//! core-cli sync-demo --relay http://127.0.0.1:8080   # 双设备收发（终端 B）
//! ```
//!
//! `sync-demo` 会在**进程内**再起一个中继（若 `--relay` 未给），便于一条命令跑完。

use core_crypto::{derive_device_seed, derive_k_data, DataKey, DeviceKeys, RootSeed};
use core_sync::compaction::BackpressurePolicy;
use core_sync::op::OpSigner;
use core_sync::state::SyncState;
use core_sync::SyncClient;

use crate::http_transport::HttpTransport;

const VAULT: &str = "vault-demo";

/// 一台设备的身份。
struct Device {
    device_id: String,
    pubkey: [u8; 32],
    signer: OpSigner,
}

fn make_device(seed: &RootSeed, device_id: &str) -> Device {
    let device_seed = derive_device_seed(seed, VAULT, device_id).unwrap();
    let keys = DeviceKeys::from_device_seed(device_seed);
    let data_key = DataKey::from_bytes(derive_k_data(seed, VAULT).unwrap());
    let pubkey = keys.verifying_key_bytes();
    Device {
        device_id: device_id.to_owned(),
        pubkey,
        signer: OpSigner::new(keys, data_key, VAULT, device_id, "inst-1"),
    }
}

/// 跑一次完整的双设备演示。
///
/// # Errors
///
/// 传输失败 / 协议不合法 / 中继不可达。
pub async fn run(relay_base_url: &str) -> Result<(), String> {
    let seed = RootSeed::generate().map_err(|e| format!("生成种子失败: {e}"))?;

    let mut dev_a = make_device(&seed, "dev-a");
    let mut dev_b = make_device(&seed, "dev-b");

    let transport = HttpTransport::new(relay_base_url).map_err(|e| e.to_string())?;

    let mut client_a = SyncClient::new(transport.clone(), SyncState::new(VAULT, &dev_a.device_id, "inst-1"));
    let mut client_b = SyncClient::new(transport.clone(), SyncState::new(VAULT, &dev_b.device_id, "inst-1"));

    // 双方互登公钥 —— **客户端自己验签**（T3 下中继的校验不可信）
    // ⚠️ **必须登记自己**：中继按 rev 返回**所有**变更，包括发起者自己那条 →
    //    客户端拉回自己的 op 时要验签 → 没登记自己就会报「未登记设备」的**假告警**。
    client_a.state_mut().register_device(&dev_a.device_id, dev_a.pubkey);
    client_a.state_mut().register_device(&dev_b.device_id, dev_b.pubkey);
    client_b.state_mut().register_device(&dev_b.device_id, dev_b.pubkey);
    client_b.state_mut().register_device(&dev_a.device_id, dev_a.pubkey);

    // ---- 设备 A 写一条 ----
    let op = dev_a
        .signer
        .create_property_op("block-1", "body", "来自设备 A 的内容".as_bytes(), 501, 1_700_000_000_000)
        .map_err(|e| e.to_string())?;
    client_a.state_mut().record_local(op);

    let report = client_a.sync_once().await.map_err(|e| e.to_string())?;
    println!(
        "[设备A] 推送 {} 条 · 确认 {} 条 · 游标 {}",
        report.pushed, report.accepted, report.cursor
    );
    for w in &report.warnings {
        println!("  ⚠️ {w}");
    }

    // ---- 设备 B 拉取 ----
    let report = client_b.sync_once().await.map_err(|e| e.to_string())?;
    println!(
        "[设备B] 拉取 {} 条 · 应用 {} 条 · 游标 {}",
        report.pulled, report.applied, report.cursor
    );
    for w in &report.warnings {
        println!("  ⚠️ {w}");
    }

    // ---- 断言：B 拿到了 A 的值 ----
    match client_b.state().current("block-1", "body") {
        Some(op) if op.device_id == "dev-a" => {
            println!("✅ 设备 B 已拿到设备 A 的值（lamport={}）", op.lamport);
        }
        Some(op) => {
            return Err(format!(
                "设备 B 拿到的是 {} 的值（lamport={}），不是设备 A 的",
                op.device_id, op.lamport
            ));
        }
        None => return Err("设备 B 没有拿到任何值".to_owned()),
    }

    // ---- 反向：设备 B 写一条，设备 A 拉 ----
    let op = dev_b
        .signer
        .create_property_op("block-2", "body", "来自设备 B 的内容".as_bytes(), 700, 1_700_000_001_000)
        .map_err(|e| e.to_string())?;
    client_b.state_mut().record_local(op);
    let report = client_b.sync_once().await.map_err(|e| e.to_string())?;
    println!(
        "[设备B] 推送 {} 条 · 确认 {} 条",
        report.pushed, report.accepted
    );

    let report = client_a.sync_once().await.map_err(|e| e.to_string())?;
    println!(
        "[设备A] 拉取 {} 条 · 应用 {} 条",
        report.pulled, report.applied
    );
    if client_a.state().current("block-2", "body").is_none() {
        return Err("设备 A 没有拿到设备 B 的值".to_owned());
    }
    println!("✅ 双向收发正常");

    // ---- oplog 折叠演示（§4.4）----
    //
    // 用一个**干净的状态**演示，避免前面演示留下的 op 影响折叠判定。
    // 连续改写同一属性 3 版 → 前两版是「被自己后续覆盖的中间过程」→ 折叠时被丢弃。
    let mut client_c = SyncClient::new(
        transport.clone(),
        SyncState::new(VAULT, &dev_a.device_id, "inst-1"),
    )
    // 真实环境阈值是 200MB；这里调到 1 字节以便触发
    .with_backpressure_policy(BackpressurePolicy {
        oplog_compact_bytes: 1,
        ..BackpressurePolicy::default()
    });

    for lamport in [900u64, 901, 902] {
        let op = dev_a
            .signer
            .create_property_op(
                "block-9",
                "body",
                format!("第 {lamport} 版").as_bytes(),
                lamport,
                1_700_000_003_000,
            )
            .map_err(|e| e.to_string())?;
        client_c.state_mut().record_local(op);
    }
    // 先推一次 —— 只有被中继确认的 op 才具备折叠条件
    client_c.sync_once().await.map_err(|e| e.to_string())?;

    let oplog_bytes = client_c.state().estimate_oplog_bytes();
    let maintenance = client_c.maintain(oplog_bytes, 10 * 1024 * 1024 * 1024);
    let folded = maintenance
        .compaction
        .ok_or("oplog 超阈值时必须折叠")?;
    println!(
        "[折叠] 丢弃 {} 条 → 保留 {} 条 · {}",
        folded.dropped, folded.kept, maintenance.pressure.message
    );
    if folded.dropped != 2 {
        return Err(format!(
            "应折叠掉 2 条被覆盖的中间版本，实际 {} 条",
            folded.dropped
        ));
    }

    // ---- 折叠后再同步一次：链不能断 ----
    let op = dev_a
        .signer
        .create_property_op("block-9", "body", "第 903 版".as_bytes(), 903, 1_700_000_004_000)
        .map_err(|e| e.to_string())?;
    client_c.state_mut().record_local(op);
    let report = client_c.sync_once().await.map_err(|e| e.to_string())?;
    if !report.warnings.is_empty() {
        return Err(format!("折叠后出现告警（链可能断了）：{:?}", report.warnings));
    }
    println!("✅ 折叠后同步正常（链未断）");

    Ok(())
}
