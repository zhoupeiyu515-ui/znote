//! Z-Note `core-cli` —— 核心的命令行封装。
//!
//! **这个二进制不是一次性脚手架**，它有三个长期职责：
//!
//! 1. **同步内核测试驱动器**（最关键）：驱动两个「假设备」互相写入，
//!
//!    验证同字段并发 / 跨字段并发 / 删除 vs 编辑 / 离线恢复 / 时钟回拨
//!    ——这是验证同步内核是否成立的关键一步（见 `docs/HANDOFF.md` 步骤 4）。
//! 2. **桌面入口**：将来的「桌面端」只做这个 CLI 的 GUI 外壳，
//!
//!    不重复实现 core 里的任何规则。
//! 3. **iOS 复用的入口**：Swift 侧通过 NDK 调用同一份 core，CLI 是其等价物。
//!
//! 另有一项辅助职责：**导出黄金向量**（`vectors` 子命令）——
//! 让其他语言的实现（当前是 Android 侧的 Kotlin）能对着 Rust 的权威输出做等价性断言。

mod vectors;

use core_cli::{relay, sync_demo};

use core_model::LamportClock;

fn main() {
    let args: Vec<String> = std::env::args().collect();

    match args.get(1).map(String::as_str) {
        Some("vectors") => match args.get(2).map(String::as_str) {
            Some("typedef") => {
                let out = vectors::typedef_vectors();
                println!("{out}");
            }
            _ => {
                eprintln!("用法: core-cli vectors typedef");
                std::process::exit(2);
            }
        },
        Some("relay") => {
            // 起**测试用** HTTP 中继（生产中继是 relay/ 下的 CF Worker）
            let port = flag_value(&args, "--port").unwrap_or_else(|| "8080".to_owned());
            let port: u16 = port.parse().unwrap_or(8080);
            let runtime = match tokio::runtime::Runtime::new() {
                Ok(rt) => rt,
                Err(e) => {
                    eprintln!("无法启动异步运行时: {e}");
                    std::process::exit(1);
                }
            };
            runtime.block_on(async move {
                let app = relay::router(relay::RelayState::default());
                let addr = format!("0.0.0.0:{port}");
                println!("[中继] 监听 http://{addr}  （Ctrl-C 停止）");
                if let Err(e) = axum::serve(
                    tokio::net::TcpListener::bind(&addr).await.unwrap(),
                    app,
                )
                .await
                {
                    eprintln!("[中继] 退出: {e}");
                }
            });
        }
        Some("sync-demo") => {
            let base = flag_value(&args, "--relay").unwrap_or_else(|| "http://127.0.0.1:8080".to_owned());
            let runtime = match tokio::runtime::Runtime::new() {
                Ok(rt) => rt,
                Err(e) => {
                    eprintln!("无法启动异步运行时: {e}");
                    std::process::exit(1);
                }
            };
            let result = runtime.block_on(sync_demo::run(&base));
            match result {
                Ok(()) => println!("\n🎉 双设备验证通过"),
                Err(e) => {
                    eprintln!("\n✗ 双设备验证失败: {e}");
                    std::process::exit(1);
                }
            }
        }
        _ => print_help(),
    }
}

/// 取 `--key value` 形式的参数值。
fn flag_value(args: &[String], name: &str) -> Option<String> {
    let idx = args.iter().position(|a| a == name)?;
    args.get(idx + 1).cloned()
}

fn print_help() {
    let mut clock = LamportClock::new();
    clock.next_lamport();

    println!("core-cli {} — 核心的命令行封装", env!("CARGO_PKG_VERSION"));
    println!("当前 lamport: {}", clock.current());
    println!();
    println!("子命令：");
    println!("  vectors typedef              导出类型定义的黄金向量（JSON，stdout）");
    println!("  relay --port 8080            起测试用 HTTP 中继（双设备验证的对端）");
    println!("  sync-demo --relay <url>      两个设备经**真 HTTP** 收发（验同步内核）");
    println!("  note                        直接读写本地库（将来的桌面入口，计划中）");
    println!();
    println!("详见 docs/HANDOFF.md");
}
